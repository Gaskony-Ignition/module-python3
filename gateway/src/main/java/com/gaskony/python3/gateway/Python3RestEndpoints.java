package com.gaskony.python3.gateway;

import com.inductiveautomation.ignition.common.gson.JsonElement;
import com.inductiveautomation.ignition.common.gson.JsonObject;
import com.inductiveautomation.ignition.common.gson.JsonParser;
import com.gaskony.python3.ApiEndpoints;
import com.inductiveautomation.ignition.gateway.dataroutes.HttpMethod;
import com.inductiveautomation.ignition.gateway.dataroutes.RequestContext;
import com.inductiveautomation.ignition.gateway.dataroutes.RouteGroup;
import com.inductiveautomation.ignition.gateway.dataroutes.RouteAccess;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.IOException;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * REST API endpoints for Python 3 Integration module.
 * Provides HTTP access to all Python3 functions via JSON API.
 *
 * Endpoints are mounted at: http://host:port/main/data/python3integration/
 *
 * v3.6.15: Refactored — handler methods split into companion classes:
 *   ExecutionHandlers, ScriptAndPackageHandlers, MonitoringHandlers.
 * This class now contains only infrastructure (security, CSRF, routing, utilities).
 */
public final class Python3RestEndpoints {

    private static final Logger logger = LoggerFactory.getLogger(Python3RestEndpoints.class);
    private static Python3ScriptModule scriptModule;
    private static Python3ScriptRepository scriptRepository;
    static Python3MetricsCollector metricsCollector = new Python3MetricsCollector();
    private static Python3PackageManager packageManager;
    private static Python3SecurityService securityService;
    private static Python3AuditLogger auditLogger;
    private static PoolManager poolManager;
    private static PythonDistributionManager distributionManager;
    private static java.io.File logsDir;

    /**
     * The EndpointContext built by {@link #mountRoutes} and shared by all handler
     * companion classes. Held so the deferred-init setters (package manager, pool
     * manager) can rewire the services that do not exist yet at mount time
     * (v4.3.1 fix — package-private for tests).
     */
    static volatile EndpointContext activeContext;

    // Security: run limit (100 runs a minute per signed-in user; per address for a caller with no user)
    private static final int RATE_LIMIT_PER_MINUTE = 100;
    private static final int MAX_RATE_LIMITERS = 10_000;  // v2.15.9: Prevent memory leak
    private static final Map<String, RateLimiter> USER_RATE_LIMITERS = new ConcurrentHashMap<>();

    // Security: Audit logging enabled
    static final boolean AUDIT_LOGGING_ENABLED = true;

    // Security: Input validation limits
    private static final int MAX_CODE_SIZE = 1_048_576;  // 1MB
    private static final int MAX_SCRIPT_NAME_LENGTH = 255;
    private static final int MAX_FOLDER_PATH_LENGTH = 1000;

    private Python3RestEndpoints() {
        // Private constructor for utility class
    }

    /**
     * One caller's run count for the current minute (fixed window).
     */
    static class RateLimiter {
        private int requestCount;
        private long windowStart;
        static final long WINDOW_MS = 60000; // 1 minute

        RateLimiter(long now) {
            this.windowStart = now;
        }

        synchronized boolean allowRequest(long now) {
            if (now - windowStart >= WINDOW_MS) {
                requestCount = 0;
                windowStart = now;
            }
            requestCount++;
            return requestCount <= RATE_LIMIT_PER_MINUTE;
        }

        /** Whole seconds until this caller's window ends (at least 1), for {@code Retry-After}. */
        synchronized long retryAfterSeconds(long now) {
            long ms = WINDOW_MS - (now - windowStart);
            return Math.max(1, (ms + 999) / 1000);
        }
    }

    /**
     * Determine security mode for the current request.
     * Used by execution handlers to label audit logs and pick a downstream
     * pool/bridge mode value.
     *
     * <p>Security Model:</p>
     * <ul>
     *   <li>{@link SecurityMode#DESIGNER_ADMIN}: caller authenticated via
     *       Designer/Administrator role</li>
     *   <li>Unauthenticated/invalid token: throws {@link SecurityException}
     *       (handled by the route's standard wrapper as a 401/403)</li>
     * </ul>
     *
     * <p>The previous fallback to {@code SecurityMode.RESTRICTED} was removed
     * because the underlying sandbox was bypassable; "no auth" must be a hard
     * deny, not a silent demotion.</p>
     *
     * @param req The request context
     * @return The security mode for this request
     * @since v2.6.0; hardened in v3.13.0
     */
    static SecurityMode determineSecurityMode(RequestContext req) {
        if (securityService == null) {
            // Misconfiguration — fail closed.
            logger.warn("Security service not initialized - denying access");
            throw new SecurityException(
                "Security service not initialized");
        }

        SecurityMode mode = securityService.determineSecurityMode(req);

        return mode;
    }

    /**
     * Check if user has permission to execute Python code.
     *
     * Security Model (v4.0.0):
     * - Unauthenticated requests are rejected with 403 (the previous
     *   silent demotion to RESTRICTED + safe-modules-only filter was removed
     *   because the underlying sandbox was bypassable).
     * - DESIGNER_ADMIN: Designer IDE users (trusted, full Python capability)
     * - ADMIN: REST API with admin key (full Python capability, distinguished
     *   from DESIGNER_ADMIN only for audit-log clarity)
     *
     * Rate limiting is still enforced to prevent abuse.
     *
     * @param req The request context
     * @return GRANTED (security enforced via security modes, not access control)
     */
    static RouteAccess checkExecutePermission(RequestContext req) {
        // v3.5.2: Require Gateway authentication. The run limit is applied by runLimited() around the handler,
        // where the response is at hand: an access check can only grant or refuse, and a refusal thrown from
        // here reached the caller as an HTTP 500.
        return isGatewayAuthenticated(req) ? RouteAccess.GRANTED : RouteAccess.UNAUTHORIZED;
    }

    /**
     * Who a run is counted against (GAS-583): the signed-in user when the request carries a gateway session
     * ({@code user:<identity provider>/<name>}), so users behind one reverse proxy each have their own 100 runs
     * a minute; otherwise the remote address ({@code addr:<address>}), for a caller holding only a session token.
     */
    static String getClientId(RequestContext req) {
        java.util.Optional<String> user = roleResolver.getUserKey(req);
        if (user.isPresent()) {
            return "user:" + user.get();
        }
        String remoteAddr = req.getRequest().getRemoteAddr();
        return "addr:" + (remoteAddr != null ? remoteAddr : "unknown");
    }

    /** Clock for the run limit; a test hook replaces it. */
    static volatile java.util.function.LongSupplier rateClock = System::currentTimeMillis;

    /** Test hook: forget every caller's count. */
    static void resetRateLimitsForTesting() {
        USER_RATE_LIMITERS.clear();
    }

    /**
     * The run limit, checked before the handler runs: over 100 runs in a caller's minute answers HTTP 429 with a
     * {@code Retry-After} header (seconds until the caller's minute ends) and an error body naming the limit.
     */
    static com.inductiveautomation.ignition.gateway.dataroutes.RouteHandler runLimited(
            com.inductiveautomation.ignition.gateway.dataroutes.RouteHandler handler) {
        return (req, res) -> {
            String clientId = getClientId(req);
            long now = rateClock.getAsLong();
            RateLimiter limiter = USER_RATE_LIMITERS.computeIfAbsent(clientId, k -> {
                // v2.15.9: Prevent unbounded growth - clear oldest entries if limit reached
                if (USER_RATE_LIMITERS.size() >= MAX_RATE_LIMITERS) {
                    logger.warn("Rate limiter map size limit reached ({}), clearing half", MAX_RATE_LIMITERS);
                    int toRemove = MAX_RATE_LIMITERS / 2;
                    USER_RATE_LIMITERS.keySet().stream().limit(toRemove).forEach(USER_RATE_LIMITERS::remove);
                }
                return new RateLimiter(now);
            });
            if (!limiter.allowRequest(now)) {
                long retry = limiter.retryAfterSeconds(now);
                logger.warn("Rate limit exceeded for {} (retry in {} s)", clientId, retry);
                applySecurityHeaders(res);
                res.setStatus(429);
                res.setHeader("Retry-After", Long.toString(retry));
                return ApiResponse.error("Rate limit exceeded: at most " + RATE_LIMIT_PER_MINUTE
                        + " runs a minute per user. Try again in " + retry + " s.");
            }
            return handler.handle(req, res);
        };
    }

    /**
     * Check if user is authenticated via Gateway session or Bearer token.
     *
     * Accepts:
     * 1. Gateway HTTP session with "user" attribute (browser-based login)
     * 2. Valid Bearer token from Authorization header (Designer REST client)
     * 3. Valid actor from request context
     *
     * v3.5.2: Require authentication for all endpoints
     */
    static boolean isGatewayAuthenticated(RequestContext req) {
        try {
            // 1. Check HTTP session for "user" attribute (set by Gateway on login)
            var httpSession = req.getRequest().getSession(false);
            if (httpSession != null) {
                var authUser = httpSession.getAttribute("user");
                if (authUser != null) {
                    return true;
                }
            }
            // 2. Check Bearer token (Designer REST client uses this)
            String authHeader = req.getRequest().getHeader("Authorization");
            if (authHeader != null && authHeader.startsWith("Bearer ") && securityService != null) {
                try {
                    securityService.determineSecurityMode(req);
                    // If no exception thrown, token is valid
                    return true;
                } catch (SecurityException e) {
                    logger.debug("Bearer token validation failed: {}", e.getMessage());
                }
            }
            // 3. Check actor from request context (alternative auth path)
            var actor = req.getActor();
            if (actor != null && !actor.isEmpty() && !"unknown".equalsIgnoreCase(actor)) {
                return true;
            }
            // v3.6.8 X-Source header bypass REMOVED (security fix)
            // The X-Source: Python3-IDE header was trivially spoofable.
            // Designer IDE authenticates via Ignition sessions or Bearer tokens.
        } catch (Exception e) {
            logger.debug("Error checking gateway authentication", e);
        }
        return false;
    }

    /**
     * Check if user has permission to manage scripts (save, delete).
     * Requires Gateway authentication.
     *
     * v3.5.2: Require Gateway login
     */
    static RouteAccess checkManagePermission(RequestContext req) {
        return isGatewayAuthenticated(req) ? RouteAccess.GRANTED : RouteAccess.UNAUTHORIZED;
    }

    /**
     * Check if user has permission to read data (diagnostics, stats).
     * Requires Gateway authentication.
     *
     * v3.5.2: Require Gateway login
     */
    static RouteAccess checkReadPermission(RequestContext req) {
        return isGatewayAuthenticated(req) ? RouteAccess.GRANTED : RouteAccess.UNAUTHORIZED;
    }

    /**
     * Access to {@code POST /auth/session}: a gateway login, and no run limit. Issuing the web page's token runs no Python,
     * and the page asks for one at every load: counted against the per-address run limit, a page opened in a busy minute
     * (anything else running from the same address, such as a proxy in front of several users) was refused its token
     * and then could not save, rename or delete anything until reloaded. The handler still checks the user's roles.
     */
    static RouteAccess checkSessionPermission(RequestContext req) {
        return isGatewayAuthenticated(req) ? RouteAccess.GRANTED : RouteAccess.UNAUTHORIZED;
    }

    // NOTE: Legacy getSecurityMode removed in v2.6.0
    // Use determineSecurityMode() which returns SecurityMode enum

    /** @see CsrfProtection#secureEquals(String, String) */
    static boolean secureEquals(String a, String b) {
        return CsrfProtection.secureEquals(a, b);
    }

    /**
     * Apply comprehensive security headers to HTTP responses.
     * Provides defense-in-depth against common web vulnerabilities.
     *
     * v1.17.0: Implemented security headers (CSP, HSTS, X-Frame-Options, etc.)
     */
    static void applySecurityHeaders(HttpServletResponse res) {
        // Content Security Policy - prevent XSS attacks
        res.setHeader("Content-Security-Policy",
            "default-src 'self'; script-src 'none'; object-src 'none'; base-uri 'self'; form-action 'self'");

        // HTTP Strict Transport Security - force HTTPS
        res.setHeader("Strict-Transport-Security",
            "max-age=31536000; includeSubDomains");

        // Prevent clickjacking
        res.setHeader("X-Frame-Options", "DENY");

        // Prevent MIME sniffing
        res.setHeader("X-Content-Type-Options", "nosniff");

        // XSS protection (legacy, but still useful)
        res.setHeader("X-XSS-Protection", "1; mode=block");

        // Referrer policy - don't leak information
        res.setHeader("Referrer-Policy", "no-referrer");

        // Permissions policy - disable unnecessary features
        res.setHeader("Permissions-Policy",
            "geolocation=(), microphone=(), camera=(), payment=()");
    }

    /** Functional interface for handler business logic, allowing checked exceptions. */
    @FunctionalInterface
    interface HandlerLogic {
        JsonObject execute() throws Exception;
    }

    /**
     * Executes handler logic with standardised cross-cutting concerns:
     * security headers (always, even on error), entry/exit logging, and
     * uniform exception-to-error-response conversion.
     *
     * @param endpoint short label used in log messages (e.g. "exec")
     * @param res      HTTP response — security headers applied before delegate runs
     * @param logic    the handler business logic
     */
    static JsonObject withHandler(
            String endpoint,
            HttpServletResponse res,
            HandlerLogic logic) {
        logger.debug("REST API: /{} called", endpoint);
        applySecurityHeaders(res);
        try {
            JsonObject result = logic.execute();
            logger.debug("REST API: /{} completed", endpoint);
            return result;
        } catch (ScriptConflictException e) {
            res.setStatus(409);
            return ApiResponse.error(e.getMessage());
        } catch (IllegalArgumentException e) {
            // a request the gateway refuses (bad name, empty code, a script to move that is not there): a 400, not a 200 that
            // hides the refusal where a caller that checks only the status would read it as success
            res.setStatus(400);
            return ApiResponse.error(e.getMessage());
        } catch (SecurityException e) {
            // A refused caller is a 403 the UI can show as written, not a 200 with a hidden flag.
            logger.warn("REST API: /{} refused: {}", endpoint, e.getMessage());
            res.setStatus(403);
            return ApiResponse.error(e.getMessage());
        } catch (Exception e) {
            logger.error("REST API: /{} failed", endpoint, e);
            return ApiResponse.error(e.getMessage());
        }
    }

    private static volatile RoleResolver roleResolver = RoleResolver.getDefault();

    /** Test hook, as {@link ExecutionHandlers#setRoleResolverForTesting}. Pass null to restore. */
    static void setRoleResolverForTesting(RoleResolver resolver) {
        roleResolver = (resolver != null) ? resolver : RoleResolver.getDefault();
    }

    /** Test hook: the role resolver in use. */
    static RoleResolver roleResolverForTesting() {
        return roleResolver;
    }

    /** The sentence shown to a user who lacks the role, naming the roles that would work. */
    static String roleMessage(String action, boolean adminOnly) {
        java.util.Set<String> roles = adminOnly ? RoleResolver.adminRoles() : RoleResolver.authorRoles();
        return "You are signed in, but your account has none of the Ignition roles needed to " + action + " ("
                + String.join(", ", roles) + "). Ask a gateway administrator to add one of them to your user, "
                + "or to name your roles in -Dignition.python3.roles."
                + (adminOnly ? "admin" : "author") + ".";
    }

    /**
     * Role gate for the routes that change something. The caller's real Ignition roles are read from
     * the gateway session; a caller with no session (a REST client holding a session token) is let
     * through at author level only, because tokens are issued only to authors, never at admin level.
     *
     * @throws SecurityException naming the roles that would be accepted
     */
    static void requireRole(RequestContext req, String action, boolean adminOnly) {
        java.util.Set<String> have = roleResolver.getRoles(req);
        if (!have.isEmpty()) {
            if (adminOnly ? RoleResolver.isAdminRole(have) : RoleResolver.isAuthorRole(have)) {
                return;
            }
            throw new SecurityException(roleMessage(action, adminOnly));
        }
        if (!adminOnly && securityService != null) {
            String h = req.getRequest().getHeader("Authorization");
            if (h != null && h.startsWith("Bearer ")) {
                try {
                    securityService.determineSecurityMode(req);
                    return;
                } catch (SecurityException ignored) {
                    // fall through to the refusal below
                }
            }
        }
        throw new SecurityException(roleMessage(action, adminOnly));
    }

    // CSRF Protection (v1.17.0) — delegated to CsrfProtection instance (v3.7.1)
    // Fixed memory leak in v2.15.9: timestamp tracking and cleanup handled in CsrfProtection
    static final CsrfProtection CSRF = new CsrfProtection();

    /** @see CsrfProtection#generateToken(String) */
    static String generateCSRFToken(String sessionId) {
        return CSRF.generateToken(sessionId);
    }

    /** @see CsrfProtection#cleanupExpired() */
    static void cleanupExpiredCSRFTokens() {
        CSRF.cleanupExpired();
    }

    /** @see CsrfProtection#validateToken(RequestContext) */
    static boolean validateCSRFToken(RequestContext req) {
        return CSRF.validateToken(req);
    }

    /** @see CsrfProtection#validateIfSession(RequestContext) */
    static void validateCSRFIfSession(RequestContext req) {
        CSRF.validateIfSession(req);
    }

    /**
     * Audit log Python code execution (simplified - no user context available in SDK)
     */
    static void auditLog(String action, String details) {
        if (!AUDIT_LOGGING_ENABLED) {
            return;
        }

        try {
            // Log to Gateway logs (in production, also log to database)
            logger.info("AUDIT: Action={}, Details={}",
                action, sanitizeForLogging(details));

            // NOTE: Database audit logging planned for future roadmap (see docs/roadmap/PYTHON_SANDBOXING_AND_SECURITY.md)
            // For now, log file auditing is sufficient for most use cases
            // Future: scriptRepository.writeAuditLog(action, hashCode(details));

        } catch (Exception e) {
            logger.error("Failed to write audit log", e);
        }
    }

    /**
     * Sanitize data for logging (truncate, redact secrets)
     */
    static String sanitizeForLogging(String data) {
        if (data == null) {
            return "";
        }

        // Redact potential secrets
        String sanitized = data;
        sanitized = sanitized.replaceAll("password\\s*=\\s*['\"][^'\"]*['\"]", "password='***'");
        sanitized = sanitized.replaceAll("api_key\\s*=\\s*['\"][^'\"]*['\"]", "api_key='***'");
        sanitized = sanitized.replaceAll("secret\\s*=\\s*['\"][^'\"]*['\"]", "secret='***'");
        sanitized = sanitized.replaceAll("token\\s*=\\s*['\"][^'\"]*['\"]", "token='***'");

        // One audit record is one line: a script's line breaks are written as the two characters \n (\r as \r),
        // and a backslash of its own as \\, so "import statistics" and "statistics.mean(...)" stay readable as two
        // lines in every log view, and code cannot forge a separate log line.
        sanitized = escapeLineBreaks(sanitized);

        // Truncate if too long
        if (sanitized.length() > 200) {
            sanitized = sanitized.substring(0, 200) + "... (truncated)";
        }

        return sanitized;
    }

    /** Backslash, CR and LF written as escapes ({@code \\}, {@code \r}, {@code \n}): one line, nothing lost. */
    static String escapeLineBreaks(String data) {
        StringBuilder out = new StringBuilder(data.length() + 16);
        for (int i = 0; i < data.length(); i++) {
            char c = data.charAt(i);
            switch (c) {
                case '\\': out.append("\\\\"); break;
                case '\n': out.append("\\n"); break;
                case '\r': out.append("\\r"); break;
                default: out.append(c);
            }
        }
        return out.toString();
    }

    /**
     * Hash code for audit logging (don't store full code)
     */
    static String hashCode(String code) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest(code.getBytes("UTF-8"));
            StringBuilder hexString = new StringBuilder();
            for (byte b : hash) {
                String hex = Integer.toHexString(0xff & b);
                if (hex.length() == 1) {
                    hexString.append('0');
                }
                hexString.append(hex);
            }
            return hexString.toString().substring(0, 16); // First 16 chars
        } catch (Exception e) {
            return "hash_error";
        }
    }

    /**
     * Validate Python code (size limits)
     */
    static void validateCode(String code) {
        if (code == null) {
            throw new IllegalArgumentException("Code cannot be null");
        }

        if (code.length() > MAX_CODE_SIZE) {
            throw new IllegalArgumentException(
                "Code size exceeds maximum limit of " + MAX_CODE_SIZE + " bytes (1MB). " +
                "Provided: " + code.length() + " bytes"
            );
        }

        if (code.trim().isEmpty()) {
            throw new IllegalArgumentException("Code cannot be empty");
        }
    }

    /**
     * Validate script name (allowed characters, safe file name, length limit)
     */
    static void validateScriptName(String name) {
        if (name == null || name.trim().isEmpty()) {
            throw new IllegalArgumentException("Script name cannot be empty");
        }

        if (name.length() > MAX_SCRIPT_NAME_LENGTH) {
            throw new IllegalArgumentException(
                "Script name too long. Maximum: " + MAX_SCRIPT_NAME_LENGTH + " characters"
            );
        }

        // Allow alphanumeric, underscore, hyphen, period, space
        if (!name.matches("^[a-zA-Z0-9_. -]+$")) {
            throw new IllegalArgumentException(
                "Script name contains invalid characters. Allowed: a-z, A-Z, 0-9, _, -, ., space"
            );
        }

        requireFileSafe(name, "Script name");
    }

    private static final java.util.regex.Pattern WINDOWS_DEVICE =
        java.util.regex.Pattern.compile("(?i)^(CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9])(\\..*)?$");

    /**
     * One name or one folder segment becomes a file or directory name, so it must be one on every file system the gateway
     * may run on: not "." or "..", no leading or trailing space or dot, no ".." inside, and not a Windows device name. Words
     * such as select or create are fine (create_report is a good script name): nothing here builds SQL from a name.
     */
    private static void requireFileSafe(String part, String what) {
        if (part.equals(".") || part.equals("..") || part.contains("..")) {
            throw new IllegalArgumentException(what + " cannot be '.' or '..' or contain '..'");
        }
        if (part.startsWith(" ") || part.endsWith(" ") || part.startsWith(".") || part.endsWith(".")) {
            throw new IllegalArgumentException(what + " cannot start or end with a space or a dot");
        }
        if (WINDOWS_DEVICE.matcher(part).matches()) {
            throw new IllegalArgumentException(what + " '" + part + "' is a reserved name on Windows; choose another");
        }
    }

    /**
     * Validate folder path (allowed characters, safe directory names, length limit)
     */
    static void validateFolderPath(String folderPath) {
        if (folderPath == null) {
            return;  // null is valid (root folder)
        }

        if (folderPath.length() > MAX_FOLDER_PATH_LENGTH) {
            throw new IllegalArgumentException(
                "Folder path too long. Maximum: " + MAX_FOLDER_PATH_LENGTH + " characters"
            );
        }

        // Allow alphanumeric, underscore, hyphen, period, forward slash, space
        if (!folderPath.matches("^[a-zA-Z0-9_./\\- ]*$")) {
            throw new IllegalArgumentException(
                "Folder path contains invalid characters. Allowed: a-z, A-Z, 0-9, _, -, ., /, space"
            );
        }

        // each segment is a directory name: no empty segment (a//b), no '.' or '..', no leading or trailing space or dot
        String trimmed = folderPath.replaceAll("^/+|/+$", "");
        if (!trimmed.isEmpty()) {
            for (String segment : trimmed.split("/", -1)) {
                if (segment.isEmpty()) {
                    throw new IllegalArgumentException("Folder path cannot have an empty folder name (a//b)");
                }
                requireFileSafe(segment, "Folder name");
            }
        }
    }

    /**
     * Initialize the REST endpoints with the script module instance.
     * Called from GatewayHook during startup.
     */
    public static void initialize(Python3ScriptModule module) {
        scriptModule = module;
        logger.info("Python3RestEndpoints initialized");
    }

    /**
     * Set the script repository for script management endpoints.
     * Called from GatewayHook during startup.
     */
    public static void setScriptRepository(Python3ScriptRepository repository) {
        scriptRepository = repository;
        logger.info("Script repository configured");
    }

    /**
     * Set the package manager for package management endpoints.
     * Called from GatewayHook during startup.
     *
     * @since v2.3.0
     */
    public static void setPackageManager(Python3PackageManager manager) {
        packageManager = manager;
        // v4.3.1: the routes' EndpointContext is built at mount time, which happens
        // BEFORE the deferred-init thread creates this service — rewire the live
        // context or every packages endpoint stays "not initialized" forever.
        EndpointContext ctx = activeContext;
        if (ctx != null) {
            ctx.packageManager = manager;
        }
        logger.info("Package manager configured");
    }

    /**
     * Set the security service for authentication and authorization.
     * Called from GatewayHook during startup.
     *
     * @since v2.6.0
     */
    public static void setSecurityService(Python3SecurityService service) {
        securityService = service;
        logger.info("Security service configured");
    }

    /**
     * Set the audit logger for logging executions.
     * Called from GatewayHook during startup.
     *
     * @since v2.6.0
     */
    public static void setAuditLogger(Python3AuditLogger auditLog) {
        auditLogger = auditLog;
        logger.info("Audit logger configured");
    }

    /**
     * Set the process pool for subprocess monitoring.
     * Called from GatewayHook during startup.
     *
     * @since v2.15.5
     */
    public static void setProcessPool(Python3ProcessPool pool) {
        metricsCollector.setProcessPool(pool);
        logger.info("Process pool configured for metrics monitoring");
    }

    /**
     * Set the pool manager for multi-version support (v3.1.0).
     */
    public static void setPoolManager(PoolManager manager) {
        poolManager = manager;
        // v4.3.1: rewire the live EndpointContext (see setPackageManager).
        EndpointContext ctx = activeContext;
        if (ctx != null) {
            ctx.poolManager = manager;
        }
        if (manager != null) {
            logger.info("Pool manager configured with {} version(s): {}",
                manager.getPoolCount(), manager.getAvailableVersions());
        }
    }

    /**
     * Set the distribution manager for Python version installation management (v3.1.0).
     */
    public static void setDistributionManager(PythonDistributionManager manager) {
        distributionManager = manager;
        if (manager != null) {
            logger.info("Distribution manager configured");
        }
    }

    /**
     * Set the logs directory for reading Ignition gateway logs (v3.5.2).
     */
    public static void setLogsDir(java.io.File dir) {
        logsDir = dir;
        if (dir != null) {
            logger.info("Logs directory configured: {}", dir.getAbsolutePath());
        }
    }

    /**
     * Mount all REST API routes.
     * Called from GatewayHook.mountRouteHandlers().
     *
     * Routes follow Ignition 8.3 API convention: /api/v1/{endpoint}
     * This ensures they appear in the OpenAPI specification at /openapi.json
     *
     * v3.6.15: Handler methods delegated to companion classes via EndpointContext.
     */
    public static void mountRoutes(RouteGroup routes) {
        logger.info("Mounting Python3 REST API routes (Ignition 8.3 OpenAPI compliant)");


        EndpointContext ctx = new EndpointContext(
            scriptModule, scriptRepository, packageManager, securityService,
            auditLogger, poolManager, distributionManager, logsDir, metricsCollector
        );
        // v4.3.1: keep a handle so deferred-init services (package/pool manager)
        // can be rewired into the live context after mounting — see
        // setPackageManager/setPoolManager.
        activeContext = ctx;

        ExecutionHandlers exec = new ExecutionHandlers(ctx);
        ScriptAndPackageHandlers scriptPkg = new ScriptAndPackageHandlers(ctx);
        MonitoringHandlers monitoring = new MonitoringHandlers(ctx);

        // POST /data/python3integration/auth/session - Create session token (NEW v2.9.0)
        // Security fix: require Gateway authentication to prevent unauthenticated token issuance.
        // Designer IDE is already authenticated to the Gateway (has session cookies).
        routes.newRoute(ApiEndpoints.ROUTE_AUTH_SESSION)
            .handler(exec::handleCreateSession)
            .method(HttpMethod.POST)
            .type(RouteGroup.TYPE_JSON)
            .accessControl(Python3RestEndpoints::checkSessionPermission)  // AUTH (not counted against the run limit)
            .mount();

        // POST /data/python3integration/api/v1/exec - Execute Python code
        routes.newRoute(ApiEndpoints.ROUTE_EXEC)
            .handler(runLimited(exec::handleExec))
            .method(HttpMethod.POST)
            .type(RouteGroup.TYPE_JSON)
            .accessControl(Python3RestEndpoints::checkExecutePermission)  // AUTH + RATE LIMIT
            .mount();

        // POST /data/python3integration/api/v1/eval - Evaluate Python expression
        routes.newRoute(ApiEndpoints.ROUTE_EVAL)
            .handler(runLimited(exec::handleEval))
            .method(HttpMethod.POST)
            .type(RouteGroup.TYPE_JSON)
            .accessControl(Python3RestEndpoints::checkExecutePermission)  // AUTH + RATE LIMIT
            .mount();

        // POST /data/python3integration/api/v1/call-module - Call Python module function
        routes.newRoute(ApiEndpoints.ROUTE_CALL_MODULE)
            .handler(runLimited(exec::handleCallModule))
            .method(HttpMethod.POST)
            .type(RouteGroup.TYPE_JSON)
            .accessControl(Python3RestEndpoints::checkExecutePermission)  // AUTH + RATE LIMIT
            .mount();

        // POST /data/python3integration/api/v1/call-script - Call saved Python script
        routes.newRoute(ApiEndpoints.ROUTE_CALL_SCRIPT)
            .handler(runLimited(exec::handleCallScript))
            .method(HttpMethod.POST)
            .type(RouteGroup.TYPE_JSON)
            .accessControl(Python3RestEndpoints::checkExecutePermission)  // AUTH + RATE LIMIT
            .mount();

        // GET /data/python3integration/api/v1/version - Get Python version
        routes.newRoute(ApiEndpoints.ROUTE_VERSION)
            .handler(monitoring::handleGetVersion)
            .method(HttpMethod.GET)
            .type(RouteGroup.TYPE_JSON)
            .accessControl(Python3RestEndpoints::checkReadPermission)  // AUTH (read-only)
            .mount();

        // GET /data/python3integration/api/v1/pool-stats - Get process pool statistics
        routes.newRoute(ApiEndpoints.ROUTE_POOL_STATS)
            .handler(monitoring::handleGetPoolStats)
            .method(HttpMethod.GET)
            .type(RouteGroup.TYPE_JSON)
            .accessControl(Python3RestEndpoints::checkReadPermission)  // AUTH (read-only)
            .mount();

        // POST /data/python3integration/api/v1/pool-size - Set process pool size (NEW v1.17.2)
        routes.newRoute(ApiEndpoints.ROUTE_POOL_SIZE)
            .handler(monitoring::handleSetPoolSize)
            .method(HttpMethod.POST)
            .type(RouteGroup.TYPE_JSON)
            .accessControl(Python3RestEndpoints::checkManagePermission)  // AUTH (requires management permission)
            .mount();

        // GET /data/python3integration/api/v1/health - Health check
        routes.newRoute(ApiEndpoints.ROUTE_HEALTH)
            .handler(monitoring::handleHealthCheck)
            .method(HttpMethod.GET)
            .type(RouteGroup.TYPE_JSON)
            .accessControl(Python3RestEndpoints::checkReadPermission)  // AUTH (read-only)
            .mount();

        // GET /data/python3integration/api/v1/status - Python found or why not, and the fix
        routes.newRoute(ApiEndpoints.ROUTE_STATUS)
            .handler(monitoring::handleStatus)
            .method(HttpMethod.GET)
            .type(RouteGroup.TYPE_JSON)
            .accessControl(Python3RestEndpoints::checkReadPermission)
            .mount();

        // GET /data/python3integration/api/v1/versions - Available Python versions (v3.1.0)
        routes.newRoute(ApiEndpoints.ROUTE_VERSIONS)
            .handler(monitoring::handleGetVersions)
            .method(HttpMethod.GET)
            .type(RouteGroup.TYPE_JSON)
            .accessControl(Python3RestEndpoints::checkReadPermission)
            .mount();

        // GET /data/python3integration/api/v1/diagnostics - Performance diagnostics
        routes.newRoute(ApiEndpoints.ROUTE_DIAGNOSTICS)
            .handler(monitoring::handleDiagnostics)
            .method(HttpMethod.GET)
            .type(RouteGroup.TYPE_JSON)
            .accessControl(Python3RestEndpoints::checkReadPermission)  // AUTH (read-only)
            .mount();

        // GET /data/python3integration/api/v1/example - Run example test
        routes.newRoute(ApiEndpoints.ROUTE_EXAMPLE)
            .handler(runLimited(exec::handleExample))
            .method(HttpMethod.GET)
            .type(RouteGroup.TYPE_JSON)
            .accessControl(Python3RestEndpoints::checkExecutePermission)  // AUTH + RATE LIMIT
            .mount();

        // POST /data/python3integration/api/v1/check-syntax - Check Python syntax
        routes.newRoute(ApiEndpoints.ROUTE_CHECK_SYNTAX)
            .handler(runLimited(exec::handleCheckSyntax))
            .method(HttpMethod.POST)
            .type(RouteGroup.TYPE_JSON)
            .accessControl(Python3RestEndpoints::checkExecutePermission)  // AUTH + RATE LIMIT
            .mount();

        // POST /data/python3integration/api/v1/completions - Get code completions
        routes.newRoute(ApiEndpoints.ROUTE_COMPLETIONS)
            .handler(exec::handleGetCompletions)
            .method(HttpMethod.POST)
            .type(RouteGroup.TYPE_JSON)
            .accessControl(Python3RestEndpoints::checkReadPermission)  // AUTH (completions are read-only)
            .mount();

        // Performance Monitoring Endpoints

        // GET /data/python3integration/api/v1/metrics - Get performance metrics
        routes.newRoute(ApiEndpoints.ROUTE_METRICS)
            .handler(monitoring::handleGetMetrics)
            .method(HttpMethod.GET)
            .type(RouteGroup.TYPE_JSON)
            .accessControl(Python3RestEndpoints::checkReadPermission)  // AUTH (read-only)
            .mount();

        // GET /data/python3integration/api/v1/gateway-impact - Get Gateway impact assessment
        routes.newRoute(ApiEndpoints.ROUTE_GATEWAY_IMPACT)
            .handler(monitoring::handleGetGatewayImpact)
            .method(HttpMethod.GET)
            .type(RouteGroup.TYPE_JSON)
            .accessControl(Python3RestEndpoints::checkReadPermission)  // AUTH (read-only)
            .mount();

        // GET /data/python3integration/api/v1/metrics/script-metrics - Get per-script metrics (NEW v1.16.0)
        routes.newRoute(ApiEndpoints.ROUTE_METRICS_SCRIPT_METRICS)
            .handler(monitoring::handleGetScriptMetrics)
            .method(HttpMethod.GET)
            .type(RouteGroup.TYPE_JSON)
            .accessControl(Python3RestEndpoints::checkReadPermission)
            .mount();

        // GET /data/python3integration/api/v1/monitoring/metrics - Get enhanced metrics (NEW v2.14.0 Phase 2 Week 3-4)
        routes.newRoute(ApiEndpoints.ROUTE_MONITORING_METRICS)
            .handler(monitoring::handleGetEnhancedMetrics)
            .method(HttpMethod.GET)
            .type(RouteGroup.TYPE_JSON)
            .accessControl(Python3RestEndpoints::checkReadPermission)
            .mount();

        // GET /data/python3integration/api/v1/logs - Gateway log viewer (v3.5.0)
        routes.newRoute(ApiEndpoints.ROUTE_LOGS)
            .handler(monitoring::handleGetLogs)
            .method(HttpMethod.GET)
            .type(RouteGroup.TYPE_JSON)
            .accessControl(Python3RestEndpoints::checkReadPermission)
            .mount();

        // Script Management Endpoints

        // POST /data/python3integration/api/v1/scripts/save - Save a script
        routes.newRoute(ApiEndpoints.ROUTE_SCRIPTS_SAVE)
            .handler(scriptPkg::handleSaveScript)
            .method(HttpMethod.POST)
            .type(RouteGroup.TYPE_JSON)
            .accessControl(Python3RestEndpoints::checkManagePermission)  // AUTH + RATE LIMIT
            .mount();

        // GET /data/python3integration/api/v1/scripts/load/{name} - Load a script
        routes.newRoute(ApiEndpoints.ROUTE_SCRIPTS_LOAD)
            .handler(scriptPkg::handleLoadScript)
            .method(HttpMethod.GET)
            .type(RouteGroup.TYPE_JSON)
            .accessControl(Python3RestEndpoints::checkReadPermission)  // AUTH (read-only)
            .mount();

        // GET /data/python3integration/api/v1/scripts/list - List all scripts
        routes.newRoute(ApiEndpoints.ROUTE_SCRIPTS_LIST)
            .handler(scriptPkg::handleListScripts)
            .method(HttpMethod.GET)
            .type(RouteGroup.TYPE_JSON)
            .accessControl(Python3RestEndpoints::checkReadPermission)  // AUTH (read-only)
            .mount();

        // POST /data/python3integration/api/v1/scripts/delete/{name} - Delete a script
        // v3.6.5: Changed from DELETE to POST for broader servlet compatibility
        routes.newRoute(ApiEndpoints.ROUTE_SCRIPTS_DELETE)
            .handler(scriptPkg::handleDeleteScript)
            .method(HttpMethod.POST)
            .type(RouteGroup.TYPE_JSON)
            .accessControl(Python3RestEndpoints::checkManagePermission)  // AUTH + RATE LIMIT
            .mount();

        // GET /data/python3integration/api/v1/scripts/available - Get available scripts (NEW v2.0.24)
        routes.newRoute(ApiEndpoints.ROUTE_SCRIPTS_AVAILABLE)
            .handler(scriptPkg::handleGetAvailableScripts)
            .method(HttpMethod.GET)
            .type(RouteGroup.TYPE_JSON)
            .accessControl(Python3RestEndpoints::checkReadPermission)  // AUTH (read-only)
            .mount();

        // Package Management Endpoints (NEW v2.3.0)

        // GET /data/python3integration/api/v1/packages/catalog - Get available packages
        routes.newRoute(ApiEndpoints.ROUTE_PACKAGES_CATALOG)
            .handler(scriptPkg::handleGetPackageCatalog)
            .method(HttpMethod.GET)
            .type(RouteGroup.TYPE_JSON)
            .accessControl(Python3RestEndpoints::checkReadPermission)  // AUTH (read-only)
            .mount();

        // GET /data/python3integration/api/v1/packages/status - Get package installation status
        routes.newRoute(ApiEndpoints.ROUTE_PACKAGES_STATUS)
            .handler(scriptPkg::handleGetPackageStatus)
            .method(HttpMethod.GET)
            .type(RouteGroup.TYPE_JSON)
            .accessControl(Python3RestEndpoints::checkReadPermission)  // AUTH (read-only)
            .mount();

        // POST /data/python3integration/api/v1/packages/install/:name - Install a package bundle
        routes.newRoute(ApiEndpoints.ROUTE_PACKAGES_INSTALL)
            .handler(scriptPkg::handleInstallPackage)
            .method(HttpMethod.POST)
            .type(RouteGroup.TYPE_JSON)
            .accessControl(Python3RestEndpoints::checkManagePermission)  // AUTH + RATE LIMIT
            .mount();

        // POST /data/python3integration/api/v1/packages/uninstall/:name - Uninstall a package bundle
        routes.newRoute(ApiEndpoints.ROUTE_PACKAGES_UNINSTALL)
            .handler(scriptPkg::handleUninstallPackage)
            .method(HttpMethod.POST)
            .type(RouteGroup.TYPE_JSON)
            .accessControl(Python3RestEndpoints::checkManagePermission)  // AUTH + RATE LIMIT
            .mount();

        // POST /data/python3integration/api/v1/packages/verify - Verify installed packages
        routes.newRoute(ApiEndpoints.ROUTE_PACKAGES_VERIFY)
            .handler(scriptPkg::handleVerifyPackages)
            .method(HttpMethod.POST)
            .type(RouteGroup.TYPE_JSON)
            .accessControl(Python3RestEndpoints::checkReadPermission)  // AUTH (read-only, verification)
            .mount();

        // GET /data/python3integration/api/v1/packages/search-pypi - Search PyPI (v3.3.0, updated v3.5.0)
        routes.newRoute(ApiEndpoints.ROUTE_PACKAGES_SEARCH_PYPI)
            .handler(scriptPkg::handleSearchPyPI)
            .method(HttpMethod.GET)
            .type(RouteGroup.TYPE_JSON)
            .accessControl(Python3RestEndpoints::checkReadPermission)
            .mount();

        // GET /data/python3integration/api/v1/packages/pypi-info/{name} - PyPI package metadata (v3.5.0)
        routes.newRoute(ApiEndpoints.ROUTE_PACKAGES_PYPI_INFO)
            .handler(scriptPkg::handleGetPyPIInfo)
            .method(HttpMethod.GET)
            .type(RouteGroup.TYPE_JSON)
            .accessControl(Python3RestEndpoints::checkReadPermission)
            .mount();

        // ===== Python Distribution Management (v3.1.0) =====

        // GET /data/python3integration/api/v1/distributions - List all Python distributions with install status
        routes.newRoute(ApiEndpoints.ROUTE_DISTRIBUTIONS)
            .handler(monitoring::handleGetDistributions)
            .method(HttpMethod.GET)
            .type(RouteGroup.TYPE_JSON)
            .accessControl(Python3RestEndpoints::checkReadPermission)
            .mount();

        // POST /data/python3integration/api/v1/distributions/install - Install a Python version
        routes.newRoute(ApiEndpoints.ROUTE_DISTRIBUTIONS_INSTALL)
            .handler(monitoring::handleInstallDistribution)
            .method(HttpMethod.POST)
            .type(RouteGroup.TYPE_JSON)
            .accessControl(Python3RestEndpoints::checkManagePermission)
            .mount();

        // POST /data/python3integration/api/v1/distributions/uninstall - Uninstall a Python version
        routes.newRoute(ApiEndpoints.ROUTE_DISTRIBUTIONS_UNINSTALL)
            .handler(monitoring::handleUninstallDistribution)
            .method(HttpMethod.POST)
            .type(RouteGroup.TYPE_JSON)
            .accessControl(Python3RestEndpoints::checkManagePermission)
            .mount();

        logger.info("Python3 REST API routes mounted successfully at /api/v1/*");
    }

    // =========================================================================
    // Utility methods — package-private so companion classes can call them
    // =========================================================================

    /**
     * Parse JSON from request body
     */
    static JsonObject parseJsonBody(RequestContext req) throws IOException {
        HttpServletRequest httpRequest = req.getRequest();
        StringBuilder sb = new StringBuilder();
        BufferedReader reader = httpRequest.getReader();
        String line;
        while ((line = reader.readLine()) != null) {
            sb.append(line);
        }
        String jsonString = sb.toString();
        return JsonParser.parseString(jsonString).getAsJsonObject();
    }

    static JsonObject mapToJson(Map<String, Object> map) {
        JsonObject json = new JsonObject();
        for (Map.Entry<String, Object> entry : map.entrySet()) {
            Object value = entry.getValue();
            if (value instanceof String) {
                json.addProperty(entry.getKey(), (String) value);
            } else if (value instanceof Number) {
                json.addProperty(entry.getKey(), (Number) value);
            } else if (value instanceof Boolean) {
                json.addProperty(entry.getKey(), (Boolean) value);
            } else if (value != null) {
                json.addProperty(entry.getKey(), value.toString());
            }
        }
        return json;
    }

    static Map<String, Object> jsonToMap(JsonObject json) {
        Map<String, Object> map = new HashMap<>();
        for (String key : json.keySet()) {
            map.put(key, jsonElementToObject(json.get(key)));
        }
        return map;
    }

    static Object jsonElementToObject(JsonElement element) {
        if (element.isJsonPrimitive()) {
            if (element.getAsJsonPrimitive().isNumber()) {
                return element.getAsNumber();
            } else if (element.getAsJsonPrimitive().isBoolean()) {
                return element.getAsBoolean();
            } else {
                return element.getAsString();
            }
        } else if (element.isJsonNull()) {
            return null;
        } else {
            return element.toString();
        }
    }
}

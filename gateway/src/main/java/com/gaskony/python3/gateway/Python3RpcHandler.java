package com.gaskony.python3.gateway;

import com.gaskony.python3.JsonFields;
import com.gaskony.python3.Python3Rpc;
import com.inductiveautomation.ignition.common.gson.JsonArray;
import com.inductiveautomation.ignition.common.gson.JsonElement;
import com.inductiveautomation.ignition.common.gson.JsonNull;
import com.inductiveautomation.ignition.common.gson.JsonPrimitive;
import com.inductiveautomation.ignition.common.gson.JsonObject;
import com.inductiveautomation.ignition.common.gson.JsonParser;
import com.inductiveautomation.ignition.gateway.clientcomm.ClientReqSession;
import com.inductiveautomation.ignition.gateway.rpc.RpcDelegate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Gateway-side implementation of {@link Python3Rpc}.
 *
 * <p>Serves the Designer over the platform's authenticated module-RPC channel,
 * replacing the Designer's old cold-HTTP REST client (which could not
 * authenticate to the Gateway after security hardening). Because the
 * RPC channel is only reachable by an authenticated Gateway client, and the
 * caller identity is available via {@link RpcDelegate#session()}, no session
 * token is required.</p>
 *
 * <p>Each method mirrors the JSON produced by the equivalent REST handler so the
 * Designer parsing is unchanged. Business logic is delegated to the same
 * services the REST handlers use ({@link Python3ScriptRepository},
 * {@link Python3ScriptModule}); the tested REST path is left untouched.</p>
 *
 * @since v4.2.0
 */
public class Python3RpcHandler implements Python3Rpc {

    private static final Logger logger = LoggerFactory.getLogger(Python3RpcHandler.class);

    private final GatewayHook hook;

    public Python3RpcHandler(GatewayHook hook) {
        this.hook = hook;
    }

    // -------------------------------------------------------------------------
    // Script management
    // -------------------------------------------------------------------------

    @Override
    public String listScripts() throws Exception {
        requireDesignerSession();
        Python3ScriptRepository repo = hook.getScriptRepository();
        if (repo == null) {
            return ApiResponse.error("Script repository not initialized").toString();
        }

        List<Python3ScriptRepository.ScriptMetadata> scripts = repo.listScripts();
        JsonObject response = new JsonObject();
        response.addProperty("success", true);

        JsonArray scriptsArray = new JsonArray();
        for (Python3ScriptRepository.ScriptMetadata s : scripts) {
            JsonObject o = new JsonObject();
            o.addProperty("id", s.getId());
            o.addProperty("name", s.getName());
            o.addProperty("description", s.getDescription());
            o.addProperty("author", s.getAuthor());
            o.addProperty("createdDate", s.getCreatedDate());
            o.addProperty("lastModified", s.getLastModified());
            o.addProperty("folderPath", s.getFolderPath());
            o.addProperty("version", s.getVersion());
            scriptsArray.add(o);
        }
        response.add("scripts", scriptsArray);
        logger.debug("RPC: listed {} scripts", scripts.size());
        return response.toString();
    }

    @Override
    public String loadScript(String name) throws Exception {
        requireDesignerSession();
        Python3ScriptRepository repo = hook.getScriptRepository();
        if (repo == null) {
            return ApiResponse.error("Script repository not initialized").toString();
        }

        Python3ScriptRepository.SavedScript script = repo.loadScript(name);
        JsonObject response = new JsonObject();
        if (script == null) {
            response.addProperty("success", false);
            response.addProperty("message", "Script not found: " + name);
            return response.toString();
        }

        response.addProperty("success", true);
        JsonObject o = new JsonObject();
        o.addProperty("id", script.getId());
        o.addProperty("name", script.getName());
        o.addProperty("code", script.getCode());
        o.addProperty("description", script.getDescription());
        o.addProperty("author", script.getAuthor());
        o.addProperty("createdDate", script.getCreatedDate());
        o.addProperty("lastModified", script.getLastModified());
        o.addProperty("folderPath", script.getFolderPath());
        o.addProperty("version", script.getVersion());
        o.addProperty("pythonVersion", script.getPythonVersion());
        o.addProperty("hash", Python3ScriptRepository.hashOf(script));
        response.add("script", o);
        return response.toString();
    }

    @Override
    public String saveLoadedScript(String name, String code, String description, String author, String folderPath,
                                   String version, String pythonVersion, String expectedHash) throws Exception {
        requireDesignerSession();
        requireAuthorRole("save scripts");
        Python3RestEndpoints.validateScriptName(name);
        Python3RestEndpoints.validateCode(code);
        Python3RestEndpoints.validateFolderPath(folderPath);
        Python3ScriptRepository repo = hook.getScriptRepository();
        if (repo == null) {
            return ApiResponse.error("Script repository not initialized").toString();
        }
        // blank expectedHash means "overwrite whatever is there", but the script must still be there
        Python3ScriptRepository.SavedScript saved = repo.saveScriptIfUnchanged(
            expectedHash == null || expectedHash.isBlank() ? null : expectedHash,
            name, code, description == null ? "" : description, author, folderPath == null ? "" : folderPath, version, pythonVersion);
        Python3RestEndpoints.auditLog("SCRIPT_SAVE", "name=" + name + " folder=" + saved.getFolderPath());
        JsonObject response = new JsonObject();
        response.addProperty("success", true);
        response.addProperty("hash", Python3ScriptRepository.hashOf(saved));
        return response.toString();
    }

    @Override
    public String createScript(String name, String code, String description,
                               String author, String folderPath, String version, String pythonVersion) throws Exception {
        requireDesignerSession();
        requireAuthorRole("save scripts");
        Python3RestEndpoints.validateScriptName(name);
        Python3RestEndpoints.validateCode(code);
        Python3RestEndpoints.validateFolderPath(folderPath);
        Python3ScriptRepository repo = hook.getScriptRepository();
        if (repo == null) {
            return ApiResponse.error("Script repository not initialized").toString();
        }
        Python3ScriptRepository.SavedScript saved = repo.createScript(name, code, description == null ? "" : description,
            author, folderPath == null ? "" : folderPath, version, pythonVersion);
        Python3RestEndpoints.auditLog("SCRIPT_SAVE", "name=" + name + " folder=" + saved.getFolderPath() + " (create)");
        JsonObject response = new JsonObject();
        response.addProperty("success", true);
        response.addProperty("hash", Python3ScriptRepository.hashOf(saved));
        return response.toString();
    }

    @Override
    public String saveScript(String name, String code, String description,
                             String author, String folderPath, String version, String pythonVersion,
                             String previousPath) throws Exception {
        requireDesignerSession();
        requireAuthorRole("save scripts");
        // the same limits REST applies
        Python3RestEndpoints.validateScriptName(name);
        Python3RestEndpoints.validateCode(code);
        Python3RestEndpoints.validateFolderPath(folderPath);
        Python3ScriptRepository repo = hook.getScriptRepository();
        if (repo == null) {
            return ApiResponse.error("Script repository not initialized").toString();
        }

        // null means "keep what is saved"; any other value, an empty one included, is what the caller means (a move to
        // the top level is folder "", clearing a description is ""). Note the Designer client cannot send null: Python3RestClient turns
        // nulls into "" before the call, so null is reachable only from another RPC caller; the client sends the loaded script's own values.
        // With no folder given (null) the script is found by name, and a folder it already has is kept.
        Python3ScriptRepository.SavedScript existing = folderPath == null ? repo.loadScript(name)
            : repo.loadScriptByPath(folderPath.isEmpty() ? name : folderPath + "/" + name);
        String folder = folderPath;
        String desc = description;
        String ver = version;
        if (existing != null) {
            if (folder == null) {
                folder = existing.getFolderPath();
            }
            if (desc == null) {
                desc = existing.getDescription();
            }
            if (ver == null) {
                ver = existing.getVersion();
            }
        }
        Python3ScriptRepository.SavedScript saved =
            repo.saveScript(name, code, desc, author, folder, ver, pythonVersion, previousPath);
        String written = saved != null ? saved.getFolderPath() : folder;
        Python3RestEndpoints.auditLog("SCRIPT_SAVE", "name=" + name + " folder=" + written);

        JsonObject response = new JsonObject();
        response.addProperty("success", true);
        logger.info("RPC: saved script {} in folder {}", name, written);
        return response.toString();
    }

    @Override
    public String deleteScript(String name) throws Exception {
        requireDesignerSession();
        requireAuthorRole("delete scripts");
        Python3ScriptRepository repo = hook.getScriptRepository();
        if (repo == null) {
            return ApiResponse.error("Script repository not initialized").toString();
        }

        Python3RestEndpoints.auditLog("SCRIPT_DELETE", "name=" + name);
        boolean deleted = repo.deleteScript(name);

        JsonObject response = new JsonObject();
        response.addProperty("success", deleted);
        response.addProperty("message", deleted ? "Script deleted successfully" : "Script not found: " + name);
        logger.info("RPC: script deletion {} - {}", name, deleted ? "success" : "not found");
        return response.toString();
    }

    // -------------------------------------------------------------------------
    // Execution
    // -------------------------------------------------------------------------

    @Override
    public String exec(String code, String variablesJson, String pythonVersion) throws Exception {
        requireDesignerSession();
        Map<String, Object> variables = parseVariables(variablesJson);
        Python3RestEndpoints.validateCode(code);
        Python3RestEndpoints.auditLog("PYTHON_EXEC", code);

        JsonObject response = new JsonObject();
        long start = System.nanoTime();
        try {
            Python3ScriptModule sm = hook.getScriptModule();
            // Per-execution structured audit is emitted by Python3ScriptModule.execTrusted()
            // via Python3AuditLogger. The runtime scripting opt-out gate is deliberately NOT
            // enforced here: an authenticated Designer session
            // must always be able to develop/test, independent of that gateway-wide opt-out.
            Python3Result result = sm.execTrusted(code, variables, pythonVersion);
            response.addProperty("success", true);
            response.addProperty("result", displayText(result.getResult()));
            response.addProperty(JsonFields.OUTPUT, result.printedOutput());
        } catch (Exception e) {
            response.addProperty("success", false);
            response.addProperty("error", e.getMessage());
        }
        response.addProperty(JsonFields.EXECUTION_TIME_MS, (System.nanoTime() - start) / 1_000_000L);
        return response.toString();
    }

    private static final com.inductiveautomation.ignition.common.gson.Gson DISPLAY_GSON =
            new com.inductiveautomation.ignition.common.gson.GsonBuilder().serializeNulls().disableHtmlEscaping().create();

    /**
     * What the Designer Console prints for a result: a string as it is, anything else as JSON
     * ({@code {"days":30,"ratio":0.5}}), not Java's {@code Map.toString()} ({@code {days=30, ratio=0.5}}).
     */
    static String displayText(Object result) {
        if (result == null) {
            return null;
        }
        if (result instanceof String) {
            return (String) result;
        }
        return DISPLAY_GSON.toJson(result);
    }

    /**
     * {@code system.python3.*} for the Designer Script Console and Vision clients. The gateway decides who may call
     * ({@link #requireScriptingRole}): a Designer session may; a Vision client user needs an author role for exec, eval
     * and callModule and, by default, only a login for callScript. The public functions it reaches also apply the
     * {@code scriptingFunctions.allowed} opt-out and write the audit event.
     *
     * <p>{@code RunsOnClient}: without it the 8.3 RPC router lets only Designer sessions reach a method and refuses every
     * Vision client call with "client is missing required permission", before this code runs. "unrestricted" lets the call
     * through to {@link #requireScriptingRole}, which is the gate. This is the only method a Vision client may reach; every
     * other one stays Designer-only.
     */
    @Override
    @RpcDelegate.RunsOnClient(clientPermissionId = "unrestricted")
    public String scriptingCall(String function, String argsJson) throws Exception {
        requireScriptingRole(function);
        JsonObject response = new JsonObject();
        try {
            JsonArray a = argsJson == null || argsJson.isBlank() ? new JsonArray() : JsonParser.parseString(argsJson).getAsJsonArray();
            Python3ScriptModule sm = hook.getScriptModule();
            Object result;
            switch (function) {
                case "exec":
                    result = sm.exec(str(a, 0), map(a, 1));
                    break;
                case "eval":
                    result = sm.eval(str(a, 0), map(a, 1));
                    break;
                case "callModule":
                    result = sm.callModule(str(a, 0), str(a, 1), list(a, 2), map(a, 3));
                    break;
                case "callScript":
                    result = sm.callScript(str(a, 0), list(a, 1), map(a, 2), str(a, 3));
                    break;
                default:
                    throw new IllegalArgumentException("Unknown scripting function: " + function);
            }
            response.addProperty("success", true);
            response.add("result", toJson(result));
        } catch (Exception e) {
            response.addProperty("success", false);
            response.addProperty("error", e.getMessage());
        }
        return response.toString();
    }

    /**
     * Who may use system.python3.* over RPC. A Designer session may (it can already run Jython on the gateway).
     * A Vision client user needs a role for exec, eval and callModule, which run arbitrary code, and, by default,
     * only to be signed in for callScript, which runs a script an author saved.
     */
    void requireScriptingRole(String function) {
        ClientReqSession session = currentSession();
        if (session == null || !session.isValid()) {
            throw new SecurityException("Authenticated Gateway session required");
        }
        if (session.isDesigner()) {
            return;
        }
        // A non-Designer session must carry a signed-in user before any role list is read, so an empty list
        // ("any signed-in user") can never admit a session that has none.
        if (!hasSignedInUser(session)) {
            throw new SecurityException("Sign in first: system.python3." + function + " from a Vision client needs a signed-in user.");
        }
        boolean savedScript = "callScript".equals(function);
        Set<String> need = savedScript ? RoleResolver.clientScriptRoles() : RoleResolver.clientExecRoles();
        if (savedScript && need.isEmpty()) {
            return;
        }
        Set<String> have = sessionRoles(session);
        for (String h : have) {
            for (String n : need) {
                if (n.equalsIgnoreCase(h)) {
                    return;
                }
            }
        }
        throw new SecurityException("You are signed in, but your account has none of the Ignition roles needed to use system.python3."
                + function + " from a Vision client (" + String.join(", ", need) + "). Ask a gateway administrator to add one, or name the roles in -Dignition.python3.roles.client."
                + (savedScript ? "script" : "exec") + ".");
    }

    private static String str(JsonArray a, int i) {
        return i < a.size() && !a.get(i).isJsonNull() ? a.get(i).getAsString() : null;
    }

    private static Map<String, Object> map(JsonArray a, int i) {
        if (i >= a.size() || a.get(i).isJsonNull()) {
            return null;
        }
        Object o = fromJson(a.get(i));
        @SuppressWarnings("unchecked")
        Map<String, Object> m = (Map<String, Object>) o;
        return m;
    }

    private static List<Object> list(JsonArray a, int i) {
        if (i >= a.size() || a.get(i).isJsonNull()) {
            return null;
        }
        Object o = fromJson(a.get(i));
        @SuppressWarnings("unchecked")
        List<Object> l = (List<Object>) o;
        return l;
    }

    static Object fromJson(JsonElement e) {
        if (e == null || e.isJsonNull()) {
            return null;
        }
        if (e.isJsonPrimitive()) {
            if (e.getAsJsonPrimitive().isBoolean()) {
                return e.getAsBoolean();
            }
            if (e.getAsJsonPrimitive().isNumber()) {
                return e.getAsNumber();
            }
            return e.getAsString();
        }
        if (e.isJsonArray()) {
            List<Object> out = new java.util.ArrayList<>();
            for (JsonElement v : e.getAsJsonArray()) {
                out.add(fromJson(v));
            }
            return out;
        }
        Map<String, Object> out = new java.util.LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> en : e.getAsJsonObject().entrySet()) {
            out.put(en.getKey(), fromJson(en.getValue()));
        }
        return out;
    }

    static JsonElement toJson(Object o) {
        if (o == null) {
            return JsonNull.INSTANCE;
        }
        if (o instanceof Number) {
            return new JsonPrimitive((Number) o);
        }
        if (o instanceof Boolean) {
            return new JsonPrimitive((Boolean) o);
        }
        if (o instanceof Map) {
            JsonObject obj = new JsonObject();
            for (Map.Entry<?, ?> en : ((Map<?, ?>) o).entrySet()) {
                obj.add(String.valueOf(en.getKey()), toJson(en.getValue()));
            }
            return obj;
        }
        if (o instanceof java.util.Collection) {
            JsonArray arr = new JsonArray();
            for (Object v : (java.util.Collection<?>) o) {
                arr.add(toJson(v));
            }
            return arr;
        }
        return new JsonPrimitive(o.toString());
    }

    // -------------------------------------------------------------------------
    // Monitoring
    // -------------------------------------------------------------------------

    @Override
    public String getVersion() throws Exception {
        requireDesignerSession();
        Python3ScriptModule sm = hook.getScriptModule();
        JsonObject response = Python3RestEndpoints.mapToJson(sm.getVersion());
        if (response.has("python_version") && !response.has("pythonVersion")) {
            response.addProperty("pythonVersion", response.get("python_version").getAsString());
        }
        if (response.has("version") && !response.has("pythonVersion")) {
            response.addProperty("pythonVersion", response.get("version").getAsString());
        }
        return response.toString();
    }

    @Override
    public String getPoolStats() throws Exception {
        requireDesignerSession();
        Python3ScriptModule sm = hook.getScriptModule();
        JsonObject response = Python3RestEndpoints.mapToJson(sm.getPoolStats());
        if (!response.has("healthCheckStatus")) {
            response.addProperty("healthCheckStatus", sm.isAvailable() ? "Healthy" : "Down");
        }
        return response.toString();
    }

    @Override
    public String health() throws Exception {
        requireDesignerSession();
        boolean available = hook.getScriptModule().isAvailable();
        JsonObject response = new JsonObject();
        response.addProperty("healthy", available);
        response.addProperty("available", available);
        response.addProperty("status", available ? "HEALTHY" : "DOWN");
        response.addProperty("timestamp", System.currentTimeMillis());
        return response.toString();
    }

    // -------------------------------------------------------------------------
    // Diagnostics, environment visibility (v4.3.0 — charter workflows 4/5)
    // -------------------------------------------------------------------------

    /**
     * Replicates {@link MonitoringHandlers#handleDiagnostics}.
     */
    @Override
    public String getDiagnostics() throws Exception {
        requireDesignerSession();
        Python3ScriptModule sm = hook.getScriptModule();
        JsonObject response = new JsonObject();

        boolean available = sm.isAvailable();
        response.addProperty("available", available);

        Map<String, Object> poolStats = sm.getPoolStats();
        response.add("poolStats", Python3RestEndpoints.mapToJson(poolStats));

        Map<String, Object> versionInfo = sm.getVersion();
        response.add("versionInfo", Python3RestEndpoints.mapToJson(versionInfo));

        Map<String, Object> distributionInfo = sm.getDistributionInfo();
        response.add("distributionInfo", Python3RestEndpoints.mapToJson(distributionInfo));

        // v4.4.0: real execution stats promoted to top level, where the Designer's
        // ExecutionMetrics.fromJson reads them (totalExecutions, successfulExecutions,
        // averageExecutionTime, ...). Previously absent from this payload, so Total
        // Executions / Success Rate / Avg Time were structurally always zero.
        JsonObject execStats = Python3RestEndpoints.mapToJson(sm.getExecutionStats());
        for (String key : execStats.keySet()) {
            response.add(key, execStats.get(key));
        }

        response.addProperty("timestamp", System.currentTimeMillis());
        return response.toString();
    }

    /**
     * Replicates {@link MonitoringHandlers#handleGetLogs}, hardcoding {@code filter=Python3}
     * and no level/pagination filter, matching the Designer's prior REST call
     * ({@code /logs?lines=N&filter=Python3}).
     */
    @Override
    public String getModuleLogs(int maxLines) throws Exception {
        requireDesignerSession();
        int lines = Math.min(500, Math.max(1, maxLines));
        return Python3LogsHandler.readLogs(hook.getLogsDir(), lines, null, "Python3", 0).toString();
    }

    /**
     * Replicates {@link MonitoringHandlers#handleGetGatewayImpact}. The metrics collector
     * ({@link Python3RestEndpoints#metricsCollector}) is package-private static state that
     * is eagerly constructed, so it is never {@code null}.
     */
    @Override
    public String getGatewayImpact() throws Exception {
        requireDesignerSession();
        Map<String, Object> impact = Python3RestEndpoints.metricsCollector.getGatewayImpact();
        return Python3RestEndpoints.mapToJson(impact).toString();
    }

    /**
     * Replicates {@link MonitoringHandlers#handleGetVersions}, including its fallback to
     * single-version mode when no {@link PoolManager} is registered yet.
     */
    @Override
    public String getVersions() throws Exception {
        requireDesignerSession();
        JsonObject response = new JsonObject();
        PoolManager pm = hook.getPoolManager();

        if (pm != null) {
            List<String> versions = pm.getAvailableVersions();

            JsonArray versionArray = new JsonArray();
            for (String v : versions) {
                versionArray.add(v);
            }
            response.add("versions", versionArray);
            response.addProperty("default", pm.getDefaultVersion());
            response.addProperty("count", versions.size());

            JsonObject details = new JsonObject();
            for (String v : versions) {
                JsonObject versionDetail = new JsonObject();
                String path = pm.getPythonPath(v);
                versionDetail.addProperty("path", path != null ? path : "unknown");
                versionDetail.addProperty("isDefault", v.equals(pm.getDefaultVersion()));
                try {
                    Python3ProcessPool pool = pm.getPool(v);
                    Python3ProcessPool.PoolStats stats = pool.getStats();
                    versionDetail.addProperty("poolSize", stats.totalSize);
                    versionDetail.addProperty("available", stats.available);
                    versionDetail.addProperty("healthy", stats.healthy);
                } catch (PoolManager.VersionNotAvailableException e) {
                    versionDetail.addProperty("error", e.getMessage());
                }
                details.add(v, versionDetail);
            }
            response.add("details", details);
        } else {
            JsonArray versionArray = new JsonArray();
            List<String> versions = hook.getScriptModule().getAvailableVersions();
            if (versions.isEmpty()) {
                versionArray.add("default");
            } else {
                for (String v : versions) {
                    versionArray.add(v);
                }
            }
            response.add("versions", versionArray);
            response.addProperty("default", "default");
            response.addProperty("count", versionArray.size());
        }

        response.addProperty("success", true);
        response.addProperty("timestamp", System.currentTimeMillis());
        return response.toString();
    }

    /**
     * Replicates {@link MonitoringHandlers#handleGetDistributions}.
     */
    @Override
    public String getDistributions() throws Exception {
        requireDesignerSession();
        PythonDistributionManager dm = hook.getDistributionManager();
        if (dm == null) {
            return ApiResponse.error("Distribution manager not initialized").toString();
        }

        JsonObject response = new JsonObject();
        JsonArray distributions = new JsonArray();
        PoolManager pm = hook.getPoolManager();

        for (PythonDistributionManager.VersionStatus status : dm.getAllVersionStatuses()) {
            JsonObject dist = new JsonObject();
            dist.addProperty("version", status.version);
            dist.addProperty("fullVersion", status.fullVersion);
            dist.addProperty("installed", status.installed);
            dist.addProperty("available", status.available);
            if (status.pythonPath != null) {
                dist.addProperty("pythonPath", status.pythonPath);
            }
            if (status.installSizeBytes > 0) {
                dist.addProperty("installSizeBytes", status.installSizeBytes);
                dist.addProperty("installSizeMB", status.installSizeBytes / (1024 * 1024));
            }

            if (status.installed && pm != null && pm.isVersionAvailable(status.version)) {
                dist.addProperty("poolActive", true);
            } else {
                dist.addProperty("poolActive", false);
            }

            distributions.add(dist);
        }

        response.add("distributions", distributions);
        response.addProperty("os", dm.detectOS());
        response.addProperty("installedCount", dm.getInstalledVersions().size());
        response.addProperty("success", true);
        response.addProperty("timestamp", System.currentTimeMillis());
        return response.toString();
    }

    /**
     * Replicates {@link ScriptAndPackageHandlers#handleGetPackageCatalog}, including the
     * installed-flags merge for packages installed straight from PyPI (not in the bundled
     * catalog). This is the read-only environment view — charter &sect;3.
     */
    @Override
    public String getPackageCatalog() throws Exception {
        requireDesignerSession();
        Python3PackageManager pkgMgr = hook.getPackageManager();
        if (pkgMgr == null) {
            return ApiResponse.error("Package manager not initialized").toString();
        }

        Map<String, Python3PackageManager.PackageInfo> catalog = pkgMgr.getPackageCatalog();

        JsonObject response = new JsonObject();
        response.addProperty("success", true);

        Set<String> installedPackages = pkgMgr.getInstalledPackages();

        JsonObject packagesJson = new JsonObject();
        for (Map.Entry<String, Python3PackageManager.PackageInfo> entry : catalog.entrySet()) {
            String packageName = entry.getKey();
            Python3PackageManager.PackageInfo info = entry.getValue();

            JsonObject packageJson = new JsonObject();
            packageJson.addProperty("version", info.version);
            packageJson.addProperty("description", info.description);
            packageJson.addProperty("sizeMb", info.sizeMb);
            packageJson.addProperty("importName", info.importName);
            packageJson.addProperty("installed", installedPackages.contains(packageName));

            JsonArray wheelsArray = new JsonArray();
            for (String wheel : info.wheels) {
                wheelsArray.add(wheel);
            }
            packageJson.add("wheels", wheelsArray);

            JsonArray pipPackagesArray = new JsonArray();
            for (String pipPkg : info.pipPackages) {
                pipPackagesArray.add(pipPkg);
            }
            packageJson.add("pipPackages", pipPackagesArray);

            JsonArray requiredForArray = new JsonArray();
            for (String usage : info.requiredFor) {
                requiredForArray.add(usage);
            }
            packageJson.add("requiredFor", requiredForArray);

            packagesJson.add(packageName, packageJson);
        }

        // Include packages installed from PyPI that aren't in the catalog
        for (String installedPkg : installedPackages) {
            if (!catalog.containsKey(installedPkg)) {
                JsonObject packageJson = new JsonObject();
                packageJson.addProperty("version", "");
                packageJson.addProperty("description", "Installed from PyPI");
                packageJson.addProperty("sizeMb", 0.0);
                packageJson.addProperty("importName", installedPkg);
                packageJson.addProperty("installed", true);
                packageJson.add("wheels", new JsonArray());
                packageJson.add("pipPackages", new JsonArray());
                packageJson.add("requiredFor", new JsonArray());
                packagesJson.add(installedPkg, packageJson);
            }
        }

        response.add("packages", packagesJson);
        response.addProperty("count", packagesJson.size());
        return response.toString();
    }

    /**
     * Replicates {@link ExecutionHandlers#handleCheckSyntax}.
     */
    @Override
    public String checkSyntax(String code) throws Exception {
        requireDesignerSession();
        String safeCode = code != null ? code : "";

        if (safeCode.isEmpty()) {
            JsonObject empty = new JsonObject();
            empty.addProperty("success", true);
            empty.add("errors", new JsonArray());
            return empty.toString();
        }

        Python3RestEndpoints.validateCode(safeCode);
        Python3RestEndpoints.auditLog("PYTHON_CHECK_SYNTAX", safeCode);

        Map<String, Object> result = hook.getScriptModule().checkSyntax(safeCode);

        JsonObject response = new JsonObject();
        response.addProperty("success", true);

        JsonArray errorsArray = new JsonArray();
        if (result.containsKey("errors") && result.get("errors") instanceof List) {
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> errors = (List<Map<String, Object>>) result.get("errors");
            for (Map<String, Object> error : errors) {
                errorsArray.add(Python3RestEndpoints.mapToJson(error));
            }
        }
        response.add("errors", errorsArray);
        return response.toString();
    }

    /**
     * Replicates {@link ExecutionHandlers#handleGetCompletions}.
     */
    @Override
    public String getCompletions(String code, int line, int column) throws Exception {
        requireDesignerSession();
        String safeCode = code != null ? code : "";

        if (safeCode.isEmpty()) {
            JsonObject empty = new JsonObject();
            empty.addProperty("success", true);
            empty.add("completions", new JsonArray());
            empty.addProperty("count", 0);
            return empty.toString();
        }

        Map<String, Object> result = hook.getScriptModule().getCompletions(safeCode, line, column);

        JsonObject response = new JsonObject();
        response.addProperty("success", true);

        JsonArray completionsArray = new JsonArray();
        if (result.containsKey("completions") && result.get("completions") instanceof List) {
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> completions = (List<Map<String, Object>>) result.get("completions");
            for (Map<String, Object> completion : completions) {
                completionsArray.add(Python3RestEndpoints.mapToJson(completion));
            }
        }
        response.add("completions", completionsArray);
        response.addProperty("count", completionsArray.size());

        if (result.containsKey("message")) {
            response.addProperty("message", result.get("message").toString());
        }
        return response.toString();
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    /** The caller's session; overridable so tests need no live RPC. */
    ClientReqSession currentSession() {
        return RpcDelegate.session();
    }

    /** The Ignition roles of the signed-in user behind the session; empty when they cannot be read. */
    Set<String> sessionRoles(ClientReqSession session) {
        Object u = session.getAttribute(ClientReqSession.SESSION_USER);
        // Ignition 8.3 stores a ClientReqSession.User here (a Designer or Vision login through the classic or the
        // identity-provider path); an AuthenticatedUser is accepted too.
        if (u instanceof ClientReqSession.User) {
            return new java.util.LinkedHashSet<>(((ClientReqSession.User) u).getRoles());
        }
        if (u instanceof com.inductiveautomation.ignition.common.user.AuthenticatedUser) {
            return new java.util.LinkedHashSet<>(((com.inductiveautomation.ignition.common.user.AuthenticatedUser) u).getRoles());
        }
        return java.util.Collections.emptySet();
    }

    /** Whether the session carries a signed-in user (what Ignition 8.3 stores at a Designer or Vision login). */
    static boolean hasSignedInUser(ClientReqSession session) {
        Object u = session.getAttribute(ClientReqSession.SESSION_USER);
        return u instanceof ClientReqSession.User || u instanceof com.inductiveautomation.ignition.common.user.AuthenticatedUser;
    }

    /** The author-role check REST applies, for the RPCs that change scripts. Fails closed. */
    void requireAuthorRole(String action) {
        if (!RoleResolver.isAuthorRole(sessionRoles(currentSession()))) {
            throw new SecurityException(Python3RestEndpoints.roleMessage(action, false));
        }
    }

    /**
     * The module-RPC channel is reachable by any authenticated Gateway client,
     * including Vision runtime clients (a Vision {@link ClientReqSession} is
     * just as real as a Designer one). Script authoring/exec/eval on this RPC
     * surface (script CRUD and the authoring calls) is a Designer-authoring capability
     * (charter &sect;3), so a valid session alone is not enough: the session must also report
     * {@link ClientReqSession#isDesigner()}. This keeps Vision runtime clients
     * (and any other non-Designer client session) out of script CRUD/exec,
     * independent of the {@code ignition.python3.scriptingFunctions.allowed}
     * runtime opt-out, which governs {@code system.python3.*} calls from
     * project Jython, not this RPC surface.
     *
     * @throws SecurityException if there is no valid, Designer-flagged session
     * @since v4.2.0; Designer-only requirement added v4.3.0 (charter &sect;2, 2026-07-02)
     */
    void requireDesignerSession() {
        ClientReqSession session = currentSession();
        if (session == null || !session.isValid()) {
            throw new SecurityException("Authenticated Gateway session required");
        }
        if (!session.isDesigner()) {
            throw new SecurityException("Designer session required");
        }
    }

    private Map<String, Object> parseVariables(String variablesJson) {
        Map<String, Object> variables = new HashMap<>();
        if (variablesJson == null || variablesJson.isBlank()) {
            return variables;
        }
        JsonObject obj = JsonParser.parseString(variablesJson).getAsJsonObject();
        for (String key : obj.keySet()) {
            variables.put(key, Python3RestEndpoints.jsonElementToObject(obj.get(key)));
        }
        return variables;
    }
}

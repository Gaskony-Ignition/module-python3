package com.gaskony.python3.gateway;

import com.inductiveautomation.ignition.gateway.clientcomm.ClientReqSession;
import com.inductiveautomation.ignition.gateway.rpc.RpcContext;
import com.inductiveautomation.ignition.gateway.rpc.RpcDelegate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * Security utilities for Python code execution.
 * Provides code hashing and other security-related helper functions.
 *
 * @since v2.6.0
 */
public class Python3SecurityUtils {

    /**
     * Compute SHA-256 hash of Python code for audit logging.
     * <p>
     * Hash is used instead of storing full code to:
     * - Protect sensitive information in code
     * - Reduce audit log size
     * - Enable duplicate detection
     *
     * @param code The Python code to hash
     * @return Hex-encoded SHA-256 hash (64 characters)
     */
    public static String hashCode(String code) {
        if (code == null) {
            code = "";
        }

        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hashBytes = digest.digest(code.getBytes(StandardCharsets.UTF_8));
            return bytesToHex(hashBytes);
        } catch (NoSuchAlgorithmException e) {
            // SHA-256 should always be available
            throw new RuntimeException("SHA-256 algorithm not available", e);
        }
    }

    /**
     * Convert byte array to hex string.
     *
     * @param bytes The bytes to convert
     * @return Hex-encoded string (lowercase)
     */
    private static String bytesToHex(byte[] bytes) {
        StringBuilder hexString = new StringBuilder(2 * bytes.length);
        for (byte b : bytes) {
            String hex = Integer.toHexString(0xff & b);
            if (hex.length() == 1) {
                hexString.append('0');
            }
            hexString.append(hex);
        }
        return hexString.toString();
    }

    /** Recorded when the call carries no Designer session: a gateway script or a REST call. */
    static final String NO_USER = "no user (gateway script or REST)";
    static final String NO_SOURCE = "n/a";

    /**
     * The Designer session making the current RPC call, or null. Gateway scripts and REST calls
     * run outside an RPC and have no session on the thread.
     */
    private static ClientReqSession rpcSession() {
        RpcContext rpc = RpcDelegate.CURRENT_CONTEXT.get();
        return rpc == null ? null : rpc.session();
    }

    private static String sessionAttribute(String key) {
        ClientReqSession session = rpcSession();
        if (session == null) {
            return null;
        }
        Object value = session.getAttribute(key);
        return value == null || value.toString().isBlank() ? null : value.toString();
    }

    /**
     * The signed-in user of the Designer session behind the current RPC call. A gateway script has
     * no user in Ignition 8.3 and a REST call's user is not visible here, so both get
     * {@link #NO_USER}.
     */
    public static String getCurrentUser() {
        String user = sessionAttribute(ClientReqSession.SESSION_USERNAME);
        return user != null ? user : NO_USER;
    }

    /**
     * The Designer's address from its session, or {@link #NO_SOURCE} outside an RPC call.
     */
    public static String getSourceIP() {
        String ip = sessionAttribute(ClientReqSession.SESSION_REMOTE_ADDR);
        return ip != null ? ip : NO_SOURCE;
    }

    /**
     * Determine endpoint that triggered execution.
     *
     * @param source The source of execution (e.g., "REST", "SCRIPT", "DESIGNER")
     * @param method The method called (e.g., "exec", "eval", "callModule")
     * @return Endpoint identifier (e.g., "REST:/api/v1/exec")
     */
    public static String getEndpoint(String source, String method) {
        if (source == null) {
            source = "UNKNOWN";
        }
        if (method == null) {
            method = "unknown";
        }
        return source + ":" + method;
    }
}

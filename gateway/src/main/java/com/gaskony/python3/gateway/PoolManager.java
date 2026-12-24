package com.gaskony.python3.gateway;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Manages multiple Python process pools, one per Python version.
 * Handles version routing, fallback to default, and pool lifecycle.
 *
 * Configuration via system properties:
 *   -Dignition.python3.versions=3.10,3.11,3.12
 *   -Dignition.python3.path.3.10=/usr/bin/python3.10
 *   -Dignition.python3.path.3.11=/usr/bin/python3.11
 *   -Dignition.python3.path.3.12=/opt/python3.12/bin/python3
 *   -Dignition.python3.default=3.11
 *
 * @since v3.1.0
 */
public class PoolManager {

    private static final Logger logger = LoggerFactory.getLogger(PoolManager.class);

    private final Map<String, Python3ProcessPool> pools = new ConcurrentHashMap<>();
    private final Map<String, String> versionPaths = new ConcurrentHashMap<>();
    private final String defaultVersion;
    private volatile boolean isShutdown = false;

    /**
     * Create a PoolManager with a specified default version.
     *
     * @param defaultVersion the default Python version label (e.g., "3.11")
     */
    public PoolManager(String defaultVersion) {
        this.defaultVersion = defaultVersion;
        logger.info("PoolManager initialized with default version: {}", defaultVersion);
    }

    /**
     * Register a pool for a specific Python version.
     *
     * @param version the version label (e.g., "3.11")
     * @param pool    the process pool for that version
     * @param pythonPath the Python executable path for this version
     */
    public void registerPool(String version, Python3ProcessPool pool, String pythonPath) {
        if (pool == null) {
            throw new IllegalArgumentException("Pool cannot be null");
        }
        pools.put(version, pool);
        if (pythonPath != null) {
            versionPaths.put(version, pythonPath);
        }
        logger.info("Registered pool for Python {}: {}", version, pythonPath);
    }

    /**
     * Start a pool for a Python that was just installed, so it can be used without a restart.
     *
     * @return the new pool, or the existing one when that version already has a pool
     */
    public synchronized Python3ProcessPool addPool(String version, String pythonPath, int size) throws java.io.IOException {
        Python3ProcessPool existing = pools.get(version);
        if (existing != null) {
            return existing;
        }
        Python3ProcessPool pool = new Python3ProcessPool(pythonPath, size);
        registerPool(version, pool, pythonPath);
        return pool;
    }

    /**
     * Stop and forget the pool of an uninstalled Python.
     *
     * @return true if a pool was stopped
     * @throws IllegalStateException for the default version, whose pool every script without an explicit version uses
     */
    public synchronized boolean removePool(String version) {
        if (version.equals(defaultVersion)) {
            throw new IllegalStateException("Python " + version + " is the default version and is in use. "
                    + "Install another version and restart the module to make it the default, then uninstall this one.");
        }
        Python3ProcessPool pool = pools.remove(version);
        versionPaths.remove(version);
        if (pool == null) {
            return false;
        }
        pool.shutdown();
        logger.info("Stopped the pool for uninstalled Python {}", version);
        return true;
    }

    /**
     * Get pool for a specific version.
     * A version with no pool is an error, not a silent fallback to the default.
     *
     * @param version the desired Python version (null uses default)
     * @return the process pool
     * @throws VersionNotAvailableException if no pool is available
     */
    public Python3ProcessPool getPool(String version) throws VersionNotAvailableException {
        if (isShutdown) {
            throw new VersionNotAvailableException("PoolManager is shutdown");
        }

        String requestedVersion = (version == null || version.isEmpty()) ? defaultVersion : version;
        Python3ProcessPool pool = pools.get(requestedVersion);

        if (pool != null) {
            return pool;
        }

        // No fallback: code that asked for Python 3.12 must not quietly run on 3.11. (Until 5.0.0 an
        // unavailable version fell back to the default, so "each script picks its Python" was untrue.)
        if (pool == null) {
            throw new VersionNotAvailableException(
                "No Python pool available for version '" + requestedVersion + "'. " +
                "Available versions: " + getAvailableVersions()
            );
        }

        return pool;
    }

    /**
     * Get the default pool (backward compatibility).
     *
     * @return the default version's process pool, or null if not available
     */
    public Python3ProcessPool getDefaultPool() {
        try {
            return getPool(defaultVersion);
        } catch (VersionNotAvailableException e) {
            logger.error("Default pool not available: {}", e.getMessage());
            return null;
        }
    }

    /**
     * Get sorted list of available Python version labels.
     *
     * @return list of version strings
     */
    public List<String> getAvailableVersions() {
        List<String> versions = new ArrayList<>(pools.keySet());
        Collections.sort(versions);
        return versions;
    }

    /**
     * Get the default Python version label.
     *
     * @return default version string
     */
    public String getDefaultVersion() {
        return defaultVersion;
    }

    /**
     * Get the Python executable path for a given version.
     *
     * @param version the version label
     * @return the path, or null if not registered
     */
    public String getPythonPath(String version) {
        return versionPaths.get(version);
    }

    /**
     * Check if a specific version is available.
     *
     * @param version the version label
     * @return true if a pool exists for that version
     */
    public boolean isVersionAvailable(String version) {
        return pools.containsKey(version);
    }

    /**
     * Get the number of registered pools.
     *
     * @return number of pools
     */
    public int getPoolCount() {
        return pools.size();
    }

    /**
     * Shutdown all pools.
     */
    public void shutdown() {
        logger.info("Shutting down all Python process pools ({} versions)", pools.size());
        isShutdown = true;

        for (Map.Entry<String, Python3ProcessPool> entry : pools.entrySet()) {
            try {
                entry.getValue().shutdown();
                logger.info("Shut down pool for Python {}", entry.getKey());
            } catch (Exception e) {
                logger.error("Error shutting down pool for Python {}", entry.getKey(), e);
            }
        }

        pools.clear();
        versionPaths.clear();
        logger.info("All process pools shut down");
    }

    /**
     * Check if the manager has been shut down.
     *
     * @return true if shutdown
     */
    public boolean isShutdown() {
        return isShutdown;
    }

    /**
     * Exception thrown when a requested Python version is not available.
     */
    public static class VersionNotAvailableException extends Exception {
        public VersionNotAvailableException(String message) {
            super(message);
        }
    }
}

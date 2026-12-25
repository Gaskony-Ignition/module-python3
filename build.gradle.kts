plugins {
    base
    id("io.ia.sdk.modl") version "0.5.0"
    id("com.github.spotbugs") version "6.5.13" apply false
    id("org.owasp.dependencycheck") version "13.0.0" apply false
}

// ── OWASP Dependency Check ──────────────────────────────────────────────────
apply(plugin = "org.owasp.dependencycheck")
configure<org.owasp.dependencycheck.gradle.extension.DependencyCheckExtension> {
    failBuildOnCVSS = 7.0f
    formats = listOf("HTML", "JSON")
    analyzers.assemblyEnabled = false
}

version = "5.0.1"
group = "com.gaskony"

allprojects {
    version = rootProject.version
    group = "com.gaskony"
}

// Two files per release from the same code and jars. The default build is the Ignition 8.3 file; -Ptarget2027 builds
// the Ignition 2027 file (-Ptarget2027=false does not). A gateway refuses a module whose required version is another major.
val target2027 = providers.gradleProperty("target2027").map { it != "false" }.getOrElse(false)

ignitionModule {
    // Include version in filename for version control
    fileName.set("Python3-${project.version}" + (if (target2027) "-ignition2027" else ""))

    name.set("Python 3 Integration")
    id.set("com.gaskony.python3")
    moduleVersion.set(project.version.toString())

    moduleDescription.set("Python 3 Integration for Ignition - Gateway Web UI (React) + Designer Script Console (Java Swing). Developed by Gaskony.")

    requiredIgnitionVersion.set(if (target2027) "2027.2.0" else "8.3.0")
    requiredFrameworkVersion.set("8")

    // Free module - no license required
    freeModule.set(true)

    projectScopes.putAll(
        mapOf(
            ":common" to "GCD",
            ":client" to "C",
            ":gateway" to "G",
            ":designer" to "D"  // Designer scope for Python 3 IDE (v1.7.0+, REST API communication)
        )
    )

    hooks.putAll(
        mapOf(
            "com.gaskony.python3.gateway.GatewayHook" to "G",
            "com.gaskony.python3.designer.DesignerHook" to "D",
            "com.gaskony.python3.client.ClientHook" to "C"  // Vision client scope: system.python3.* over RPC
        )
    )

    // ClientHook extends the Vision client hook class, so the client scope needs the Vision module.
    moduleDependencies.putAll(
        mapOf("com.inductiveautomation.vision" to "C")
    )

    // Module signing configuration
    // Auto-skips signing when the keystore file does not exist (e.g. in CI without secrets).
    // To sign locally, set ignition.signing.keystoreFile in gradle.properties.
    val keystoreFilePath = (findProperty("ignition.signing.keystoreFile") as? String) ?: ""
    skipModlSigning.set(keystoreFilePath.isBlank() || !file(keystoreFilePath).exists())
}

// Note: OWASP dependency check configured at top of file via apply(plugin) + configure<> block

// Sync version across all files that reference it
tasks.register("syncVersion") {
    group = "versioning"
    description = "Syncs project.version to all files that embed it"
    doLast {
        val ver = project.version.toString()
        fun sync(f: File, pattern: Regex, replacement: String) {
            if (!f.exists()) return
            val text = f.readText()
            val updated = text.replace(pattern, replacement)
            if (updated != text) { f.writeText(updated); logger.lifecycle("  synced ${f.name} → $ver") }
        }
        // the lockfile repeats the version (twice); a stale one dirties the tree on every clean build
        sync(file("web-ui/package-lock.json"),
            Regex("""("name":\s*"python3-ide-ui",\s*"version":\s*)"[^"]+""""), "$1\"$ver\"")
        sync(file("web-ui/package.json"),
            Regex(""""version":\s*"[^"]+""""), """"version": "$ver"""")
        sync(file("README.md"),
            Regex("""version-[\d.]+-blue"""), "version-${ver}-blue")
        sync(file("README.md"),
            Regex("""Python3-[\d.]+\.modl"""), "Python3-${ver}.modl")
        sync(file("CLAUDE.md"),
            Regex("""Production-ready v[\d.]+"""), "Production-ready v${ver}")
        sync(file("CLAUDE.md"),
            Regex("""(?m)\*\*Current Version: v[\d.]+\*\*"""), "**Current Version: v${ver}**")
        sync(file("designer/src/main/java/com/gaskony/python3/designer/DesignerHook.java"),
            Regex("""return "[\d.]+"; // MODULE_VERSION_FALLBACK"""), """return "$ver"; // MODULE_VERSION_FALLBACK""")
        sync(file("web-ui/src/components/Sidebar.tsx"),
            Regex("""FALLBACK_MODULE_VERSION = '[\d.]+'"""), "FALLBACK_MODULE_VERSION = '$ver'")

        // Common-scope version.properties is on the GD classpath, so it is loaded at
        // runtime by BOTH the gateway (MonitoringHandlers.getModuleVersion, which feeds
        // the web UI /version endpoint) and the designer (DesignerHook).
        // Keeping it in common is the single source of truth — a designer-only copy left
        // the gateway endpoint stuck on its hardcoded fallback (see v3.8.1 web-UI bug).
        val parts = ver.split(".")
        if (parts.size == 3) {
            val vp = file("common/src/main/resources/version.properties")
            val content = "version.major=${parts[0]}\nversion.minor=${parts[1]}\nversion.patch=${parts[2]}\n"
            if (!vp.exists() || vp.readText() != content) {
                vp.parentFile.mkdirs()
                vp.writeText(content)
                logger.lifecycle("  synced ${vp.name} → $ver")
            }
        } else {
            logger.warn("syncVersion: cannot decompose version '$ver' into major.minor.patch — version.properties not written")
        }

        logger.lifecycle("syncVersion: all files set to $ver")
    }
}

tasks.named("assembleModlStructure") {
    dependsOn("syncVersion")
}

// ── Static analysis ──────────────────────────────────────────────────────────
subprojects {
    plugins.withType<JavaPlugin> {
        // Sources hold non-ASCII literals (e.g. U+25B6 in the console run header); without this a host with no UTF-8 locale compiles them as U+FFFD.
        tasks.withType<JavaCompile>().configureEach { options.encoding = "UTF-8" }
        tasks.withType<Javadoc>().configureEach { options.encoding = "UTF-8" }

        apply(plugin = "checkstyle")
        apply(plugin = "com.github.spotbugs")

        configure<CheckstyleExtension> {
            toolVersion = "14.4.0"
            configFile = rootProject.file("config/checkstyle/checkstyle.xml")
            isIgnoreFailures = false
            // The config reports at "warning" severity, which never fails a build
            // on its own; zero tolerated warnings makes isIgnoreFailures bite.
            maxWarnings = 0
        }

        // Checkstyle 11+ runs only on Java 21+. Only the Checkstyle worker uses this
        // toolchain; compilation and the shipped bytecode stay on the Java 17 toolchain.
        val checkstyleLauncher = the<JavaToolchainService>().launcherFor {
            languageVersion.set(JavaLanguageVersion.of(21))
        }
        tasks.withType<Checkstyle>().configureEach {
            javaLauncher.set(checkstyleLauncher)
        }

        configure<com.github.spotbugs.snom.SpotBugsExtension> {
            ignoreFailures.set(false)
            effort.set(com.github.spotbugs.snom.Effort.MAX)
            reportLevel.set(com.github.spotbugs.snom.Confidence.MEDIUM)
            excludeFilter.set(rootProject.file("config/spotbugs/exclude.xml"))
        }

        // Disable SpotBugs on test code — enforce only on production sources
        tasks.matching { it.name == "spotbugsTest" }.configureEach {
            enabled = false
        }
    }
}
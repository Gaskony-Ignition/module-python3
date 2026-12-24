plugins {
    `java-library`
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(17))
    }
}

// Configure jar name to be version-independent for module upgrade compatibility
tasks.jar {
    archiveBaseName.set("common")
    archiveVersion.set("")
}

dependencies {
    // Ignition SDK dependencies (provided by platform)
    compileOnly(libs.ignition.common)
}

// Script hints for the Designer and Vision client come from the same text as the gateway's.
// The doc provider looks a bundle up by the registered class's name, so the one source file
// is shipped twice, once under each class name.
tasks.processResources {
    from("src/main/resources/Python3ScriptModule.properties") {
        rename { "Python3ClientFunctions.properties" }
    }
}

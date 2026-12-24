plugins {
    `java-library`
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(17))
    }
}

tasks.jar {
    archiveBaseName.set("client")
    archiveVersion.set("")
}

dependencies {
    api(projects.common)
    compileOnly(libs.ignition.common)
    compileOnly(libs.ignition.client.api)
    compileOnly(libs.ignition.vision.client.api)
    compileOnly(libs.slf4j.api)
}

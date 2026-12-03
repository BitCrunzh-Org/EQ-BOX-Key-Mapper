plugins {
    kotlin("jvm") version "2.1.21"
    application
}

group = "eqbox"
version = "0.1.0-SNAPSHOT"

repositories {
    mavenCentral()
}

dependencies {
    implementation("net.java.dev.jna:jna:5.16.0")
    implementation("net.java.dev.jna:jna-platform:5.16.0")
    implementation("org.slf4j:slf4j-api:2.0.17")
    runtimeOnly("ch.qos.logback:logback-classic:1.5.18")

    testImplementation(kotlin("test"))
    testImplementation(platform("org.junit:junit-bom:5.12.2"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

kotlin {
    jvmToolchain(21)
}

application {
    // Phase 0 spike (specs/001-feasibility-spike). Optional: --args="eqgame.exe"
    mainClass = "app.SpikeMain"
}

tasks.named<JavaExec>("run") {
    // The spike reads the target index from the console.
    standardInput = System.`in`
}

tasks.test {
    useJUnitPlatform {
        // Windows-only tests (@Tag("windows")) run only with -PincludeWindowsTests.
        if (!project.hasProperty("includeWindowsTests")) {
            excludeTags("windows")
        }
    }
}

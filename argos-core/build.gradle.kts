import org.springframework.boot.gradle.plugin.SpringBootPlugin

plugins {
    id("argos.java-conventions")
    alias(libs.plugins.spring.boot)
}

tasks.withType<JavaCompile>().configureEach {
    // The Core runs as its own service, so it can use the current LTS instead of the plugins' Java 21.
    options.release = 25
}

dependencies {
    implementation(platform(SpringBootPlugin.BOM_COORDINATES))
    implementation(project(":argos-protocol"))
    implementation(libs.gson)
    implementation(libs.maxmind.db)
    implementation("org.springframework.boot:spring-boot-starter-websocket")
    implementation("org.springframework.boot:spring-boot-starter-jdbc")
    implementation("org.springframework.boot:spring-boot-starter-flyway")
    // Health checks and Prometheus metrics for operators, on a port of their own (see application.yml).
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    runtimeOnly("io.micrometer:micrometer-registry-prometheus")
    implementation("org.flywaydb:flyway-database-postgresql")
    // Passkeys for the Console.
    implementation(libs.webauthn4j.core)
    // Password hashing only; the Console's login and sessions are Argos' own.
    implementation("org.springframework.security:spring-security-crypto")
    // Refuses Console passwords that are easy to guess.
    implementation(libs.zxcvbn)
    runtimeOnly("org.postgresql:postgresql")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation(project(":argos-common"))
    testImplementation(libs.embedded.postgres)
}

springBoot {
    buildInfo()
}

// The Console (web app) is served by the Core from static/. Building it needs Node.js; leave it out with
// -Pargos.skipConsole=true, e.g. to work on the Core alone. The API works either way.
val skipConsole = providers.gradleProperty("argos.skipConsole").map(String::toBoolean).getOrElse(false)
val console = configurations.create("console") {
    isCanBeConsumed = false
    isCanBeResolved = true
}

dependencies {
    if (!skipConsole) {
        console(project(path = ":argos-console", configuration = "consoleDist"))
    }
}

tasks.processResources {
    from(console) {
        into("static")
    }
}

tasks.bootJar {
    archiveFileName = "argos-core.jar"
}

tasks.jar {
    enabled = false
}

// Core for the load test (see README): embedded PostgreSQL on port 8090 with the servers the simulator plays.
// -PcoreHeap=1g sets the heap, like a small VPS would have.
tasks.register<JavaExec>("loadTestCore") {
    group = "application"
    description = "Starts a Core for the load test with ./gradlew :argos-loadtest:run"
    classpath = sourceSets["test"].runtimeClasspath
    mainClass = "dev.argos.core.LoadTestCoreApplication"
    maxHeapSize = providers.gradleProperty("coreHeap").getOrElse("1g")
    val directory = layout.buildDirectory.dir("loadtest")
    workingDir(directory)
    doFirst {
        directory.get().asFile.mkdirs()
    }
}

// The test sources hold two Cores: the one for the local test network and the one for the load test.
tasks.named<org.springframework.boot.gradle.plugin.ResolveMainClassName>("resolveTestMainClassName") {
    configuredMainClassName = "dev.argos.core.TestArgosCoreApplication"
}

// The dev Core needs little memory; a smaller heap leaves room for the proxy and the game servers.
tasks.named<JavaExec>("bootTestRun") {
    maxHeapSize = "1g"
    // Without the Console in the Core, `npm run dev` serves it, so links lead there. The plugins still talk to the Core.
    if (skipConsole && !providers.environmentVariable("ARGOS_PUBLIC_URL").isPresent) {
        systemProperty("argos.core.console.public-url", "http://localhost:5173")
        systemProperty("argos.core.console.plugin-url", "ws://localhost:\${server.port}/agent")
    }
}

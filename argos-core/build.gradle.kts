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
    implementation("org.springframework.boot:spring-boot-starter-websocket")
    implementation("org.springframework.boot:spring-boot-starter-jdbc")
    implementation("org.springframework.boot:spring-boot-starter-flyway")
    implementation("org.flywaydb:flyway-database-postgresql")
    runtimeOnly("org.postgresql:postgresql")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation(project(":argos-common"))
    testImplementation(libs.embedded.postgres)
}

springBoot {
    buildInfo()
}

tasks.bootJar {
    archiveFileName = "argos-core.jar"
}

tasks.jar {
    enabled = false
}

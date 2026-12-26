plugins {
    id("argos.java-conventions")
    alias(libs.plugins.shadow)
    alias(libs.plugins.run.velocity)
}

tasks.withType<JavaCompile>().configureEach {
    // Velocity 4 itself requires Java 25.
    options.release = 25
}

dependencies {
    compileOnly(libs.velocity.api)
    annotationProcessor(libs.velocity.api)
    implementation(project(":argos-gateway-common"))
}

// @Plugin needs the version as a compile-time constant.
val generateBuildInfo = tasks.register("generateBuildInfo") {
    val version = project.version.toString()
    val outputDirectory = layout.buildDirectory.dir("generated/sources/buildInfo/java")
    inputs.property("version", version)
    outputs.dir(outputDirectory)
    doLast {
        val file = outputDirectory.get().file("dev/argos/gateway/velocity/BuildInfo.java").asFile
        file.parentFile.mkdirs()
        file.writeText(
            """
            |package dev.argos.gateway.velocity;
            |
            |final class BuildInfo {
            |
            |    static final String VERSION = "$version";
            |
            |    private BuildInfo() {
            |    }
            |}
            |""".trimMargin()
        )
    }
}

sourceSets.main {
    java.srcDir(generateBuildInfo)
}

tasks.shadowJar {
    archiveBaseName = "Argos-Velocity"
    archiveClassifier = ""
}

tasks.assemble {
    dependsOn(tasks.shadowJar)
}

// Local test network, see README.md.
tasks.runVelocity {
    dependsOn(":prepareDevNetwork")
    velocityVersion(libs.versions.velocity.get())
    runDirectory = rootProject.layout.projectDirectory.dir("run/proxy")
    // LuckPerms on the test proxy, to try roles from permission nodes (argos.role.*). From Modrinth, because
    // download.luckperms.net only keeps the newest builds.
    downloadPlugins {
        modrinth("luckperms", "v5.5.95-velocity")
    }
}

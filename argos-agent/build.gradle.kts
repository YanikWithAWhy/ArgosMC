import xyz.jpenilla.runpaper.task.RunServer

plugins {
    id("argos.java-conventions")
    alias(libs.plugins.shadow)
    alias(libs.plugins.run.paper)
}

dependencies {
    compileOnly(libs.spigot.api)
    // Optional at runtime: the bridge is only loaded when Grim is installed.
    compileOnly(libs.grim.api) {
        isTransitive = false
    }
    // The packet layer of the own checks, shipped inside the Agent jar under its own package (see shadowJar).
    implementation(libs.packetevents.spigot)
    implementation(project(":argos-common"))
    implementation(project(":argos-api"))
    testImplementation(libs.gson)
    testImplementation(libs.spigot.api)
}

tasks.processResources {
    val properties = mapOf("version" to project.version.toString())
    inputs.properties(properties)
    filesMatching("plugin.yml") {
        expand(properties)
    }
}

tasks.shadowJar {
    archiveBaseName = "Argos-Agent"
    archiveClassifier = ""
    // Own copies under Argos' package: no clash with a PacketEvents plugin, Grim's copy, or Paper's Adventure.
    relocate("com.github.retrooper.packetevents", "dev.argos.libs.packetevents.api")
    relocate("io.github.retrooper.packetevents", "dev.argos.libs.packetevents.impl")
    relocate("net.kyori", "dev.argos.libs.kyori")
    mergeServiceFiles()
}

tasks.assemble {
    dependsOn(tasks.shadowJar)
}

// Local test network, see README.md. Both servers sit behind the Velocity proxy of :argos-gateway-velocity.
val devMinecraftVersion = "26.3"
val devNetwork = rootProject.layout.projectDirectory.dir("run")

tasks.runServer {
    dependsOn(":prepareDevNetwork")
    minecraftVersion(devMinecraftVersion)
    runDirectory = devNetwork.dir("lobby")
}

tasks.register<RunServer>("runSurvival") {
    group = "run paper"
    dependsOn(":prepareDevNetwork")
    minecraftVersion(devMinecraftVersion)
    runDirectory = devNetwork.dir("survival")
    pluginJars(tasks.shadowJar.flatMap { it.archiveFile })
}

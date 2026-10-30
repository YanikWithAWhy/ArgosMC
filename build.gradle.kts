import java.nio.file.Files

tasks.register("acceptMinecraftEula") {
    group = "argos"
    description = "Accepts the Minecraft EULA (https://aka.ms/MinecraftEULA) for the local test servers. " +
        "Only run this if you agree to it."
    val servers = listOf("lobby", "survival").map { layout.projectDirectory.dir("run/$it") }
    doLast {
        servers.forEach { server ->
            val eula = server.file("eula.txt").asFile
            eula.parentFile.mkdirs()
            eula.writeText("# Accepted with ./gradlew acceptMinecraftEula, see https://aka.ms/MinecraftEULA\neula=true\n")
        }
        println("Minecraft EULA accepted for the test servers in run/lobby and run/survival.")
    }
}

tasks.register("prepareDevNetwork") {
    group = "argos"
    description = "Copies the configs of the local test network from dev/ into run/, keeping files that already exist."
    val templates = layout.projectDirectory.dir("dev")
    val target = layout.projectDirectory.dir("run")
    inputs.dir(templates)
    doLast {
        val source = templates.asFile.toPath()
        Files.walk(source).use { paths ->
            paths.filter(Files::isRegularFile).forEach { file ->
                val destination = target.asFile.toPath().resolve(source.relativize(file))
                if (Files.notExists(destination)) {
                    Files.createDirectories(destination.parent)
                    Files.copy(file, destination)
                }
            }
        }
    }
}

tasks.register<Zip>("releaseZip") {
    group = "argos"
    description = "Packs the installation package: the Core for Docker Compose, the plugins and INSTALL.md, into " +
        "build/release."
    val version = project.version.toString()
    archiveFileName = "argos-$version.zip"
    destinationDirectory = layout.buildDirectory.dir("release")
    into("argos-$version")
    from("deploy/release") {
        exclude("Dockerfile")
    }
    from("deploy/release/Dockerfile") {
        into("core")
    }
    from(project(":argos-core").tasks.named("bootJar")) {
        into("core")
    }
    from(project(":argos-agent").tasks.named("shadowJar")) {
        into("plugins")
        rename { "Argos-Agent.jar" }
    }
    from(project(":argos-gateway-velocity").tasks.named("shadowJar")) {
        into("plugins")
        rename { "Argos-Velocity.jar" }
    }
    from(project(":argos-gateway-bungee").tasks.named("shadowJar")) {
        into("plugins")
        rename { "Argos-BungeeCord.jar" }
    }
}

import java.nio.file.Files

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

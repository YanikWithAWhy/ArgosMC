plugins {
    id("argos.java-conventions")
    alias(libs.plugins.shadow)
}

dependencies {
    compileOnly(libs.bungeecord.api)
    implementation(project(":argos-gateway-common"))
}

tasks.processResources {
    val properties = mapOf("version" to project.version.toString())
    inputs.properties(properties)
    filesMatching("bungee.yml") {
        expand(properties)
    }
}

tasks.shadowJar {
    archiveBaseName = "Argos-BungeeCord"
    archiveClassifier = ""
}

tasks.assemble {
    dependsOn(tasks.shadowJar)
}

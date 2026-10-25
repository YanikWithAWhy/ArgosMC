plugins {
    id("argos.java-conventions")
    application
}

dependencies {
    implementation(project(":argos-common"))
    implementation(libs.gson)
}

application {
    mainClass = "dev.argos.loadtest.LoadSimulator"
    applicationDefaultJvmArgs = listOf("-Xmx768m")
}

tasks.named<JavaExec>("run") {
    // Reports land next to the module's other build output.
    workingDir = layout.buildDirectory.get().asFile.also { it.mkdirs() }
}

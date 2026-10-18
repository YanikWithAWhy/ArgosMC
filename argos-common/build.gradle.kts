plugins {
    id("argos.java-conventions")
}

dependencies {
    api(project(":argos-protocol"))
    // Optional at runtime: Bedrock details are only read when Floodgate is installed.
    compileOnly(libs.floodgate.api)
    testRuntimeOnly(libs.gson)
}

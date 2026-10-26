plugins {
    id("argos.java-conventions")
}

dependencies {
    api(project(":argos-protocol"))
    // Optional at runtime: Bedrock details are only read when Floodgate is installed.
    compileOnly(libs.floodgate.api)
    // Optional at runtime: offline staff are only checked when LuckPerms is installed.
    compileOnly(libs.luckperms.api)
    testRuntimeOnly(libs.gson)
}

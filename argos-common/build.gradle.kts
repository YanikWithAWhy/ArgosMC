plugins {
    id("argos.java-conventions")
}

dependencies {
    api(project(":argos-protocol"))
    testRuntimeOnly(libs.gson)
}

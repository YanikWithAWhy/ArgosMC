plugins {
    id("argos.java-conventions")
}

dependencies {
    api(project(":argos-common"))
    testRuntimeOnly(libs.gson)
}

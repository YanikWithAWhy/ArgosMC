plugins {
    id("argos.java-conventions")
}

dependencies {
    // Every platform ships Gson, so the plugins must not bundle their own copy.
    compileOnlyApi(libs.gson)
    testRuntimeOnly(libs.gson)
}

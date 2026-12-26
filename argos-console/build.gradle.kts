// The Console is a Vite + React app built with npm. This project only hands the build to Gradle, so that
// ./gradlew build puts the Console into the Core's jar. Requires Node.js 22.22 or newer.
plugins {
    base
}

val npm = if (System.getProperty("os.name").lowercase().contains("windows")) "npm.cmd" else "npm"

val npmCi = tasks.register<Exec>("npmCi") {
    group = "build"
    description = "Installs the Console's dependencies exactly as locked, without running install scripts."
    inputs.files("package.json", "package-lock.json", ".npmrc")
    outputs.dir("node_modules")
    commandLine(npm, "ci", "--no-audit", "--no-fund")
}

val buildConsole = tasks.register<Exec>("buildConsole") {
    group = "build"
    description = "Type-checks and bundles the Console into dist/."
    dependsOn(npmCi)
    inputs.dir("src")
    inputs.dir("public")
    inputs.files("index.html", "vite.config.ts", "tsconfig.json", "package-lock.json")
    outputs.dir("dist")
    commandLine(npm, "run", "build")
}

val consoleDist = configurations.create("consoleDist") {
    isCanBeConsumed = true
    isCanBeResolved = false
}

artifacts {
    add(consoleDist.name, layout.projectDirectory.dir("dist")) {
        builtBy(buildConsole)
    }
}

tasks.assemble {
    dependsOn(buildConsole)
}

tasks.clean {
    delete("dist")
}

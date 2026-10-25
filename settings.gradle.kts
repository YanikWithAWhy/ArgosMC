pluginManagement {
    includeBuild("build-logic")
    repositories {
        gradlePluginPortal()
    }
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.PREFER_SETTINGS)
    repositories {
        mavenCentral()
        maven("https://hub.spigotmc.org/nexus/content/repositories/snapshots/") {
            name = "spigot"
        }
        maven("https://repo.papermc.io/repository/maven-public/") {
            name = "papermc"
        }
        maven("https://repo.opencollab.dev/main/") {
            name = "opencollab"
        }
        maven("https://repo.codemc.io/repository/maven-releases/") {
            name = "codemc"
            content {
                includeGroup("com.github.retrooper")
            }
        }
        maven("https://repo.grim.ac/snapshots") {
            name = "grim"
            content {
                includeGroup("ac.grim.grimac")
            }
        }
    }
}

rootProject.name = "argos"

include(
    "argos-api",
    "argos-protocol",
    "argos-common",
    "argos-agent",
    "argos-gateway-common",
    "argos-gateway-velocity",
    "argos-gateway-bungee",
    "argos-core",
    "argos-console",
    "argos-loadtest",
)

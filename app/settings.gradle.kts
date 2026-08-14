import java.util.Properties

pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

fun githubProperty(key: String): String? {
    val props = Properties()
    val file = file("github.properties")
    if (file.exists()) {
        file.inputStream().use { props.load(it) }
    }
    return props.getProperty(key)
        ?: providers.gradleProperty(key).orNull
        ?: System.getenv(key.replace(Regex("([a-z])([A-Z])"), "$1_$2").uppercase())
}

val ghUsername = githubProperty("ghUsername")
val ghAccessToken = githubProperty("ghAccessToken")

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // The One UI design library and its sesl* dependencies are published to
        // GitHub Packages. A token with the "read:packages" scope is required.
        if (ghUsername != null && ghAccessToken != null) {
            maven {
                url = uri("https://maven.pkg.github.com/tribalfs/sesl-androidx")
                credentials {
                    username = ghUsername
                    password = ghAccessToken
                }
            }
            maven {
                url = uri("https://maven.pkg.github.com/tribalfs/sesl-material-components-android")
                credentials {
                    username = ghUsername
                    password = ghAccessToken
                }
            }
            maven {
                url = uri("https://maven.pkg.github.com/tribalfs/oneui-design")
                credentials {
                    username = ghUsername
                    password = ghAccessToken
                }
            }
        }
    }
}

rootProject.name = "Paddington"
include(":app")

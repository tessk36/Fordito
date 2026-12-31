pluginManagement {
    // A LiteRT-LM 0.21 Java 25-ös osztályfájlokat szállít; az AGP 8.9 saját D8-a ezt még nem olvassa.
    buildscript {
        repositories { google(); mavenCentral() }
        dependencies { classpath("com.android.tools:r8:9.1.31") }
    }
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven("https://alphacephei.com/maven/")
        maven("https://jitpack.io")
    }
}
rootProject.name = "OraJegyzet"
include(":app")
include(":whispercore")

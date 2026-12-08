rootProject.name = "aether"

pluginManagement {
    repositories {
        maven {
            name = "KtorBatterypackMaven"
            url = uri("https://repo.repsy.io/ktor-batterypack/maven")
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        maven {
            name = "KtorBatterypackMaven"
            url = uri("https://repo.repsy.io/ktor-batterypack/maven")
        }
        mavenCentral()
    }
    versionCatalogs {
        create("batterypackLibs").from("io.github.ktor_batterypack:ktor-batterypack-versions-catalog:0.0.15-alpha")
        create("ktorLibs").from("io.ktor:ktor-version-catalog:3.6.0")
    }
}

pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "zllcy-music-android"

include(":app")
// 与桌面端共用同一份纯 Java 核心源码，无需单独发布产物。
include(":core")
project(":core").projectDir = file("../core")

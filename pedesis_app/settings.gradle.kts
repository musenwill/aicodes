pluginManagement {
    // Google's Maven repository (maven.google.com) is unreachable from
    // mainland China, so the Aliyun mirrors serve the same artifacts.
    // Swap them for google() / mavenCentral() / gradlePluginPortal() elsewhere.
    repositories {
        maven("https://maven.aliyun.com/repository/google")
        maven("https://maven.aliyun.com/repository/central")
        maven("https://maven.aliyun.com/repository/gradle-plugin")
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        maven("https://maven.aliyun.com/repository/google")
        maven("https://maven.aliyun.com/repository/central")
    }
}

rootProject.name = "pedesis"
include(":app")

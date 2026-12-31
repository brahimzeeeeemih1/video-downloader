pluginManagement {
    repositories {
        maven { url = uri("/home/hatch/workspace/tools/m2/repository") }
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        maven { url = uri("/home/hatch/workspace/tools/m2/repository") }
        google()
        mavenCentral()
    }
}
rootProject.name = "VideoDownloader"
include(":app")

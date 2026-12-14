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

rootProject.name = "ReligionReader"
// -PdesktopOnly=true builds just the Mac app, on a machine without the Android SDK.
if (providers.gradleProperty("desktopOnly").orNull != "true") include(":app")
// The macOS app (Compose for Desktop). It compiles the same screens as :app; see desktop/README.md.
include(":desktop")

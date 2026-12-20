rootProject.name = "osm-voice-notes"
enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

pluginManagement {
    includeBuild("build-logic")
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}

include(":androidApp")
include(":composeApp")
include(":core:model")
include(":core:database")
include(":core:network")
include(":core:platform")
include(":core:ui")
include(":core:testing")
include(":feature:capture")
include(":feature:review")
include(":feature:map")
include(":feature:auth")
include(":feature:settings")

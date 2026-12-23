plugins {
    id("osm.kmp.library")
}

android {
    namespace = "org.osm.voicenotes.core.testing"
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(projects.core.model)
            api(projects.core.database)
            api(projects.core.platform)
            api(projects.core.network)
            api(libs.kotlinx.coroutines.core)
            api(libs.kotlinx.coroutines.test)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
        }
    }
}

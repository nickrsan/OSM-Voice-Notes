plugins {
    id("osm.kmp.library")
    alias(libs.plugins.kotlinSerialization)
}

android {
    namespace = "org.osm.voicenotes.core.model"
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(libs.kotlinx.datetime)
            api(libs.kotlinx.serialization.json)
            api(libs.kotlinx.coroutines.core)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
        }
    }
}

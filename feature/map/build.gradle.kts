plugins {
    id("osm.kmp.feature")
}

android {
    namespace = "org.osm.voicenotes.feature.map"
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(projects.core.model)
            api(projects.core.ui)
            implementation(projects.core.platform)
            implementation(libs.kotlinx.coroutines.core)
        }
        androidMain.dependencies {
            implementation(libs.maplibre.android)
            implementation(libs.okhttp)
            implementation(libs.androidx.lifecycle.runtime.compose)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}

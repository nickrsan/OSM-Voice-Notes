plugins {
    id("osm.kmp.feature")
}

android {
    namespace = "org.osm.voicenotes.core.ui"
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(projects.core.model)
            api(compose.runtime)
            api(compose.foundation)
            api(compose.material3)
            api(compose.ui)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
        }
    }
}

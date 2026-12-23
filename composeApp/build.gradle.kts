plugins {
    id("osm.kmp.feature")
}

android {
    namespace = "org.osm.voicenotes.composeapp"
}

kotlin {
    listOf(
        iosX64(),
        iosArm64(),
        iosSimulatorArm64()
    ).forEach { iosTarget ->
        iosTarget.binaries.framework {
            baseName = "ComposeApp"
            isStatic = true
        }
    }

    sourceSets {
        commonMain.dependencies {
            api(projects.core.model)
            api(projects.core.database)
            api(projects.core.platform)
            api(projects.core.network)
            api(projects.core.ui)
            api(projects.feature.capture)
            api(projects.feature.review)
            api(projects.feature.map)
            api(projects.feature.auth)
            api(projects.feature.settings)
            implementation(libs.androidx.lifecycle.viewmodel)
            implementation(libs.androidx.lifecycle.runtime.compose)
        }
        androidMain.dependencies {
            // BackHandler for the system back gesture.
            implementation(libs.androidx.activity.compose)
        }
        commonTest.dependencies {
            implementation(projects.core.testing)
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}

import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

kotlin {
    androidTarget {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_21)
        }
    }
    sourceSets {
        androidMain.dependencies {
            implementation(projects.composeApp)
            implementation(projects.core.model)
            implementation(projects.core.database)
            implementation(projects.core.platform)
            implementation(projects.core.network)
            implementation(projects.core.ui)
            implementation(projects.feature.capture)
            implementation(projects.feature.review)
            implementation(projects.feature.map)
            implementation(projects.feature.auth)
            implementation(projects.feature.settings)
            implementation(libs.androidx.core.ktx)
            implementation(libs.androidx.activity.compose)
            implementation(libs.androidx.work.runtime.ktx)
            implementation(libs.androidx.glance.appwidget)
            implementation(libs.androidx.glance.material3)
            implementation(libs.androidx.browser)
        }
        val androidUnitTest by getting {
            dependencies {
                implementation(projects.core.testing)
                implementation(libs.kotlin.test)
                implementation(libs.junit)
                implementation(libs.kotlinx.coroutines.test)
                implementation(libs.androidx.test.core)
                implementation(libs.androidx.test.junit)
                implementation(libs.androidx.work.testing)
                implementation(libs.robolectric)
                implementation(libs.androidx.compose.ui.test.junit4)
            }
        }
    }
}

dependencies {
    // The empty activity that Compose UI tests render into (debug builds only).
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}

android {
    namespace = "org.osm.voicenotes.android"
    compileSdk = 35

    defaultConfig {
        applicationId = "org.osm.voicenotes.android"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
    }

    signingConfigs {
        create("releaseSigning") {
            val keystorePath = System.getenv("ANDROID_KEYSTORE_PATH")
            if (!keystorePath.isNullOrBlank() && file(keystorePath).exists()) {
                storeFile = file(keystorePath)
                storePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("ANDROID_KEY_ALIAS")
                keyPassword = System.getenv("ANDROID_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        getByName("debug") {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        getByName("release") {
            isMinifyEnabled = false
            // Use production keystore when provided via CI secrets; otherwise fall back
            // to the debug signing key so assembleRelease produces an installable APK out of the box.
            val releaseSign = signingConfigs.getByName("releaseSigning")
            signingConfig = if (releaseSign.storeFile != null) {
                releaseSign
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }

    sourceSets["main"].apply {
        manifest.srcFile("src/main/AndroidManifest.xml")
        res.srcDirs("src/main/res")
        kotlin.srcDirs("src/main/kotlin")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.isReturnDefaultValues = true
    }
}

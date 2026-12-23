import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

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

// The git-ignored local.properties file of a developer's own machine; absent in CI.
val localProperties = Properties().apply {
    val propertiesFile = rootProject.file("local.properties")
    if (propertiesFile.exists()) propertiesFile.inputStream().use { load(it) }
}

/**
 * The OpenStreetMap OAuth client ID called [name], as a Java string literal for `BuildConfig`.
 * An environment variable (set from a repository secret in GitHub Actions) wins over
 * `local.properties`. Without either the value is empty and the app says sign-in is not set up.
 */
fun oauthClientIdLiteral(name: String): String {
    val fromEnvironment = System.getenv(name)?.trim().orEmpty()
    val clientId = fromEnvironment.ifEmpty { localProperties.getProperty(name)?.trim().orEmpty() }
    // The value is pasted into generated source code, so refuse anything that is not an ID.
    // The message deliberately leaves the value out of the build log.
    require(clientId.all { it.isLetterOrDigit() || it == '-' || it == '_' }) {
        "$name may only contain letters, digits, '-' and '_'"
    }
    return "\"$clientId\""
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

        listOf("OSM_SANDBOX_OAUTH_CLIENT_ID", "OSM_PRODUCTION_OAUTH_CLIENT_ID").forEach { name ->
            buildConfigField("String", name, oauthClientIdLiteral(name))
        }
    }

    buildFeatures {
        buildConfig = true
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

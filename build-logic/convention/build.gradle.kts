plugins {
    `kotlin-dsl`
}

group = "org.osm.voicenotes.buildlogic"

java {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    compileOnly(libs.kotlin.gradlePlugin)
    compileOnly(libs.android.gradlePlugin)
    compileOnly(libs.compose.gradlePlugin)
    compileOnly(libs.kotlin.compose.compilerPlugin)
}

gradlePlugin {
    plugins {
        register("kmpLibrary") {
            id = "osm.kmp.library"
            implementationClass = "org.osm.voicenotes.buildlogic.KmpLibraryConventionPlugin"
        }
        register("kmpFeature") {
            id = "osm.kmp.feature"
            implementationClass = "org.osm.voicenotes.buildlogic.KmpFeatureConventionPlugin"
        }
    }
}

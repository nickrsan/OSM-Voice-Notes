import org.gradle.api.tasks.Sync
import org.gradle.api.tasks.testing.Test
import org.gradle.process.CommandLineArgumentProvider
import java.io.File

plugins {
    id("osm.kmp.library")
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
}

android {
    namespace = "org.osm.voicenotes.core.database"
}

room {
    schemaDirectory("$projectDir/schemas")
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(projects.core.model)
            implementation(libs.room.runtime)
            implementation(libs.sqlite.bundled)
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.serialization.json)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutines.test)
            implementation(libs.turbine)
        }
    }
}

// Android unit tests (`testDebugUnitTest`) execute on the host JVM, while Android target
// resolution selects the `sqlite-bundled-android` AAR (which only bundles Android device `.so`
// binaries and delegates to `System.loadLibrary("sqliteJni")` on the JVM).
// To ensure Room KMP + `BundledSQLiteDriver` tests run out-of-the-box on GitHub Actions and
// developer machines across Linux, macOS, and Windows, we resolve `sqlite-bundled-jvm`, extract
// the matching host native binary into `build/sqlite-jni/`, and pass it via `-Djava.library.path`.
val sqliteJvmNatives by configurations.creating {
    isCanBeConsumed = false
    isCanBeResolved = true
    isTransitive = false
}

dependencies {
    add("kspAndroid", libs.room.compiler)
    add("kspIosX64", libs.room.compiler)
    add("kspIosArm64", libs.room.compiler)
    add("kspIosSimulatorArm64", libs.room.compiler)
    sqliteJvmNatives(libs.sqlite.bundled.jvm)
}

fun resolveSqliteHostNativeFolder(): String {
    val osName = System.getProperty("os.name").lowercase()
    val osArch = System.getProperty("os.arch").lowercase()
    val osPrefix = when {
        osName.contains("linux") -> "linux"
        osName.contains("mac") || osName.contains("darwin") -> "osx"
        osName.contains("win") -> "windows"
        else -> "linux"
    }
    val archSuffix = when {
        osArch.contains("aarch64") || osArch.contains("arm64") -> "arm64"
        else -> "x64"
    }
    return "${osPrefix}_${archSuffix}"
}

val sqliteHostNativeFolder = resolveSqliteHostNativeFolder()
val sqliteJniOutputDir = layout.buildDirectory.dir("sqlite-jni/$sqliteHostNativeFolder")

val extractSqliteJniForUnitTest by tasks.registering(Sync::class) {
    from(
        sqliteJvmNatives.elements.map { jars ->
            jars.map { jar ->
                zipTree(jar.asFile).matching {
                    include("natives/$sqliteHostNativeFolder/*")
                }
            }
        }
    )
    eachFile {
        // Flatten `natives/<os>_<arch>/<lib>` directly into the output directory.
        path = name
    }
    includeEmptyDirs = false
    into(sqliteJniOutputDir)
}

tasks.withType<Test>().configureEach {
    dependsOn(extractSqliteJniForUnitTest)
    jvmArgumentProviders.add(
        CommandLineArgumentProvider {
            val nativeDirPath = sqliteJniOutputDir.get().asFile.absolutePath
            val existingLibPath = System.getProperty("java.library.path").orEmpty()
            val combinedLibPath = if (existingLibPath.isNotBlank()) {
                "$nativeDirPath${File.pathSeparator}$existingLibPath"
            } else {
                nativeDirPath
            }
            listOf("-Djava.library.path=$combinedLibPath")
        }
    )
}

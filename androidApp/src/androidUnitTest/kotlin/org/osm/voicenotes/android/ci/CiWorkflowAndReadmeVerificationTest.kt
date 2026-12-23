package org.osm.voicenotes.android.ci

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Verifies that the repository's root `README.md` and GitHub Actions CI/CD workflow
 * configurations (`pr-build-and-test.yml` and `release-apk.yml`) are present and maintain
 * required build, test, APK attachment, and OpenStreetMap Sandbox safety invariants.
 */
class CiWorkflowAndReadmeVerificationTest {

    /**
     * Resolves the repository root directory whether Gradle executes tests from `:androidApp`
     * or the root workspace directory.
     */
    private fun resolveRepoRoot(): File {
        val currentDir = File(System.getProperty("user.dir") ?: ".")
        return if (File(currentDir, "settings.gradle.kts").exists()) {
            currentDir
        } else {
            currentDir.parentFile ?: currentDir
        }
    }

    @Test
    fun `README exists and covers both user and developer getting started guides`() {
        val repoRoot = resolveRepoRoot()
        val readmeFile = File(repoRoot, "README.md")
        assertTrue(readmeFile.exists(), "Expected root README.md to exist at ${readmeFile.absolutePath}")

        val content = readmeFile.readText()
        assertTrue(content.contains("## Getting Started for Users"), "README must include user onboarding section")
        assertTrue(content.contains("## Getting Started for Developers"), "README must include developer onboarding section")
        assertTrue(content.contains("JDK 21"), "README must document JDK 21 prerequisite")
        assertTrue(content.contains("./gradlew :androidApp:assembleDebug"), "README must document building the debug APK")
        assertTrue(content.contains("./gradlew testDebugUnitTest"), "README must document running unit tests")
        assertTrue(content.contains("wiki.openstreetmap.org"), "README must reference OSM Wiki guidance for AI tagging")
    }

    @Test
    fun `PR GitHub Action workflow builds and tests app on pull_request with sandbox safety`() {
        val repoRoot = resolveRepoRoot()
        val prWorkflow = File(repoRoot, ".github/workflows/pr-build-and-test.yml")
        assertTrue(prWorkflow.exists(), "Expected PR workflow at ${prWorkflow.absolutePath}")

        val content = prWorkflow.readText()
        assertTrue(content.contains("pull_request:"), "PR workflow must trigger on pull_request")
        assertTrue(content.contains("actions/checkout@v7"), "PR workflow must use actions/checkout@v7 for SHA-256 Git repository compatibility")
        assertTrue(content.contains("actions/setup-java@v5"), "PR workflow must use actions/setup-java@v5")
        assertTrue(content.contains("java-version: '21'"), "PR workflow must configure JDK 21")
        assertTrue(content.contains("FORCE_JAVASCRIPT_ACTIONS_TO_NODE24: 'true'"), "PR workflow must opt into Node 24 for JavaScript actions")
        assertTrue(content.contains("OSM_DEFAULT_ENVIRONMENT: SANDBOX"), "PR workflow must enforce OSM Sandbox environment")
        assertTrue(content.contains("./gradlew testDebugUnitTest"), "PR workflow must execute testDebugUnitTest")
        assertTrue(content.contains("./gradlew :androidApp:assembleDebug"), "PR workflow must assemble the debug APK")
        assertTrue(content.contains("actions/upload-artifact@v4"), "PR workflow must upload test reports and debug APK artifacts")
    }

    @Test
    fun `Release GitHub Action workflow builds and attaches APK on push to release branch`() {
        val repoRoot = resolveRepoRoot()
        val releaseWorkflow = File(repoRoot, ".github/workflows/release-apk.yml")
        assertTrue(releaseWorkflow.exists(), "Expected release workflow at ${releaseWorkflow.absolutePath}")

        val content = releaseWorkflow.readText()
        assertTrue(content.contains("branches:\n      - release"), "Release workflow must trigger on merge/push to the 'release' branch")
        assertTrue(content.contains("actions/checkout@v7"), "Release workflow must use actions/checkout@v7 for SHA-256 Git repository compatibility")
        assertTrue(content.contains("actions/setup-java@v5"), "Release workflow must use actions/setup-java@v5")
        assertTrue(content.contains("java-version: '21'"), "Release workflow must configure JDK 21")
        assertTrue(content.contains("FORCE_JAVASCRIPT_ACTIONS_TO_NODE24: 'true'"), "Release workflow must opt into Node 24 for JavaScript actions")
        assertTrue(!content.contains("if: \${{ secrets."), "Release workflow must not reference secrets directly inside step-level if: conditions")
        assertTrue(content.contains(":androidApp:assembleRelease"), "Release workflow must assemble the release APK")
        assertTrue(content.contains("actions/upload-artifact@v4"), "Release workflow must attach APK artifacts to the workflow run")
        assertTrue(content.contains("softprops/action-gh-release@v2"), "Release workflow must attach APK files to a GitHub Release")
    }

    @Test
    fun `Both workflows compile the two OAuth client IDs in from repository secrets`() {
        val repoRoot = resolveRepoRoot()
        val buildScript = File(repoRoot, "androidApp/build.gradle.kts").readText()

        for (name in listOf("OSM_SANDBOX_OAUTH_CLIENT_ID", "OSM_PRODUCTION_OAUTH_CLIENT_ID")) {
            assertTrue(buildScript.contains("\"$name\""), "The Android build must read $name")
            for (workflow in listOf("pr-build-and-test.yml", "release-apk.yml")) {
                val content = File(repoRoot, ".github/workflows/$workflow").readText()
                assertTrue(
                    content.contains("$name: \${{ secrets.$name }}"),
                    "$workflow must pass the $name repository secret to the build"
                )
            }
        }
    }

    @Test
    fun `Database Gradle module extracts host sqlite-bundled-jvm natives for unit tests`() {
        val repoRoot = resolveRepoRoot()
        val databaseBuildFile = File(repoRoot, "core/database/build.gradle.kts")
        assertTrue(databaseBuildFile.exists(), "Expected core/database/build.gradle.kts to exist")

        val content = databaseBuildFile.readText()
        assertTrue(content.contains("sqlite.bundled.jvm"), "Database module must resolve sqlite-bundled-jvm for host unit tests")
        assertTrue(content.contains("extractSqliteJniForUnitTest"), "Database module must register extractSqliteJniForUnitTest task")
        assertTrue(content.contains("-Djava.library.path="), "Database module must configure java.library.path for host JVM unit tests")
    }
}

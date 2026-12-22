# CI/CD Workflows & Release APK Packaging

This document describes the automated GitHub Actions pipelines configured for **OpenStreetMap Voice Notes** in `.github/workflows/`, including how pull requests are built and tested (with runner approval for secrets) and how release APKs are built and attached upon merging to the `release` branch.

---

## 1. Pull Request Verification (`.github/workflows/pr-build-and-test.yml`)

### Trigger
The `PR Build and Test` workflow triggers automatically on `pull_request` events (`opened`, `synchronize`, `reopened`, and `ready_for_review`).

### Pipeline Steps
1. **Checkout & Toolchain**: Checks out the PR head commit (`actions/checkout@v7`), provisions **JDK 21 (Eclipse Temurin)** via `actions/setup-java@v4`, enables Gradle build/dependency caching via `gradle/actions/setup-gradle@v4`, and sets `FORCE_JAVASCRIPT_ACTIONS_TO_NODE24: 'true'`.
2. **Automated Test Suite (`testDebugUnitTest`)**: Runs all unit, Room KMP (`BundledSQLiteDriver`) database integration (with `core/database/build.gradle.kts` automatically unpacking `androidx.sqlite:sqlite-bundled-jvm` host JNI binaries into `build/sqlite-jni/` and passing `-Djava.library.path`), Ktor `MockEngine` OSM API & OAuth 2.0 PKCE, ViewModel, and end-to-end tests across all `:core:*`, `:feature:*`, `:composeApp`, and `:androidApp` modules.
3. **Debug APK Compilation (`:androidApp:assembleDebug`)**: Verifies that the Android application compiles and packages cleanly.
4. **Artifact Publishing**:
   - Uploads JUnit XML and HTML test reports (`pr-test-reports-<pr_number>`) even when a test fails (`if: always()`).
   - Uploads the compiled debug APK (`osm-voice-notes-pr-<pr_number>-debug-apk`) so reviewers can sideload and test PR builds directly.

### Runner Approval & Secrets Handling
- **Least-Privilege Token**: The workflow declares `permissions: contents: read` so untrusted pull requests cannot mutate repository state or releases.
- **OpenStreetMap Sandbox Safety**: Sets `OSM_DEFAULT_ENVIRONMENT: SANDBOX` to guarantee no automated PR run ever contacts production `https://api.openstreetmap.org`.
- **Maintainer Runner Approval**:
  - In **GitHub Repository Settings -> Actions -> General -> Fork pull request workflows from outside collaborators**, enable **"Require approval for all outside collaborators"** (or *"Require approval for first-time contributors"*).
  - If optional secrets (such as `OSM_SANDBOX_OAUTH_CLIENT_ID`) are stored inside a protected GitHub Environment with required reviewers, GitHub holds the workflow run until a maintainer approves the runner.
  - Because all tests use deterministic fakes in `:core:testing` and Ktor `MockEngine`, the build and test steps also succeed when secrets are empty or omitted.

---

## 2. Release Branch APK Packaging (`.github/workflows/release-apk.yml`)

### Trigger
The `Build and Attach APK on Release Branch Merge` workflow triggers whenever a pull request is merged (or commits are pushed) to the `release` branch (`on: push: branches: [ release ]`), or manually via `workflow_dispatch`.

### Pipeline Steps
1. **Verification Suite**: Runs `./gradlew testDebugUnitTest --no-daemon` prior to packaging to ensure no broken build is released.
2. **Optional Keystore Signing**:
   - If `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, and `ANDROID_KEY_PASSWORD` are configured in GitHub Actions Secrets, the workflow decodes the keystore into `${RUNNER_TEMP}/keystore/release.jks` and signs the release APK using `signingConfigs.releaseSigning` in `androidApp/build.gradle.kts`.
   - If keystore secrets are not yet configured, `androidApp/build.gradle.kts` falls back to the debug signing key so `assembleRelease` still produces an installable `.apk` file without failing the release build.
3. **APK & Checksum Staging**:
   - Copies the compiled release and debug APKs into `dist/osm-voice-notes-release-YYYY.MM.DD-<short-sha>-release.apk` and `-debug.apk`.
   - Generates `dist/SHA256SUMS.txt` containing SHA-256 checksums for integrity verification.
4. **Attaching the APKs**:
   - **Workflow Run Artifact**: Uploads the APKs and `SHA256SUMS.txt` via `actions/upload-artifact@v4` (retained for 90 days on the workflow summary page).
   - **GitHub Release Attachment**: Creates a tagged GitHub Release (`release-YYYY.MM.DD-<short-sha>`) on the `release` branch via `softprops/action-gh-release@v2` with auto-generated release notes and attaches the `.apk` files and `SHA256SUMS.txt`.

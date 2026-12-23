# OpenStreetMap Voice Notes

**OpenStreetMap Voice Notes** is a **Compose Multiplatform (CMP)** application—built for **Android first** and architected for **iOS**—that lets cyclists, pedestrians, drivers, and everyday travelers capture geo-located **OpenStreetMap (OSM) field notes** hands-free while on the move, stage them locally with raw audio and transcribed text, and review or refine them on an interactive map before uploading to OpenStreetMap under their own OSM account.

## LICENSE
All code here is MIT Licensed and is unrestricted. I will add a formal license file soon.

## DOWNLOADS
I have not yet verified much of this codebase - it is 100% AI-generated and I have no Kotlin experience. Consider it alpha quality and only suitable for testers and developers, not for public announcements. You may retrieve an android download from the artifacts on the most recent GitHub Actions run. Releases will come later once I have a stable signing key. Regardless, you must know how to sideload apps onto your device to install the Android app. This is now getting harder to do (thanks Google), so if it has been a while since you've sideloaded, look up a current guide.

The app shows an ability to toggle to the OpenStreetMap production server, but the app is not built with the keys required to support that - this is on purpose. The functionality will be there eventually, but for now, this *should only* be used with the development server (and it works there). Software updates may delete all data at this time - use at your own risk.

## CONTRIBUTING
My preference would be initial contributions take the form of a new issue or discussion to get alignment on features and goals before proceeding to development. After that, pull requests are welcome!

---

## Key Features

### 1. Eyes-Free Voice Capture & Quick Triggers
- **Start by Voice**: Say *"Hey Google, open Record Note"* to open the app's second launcher icon, which starts recording at once. (The assistant opens the app; it does not pass your words to it.)
- **Hybrid Voice Pipeline**:
  - **Shared Text**: If text is shared to the app, it immediately locks high-accuracy GPS coordinates and stages the note locally.
  - **Record, then Transcribe**: From the **Record Note** icon, **Quick Settings Tile**, **Home Screen Widget**, **Launcher App Shortcut**, or **In-App Capture Button**, the **Record** tab or a bottom sheet (`>= 64dp` touch targets) records `.m4a` audio until you tap stop or stop speaking. The text is then transcribed in the background from the saved audio (`SpeechRecognizer`, Android 13+).
- **Moving-User GPS Accuracy Refinement**: Coordinates are locked the moment you begin speaking (not when you review later) and refined throughout the speech window if a higher-accuracy satellite fix arrives. Captures latitude, longitude, horizontal accuracy (`meters`), compass heading (`degrees`), and travel speed (`m/s`).
- **Voice-Activated Hashtags**: Automatically converts spoken phrases like *"hashtag wheelchair"* or *"hashtag streetlamp"* into standard OSM hashtags (`#wheelchair`, `#streetlamp`).

### 2. Interactive Desk Review & Duplicate Prevention
- **Audio Verification**: Listen back to staged `.m4a` voice recordings made in windy, noisy, or driving environments while editing the transcribed text.
- **Interactive MapLibre View & Centred Pin**: Inspect the GPS accuracy circle, slide the map under the centred pin to correct road offset or GPS lag, or use accessible **5-meter North / South / East / West** cardinal nudge buttons.
- **Nearby Open OSM Notes Check**: Automatically queries OpenStreetMap within 150 meters (`GET /api/0.6/notes.json?bbox=...&closed=0`) so you can inspect existing open notes and choose **"Add as Comment to Note #ID"** instead of creating a duplicate note.

### 3. Opt-In On-Device AI Tagging Suggestions & OSM Wiki Guidance
- **100% On-Device Tag Suggestions (Disabled by Default)**: When enabled in **Settings**, the review screen translates your voice note into standard OpenStreetMap `key=value` tag suggestions using a hybrid on-device pipeline (system **Gemini Nano / AICore** or optional downloadable **MediaPipe `.task` SLM** grounded in a bundled **OpenStreetMap Preset & Wiki Catalog**).
- **`wiki.openstreetmap.org` Guidance**: Every suggested preset and `key=value` tag displays community usage guidance and direct links to official [`wiki.openstreetmap.org`](https://wiki.openstreetmap.org/) documentation (`Tag:key=value` and `Key:key`).
- **New Point (`Node`) or Existing `Node` / `Way` / `Relation`**:
  - Create a **new Point (`Node`)** at the refined pin coordinates, or
  - Attach tags to an **existing nearby `Node`, `Way`, or `Relation`** fetched via `GET /api/0.6/map.json?bbox=...` (preserving existing geometry and version).
- **Per-Note Disposition Choice**: Choose on each note whether uploading tags:
  1. **Resolves the whole note** (marks the note `UPLOADED` and cleans up local audio without posting a separate text note),
  2. **Keeps it as a local staged note** (`STAGED_NEEDS_REVIEW` with local audio intact), or
  3. **Also uploads it as a remote OSM Note** via the OpenStreetMap Notes API v0.6.

### 4. OpenStreetMap OAuth 2.0 PKCE, Offline Queue & Privacy
- **OAuth 2.0 with PKCE (`S256`)**: Sign in with your OpenStreetMap account (`write_notes`, `write_api`, `read_prefs`). Supports toggling between the **OSM Development Sandbox** (`master.apis.dev.openstreetmap.org`, default for safe testing) and **OSM Production** (`www.openstreetmap.org`).
- **Offline Upload Queue**: Approve notes even without cell coverage; Android `WorkManager` automatically uploads queued notes with exponential backoff once connectivity returns.
- **Automatic Audio Cleanup**: Raw `.m4a` audio recordings never leave your device and are automatically deleted from local storage as soon as a note is uploaded (or discarded), unless audio retention is explicitly enabled in Settings.

---

## Getting Started for Users

### 1. Installing the App
1. **Download from GitHub Releases**:
   - Visit the repository's **Releases** page (or the latest **Build and Attach APK on Release Branch Merge** workflow run under the **Actions** tab) and download `osm-voice-notes-<tag>-release.apk` (or `-debug.apk`).
2. **Install on Android (Android 8.0 / API 26+)**:
   - Open the downloaded `.apk` file on your Android device and confirm installation.
3. **Grant Permissions on First Capture**:
   - Grant **Location** (*Precise / While using the app*) and **Microphone** permissions when prompted so the app can lock GPS coordinates and record voice notes.

### 2. Connecting Your OpenStreetMap Account
1. Open **OpenStreetMap Voice Notes** and open **Settings > OpenStreetMap account**.
2. Choose your target environment in **Settings** (or on the Account screen):
   - **OSM Development Sandbox (`master.apis.dev.openstreetmap.org`)**: Default for testing without modifying the live public map.
   - **OSM Production (`www.openstreetmap.org`)**: Use when ready to contribute real notes and tags to OpenStreetMap.
3. Tap **Sign in with OpenStreetMap (OAuth 2.0 PKCE)** to authorize your account in the browser and return via `osmvoicenotes://oauth/callback`.

### 3. Capturing a Voice Note in the Field
You can trigger a voice note in these ways:
- **Record Note Icon**: The app installs a second icon, **Record Note**, that starts recording as soon as you tap it.
- **By Voice**: Say *"Hey Google, open Record Note"*, then speak your note after the start tone.
- **Long-Press Shortcut**: Press and hold either app icon and choose **Record note**.
- **Quick Settings Tile**: Swipe down your Android notification shade, tap the pencil/edit icon, and drag the **OSM Voice Note** tile into your active tiles for 1-tap capture from any screen.
- **Home Screen Widget**: Long-press your home screen -> **Widgets** -> add the **OSM Voice Notes** widget to see your staged note badge count and a large microphone trigger button.
- **Record Tab**: Open the app and tap the large record button.

Speak your observation naturally (for example: *"Missing crosswalk on Main Street near the library, hashtag wheelchair"*). The app locks your GPS coordinates immediately, displays the recording time and a level meter, and stages the note locally when you stop. The text appears on the note a little later.

### 4. Reviewing, Refining & Uploading Notes
1. Open the **Notes** tab when you are back at your desk or stopped safely.
2. Each card shows a **GPS Confidence Badge** (`Green <= 10m`, `Amber 10–35m`, `Red > 35m`), capture timestamp, and transcription preview.
3. Tap a note to open the **Desk Review** screen:
   - **Listen & Edit**: Use the audio player bar to play back your original `.m4a` recording and refine the text.
   - **Adjust Location**: Slide the interactive MapLibre map under the centred pin, or tap the arrow buttons to move the pin 5 m north, south, east or west, to align the pin with the exact feature. Tap **Reset** at any time to restore the captured coordinates.
   - **Check Nearby Open Notes**: If an open OSM note already exists within 150m, open the **Nearby open notes** section and select **Comment on #ID** to append your observation rather than filing a duplicate.
   - **Approve & Upload**: Tap **Upload** in the bar at the bottom. If you are offline, the note enters `QUEUED_FOR_UPLOAD` and uploads automatically when internet connectivity returns.

### 5. Using Optional On-Device AI Tagging Suggestions
1. Go to **Settings** and enable **Enable On-Device AI Tag Suggestions** (disabled by default).
2. Select your preferred **On-Device AI Model Mode**:
   - *Hybrid On-Device AI* (System Gemini Nano / AICore + OSM Preset Schema),
   - *Downloaded MediaPipe On-Device Model (`.task`)*, or
   - *Deterministic OSM Preset & Wiki Matcher Only*.
3. Open any staged voice note in **Desk Review**:
   - Inspect the suggested `key=value` tags and tap any **`wiki.openstreetmap.org`** link to read official OSM tagging guidelines.
   - Choose **New Point (`Node`) at Pin** or **Attach to Existing `Node` / `Way` / `Relation`** from nearby map objects.
   - Select whether the tag upload **Resolves the Whole Note**, **Keeps as Local Staged Note**, or **Also Uploads as Remote OSM Note**, then tap **Upload Selected Tags to OSM**.

---

## Getting Started for Developers

### Prerequisites
- **JDK 21** (Eclipse Temurin 21 recommended).
- **Android SDK** with `compileSdk = 35` (`minSdk = 26`, `targetSdk = 35`).
- **Android Studio Ladybug (or newer)** / **IntelliJ IDEA** with Kotlin Multiplatform & Compose Multiplatform plugins.
- *(Optional for iOS target)* **macOS with Xcode 16+** to build the `iosApp` target (`iosArm64`, `iosSimulatorArm64`).

### Repository Structure
The project uses a **Vertical Feature Module** Compose Multiplatform architecture with shared convention plugins in `build-logic/`:

```text
osm-voice-notes/
├── .github/workflows/          # CI/CD workflows (PR build/test & release branch APK packaging)
├── androidApp/                 # Android application entry point, launcher icons, Quick Tile, Glance Widget, WorkManager
├── iosApp/                     # iOS entry point & Siri / AppIntents bridge stub
├── composeApp/                 # Shared Compose Multiplatform navigation host & dependency container
├── build-logic/                # Gradle convention plugins (kmp.library, kmp.compose.feature)
├── core/
│   ├── model/                  # Domain models (VoiceNote, GeoLocation, OsmTag, OsmPresetAndWikiCatalog)
│   ├── database/               # Room KMP database (AppDatabase, VoiceNoteDao) with BundledSQLiteDriver
│   ├── network/                # Ktor OSM Notes API v0.6, Map/Changeset API v0.6 & OAuth 2.0 PKCE
│   ├── platform/               # expect/actual hardware bridges (GPS, Audio, Transcription, AI Tags, Sync, Logs)
│   ├── ui/                     # Shared accessible Material3 theme & components
│   └── testing/                # Deterministic fakes for headless unit & integration testing
├── feature/
│   ├── capture/                # Hybrid voice capture use case, ViewModel, and eyes-free overlay UI
│   ├── review/                 # Staged notes list, Desk Review screen, AI tag picker & sync use case
│   ├── map/                    # expect/actual MapLibre OsmMapView & offline tile cache helper
│   ├── auth/                   # OSM OAuth 2.0 PKCE login flow & account management
│   └── settings/               # Sandbox/Production toggle, audio lifecycle & on-device AI settings
├── documentation/              # Detailed architecture, developer API, and end-user guides
└── FEATURES.md                 # Running feature inventory and regression checklist
```

### Building & Running Locally

1. **Clone the repository**:
   ```bash
   git clone https://github.com/nickrsan/osm-voice-notes.git
   cd osm-voice-notes
   ```

   To sign in to OpenStreetMap from your own build, first add your OAuth client IDs to `local.properties`, one for each server ([how to register](documentation/osm-api.md#configuring-oauth-client-ids)):
   ```properties
   OSM_SANDBOX_OAUTH_CLIENT_ID=your-sandbox-client-id
   OSM_PRODUCTION_OAUTH_CLIENT_ID=your-production-client-id
   ```

2. **Build the Android Debug APK**:
   ```bash
   ./gradlew :androidApp:assembleDebug --no-daemon
   ```
   The compiled debug APK will be written to:
   `androidApp/build/outputs/apk/debug/androidApp-debug.apk`

3. **Build the Android Release APK**:
   ```bash
   ./gradlew :androidApp:assembleRelease --no-daemon
   ```
   The compiled release APK will be written to:
   `androidApp/build/outputs/apk/release/androidApp-release.apk`

4. **Install and Launch on a Connected Android Device or Emulator**:
   ```bash
   ./gradlew :androidApp:installDebug
   ```

5. **Test Voice Capture Entry Points via `adb`**:
   ```bash
   # Stage a note from shared text:
   adb shell am start -a android.intent.action.SEND -t text/plain \
     --es android.intent.extra.TEXT "Bench with backrest near the trailhead" \
     org.osm.voicenotes.android.debug/org.osm.voicenotes.android.VoiceCaptureActivity

   # Open the "Record Note" launcher icon, which starts recording:
   adb shell am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER \
     org.osm.voicenotes.android.debug/org.osm.voicenotes.android.RecordNoteLauncherAlias
   ```

### Running the Test Suite
All unit, Room KMP (`BundledSQLiteDriver`) database integration, Ktor `MockEngine` OSM API & OAuth 2.0 network, ViewModel, and end-to-end workflow tests run deterministically without requiring physical GPS hardware or hitting live OpenStreetMap servers:

```bash
# Run the full test suite across all core, feature, composeApp, and androidApp modules:
./gradlew testDebugUnitTest --no-daemon

# Run tests for a specific module (e.g., network or review):
./gradlew :core:network:testDebugUnitTest :feature:review:testDebugUnitTest --no-daemon
```

### OpenStreetMap API & Development Safety Rules
Per [`AGENTS.md`](AGENTS.md):
- **Sandbox Default**: Local debug builds and automated tests default to the **OpenStreetMap Development Sandbox** (`https://master.apis.dev.openstreetmap.org`) or `MockEngine`. Never run automated test suites against production `https://api.openstreetmap.org`.
- **Descriptive `User-Agent`**: All OSM HTTP requests include `OSM-Voice-Notes-KMP/0.1.0 (https://github.com/nickrsan/osm-voice-notes)` in compliance with the OSM API and Tile Usage Policy.
- **Map Attribution**: Every map view visibly displays `© OpenStreetMap contributors` linking to `https://www.openstreetmap.org/copyright`.

---

## Continuous Integration & GitHub Actions

This repository includes two automated GitHub Actions workflows under [`.github/workflows/`](.github/workflows/):

### 1. Pull Request Build & Test (`.github/workflows/pr-build-and-test.yml`)
- **Trigger**: Runs when a pull request is opened, updated (`synchronize`), reopened, or marked ready for review.
- **What It Does**:
  - Sets up JDK 21 and Gradle dependency caching.
  - Runs the full multi-module unit, database, network, and end-to-end test suite (`./gradlew testDebugUnitTest`).
  - Verifies that the Android Debug APK compiles cleanly (`./gradlew :androidApp:assembleDebug`).
  - Uploads JUnit test reports and the PR debug APK as workflow artifacts.
  - Compiles the `OSM_SANDBOX_OAUTH_CLIENT_ID` and `OSM_PRODUCTION_OAUTH_CLIENT_ID` repository secrets into the APK.
- **Runner Approval & Secrets Safety**:
  - Uses least-privilege `contents: read` permissions and enforces `OSM_DEFAULT_ENVIRONMENT=SANDBOX`.
  - To require maintainer approval before runners execute on external/fork PRs (or before secrets are exposed), ensure **Settings -> Actions -> General -> Fork pull request workflows from outside collaborators** is set to **"Require approval for all outside collaborators"** (or configure a required reviewer on a GitHub Environment if protected secrets are added).

### 2. Release Branch APK Build & Attachment (`.github/workflows/release-apk.yml`)
- **Trigger**: Runs automatically when a pull request is merged (or commits are pushed) to the `release` branch, or manually via `workflow_dispatch`.
- **What It Does**:
  - Executes the verification test suite (`./gradlew testDebugUnitTest`).
  - Builds both the release and debug APKs (`./gradlew :androidApp:assembleRelease :androidApp:assembleDebug`).
  - Compiles in the same two OAuth client ID repository secrets; without them the APKs cannot sign in ([details](documentation/ci-cd-and-releases.md#3-repository-secrets-for-openstreetmap-sign-in)).
  - Signs the release APK with a production keystore if `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, and `ANDROID_KEY_PASSWORD` are configured in repository secrets (otherwise falls back to default signing so an installable APK is always produced).
  - Generates `SHA256SUMS.txt` and attaches the built APKs both to the **GitHub Actions workflow summary artifacts** and to a new **GitHub Release** tagged `release-YYYY.MM.DD-<short-sha>`.

---

## Documentation Index

Additional user and developer documentation is maintained in the [`documentation/`](documentation/) directory:
- [Architecture & Vertical KMP Modules](documentation/architecture.md)
- [Voice Capture Pipeline & Assistant Integration](documentation/voice-capture-and-assistant.md)
- [Follow-up: Gemini AppFunctions](documentation/gemini-appfunctions-followup.md)
- [OpenStreetMap API v0.6 & OAuth 2.0 PKCE](documentation/osm-api-and-oauth.md)
- [User Guide: Reviewing, Refining & Uploading Notes](documentation/user-guide-review-and-upload.md)
- [On-Device AI Tagging Suggestions & OSM Wiki Guidance](documentation/on-device-ai-tagging.md)
- [CI/CD Workflows & Release APK Packaging](documentation/ci-cd-and-releases.md)
- [Feature Inventory (`FEATURES.md`)](FEATURES.md)

---

## License & Attribution

Map data and tiles are `© OpenStreetMap contributors` and available under the [Open Database License (ODbL)](https://www.openstreetmap.org/copyright).

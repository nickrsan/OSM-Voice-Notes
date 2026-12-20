# On-Device AI OpenStreetMap Tagging Suggestions & Changeset Upload

This document covers both the **End-User Guide** for reviewing and uploading on-device AI tag suggestions and the **Developer API Reference** for `:core:model`, `:core:platform`, `:core:network`, and `:feature:review`.

---

## 1. End-User Guide

### Enabling On-Device AI Tagging Suggestions (Opt-In)
By default, **On-Device AI Tag Suggestions** are **disabled** (`aiTagSuggestionsEnabled = false`) so the review screen stays focused on standard OpenStreetMap Notes unless you opt in.
1. Open the app and tap **Settings** in the top-right corner of the Staged Notes screen.
2. Scroll to **On-Device AI Tag Suggestions (Optional)** and toggle the switch **On**.
3. Choose your preferred **On-Device AI Model Packaging** mode:
   - **Hybrid On-Device AI (System Gemini Nano / AICore + OSM Preset Schema)**: Uses Android's OS-managed on-device model when available alongside the bundled OpenStreetMap preset & wiki catalog (zero APK bloat).
   - **Downloaded MediaPipe On-Device Model (`.task`) + OSM Preset Schema**: Uses an optional locally downloaded quantized `.task` model file.
   - **Deterministic OSM Preset & Wiki Matcher Only**: Uses fast local keyword, synonym, and attribute extraction grounded strictly in the bundled OpenStreetMap preset catalog.

### Reviewing Suggested Tags & Consulting `wiki.openstreetmap.org`
When **On-Device AI Tag Suggestions** is enabled, opening any staged voice note in **Note Review Detail** displays the **On-Device AI Tagging Suggestions** card:
- **Suggested Presets & `key=value` Chips**: Based on your note's transcription (for example, *"New wooden bench with backrest, wheelchair accessible"*), the app suggests standard OpenStreetMap tags (`amenity=bench`, `material=wood`, `backrest=yes`, `wheelchair=yes`).
- **`wiki.openstreetmap.org` Guidance**: Every suggested preset and tag displays a summary of community tagging conventions from the OpenStreetMap Wiki and includes an **OSM Wiki** button that opens the canonical `https://wiki.openstreetmap.org/wiki/Tag:key%3Dvalue` or `https://wiki.openstreetmap.org/wiki/Key:key` documentation page.
- **Custom Tags**: You can toggle any suggested chip on or off, or type a custom `Key` and `Value` and tap **Add** (with a live button to preview the `wiki.openstreetmap.org` page for that key).

### Choosing a Target Location (New Point) or Existing Object (`Node` / `Way` / `Relation`)
- **Create New Point (`Node`) at Map Pin**: Creates a new OpenStreetMap `Node` at the draggable map pin's refined coordinates (`refinedLatitude`, `refinedLongitude`). Drawing new lines or polygons is out of scope for new objects.
- **Attach to Existing `Node` / `Way` / `Relation`**: Lists nearby existing OpenStreetMap points (`Node`), lines/areas (`Way`), and `Relation`s within 60 meters (fetched from `GET /api/0.6/map.json`), showing their name, type, distance, and existing tags. Selecting an existing object merges your selected tags onto that object while preserving its existing geometry (`nd` refs and `member` refs).

### Choosing the Per-Note Disposition After Uploading Tags
Before tapping **Upload Selected Tags to OpenStreetMap**, you can choose **per note** how the voice note itself should be handled once the tag changeset succeeds:
1. **Tag Upload Resolves Whole Note (`RESOLVE_WHOLE_NOTE`)**: Marks the voice note as `UPLOADED` and cleans up its local `.m4a` audio file (unless audio retention is enabled in Settings) without posting a separate text note to the OSM Notes API.
2. **Keep as Local Staged Note (`KEEP_LOCAL_NOTE`)**: Uploads the tags to OpenStreetMap immediately while keeping the voice note in `STAGED_NEEDS_REVIEW` locally on your device with its `.m4a` audio recording intact.
3. **Also Upload as Remote OSM Note (`UPLOAD_REMOTE_NOTE_TOO`)**: Uploads the tags via an OpenStreetMap Changeset **and** posts the voice note text (or comments on a selected nearby open note) to the OpenStreetMap Notes API v0.6, then marks the note `UPLOADED` and cleans up local audio.

---

## 2. Developer Reference

### Key Domain Contracts (`:core:model` — `OsmTaggingModels.kt`)
- `OsmElementType`: `NODE`, `WAY`, `RELATION`.
- `OsmTag`: Holds `key`, `value`, `confidence`, `sourceReason`, `wikiGuidanceSummary`, `wikiTagUrl` (`https://wiki.openstreetmap.org/wiki/Tag:key%3Dvalue`), and `wikiKeyUrl` (`https://wiki.openstreetmap.org/wiki/Key:key`).
- `TagSuggestionBundle`: Groups a matched preset (`presetId`, `presetDisplayName`), its `suggestedTags`, `geometryCompatibility`, `wikiUrl`, `wikiGuidance`, and `modelBackendUsed`.
- `NearbyOsmElement`: Represents an existing OSM feature (`elementId`, `elementType`, `version`, `centerLatitude`, `centerLongitude`, `distanceMeters`, `existingTags`, `nodeIds`, `members`).
- `TagUploadTarget`: Sealed interface with `CreateNewNode(latitude, longitude)` and `AttachToExistingElement(element)`.
- `TagUploadNoteDisposition`: Enum with `RESOLVE_WHOLE_NOTE`, `KEEP_LOCAL_NOTE`, and `UPLOAD_REMOTE_NOTE_TOO`.
- `OsmPresetAndWikiCatalog`: Pure-Kotlin catalog in `commonMain` providing preset matching, secondary attribute extraction (`surface`, `lit`, `wheelchair`, `backrest`, `material`, `tactile_paving`, `kerb`, `covered`, `shelter`, `smoothness`), and `wiki.openstreetmap.org` URL/guidance lookup.

### Platform AI Contract (`:core:platform` — `OnDeviceTagSuggestionEngine`)
- `getRuntimeStatus(): OnDeviceAiRuntimeStatus`
- `downloadOptionalModel(modelIdentifier: String): Result<String>`
- `suggestTags(noteText: String, nearbyElements: List<NearbyOsmElement>, mode: OnDeviceAiModelMode): Result<List<TagSuggestionBundle>>`
- Implemented by `AndroidOnDeviceTagSuggestionEngine`, `IosOnDeviceTagSuggestionEngine`, and `FakeOnDeviceTagSuggestionEngine` (`:core:testing`).

### OSM Map & Changeset API v0.6 Client (`:core:network` — `OsmElementApiClient` / `KtorOsmElementApiClient`)
- `fetchNearbyElements`: Calls `GET /api/0.6/map.json?bbox=...` with `OsmEnvironment.OSM_USER_AGENT`, parses `node`, `way`, and `relation` elements, and filters out untagged way-vertex nodes.
- `uploadTagChangeset`: Opens an authenticated changeset (`PUT /api/0.6/changeset/create`), creates a new node (`PUT /api/0.6/node/create`) or updates an existing `node`/`way`/`relation` (`PUT /api/0.6/{type}/{id}` preserving `version`, `<nd ref="..."/>`, and `<member .../>`), and closes the changeset (`PUT /api/0.6/changeset/{id}/close`).

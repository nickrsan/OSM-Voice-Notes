# Diagnostics and log export

## For users

The app keeps a diagnostic log on your phone. Export it when something goes wrong and attach it to your bug report. Nothing is sent anywhere unless you share or save it yourself.

### Export the log

1. Open **Settings**, then tap **Diagnostics & Log Export**.
2. Tap one of:
   - **Share log** to send the file with another app.
   - **Save** to choose a folder, for example Downloads, and keep a copy there.
3. **Clear log** deletes all entries and any exported copy kept inside the app. Files you already saved or shared stay where you put them.

Try to export soon after the problem. The log holds about 1 MB and drops the oldest entries first.

### What is in the file

- At the top: app version, build type, phone model, Android version, and whether microphone, location and notification permissions are granted.
- Then entries for recording, GPS, speech recognition, playback, uploads, sign-in, web requests and crashes.

### Privacy

| | Log full detail off (default) | Log full detail on |
|---|---|---|
| Note text | Length only, for example `<12 chars>` | Full text |
| Location | Rounded to about 100 m | Exact |
| Web address parameters | Removed | Kept |
| Sign-in tokens and login codes | Never recorded | Never recorded |

- The switch changes what is recorded **from that moment on**. Entries already written in full detail stay until you tap **Clear log** or they age out.
- Error messages from Android or the OpenStreetMap server are recorded as they were received.
- The log is part of the app's data, so Android's device backup may include it, as it does your staged notes.

## For developers

### Writing log entries

Use the `AppLog` facade in `:core:platform`. It works from any module and any thread.

```kotlin
AppLog.info("Capture", "Recording $noteId started")
AppLog.warn("Gps", "No location provider is enabled")
AppLog.error("Upload", "Unexpected response", error)   // includes the stack trace
```

Rules:

- **Never** pass note text or coordinates directly. Format them with `LogRedaction.noteText(text)` and `LogRedaction.coordinates(latitude, longitude)`.
- **Never** log tokens, login codes or headers. `LogRedaction.scrub` removes common forms from every message as a safety net, not as a licence to log them.
- Log every failure that is deliberately swallowed, for example inside `runCatching`.

### How it fits together

| Piece | Where | Role |
|---|---|---|
| `AppLog`, `LogRedaction`, `DiagnosticLogStore` | `:core:platform` common code | Facade, privacy rules, storage contract |
| `FileDiagnosticLogStore` | `:core:platform` Android code | Two rolling files of 512 KB in `filesDir/diagnostics/`, Logcat mirror, export |
| `installCrashLogging()` | `:core:platform` Android code | Records uncaught exceptions, then calls the previous handler |
| `OsmVoiceNotesApplication` | `:androidApp` | Installs the sink and crash handler; owns `AndroidAppGraph` |
| `createOsmHttpClient` | `:core:network` | Logs method, host, path and status of each request |
| `DiagnosticsViewModel`, `DiagnosticsScreen` | `:feature:settings` | Viewer, full-detail switch, share, save, clear |
| `DiagnosticLogSharing` | `:androidApp` | `FileProvider` share sheet and file picker copy |
| `RecordingDiagnosticLogStore` | `:core:testing` | Fake store for tests |

Only `cacheDir/diagnostics_export/` is exposed through the `FileProvider`. The live log files are never shared directly.

iOS has a placeholder store that keeps entries in memory and cannot export them.

### The shared object graph

Activities and workers must take the repository, `PlatformServices` and use cases from `context.appGraph`. Building a second database instance leaves on-screen lists out of date.

### Testing

Install a fake store, then reset the facade afterwards:

```kotlin
val logStore = RecordingDiagnosticLogStore()
AppLog.install(logStore)
// ... exercise the code ...
assertFalse("broken bench" in logStore.allText)
AppLog.reset()
```

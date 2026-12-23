# Follow-up: passing note text from Gemini with AppFunctions

Not built. This records what the work would need, so that it can be picked up later.

> **Recheck before starting.** These requirements were read from Google's pages on 22 December 2026.
> AppFunctions is still changing, and Google's own pages did not agree on every detail.

### What works today

"Hey Google, open **Record Note**" asks the assistant to open the app's second launcher icon, which
starts recording at once. No note text passes through the assistant. Whether the assistant matches
the spoken name to the icon depends on the assistant, so it has to be tried on each phone.

The old App Actions declarations (`shortcuts.xml`) were removed. They only ever worked for apps
published on Google Play.

### What AppFunctions would add

The app would publish a function such as "create a map note with this text". Gemini could call it
directly, so "add an OpenStreetMap note: the bench here is broken" would stage a note without the
app's screen opening.

### What it needs

| Requirement | Detail | Project today |
|---|---|---|
| Access to Gemini | Apply for Google's [Connected Apps developer preview](https://developer.android.com/ai/appfunctions/create-manage-connected-apps). Without it, functions can be tested with `adb shell cmd app_function`, but Gemini will not call them. | Not applied |
| Google Play | A developer account, the app created in Play with a store listing, and an app bundle (`.aab`). Testing goes through named testers on that account. | APK only, installed by hand |
| Listing material | At least three capabilities and three example prompts, an icon, and public privacy policy and terms of service pages. | None |
| Android version | Android 16 or later on the phone. Older phones keep "open Record Note". | `minSdk` 26 |
| `compileSdk` | 37 according to the current implementation skill page; an [older guide](https://developer.android.com/ai/appfunctions/add-appfunctions) says 36. | 35 |
| Android Gradle Plugin | 9.1.0 or later, according to third-party write-ups of the stable 1.0.0 release. | 8.7.2 (Gradle 8.11.1) |
| Libraries | `androidx.appfunctions:appfunctions` and `appfunctions-compiler` (through KSP). | KSP 2.1.0 is already used for Room |

The toolchain upgrade is the largest piece: it moves AGP, Gradle and probably Kotlin, KSP and
Compose Multiplatform together. Do it as its own change before adding any function.

### Sketch of the code

- An `AppFunctionService` in `:androidApp` with one `create note` function taking the text.
- It calls `CaptureVoiceNoteUseCase.captureAssistantPreTranscribedNote`, which already stages a note
  from supplied text with a GPS fix. A new `CaptureSource` value would record where it came from.
- Location access from a background call needs checking: the app only asks for location while in use.
- The function must only stage a note for review. It must never upload to OpenStreetMap.

### References

- [Overview of AppFunctions](https://developer.android.com/ai/appfunctions)
- [Add the AppFunctions API to your app](https://developer.android.com/ai/appfunctions/add-appfunctions)
- [Create and manage Connected Apps](https://developer.android.com/ai/appfunctions/create-manage-connected-apps)

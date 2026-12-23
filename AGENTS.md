Your goal is to write the highest quality code possible.
This means that you spend extra time reading and understanding
existing code. If you are not very certain of a task or a choice,
you will ask. I am not looking for you to tell me I'm right, but
to understand the context and reasoning behind the choice - so ask
me if you are not sure, or if you think that there may be a better
way to do something.

Whenever possible, you will avoid re-generating a code file. Generating
patches to existing code is highly preferred to replacing a file with new code.
If you need to regenerate a file, please confirm with me before proceeding.

All generated code should have unit tests added. Additionally,
any other potentially relevant tests, including integration or
end to end tests should be created. Please do not
declare the task complete until you have generated all new tests,
patched any existing tests as necessary, and run all tests to confirm
that they pass.

If tests do not pass and you think changes to a configuration file would fix the test,
please ask me whether you should update the configuration file or update the test.

Always place a summary of the completed work in the .junie/reports folder,
as a markdown file with the word `summary` in the name and the date and time
it was generated to distinguish it from other files (e.g. `summary_<date>_<time>.md`),
with the input prompt, how you understood it, and any actions taken or code generated.

Prefer clear, expressive code over short code. Include comments
regularly throughout all code to express the intent of items. Variable names
should clearly express the intent and usage of the variables.

When investigating potential approaches to a request, feature, or problem, please output scripts
into .junie/investigations and bundle multiple into a single request when possible. That will reduce
the number of approval prompts, which will reduce wait time if I do not approve immediately. Please only
bundle requests to run code if each one may add information you need, not as a contingency for one working and the
other not working (to reduce tokens). Bundle requests to run code if they are related to the same problem or feature.
Please name the code with a sequential number, starting with 1 and a short description (e.g. 1_<description>.py).

Write documentation as markdown in the `documentation` folder. For interactive elements,
write documentation for an end user. For API elements, write documentation for a developer describing
key points to interface with the code, how to use it, and considerations.

Finally, maintain a running feature list file in the main folder as FEATURES.md - before
making modifications, consult this file to understand what existing features
should be maintained. When adding a feature, add a line to the file with more
information and confirm that no prior feature has been improperly changed by comparing
the feature list with the code.

## Project-Specific Architecture, OSM & Safety Guidelines

### 1. OpenStreetMap API Safety & Tile Usage Policy Compliance
- **Sandbox Default Rule**: All automated tests, local debug builds, and agent verification runs MUST target the **OpenStreetMap Development Sandbox** (`https://master.apis.dev.openstreetmap.org`) or a local Ktor `MockEngine`. Never run automated tests or agent scripts against production `https://api.openstreetmap.org`.
- **Custom User-Agent Requirement**: OSM's API and Tile Usage Policy strictly require a descriptive `User-Agent` header (`OSM-Voice-Notes-KMP/0.1.0 (https://github.com/nickrsan/osm-voice-notes)`). Never use default Ktor/OkHttp User-Agent strings, which OSM servers block.
- **Map Attribution Requirement**: Every screen displaying OpenStreetMap data or tiles must visibly render `© OpenStreetMap contributors` with a link to `https://www.openstreetmap.org/copyright`.

### 2. Compose Multiplatform (`commonMain` vs. `androidMain` / `iosMain`) Boundaries
- **No Platform Leaks in `commonMain`**: Avoid platform-specific Android/iOS APIs inside `commonMain`. Use `kotlinx-datetime`, `kotlinx-coroutines`, `kotlinx-serialization`, and Ktor/Room KMP in shared code, and isolate OS-specific APIs behind contracts in `:core:platform`.
- **Deterministic Fakes for Hardware Dependencies**: Any `expect`/`actual` or platform hardware service (GPS location, microphone recording, SpeechRecognizer, OAuth browser launch, background sync) must have a corresponding deterministic fake in `:core:testing` (`FakeLocationProvider`, `FakeVoiceCaptureEngine`, `FakeOsmNotesApiClient`, `FakeAudioFilePlayer`) so full capture-to-upload flows can be tested headlessly in CI/container environments without physical GPS or microphone hardware.

### 3. Privacy, Audio Lifecycle & Secrets Hygiene
- **Zero Committed Secrets**: OAuth 2.0 Client IDs / Redirect URIs for production must be loaded via configuration / `local.properties` / environment variables and never hardcoded as confidential secrets in git-tracked source files.
- **Strict Audio Cleanup Verification**: Any modification to the note upload or discard pipeline must include a test asserting that the staged `.m4a` file is deleted from local storage when a note transitions to `UPLOADED` or `DISCARDED`.

### 4. Accessibility & Eyes-Free Safety Standards
- **Semantics & Touch Target Gate**: Every interactive Compose element in `:feature:capture` and `:feature:review` must specify `contentDescription` / semantics properties and maintain minimum touch target sizes (`48.dp` standard, `64.dp` in Field Capture Overlay) and accessible button alternatives (`Move Pin North / South / East / West`) for map pin dragging.

## Unfinished work

**A plan is not complete:** `.junie/plans/fix-recording-logs-and-redesign-ui.md`.
Step 7 (driving mode) has not been built, and the app shows a "Coming soon" screen in its place.
At the start of a new task, tell the user about this. Do not build it unless they ask.
To resume, read "Resuming this plan" at the end of the plan file.
Delete this section when the plan is complete.

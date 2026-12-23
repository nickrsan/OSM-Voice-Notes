# OpenStreetMap OAuth 2.0 PKCE & Notes API v0.6 Integration

### End-User Guide: Signing in to OpenStreetMap & Environment Safety

1. **Signing In (`OsmAccountScreen`)**:
   - Open **Settings > OpenStreetMap account** and tap **Sign In with OpenStreetMap (OAuth 2.0 PKCE)**.
   - Approve the `write_notes`, `write_api` and `read_prefs` permissions in the browser prompt.
   - Your OpenStreetMap display name and user ID are displayed, and all subsequent note uploads and comments are attributed to your OSM account.
2. **Sandbox vs. Production Mode**:
   - By default, the app targets the official **OSM Development Sandbox** (`https://master.apis.dev.openstreetmap.org`) so you can test voice capture and map uploads safely without spamming live OpenStreetMap.
   - When you are ready to contribute real field observations, switch the server in **Account** or **Settings** to **OpenStreetMap Production (`openstreetmap.org`)**. A red **Production – live** chip in the top bar confirms when Production mode is active.
3. **Separate accounts**:
   - The Sandbox has its own user accounts. Create one on `https://master.apis.dev.openstreetmap.org` to sign in there; your `openstreetmap.org` account does not work on it.
4. **One sign-in at a time**:
   - A sign-in works only on the server where you made it; its token is never sent to the other one. After switching servers the app shows you as signed out until you sign in there.
   - Signing in on the other server replaces the earlier sign-in. If you switch back without doing so, the earlier sign-in still works.
5. **Queued notes follow the selected server**:
   - An approved note uploads to whichever server is selected **at the time of upload**, which may differ from the one selected when you approved it. Check the queue before switching from the Sandbox to Production.
   - If you are not signed in to the selected server, the note stays queued and tells you to sign in.
6. **"This build of the app is not set up for signing in"**:
   - Whoever built your copy of the app did not give it an OAuth client ID for the selected server. See [Configuring OAuth client IDs](#configuring-oauth-client-ids).

---

### Configuring OAuth client IDs

The app needs to be registered with OpenStreetMap once per server. Each registration yields a **client ID**, which is compiled into the app when it is built. There is **no client secret** to store: the app signs in with PKCE.

| Server | Register the app at | GitHub repository secret / variable name |
|---|---|---|
| Sandbox (development) | `https://master.apis.dev.openstreetmap.org/oauth2/applications` | `OSM_SANDBOX_OAUTH_CLIENT_ID` |
| Production | `https://www.openstreetmap.org/oauth2/applications` | `OSM_PRODUCTION_OAUTH_CLIENT_ID` |

#### 1. Register the app (on each server)

- **Redirect URI**: `osmvoicenotes://oauth/callback`, exactly as written.
- **Confidential application?**: leave **unchecked**.
- **Permissions**: read user preferences (`read_prefs`), modify the map (`write_api`) and modify notes (`write_notes`).

Copy the **Client ID**. Ignore the client secret if one is shown.

#### 2a. GitHub Actions builds

In the repository, open **Settings -> Secrets and variables -> Actions -> New repository secret** and add both names from the table. The next workflow run compiles them in; APKs built earlier do not change. See [`ci-cd-and-releases.md`](./ci-cd-and-releases.md).

#### 2b. Builds on your own machine

Add the same names to `local.properties` in the repository root (the file is git-ignored):

```properties
OSM_SANDBOX_OAUTH_CLIENT_ID=your-sandbox-client-id
OSM_PRODUCTION_OAUTH_CLIENT_ID=your-production-client-id
```

Environment variables of the same names also work, and take precedence over `local.properties`.

#### How it works (developers)

- `androidApp/build.gradle.kts` writes the two values into `BuildConfig`. It fails the build if a value contains anything other than letters, digits, `-` or `_`.
- `AndroidAppGraph` passes them to `AppContainer` as `OsmOAuthClientIds` (`:core:model`).
- A missing ID is not a build error. Signing in to that server then shows a message instead of opening the browser.
- The iOS app has no build-time configuration yet. It uses the empty default, so it cannot sign in.

---

### Developer Guide: `:core:network` & `:feature:auth`

#### 1. PKCE (`S256`) Flow (`PkceGenerator` & `OsmAuthManager`)
- `PkceGenerator.generateCodeVerifier()` generates a 64-character RFC 7636 code verifier.
- `PkceGenerator.computeS256CodeChallenge(verifier)` computes the pure-Kotlin SHA-256 Base64URL challenge (`code_challenge_method=S256`).
- `OsmAuthManager.buildAuthorizationRequestUrl(...)` stores `(state, codeVerifier, environment)` in `SecureAuthStorage` and builds the `/oauth2/authorize` URL.
- `OsmAuthManager.handleAuthorizationCallback(code, state, clientIds)` verifies `state`, picks the client ID of the server where the sign-in started (even if another one has been selected since), exchanges `code` + `code_verifier` at `/oauth2/token`, fetches `/api/0.6/user/details.json`, and persists `OsmUserProfile`.

- Only one `OsmUserProfile` is stored. Get the token for a request with `profile.accessTokenFor(environment)`, which returns null for any server but the issuing one. Do not read `accessToken` directly.

#### 2. OSM Notes API v0.6 (`KtorOsmNotesApiClient`)
Every HTTP request includes `User-Agent: OSM-Voice-Notes-KMP/0.1.0 (https://github.com/nickrsan/osm-voice-notes)`:
- `fetchNearbyOpenNotes(latitude, longitude, radiusMeters, environment)`: Queries `GET /api/0.6/notes.json?bbox={minLon},{minLat},{maxLon},{maxLat}&closed=0`, computes great-circle distances in meters, and returns open notes sorted nearest-first.
- `createNote(latitude, longitude, text, accessToken, environment)`: Sends `POST /api/0.6/notes.json` with `Authorization: Bearer <token>` and returns the created OSM Note ID.
- `commentOnNote(osmNoteId, text, accessToken, environment)`: Sends `POST /api/0.6/notes/{id}/comment.json` to append a comment to an existing nearby open note.

# OpenStreetMap OAuth 2.0 PKCE & Notes API v0.6 Integration

### End-User Guide: Signing in to OpenStreetMap & Environment Safety

1. **Signing In (`OsmAccountScreen`)**:
   - Open **Settings > OpenStreetMap account** and tap **Sign In with OpenStreetMap (OAuth 2.0 PKCE)**.
   - Approve the `write_notes` and `read_prefs` permissions in the browser prompt.
   - Your OpenStreetMap display name and user ID are displayed, and all subsequent note uploads and comments are attributed to your OSM account.
2. **Sandbox vs. Production Mode**:
   - By default, the app targets the official **OSM Development Sandbox** (`https://master.apis.dev.openstreetmap.org`) so you can test voice capture and map uploads safely without spamming live OpenStreetMap.
   - When you are ready to contribute real field observations, switch the server in **Account** or **Settings** to **OpenStreetMap Production (`openstreetmap.org`)**. A red banner confirms when Production mode is active.

---

### Developer Guide: `:core:network` & `:feature:auth`

#### 1. PKCE (`S256`) Flow (`PkceGenerator` & `OsmAuthManager`)
- `PkceGenerator.generateCodeVerifier()` generates a 64-character RFC 7636 code verifier.
- `PkceGenerator.computeS256CodeChallenge(verifier)` computes the pure-Kotlin SHA-256 Base64URL challenge (`code_challenge_method=S256`).
- `OsmAuthManager.buildAuthorizationRequestUrl(...)` stores `(state, codeVerifier, environment)` in `SecureAuthStorage` and builds the `/oauth2/authorize` URL.
- `OsmAuthManager.handleAuthorizationCallback(code, state, ...)` verifies `state`, exchanges `code` + `code_verifier` at `/oauth2/token`, fetches `/api/0.6/user/details.json`, and persists `OsmUserProfile`.

#### 2. OSM Notes API v0.6 (`KtorOsmNotesApiClient`)
Every HTTP request includes `User-Agent: OSM-Voice-Notes-KMP/0.1.0 (https://github.com/nickrsan/osm-voice-notes)`:
- `fetchNearbyOpenNotes(latitude, longitude, radiusMeters, environment)`: Queries `GET /api/0.6/notes.json?bbox={minLon},{minLat},{maxLon},{maxLat}&closed=0`, computes great-circle distances in meters, and returns open notes sorted nearest-first.
- `createNote(latitude, longitude, text, accessToken, environment)`: Sends `POST /api/0.6/notes.json` with `Authorization: Bearer <token>` and returns the created OSM Note ID.
- `commentOnNote(osmNoteId, text, accessToken, environment)`: Sends `POST /api/0.6/notes/{id}/comment.json` to append a comment to an existing nearby open note.

# OpenStreetMap API v0.6 & OAuth 2.0 PKCE (`osm-api-and-oauth.md`)

See also [`osm-api.md`](./osm-api.md) for the complete end-user and developer reference covering:
- RFC 7636 PKCE (`S256`) code verifier and SHA-256 Base64URL challenge generation (`PkceGenerator`)
- OpenStreetMap OAuth 2.0 authorization and token exchange (`OsmAuthManager`, `OsmAccountScreen`)
- OpenStreetMap Notes API v0.6 endpoints (`GET /api/0.6/notes.json?bbox=...`, `POST /api/0.6/notes.json`, `POST /api/0.6/notes/{id}/comment.json`) and custom `User-Agent` policy compliance (`KtorOsmNotesApiClient`).

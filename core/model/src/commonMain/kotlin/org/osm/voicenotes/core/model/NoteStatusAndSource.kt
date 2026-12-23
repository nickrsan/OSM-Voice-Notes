package org.osm.voicenotes.core.model

import kotlinx.serialization.Serializable

/**
 * Represents the lifecycle state of a geo-located OpenStreetMap voice note
 * from initial field capture to remote OSM API v0.6 upload.
 */
@Serializable
enum class NoteStatus {
    /** Note is actively recording audio and/or waiting for high-accuracy GPS lock. */
    CAPTURING,

    /** Note is saved locally with coordinates, transcription, and optional audio awaiting user review. */
    STAGED_NEEDS_REVIEW,

    /** User reviewed and approved the note; queued for upload when network connectivity is available. */
    QUEUED_FOR_UPLOAD,

    /** Note is currently being transmitted to the OpenStreetMap v0.6 Notes API. */
    UPLOADING,

    /** Note (or comment on an existing note) was uploaded to OpenStreetMap and local audio was purged. */
    UPLOADED,

    /** Upload failed due to a permanent or transient error; user can retry or inspect error details. */
    UPLOAD_FAILED,

    /** User discarded the staged note; local audio file is deleted. */
    DISCARDED
}

/**
 * Whether a note's audio has been turned into text. Independent of [NoteStatus], which tracks
 * review and upload.
 */
@Serializable
enum class TranscriptionStatus {
    /** Nothing is waiting: the text was transcribed or supplied directly. */
    COMPLETED,

    /** The audio is waiting for, or undergoing, transcription. */
    PENDING,

    /** The recognizer heard no speech; the note is audio only. */
    NO_SPEECH,

    /** Transcription failed and can be tried again. */
    FAILED
}

/**
 * Identifies the platform trigger that initiated a voice note capture session.
 */
@Serializable
enum class CaptureSource {
    /** Another app or an assistant supplied the note text in the intent, e.g. "share text". */
    ASSISTANT_WITH_TEXT,

    /** Voice assistant intent that launched the app without text, triggering in-app audio + STT capture. */
    ASSISTANT_VOICE_FALLBACK,

    /** Android Quick Settings Tile (`VoiceNoteTileService`) in the notification shade. */
    QUICK_SETTINGS_TILE,

    /** Home Screen Glance App Widget (`VoiceNoteGlanceWidget`). */
    HOME_WIDGET,

    /** Launcher or lock-screen static/dynamic App Shortcut. */
    APP_SHORTCUT,

    /** Prominent microphone action button inside the main application UI. */
    IN_APP_BUTTON,

    /** The second app-drawer icon, "Record Note", also opened by name through an assistant. */
    LAUNCHER_ICON,

    /** The large start target of driving mode. */
    DRIVING_MODE
}

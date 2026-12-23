package org.osm.voicenotes.core.platform

/**
 * Platform-specific capability bundle created by Android (`Context`) or iOS (`AppIntents` / UIKit).
 */
expect class PlatformServices {
    val locationProvider: LocationProvider
    val voiceCaptureEngine: VoiceCaptureEngine
    val audioFilePlayer: AudioFilePlayer
    val captureNotificationManager: CaptureNotificationManager
    val hapticFeedbackController: HapticFeedbackController
    val backgroundSyncScheduler: BackgroundSyncScheduler
    val secureAuthStorage: SecureAuthStorage
    val settingsStorage: SettingsStorage
    val tagSuggestionEngine: OnDeviceTagSuggestionEngine
    val diagnosticLogStore: DiagnosticLogStore
    val capturePermissionController: CapturePermissionController
    val speechTranscriber: SpeechTranscriber
}

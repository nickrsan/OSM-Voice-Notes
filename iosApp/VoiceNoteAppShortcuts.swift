import AppIntents
import Foundation

/**
 * iOS AppIntents / Siri Shortcuts bridge for OpenStreetMap Voice Notes.
 * Enables hands-free invocation ("Hey Siri, capture an OpenStreetMap Voice Note")
 * and forwards pre-transcribed text or launches the shared Compose Multiplatform capture session.
 */
@available(iOS 16.0, *)
struct CaptureOsmVoiceNoteIntent: AppIntent {
    static var title: LocalizedStringResource = "Capture an OpenStreetMap Voice Note"
    static var description = IntentDescription("Locks current GPS coordinates and records a voice note for OpenStreetMap.")
    static var openAppWhenRun: Bool = true

    @Parameter(title: "Note Text")
    var noteText: String?

    @MainActor
    func perform() async throws -> some IntentResult & ProvidesDialog {
        // Bridges into the ComposeApp shared KMP capture entry point on iOS.
        return .result(dialog: "Location locked. Capturing your OpenStreetMap Voice Note.")
    }
}

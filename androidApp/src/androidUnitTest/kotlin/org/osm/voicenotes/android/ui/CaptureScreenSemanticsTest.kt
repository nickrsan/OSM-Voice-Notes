package org.osm.voicenotes.android.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTouchHeightIsEqualTo
import androidx.compose.ui.test.assertTouchWidthIsEqualTo
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.junit.Rule
import org.junit.runner.RunWith
import org.osm.voicenotes.core.model.CaptureSource
import org.osm.voicenotes.core.model.GeoLocation
import org.osm.voicenotes.core.model.NoteStatus
import org.osm.voicenotes.core.model.OsmEnvironment
import org.osm.voicenotes.core.model.VoiceNote
import org.osm.voicenotes.core.platform.CapturePermissionStatus
import org.osm.voicenotes.core.ui.OsmVoiceNotesTheme
import org.osm.voicenotes.feature.capture.DrivingModeComingSoonScreen
import org.osm.voicenotes.feature.capture.RecordScreen
import org.osm.voicenotes.feature.capture.VoiceCaptureOverlayScreen
import org.osm.voicenotes.feature.capture.VoiceCaptureUiState
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The Record tab and the quick capture sheet must be usable without looking closely: every
 * control is announced by TalkBack and is at least 64 dp high and wide.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w412dp-h915dp-420dpi") // Pixel 8a
// Real graphics: the simplified ones measure no text and cannot hit-test the sheet's rounded corners.
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CaptureScreenSemanticsTest {

    @get:Rule
    val compose = createComposeRule()

    private val allGranted = CapturePermissionStatus(true, true, true)
    private val microphoneDenied = CapturePermissionStatus(false, true, false)
    private val clicks = mutableListOf<String>()

    private val recording = VoiceCaptureUiState(isCapturing = true, elapsedMillis = 7_000L)
    private val saved = VoiceCaptureUiState(
        stagedNote = VoiceNote(
            id = "note_1",
            capturedLocation = GeoLocation(47.6, -122.3, 6f, capturedAt = kotlinx.datetime.Instant.fromEpochSeconds(0)),
            refinedLatitude = 47.6,
            refinedLongitude = -122.3,
            rawTranscription = "",
            editedText = "",
            audioFilePath = "/audio/note_1.m4a",
            audioDurationMillis = 7_000L,
            status = NoteStatus.STAGED_NEEDS_REVIEW,
            captureSource = CaptureSource.IN_APP_BUTTON,
            createdAt = kotlinx.datetime.Instant.fromEpochSeconds(0),
            updatedAt = kotlinx.datetime.Instant.fromEpochSeconds(0)
        )
    )
    private val denied = VoiceCaptureUiState(deniedPermissions = microphoneDenied)

    private fun showRecordScreen(
        state: VoiceCaptureUiState,
        permissions: CapturePermissionStatus = allGranted,
        environment: OsmEnvironment = OsmEnvironment.SANDBOX
    ) {
        compose.setContent {
            OsmVoiceNotesTheme {
                RecordScreen(
                    state = state,
                    environment = environment,
                    permissionStatus = permissions,
                    silenceTimeoutSeconds = 4,
                    onRecordClick = { clicks.add("record") },
                    onStopClick = { clicks.add("stop") },
                    onCancelClick = { clicks.add("cancel") },
                    onReviewNoteClick = { clicks.add("review $it") },
                    onOpenPermissionSettingsClick = { clicks.add("settings") },
                    onDrivingModeClick = { clicks.add("driving") }
                )
            }
        }
    }

    private fun showQuickSheet(state: VoiceCaptureUiState) {
        compose.setContent {
            OsmVoiceNotesTheme(paintBackground = false) {
                VoiceCaptureOverlayScreen(
                    state = state,
                    onStopAndSaveClick = { clicks.add("stop") },
                    onReviewStagedNoteClick = { clicks.add("review $it") },
                    onDismissClick = { clicks.add("dismiss") },
                    onOpenPermissionSettingsClick = { clicks.add("settings") },
                    silenceTimeoutSeconds = 4
                )
            }
        }
    }

    /** Every clickable node has a description and is at least [minimum] in both directions. */
    private fun assertEveryControlIsAccessible(minimum: Dp = 64.dp) {
        val controls = compose.onAllNodes(hasClickAction()).fetchSemanticsNodes()
        assertTrue(controls.isNotEmpty())
        controls.forEach { node ->
            val description = node.config.getOrNull(SemanticsProperties.ContentDescription)
            assertTrue(!description.isNullOrEmpty(), "Control without a description: ${node.config}")
            with(compose.density) {
                assertTrue(node.size.height.toDp() >= minimum, "$description is ${node.size.height.toDp()} high")
                assertTrue(node.size.width.toDp() >= minimum, "$description is ${node.size.width.toDp()} wide")
            }
        }
    }

    private fun click(description: String) {
        compose.onNodeWithContentDescription(description).performClick()
        compose.waitForIdle()
    }

    @Test
    fun idleRecordScreenOffersRecordingAndDrivingMode() {
        showRecordScreen(VoiceCaptureUiState())

        assertEveryControlIsAccessible()
        compose.onNodeWithText("Tap to record a note").assertIsDisplayed()
        click("Capture a new OpenStreetMap Voice Note")
        click("Open driving mode")
        assertEquals(listOf("record", "driving"), clicks)
    }

    @Test
    fun drivingModeSaysItIsComingSoonAndCanBeLeft() {
        compose.setContent {
            OsmVoiceNotesTheme {
                DrivingModeComingSoonScreen(onBackClick = { clicks.add("back") })
            }
        }

        compose.onNodeWithText("Coming soon").assertIsDisplayed()
        // The top bar arrow is drawn at 40 dp inside the standard 48 dp touch target.
        compose.onNodeWithContentDescription("Back")
            .assertTouchHeightIsEqualTo(48.dp)
            .assertTouchWidthIsEqualTo(48.dp)
        compose.onNodeWithContentDescription("Leave driving mode").assertHeightIsAtLeast(64.dp)
        click("Back")
        click("Leave driving mode")
        assertEquals(listOf("back", "back"), clicks)
    }

    @Test
    fun recordingScreenShowsTheTimeAndCanStopOrCancel() {
        showRecordScreen(recording)

        assertEveryControlIsAccessible()
        compose.onNodeWithText("0:07").assertIsDisplayed()
        compose.onNodeWithText("Stops by itself after 4 s of silence").assertIsDisplayed()
        click("Finish speaking and stage OpenStreetMap voice note")
        click("Cancel and discard this recording")
        assertEquals(listOf("stop", "cancel"), clicks)
    }

    @Test
    fun aSavedNoteCanBeReviewedFromTheRecordScreen() {
        showRecordScreen(saved)

        assertEveryControlIsAccessible()
        click("Review staged voice note on OpenStreetMap")
        assertEquals(listOf("review note_1"), clicks)
    }

    @Test
    fun aDeniedMicrophoneIsExplained() {
        showRecordScreen(denied, permissions = microphoneDenied)

        assertEveryControlIsAccessible()
        compose.onNodeWithText("Microphone access is off").assertIsDisplayed()
        compose.onNodeWithContentDescription("Open app permissions").performScrollTo()
        click("Open app permissions")
        assertEquals(listOf("settings"), clicks)
    }

    @Test
    fun theExplanationGoesOnceTheMicrophoneIsGranted() {
        showRecordScreen(denied, permissions = allGranted)

        compose.onNodeWithText("Microphone access is off").assertDoesNotExist()
        compose.onNodeWithText("Tap to record a note").assertIsDisplayed()
    }

    @Test
    fun productionModeIsNamedInTheTopBar() {
        showRecordScreen(VoiceCaptureUiState(), environment = OsmEnvironment.PRODUCTION)

        compose.onNodeWithText("Production – live").assertIsDisplayed()
    }

    @Test
    fun quickSheetRecordingControlsAreAccessible() {
        showQuickSheet(recording)

        assertEveryControlIsAccessible()
        click("Finish speaking and stage OpenStreetMap voice note")
        click("Cancel and discard this recording")
        assertEquals(listOf("stop", "dismiss"), clicks)
    }

    @Test
    fun quickSheetAfterSavingOffersReview() {
        showQuickSheet(saved)

        assertEveryControlIsAccessible()
        click("Review staged voice note on OpenStreetMap")
        click("Close voice capture overlay")
        assertEquals(listOf("review note_1", "dismiss"), clicks)
    }

    @Test
    fun quickSheetWithoutMicrophoneOpensTheSettings() {
        showQuickSheet(denied)

        assertEveryControlIsAccessible()
        click("Open app permissions")
        assertEquals(listOf("settings"), clicks)
    }
}

package org.osm.voicenotes.android.ui

import androidx.compose.material3.Text
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import kotlinx.datetime.Instant
import org.junit.Rule
import org.junit.runner.RunWith
import org.osm.voicenotes.core.model.CaptureSource
import org.osm.voicenotes.core.model.CardinalDirection
import org.osm.voicenotes.core.model.GeoLocation
import org.osm.voicenotes.core.model.NearbyOsmNote
import org.osm.voicenotes.core.model.NoteStatus
import org.osm.voicenotes.core.model.VoiceNote
import org.osm.voicenotes.core.ui.OsmVoiceNotesTheme
import org.osm.voicenotes.feature.review.NoteReviewDetailScreen
import org.osm.voicenotes.feature.review.NoteReviewDetailUiState
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The review screen keeps button alternatives for moving the pin, and keeps "Discard" and
 * "Upload" on screen. The native map cannot load here, so a placeholder stands in for it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w412dp-h915dp-420dpi") // Pixel 8a
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReviewScreenSemanticsTest {

    @get:Rule
    val compose = createComposeRule()

    private val actions = mutableListOf<String>()
    private val time = Instant.fromEpochSeconds(0)

    private val note = VoiceNote(
        id = "note_1",
        capturedLocation = GeoLocation(47.6062, -122.3321, 6f, capturedAt = time),
        refinedLatitude = 47.6062,
        refinedLongitude = -122.3321,
        rawTranscription = "Broken bench",
        editedText = "Broken bench",
        audioFilePath = "/audio/note_1.m4a",
        audioDurationMillis = 11_000L,
        status = NoteStatus.STAGED_NEEDS_REVIEW,
        captureSource = CaptureSource.IN_APP_BUTTON,
        createdAt = time,
        updatedAt = time
    )
    private val state = NoteReviewDetailUiState(
        note = note,
        editedText = note.editedText,
        refinedLatitude = note.refinedLatitude,
        refinedLongitude = note.refinedLongitude
    )

    private fun show(uiState: NoteReviewDetailUiState = state) {
        compose.setContent {
            OsmVoiceNotesTheme {
                NoteReviewDetailScreen(
                    state = uiState,
                    onPinDragged = { _, _ -> },
                    onNudgePin = { actions.add(it.name) },
                    onResetPinToOriginalGps = { actions.add("reset") },
                    onEditedTextChanged = {},
                    onSelectTargetExistingNote = { actions.add("comment on $it") },
                    onToggleAudioPlayback = { actions.add("play") },
                    onSeekAudio = {},
                    onApproveAndUploadClick = { actions.add("upload") },
                    onDiscardNoteClick = { actions.add("discard") },
                    onBackClick = { actions.add("back") },
                    mapContent = { _, mapModifier -> Text("map", modifier = mapModifier) }
                )
            }
        }
    }

    private fun click(description: String) {
        compose.onNodeWithContentDescription(description).performClick()
        compose.waitForIdle()
    }

    @Test
    fun thePinCanBeNudgedWithFourLargeButtons() {
        show()

        CardinalDirection.entries.forEach { direction ->
            val description = "Move Pin ${direction.name.lowercase()} by 5 meters"
            compose.onNodeWithContentDescription(description)
                .assertIsDisplayed()
                .assertHeightIsAtLeast(48.dp)
                .assertWidthIsAtLeast(48.dp)
            click(description)
        }

        assertEquals(CardinalDirection.entries.map { it.name }, actions)
    }

    @Test
    fun discardAndUploadStayOnScreen() {
        show()

        compose.onNodeWithContentDescription("Approve & Upload New OSM Note").assertIsDisplayed().assertIsEnabled()
        click("Approve & Upload New OSM Note")
        click("Discard staged voice note and delete audio file")

        assertEquals(listOf("upload", "discard"), actions)
    }

    @Test
    fun aNoteWithoutTextCannotBeUploaded() {
        show(state.copy(note = note.copy(editedText = ""), editedText = ""))

        compose.onNodeWithContentDescription("Approve & Upload New OSM Note").assertIsNotEnabled()
    }

    @Test
    fun resetIsOfferedOnlyOnceThePinHasMoved() {
        show(state.copy(pinOffsetMeters = 12.0))

        compose.onNodeWithText("Moved 12 m from GPS fix.").assertIsDisplayed()
        click("Reset pin to original captured GPS coordinates")

        assertEquals(listOf("reset"), actions)
    }

    @Test
    fun nearbyNotesAreBehindACollapsedSection() {
        val nearby = NearbyOsmNote(
            osmNoteId = 42L,
            latitude = 47.6063,
            longitude = -122.3321,
            initialCommentText = "Bench is broken",
            distanceMeters = 11.0,
            status = "open",
            createdAtIso = "2026-12-22T00:00:00Z"
        )
        show(state.copy(nearbyOpenNotes = listOf(nearby)))

        compose.onNodeWithText("Bench is broken").assertDoesNotExist()
        compose.onNodeWithContentDescription("Show nearby open notes: 1 nearby open note").performScrollTo()
        click("Show nearby open notes: 1 nearby open note")
        compose.onNodeWithContentDescription("Add as comment to existing OpenStreetMap Note 42").performScrollTo()
        click("Add as comment to existing OpenStreetMap Note 42")

        assertEquals(listOf("comment on 42"), actions)
    }

    @Test
    fun everyControlIsDescribed() {
        show()

        val controls = compose.onAllNodes(hasClickAction()).fetchSemanticsNodes()

        controls.forEach { control ->
            val description = control.config.getOrNull(SemanticsProperties.ContentDescription)
            assertTrue(!description.isNullOrEmpty(), "Control without a description: ${control.config}")
        }
    }
}

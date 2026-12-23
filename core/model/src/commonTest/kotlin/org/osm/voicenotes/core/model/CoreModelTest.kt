package org.osm.voicenotes.core.model

import kotlinx.datetime.Instant
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CoreModelTest {

    private val sampleInstant = Instant.fromEpochMilliseconds(1_735_000_000_000L)

    @Test
    fun gpsConfidenceClassifiesAccuracyTiersAndMissingFixes() {
        val highConfidence = GeoLocation(
            latitude = 37.7749,
            longitude = -122.4194,
            accuracyMeters = 6.5f,
            capturedAt = sampleInstant
        )
        val moderateConfidence = highConfidence.copy(accuracyMeters = 22.0f)
        val lowConfidence = highConfidence.copy(accuracyMeters = 48.0f)
        val missingFix = GeoLocation.missingLocationPlaceholder(sampleInstant)

        assertEquals(GpsConfidence.HIGH, highConfidence.confidence)
        assertEquals(GpsConfidence.MODERATE, moderateConfidence.confidence)
        assertEquals(GpsConfidence.LOW, lowConfidence.confidence)
        assertEquals(GpsConfidence.MISSING, missingFix.confidence)
    }

    @Test
    fun nudgeCoordinatesShiftsByFiveMetersInAllCardinalDirections() {
        val baseLat = 47.6062
        val baseLon = -122.3321

        for (direction in CardinalDirection.entries) {
            val (nudgedLat, nudgedLon) = GeoLocation.nudgeCoordinates(
                latitude = baseLat,
                longitude = baseLon,
                direction = direction,
                stepMeters = 5.0
            )
            val distance = GeoLocation.distanceMetersBetween(baseLat, baseLon, nudgedLat, nudgedLon)
            assertTrue(
                abs(distance - 5.0) < 0.15,
                "Expected ~5m shift for $direction, got $distance meters"
            )
        }
    }

    @Test
    fun voiceHashtagParserConvertsSpokenPhrasesAndExtractsUniqueHashtags() {
        val rawTranscript = "Missing curb ramp on Main Street hashtag wheelchair and broken light hash tag StreetLamp"
        val normalized = VoiceHashtagParser.normalizeSpokenHashtags(rawTranscript)
        val extracted = VoiceHashtagParser.extractHashtags(rawTranscript)

        assertEquals(
            "Missing curb ramp on Main Street #wheelchair and broken light #streetlamp",
            normalized
        )
        assertEquals(listOf("#wheelchair", "#streetlamp"), extracted)
    }

    @Test
    fun voiceNoteTracksPinOffsetAndPlayableAudioState() {
        val capturedLocation = GeoLocation(
            latitude = 51.5074,
            longitude = -0.1278,
            accuracyMeters = 8.0f,
            bearingDegrees = 90.0f,
            speedMetersPerSecond = 3.5f,
            capturedAt = sampleInstant
        )
        val (refinedLat, refinedLon) = GeoLocation.nudgeCoordinates(
            latitude = capturedLocation.latitude,
            longitude = capturedLocation.longitude,
            direction = CardinalDirection.NORTH,
            stepMeters = 10.0
        )

        val stagedNote = VoiceNote(
            id = "note-1",
            capturedLocation = capturedLocation,
            refinedLatitude = refinedLat,
            refinedLongitude = refinedLon,
            rawTranscription = "Closed footpath ahead",
            editedText = "Closed footpath ahead",
            audioFilePath = "/data/user/0/org.osm.voicenotes/files/audio/note-1.m4a",
            audioDurationMillis = 4_200L,
            status = NoteStatus.STAGED_NEEDS_REVIEW,
            captureSource = CaptureSource.QUICK_SETTINGS_TILE,
            createdAt = sampleInstant,
            updatedAt = sampleInstant
        )

        assertTrue(stagedNote.hasPlayableAudio)
        assertFalse(stagedNote.requiresManualPinPlacement)
        assertTrue(abs(stagedNote.pinOffsetMeters - 10.0) < 0.25)

        val uploadedNote = stagedNote.copy(
            status = NoteStatus.UPLOADED,
            audioFilePath = null,
            uploadedOsmNoteId = 99_123L
        )
        assertFalse(uploadedNote.hasPlayableAudio)
    }

    @Test
    fun appSettingsDefaultAiTagSuggestionsToDisabledAndPresetCatalogGeneratesWikiLinksAndTags() {
        val defaultSettings = AppSettings()
        assertFalse(
            defaultSettings.aiTagSuggestionsEnabled,
            "AI Tag Suggestions must be disabled by default (opt-in)"
        )
        assertEquals(OnDeviceAiModelMode.AUTO_HYBRID, defaultSettings.onDeviceAiModelMode)

        val bundles = OsmPresetAndWikiCatalog.generateTagSuggestionBundles(
            noteText = "New wooden bench with backrest and wheelchair accessible near the unlit gravel footpath"
        )
        assertTrue(bundles.isNotEmpty())

        val benchBundle = bundles.first { it.presetId == "amenity/bench" }
        assertEquals("https://wiki.openstreetmap.org/wiki/Tag:amenity%3Dbench", benchBundle.wikiUrl)
        assertTrue(benchBundle.wikiGuidance.contains("amenity=bench"))

        val tagStrings = benchBundle.suggestedTags.map { it.tagString }.toSet()
        assertTrue("amenity=bench" in tagStrings)
        assertTrue("material=wood" in tagStrings)
        assertTrue("backrest=yes" in tagStrings)
        assertTrue("wheelchair=yes" in tagStrings)
        assertTrue("lit=no" in tagStrings)
        assertTrue("surface=gravel" in tagStrings)

        val benchTag = benchBundle.suggestedTags.first { it.key == "amenity" }
        assertEquals("https://wiki.openstreetmap.org/wiki/Tag:amenity%3Dbench", benchTag.wikiTagUrl)
        assertEquals("https://wiki.openstreetmap.org/wiki/Key:amenity", benchTag.wikiKeyUrl)
    }
}

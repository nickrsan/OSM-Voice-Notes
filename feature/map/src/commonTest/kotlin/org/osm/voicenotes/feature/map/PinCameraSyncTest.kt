package org.osm.voicenotes.feature.map

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PinCameraSyncTest {

    private val pin = MapPosition(47.606200, -122.332100)

    /** About 11 m north of [pin]. */
    private val elsewhere = MapPosition(47.606300, -122.332100)

    /** A few centimetres from [pin]: rounding, not a move. */
    private val almostPin = MapPosition(47.6062001, -122.332100)

    private val sync = PinCameraSync()

    @Test
    fun aPanByHandIsReportedOnceTheMapRests() {
        sync.onUserGestureStarted()

        assertEquals(elsewhere, sync.onCameraIdle(camera = elsewhere, pin = pin))
        assertNull(sync.onCameraIdle(camera = elsewhere, pin = pin))
    }

    @Test
    fun movesMadeByTheAppAreNeverReported() {
        assertNull(sync.onCameraIdle(camera = elsewhere, pin = pin))
    }

    @Test
    fun zoomingAroundThePinDoesNotMoveIt() {
        sync.onUserGestureStarted()

        assertNull(sync.onCameraIdle(camera = almostPin, pin = pin))
    }

    @Test
    fun aPinMovedByTheButtonsMovesTheMap() {
        assertTrue(sync.shouldMoveCamera(camera = pin, pin = elsewhere))
        assertFalse(sync.shouldMoveCamera(camera = pin, pin = almostPin))
    }

    @Test
    fun theMapIsNotMovedUnderTheUsersFinger() {
        sync.onUserGestureStarted()

        assertFalse(sync.shouldMoveCamera(camera = elsewhere, pin = pin))
    }
}

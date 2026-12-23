package org.osm.voicenotes.feature.map

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import kotlin.test.Test
import kotlin.test.assertEquals

/** The blank map was caused by `onStart` and `onResume` never being called. */
class MapViewLifecycleTest {

    private val calls = mutableListOf<String>()
    private val forwarder = MapViewLifecycle(
        onStart = { calls.add("start") },
        onResume = { calls.add("resume") },
        onPause = { calls.add("pause") },
        onStop = { calls.add("stop") },
        onDestroy = { calls.add("destroy") }
    )

    /** The forwarder never looks at the owner. */
    private val owner = object : LifecycleOwner {
        override val lifecycle: Lifecycle get() = error("Not used")
    }

    private fun send(vararg events: Lifecycle.Event) = events.forEach { forwarder.onStateChanged(owner, it) }

    @Test
    fun startsAndResumesWithTheScreen() {
        send(Lifecycle.Event.ON_CREATE, Lifecycle.Event.ON_START, Lifecycle.Event.ON_RESUME)

        assertEquals(listOf("start", "resume"), calls)
    }

    @Test
    fun followsTheScreenToTheBackgroundAndBack() {
        send(Lifecycle.Event.ON_START, Lifecycle.Event.ON_RESUME, Lifecycle.Event.ON_PAUSE)
        send(Lifecycle.Event.ON_STOP, Lifecycle.Event.ON_START, Lifecycle.Event.ON_RESUME)

        assertEquals(listOf("start", "resume", "pause", "stop", "start", "resume"), calls)
    }

    @Test
    fun releasingAResumedMapUnwindsItOnce() {
        send(Lifecycle.Event.ON_START, Lifecycle.Event.ON_RESUME)
        calls.clear()

        forwarder.release()
        forwarder.release()
        send(Lifecycle.Event.ON_DESTROY, Lifecycle.Event.ON_START)

        assertEquals(listOf("pause", "stop", "destroy"), calls)
    }
}

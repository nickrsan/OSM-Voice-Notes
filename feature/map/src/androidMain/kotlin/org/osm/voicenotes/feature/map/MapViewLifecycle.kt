package org.osm.voicenotes.feature.map

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner

/**
 * Forwards the screen's lifecycle to an already created `MapView`, which stays blank unless it is
 * also started and resumed. Every step is called once, in order, and [release] unwinds whatever is
 * still running when the map leaves the screen.
 */
internal class MapViewLifecycle(
    private val onStart: () -> Unit,
    private val onResume: () -> Unit,
    private val onPause: () -> Unit,
    private val onStop: () -> Unit,
    private val onDestroy: () -> Unit
) : LifecycleEventObserver {

    private var state = Lifecycle.State.CREATED

    override fun onStateChanged(source: LifecycleOwner, event: Lifecycle.Event) {
        // ON_CREATE is ignored: the map was created before it started observing.
        if (event == Lifecycle.Event.ON_DESTROY) release() else moveTo(event.targetState)
    }

    fun release() {
        if (state == Lifecycle.State.DESTROYED) return
        moveTo(Lifecycle.State.CREATED)
        onDestroy()
        state = Lifecycle.State.DESTROYED
    }

    private fun moveTo(target: Lifecycle.State) {
        if (state == Lifecycle.State.DESTROYED) return
        if (state == Lifecycle.State.CREATED && target.isAtLeast(Lifecycle.State.STARTED)) {
            onStart()
            state = Lifecycle.State.STARTED
        }
        if (state == Lifecycle.State.STARTED && target == Lifecycle.State.RESUMED) {
            onResume()
            state = Lifecycle.State.RESUMED
        }
        if (state == Lifecycle.State.RESUMED && !target.isAtLeast(Lifecycle.State.RESUMED)) {
            onPause()
            state = Lifecycle.State.STARTED
        }
        if (state == Lifecycle.State.STARTED && !target.isAtLeast(Lifecycle.State.STARTED)) {
            onStop()
            state = Lifecycle.State.CREATED
        }
    }
}

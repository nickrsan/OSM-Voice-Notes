package org.osm.voicenotes.feature.map

import android.content.Context
import android.graphics.PointF
import android.view.View
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import okhttp3.OkHttpClient
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.module.http.HttpRequestUtil
import org.osm.voicenotes.core.model.NearbyOsmNote
import org.osm.voicenotes.core.platform.AppLog
import org.osm.voicenotes.core.ui.OsmAttributionFooter
import org.osm.voicenotes.core.ui.OsmIcons
import kotlin.math.abs

/**
 * Android `actual` implementation of [OsmMapView] backed by MapLibre Native. The pin is drawn at
 * the centre of the view and the map pans under it, so that MapLibre's own gestures give exact
 * positions at any zoom.
 */
@Composable
actual fun OsmMapView(
    viewportState: OsmMapViewportState,
    onPinDragged: (newLatitude: Double, newLongitude: Double) -> Unit,
    onNearbyNoteClicked: (NearbyOsmNote) -> Unit,
    modifier: Modifier
) {
    val context = LocalContext.current
    val latestState by rememberUpdatedState(viewportState)
    val latestOnPinDragged by rememberUpdatedState(onPinDragged)
    val cameraSync = remember { PinCameraSync() }
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var accuracyCircle by remember { mutableStateOf<AccuracyCircle?>(null) }
    val mapView = remember { createMapView(context) }

    MapLifecycleEffect(mapView)

    DisposableEffect(mapView) {
        mapView.addOnDidFailLoadingMapListener { message -> AppLog.warn("Map", "Map failed to load: $message") }
        mapView.getMapAsync { loadedMap ->
            val state = latestState
            loadedMap.setStyle(Style.Builder().fromJson(state.buildOsmRasterStyleJson()))
            loadedMap.cameraPosition = CameraPosition.Builder()
                .target(LatLng(state.refinedLatitude, state.refinedLongitude))
                .zoom(state.zoomLevel)
                .build()
            // North stays up, so that the North / South / East / West buttons match the screen.
            loadedMap.uiSettings.isRotateGesturesEnabled = false
            loadedMap.uiSettings.isTiltGesturesEnabled = false
            loadedMap.addOnCameraMoveStartedListener { reason ->
                if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) {
                    cameraSync.onUserGestureStarted()
                }
            }
            loadedMap.addOnCameraMoveListener {
                accuracyCircle = accuracyCircleOn(loadedMap, latestState)
            }
            loadedMap.addOnCameraIdleListener {
                val target = loadedMap.cameraPosition.target ?: return@addOnCameraIdleListener
                cameraSync.onCameraIdle(
                    camera = MapPosition(target.latitude, target.longitude),
                    pin = MapPosition(latestState.refinedLatitude, latestState.refinedLongitude)
                )?.let { latestOnPinDragged(it.latitude, it.longitude) }
                accuracyCircle = accuracyCircleOn(loadedMap, latestState)
            }
            map = loadedMap
        }
        // Zooming happens around the pin instead of between the fingers, so it never moves the pin.
        val keepPinCentred = View.OnLayoutChangeListener { view, _, _, _, _, _, _, _, _ ->
            mapView.getMapAsync { it.uiSettings.focalPoint = PointF(view.width / 2f, view.height / 2f) }
        }
        mapView.addOnLayoutChangeListener(keepPinCentred)
        onDispose { mapView.removeOnLayoutChangeListener(keepPinCentred) }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clipToBounds()
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .semantics {
                contentDescription = "Interactive OpenStreetMap preview centered at latitude " +
                    "${viewportState.refinedLatitude}, longitude ${viewportState.refinedLongitude}, " +
                    "GPS accuracy ${viewportState.capturedLocation.accuracyMeters.toInt()} meters"
            }
    ) {
        AndroidView(
            factory = { mapView },
            update = {
                val loadedMap = map ?: return@AndroidView
                val target = loadedMap.cameraPosition.target ?: return@AndroidView
                val pin = MapPosition(viewportState.refinedLatitude, viewportState.refinedLongitude)
                if (cameraSync.shouldMoveCamera(MapPosition(target.latitude, target.longitude), pin)) {
                    // Only the position changes; the zoom stays as the user left it.
                    loadedMap.moveCamera(CameraUpdateFactory.newLatLng(LatLng(pin.latitude, pin.longitude)))
                }
                accuracyCircle = accuracyCircleOn(loadedMap, viewportState)
            },
            modifier = Modifier.fillMaxSize()
        )

        // Drawn over the map without any pointer input, so that gestures reach the map.
        val circleColor = MaterialTheme.colorScheme.primary
        Canvas(modifier = Modifier.fillMaxSize()) {
            accuracyCircle?.let { circle ->
                drawCircle(color = circleColor.copy(alpha = 0.2f), radius = circle.radius, center = circle.center)
                drawCircle(
                    color = circleColor,
                    radius = circle.radius,
                    center = circle.center,
                    style = Stroke(width = 2.dp.toPx())
                )
            }
        }

        // The tip of the pin, not its middle, sits on the centre of the map.
        Icon(
            imageVector = OsmIcons.Pin,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
            modifier = Modifier
                .align(Alignment.Center)
                .offset(y = -PIN_SIZE * PIN_TIP_BELOW_CENTRE)
                .size(PIN_SIZE)
        )

        if (viewportState.nearbyOpenNotes.isNotEmpty()) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 8.dp)
            ) {
                viewportState.nearbyOpenNotes.take(3).forEach { nearby ->
                    val distance = nearby.distanceMeters.toInt()
                    AssistChip(
                        onClick = { onNearbyNoteClicked(nearby) },
                        label = { Text("OSM #${nearby.osmNoteId} (${distance}m)") },
                        colors = AssistChipDefaults.assistChipColors(
                            containerColor = MaterialTheme.colorScheme.surface
                        ),
                        modifier = Modifier.semantics {
                            contentDescription = "Comment on nearby OpenStreetMap note ${nearby.osmNoteId}, " +
                                "$distance meters away"
                        }
                    )
                }
            }
        }

        OsmAttributionFooter(
            modifier = Modifier.align(Alignment.BottomEnd)
        )
    }
}

private val PIN_SIZE = 40.dp

/** The pin glyph's tip is 10 of its 24 units below its middle. */
private const val PIN_TIP_BELOW_CENTRE = 10f / 24f

private const val METERS_PER_DEGREE_LATITUDE = 111_320.0

private class AccuracyCircle(val center: Offset, val radius: Float)

/** The GPS accuracy around the captured fix, in the map view's pixels at the current zoom. */
private fun accuracyCircleOn(map: MapLibreMap, state: OsmMapViewportState): AccuracyCircle? {
    val fix = state.capturedLocation
    if (fix.isMissingFix) return null
    val center = map.projection.toScreenLocation(LatLng(fix.latitude, fix.longitude))
    val northEdge = map.projection.toScreenLocation(
        LatLng(fix.latitude + fix.accuracyMeters / METERS_PER_DEGREE_LATITUDE, fix.longitude)
    )
    return AccuracyCircle(Offset(center.x, center.y), abs(center.y - northEdge.y))
}

/** The HTTP client shared by all maps; MapLibre keeps it globally. */
private val tileHttpClient by lazy {
    OkHttpClient.Builder().addInterceptor(OsmTileRequestInterceptor()).build()
}

private fun createMapView(context: Context): MapView {
    runCatching {
        MapLibre.getInstance(context)
        HttpRequestUtil.setOkHttpClient(tileHttpClient)
    }.onFailure { AppLog.error("Map", "Unable to initialise MapLibre", it) }
    return MapView(context).apply { onCreate(null) }
}

/** Starts, resumes, pauses, stops and destroys [mapView] along with the screen. */
@Composable
private fun MapLifecycleEffect(mapView: MapView) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(mapView, lifecycle) {
        val forwarder = MapViewLifecycle(
            onStart = mapView::onStart,
            onResume = mapView::onResume,
            onPause = mapView::onPause,
            onStop = mapView::onStop,
            onDestroy = mapView::onDestroy
        )
        lifecycle.addObserver(forwarder)
        onDispose {
            lifecycle.removeObserver(forwarder)
            forwarder.release()
        }
    }
}

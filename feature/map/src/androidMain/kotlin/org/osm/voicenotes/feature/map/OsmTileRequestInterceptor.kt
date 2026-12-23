package org.osm.voicenotes.feature.map

import okhttp3.Interceptor
import okhttp3.Response
import org.osm.voicenotes.core.model.OsmEnvironment
import org.osm.voicenotes.core.platform.AppLog
import java.io.IOException

/**
 * Sends the app's `User-Agent`, which the OpenStreetMap tile usage policy requires, and logs tile
 * requests that fail. Tile addresses are never logged, because they reveal the location.
 */
internal class OsmTileRequestInterceptor : Interceptor {

    /** An offline phone fails every tile the same way; each kind of failure is logged once in a row. */
    @Volatile
    private var lastLoggedFailure: String? = null

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request().newBuilder()
            .header("User-Agent", OsmEnvironment.OSM_USER_AGENT)
            .build()
        val response = try {
            chain.proceed(request)
        } catch (error: IOException) {
            // The map cancels tiles that scroll out of view; that is not a failure.
            if (!chain.call().isCanceled()) logFailure(error.javaClass.simpleName)
            throw error
        }
        if (response.isSuccessful || response.code == HTTP_NOT_MODIFIED) {
            lastLoggedFailure = null
        } else {
            logFailure("HTTP ${response.code}")
        }
        return response
    }

    private fun logFailure(reason: String) {
        if (reason == lastLoggedFailure) return
        lastLoggedFailure = reason
        AppLog.warn("Map", "Tile request failed: $reason")
    }

    private companion object {
        const val HTTP_NOT_MODIFIED = 304
    }
}

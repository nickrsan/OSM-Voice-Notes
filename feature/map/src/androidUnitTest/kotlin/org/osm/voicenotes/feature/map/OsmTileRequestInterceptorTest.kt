package org.osm.voicenotes.feature.map

import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.osm.voicenotes.core.model.OsmEnvironment
import org.osm.voicenotes.core.platform.AppLog
import org.osm.voicenotes.core.platform.DiagnosticLogSink
import org.osm.voicenotes.core.platform.LogEntry
import java.io.IOException
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Runs the interceptor against canned answers; no tile server is contacted. */
class OsmTileRequestInterceptorTest {

    private val logged = mutableListOf<String>()
    private val userAgents = mutableListOf<String?>()

    /** Status codes to answer with, in order; null stands for no connection. */
    private val answers = ArrayDeque<Int?>()

    private val client = OkHttpClient.Builder()
        .addInterceptor(OsmTileRequestInterceptor())
        .addInterceptor(Interceptor { chain ->
            userAgents.add(chain.request().header("User-Agent"))
            val code = answers.removeFirst() ?: throw IOException("unreachable")
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(code)
                .message("canned")
                .body("".toResponseBody())
                .build()
        })
        .build()

    @BeforeTest
    fun recordTheLog() {
        AppLog.install(object : DiagnosticLogSink {
            override fun write(entry: LogEntry) {
                logged.add(entry.message)
            }
        })
    }

    @AfterTest
    fun resetTheLog() {
        AppLog.reset()
    }

    private fun requestTile() {
        client.newCall(Request.Builder().url("https://tile.openstreetmap.org/17/21000/45000.png").build())
            .execute()
            .close()
    }

    @Test
    fun identifiesTheAppAsTheTilePolicyRequires() {
        answers.add(200)

        requestTile()

        assertEquals(listOf<String?>(OsmEnvironment.OSM_USER_AGENT), userAgents)
        assertEquals(emptyList<String>(), logged)
    }

    @Test
    fun logsAFailureOnceUntilATileSucceedsAndNeverTheTileAddress() {
        answers.addAll(listOf(429, 429, 200, 429))

        repeat(4) { requestTile() }

        assertEquals(listOf("Tile request failed: HTTP 429", "Tile request failed: HTTP 429"), logged)
    }

    @Test
    fun logsAnUnreachableServer() {
        answers.add(null)

        assertFailsWith<IOException> { requestTile() }

        assertEquals(listOf("Tile request failed: IOException"), logged)
    }
}

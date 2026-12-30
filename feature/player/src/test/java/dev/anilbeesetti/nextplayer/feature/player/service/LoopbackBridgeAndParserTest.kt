package dev.anilbeesetti.nextplayer.feature.player.service

import dev.anilbeesetti.nextplayer.core.model.LectureBookmark
import dev.anilbeesetti.nextplayer.feature.player.ui.parseSrtOrVtt
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LoopbackBridgeAndParserTest {

    @Test
    fun loopbackServerHandlesRpcAndNotifiesDisconnect() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val disconnected = CountDownLatch(1)
        val server = LoopbackBridgeServer(
            port = 0,
            scope = scope,
            onRpc = { _, req ->
                val cmd = req["cmd"]?.jsonPrimitive?.contentOrNull.orEmpty()
                buildJsonObject {
                    put(
                        "ok",
                        JsonPrimitive(true),
                    )
                    put(
                        "cmd",
                        JsonPrimitive(cmd),
                    )
                }
            },
            onClientConnected = {
                BridgeStateSnapshot(
                    playing = true,
                    posMs = 1234L,
                    durMs = 9999L,
                    speed = 1.5f,
                    floatingControls = false,
                )
            },
            onClientDisconnected = { disconnected.countDown() },
        )
        try {
            assertTrue(server.start())
            assertTrue(server.boundPort > 0)

            Socket(
                LoopbackBridgeServer.LOOPBACK_HOST,
                server.boundPort,
            ).use { client ->
                client.soTimeout = 3000
                val reader = BufferedReader(InputStreamReader(client.getInputStream()))
                val writer = BufferedWriter(OutputStreamWriter(client.getOutputStream()))

                val hello = reader.readLine()
                assertTrue(hello.contains("\"event\":\"state\""))
                assertTrue(hello.contains("\"posMs\":1234"))
                assertTrue(hello.contains("\"floatingControls\":false"))

                writer.write("{\"cmd\":\"toggle\"}\n")
                writer.flush()
                val reply = reader.readLine()
                assertTrue(reply.contains("\"ok\":true"))
                assertTrue(reply.contains("\"cmd\":\"toggle\""))
            }

            assertTrue(
                disconnected.await(
                    3,
                    TimeUnit.SECONDS,
                ),
            )
        } finally {
            server.stop()
            scope.cancel()
        }
    }

    @Test
    fun parseSrtAndVttExtractsTimestampedCues() {
        val srt = """
            1
            00:00:01,500 --> 00:00:04,000
            <i>Hello</i> theorem

            2
            00:01:05.250 --> 00:01:08.500
            Second line
            continued
        """.trimIndent()
        val cues = parseSrtOrVtt(srt)
        assertEquals(
            2,
            cues.size,
        )
        assertEquals(
            1500L,
            cues[0].startMs,
        )
        assertEquals(
            "Hello theorem",
            cues[0].text,
        )
        assertEquals(
            65250L,
            cues[1].startMs,
        )
        assertEquals(
            "Second line continued",
            cues[1].text,
        )
    }

    @Test
    fun skipSilencePresetParsesWireAliases() {
        assertEquals(
            SkipSilencePreset.MATH_PROOF,
            SkipSilencePreset.fromWireName("Math Proof"),
        )
        assertEquals(
            SkipSilencePreset.FAST_REVISION,
            SkipSilencePreset.fromWireName("fast_revision"),
        )
    }

    @Test
    fun parseBookmarksSupportsPlainTextMarkdownAndJsonRoundTrip() {
        val plain = """
            # Bookmarks — Linear Algebra

            05:30 Eigenvalues intro
            - 01:02:03 Proof of theorem
            * [00:45] - Quick recap
            2. 00:05.250 Quarter second
            12:99 invalid seconds should be ignored
            not a timestamp
        """.trimIndent()
        val parsed = parseBookmarks(plain)
        assertEquals(
            4,
            parsed.size,
        )
        assertEquals(
            BookmarkEntry(
                positionMs = 330_000L,
                label = "Eigenvalues intro",
            ),
            parsed[0],
        )
        assertEquals(
            BookmarkEntry(
                positionMs = 3_723_000L,
                label = "Proof of theorem",
            ),
            parsed[1],
        )
        assertEquals(
            BookmarkEntry(
                positionMs = 45_000L,
                label = "Quick recap",
            ),
            parsed[2],
        )
        assertEquals(
            BookmarkEntry(
                positionMs = 5_250L,
                label = "Quarter second",
            ),
            parsed[3],
        )

        val bookmarks = listOf(
            LectureBookmark(
                id = 1L,
                mediaUri = "content://video/1",
                positionMs = 330_000L,
                label = "Eigenvalues",
            ),
            LectureBookmark(
                id = 2L,
                mediaUri = "content://video/1",
                positionMs = 3_723_000L,
                label = "Proof",
            ),
        )
        val jsonOut = exportBookmarksAsJson(
            bookmarks = bookmarks,
            mediaUri = "content://video/1",
            title = "Lecture 01",
        )
        val fromJson = parseBookmarks(jsonOut)
        assertEquals(
            listOf(
                BookmarkEntry(
                    positionMs = 330_000L,
                    label = "Eigenvalues",
                ),
                BookmarkEntry(
                    positionMs = 3_723_000L,
                    label = "Proof",
                ),
            ),
            fromJson,
        )

        val mdOut = exportBookmarksAsMarkdown(
            bookmarks = bookmarks,
            title = "Lecture 01",
        )
        val fromMd = parseBookmarks(mdOut)
        assertEquals(
            fromJson,
            fromMd,
        )
    }

    @Test
    fun parseBookmarksHandlesAlternativeJsonFieldsAndInvalidInputs() {
        val rawJson = """
            [
              {"position_ms": 12000, "title": "Snake case"},
              {"seconds": 90.5, "name": "Seconds"},
              {"timestamp": "1:05:10", "text": "Clock string"},
              {"position_ms": -5, "label": "Negative ignored"}
            ]
        """.trimIndent()
        val entries = parseBookmarks(rawJson)
        assertEquals(
            3,
            entries.size,
        )
        assertEquals(
            12_000L,
            entries[0].positionMs,
        )
        assertEquals(
            "Snake case",
            entries[0].label,
        )
        assertEquals(
            90_500L,
            entries[1].positionMs,
        )
        assertEquals(
            3_910_000L,
            entries[2].positionMs,
        )
        assertEquals(
            emptyList<BookmarkEntry>(),
            parseBookmarks(""),
        )
        assertEquals(
            emptyList<BookmarkEntry>(),
            parseBookmarks("{not valid json"),
        )
        assertNull(parseTimestampToMs("12:60"))
        assertEquals(
            "00:00",
            formatBookmarkTimestamp(-100L),
        )
        assertEquals(
            "01:02:03",
            formatBookmarkTimestamp(3_723_000L),
        )
    }

    @Test
    fun frameCaptureFileNameAndDimensionsHandleEdgeCases() {
        assertEquals(
            "Lecture_05_Matrix_01-02-03_450.png",
            buildFrameFileName(
                videoTitle = "Lecture 05: Matrix?.mkv",
                positionMs = 3_723_450L,
            ),
        )
        assertEquals(
            "NextPlayer_00-00-00_000.png",
            buildFrameFileName(
                videoTitle = "   ",
                positionMs = -50L,
            ),
        )
        assertEquals(
            1920 to 1080,
            computeCaptureDimensions(
                videoWidth = 1920,
                videoHeight = 1080,
                pixelWidthHeightRatio = 1f,
                viewWidth = 800,
                viewHeight = 450,
            ),
        )
        assertEquals(
            800 to 450,
            computeCaptureDimensions(
                videoWidth = 0,
                videoHeight = 0,
                pixelWidthHeightRatio = 1f,
                viewWidth = 800,
                viewHeight = 450,
            ),
        )
        assertEquals(
            3840 to 2160,
            computeCaptureDimensions(
                videoWidth = 7680,
                videoHeight = 4320,
                pixelWidthHeightRatio = 1f,
                viewWidth = 1920,
                viewHeight = 1080,
            ),
        )
        assertEquals(
            "Lecture_1.2_-_Fluids",
            sanitizeTitleForFileName("Lecture 1.2 - Fluids.mp4"),
        )
    }

    @Test
    fun parseBookmarksHandlesEdgePlainTextSingleObjectAndNonPrimitiveJson() {
        val edgeText = """
            12:345 bogus
            12:34:567 also bogus
            - 00:05 -3dB gain
            (05:30) Paren timestamp
            01:15: Colon label
            02:00-HyphenLabel
        """.trimIndent()
        val parsedEdge = parseBookmarks(edgeText)
        assertEquals(
            listOf(
                BookmarkEntry(
                    positionMs = 5_000L,
                    label = "-3dB gain",
                ),
                BookmarkEntry(
                    positionMs = 330_000L,
                    label = "Paren timestamp",
                ),
                BookmarkEntry(
                    positionMs = 75_000L,
                    label = "Colon label",
                ),
                BookmarkEntry(
                    positionMs = 120_000L,
                    label = "HyphenLabel",
                ),
            ),
            parsedEdge,
        )

        val singleObj = parseBookmarks("""{"positionMs": 5000, "label": "SingleObj"}""")
        assertEquals(
            listOf(
                BookmarkEntry(
                    positionMs = 5_000L,
                    label = "SingleObj",
                ),
            ),
            singleObj,
        )

        val mixedMalformed = """
            [
              {"positionMs": 1000, "label": {"nested": true}, "title": "Fallback"},
              {"timestamp": {"bad": 1}, "label": "Skipped"},
              {"positionMs": 2000, "label": [1, 2]}
            ]
        """.trimIndent()
        assertEquals(
            listOf(
                BookmarkEntry(
                    positionMs = 1_000L,
                    label = "Fallback",
                ),
                BookmarkEntry(
                    positionMs = 2_000L,
                    label = "",
                ),
            ),
            parseBookmarks(mixedMalformed),
        )
    }
}

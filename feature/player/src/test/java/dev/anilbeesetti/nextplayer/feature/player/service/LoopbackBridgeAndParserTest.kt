package dev.anilbeesetti.nextplayer.feature.player.service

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
}

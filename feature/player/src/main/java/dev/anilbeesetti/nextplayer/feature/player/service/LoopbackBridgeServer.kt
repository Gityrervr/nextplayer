package dev.anilbeesetti.nextplayer.feature.player.service

import android.util.Log
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject

@Serializable
data class BridgeAbPayload(
    val aMs: Long? = null,
    val bMs: Long? = null,
    val active: Boolean = false,
)

@Serializable
data class BridgeStateSnapshot(
    val playing: Boolean = false,
    val uri: String? = null,
    val title: String? = null,
    val posMs: Long = 0L,
    val durMs: Long = 0L,
    val speed: Float = 1.0f,
    val skipSilence: Boolean = false,
    val inSilence: Boolean = false,
    val loudnessMb: Int = 0,
    val ab: BridgeAbPayload = BridgeAbPayload(),
    val chapter: String? = null,
    val cue: String? = null,
    val displayId: Int = 0,
    val floatingControls: Boolean = true,
)

@Serializable
data class BridgePushEvent(
    val event: String,
    val playing: Boolean,
    val uri: String? = null,
    val title: String? = null,
    val posMs: Long,
    val durMs: Long,
    val speed: Float,
    val skipSilence: Boolean,
    val inSilence: Boolean,
    val loudnessMb: Int,
    val ab: BridgeAbPayload,
    val chapter: String? = null,
    val cue: String? = null,
    val displayId: Int,
    val floatingControls: Boolean = true,
)

class LoopbackBridgeServer(
    private val port: Int = DEFAULT_PORT,
    private val scope: CoroutineScope,
    private val onRpc: suspend (clientId: String, request: JsonObject) -> JsonObject,
    private val onClientConnected: suspend (clientId: String) -> BridgeStateSnapshot,
    private val onClientDisconnected: suspend (clientId: String) -> Unit,
) {
    private class ClientConnection(
        val id: String,
        val socket: Socket,
        val writer: BufferedWriter,
    ) {
        private val writeLock = Any()

        fun sendLine(line: String): Boolean = synchronized(writeLock) {
            runCatching {
                writer.write(line)
                writer.newLine()
                writer.flush()
                true
            }.getOrDefault(false)
        }

        fun closeQuietly() {
            runCatching { socket.close() }
        }
    }

    private val json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    private val running = AtomicBoolean(false)
    private val clientIdCounter = AtomicLong(0L)
    private val clients = ConcurrentHashMap<String, ClientConnection>()

    @Volatile
    private var serverSocket: ServerSocket? = null

    val hasClients: Boolean
        get() = clients.isNotEmpty()

    val boundPort: Int
        get() = serverSocket?.localPort ?: -1

    fun start(): Boolean {
        val started = running.compareAndSet(
            false,
            true,
        )
        if (!started) return true
        val socket = runCatching {
            ServerSocket().apply {
                reuseAddress = true
                bind(
                    InetSocketAddress(
                        InetAddress.getByName(LOOPBACK_HOST),
                        port,
                    ),
                )
            }
        }.onFailure { error ->
            runCatching {
                Log.w(
                    TAG,
                    "Failed to bind loopback bridge on $LOOPBACK_HOST:$port",
                    error,
                )
            }
            running.set(false)
        }.getOrNull() ?: return false

        serverSocket = socket
        runCatching {
            Log.i(
                TAG,
                "Loopback NDJSON bridge listening on $LOOPBACK_HOST:${socket.localPort}",
            )
        }

        thread(
            isDaemon = true,
            name = "np-bridge-accept",
        ) {
            acceptLoop(socket)
        }
        return true
    }

    fun stop() {
        val stopped = running.compareAndSet(
            true,
            false,
        )
        if (!stopped) return
        runCatching { serverSocket?.close() }
        serverSocket = null
        val snapshot = clients.values.toList()
        clients.clear()
        snapshot.forEach { it.closeQuietly() }
    }

    fun broadcast(event: String, snapshot: BridgeStateSnapshot) {
        if (!running.get() || clients.isEmpty()) return
        val payload = BridgePushEvent(
            event = event,
            playing = snapshot.playing,
            uri = snapshot.uri,
            title = snapshot.title,
            posMs = snapshot.posMs,
            durMs = snapshot.durMs,
            speed = snapshot.speed,
            skipSilence = snapshot.skipSilence,
            inSilence = snapshot.inSilence,
            loudnessMb = snapshot.loudnessMb,
            ab = snapshot.ab,
            chapter = snapshot.chapter,
            cue = snapshot.cue,
            displayId = snapshot.displayId,
            floatingControls = snapshot.floatingControls,
        )
        val encoded = json.encodeToString(
            serializer = BridgePushEvent.serializer(),
            value = payload,
        )
        scope.launch(Dispatchers.IO) {
            val deadIds = mutableListOf<String>()
            clients.forEach { (id, client) ->
                if (!client.sendLine(encoded)) {
                    deadIds.add(id)
                }
            }
            deadIds.forEach { id ->
                clients.remove(id)?.closeQuietly()
                onClientDisconnected(id)
            }
        }
    }

    private fun acceptLoop(server: ServerSocket) {
        while (running.get() && !server.isClosed) {
            val socket = runCatching { server.accept() }.getOrNull() ?: break
            val clientId = "c-${clientIdCounter.incrementAndGet()}"
            thread(
                isDaemon = true,
                name = "np-bridge-$clientId",
            ) {
                handleClient(
                    clientId = clientId,
                    socket = socket,
                )
            }
        }
    }

    private fun handleClient(clientId: String, socket: Socket) {
        socket.tcpNoDelay = true
        val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
        val writer = BufferedWriter(OutputStreamWriter(socket.getOutputStream()))
        val connection = ClientConnection(
            id = clientId,
            socket = socket,
            writer = writer,
        )
        clients[clientId] = connection

        try {
            val initialSnapshot = runBlocking { onClientConnected(clientId) }
            val helloLine = json.encodeToString(
                serializer = BridgePushEvent.serializer(),
                value = BridgePushEvent(
                    event = "state",
                    playing = initialSnapshot.playing,
                    uri = initialSnapshot.uri,
                    title = initialSnapshot.title,
                    posMs = initialSnapshot.posMs,
                    durMs = initialSnapshot.durMs,
                    speed = initialSnapshot.speed,
                    skipSilence = initialSnapshot.skipSilence,
                    inSilence = initialSnapshot.inSilence,
                    loudnessMb = initialSnapshot.loudnessMb,
                    ab = initialSnapshot.ab,
                    chapter = initialSnapshot.chapter,
                    cue = initialSnapshot.cue,
                    displayId = initialSnapshot.displayId,
                    floatingControls = initialSnapshot.floatingControls,
                ),
            )
            if (!connection.sendLine(helloLine)) return

            while (running.get() && !socket.isClosed) {
                val line = reader.readLine() ?: break
                val trimmed = line.trim()
                if (trimmed.isEmpty()) continue
                val response = runCatching {
                    val requestObj = json.parseToJsonElement(trimmed).jsonObject
                    runBlocking {
                        onRpc(
                            clientId,
                            requestObj,
                        )
                    }
                }.getOrElse { error ->
                    buildJsonObject {
                        put(
                            "ok",
                            JsonPrimitive(false),
                        )
                        put(
                            "error",
                            JsonPrimitive(error.message ?: "invalid_json"),
                        )
                    }
                }
                if (!connection.sendLine(response.toString())) break
            }
        } catch (_: Exception) {
            // Client disconnected or socket closed during teardown.
        } finally {
            clients.remove(clientId)
            connection.closeQuietly()
            scope.launch {
                runCatching { onClientDisconnected(clientId) }
            }
        }
    }

    companion object {
        const val LOOPBACK_HOST = "127.0.0.1"
        const val DEFAULT_PORT = 47827
        private const val TAG = "LoopbackBridgeServer"
    }
}

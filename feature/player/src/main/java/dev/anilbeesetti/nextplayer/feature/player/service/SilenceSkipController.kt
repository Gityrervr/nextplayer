package dev.anilbeesetti.nextplayer.feature.player.service

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.SystemClock
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import dev.anilbeesetti.nextplayer.core.model.PlayerPreferences
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class SilenceSampleState {
    SPEECH,
    SILENCE_SPEED,
    MARGIN_OR_DIRECT_SKIP,
}

data class LoudnessHistorySample(val loudness: Float, val state: SilenceSampleState)

data class SilenceLiveStatus(
    val currentLoudness: Float = 0f,
    val effectiveSpeed: Float = 1f,
    val isInSilence: Boolean = false,
    val history: List<LoudnessHistorySample> = emptyList(),
)

object SilenceVisualizerBus {
    private const val MAX_HISTORY_SAMPLES = 60

    private val _status = MutableStateFlow(SilenceLiveStatus())
    val status: StateFlow<SilenceLiveStatus> = _status.asStateFlow()

    @Volatile
    var latestProcessorLoudness: Float = 0f

    @Volatile
    var lastProcessorUpdateMs: Long = 0L

    fun onProcessorLoudness(loudness: Float) {
        latestProcessorLoudness = loudness
        lastProcessorUpdateMs = SystemClock.elapsedRealtime()
    }

    fun pushSample(loudness: Float, effectiveSpeed: Float, sampleState: SilenceSampleState) {
        val current = _status.value
        val sample = LoudnessHistorySample(
            loudness = loudness,
            state = sampleState,
        )
        val updatedHistory = (current.history + sample).takeLast(MAX_HISTORY_SAMPLES)
        _status.value = SilenceLiveStatus(
            currentLoudness = loudness,
            effectiveSpeed = effectiveSpeed,
            isInSilence = sampleState != SilenceSampleState.SPEECH,
            history = updatedHistory,
        )
    }

    fun reset(regularSpeed: Float = 1f) {
        latestProcessorLoudness = 0f
        _status.value = SilenceLiveStatus(effectiveSpeed = regularSpeed)
    }
}

@UnstableApi
class SilenceAnalysisAudioProcessor : BaseAudioProcessor() {

    override fun onConfigure(
        inputAudioFormat: AudioProcessor.AudioFormat,
    ): AudioProcessor.AudioFormat = when (inputAudioFormat.encoding) {
        C.ENCODING_PCM_16BIT,
        C.ENCODING_PCM_8BIT,
        C.ENCODING_PCM_FLOAT,
        C.ENCODING_PCM_24BIT,
        C.ENCODING_PCM_32BIT,
        -> inputAudioFormat

        else -> AudioProcessor.AudioFormat.NOT_SET
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        val loudness = computeNormalizedRms(
            buffer = inputBuffer.duplicate(),
            encoding = inputAudioFormat.encoding,
        )
        SilenceVisualizerBus.onProcessorLoudness(loudness)

        val outputBuffer = replaceOutputBuffer(remaining)
        outputBuffer.put(inputBuffer)
        outputBuffer.flip()
    }

    companion object {
        fun computeNormalizedRms(buffer: ByteBuffer, encoding: Int): Float {
            buffer.order(ByteOrder.LITTLE_ENDIAN)
            var sumSquares = 0.0
            var count = 0
            val step = 4

            when (encoding) {
                C.ENCODING_PCM_16BIT -> {
                    val shorts = buffer.asShortBuffer()
                    val limit = shorts.remaining()
                    var i = 0
                    while (i < limit) {
                        val sample = shorts.get(i).toDouble() / 32768.0
                        sumSquares += sample * sample
                        count++
                        i += step
                    }
                }

                C.ENCODING_PCM_FLOAT -> {
                    val floats = buffer.asFloatBuffer()
                    val limit = floats.remaining()
                    var i = 0
                    while (i < limit) {
                        val sample = floats.get(i).toDouble().coerceIn(
                            minimumValue = -1.0,
                            maximumValue = 1.0,
                        )
                        sumSquares += sample * sample
                        count++
                        i += step
                    }
                }

                C.ENCODING_PCM_8BIT -> {
                    val limit = buffer.limit()
                    var i = buffer.position()
                    while (i < limit) {
                        val sample = ((buffer.get(i).toInt() and 0xFF) - 128) / 128.0
                        sumSquares += sample * sample
                        count++
                        i += step
                    }
                }

                else -> {
                    val shorts = buffer.asShortBuffer()
                    val limit = shorts.remaining()
                    var i = 0
                    while (i < limit) {
                        val sample = shorts.get(i).toDouble() / 32768.0
                        sumSquares += sample * sample
                        count++
                        i += step
                    }
                }
            }

            if (count == 0) return 0f
            return sqrt(sumSquares / count).toFloat().coerceIn(
                minimumValue = 0f,
                maximumValue = 1f,
            )
        }
    }
}

@UnstableApi
class SilenceSkipController(
    private val context: Context,
    private val scope: CoroutineScope,
    private val preferencesProvider: () -> PlayerPreferences,
) {
    companion object {
        private const val BUCKET_DURATION_MS = 50L
        private const val TICK_INTERVAL_MS = 40L
        private const val MAX_BUCKETS = 288_000
    }

    @Volatile
    var isSkipSilenceEnabled: Boolean = false
        private set

    @Volatile
    private var baseRegularSpeed: Float = 1f

    @Volatile
    private var isApplyingSilenceSpeed: Boolean = false

    @Volatile
    private var scanCompleted: Boolean = false

    private val scannedLoudnessBuckets = CopyOnWriteArrayList<Float>()
    private var currentScannedMediaId: String? = null
    private var player: ExoPlayer? = null
    private var monitorJob: Job? = null
    private var scanJob: Job? = null

    private val playerListener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) return
            restartScannerForCurrentMedia()
        }

        override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
            if (!isApplyingSilenceSpeed) {
                baseRegularSpeed = playbackParameters.speed
            }
        }
    }

    fun attach(exoPlayer: ExoPlayer) {
        player = exoPlayer
        baseRegularSpeed = exoPlayer.playbackParameters.speed
        exoPlayer.addListener(playerListener)
    }

    fun detach() {
        monitorJob?.cancel()
        scanJob?.cancel()
        player?.removeListener(playerListener)
        player = null
    }

    fun setRegularSpeedFromUser(speed: Float) {
        baseRegularSpeed = speed.coerceIn(
            minimumValue = 0.25f,
            maximumValue = 8.0f,
        )
        val exoPlayer = player ?: return
        if (!isSkipSilenceEnabled || !SilenceVisualizerBus.status.value.isInSilence) {
            isApplyingSilenceSpeed = false
            exoPlayer.setPlaybackSpeed(baseRegularSpeed)
        }
    }

    fun getRegularSpeed(): Float = baseRegularSpeed

    fun setEnabled(enabled: Boolean) {
        if (isSkipSilenceEnabled == enabled) return
        isSkipSilenceEnabled = enabled
        val exoPlayer = player ?: return

        if (enabled) {
            baseRegularSpeed = exoPlayer.playbackParameters.speed
            restartScannerForCurrentMedia()
            startMonitoringLoop()
        } else {
            monitorJob?.cancel()
            monitorJob = null
            scanJob?.cancel()
            scanJob = null
            isApplyingSilenceSpeed = true
            exoPlayer.skipSilenceEnabled = false
            exoPlayer.setPlaybackSpeed(baseRegularSpeed)
            isApplyingSilenceSpeed = false
            SilenceVisualizerBus.reset(regularSpeed = baseRegularSpeed)
        }
    }

    private fun restartScannerForCurrentMedia() {
        scanJob?.cancel()
        scannedLoudnessBuckets.clear()
        scanCompleted = false
        if (!isSkipSilenceEnabled) return

        val exoPlayer = player ?: return
        val mediaItem = exoPlayer.currentMediaItem ?: return
        val uri = mediaItem.localConfiguration?.uri ?: mediaItem.mediaId.toUri()
        currentScannedMediaId = mediaItem.mediaId

        scanJob = scope.launch(Dispatchers.Default) {
            scanAudioLoudnessBuckets(uri)
        }
    }

    private fun startMonitoringLoop() {
        monitorJob?.cancel()
        monitorJob = scope.launch(Dispatchers.Main) {
            var silenceStartedAtMs: Long? = null
            var lastPositionMs = -1L

            while (isActive && isSkipSilenceEnabled) {
                val exoPlayer = player
                if (exoPlayer == null || !exoPlayer.isPlaying) {
                    delay(TICK_INTERVAL_MS)
                    continue
                }

                val prefs = preferencesProvider()
                val threshold = prefs.skipSilenceThreshold.coerceIn(
                    minimumValue = 0.0005f,
                    maximumValue = 0.5f,
                )
                val silenceSpeedMultiplier = prefs.skipSilenceSpeed.coerceIn(
                    minimumValue = 1.0f,
                    maximumValue = 8.0f,
                )
                val marginBeforeMs = prefs.skipSilenceMarginBeforeMs.toLong().coerceAtLeast(0L)
                val marginAfterMs = prefs.skipSilenceMarginAfterMs.toLong().coerceAtLeast(0L)
                val directSkipEnabled = prefs.skipSilenceDirectSkipEnabled
                val minDirectSkipGapMs =
                    prefs.skipSilenceMinGapForDirectSkipMs.coerceAtLeast(1000L)

                val currentPosMs = exoPlayer.currentPosition.coerceAtLeast(0L)
                if (lastPositionMs >= 0L && abs(currentPosMs - lastPositionMs) > 2500L) {
                    silenceStartedAtMs = null
                }
                lastPositionMs = currentPosMs

                val currentBucket = (currentPosMs / BUCKET_DURATION_MS).toInt()
                val bucketLoudness = if (currentBucket in 0 until scannedLoudnessBuckets.size) {
                    scannedLoudnessBuckets[currentBucket]
                } else {
                    null
                }

                val nowElapsed = SystemClock.elapsedRealtime()
                val liveLoudness = if (
                    nowElapsed - SilenceVisualizerBus.lastProcessorUpdateMs < 250L
                ) {
                    SilenceVisualizerBus.latestProcessorLoudness
                } else {
                    bucketLoudness ?: 0f
                }
                val effectiveLoudness = bucketLoudness ?: liveLoudness

                val gapRange = findSilenceGapAt(
                    bucketIndex = currentBucket,
                    threshold = threshold,
                )

                var sampleState = SilenceSampleState.SPEECH
                var targetSpeed = baseRegularSpeed

                if (gapRange != null) {
                    exoPlayer.skipSilenceEnabled = false
                    val gapStartMs = gapRange.first.toLong() * BUCKET_DURATION_MS
                    val gapEndMs = gapRange.second.toLong() * BUCKET_DURATION_MS
                    val gapDurationMs = gapEndMs - gapStartMs

                    val inActiveSilenceWindow =
                        currentPosMs >= gapStartMs + marginAfterMs &&
                            currentPosMs < gapEndMs - marginBeforeMs

                    if (inActiveSilenceWindow) {
                        if (directSkipEnabled && gapDurationMs >= minDirectSkipGapMs) {
                            val skipTargetMs = (gapEndMs - marginBeforeMs).coerceAtLeast(
                                currentPosMs + 200L,
                            )
                            if (
                                skipTargetMs > currentPosMs + 250L &&
                                exoPlayer.isCurrentMediaItemSeekable
                            ) {
                                sampleState = SilenceSampleState.MARGIN_OR_DIRECT_SKIP
                                exoPlayer.seekTo(skipTargetMs)
                                lastPositionMs = skipTargetMs
                                silenceStartedAtMs = null
                            } else {
                                sampleState = SilenceSampleState.SILENCE_SPEED
                                targetSpeed = (baseRegularSpeed * silenceSpeedMultiplier).coerceIn(
                                    minimumValue = 0.25f,
                                    maximumValue = 8.0f,
                                )
                            }
                        } else {
                            sampleState = SilenceSampleState.SILENCE_SPEED
                            targetSpeed = (baseRegularSpeed * silenceSpeedMultiplier).coerceIn(
                                minimumValue = 0.25f,
                                maximumValue = 8.0f,
                            )
                        }
                    } else {
                        sampleState = SilenceSampleState.MARGIN_OR_DIRECT_SKIP
                        targetSpeed = baseRegularSpeed
                    }
                } else if (effectiveLoudness < threshold) {
                    val startMs = silenceStartedAtMs ?: currentPosMs.also {
                        silenceStartedAtMs = it
                    }
                    val silentForMs = (currentPosMs - startMs).coerceAtLeast(0L)
                    if (silentForMs >= marginAfterMs) {
                        if (
                            directSkipEnabled &&
                            silentForMs >= minDirectSkipGapMs &&
                            exoPlayer.isCurrentMediaItemSeekable
                        ) {
                            sampleState = SilenceSampleState.MARGIN_OR_DIRECT_SKIP
                            exoPlayer.skipSilenceEnabled = true
                            targetSpeed = (baseRegularSpeed * silenceSpeedMultiplier).coerceIn(
                                minimumValue = 0.25f,
                                maximumValue = 8.0f,
                            )
                        } else {
                            sampleState = SilenceSampleState.SILENCE_SPEED
                            exoPlayer.skipSilenceEnabled = false
                            targetSpeed = (baseRegularSpeed * silenceSpeedMultiplier).coerceIn(
                                minimumValue = 0.25f,
                                maximumValue = 8.0f,
                            )
                        }
                    } else {
                        sampleState = SilenceSampleState.MARGIN_OR_DIRECT_SKIP
                        targetSpeed = baseRegularSpeed
                    }
                } else {
                    silenceStartedAtMs = null
                    exoPlayer.skipSilenceEnabled = false
                    sampleState = SilenceSampleState.SPEECH
                    targetSpeed = baseRegularSpeed
                }

                if (abs(exoPlayer.playbackParameters.speed - targetSpeed) > 0.01f) {
                    isApplyingSilenceSpeed = true
                    exoPlayer.setPlaybackSpeed(targetSpeed)
                    isApplyingSilenceSpeed = false
                }

                SilenceVisualizerBus.pushSample(
                    loudness = effectiveLoudness,
                    effectiveSpeed = targetSpeed,
                    sampleState = sampleState,
                )

                delay(TICK_INTERVAL_MS)
            }
        }
    }

    private fun findSilenceGapAt(bucketIndex: Int, threshold: Float): Pair<Int, Int>? {
        val size = scannedLoudnessBuckets.size
        if (bucketIndex !in 0 until size) return null
        if (scannedLoudnessBuckets[bucketIndex] >= threshold) return null

        var start = bucketIndex
        while (start > 0 && scannedLoudnessBuckets[start - 1] < threshold) {
            start--
        }
        var end = bucketIndex + 1
        while (end < size && scannedLoudnessBuckets[end] < threshold) {
            end++
        }

        if (!scanCompleted && end == size) {
            val scannedGapMs = (end - start).toLong() * BUCKET_DURATION_MS
            val minDirectGapMs = preferencesProvider().skipSilenceMinGapForDirectSkipMs
            if (scannedGapMs < minDirectGapMs) {
                return start to end
            }
            return if (end - bucketIndex > 40) start to (end - 5) else null
        }
        return start to end
    }

    private fun scanAudioLoudnessBuckets(uri: Uri) {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            val scheme = uri.scheme?.lowercase(Locale.ROOT)
            when (scheme) {
                "content" -> {
                    context.contentResolver.openFileDescriptor(
                        uri,
                        "r",
                    )?.use { pfd ->
                        extractor.setDataSource(pfd.fileDescriptor)
                    } ?: return
                }

                "file", null -> {
                    val path = uri.path ?: return
                    extractor.setDataSource(path)
                }

                else -> return
            }

            var audioTrackIndex = -1
            var audioFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: ""
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    audioFormat = format
                    break
                }
            }
            if (audioTrackIndex < 0 || audioFormat == null) return

            extractor.selectTrack(audioTrackIndex)
            val mime = audioFormat.getString(MediaFormat.KEY_MIME) ?: return
            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(
                audioFormat,
                null,
                null,
                0,
            )
            codec.start()

            val bufferInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var pcmEncoding = C.ENCODING_PCM_16BIT

            var currentBucketIndex = 0
            var bucketSumSquares = 0.0
            var bucketSampleCount = 0

            while (!outputDone && currentBucketIndex < MAX_BUCKETS && isSkipSilenceEnabled) {
                if (!inputDone) {
                    val inputBufferIndex = codec.dequeueInputBuffer(5_000L)
                    if (inputBufferIndex >= 0) {
                        val inputBuffer = codec.getInputBuffer(inputBufferIndex)
                        if (inputBuffer != null) {
                            val sampleSize = extractor.readSampleData(
                                inputBuffer,
                                0,
                            )
                            if (sampleSize < 0) {
                                codec.queueInputBuffer(
                                    inputBufferIndex,
                                    0,
                                    0,
                                    0L,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                                )
                                inputDone = true
                            } else {
                                val presentationTimeUs = extractor.sampleTime
                                codec.queueInputBuffer(
                                    inputBufferIndex,
                                    0,
                                    sampleSize,
                                    presentationTimeUs,
                                    0,
                                )
                                extractor.advance()
                            }
                        }
                    }
                }

                val outputBufferIndex = codec.dequeueOutputBuffer(
                    bufferInfo,
                    5_000L,
                )
                if (outputBufferIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val outFormat = codec.outputFormat
                    if (outFormat.containsKey("pcm-encoding")) {
                        pcmEncoding = outFormat.getInteger("pcm-encoding")
                    }
                } else if (outputBufferIndex >= 0) {
                    val outputBuffer = codec.getOutputBuffer(outputBufferIndex)
                    if (outputBuffer != null && bufferInfo.size > 0) {
                        outputBuffer.position(bufferInfo.offset)
                        outputBuffer.limit(bufferInfo.offset + bufferInfo.size)
                        val rms = SilenceAnalysisAudioProcessor.computeNormalizedRms(
                            buffer = outputBuffer,
                            encoding = pcmEncoding,
                        )
                        val ptsMs = max(
                            0L,
                            bufferInfo.presentationTimeUs / 1000L,
                        )
                        val targetBucket = min(
                            MAX_BUCKETS - 1,
                            (ptsMs / BUCKET_DURATION_MS).toInt(),
                        )
                        while (currentBucketIndex < targetBucket) {
                            val bucketRms = if (bucketSampleCount > 0) {
                                (bucketSumSquares / bucketSampleCount).toFloat()
                            } else {
                                rms
                            }
                            scannedLoudnessBuckets.add(bucketRms)
                            currentBucketIndex++
                            bucketSumSquares = 0.0
                            bucketSampleCount = 0
                        }
                        bucketSumSquares += rms.toDouble()
                        bucketSampleCount++
                    }
                    codec.releaseOutputBuffer(
                        outputBufferIndex,
                        false,
                    )
                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        outputDone = true
                    }
                }
            }

            if (bucketSampleCount > 0) {
                scannedLoudnessBuckets.add((bucketSumSquares / bucketSampleCount).toFloat())
            }
            scanCompleted = true
        } catch (_: Throwable) {
            // Fall back to live AudioProcessor analysis if MediaExtractor/MediaCodec cannot scan.
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }
}

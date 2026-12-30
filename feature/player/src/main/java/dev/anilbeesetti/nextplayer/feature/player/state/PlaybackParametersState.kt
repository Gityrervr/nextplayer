package dev.anilbeesetti.nextplayer.feature.player.state

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.media3.common.Player
import androidx.media3.common.listen
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaController
import dev.anilbeesetti.nextplayer.feature.player.service.getSkipSilenceEnabled
import dev.anilbeesetti.nextplayer.feature.player.service.setSkipSilenceEnabled
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@UnstableApi
@Composable
fun rememberPlaybackParametersState(player: Player): PlaybackParametersState {
    val scope = rememberCoroutineScope()
    val playbackParametersState = remember(player) {
        PlaybackParametersState(
            player = player,
            scope = scope,
        )
    }
    LaunchedEffect(key1 = player) { playbackParametersState.observe() }
    return playbackParametersState
}

@UnstableApi
class PlaybackParametersState(private val player: Player, private val scope: CoroutineScope) {
    companion object {
        private const val MIN_SPEED = 0.25f
        private const val MAX_SPEED = 8.0f
        private const val SPEED_STEP = 0.05f
        private const val SPEED_INDICATOR_DURATION_MS = 1000L
    }

    var speed: Float by mutableFloatStateOf(value = 1f)
        private set

    var skipSilenceEnabled: Boolean by mutableStateOf(value = false)
        private set

    var showSpeedGestureIndicator: Boolean by mutableStateOf(value = false)
        private set

    private var gestureAccumulatedDy: Float = 0f
    private var hideSpeedIndicatorJob: Job? = null

    fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(
            minimumValue = MIN_SPEED,
            maximumValue = MAX_SPEED,
        )
        this.speed = clamped
        player.setPlaybackSpeed(clamped)
    }

    fun toggleSkipSilence() {
        setIsSkipSilenceEnabled(!skipSilenceEnabled)
    }

    fun syncSkipSilenceEnabled(enabled: Boolean) {
        skipSilenceEnabled = enabled
    }

    fun setIsSkipSilenceEnabled(enabled: Boolean) {
        skipSilenceEnabled = enabled
        scope.launch {
            when (player) {
                is MediaController -> player.setSkipSilenceEnabled(enabled = enabled)
                is ExoPlayer -> player.skipSilenceEnabled = enabled
                else -> return@launch
            }
            updateSkipSilenceEnabled()
        }
    }

    fun onTwoFingerVerticalDrag(dyPx: Float, stepThresholdPx: Float) {
        val threshold = stepThresholdPx.coerceAtLeast(8f)
        hideSpeedIndicatorJob?.cancel()
        showSpeedGestureIndicator = true
        gestureAccumulatedDy += dyPx
        if (abs(gestureAccumulatedDy) >= threshold) {
            val steps = (-gestureAccumulatedDy / threshold).toInt()
            gestureAccumulatedDy += steps * threshold
            val rawSpeed = speed + steps * SPEED_STEP
            val roundedSpeed = (rawSpeed * 20f).roundToInt() / 20f
            setPlaybackSpeed(
                roundedSpeed.coerceIn(
                    minimumValue = MIN_SPEED,
                    maximumValue = MAX_SPEED,
                ),
            )
        }
    }

    fun onTwoFingerVerticalDragEnd() {
        gestureAccumulatedDy = 0f
        hideSpeedIndicatorJob?.cancel()
        hideSpeedIndicatorJob = scope.launch {
            delay(SPEED_INDICATOR_DURATION_MS)
            showSpeedGestureIndicator = false
            hideSpeedIndicatorJob = null
        }
    }

    suspend fun observe() {
        updateSpeed()
        updateSkipSilenceEnabled()

        player.listen { events ->
            if (events.contains(Player.EVENT_PLAYBACK_PARAMETERS_CHANGED)) {
                updateSpeed()
            }
        }
    }

    private fun updateSpeed() {
        speed = player.playbackParameters.speed
    }

    private fun updateSkipSilenceEnabled() {
        scope.launch {
            skipSilenceEnabled = when (player) {
                is MediaController -> player.getSkipSilenceEnabled()
                is ExoPlayer -> player.skipSilenceEnabled
                else -> return@launch
            }
        }
    }
}

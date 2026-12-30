package dev.anilbeesetti.nextplayer.feature.player.service

import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.PlayerMessage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable

@Serializable
data class AbLoopState(
    val aMs: Long? = null,
    val bMs: Long? = null,
) {
    val active: Boolean
        get() = aMs != null && bMs != null && bMs > aMs
}

@UnstableApi
class AbRepeatController(
    private val onStateChanged: (AbLoopState) -> Unit,
) {
    private var player: ExoPlayer? = null
    private var loopMessage: PlayerMessage? = null

    private val _state = MutableStateFlow(AbLoopState())
    val state: StateFlow<AbLoopState> = _state.asStateFlow()

    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) {
                clear()
            }
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int,
        ) {
            val current = _state.value
            val exoPlayer = player ?: return
            if (!current.active) return
            val bMs = current.bMs ?: return
            if (reason == Player.DISCONTINUITY_REASON_SEEK && newPosition.positionMs < bMs) {
                scheduleLoopMessage(
                    exoPlayer = exoPlayer,
                    bMs = bMs,
                )
            }
        }
    }

    fun attach(exoPlayer: ExoPlayer) {
        detach()
        player = exoPlayer
        exoPlayer.addListener(listener)
    }

    fun detach() {
        cancelMessage()
        player?.removeListener(listener)
        player = null
        updateState(AbLoopState())
    }

    fun clear() {
        cancelMessage()
        updateState(AbLoopState())
    }

    fun setAb(
        aMs: Long? = null,
        bMs: Long? = null,
        clear: Boolean = false,
    ): AbLoopState {
        if (clear) {
            clear()
            return _state.value
        }

        val exoPlayer = player
        val duration = exoPlayer?.duration?.takeIf { it != C.TIME_UNSET && it > 0L }
        val prev = _state.value
        var nextA = aMs ?: prev.aMs
        var nextB = bMs ?: prev.bMs

        nextA = nextA?.coerceAtLeast(0L)?.let { value ->
            duration?.let { value.coerceAtMost(it) } ?: value
        }
        nextB = nextB?.coerceAtLeast(0L)?.let { value ->
            duration?.let { value.coerceAtMost(it) } ?: value
        }

        if (nextA != null && nextB != null && nextB <= nextA) {
            if (aMs != null && bMs == null) {
                nextB = null
            } else {
                val swappedA = nextB
                val swappedB = nextA
                nextA = swappedA
                nextB = swappedB
            }
        }

        val newState = AbLoopState(
            aMs = nextA,
            bMs = nextB,
        )
        cancelMessage()
        updateState(newState)

        if (exoPlayer != null && newState.active) {
            val targetA = newState.aMs!!
            val targetB = newState.bMs!!
            if (exoPlayer.currentPosition >= targetB) {
                exoPlayer.seekTo(targetA)
            }
            scheduleLoopMessage(
                exoPlayer = exoPlayer,
                bMs = targetB,
            )
        }
        return newState
    }

    private fun scheduleLoopMessage(exoPlayer: ExoPlayer, bMs: Long) {
        cancelMessage()
        loopMessage = exoPlayer.createMessage { _, _ ->
            val current = _state.value
            val loopA = current.aMs ?: return@createMessage
            val loopB = current.bMs ?: return@createMessage
            if (loopB > loopA && exoPlayer.isCurrentMediaItemSeekable) {
                exoPlayer.seekTo(loopA)
                scheduleLoopMessage(
                    exoPlayer = exoPlayer,
                    bMs = loopB,
                )
            }
        }
            .setLooper(exoPlayer.applicationLooper)
            .setPosition(bMs)
            .setDeleteAfterDelivery(true)
            .send()
    }

    private fun cancelMessage() {
        runCatching { loopMessage?.cancel() }
        loopMessage = null
    }

    private fun updateState(newState: AbLoopState) {
        if (_state.value == newState) return
        _state.value = newState
        onStateChanged(newState)
    }
}

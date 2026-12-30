package dev.anilbeesetti.nextplayer.feature.player.ui

import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.state.rememberPlayPauseButtonState
import dev.anilbeesetti.nextplayer.core.ui.R
import dev.anilbeesetti.nextplayer.feature.player.state.PlaybackParametersState
import kotlin.math.roundToInt

@Stable
class FloatingControlsPositionState(
    initialInitialized: Boolean = false,
    initialOffsetX: Float = 0f,
    initialOffsetY: Float = 0f,
) {
    var initialized by mutableStateOf(initialInitialized)
    var offsetX by mutableFloatStateOf(initialOffsetX)
    var offsetY by mutableFloatStateOf(initialOffsetY)

    companion object {
        val Saver: Saver<FloatingControlsPositionState, Any> = listSaver(
            save = { state ->
                listOf(
                    state.initialized,
                    state.offsetX,
                    state.offsetY,
                )
            },
            restore = { saved ->
                FloatingControlsPositionState(
                    initialInitialized = saved[0] as Boolean,
                    initialOffsetX = saved[1] as Float,
                    initialOffsetY = saved[2] as Float,
                )
            },
        )
    }
}

@Composable
fun rememberFloatingControlsPositionState(): FloatingControlsPositionState = rememberSaveable(
    saver = FloatingControlsPositionState.Saver,
) {
    FloatingControlsPositionState()
}

@OptIn(UnstableApi::class)
@Composable
fun FloatingPlayerControls(
    player: Player,
    playbackParametersState: PlaybackParametersState,
    onOpenSkipSilenceSettings: () -> Unit,
    modifier: Modifier = Modifier,
    positionState: FloatingControlsPositionState = rememberFloatingControlsPositionState(),
    onInteraction: () -> Unit = {},
) {
    val playPauseButtonState = rememberPlayPauseButtonState(player = player)
    val density = LocalDensity.current

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val maxWidthPx = constraints.maxWidth.toFloat()
        val maxHeightPx = constraints.maxHeight.toFloat()
        var controlSize by remember { mutableStateOf(IntSize.Zero) }
        val defaultMarginPx = with(density) { 20.dp.toPx() }
        val defaultBottomMarginPx = with(density) { 96.dp.toPx() }

        val maxOffsetX = (maxWidthPx - controlSize.width).coerceAtLeast(0f)
        val maxOffsetY = (maxHeightPx - controlSize.height).coerceAtLeast(0f)

        val clampedOffsetX = if (positionState.initialized) {
            positionState.offsetX.coerceIn(
                minimumValue = 0f,
                maximumValue = maxOffsetX,
            )
        } else {
            (maxWidthPx - controlSize.width - defaultMarginPx).coerceAtLeast(0f)
        }
        val clampedOffsetY = if (positionState.initialized) {
            positionState.offsetY.coerceIn(
                minimumValue = 0f,
                maximumValue = maxOffsetY,
            )
        } else {
            (maxHeightPx - controlSize.height - defaultBottomMarginPx).coerceAtLeast(0f)
        }

        val skipSilenceEnabled = playbackParametersState.skipSilenceEnabled
        val playPauseDescription = stringResource(R.string.play_pause)
        val skipSilenceDescription = stringResource(R.string.skip_silence)
        val skipSilenceSettingsDescription = stringResource(R.string.skip_silence_settings)

        Row(
            modifier = Modifier
                .offset {
                    IntOffset(
                        x = clampedOffsetX.roundToInt(),
                        y = clampedOffsetY.roundToInt(),
                    )
                }
                .onSizeChanged { newSize ->
                    if (!positionState.initialized && newSize.width > 0 && newSize.height > 0) {
                        val initX = maxWidthPx - newSize.width - defaultMarginPx
                        val initY = maxHeightPx - newSize.height - defaultBottomMarginPx
                        positionState.offsetX = initX.coerceAtLeast(0f)
                        positionState.offsetY = initY.coerceAtLeast(0f)
                        positionState.initialized = true
                    }
                    controlSize = newSize
                }
                .pointerInput(
                    maxOffsetX,
                    maxOffsetY,
                ) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val touchSlop = viewConfiguration.touchSlop
                        var dragging = false
                        while (!dragging) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id }
                            if (change == null || !change.pressed) return@awaitEachGesture
                            val delta = change.position - down.position
                            if (delta.getDistance() > touchSlop) {
                                dragging = true
                                onInteraction()
                                val baseX = positionState.offsetX.coerceIn(
                                    minimumValue = 0f,
                                    maximumValue = maxOffsetX,
                                )
                                val baseY = positionState.offsetY.coerceIn(
                                    minimumValue = 0f,
                                    maximumValue = maxOffsetY,
                                )
                                positionState.offsetX = (baseX + delta.x).coerceIn(
                                    minimumValue = 0f,
                                    maximumValue = maxOffsetX,
                                )
                                positionState.offsetY = (baseY + delta.y).coerceIn(
                                    minimumValue = 0f,
                                    maximumValue = maxOffsetY,
                                )
                                positionState.initialized = true
                                change.consume()
                            }
                        }
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                onInteraction()
                                change.consume()
                                break
                            }
                            val dragDelta = change.positionChange()
                            positionState.offsetX = (positionState.offsetX + dragDelta.x).coerceIn(
                                minimumValue = 0f,
                                maximumValue = maxOffsetX,
                            )
                            positionState.offsetY = (positionState.offsetY + dragDelta.y).coerceIn(
                                minimumValue = 0f,
                                maximumValue = maxOffsetY,
                            )
                            change.consume()
                        }
                    }
                }
                .clip(shape = RoundedCornerShape(28.dp))
                .background(color = Color.Black.copy(alpha = 0.55f))
                .border(
                    width = 1.dp,
                    color = Color.White.copy(alpha = 0.2f),
                    shape = RoundedCornerShape(28.dp),
                )
                .padding(
                    horizontal = 6.dp,
                    vertical = 6.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(shape = CircleShape)
                    .background(color = Color.White.copy(alpha = 0.16f))
                    .clickable(
                        enabled = playPauseButtonState.isEnabled,
                        onClick = {
                            playPauseButtonState.onClick()
                            onInteraction()
                        },
                    )
                    .semantics { contentDescription = playPauseDescription },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(
                        id = if (playPauseButtonState.showPlay) {
                            R.drawable.ic_play
                        } else {
                            R.drawable.ic_pause
                        },
                    ),
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(26.dp),
                )
            }

            Row(
                modifier = Modifier
                    .clip(shape = RoundedCornerShape(22.dp))
                    .background(
                        color = if (skipSilenceEnabled) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            Color.White.copy(alpha = 0.16f)
                        },
                    )
                    .clickable(
                        onClick = {
                            playbackParametersState.toggleSkipSilence()
                            onInteraction()
                        },
                    )
                    .padding(
                        horizontal = 12.dp,
                        vertical = 10.dp,
                    )
                    .semantics { contentDescription = skipSilenceDescription },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_fast),
                    contentDescription = null,
                    tint = if (skipSilenceEnabled) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        Color.White
                    },
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = if (skipSilenceEnabled) "SKIP ON" else "SKIP OFF",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.Bold,
                    ),
                    color = if (skipSilenceEnabled) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        Color.White
                    },
                )
            }

            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(shape = CircleShape)
                    .background(color = Color.White.copy(alpha = 0.12f))
                    .clickable(onClick = onOpenSkipSilenceSettings)
                    .semantics { contentDescription = skipSilenceSettingsDescription },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_speed),
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

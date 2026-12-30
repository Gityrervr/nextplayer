package dev.anilbeesetti.nextplayer.feature.player.ui

import androidx.annotation.OptIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import dev.anilbeesetti.nextplayer.core.common.extensions.toString
import dev.anilbeesetti.nextplayer.core.model.PlayerPreferences
import dev.anilbeesetti.nextplayer.core.ui.R
import dev.anilbeesetti.nextplayer.core.ui.components.NextSwitch
import dev.anilbeesetti.nextplayer.feature.player.PlayerAction
import dev.anilbeesetti.nextplayer.feature.player.service.SilenceSampleState
import dev.anilbeesetti.nextplayer.feature.player.service.SilenceVisualizerBus
import dev.anilbeesetti.nextplayer.feature.player.state.PlaybackParametersState
import dev.anilbeesetti.nextplayer.feature.player.state.rememberPlaybackParametersState
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(UnstableApi::class)
@Composable
fun BoxScope.PlaybackSpeedSelectorView(
    modifier: Modifier = Modifier,
    show: Boolean,
    player: Player,
    playbackParametersState: PlaybackParametersState = rememberPlaybackParametersState(
        player = player,
    ),
    playerPreferences: PlayerPreferences = PlayerPreferences(),
    onUpdateSkipSilenceConfig: (PlayerAction.UpdateSkipSilenceConfig) -> Unit = {},
    onSetFloatingControlsVisible: (Boolean) -> Unit = {},
) {
    val hapticFeedback = LocalHapticFeedback.current
    val liveStatus by SilenceVisualizerBus.status.collectAsStateWithLifecycle()

    OverlayView(
        modifier = modifier,
        show = show,
        title = stringResource(R.string.select_playback_speed),
    ) {
        Column(
            modifier = Modifier
                .verticalScroll(state = rememberScrollState())
                .padding(bottom = 24.dp)
                .padding(horizontal = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier
                    .clip(shape = RoundedCornerShape(8.dp))
                    .toggleable(
                        value = playbackParametersState.skipSilenceEnabled,
                        onValueChange = {
                            playbackParametersState.setIsSkipSilenceEnabled(enabled = it)
                        },
                    )
                    .fillMaxWidth()
                    .padding(
                        horizontal = 4.dp,
                        vertical = 4.dp,
                    )
                    .semantics(mergeDescendants = true) {},
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.skip_silence),
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold,
                    ),
                    modifier = Modifier.weight(weight = 1f),
                )
                val displayedSpeed = if (playbackParametersState.skipSilenceEnabled) {
                    liveStatus.effectiveSpeed
                } else {
                    playbackParametersState.speed
                }
                Text(
                    text = String.format(
                        Locale.US,
                        "%.2fx",
                        displayedSpeed,
                    ),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                NextSwitch(
                    checked = playbackParametersState.skipSilenceEnabled,
                    onCheckedChange = null,
                )
            }

            val maxGraphLoudness = 0.12f
            val thresholdFraction = (playerPreferences.skipSilenceThreshold / maxGraphLoudness)
                .coerceIn(
                    minimumValue = 0.02f,
                    maximumValue = 0.98f,
                )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .clip(shape = RoundedCornerShape(6.dp))
                    .background(color = Color(0xFF1E242B))
                    .border(
                        width = 1.dp,
                        color = Color.White.copy(alpha = 0.25f),
                        shape = RoundedCornerShape(6.dp),
                    ),
            ) {
                Canvas(modifier = Modifier.matchParentSize()) {
                    val history = liveStatus.history
                    val slotWidth = size.width / 60f
                    history.forEachIndexed { index, sample ->
                        val x = index * slotWidth
                        val bgColor = when (sample.state) {
                            SilenceSampleState.SPEECH -> Color(0xFF8CE99A).copy(alpha = 0.35f)

                            SilenceSampleState.SILENCE_SPEED -> Color(0xFF5C7CFA)
                                .copy(alpha = 0.35f)

                            SilenceSampleState.MARGIN_OR_DIRECT_SKIP -> Color(0xFFFF8787)
                                .copy(alpha = 0.45f)
                        }
                        drawRect(
                            color = bgColor,
                            topLeft = Offset(
                                x = x,
                                y = 0f,
                            ),
                            size = Size(
                                width = slotWidth + 1f,
                                height = size.height,
                            ),
                        )
                        val barHeight = (sample.loudness / maxGraphLoudness).coerceIn(
                            minimumValue = 0f,
                            maximumValue = 1f,
                        ) * size.height
                        val barColor = when (sample.state) {
                            SilenceSampleState.SPEECH -> Color(0xFF40C057)
                            SilenceSampleState.SILENCE_SPEED -> Color(0xFF4C6EF5)
                            SilenceSampleState.MARGIN_OR_DIRECT_SKIP -> Color(0xFFFA5252)
                        }
                        drawRect(
                            color = barColor,
                            topLeft = Offset(
                                x = x,
                                y = size.height - barHeight,
                            ),
                            size = Size(
                                width = slotWidth,
                                height = barHeight,
                            ),
                        )
                    }
                    val thresholdY = (1f - thresholdFraction) * size.height
                    drawLine(
                        color = Color(0xFFFF3B30),
                        start = Offset(
                            x = 0f,
                            y = thresholdY,
                        ),
                        end = Offset(
                            x = size.width,
                            y = thresholdY,
                        ),
                        strokeWidth = 2.dp.toPx(),
                    )
                }
            }

            SkipSilenceSliderItem(
                label = stringResource(R.string.lowest_speech_loudness),
                valueText = String.format(
                    Locale.US,
                    "%.3f",
                    playerPreferences.skipSilenceThreshold,
                ),
                value = playerPreferences.skipSilenceThreshold.coerceIn(
                    minimumValue = 0.001f,
                    maximumValue = 0.1f,
                ),
                valueRange = 0.001f..0.1f,
                steps = 98,
                onValueChange = { value ->
                    onUpdateSkipSilenceConfig(
                        PlayerAction.UpdateSkipSilenceConfig(
                            threshold = (value * 1000f).roundToInt() / 1000f,
                        ),
                    )
                },
            )

            val minValue = 0.25f
            val maxValue = 8.0f
            val stepSize = 0.05f
            val steps = ((maxValue - minValue) / stepSize).toInt() - 1
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.regular_speed),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = "${playbackParametersState.speed.toString(decimalPlaces = 2)}x",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalIconButton(
                    onClick = {
                        val newSpeed = (playbackParametersState.speed - stepSize).coerceAtLeast(
                            minimumValue = minValue,
                        )
                        playbackParametersState.setPlaybackSpeed(speed = newSpeed)
                    },
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_remove),
                        contentDescription = null,
                    )
                }
                Slider(
                    value = playbackParametersState.speed,
                    valueRange = minValue..maxValue,
                    steps = steps,
                    onValueChange = {
                        hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        playbackParametersState.setPlaybackSpeed(speed = it)
                    },
                    modifier = Modifier.weight(weight = 1f),
                )
                FilledTonalIconButton(
                    onClick = {
                        val newSpeed = (playbackParametersState.speed + stepSize).coerceAtMost(
                            maximumValue = maxValue,
                        )
                        playbackParametersState.setPlaybackSpeed(speed = newSpeed)
                    },
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_add),
                        contentDescription = null,
                    )
                }
                IconButton(onClick = { playbackParametersState.setPlaybackSpeed(speed = 1f) }) {
                    Icon(
                        painter = painterResource(R.drawable.ic_reset),
                        contentDescription = null,
                    )
                }
            }

            SkipSilenceSliderItem(
                label = stringResource(R.string.silence_speed),
                valueText = String.format(
                    Locale.US,
                    "%.2f",
                    playerPreferences.skipSilenceSpeed,
                ),
                value = playerPreferences.skipSilenceSpeed.coerceIn(
                    minimumValue = 1f,
                    maximumValue = 8f,
                ),
                valueRange = 1f..8f,
                steps = 27,
                onValueChange = { value ->
                    onUpdateSkipSilenceConfig(
                        PlayerAction.UpdateSkipSilenceConfig(
                            silenceSpeed = (value * 4f).roundToInt() / 4f,
                        ),
                    )
                },
            )

            val marginBeforeSeconds = playerPreferences.skipSilenceMarginBeforeMs / 1000f
            SkipSilenceSliderItem(
                label = stringResource(R.string.margin_before),
                valueText = String.format(
                    Locale.US,
                    "%.2fs",
                    marginBeforeSeconds,
                ),
                value = marginBeforeSeconds.coerceIn(
                    minimumValue = 0f,
                    maximumValue = 1f,
                ),
                valueRange = 0f..1f,
                steps = 99,
                onValueChange = { value ->
                    onUpdateSkipSilenceConfig(
                        PlayerAction.UpdateSkipSilenceConfig(
                            marginBeforeMs = (value * 100f).roundToInt() * 10,
                        ),
                    )
                },
            )

            val marginAfterSeconds = playerPreferences.skipSilenceMarginAfterMs / 1000f
            SkipSilenceSliderItem(
                label = stringResource(R.string.margin_after),
                valueText = String.format(
                    Locale.US,
                    "%.2fs",
                    marginAfterSeconds,
                ),
                value = marginAfterSeconds.coerceIn(
                    minimumValue = 0f,
                    maximumValue = 1f,
                ),
                valueRange = 0f..1f,
                steps = 99,
                onValueChange = { value ->
                    onUpdateSkipSilenceConfig(
                        PlayerAction.UpdateSkipSilenceConfig(
                            marginAfterMs = (value * 100f).roundToInt() * 10,
                        ),
                    )
                },
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

            Row(
                modifier = Modifier
                    .clip(shape = RoundedCornerShape(4.dp))
                    .toggleable(
                        value = playerPreferences.skipSilenceDirectSkipEnabled,
                        onValueChange = { enabled ->
                            onUpdateSkipSilenceConfig(
                                PlayerAction.UpdateSkipSilenceConfig(
                                    directSkipEnabled = enabled,
                                ),
                            )
                        },
                    )
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
                    .semantics(mergeDescendants = true) {},
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(
                    text = stringResource(R.string.direct_skip_long_silence),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(weight = 1f),
                )
                NextSwitch(
                    checked = playerPreferences.skipSilenceDirectSkipEnabled,
                    onCheckedChange = null,
                )
            }

            if (playerPreferences.skipSilenceDirectSkipEnabled) {
                val minGapSeconds = playerPreferences.skipSilenceMinGapForDirectSkipMs / 1000f
                SkipSilenceSliderItem(
                    label = stringResource(R.string.direct_skip_gap_threshold),
                    valueText = String.format(
                        Locale.US,
                        "%.1fs",
                        minGapSeconds,
                    ),
                    value = minGapSeconds.coerceIn(
                        minimumValue = 1f,
                        maximumValue = 30f,
                    ),
                    valueRange = 1f..30f,
                    steps = 57,
                    onValueChange = { value ->
                        onUpdateSkipSilenceConfig(
                            PlayerAction.UpdateSkipSilenceConfig(
                                minGapForDirectSkipMs = (value * 2f).roundToInt() * 500L,
                            ),
                        )
                    },
                )
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

            Row(
                modifier = Modifier
                    .clip(shape = RoundedCornerShape(4.dp))
                    .toggleable(
                        value = playerPreferences.showFloatingControls,
                        onValueChange = onSetFloatingControlsVisible,
                    )
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
                    .semantics(mergeDescendants = true) {},
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(
                    text = stringResource(R.string.floating_controls),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(weight = 1f),
                )
                NextSwitch(
                    checked = playerPreferences.showFloatingControls,
                    onCheckedChange = null,
                )
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

            FlowRow(
                maxItemsInEachRow = 5,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(
                    0.25f,
                    0.5f,
                    0.75f,
                    1.0f,
                    1.25f,
                    1.5f,
                    1.75f,
                    2.0f,
                    2.5f,
                    3.0f,
                    4.0f,
                    5.0f,
                    6.0f,
                    7.0f,
                    8.0f,
                ).forEach { speed ->
                    Box(
                        modifier = Modifier
                            .clip(shape = CircleShape)
                            .border(
                                width = 1.dp,
                                color = LocalContentColor.current,
                                shape = CircleShape,
                            )
                            .clickable { playbackParametersState.setPlaybackSpeed(speed = speed) }
                            .padding(
                                horizontal = 8.dp,
                                vertical = 8.dp,
                            )
                            .weight(weight = 1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "${speed}x",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SkipSilenceSliderItem(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
    onValueChange: (Float) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Slider(
            value = value,
            valueRange = valueRange,
            steps = steps,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

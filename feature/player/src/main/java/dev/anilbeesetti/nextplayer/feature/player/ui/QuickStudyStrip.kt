package dev.anilbeesetti.nextplayer.feature.player.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.anilbeesetti.nextplayer.core.model.PlayerPreferences
import dev.anilbeesetti.nextplayer.core.ui.R as coreUiR
import dev.anilbeesetti.nextplayer.feature.player.service.AbLoopState
import dev.anilbeesetti.nextplayer.feature.player.service.SkipSilencePreset
import kotlin.math.abs

private val QUICK_SPEEDS = listOf(
    1.25f,
    1.5f,
    1.75f,
    2.0f,
)

@Composable
internal fun QuickStudyStrip(
    currentSpeed: Float,
    isPlaying: Boolean,
    isSkipSilenceEnabled: Boolean,
    abLoopState: AbLoopState,
    playerPreferences: PlayerPreferences,
    isTranscriptOpen: Boolean,
    onSelectSpeed: (Float) -> Unit,
    onSeekRelativeMs: (Long) -> Unit,
    onFrameStep: (Int) -> Unit,
    onCycleAbLoop: () -> Unit,
    onAddBookmark: () -> Unit,
    onAddBookmarkLongClick: () -> Unit,
    onCaptureFrame: () -> Unit,
    onCaptureFrameLongClick: () -> Unit,
    onSelectSkipSilencePreset: (SkipSilencePreset) -> Unit,
    onToggleFloatingControls: () -> Unit,
    onToggleTranscript: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val activePreset = when {
        !isSkipSilenceEnabled -> null

        isPresetActive(
            playerPreferences,
            SkipSilencePreset.MATH_PROOF,
        ) -> SkipSilencePreset.MATH_PROOF

        isPresetActive(
            playerPreferences,
            SkipSilencePreset.FAST_REVISION,
        ) -> SkipSilencePreset.FAST_REVISION

        else -> null
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        color = Color.Black.copy(alpha = 0.65f),
        border = BorderStroke(
            width = 1.dp,
            color = Color.White.copy(alpha = 0.16f),
        ),
    ) {
        Row(
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(
                    horizontal = 8.dp,
                    vertical = 4.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            QUICK_SPEEDS.forEach { speed ->
                val selected = abs(currentSpeed - speed) < 0.03f
                StudyChip(
                    label = formatSpeedLabel(speed),
                    selected = selected,
                    onClick = { onSelectSpeed(speed) },
                )
            }

            StudyChip(
                label = stringResource(coreUiR.string.study_strip_seek_back_5s),
                selected = false,
                onClick = { onSeekRelativeMs(-5_000L) },
            )
            StudyChip(
                label = stringResource(coreUiR.string.study_strip_seek_fwd_5s),
                selected = false,
                onClick = { onSeekRelativeMs(5_000L) },
            )

            if (!isPlaying) {
                StudyChip(
                    label = stringResource(coreUiR.string.study_strip_frame_prev),
                    selected = false,
                    onClick = { onFrameStep(-1) },
                )
                StudyChip(
                    label = stringResource(coreUiR.string.study_strip_frame_next),
                    selected = false,
                    onClick = { onFrameStep(1) },
                )
            }

            val abLabel = when {
                abLoopState.active -> stringResource(coreUiR.string.study_strip_ab_active)
                abLoopState.aMs != null -> stringResource(coreUiR.string.study_strip_ab_set_b)
                else -> stringResource(coreUiR.string.study_strip_ab_set_a)
            }
            StudyChip(
                label = abLabel,
                selected = abLoopState.aMs != null,
                onClick = onCycleAbLoop,
            )

            StudyChip(
                label = stringResource(coreUiR.string.study_strip_add_bookmark),
                selected = false,
                onClick = onAddBookmark,
                onLongClick = onAddBookmarkLongClick,
            )

            StudyChip(
                label = stringResource(coreUiR.string.study_strip_capture_frame),
                selected = false,
                onClick = onCaptureFrame,
                onLongClick = onCaptureFrameLongClick,
            )

            StudyChip(
                label = stringResource(coreUiR.string.study_strip_preset_math_proof),
                selected = activePreset == SkipSilencePreset.MATH_PROOF,
                onClick = { onSelectSkipSilencePreset(SkipSilencePreset.MATH_PROOF) },
            )
            StudyChip(
                label = stringResource(coreUiR.string.study_strip_preset_fast_revision),
                selected = activePreset == SkipSilencePreset.FAST_REVISION,
                onClick = { onSelectSkipSilencePreset(SkipSilencePreset.FAST_REVISION) },
            )

            StudyChip(
                label = stringResource(coreUiR.string.study_strip_floating_pill),
                selected = playerPreferences.showFloatingControls,
                onClick = onToggleFloatingControls,
            )

            StudyChip(
                label = stringResource(coreUiR.string.study_strip_transcript),
                selected = isTranscriptOpen,
                onClick = onToggleTranscript,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun StudyChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
) {
    val bgColor = if (selected) {
        MaterialTheme.colorScheme.primary
    } else {
        Color.White.copy(alpha = 0.12f)
    }
    val fgColor = if (selected) {
        MaterialTheme.colorScheme.onPrimary
    } else {
        Color.White
    }
    val chipShape = RoundedCornerShape(14.dp)
    Surface(
        modifier = Modifier
            .clip(chipShape)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            ),
        shape = chipShape,
        color = bgColor,
    ) {
        Text(
            text = label,
            color = fgColor,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(
                horizontal = 10.dp,
                vertical = 5.dp,
            ),
        )
    }
}

private fun formatSpeedLabel(speed: Float): String = when (speed) {
    1.25f -> "1.25x"
    1.5f -> "1.5x"
    1.75f -> "1.75x"
    2.0f -> "2.0x"
    else -> "${speed}x"
}

private fun isPresetActive(prefs: PlayerPreferences, preset: SkipSilencePreset): Boolean =
    abs(prefs.skipSilenceThreshold - preset.threshold) < 0.001f &&
        abs(prefs.skipSilenceSpeed - preset.silenceSpeed) < 0.05f &&
        prefs.skipSilenceMarginBeforeMs == preset.marginBeforeMs &&
        prefs.skipSilenceMarginAfterMs == preset.marginAfterMs &&
        prefs.skipSilenceDirectSkipEnabled == preset.directSkipEnabled

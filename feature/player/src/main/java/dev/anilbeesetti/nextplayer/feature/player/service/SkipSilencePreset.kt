package dev.anilbeesetti.nextplayer.feature.player.service

import dev.anilbeesetti.nextplayer.core.model.PlayerPreferences

enum class SkipSilencePreset(
    val wireName: String,
    val threshold: Float,
    val silenceSpeed: Float,
    val marginBeforeMs: Int,
    val marginAfterMs: Int,
    val directSkipEnabled: Boolean,
    val minGapForDirectSkipMs: Long,
) {
    MATH_PROOF(
        wireName = "math_proof",
        threshold = 0.008f,
        silenceSpeed = 2.0f,
        marginBeforeMs = 350,
        marginAfterMs = 400,
        directSkipEnabled = false,
        minGapForDirectSkipMs = 4000L,
    ),
    FAST_REVISION(
        wireName = "fast_revision",
        threshold = 0.025f,
        silenceSpeed = 4.0f,
        marginBeforeMs = 100,
        marginAfterMs = 150,
        directSkipEnabled = true,
        minGapForDirectSkipMs = 1500L,
    ),
    ;

    companion object {
        fun fromWireName(raw: String?): SkipSilencePreset? {
            val normalized = raw?.trim()?.lowercase()?.replace(
                oldChar = ' ',
                newChar = '_',
            ) ?: return null
            return when (normalized) {
                "math_proof", "math", "proof" -> MATH_PROOF
                "fast_revision", "fast", "revision" -> FAST_REVISION
                else -> entries.find { it.wireName == normalized }
            }
        }
    }
}

fun PlayerPreferences.withSkipSilencePreset(preset: SkipSilencePreset): PlayerPreferences = copy(
    skipSilenceThreshold = preset.threshold,
    skipSilenceSpeed = preset.silenceSpeed,
    skipSilenceMarginBeforeMs = preset.marginBeforeMs,
    skipSilenceMarginAfterMs = preset.marginAfterMs,
    skipSilenceDirectSkipEnabled = preset.directSkipEnabled,
    skipSilenceMinGapForDirectSkipMs = preset.minGapForDirectSkipMs,
)

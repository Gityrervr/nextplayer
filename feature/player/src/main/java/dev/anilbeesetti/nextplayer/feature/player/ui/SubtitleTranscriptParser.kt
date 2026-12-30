package dev.anilbeesetti.nextplayer.feature.player.ui

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class TranscriptCue(
    val startMs: Long,
    val endMs: Long,
    val text: String,
)

private val TIMESTAMP_REGEX = Regex(
    pattern = "(?:(\\d+):)?(\\d{1,2}):(\\d{2})[.,](\\d{1,3})",
)
private val TAG_REGEX = Regex(pattern = "<[^>]+>|\\{[^}]+\\}")

internal suspend fun loadTranscriptCues(
    context: Context,
    subtitleUris: List<Uri>,
): List<TranscriptCue> = withContext(Dispatchers.IO) {
    for (uri in subtitleUris) {
        val rawText = runCatching {
            context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
        }.getOrNull() ?: continue
        val parsed = parseSrtOrVtt(rawText)
        if (parsed.isNotEmpty()) return@withContext parsed
    }
    emptyList()
}

internal fun parseSrtOrVtt(raw: String): List<TranscriptCue> {
    val normalized = raw
        .removePrefix("\uFEFF")
        .replace(
            oldValue = "\r\n",
            newValue = "\n",
        )
        .replace(
            oldChar = '\r',
            newChar = '\n',
        )
    val lines = normalized.split('\n')
    val cues = mutableListOf<TranscriptCue>()
    var index = 0

    while (index < lines.size) {
        val line = lines[index].trim()
        if (line.contains("-->")) {
            val parts = line.split("-->")
            val startMs = parseTimestampMs(parts.getOrNull(0).orEmpty())
            val endMs = parseTimestampMs(parts.getOrNull(1).orEmpty())
            index++
            val textLines = mutableListOf<String>()
            while (index < lines.size && lines[index].isNotBlank()) {
                val cleaned = TAG_REGEX.replace(
                    input = lines[index],
                    replacement = "",
                ).trim()
                if (cleaned.isNotEmpty()) textLines.add(cleaned)
                index++
            }
            if (startMs != null && textLines.isNotEmpty()) {
                cues.add(
                    TranscriptCue(
                        startMs = startMs,
                        endMs = (endMs ?: (startMs + 2000L)).coerceAtLeast(startMs),
                        text = textLines.joinToString(separator = " "),
                    ),
                )
            }
        } else {
            index++
        }
    }
    return cues.sortedBy { it.startMs }
}

private fun parseTimestampMs(token: String): Long? {
    val match = TIMESTAMP_REGEX.find(token) ?: return null
    val hours = match.groupValues[1].toLongOrNull() ?: 0L
    val minutes = match.groupValues[2].toLongOrNull() ?: return null
    val seconds = match.groupValues[3].toLongOrNull() ?: return null
    val millisRaw = match.groupValues[4].padEnd(
        length = 3,
        padChar = '0',
    ).take(3)
    val millis = millisRaw.toLongOrNull() ?: 0L
    return ((hours * 3600L) + (minutes * 60L) + seconds) * 1000L + millis
}

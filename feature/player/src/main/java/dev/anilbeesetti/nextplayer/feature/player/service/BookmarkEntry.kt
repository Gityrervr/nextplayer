package dev.anilbeesetti.nextplayer.feature.player.service

import dev.anilbeesetti.nextplayer.core.model.LectureBookmark
import java.util.Locale
import kotlin.math.roundToLong
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

data class BookmarkEntry(val positionMs: Long, val label: String = "")

private val bookmarkExportJson = Json {
    prettyPrint = true
    encodeDefaults = true
}

private val bookmarkParseJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
}

private val TIMESTAMP_LINE_REGEX = Regex(
    pattern = "^(?:[-*•]\\s+)?(?:\\d+\\.\\s+)?(?:\\*\\*|`)?[\\[(]?" +
        "(\\d{1,3}:\\d{2}(?::\\d{2})?(?:[.,]\\d{1,3})?)[\\])]?(?:\\*\\*|`)?" +
        "(?:$|\\s+(?:[-–—|:]\\s+)?(.*)|[-–—|]\\s*(.*)|:(?!\\d)\\s*(.*))$",
)

fun formatBookmarkTimestamp(positionMs: Long): String {
    val totalSeconds = positionMs.coerceAtLeast(0L) / 1000L
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(
            Locale.US,
            "%02d:%02d:%02d",
            hours,
            minutes,
            seconds,
        )
    } else {
        String.format(
            Locale.US,
            "%02d:%02d",
            minutes,
            seconds,
        )
    }
}

fun parseTimestampToMs(raw: String): Long? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return null
    val normalized = trimmed.replace(
        oldChar = ',',
        newChar = '.',
    )
    val mainAndFrac = normalized.split('.')
    if (mainAndFrac.size > 2) return null
    val fracMs = if (mainAndFrac.size == 2) {
        val fracPart = mainAndFrac[1]
        if (fracPart.isEmpty() || fracPart.length > 3 || !fracPart.all(Char::isDigit)) {
            return null
        }
        fracPart.padEnd(
            length = 3,
            padChar = '0',
        ).toLongOrNull() ?: return null
    } else {
        0L
    }

    val parts = mainAndFrac[0].split(':')
    return when (parts.size) {
        2 -> {
            val minutes = parts[0].toLongOrNull() ?: return null
            val seconds = parts[1].toLongOrNull() ?: return null
            if (minutes < 0L || seconds !in 0L..59L) return null
            (minutes * 60L + seconds) * 1000L + fracMs
        }

        3 -> {
            val hours = parts[0].toLongOrNull() ?: return null
            val minutes = parts[1].toLongOrNull() ?: return null
            val seconds = parts[2].toLongOrNull() ?: return null
            if (hours < 0L || minutes !in 0L..59L || seconds !in 0L..59L) return null
            (hours * 3600L + minutes * 60L + seconds) * 1000L + fracMs
        }

        else -> null
    }
}

fun parseBookmarks(rawText: String): List<BookmarkEntry> {
    val trimmed = rawText.trim()
    if (trimmed.isEmpty()) return emptyList()
    if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
        val parsedJson = parseBookmarksFromJsonText(trimmed)
        if (parsedJson != null) return parsedJson
    }
    return parseBookmarksFromPlainText(trimmed)
}

fun parseBookmarksFromJsonArray(array: JsonArray): List<BookmarkEntry> =
    array.mapNotNull { element ->
        val obj = element as? JsonObject ?: return@mapNotNull null
        val positionMs = obj.extractPositionMs() ?: return@mapNotNull null
        val label = obj.extractLabel()
        BookmarkEntry(
            positionMs = positionMs,
            label = label,
        )
    }

private fun parseBookmarksFromJsonText(trimmed: String): List<BookmarkEntry>? = runCatching {
    when (val root = bookmarkParseJson.parseToJsonElement(trimmed)) {
        is JsonArray -> parseBookmarksFromJsonArray(root)

        is JsonObject -> {
            val array = (root["bookmarks"] as? JsonArray)
                ?: (root["items"] as? JsonArray)
            if (array != null) {
                parseBookmarksFromJsonArray(array)
            } else {
                val singlePos = root.extractPositionMs() ?: return@runCatching emptyList()
                listOf(
                    BookmarkEntry(
                        positionMs = singlePos,
                        label = root.extractLabel(),
                    ),
                )
            }
        }

        else -> emptyList()
    }
}.getOrNull()

private fun parseBookmarksFromPlainText(text: String): List<BookmarkEntry> {
    val results = mutableListOf<BookmarkEntry>()
    for (rawLine in text.lineSequence()) {
        val line = rawLine.trim()
        if (line.isEmpty() || line.startsWith("#")) continue
        val match = TIMESTAMP_LINE_REGEX.matchEntire(line) ?: continue
        val timestampToken = match.groupValues[1]
        val positionMs = parseTimestampToMs(timestampToken) ?: continue
        val label = listOf(
            match.groupValues[2],
            match.groupValues[3],
            match.groupValues[4],
        ).firstOrNull { it.isNotEmpty() }.orEmpty().trim()
        results.add(
            BookmarkEntry(
                positionMs = positionMs,
                label = label,
            ),
        )
    }
    return results
}

private fun JsonObject.extractPositionMs(): Long? {
    val msKeys = listOf(
        "positionMs",
        "position_ms",
        "posMs",
        "pos_ms",
    )
    for (key in msKeys) {
        val primitive = this[key] as? JsonPrimitive ?: continue
        val value = primitive.longOrNull ?: primitive.doubleOrNull?.roundToLong() ?: continue
        if (value >= 0L) return value
    }
    val secKeys = listOf(
        "seconds",
        "timeSec",
        "time_sec",
    )
    for (key in secKeys) {
        val primitive = this[key] as? JsonPrimitive ?: continue
        val value = primitive.doubleOrNull ?: continue
        if (value >= 0.0) return (value * 1000.0).roundToLong()
    }
    val tsKeys = listOf(
        "timestamp",
        "time",
    )
    for (key in tsKeys) {
        val primitive = this[key] as? JsonPrimitive ?: continue
        val text = primitive.contentOrNull ?: continue
        val parsed = parseTimestampToMs(text)
        if (parsed != null) return parsed
    }
    return null
}

private fun JsonObject.extractLabel(): String {
    val labelKeys = listOf(
        "label",
        "title",
        "name",
        "text",
    )
    for (key in labelKeys) {
        val primitive = this[key] as? JsonPrimitive ?: continue
        val text = primitive.contentOrNull?.trim()
        if (!text.isNullOrEmpty()) return text
    }
    return ""
}

fun exportBookmarksAsJson(
    bookmarks: List<LectureBookmark>,
    mediaUri: String? = null,
    title: String? = null,
): String {
    val payload = buildJsonObject {
        put(
            "version",
            JsonPrimitive(1),
        )
        if (!title.isNullOrBlank()) {
            put(
                "title",
                JsonPrimitive(title),
            )
        }
        if (!mediaUri.isNullOrBlank()) {
            put(
                "mediaUri",
                JsonPrimitive(mediaUri),
            )
        }
        put(
            "bookmarks",
            buildJsonArray {
                bookmarks.sortedBy { it.positionMs }.forEach { bookmark ->
                    add(
                        buildJsonObject {
                            put(
                                "positionMs",
                                JsonPrimitive(bookmark.positionMs),
                            )
                            put(
                                "timestamp",
                                JsonPrimitive(formatBookmarkTimestamp(bookmark.positionMs)),
                            )
                            put(
                                "label",
                                JsonPrimitive(bookmark.label),
                            )
                        },
                    )
                }
            },
        )
    }
    return bookmarkExportJson.encodeToString(
        serializer = JsonObject.serializer(),
        value = payload,
    )
}

fun exportBookmarksAsMarkdown(bookmarks: List<LectureBookmark>, title: String? = null): String =
    buildString {
        val heading = title?.takeIf { it.isNotBlank() }?.let { "# Bookmarks — $it" }
            ?: "# Bookmarks"
        appendLine(heading)
        appendLine()
        bookmarks.sortedBy { it.positionMs }.forEach { bookmark ->
            val ts = formatBookmarkTimestamp(bookmark.positionMs)
            val label = bookmark.label.trim()
            if (label.isNotEmpty()) {
                appendLine("- $ts $label")
            } else {
                appendLine("- $ts")
            }
        }
    }.trimEnd()

fun LectureBookmark.toBridgeJson(): JsonObject = buildJsonObject {
    put(
        "id",
        JsonPrimitive(id),
    )
    put(
        "mediaUri",
        JsonPrimitive(mediaUri),
    )
    put(
        "positionMs",
        JsonPrimitive(positionMs),
    )
    put(
        "timestamp",
        JsonPrimitive(formatBookmarkTimestamp(positionMs)),
    )
    put(
        "label",
        JsonPrimitive(label),
    )
    put(
        "createdAt",
        JsonPrimitive(createdAt),
    )
}

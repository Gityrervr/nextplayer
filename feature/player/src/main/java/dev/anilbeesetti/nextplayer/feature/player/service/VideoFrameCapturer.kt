package dev.anilbeesetti.nextplayer.feature.player.service

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.HandlerThread
import android.provider.MediaStore
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import androidx.core.net.toUri
import androidx.media3.common.Player
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

data class FrameCaptureResult(
    val ok: Boolean,
    val uri: String? = null,
    val fileName: String? = null,
    val relativePath: String? = null,
    val positionMs: Long = 0L,
    val width: Int = 0,
    val height: Int = 0,
    val bookmarkId: Long? = null,
    val error: String? = null,
)

object VideoFrameCaptureBus {
    @Volatile
    var handler: (suspend () -> FrameCaptureResult)? = null
}

private const val FRAME_SUBDIRECTORY = "Next Player"
private const val MAX_CAPTURE_EDGE_PX = 3840
private const val PIXEL_COPY_TIMEOUT_MS = 3_000L

private val MEDIA_EXTENSIONS = setOf(
    "mp4",
    "mkv",
    "webm",
    "mov",
    "avi",
    "m4v",
    "ts",
    "3gp",
    "flv",
    "wmv",
)

private val INVALID_FILENAME_CHARS = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]+")
private val MULTI_UNDERSCORE = Regex("_+")

internal fun computeCaptureDimensions(
    videoWidth: Int,
    videoHeight: Int,
    pixelWidthHeightRatio: Float,
    viewWidth: Int,
    viewHeight: Int,
    maxEdge: Int = MAX_CAPTURE_EDGE_PX,
): Pair<Int, Int> {
    val ratio = pixelWidthHeightRatio.takeIf { it.isFinite() && it > 0f } ?: 1f
    val rawWidth = if (videoWidth > 0 && videoHeight > 0) {
        (videoWidth * ratio).roundToInt().coerceAtLeast(1)
    } else {
        viewWidth.coerceAtLeast(0)
    }
    val rawHeight = if (videoWidth > 0 && videoHeight > 0) {
        videoHeight
    } else {
        viewHeight.coerceAtLeast(0)
    }
    if (rawWidth <= 0 || rawHeight <= 0) {
        return 0 to 0
    }
    val longest = max(
        rawWidth,
        rawHeight,
    )
    if (longest <= maxEdge) {
        return rawWidth to rawHeight
    }
    val scale = maxEdge.toDouble() / longest.toDouble()
    val scaledW = (rawWidth * scale).roundToInt().coerceAtLeast(1)
    val scaledH = (rawHeight * scale).roundToInt().coerceAtLeast(1)
    return scaledW to scaledH
}

internal fun buildFrameFileName(videoTitle: String?, positionMs: Long): String {
    val safePosMs = positionMs.coerceAtLeast(0L)
    val totalSeconds = safePosMs / 1000L
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    val millis = safePosMs % 1000L
    val ts = String.format(
        Locale.US,
        "%02d-%02d-%02d_%03d",
        hours,
        minutes,
        seconds,
        millis,
    )
    val baseName = sanitizeTitleForFileName(videoTitle)
    return "${baseName}_$ts.png"
}

internal fun sanitizeTitleForFileName(rawTitle: String?): String {
    val trimmed = rawTitle?.trim().orEmpty()
    if (trimmed.isEmpty()) return "NextPlayer"
    val dotIndex = trimmed.lastIndexOf('.')
    val withoutExt = if (dotIndex > 0) {
        val ext = trimmed.substring(dotIndex + 1).lowercase(Locale.US)
        if (ext in MEDIA_EXTENSIONS) {
            trimmed.substring(
                startIndex = 0,
                endIndex = dotIndex,
            )
        } else {
            trimmed
        }
    } else {
        trimmed
    }
    val cleaned = withoutExt
        .replace(
            regex = INVALID_FILENAME_CHARS,
            replacement = "_",
        )
        .replace(
            regex = Regex("\\s+"),
            replacement = "_",
        )
        .replace(
            regex = MULTI_UNDERSCORE,
            replacement = "_",
        )
        .trim(
            '_',
            '.',
        )
        .take(50)
    return cleaned.ifEmpty { "NextPlayer" }
}

suspend fun captureCleanVideoFrame(
    context: Context,
    rootView: View,
    player: Player,
): FrameCaptureResult {
    val positionMs = withContext(Dispatchers.Main) {
        player.currentPosition.coerceAtLeast(0L)
    }
    val title = withContext(Dispatchers.Main) {
        player.currentMediaItem?.mediaMetadata?.title?.toString()
    }
    val videoSize = withContext(Dispatchers.Main) {
        player.videoSize
    }

    val captureOutcome = withContext(Dispatchers.Main) {
        val textureView = findFirstMatchingView(rootView) { view ->
            view is TextureView && view.isAvailable && view.width > 0 && view.height > 0
        } as? TextureView
        if (textureView != null) {
            val (targetW, targetH) = computeCaptureDimensions(
                videoWidth = videoSize.width,
                videoHeight = videoSize.height,
                pixelWidthHeightRatio = videoSize.pixelWidthHeightRatio,
                viewWidth = textureView.width,
                viewHeight = textureView.height,
            )
            val bitmap = if (targetW > 0 && targetH > 0) {
                runCatching {
                    textureView.getBitmap(
                        targetW,
                        targetH,
                    )
                }.getOrNull()
            } else {
                runCatching { textureView.bitmap }.getOrNull()
            }
            if (bitmap != null) {
                return@withContext CaptureBitmapOutcome.Success(bitmap)
            }
            return@withContext CaptureBitmapOutcome.Failure("texture_view_bitmap_null")
        }

        val surfaceView = findFirstMatchingView(rootView) { view ->
            view is SurfaceView &&
                view.holder.surface?.isValid == true &&
                view.width > 0 &&
                view.height > 0
        } as? SurfaceView
        if (surfaceView != null) {
            val (targetW, targetH) = computeCaptureDimensions(
                videoWidth = videoSize.width,
                videoHeight = videoSize.height,
                pixelWidthHeightRatio = videoSize.pixelWidthHeightRatio,
                viewWidth = surfaceView.width,
                viewHeight = surfaceView.height,
            )
            if (targetW <= 0 || targetH <= 0) {
                return@withContext CaptureBitmapOutcome.Failure("invalid_surface_dimensions")
            }
            return@withContext copyFromSurfaceView(
                surfaceView = surfaceView,
                width = targetW,
                height = targetH,
            )
        }

        CaptureBitmapOutcome.Failure("no_active_video_surface")
    }

    val bitmap = when (captureOutcome) {
        is CaptureBitmapOutcome.Success -> captureOutcome.bitmap

        is CaptureBitmapOutcome.Failure -> {
            return FrameCaptureResult(
                ok = false,
                positionMs = positionMs,
                error = captureOutcome.error,
            )
        }
    }

    val fileName = buildFrameFileName(
        videoTitle = title,
        positionMs = positionMs,
    )
    return try {
        val width = bitmap.width
        val height = bitmap.height
        val saved = withContext(Dispatchers.IO) {
            saveBitmapToPictures(
                context = context,
                bitmap = bitmap,
                fileName = fileName,
            )
        }
        FrameCaptureResult(
            ok = true,
            uri = saved.uri,
            fileName = saved.fileName,
            relativePath = saved.relativePath,
            positionMs = positionMs,
            width = width,
            height = height,
        )
    } catch (error: Exception) {
        FrameCaptureResult(
            ok = false,
            positionMs = positionMs,
            error = error.message ?: "frame_save_failed",
        )
    } finally {
        if (!bitmap.isRecycled) {
            bitmap.recycle()
        }
    }
}

private sealed interface CaptureBitmapOutcome {
    data class Success(val bitmap: Bitmap) : CaptureBitmapOutcome
    data class Failure(val error: String) : CaptureBitmapOutcome
}

private suspend fun copyFromSurfaceView(
    surfaceView: SurfaceView,
    width: Int,
    height: Int,
): CaptureBitmapOutcome {
    val bitmap = Bitmap.createBitmap(
        width,
        height,
        Bitmap.Config.ARGB_8888,
    )
    val copyThread = HandlerThread("np-pixel-copy").apply { start() }
    val copyHandler = Handler(copyThread.looper)
    return try {
        val copyResult = withTimeoutOrNull(PIXEL_COPY_TIMEOUT_MS) {
            suspendCancellableCoroutine { continuation ->
                try {
                    PixelCopy.request(
                        surfaceView,
                        bitmap,
                        { resultCode ->
                            if (continuation.isActive) {
                                continuation.resume(resultCode)
                            }
                        },
                        copyHandler,
                    )
                } catch (_: IllegalArgumentException) {
                    if (continuation.isActive) {
                        continuation.resume(PixelCopy.ERROR_SOURCE_INVALID)
                    }
                }
            }
        }
        if (copyResult == PixelCopy.SUCCESS) {
            CaptureBitmapOutcome.Success(bitmap)
        } else {
            if (copyResult != null && !bitmap.isRecycled) {
                bitmap.recycle()
            }
            val reason = copyResult?.let { "pixel_copy_error_$it" } ?: "pixel_copy_timeout"
            CaptureBitmapOutcome.Failure(reason)
        }
    } finally {
        copyThread.quitSafely()
    }
}

private fun findFirstMatchingView(root: View, predicate: (View) -> Boolean): View? {
    if (predicate(root)) return root
    if (root is ViewGroup) {
        for (index in 0 until root.childCount) {
            val child = root.getChildAt(index) ?: continue
            val match = findFirstMatchingView(
                root = child,
                predicate = predicate,
            )
            if (match != null) return match
        }
    }
    return null
}

private data class SavedFrameInfo(
    val uri: String,
    val fileName: String,
    val relativePath: String,
)

private fun saveBitmapToPictures(
    context: Context,
    bitmap: Bitmap,
    fileName: String,
): SavedFrameInfo {
    val relativeDir = "${Environment.DIRECTORY_PICTURES}/$FRAME_SUBDIRECTORY"
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(
                MediaStore.Images.Media.DISPLAY_NAME,
                fileName,
            )
            put(
                MediaStore.Images.Media.MIME_TYPE,
                "image/png",
            )
            put(
                MediaStore.Images.Media.RELATIVE_PATH,
                relativeDir,
            )
            put(
                MediaStore.Images.Media.IS_PENDING,
                1,
            )
        }
        val uri = resolver.insert(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            values,
        ) ?: throw IOException("mediastore_insert_failed")
        try {
            resolver.openOutputStream(uri)?.use { stream ->
                val compressed = bitmap.compress(
                    Bitmap.CompressFormat.PNG,
                    100,
                    stream,
                )
                if (!compressed) throw IOException("png_compress_failed")
            } ?: throw IOException("mediastore_open_stream_failed")

            val finalized = ContentValues().apply {
                put(
                    MediaStore.Images.Media.IS_PENDING,
                    0,
                )
            }
            resolver.update(
                uri,
                finalized,
                null,
                null,
            )
            val (actualName, actualDir) = querySavedMediaStoreLocation(
                resolver = resolver,
                uri = uri,
                fallbackName = fileName,
                fallbackDir = relativeDir,
            )
            return SavedFrameInfo(
                uri = uri.toString(),
                fileName = actualName,
                relativePath = "${actualDir.trimEnd('/')}/$actualName",
            )
        } catch (error: Exception) {
            runCatching {
                resolver.delete(
                    uri,
                    null,
                    null,
                )
            }
            throw error
        }
    } else {
        @Suppress("DEPRECATION")
        val picturesDir = Environment.getExternalStoragePublicDirectory(
            Environment.DIRECTORY_PICTURES,
        )
        val targetDir = File(
            picturesDir,
            FRAME_SUBDIRECTORY,
        ).apply { mkdirs() }
        val outFile = resolveUniqueFile(
            directory = targetDir,
            requestedName = fileName,
        )
        FileOutputStream(outFile).use { stream ->
            val compressed = bitmap.compress(
                Bitmap.CompressFormat.PNG,
                100,
                stream,
            )
            if (!compressed) throw IOException("png_compress_failed")
        }
        MediaScannerConnection.scanFile(
            context,
            arrayOf(outFile.absolutePath),
            arrayOf("image/png"),
            null,
        )
        return SavedFrameInfo(
            uri = outFile.toUri().toString(),
            fileName = outFile.name,
            relativePath = "$relativeDir/${outFile.name}",
        )
    }
}

private fun querySavedMediaStoreLocation(
    resolver: ContentResolver,
    uri: Uri,
    fallbackName: String,
    fallbackDir: String,
): Pair<String, String> = runCatching {
    val projection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        arrayOf(
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.RELATIVE_PATH,
        )
    } else {
        arrayOf(MediaStore.Images.Media.DISPLAY_NAME)
    }
    resolver.query(
        uri,
        projection,
        null,
        null,
        null,
    )?.use { cursor ->
        if (cursor.moveToFirst()) {
            val nameIdx = cursor.getColumnIndex(MediaStore.Images.Media.DISPLAY_NAME)
            val resolvedName = if (nameIdx >= 0) {
                cursor.getString(nameIdx)?.takeIf { it.isNotBlank() } ?: fallbackName
            } else {
                fallbackName
            }
            val resolvedDir = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val relIdx = cursor.getColumnIndex(MediaStore.Images.Media.RELATIVE_PATH)
                if (relIdx >= 0) {
                    cursor.getString(relIdx)?.takeIf { it.isNotBlank() } ?: fallbackDir
                } else {
                    fallbackDir
                }
            } else {
                fallbackDir
            }
            return@runCatching resolvedName to resolvedDir
        }
    }
    fallbackName to fallbackDir
}.getOrDefault(fallbackName to fallbackDir)

private fun resolveUniqueFile(directory: File, requestedName: String): File {
    val initial = File(
        directory,
        requestedName,
    )
    if (!initial.exists()) return initial
    val dotIdx = requestedName.lastIndexOf('.')
    val stem = if (dotIdx > 0) {
        requestedName.substring(
            startIndex = 0,
            endIndex = dotIdx,
        )
    } else {
        requestedName
    }
    val ext = if (dotIdx > 0) requestedName.substring(dotIdx) else ""
    var counter = 1
    while (true) {
        val candidate = File(
            directory,
            "$stem ($counter)$ext",
        )
        if (!candidate.exists()) return candidate
        counter++
    }
}

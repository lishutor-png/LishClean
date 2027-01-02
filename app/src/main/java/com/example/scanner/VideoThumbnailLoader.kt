package com.example.scanner

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/**
 * Lightweight, on-demand video thumbnail & metadata loader.
 * Called ONLY for video items that appear in duplicate/candidate results (never during full scans).
 * Keeps a small in-memory LRU cache only — zero extra storage/disk overhead.
 */
object VideoThumbnailLoader {

    data class VideoPreviewData(
        val bitmap: Bitmap?,
        val durationMs: Long,
        val width: Int,
        val height: Int
    ) {
        val formattedDuration: String
            get() = formatDuration(durationMs)

        val formattedResolution: String?
            get() = if (width > 0 && height > 0) "${width}×${height}" else null
    }

    // Small bounded in-memory cache (~16 MB max)
    private const val MAX_CACHE_KB = 16 * 1024
    private val cache = object : LruCache<String, VideoPreviewData>(MAX_CACHE_KB) {
        override fun sizeOf(key: String, value: VideoPreviewData): Int {
            val bmpBytes = value.bitmap?.byteCount ?: 0
            return (bmpBytes / 1024).coerceAtLeast(1)
        }
    }

    // Limit concurrent MediaMetadataRetriever instances to prevent memory spikes during fast scroll
    private val decodeSemaphore = Semaphore(permits = 2)

    fun formatDuration(durationMs: Long): String {
        if (durationMs <= 0L) return ""
        val totalSeconds = durationMs / 1000L
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    private fun buildCacheKey(path: String, contentUriString: String?, targetWidth: Int): String {
        val source = contentUriString ?: path
        return "${source}#w$targetWidth"
    }

    fun getCached(path: String, contentUriString: String?, targetWidth: Int): VideoPreviewData? {
        return cache.get(buildCacheKey(path, contentUriString, targetWidth))
    }

    suspend fun load(
        context: Context,
        path: String,
        contentUriString: String?,
        targetWidthPx: Int = 240
    ): VideoPreviewData = withContext(Dispatchers.IO) {
        val key = buildCacheKey(path, contentUriString, targetWidthPx)
        cache.get(key)?.let { return@withContext it }

        decodeSemaphore.withPermit {
            cache.get(key)?.let { return@withPermit it }

            val retriever = MediaMetadataRetriever()
            try {
                val sourceBound = setRetrieverSource(context, retriever, path, contentUriString)
                if (!sourceBound) {
                    return@withPermit VideoPreviewData(null, 0L, 0, 0)
                }

                val durationMs = retriever
                    .extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull() ?: 0L
                val width = retriever
                    .extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                    ?.toIntOrNull() ?: 0
                val height = retriever
                    .extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                    ?.toIntOrNull() ?: 0

                // Pick a representative frame (10% into the clip or 1s mark, avoiding black intro frame)
                val frameTimeUs = when {
                    durationMs > 10_000L -> 2_000_000L
                    durationMs > 1_000L -> (durationMs * 1000L) / 4L
                    else -> 0L
                }

                val bitmap = extractScaledFrame(retriever, frameTimeUs, targetWidthPx)
                    ?: if (frameTimeUs > 0L) extractScaledFrame(retriever, 0L, targetWidthPx) else null

                val result = VideoPreviewData(bitmap, durationMs, width, height)
                cache.put(key, result)
                result
            } catch (_: Exception) {
                VideoPreviewData(null, 0L, 0, 0)
            } finally {
                try {
                    retriever.release()
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun setRetrieverSource(
        context: Context,
        retriever: MediaMetadataRetriever,
        path: String,
        contentUriString: String?
    ): Boolean {
        if (contentUriString != null) {
            return try {
                retriever.setDataSource(context, Uri.parse(contentUriString))
                true
            } catch (_: Exception) {
                tryFileSource(retriever, path)
            }
        }
        return tryFileSource(retriever, path)
    }

    private fun tryFileSource(retriever: MediaMetadataRetriever, path: String): Boolean {
        val file = File(path)
        if (!file.exists() || !file.canRead()) return false
        return try {
            retriever.setDataSource(path)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun extractScaledFrame(
        retriever: MediaMetadataRetriever,
        timeUs: Long,
        targetWidthPx: Int
    ): Bitmap? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                val targetHeightPx = (targetWidthPx * 9 / 16).coerceAtLeast(120)
                retriever.getScaledFrameAtTime(
                    timeUs,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                    targetWidthPx,
                    targetHeightPx
                )
            } else {
                val raw = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: return null
                if (raw.width <= targetWidthPx || raw.width == 0) {
                    raw
                } else {
                    val ratio = targetWidthPx.toFloat() / raw.width.toFloat()
                    val scaledHeight = (raw.height * ratio).toInt().coerceAtLeast(1)
                    val scaled = Bitmap.createScaledBitmap(raw, targetWidthPx, scaledHeight, true)
                    if (scaled != raw) raw.recycle()
                    scaled
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    fun clearCache() {
        cache.evictAll()
    }
}

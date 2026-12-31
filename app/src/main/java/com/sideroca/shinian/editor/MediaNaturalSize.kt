package com.sideroca.shinian.editor

import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** 新媒体插入时的“原先尺寸”：优先取文件自身像素宽高（按布局 1:1 像素），空间不够才由插入位置等比缩小。 */
object MediaNaturalSize {
    data class Size(val width: Float, val height: Float)

    private val imageCache = ConcurrentHashMap<String, Size>()
    private val videoCache = ConcurrentHashMap<String, Size>()

    fun forImage(path: String): Size? {
        if (!File(path).exists()) return null
        imageCache[path]?.let { return it }
        return try {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, opts)
            val w = opts.outWidth
            val h = opts.outHeight
            if (w > 0 && h > 0) Size(w.toFloat(), h.toFloat()).also { imageCache[path] = it } else null
        } catch (_: Throwable) {
            null
        }
    }

    fun forVideo(path: String, rotationDeg: Int = 0): Size? {
        val deg = ((rotationDeg % 360) + 360) % 360
        val key = "$path|$deg"
        videoCache[key]?.let { return it }
        var mmr: MediaMetadataRetriever? = null
        return try {
            mmr = MediaMetadataRetriever()
            mmr.setDataSource(path)
            val w = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val h = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            if (w <= 0 || h <= 0) return null
            val swap = deg == 90 || deg == 270
            Size(
                (if (swap) h else w).toFloat(),
                (if (swap) w else h).toFloat()
            ).also { videoCache[key] = it }
        } catch (_: Throwable) {
            null
        } finally {
            try { mmr?.release() } catch (_: Throwable) {}
        }
    }
}

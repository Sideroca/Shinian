package com.sideroca.shinian.editor

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.MediaMetadataRetriever
import android.util.LruCache
import com.sideroca.shinian.core.model.MediaBlock
import com.sideroca.shinian.core.model.MediaKind
import com.sideroca.shinian.core.model.MediaPlacement
import java.io.File
import kotlin.math.max

/**
 * 编辑页媒体缓存：图片/GIF 取首帧、视频取代表帧作为页内画面。
 * 实时视频播放层以后独立接入；这里先保证媒体不再只是灰块，且绘制不反复解码。
 */
class EditorMediaCache(private val maxBytes: Int = 24 * 1024 * 1024) {
    private val cache = object : LruCache<String, Bitmap>(maxBytes) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private val failed = HashSet<String>()

    fun bitmapFor(block: MediaBlock, placement: MediaPlacement): Bitmap? {
        if (block.kind == MediaKind.AUDIO) return null
        val source = block.source
        if (source.isBlank() || !File(source).exists()) return null
        // 媒体拖动/缩放滑条会频繁重绘：缓存只按文件源存一份，不在每次滑条变化时重新解码大图/视频帧。
        val key = "${block.kind.name}|$source"
        cache.get(key)?.let { return it }
        if (key in failed) return null
        val bmp = try {
            when (block.kind) {
                MediaKind.VIDEO -> loadVideoFrame(source, MAX_DECODE_WIDTH)
                MediaKind.IMAGE, MediaKind.GIF -> loadImage(source, MAX_DECODE_WIDTH)
                MediaKind.AUDIO -> null
            }
        } catch (_: Throwable) {
            null
        }
        if (bmp == null) {
            if (failed.size > 256) failed.clear()
            failed.add(key)
            return null
        }
        cache.put(key, bmp)
        return bmp
    }

    companion object {
        /** 屏幕显示足够清晰即可；画面缩放由 Canvas 绘制阶段完成，避免滑条每次变动都重新解码。 */
        private const val MAX_DECODE_WIDTH = 1280
    }

    private fun loadImage(path: String, targetW: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        val w = bounds.outWidth
        val h = bounds.outHeight
        if (w <= 0 || h <= 0) return null
        var sample = 1
        while (w / (sample * 2) >= targetW && sample < 16) sample *= 2
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bmp = BitmapFactory.decodeFile(path, opts) ?: return null
        // 解码后仍比目标大很多时缩到目标宽度附近，避免长图文占内存。
        if (bmp.width > targetW * 2) {
            val nw = targetW
            val nh = max(1, (bmp.height.toFloat() * nw / bmp.width).toInt())
            val scaled = Bitmap.createScaledBitmap(bmp, nw, nh, true)
            if (scaled !== bmp) bmp.recycle()
            return scaled
        }
        return bmp
    }

    private fun rotateByMetadata(bmp: Bitmap, degrees: Int): Bitmap {
        val d = ((degrees % 360) + 360) % 360
        if (d == 0) return bmp
        return try {
            val m = Matrix()
            m.postRotate(d.toFloat())
            val out = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
            if (out !== bmp) bmp.recycle()
            out
        } catch (_: Throwable) {
            bmp
        }
    }

    private fun loadVideoFrame(path: String, targetW: Int): Bitmap? {
        var mmr: MediaMetadataRetriever? = null
        try {
            mmr = MediaMetadataRetriever()
            mmr.setDataSource(path)
            val rawFrame = mmr.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: mmr.frameAtTime
                ?: return null
            val rotated = rotateByMetadata(rawFrame, mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0)
            if (rotated.width > targetW * 2) {
                val nh = max(1, (rotated.height.toFloat() * targetW / rotated.width).toInt())
                val scaled = Bitmap.createScaledBitmap(rotated, targetW, nh, true)
                if (scaled !== rotated) rotated.recycle()
                return scaled
            }
            return rotated
        } finally {
            try { mmr?.release() } catch (_: Throwable) {}
        }
    }
}

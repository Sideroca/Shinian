package com.sideroca.shinian

import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.media.Image
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import java.nio.ByteBuffer

/**
 * 用 MediaCodec 解一帧原始视频帧（不含容器旋转 metadata）转 Bitmap。
 * 目的：静态首帧/删除燃烧/缩略图与页内 live 视频走同一个“原始帧 + 显式 rotation”基准，
 * 不再依赖 MediaMetadataRetriever 是否悄悄预旋转（180°/方屏/裁剪时尺寸猜不出来）。
 * 失败返回 null，调用方回退旧 MediaMetadataRetriever 路径。
 */
object VideoFrameDecoder {

    fun firstFrameRaw(path: String, seekUs: Long = -1L): Bitmap? {
        var ex: MediaExtractor? = null
        var codec: MediaCodec? = null
        try {
            ex = MediaExtractor()
            ex.setDataSource(path)
            var track = -1
            var fmt: MediaFormat? = null
            for (i in 0 until ex.trackCount) {
                val f = ex.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("video/")) { track = i; fmt = f; break }
            }
            if (track < 0 || fmt == null) return null
            val mime = fmt.getString(MediaFormat.KEY_MIME) ?: return null
            try { fmt.setInteger(MediaFormat.KEY_ROTATION, 0) } catch (_: Throwable) {}
            ex.selectTrack(track)
            if (seekUs > 0L) {
                try { ex.seekTo(seekUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC) } catch (_: Throwable) {}
            }
            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(fmt, null, null, 0)
            codec.start()
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var guard = 0
            while (guard++ < 600) {
                if (!inputDone) {
                    val inIdx = try { codec.dequeueInputBuffer(10_000L) } catch (_: Throwable) { -1 }
                    if (inIdx >= 0) {
                        val buf = try { codec.getInputBuffer(inIdx) } catch (_: Throwable) { null }
                        if (buf != null) {
                            buf.clear()
                            val sz = try { ex.readSampleData(buf, 0) } catch (_: Throwable) { -1 }
                            if (sz < 0) {
                                try { codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM) } catch (_: Throwable) {}
                                inputDone = true
                            } else {
                                try { codec.queueInputBuffer(inIdx, 0, sz, ex.sampleTime, 0) } catch (_: Throwable) {}
                                try { ex.advance() } catch (_: Throwable) {}
                            }
                        }
                    }
                }
                val outIdx = try { codec.dequeueOutputBuffer(info, 10_000L) } catch (_: Throwable) { -1 }
                if (outIdx >= 0) {
                    var bmp: Bitmap? = null
                    if (info.size > 0 || (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) == 0) {
                        try {
                            val img = codec.getOutputImage(outIdx)
                            if (img != null) bmp = yuvToBitmap(img)
                        } catch (_: Throwable) {}
                    }
                    try { codec.releaseOutputBuffer(outIdx, false) } catch (_: Throwable) {}
                    if (bmp != null) return bmp
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                } else if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    // 继续等首帧输出
                } else if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER && inputDone) {
                    // 继续等 EOS
                }
            }
        } catch (_: Throwable) {
        } finally {
            try { codec?.stop() } catch (_: Throwable) {}
            try { codec?.release() } catch (_: Throwable) {}
            try { ex?.release() } catch (_: Throwable) {}
        }
        return null
    }

    private fun yuvToBitmap(img: Image): Bitmap? {
        val w = img.width
        val h = img.height
        if (w <= 0 || h <= 0) return null
        val planes = img.planes
        if (planes.size < 3) return null
        val yBuf = planes[0].buffer
        val uBuf = planes[1].buffer
        val vBuf = planes[2].buffer
        val yRow = planes[0].rowStride
        val uvRow = planes[1].rowStride
        val yPix = planes[0].pixelStride.coerceAtLeast(1)
        val uPix = planes[1].pixelStride.coerceAtLeast(1)
        val vPix = planes[2].pixelStride.coerceAtLeast(1)
        val crop = img.cropRect
        val left = if (crop.left >= 0) crop.left else 0
        val top = if (crop.top >= 0) crop.top else 0
        val cw = if (crop.width() > 0) minOf(crop.width(), w - left) else w
        val ch = if (crop.height() > 0) minOf(crop.height(), h - top) else h
        if (cw <= 0 || ch <= 0) return null
        val out = IntArray(cw * ch)
        val yBase = yBuf.position()
        val uBase = uBuf.position()
        val vBase = vBuf.position()
        for (row in 0 until ch) {
            val sy = top + row
            for (col in 0 until cw) {
                val sx = left + col
                val yi = yBase + sy * yRow + sx * yPix
                val cxi = sx / 2
                val cyi = sy / 2
                val ui = uBase + cyi * uvRow + cxi * uPix
                val vi = vBase + cyi * uvRow + cxi * vPix
                val y = (yBuf.get(yi).toInt() and 0xFF)
                val u = (uBuf.get(ui).toInt() and 0xFF) - 128
                val v = (vBuf.get(vi).toInt() and 0xFF) - 128
                val r = (y + ((1436 * v) shr 10)).coerceIn(0, 255)
                val g = (y - ((352 * u + 731 * v) shr 10)).coerceIn(0, 255)
                val b = (y + ((1815 * u) shr 10)).coerceIn(0, 255)
                out[row * cw + col] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        return Bitmap.createBitmap(out, cw, ch, Bitmap.Config.ARGB_8888)
    }
}

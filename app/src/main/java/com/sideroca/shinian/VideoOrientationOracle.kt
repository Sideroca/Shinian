package com.sideroca.shinian

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.os.CancellationSignal
import android.util.Size
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * 视频方向“考官”：导入时拿系统相册缩略图（和相册同源的正向封面）与 MediaCodec 原始第一帧比对。
 * raw 帧分别顺时针转 0/90/180/270，取中心方形灰度图做归一化相关；最高分足够高且领先第二名才采用。
 * 不再读取旋转 metadata 接口来判断方向。
 */
object VideoOrientationOracle {
    data class Result(val angleDeg: Int, val score: Float, val margin: Float, val source: String,
                      val rawW: Int = 0, val rawH: Int = 0, val rawFrame: Bitmap? = null)

    fun resolve(ctx: Context, uri: Uri, rawPath: String): Result? {
        val raw = try { VideoFrameDecoder.firstFrameRaw(rawPath) } catch (_: Throwable) { null } ?: return null
        try {
            if (Build.VERSION.SDK_INT < 29) return null
            val thumb = try {
                val cs = CancellationSignal()
                ctx.contentResolver.loadThumbnail(uri, Size(160, 160), cs)
            } catch (_: Throwable) { null } ?: return null
            var res = compare(thumb, raw, "thumbnail")
            if (res == null) {
                // 首帧可能黑屏/淡入/与系统封面取帧差太多：再解 1.5 秒处一帧比对
                val raw2 = try { VideoFrameDecoder.firstFrameRaw(rawPath, 1_500_000L) } catch (_: Throwable) { null }
                if (raw2 != null) {
                    val r2 = compare(thumb, raw2, "thumbnail@1.5s")
                    if (r2 != null) {
                        res = r2
                        try { raw.recycle() } catch (_: Throwable) {}
                        return res.copy(rawW = raw2.width, rawH = raw2.height, rawFrame = raw2)
                    }
                    try { raw2.recycle() } catch (_: Throwable) {}
                }
            }
            if (res == null) {
                try { raw.recycle() } catch (_: Throwable) {}
                return null
            }
            // 原始帧交给 FlowVideoSpan 复用，避免再做一次 MediaCodec 首帧解码
            return res.copy(rawW = raw.width, rawH = raw.height, rawFrame = raw)
        } catch (_: Throwable) {
            try { raw.recycle() } catch (_: Throwable) {}
            return null
        }
    }

    /** 纯比对函数：reference 是系统正向图，raw 是原始帧（在 40x40 灰度中心方形上旋转）。 */
    fun compare(reference: Bitmap, raw: Bitmap, source: String): Result? {
        val refVec = graySquare(reference, 40) ?: return null
        val rawVec = graySquare(raw, 40) ?: return null
        if (variance(refVec) < 4f || variance(rawVec) < 4f) return null
        val scores = FloatArray(4)
        var cur = rawVec
        for (rot in 0..3) {
            scores[rot] = ncc(refVec, cur)
            cur = rotateVecCW(cur, 40)
        }
        val bestRot = scores.indices.maxByOrNull { scores[it] } ?: return null
        val best = scores[bestRot]
        val second = scores.indices.filter { it != bestRot }.maxOfOrNull { scores[it] } ?: -1f
        val margin = best - second
        if (best < 0.35f || margin < 0.04f) return null
        return Result(bestRot * 90, best, margin, source)
    }

    /** 把 n×n 的灰度方阵顺时针旋转 90°。 */
    private fun rotateVecCW(src: FloatArray, n: Int): FloatArray {
        val dst = FloatArray(src.size)
        for (y in 0 until n) for (x in 0 until n) {
            dst[x * n + (n - 1 - y)] = src[y * n + x]
        }
        return dst
    }

    /** 去黑边 → 取中心方形 → 缩到 n×n 灰度并零均值化。 */
    private fun graySquare(src: Bitmap, n: Int): FloatArray? {
        if (src.width <= 0 || src.height <= 0) return null
        val w0 = src.width
        val h0 = src.height
        // 采样全图找非黑边界的 bbox（最多 64x64 采样）
        var minX = w0; var minY = h0; var maxX = -1; var maxY = -1
        val sw = 64.coerceAtMost(w0); val sh = 64.coerceAtMost(h0)
        for (jy in 0 until sh) {
            val y = (jy * (h0 - 1) / sh.coerceAtLeast(1)).coerceIn(0, h0 - 1)
            for (jx in 0 until sw) {
                val x = (jx * (w0 - 1) / sw.coerceAtLeast(1)).coerceIn(0, w0 - 1)
                val px = src.getPixel(x, y)
                val a = (px ushr 24) and 0xFF
                val lum = (((px shr 16) and 0xFF) * 77 + ((px shr 8) and 0xFF) * 150 + (px and 0xFF) * 29) shr 8
                if (a > 20 && lum > 8) {
                    if (x < minX) minX = x; if (x > maxX) maxX = x
                    if (y < minY) minY = y; if (y > maxY) maxY = y
                }
            }
        }
        val hasBox = maxX > minX && maxY > minY && (maxX - minX + 1) >= w0 * 0.2f && (maxY - minY + 1) >= h0 * 0.2f
        val bx = if (hasBox) minX else 0
        val by = if (hasBox) minY else 0
        val bw = if (hasBox) maxX - minX + 1 else w0
        val bh = if (hasBox) maxY - minY + 1 else h0
        val side = minOf(bw, bh).coerceAtLeast(1)
        val left = bx + (bw - side) / 2
        val top = by + (bh - side) / 2
        val out = FloatArray(n * n)
        var sum = 0f
        for (j in 0 until n) {
            val sy = (top + (j + 0.5f) * side / n).toInt().coerceIn(0, h0 - 1)
            for (i in 0 until n) {
                val sx = (left + (i + 0.5f) * side / n).toInt().coerceIn(0, w0 - 1)
                val px = src.getPixel(sx, sy)
                val lum = (((px shr 16) and 0xFF) * 77 + ((px shr 8) and 0xFF) * 150 + (px and 0xFF) * 29) shr 8
                val f = lum.toFloat()
                out[j * n + i] = f
                sum += f
            }
        }
        val mean = sum / out.size
        for (k in out.indices) out[k] -= mean
        return out
    }

    private fun variance(v: FloatArray): Float {
        var s = 0f
        for (x in v) s += x * x
        return s / v.size
    }

    private fun ncc(a: FloatArray, b: FloatArray): Float {
        if (a.size != b.size) return -1f
        var dot = 0f
        for (i in a.indices) dot += a[i] * b[i]
        var na = 0f; var nb = 0f
        for (i in a.indices) { na += a[i] * a[i]; nb += b[i] * b[i] }
        val den = sqrt(na * nb)
        return if (den < 1e-6f) -1f else dot / den
    }
}

package com.sideroca.shinian

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VideoOrientationOracleTest {
    private fun makeAsymmetric(w: Int = 120, h: Int = 80): Bitmap {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val p = Paint()
        // 四象限亮度差明显 + 左上红、右下蓝，旋转任何角度都能区分
        p.color = 0xFFFF4040.toInt(); c.drawRect(0f, 0f, w / 2f, h / 2f, p)
        p.color = 0xFF40FF40.toInt(); c.drawRect(w / 2f, 0f, w.toFloat(), h / 2f, p)
        p.color = 0xFF4040FF.toInt(); c.drawRect(0f, h / 2f, w / 2f, h.toFloat(), p)
        p.color = 0xFFFFFF40.toInt(); c.drawRect(w / 2f, h / 2f, w.toFloat(), h.toFloat(), p)
        return b
    }

    private fun rot(b: Bitmap, deg: Int): Bitmap {
        if (deg == 0) return b
        val w = b.width; val h = b.height
        val src = IntArray(w * h); b.getPixels(src, 0, w, 0, 0, w, h)
        val nw = if (deg == 90 || deg == 270) h else w
        val nh = if (deg == 90 || deg == 270) w else h
        val dst = IntArray(nw * nh)
        for (y in 0 until h) for (x in 0 until w) {
            when (deg) {
                90 -> dst[x * nw + (h - 1 - y)] = src[y * w + x]
                180 -> dst[(h - 1 - y) * w + (w - 1 - x)] = src[y * w + x]
                270 -> dst[(w - 1 - x) * nw + y] = src[y * w + x]
            }
        }
        return Bitmap.createBitmap(dst, nw, nh, Bitmap.Config.ARGB_8888)
    }

    @Test
    fun detectsUprightAsZero() {
        val raw = makeAsymmetric()
        val r = VideoOrientationOracle.compare(raw, raw, "test")
        assertEquals(0, r?.angleDeg)
    }
}

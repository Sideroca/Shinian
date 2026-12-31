package com.sideroca.shinian

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

/**
 * 第一层验证：纯数学穷举 TextureView centerCrop + focus/zoom 矩阵。
 * 用默认 TextureView 映射（视频被拉伸铺满 View 后，再套 setScale(center)+postTranslate）检查：
 *  1) 最终显示宽高比必须等于视频宽高比
 *  2) 缩放后画面必须完整覆盖 View，不出现未覆盖/灰边
 *  3) focus=0/0.5/1 时分别贴左/中/右（上/中/下）
 *  4) zoom 增大不会反向缩小，且始终以 View 中心缩放
 */
class VideoMatrixTest {

    private fun rect(f: VideoMatrixMath.Fit, viewW: Float, viewH: Float): FloatArray {
        // TextureView 默认把内容映射成 [0,viewW]×[0,viewH]；setScale(sx,sy,cx,cy) 后 left=W(1-sx)/2
        val left = viewW * (1f - f.sx) / 2f + f.tx
        val top = viewH * (1f - f.sy) / 2f + f.ty
        return floatArrayOf(left, top, left + viewW * f.sx, top + viewH * f.sy)
    }

    @Test
    fun coversViewEverywhereForRandomAspectsAndFocus() {
        val rnd = Random(20261227)
        repeat(5000) {
            val viewW = rnd.nextInt(80, 4320).toFloat()
            val viewH = rnd.nextInt(80, 4320).toFloat()
            val videoW = rnd.nextInt(80, 7680).toFloat()
            val videoH = rnd.nextInt(80, 4320).toFloat()
            val zoom = 1f + rnd.nextFloat() * 2.5f
            val fx = rnd.nextFloat()
            val fy = rnd.nextFloat()
            val f = VideoMatrixMath.fit(viewW, viewH, videoW, videoH, zoom, fx, fy)
            val r = rect(f, viewW, viewH)
            // 1) 宽高比正确
            val shownAspect = (r[2] - r[0]) / (r[3] - r[1])
            val videoAspect = videoW / videoH
            assertEquals("aspect $viewW x $viewH <- $videoW x $videoH z=$zoom", videoAspect, shownAspect, 0.002f * videoAspect)
            // 2) 完整覆盖 View
            assertTrue("left=${r[0]} top=${r[1]} right=${r[2]} bottom=${r[3]}", r[0] <= 0.01f)
            assertTrue(r[1] <= 0.01f)
            assertTrue(r[2] >= viewW - 0.01f)
            assertTrue(r[3] >= viewH - 0.01f)
            // 3) focus=0 贴左/上、focus=1 贴右/下（有余量时）
            if (abs(f.sx - 1f) > 0.001f) {
                val expectedLeft = -(r[2] - r[0] - viewW) * fx
                assertEquals(expectedLeft, r[0], 0.05f)
            }
            if (abs(f.sy - 1f) > 0.001f) {
                val expectedTop = -(r[3] - r[1] - viewH) * fy
                assertEquals(expectedTop, r[1], 0.05f)
            }
        }
    }

    @Test
    fun focusZeroCenterOneAlignment() {
        val vw = 1440f
        val vh = 3200f
        val fit0 = VideoMatrixMath.fit(vw, vh, 1920f, 1080f, 1f, 0f, 0.5f)
        val r0 = rect(fit0, vw, vh)
        assertEquals(0f, r0[0], 0.01f)
        assertTrue(r0[2] >= vw - 0.01f)
        val fit1 = VideoMatrixMath.fit(vw, vh, 1920f, 1080f, 1f, 1f, 0.5f)
        val r1 = rect(fit1, vw, vh)
        assertEquals(vw, r1[2], 0.01f)
        val fitC = VideoMatrixMath.fit(vw, vh, 1920f, 1080f, 1f, 0.5f, 0.5f)
        val rc = rect(fitC, vw, vh)
        assertEquals(vw / 2f, (rc[0] + rc[2]) / 2f, 0.01f)
    }

    @Test
    fun portraitVideoInWideViewCropsTopBottom() {
        val fit = VideoMatrixMath.fit(1920f, 1080f, 1080f, 1920f, 1f, 0.5f, 0.5f)
        assertEquals(1f, fit.sx, 0.0001f)
        assertTrue(fit.sy > 1f)
        val r = rect(fit, 1920f, 1080f)
        assertTrue(r[3] - r[1] > 1080f * 3f)
        assertEquals(1920f, r[2] - r[0], 0.1f)
        // 纵向居中：画面中心对齐 View 中心 (高度 1080 的一半 = 540)
        assertEquals(540f, (r[1] + r[3]) / 2f, 0.1f)
    }

    @Test
    fun squareVideoAndSameAspect() {
        val fSquare = VideoMatrixMath.fit(1080f, 2400f, 1080f, 1080f, 1f, 0.5f, 0.5f)
        // 方形视频比 9:20 的 View 更宽 → 高度铺满，横向放大
        assertEquals(2400f / 1080f, fSquare.sx, 0.0001f)
        assertEquals(1f, fSquare.sy, 0.0001f)
        val fSame = VideoMatrixMath.fit(1080f, 2400f, 1080f, 2400f, 1f, 0.2f, 0.8f)
        assertEquals(1f, fSame.sx, 0.0001f)
        assertEquals(1f, fSame.sy, 0.0001f)
        assertEquals(0f, fSame.tx, 0.0001f)
        assertEquals(0f, fSame.ty, 0.0001f)
    }

    @Test
    fun zoomNeverShrinksAndIncreasesCoverage() {
        val rnd = Random(7)
        repeat(500) {
            val vw = rnd.nextInt(200, 3000).toFloat()
            val vh = rnd.nextInt(200, 3000).toFloat()
            val w = rnd.nextInt(200, 4000).toFloat()
            val h = rnd.nextInt(200, 4000).toFloat()
            val fx = rnd.nextFloat()
            val fy = rnd.nextFloat()
            var prev: VideoMatrixMath.Fit? = null
            for (z in listOf(1f, 1.25f, 1.6f, 2.2f, 3.5f)) {
                val f = VideoMatrixMath.fit(vw, vh, w, h, z, fx, fy)
                assertTrue(f.sx >= 1f - 0.0001f && f.sy >= 1f - 0.0001f)
                val r = rect(f, vw, vh)
                assertTrue(r[0] <= 0.01f && r[1] <= 0.01f && r[2] >= vw - 0.01f && r[3] >= vh - 0.01f)
                prev?.let {
                    assertTrue("zoom must not shrink", f.sx >= it.sx - 0.0001f)
                    assertTrue("zoom must not shrink", f.sy >= it.sy - 0.0001f)
                }
                prev = f
            }
        }
    }
}

/** 显式 0/90/180/270 旋转 + centerCrop 矩阵（归一化 rot0 视频）的纯数学验证。 */
class VideoMatrixRotatedTest {
    private fun bounds(f: VideoMatrixMath.RotatedFit, w: Float, h: Float): FloatArray {
        val pts = arrayOf(0f to 0f, w to 0f, 0f to h, w to h)
        var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
        for ((x, y) in pts) {
            val ox = f.m00 * x + f.m01 * y + f.tx
            val oy = f.m10 * x + f.m11 * y + f.ty
            if (ox < minX) minX = ox
            if (ox > maxX) maxX = ox
            if (oy < minY) minY = oy
            if (oy > maxY) maxY = oy
        }
        return floatArrayOf(minX, minY, maxX, maxY)
    }

    @Test
    fun rotation0MatchesExistingCenterCrop() {
        val vw = 1080f; val vh = 2400f; val rw = 1920f; val rh = 1080f
        val f = VideoMatrixMath.fit(vw, vh, rw, rh, 1f, 0.5f, 0.5f)
        val old = floatArrayOf(
            vw * (1f - f.sx) / 2f + f.tx, vh * (1f - f.sy) / 2f + f.ty,
            vw * (1f + f.sx) / 2f + f.tx, vh * (1f + f.sy) / 2f + f.ty
        )
        val r = VideoMatrixMath.fitRotated(vw, vh, rw, rh, 0, 1f, 0.5f, 0.5f)
        val b = bounds(r, vw, vh)
        assertEquals(old[0], b[0], 0.05f)
        assertEquals(old[1], b[1], 0.05f)
        assertEquals(old[2], b[2], 0.05f)
        assertEquals(old[3], b[3], 0.05f)
    }

    @Test
    fun allFourRotationsCoverViewWithoutDistortion() {
        val rnd = kotlin.random.Random(20261229)
        repeat(3000) {
            val vw = rnd.nextInt(80, 4320).toFloat()
            val vh = rnd.nextInt(80, 4320).toFloat()
            val rw = rnd.nextInt(80, 4320).toFloat()
            val rh = rnd.nextInt(80, 4320).toFloat()
            val rot = listOf(0, 90, 180, 270)[rnd.nextInt(4)]
            val zoom = 1f + rnd.nextFloat() * 2.5f
            val fx = rnd.nextFloat()
            val fy = rnd.nextFloat()
            val f = VideoMatrixMath.fitRotated(vw, vh, rw, rh, rot, zoom, fx, fy)
            val b = bounds(f, vw, vh)
            val swap = rot == 90 || rot == 270
            val expectAspect = (if (swap) rh else rw) / (if (swap) rw else rh)
            val gotAspect = (b[2] - b[0]) / (b[3] - b[1]).coerceAtLeast(0.0001f)
            assertEquals("aspect rot=$rot", expectAspect, gotAspect, 0.003f * expectAspect)
            assertTrue("cover $b", b[0] <= 0.02f && b[1] <= 0.02f && b[2] >= vw - 0.02f && b[3] >= vh - 0.02f)
        }
    }

    @Test
    fun containRotation90FitsEntireVideoCenteredWithoutCrop() {
        // 全屏播放：归一化 rot0 竖屏视频（raw 1920x1080, 显式 rot=90）应完整显示在 1440x3200 屏幕内。
        val vw = 1440f; val vh = 3200f; val rw = 1920f; val rh = 1080f
        val f = VideoMatrixMath.fitRotatedContain(vw, vh, rw, rh, 90, 1f, 0.5f, 0.5f)
        val b = bounds(f, vw, vh)
        val w = b[2] - b[0]
        val h = b[3] - b[1]
        assertEquals(1080f / 1920f, w / h, 0.005f)
        assertTrue("contain must not exceed view: $b", w <= vw + 0.5f && h <= vh + 0.5f)
        assertTrue("contain should touch one axis: $b", kotlin.math.abs(w - vw) < 0.5f || kotlin.math.abs(h - vh) < 0.5f)
        assertEquals(vw / 2f, (b[0] + b[2]) / 2f, 0.5f)
        assertEquals(vh / 2f, (b[1] + b[3]) / 2f, 0.5f)
    }
}

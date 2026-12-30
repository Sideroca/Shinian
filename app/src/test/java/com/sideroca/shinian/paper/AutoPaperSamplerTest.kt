package com.sideroca.shinian.paper

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import com.sideroca.shinian.WallDrawable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream

/** Android 采样适配：Bitmap/Drawable/静态图/动态首帧/纯色 → 亮度图；不依赖网络/时间随机。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AutoPaperSamplerTest {

    private fun splitBitmap(w: Int, h: Int): Bitmap {
        val px = IntArray(w * h) { i ->
            if (i % w < w / 2) Color.BLACK else Color.WHITE
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun solidBitmap(color: Int, w: Int = 8, h: Int = 8): Bitmap =
        Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }

    @Test
    fun bitmapSamplingDownscalesLongSidePreservesAspectAndHandlesInvalid() {
        val bmp = splitBitmap(200, 100)
        val luma = AutoPaperSampler.lumaFromBitmap(bmp, maxSide = 64)
        assertNotNull(luma)
        assertTrue(luma!!.width <= 64 && luma.height <= 64)
        assertEquals("200x100 长边缩到 64 后应保持 2:1", 2f, luma.width.toFloat() / luma.height, 0.15f)
        assertTrue("左半黑", luma.sampleAt(0.1f, 0.5f) < 0.1f)
        assertTrue("右半白", luma.sampleAt(0.9f, 0.5f) > 0.9f)

        // 小图不放大
        val tiny = solidBitmap(Color.WHITE, 10, 5)
        val tinyLuma = AutoPaperSampler.lumaFromBitmap(tiny, maxSide = 64)!!
        assertEquals(10, tinyLuma.width)
        assertEquals(5, tinyLuma.height)

        // maxSide <= 0 不能死循环/崩溃，至少产出 1x1 有限亮度
        val zero = AutoPaperSampler.lumaFromBitmap(bmp, maxSide = 0)!!
        assertEquals(1, zero.width)
        assertEquals(1, zero.height)
        assertTrue(zero.luma[0].isFinite())
        val negative = AutoPaperSampler.lumaFromBitmap(bmp, maxSide = -5)!!
        assertEquals(1, negative.width)

        // 已回收 bitmap → null
        tiny.recycle()
        assertNull(AutoPaperSampler.lumaFromBitmap(tiny, 64))
        bmp.recycle()
    }

    @Test
    fun fileSamplingStaticAndGifFirstFrameAndInvalidVideo() {
        val app = RuntimeEnvironment.getApplication()
        val png = File(app.cacheDir, "auto_paper_test_${System.nanoTime()}.png")
        val badMp4 = File(app.cacheDir, "auto_paper_bad_${System.nanoTime()}.mp4")
        try {
            val bmp = splitBitmap(120, 60)
            FileOutputStream(png).use { out -> bmp.compress(Bitmap.CompressFormat.PNG, 100, out) }
            bmp.recycle()

            // 静态图
            val still = AutoPaperSampler.lumaFromFile(png, "image", maxSide = 32)
            assertNotNull(still)
            assertTrue(still!!.width <= 32 && still.height <= 32)
            assertTrue(still.sampleAt(0.1f, 0.5f) < 0.15f)
            assertTrue(still.sampleAt(0.9f, 0.5f) > 0.85f)

            // 动态图首帧（非视频分支走 firstFrameScaled/BitmapFactory 首帧）
            val gifFrame = AutoPaperSampler.lumaFromFile(png, "gif", maxSide = 32)
            assertNotNull(gifFrame)
            assertTrue(gifFrame!!.width <= 32)
            assertTrue(gifFrame.sampleAt(0.1f, 0.5f) < 0.15f)

            // 非法/空文件：
            assertNull(AutoPaperSampler.lumaFromFile(File(app.cacheDir, "missing_${System.nanoTime()}.png"), "image"))
            val empty = File(app.cacheDir, "auto_paper_empty_${System.nanoTime()}.png")
            empty.writeBytes(ByteArray(0))
            try {
                assertNull(AutoPaperSampler.lumaFromFile(empty, "image"))
            } finally {
                empty.delete()
            }
            // 损坏的“视频”文件 → 首帧读取失败返回 null，不崩溃
            badMp4.writeText("not a real mp4")
            assertNull(AutoPaperSampler.lumaFromFile(badMp4, "video", maxSide = 32))

            // maxSide 0 静态图也不能死循环
            val zeroSide = AutoPaperSampler.lumaFromFile(png, "image", maxSide = 0)
            assertNotNull(zeroSide)
            assertEquals(1, zeroSide!!.width)
            assertEquals(1, zeroSide.height)
        } finally {
            png.delete()
            badMp4.delete()
        }
    }

    @Test
    fun sourceKeysChangeWhenWallpaperOrSurfaceChanges() {
        val app = RuntimeEnvironment.getApplication()
        val file = File(app.cacheDir, "auto_paper_key_${System.nanoTime()}.png")
        try {
            file.writeBytes(byteArrayOf(1, 2, 3))
            val s1 = AutoPaperSource.ImageFile(file, "image")
            val k1 = s1.key
            assertTrue(k1.startsWith("image|"))
            file.writeBytes(byteArrayOf(1, 2, 3, 4))
            val k2 = AutoPaperSource.ImageFile(file, "image").key
            assertNotEquals("图片文件变化（长度不同）key 必须变化以刷新缓存", k1, k2)
            file.setLastModified(file.lastModified() + 5000)
            val k3 = AutoPaperSource.ImageFile(file, "image").key
            assertNotEquals("图片文件 mtime 变化 key 必须变化", k2, k3)

            val solidA = AutoPaperSource.SolidColor(Color.BLACK)
            val solidB = AutoPaperSource.SolidColor(Color.WHITE)
            assertNotEquals(solidA.key, solidB.key)
            assertEquals(solidA.key, AutoPaperSource.SolidColor(Color.BLACK).key)

            val bmp = solidBitmap(Color.RED)
            val b1 = AutoPaperSource.BitmapRef("surface-a", bmp)
            val b2 = AutoPaperSource.BitmapRef("surface-b", bmp)
            assertNotEquals(b1.key, b2.key)
            assertNull(AutoPaperSampler.sample(AutoPaperSource.ImageFile(File(app.cacheDir, "nope_${System.nanoTime()}.png"), "image")))
            bmp.recycle()
        } finally {
            file.delete()
        }
    }

    @Test
    fun sampleDispatchesSolidBitmapWallBitmapDrawableAndGradient() {
        val app = RuntimeEnvironment.getApplication()
        val black = AutoPaperSampler.sample(AutoPaperSource.SolidColor(Color.BLACK))!!
        assertEquals(0f, black.luma[0], 0.001f)
        val white = AutoPaperSampler.sample(AutoPaperSource.SolidColor(Color.WHITE))!!
        assertEquals(1f, white.luma[0], 0.001f)

        // 静态位图 / paper.surface 图来源都走 BitmapRef
        val redBmp = solidBitmap(Color.RED, 24, 12)
        val redLuma = AutoPaperSampler.sample(AutoPaperSource.BitmapRef("ui_paper|red", redBmp))!!
        assertTrue(redLuma.width <= 64 && redLuma.width > redLuma.height)
        assertTrue(redLuma.sampleAt(0.5f, 0.5f) > 0.15f)

        // WallDrawable（壁纸常见包装）
        val wallBmp = solidBitmap(Color.BLACK, 16, 16)
        val wallLuma = AutoPaperSampler.sample(AutoPaperSource.DrawableRef("wall", WallDrawable(wallBmp)))!!
        assertEquals(0f, wallLuma.sampleAt(0.5f, 0.5f), 0.001f)

        // BitmapDrawable 与 GradientDrawable（内置纯色预设）
        val bd = BitmapDrawable(app.resources, solidBitmap(Color.WHITE, 8, 8))
        val bdLuma = AutoPaperSampler.lumaFromDrawable(bd, maxSide = 16)!!
        assertTrue(bdLuma.sampleAt(0.5f, 0.5f) > 0.9f)
        // 通用 Drawable 路径：ColorDrawable 通过 Canvas 渲染成纯白
        val cd = ColorDrawable(Color.WHITE)
        val cdLuma = AutoPaperSampler.lumaFromDrawable(cd, maxSide = 16)
        assertNotNull(cdLuma)
        assertTrue(cdLuma!!.sampleAt(0.5f, 0.5f) > 0.9f)
        // GradientDrawable（内置预设）在 Robolectric LEGACY 下只保证不崩溃/返回有效亮度图；
        // 真机 Canvas 会按填充色绘制。
        val gd = GradientDrawable().apply { setColor(Color.WHITE) }
        val gdLuma = AutoPaperSampler.lumaFromDrawable(gd, maxSide = 16)
        assertNotNull(gdLuma)
        assertTrue(gdLuma!!.luma.all { it.isFinite() })

        // maxSide <= 0 对 drawable 也不崩溃
        val tiny = AutoPaperSampler.lumaFromDrawable(cd, maxSide = 0)!!
        assertEquals(1, tiny.width)
        assertEquals(1, tiny.height)

        // BitmapDrawable 无 bitmap → null
        val emptyBd = BitmapDrawable(app.resources, null as Bitmap?)
        assertNull(AutoPaperSampler.lumaFromDrawable(emptyBd, 16))
        redBmp.recycle()
        wallBmp.recycle()
    }
}

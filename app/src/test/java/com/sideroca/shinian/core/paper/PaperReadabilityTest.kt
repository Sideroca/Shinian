package com.sideroca.shinian.core.paper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 自动可读性纸底纯 JVM 算法测试：亮度/对比度、是否启用/纸底色/高度、采样与逐段决定。 */
class PaperReadabilityTest {

    private fun uniformLuma(v: Float, w: Int = 4, h: Int = 4): PaperLumaImage =
        PaperLumaImage(w, h, FloatArray(w * h) { v })

    @Test
    fun wcagLuminanceAndContrastBasics() {
        assertEquals(0f, PaperReadability.relativeLuminance(0xFF000000.toInt()), 0.001f)
        assertEquals(1f, PaperReadability.relativeLuminance(0xFFFFFFFF.toInt()), 0.001f)
        assertEquals(21f, PaperReadability.contrastRatio(0f, 1f), 0.01f)
        assertEquals(1f, PaperReadability.contrastRatio(0.5f, 0.5f), 0.001f)
        val img = PaperReadability.lumaImageFromPixels(2, 1, intArrayOf(0xFF000000.toInt(), 0xFFFFFFFF.toInt()))
        assertEquals(0f, img.luma[0], 0.001f)
        assertEquals(1f, img.luma[1], 0.001f)
    }

    @Test
    fun analyzeEnablesBackdropOnlyWhenContrastIsInsufficient() {
        val black = 0xFF000000.toInt()
        val white = 0xFFFFFFFF.toInt()
        val lightPaper = 0xFFF4F6F9.toInt()
        // 深字 + 深壁纸：对比度不足 → 启用，纸底用浅纸色（不是写死的黄）
        val darkWall = uniformLuma(0.02f)
        val p1 = PaperReadability.analyze(
            wallpaper = darkWall, basePaperColor = lightPaper, textColor = black,
            veilHeightPct = 42, strengthPct = 80, threshold = 4.5f, userEnabled = true
        )
        assertTrue(p1.needsBackdrop)
        assertTrue(p1.enabled)
        assertEquals(42, p1.heightPct)
        assertEquals(0.8f, p1.strength, 0.001f)
        assertTrue(PaperReadability.contrastRatio(PaperReadability.relativeLuminance(p1.color), PaperReadability.relativeLuminance(black)) >= 4.5f)

        // 深字 + 亮壁纸：对比度充足 → 即使打开开关也不启用
        val p2 = PaperReadability.analyze(
            wallpaper = uniformLuma(0.85f), basePaperColor = lightPaper, textColor = black,
            userEnabled = true
        )
        assertFalse(p2.needsBackdrop)
        assertFalse(p2.enabled)

        // 用户默认关（旧笔记）→ 不启用
        val p3 = PaperReadability.analyze(
            wallpaper = darkWall, basePaperColor = lightPaper, textColor = black,
            userEnabled = false
        )
        assertFalse(p3.enabled)
        assertFalse(p3.needsBackdrop)
    }

    @Test
    fun analyzeHandlesDarkThemeAndCustomVeilColor() {
        val darkThemePaper = 0xFF171716.toInt()
        val lightText = 0xFFF2EFE8.toInt()
        // 浅色文字 + 亮壁纸：对比度不足；深色主题纸底保持深色（对比度校正不把它拉白）
        val p = PaperReadability.analyze(
            wallpaper = uniformLuma(0.95f), basePaperColor = darkThemePaper, textColor = lightText,
            veilHeightPct = 30, strengthPct = 70, threshold = 4.5f, userEnabled = true
        )
        assertTrue(p.enabled)
        assertTrue(PaperReadability.contrastRatio(
            PaperReadability.relativeLuminance(p.color), PaperReadability.relativeLuminance(lightText)
        ) >= 4.5f)
        assertTrue(PaperReadability.relativeLuminance(p.color) < 0.25f)

        // 自定义纸底色优先于主题纸色
        val custom = 0xFFE8EEF5.toInt()
        val pc = PaperReadability.analyze(
            wallpaper = uniformLuma(0.02f), basePaperColor = 0xFFFF0000.toInt(), textColor = 0xFF000000.toInt(),
            customVeilColor = custom, userEnabled = true
        )
        assertEquals(custom, pc.color)

        // 纸底色和字色太接近时会被校正到足够对比度（白色纸底 + 白字 → 向黑调整）
        val adjusted = PaperReadability.ensurePaperColorContrast(
            0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt(), 4.5f
        )
        assertTrue(PaperReadability.contrastRatio(
            PaperReadability.relativeLuminance(adjusted), PaperReadability.relativeLuminance(0xFFFFFFFF.toInt())
        ) >= 4.5f)
        assertTrue(PaperReadability.relativeLuminance(adjusted) < 0.2f)
    }

    @Test
    fun scrimBlendAffectsContrastAndBackdropDecision() {
        val blackText = 0xFF000000.toInt()
        val basePaper = 0xFFF4F6F9.toInt()
        val darkWall = uniformLuma(0.0f)
        // 0% 遮罩：深壁纸 vs 深字 → 需要纸底
        val a = PaperReadability.analyze(darkWall, basePaper, blackText, userEnabled = true, scrimPct = 0)
        assertTrue(a.enabled)
        // 100% 遮罩且遮罩色=纸色（亮）→ 实际背景变亮，对比度充足 → 不需要纸底
        val b = PaperReadability.analyze(
            darkWall, basePaper, blackText, userEnabled = true, scrimPct = 100, scrimColor = basePaper
        )
        assertFalse(b.needsBackdrop)
        assertFalse(b.enabled)
        assertTrue(b.worstContrast > a.worstContrast)
    }

    @Test
    fun sampleAndRegionDecisionMatchesWallpaperContrast() {
        val img = uniformLuma(0.02f)
        val samples = PaperReadability.sampleNormalizedRect(img, 0.1f, 0.1f, 0.9f, 0.9f)
        assertEquals(15, samples.size)
        assertTrue(samples.all { kotlin.math.abs(it - 0.02f) < 0.001f })

        // 深字 + 深壁纸 → 需要纸底，alpha > 0；强度减半 → effect/alpha 减小
        val d1 = PaperReadability.decideRegion(
            samples, intArrayOf(0xFF000000.toInt()), scrimPct = 0, scrimColor = 0xFFF4F6F9.toInt(),
            threshold = 4.5f, strength = 0.8f, color = 0xFFF4F6F9.toInt(), heightPct = 35
        )
        assertTrue(d1.effect > 0f)
        assertTrue(d1.alpha > 0)
        assertEquals(35, d1.heightPct)
        val d2 = PaperReadability.decideRegion(
            samples, intArrayOf(0xFF000000.toInt()), scrimPct = 0, scrimColor = 0xFFF4F6F9.toInt(),
            threshold = 4.5f, strength = 0.4f, color = 0xFFF4F6F9.toInt(), heightPct = 35
        )
        assertTrue(d2.alpha < d1.alpha)

        // 亮壁纸 + 深字 → 对比足够 → alpha = 0
        val bright = PaperReadability.sampleNormalizedRect(uniformLuma(0.9f), 0f, 0f, 1f, 1f)
        val d3 = PaperReadability.decideRegion(
            bright, intArrayOf(0xFF000000.toInt()), scrimPct = 0, scrimColor = 0xFFF4F6F9.toInt(),
            threshold = 4.5f, strength = 0.8f, color = 0xFFF4F6F9.toInt(), heightPct = 35
        )
        assertEquals(0f, d3.effect, 0.001f)
        assertEquals(0, d3.alpha)
    }

    @Test
    fun viewportMappingUsesCenterCropAndRootOffset() {
        // 200x100 的壁纸铺满 100x100 视口：scale=1，横向左右各裁 50（offX=-50）
        val img = PaperLumaImage(200, 100, FloatArray(200 * 100) { 0.5f })
        val profile = PaperAutoProfile(
            enabled = true, color = 0xFFFFFFFF.toInt(), heightPct = 35, strength = 0.7f,
            threshold = 4.5f, averageLuminance = 0.5f, worstContrast = 1f, needsBackdrop = true
        )
        val spec = PaperAutoRenderSpec(
            luma = img, profile = profile, scrimPct = 0, scrimColor = 0xFFFFFFFF.toInt(),
            rootWidth = 100f, rootHeight = 100f,
            editorLeftInRoot = 0f, editorTopInRoot = 20f, paddingLeft = 10f, paddingTop = 5f
        )
        val norm = PaperReadability.viewportRectToNormalized(spec, 0f, 0f, 0f, 0f)
        assertNotNull(norm)
        // 页内(0,0) → root (10, 25) → 壁纸像素(10-(-50)=60, 25) → u=0.3, v=0.25
        assertEquals(0.3f, norm!![0], 0.01f)
        assertEquals(0.25f, norm[1], 0.01f)
        // 非法视口返回 null
        assertNull(PaperReadability.viewportRectToNormalized(spec.copy(rootWidth = 0f), 0f, 0f, 1f, 1f))
    }
}

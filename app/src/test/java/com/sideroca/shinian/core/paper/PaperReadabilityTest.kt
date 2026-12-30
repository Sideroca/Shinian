package com.sideroca.shinian.core.paper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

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

    @Test
    fun boundaryColorsAlphaAndThresholdInputsAreSafe() {
        // 纯黑/纯白边界
        assertEquals(21f, PaperReadability.contrastRatio(0f, 1f), 0.001f)
        assertEquals(1f, PaperReadability.contrastRatio(1f, 1f), 0.001f)
        // 非有限亮度不制造虚假高对比度；越界亮度夹到 0..1
        assertEquals(1f, PaperReadability.contrastRatio(Float.NaN, 0.5f), 0.001f)
        assertEquals(1f, PaperReadability.contrastRatio(0.5f, Float.POSITIVE_INFINITY), 0.001f)
        assertEquals(21f, PaperReadability.contrastRatio(2f, -1f), 0.001f)
        // alpha 不影响相对亮度；withAlpha 保留 RGB 并把 alpha 夹到 0..255
        assertEquals(1f, PaperReadability.relativeLuminance(0x80FFFFFF.toInt()), 0.001f)
        assertEquals(0f, PaperReadability.relativeLuminance(0x00000000), 0.001f)
        assertEquals(0x00123456, PaperReadability.withAlpha(0xFF123456.toInt(), -5))
        assertEquals(0xFF123456.toInt(), PaperReadability.withAlpha(0x00123456, 999))

        // ensurePaperColorContrast：黑/白各方向、NaN 阈值回退 4.5、阈值夹到 1..21
        assertEquals(0xFFFFFFFF.toInt(), PaperReadability.ensurePaperColorContrast(0xFFFFFFFF.toInt(), 0xFF000000.toInt(), 4.5f))
        assertEquals(0xFF000000.toInt(), PaperReadability.ensurePaperColorContrast(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 4.5f))
        val nanThreshold = PaperReadability.ensurePaperColorContrast(0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt(), Float.NaN)
        assertTrue(PaperReadability.contrastRatio(
            PaperReadability.relativeLuminance(nanThreshold), 1f
        ) >= 4.5f)
        val maxThreshold = PaperReadability.ensurePaperColorContrast(0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt(), 999f)
        assertTrue(PaperReadability.contrastRatio(PaperReadability.relativeLuminance(maxThreshold), 1f) >= 20.9f)
    }

    @Test
    fun analyzeClampsSettingsAndHandlesNonFiniteLuma() {
        val black = 0xFF000000.toInt()
        val lightPaper = 0xFFF4F6F9.toInt()
        // 强度 0 → 不启用；高度/强度/阈值越界被夹住
        val offStrength = PaperReadability.analyze(
            wallpaper = uniformLuma(0.02f), basePaperColor = lightPaper, textColor = black,
            veilHeightPct = -20, strengthPct = 0, threshold = Float.NaN, userEnabled = true
        )
        assertFalse(offStrength.enabled)
        assertEquals(0, offStrength.heightPct)
        assertEquals(0f, offStrength.strength, 0f)
        assertEquals(4.5f, offStrength.threshold, 0.001f)

        val maxSettings = PaperReadability.analyze(
            wallpaper = uniformLuma(0.02f), basePaperColor = lightPaper, textColor = black,
            veilHeightPct = 999, strengthPct = 500, threshold = 0f, userEnabled = true
        )
        // threshold=0 被夹到 1；深色壁纸(0.02)对黑字对比度约 1.4 > 1 → 不需要纸底
        assertEquals(100, maxSettings.heightPct)
        assertEquals(1f, maxSettings.strength, 0.001f)
        assertEquals(1f, maxSettings.threshold, 0.001f)
        assertFalse(maxSettings.enabled)
        val maxEnabled = PaperReadability.analyze(
            wallpaper = uniformLuma(0.02f), basePaperColor = lightPaper, textColor = black,
            veilHeightPct = 999, strengthPct = 500, threshold = 4.5f, userEnabled = true
        )
        assertTrue(maxEnabled.enabled)
        assertEquals(100, maxEnabled.heightPct)
        assertEquals(1f, maxEnabled.strength, 0.001f)

        // 高阈值（夹到 21）会让原本“够亮”的壁纸也需要纸底
        val brightWall = uniformLuma(0.55f)
        val normal = PaperReadability.analyze(brightWall, lightPaper, black, threshold = 4.5f, userEnabled = true)
        val strict = PaperReadability.analyze(brightWall, lightPaper, black, threshold = 999f, userEnabled = true)
        assertFalse(normal.enabled)
        assertTrue(strict.enabled)
        assertEquals(21f, strict.threshold, 0.001f)

        // 壁纸亮度图里混入 NaN/Inf：忽略非法值，仍用有效暗像素判断
        val messy = PaperLumaImage(3, 1, floatArrayOf(Float.NaN, 0.02f, Float.POSITIVE_INFINITY))
        val messyProfile = PaperReadability.analyze(messy, lightPaper, black, userEnabled = true)
        assertTrue(messyProfile.enabled)
        assertTrue(messyProfile.averageLuminance.isFinite())
        assertTrue(messyProfile.worstContrast.isFinite())
        // 全是非法值：安全返回关闭，不产生 NaN
        val allBad = PaperLumaImage(2, 1, floatArrayOf(Float.NaN, Float.NEGATIVE_INFINITY))
        val badProfile = PaperReadability.analyze(allBad, lightPaper, black, userEnabled = true)
        assertFalse(badProfile.enabled)
        assertFalse(badProfile.needsBackdrop)
        assertTrue(badProfile.averageLuminance.isFinite())
    }

    @Test
    fun decideRegionBoundariesAndMultipleTextColors() {
        val dark = floatArrayOf(0.02f, 0.02f, 0.02f)
        // 空输入/null 等价 → alpha 0，不崩溃
        val emptySamples = PaperReadability.decideRegion(
            FloatArray(0), intArrayOf(0xFF000000.toInt()), 0, 0xFFFFFFFF.toInt(), 4.5f, 0.8f, 0xFFF4F6F9.toInt(), 35
        )
        assertEquals(0, emptySamples.alpha)
        val emptyColors = PaperReadability.decideRegion(
            dark, IntArray(0), 0, 0xFFFFFFFF.toInt(), 4.5f, 0.8f, 0xFFF4F6F9.toInt(), 35
        )
        assertEquals(0, emptyColors.alpha)
        // strength NaN/0/负 → 0；height 越界夹到 0..100
        for (badStrength in listOf(Float.NaN, 0f, -1f)) {
            val d = PaperReadability.decideRegion(dark, intArrayOf(0xFF000000.toInt()), 0, 0xFFFFFFFF.toInt(), 4.5f, badStrength, 0xFFFFFFFF.toInt(), -5)
            assertEquals(0, d.alpha)
            assertEquals(0, d.heightPct)
        }
        val maxHeight = PaperReadability.decideRegion(
            dark, intArrayOf(0xFF000000.toInt()), 0, 0xFFFFFFFF.toInt(), 4.5f, 0.8f, 0xFFFFFFFF.toInt(), 999
        )
        assertEquals(100, maxHeight.heightPct)
        // 样本含 NaN/Inf 时用有限样本；全非法返回 0
        val mixed = PaperReadability.decideRegion(
            floatArrayOf(Float.NaN, 0.02f, Float.POSITIVE_INFINITY, 0.02f),
            intArrayOf(0xFF000000.toInt()), 0, 0xFFFFFFFF.toInt(), 4.5f, 0.8f, 0xFFFFFFFF.toInt(), 35
        )
        assertTrue(mixed.alpha > 0)
        val allBad = PaperReadability.decideRegion(
            floatArrayOf(Float.NaN, Float.NEGATIVE_INFINITY),
            intArrayOf(0xFF000000.toInt()), 0, 0xFFFFFFFF.toInt(), 4.5f, 0.8f, 0xFFFFFFFF.toInt(), 35
        )
        assertEquals(0, allBad.alpha)
        // NaN 阈值回退 4.5；多字色取需要纸底最强的一个
        val nanThreshold = PaperReadability.decideRegion(
            dark, intArrayOf(0xFF000000.toInt()), 0, 0xFFFFFFFF.toInt(), Float.NaN, 0.8f, 0xFFFFFFFF.toInt(), 35
        )
        val normalThreshold = PaperReadability.decideRegion(
            dark, intArrayOf(0xFF000000.toInt()), 0, 0xFFFFFFFF.toInt(), 4.5f, 0.8f, 0xFFFFFFFF.toInt(), 35
        )
        assertEquals(normalThreshold.alpha, nanThreshold.alpha)
        val multi = PaperReadability.decideRegion(
            dark.copyOf(), intArrayOf(0xFFFFFFFF.toInt(), 0xFF000000.toInt()), 0, 0xFFFFFFFF.toInt(), 4.5f, 0.8f, 0xFFFFFFFF.toInt(), 35
        )
        assertTrue(multi.alpha >= normalThreshold.alpha)
        assertTrue(multi.effect in 0f..1f && multi.alpha in 0..255)
    }

    @Test
    fun viewportMappingTallImageAndInvalidInputs() {
        // 竖图 100x200 铺满 100x100 视口：纵向上下各裁 50（offY=-50）
        val img = PaperLumaImage(100, 200, FloatArray(100 * 200) { 0.5f })
        val profile = PaperAutoProfile(
            enabled = true, color = 0xFFFFFFFF.toInt(), heightPct = 35, strength = 0.7f,
            threshold = 4.5f, averageLuminance = 0.5f, worstContrast = 1f, needsBackdrop = true
        )
        val spec = PaperAutoRenderSpec(
            luma = img, profile = profile, scrimPct = 0, scrimColor = 0xFFFFFFFF.toInt(),
            rootWidth = 100f, rootHeight = 100f,
            editorLeftInRoot = 0f, editorTopInRoot = 0f, paddingLeft = 0f, paddingTop = 0f
        )
        val norm = PaperReadability.viewportRectToNormalized(spec, 0f, 0f, 10f, 10f)!!
        assertEquals(0f, norm[0], 0.001f)
        assertEquals(0.25f, norm[1], 0.001f) // (0+50)/200
        assertEquals(0.1f, norm[2], 0.001f)
        assertEquals(0.3f, norm[3], 0.001f) // (10+50)/200

        // 非法/非有限输入返回 null（视口、偏移、页内坐标）
        assertNull(PaperReadability.viewportRectToNormalized(spec.copy(rootWidth = -1f), 0f, 0f, 1f, 1f))
        assertNull(PaperReadability.viewportRectToNormalized(spec.copy(rootHeight = Float.NaN), 0f, 0f, 1f, 1f))
        assertNull(PaperReadability.viewportRectToNormalized(spec.copy(editorLeftInRoot = Float.POSITIVE_INFINITY), 0f, 0f, 1f, 1f))
        assertNull(PaperReadability.viewportRectToNormalized(spec, Float.NaN, 0f, 1f, 1f))
        assertNull(PaperReadability.viewportRectToNormalized(spec, 0f, Float.NEGATIVE_INFINITY, 1f, 1f))
        // PaperLumaImage.sampleAt 越界/NaN 坐标不崩溃
        assertTrue(PaperReadability.lumaImageFromPixels(1, 1, intArrayOf(0xFFFFFFFF.toInt())).sampleAt(Float.NaN, 9f).isFinite())
    }

    @Test
    fun deterministicFuzzKeepsRangesAndNeverCrashes() {
        fun fuzzFloat(rnd: Random): Float = when (rnd.nextInt(8)) {
            0 -> Float.NaN
            1 -> Float.POSITIVE_INFINITY
            2 -> Float.NEGATIVE_INFINITY
            3 -> rnd.nextFloat() * 3f - 1f
            else -> rnd.nextFloat()
        }
        for (seed in 1..20) {
            val rnd = Random(seed * 7919)
            for (step in 0 until 40) {
                val w = 1 + rnd.nextInt(8)
                val h = 1 + rnd.nextInt(8)
                val luma = PaperLumaImage(w, h, FloatArray(w * h) { fuzzFloat(rnd) })
                val colors = IntArray(1 + rnd.nextInt(3)) { rnd.nextInt() }
                val threshold = if (rnd.nextInt(8) == 0) fuzzFloat(rnd) else rnd.nextFloat() * 30f - 5f
                val strength = if (rnd.nextInt(8) == 0) fuzzFloat(rnd) else rnd.nextFloat() * 2f - 0.5f
                val height = rnd.nextInt(-100, 300)
                try {
                    val profile = PaperReadability.analyze(
                        wallpaper = luma,
                        basePaperColor = rnd.nextInt(),
                        textColor = rnd.nextInt(),
                        customVeilColor = if (rnd.nextBoolean()) 0 else rnd.nextInt(),
                        veilHeightPct = height,
                        strengthPct = rnd.nextInt(500),
                        threshold = threshold,
                        scrimPct = rnd.nextInt(-50, 150),
                        scrimColor = rnd.nextInt(),
                        userEnabled = rnd.nextBoolean()
                    )
                    assertTrue("seed=$seed step=$step threshold 夹取", profile.threshold in 1f..21f)
                    assertTrue("seed=$seed step=$step strength 夹取", profile.strength in 0f..1f)
                    assertTrue("seed=$seed step=$step height 夹取", profile.heightPct in 0..100)
                    assertFalse("seed=$seed step=$step enabled 必须依赖 needs 且强度>0",
                        profile.enabled && (!profile.needsBackdrop || profile.strength <= 0f))
                    if (!profile.enabled) {
                        assertTrue("seed=$seed step=$step 关闭时统计不能是 NaN", profile.averageLuminance.isFinite())
                    }
                    if (profile.worstContrast.isFinite()) {
                        assertTrue("seed=$seed step=$step worstContrast>=1", profile.worstContrast >= 1f - 1e-3f)
                    }
                    val samples = FloatArray(1 + rnd.nextInt(18)) { fuzzFloat(rnd) }
                    val dec = PaperReadability.decideRegion(
                        samples = samples,
                        textColors = colors,
                        scrimPct = rnd.nextInt(-50, 150),
                        scrimColor = rnd.nextInt(),
                        threshold = threshold,
                        strength = strength,
                        color = rnd.nextInt(),
                        heightPct = height
                    )
                    assertTrue("seed=$seed step=$step effect 有限", dec.effect.isFinite() && dec.effect in 0f..1f)
                    assertTrue("seed=$seed step=$step alpha 0..255", dec.alpha in 0..255)
                    assertTrue("seed=$seed step=$step height 0..100", dec.heightPct in 0..100)
                    val adjusted = PaperReadability.ensurePaperColorContrast(rnd.nextInt(), rnd.nextInt(), threshold)
                    assertTrue("seed=$seed step=$step color 应不透明", (adjusted ushr 24) and 0xFF != 0)
                    val spec = PaperAutoRenderSpec(
                        luma = luma, profile = profile, scrimPct = rnd.nextInt(-20, 120),
                        scrimColor = rnd.nextInt(),
                        rootWidth = if (rnd.nextInt(6) == 0) fuzzFloat(rnd) else rnd.nextFloat() * 500f,
                        rootHeight = if (rnd.nextInt(6) == 0) fuzzFloat(rnd) else rnd.nextFloat() * 500f,
                        editorLeftInRoot = if (rnd.nextInt(6) == 0) fuzzFloat(rnd) else rnd.nextFloat() * 100f,
                        editorTopInRoot = if (rnd.nextInt(6) == 0) fuzzFloat(rnd) else rnd.nextFloat() * 100f,
                        paddingLeft = if (rnd.nextInt(6) == 0) fuzzFloat(rnd) else rnd.nextFloat() * 50f,
                        paddingTop = if (rnd.nextInt(6) == 0) fuzzFloat(rnd) else rnd.nextFloat() * 50f
                    )
                    val norm = PaperReadability.viewportRectToNormalized(
                        spec,
                        if (rnd.nextInt(6) == 0) fuzzFloat(rnd) else rnd.nextFloat() * 300f - 50f,
                        if (rnd.nextInt(6) == 0) fuzzFloat(rnd) else rnd.nextFloat() * 300f - 50f,
                        if (rnd.nextInt(6) == 0) fuzzFloat(rnd) else rnd.nextFloat() * 300f,
                        if (rnd.nextInt(6) == 0) fuzzFloat(rnd) else rnd.nextFloat() * 300f
                    )
                    if (norm != null) assertTrue("seed=$seed step=$step 映射结果有限", norm.all { it.isFinite() })
                } catch (t: Throwable) {
                    throw AssertionError("seed=$seed step=$step 失败", t)
                }
            }
        }
    }
}

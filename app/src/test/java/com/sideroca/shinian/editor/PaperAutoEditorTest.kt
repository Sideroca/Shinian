package com.sideroca.shinian.editor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import com.sideroca.shinian.Settings
import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.StreamAnchor
import com.sideroca.shinian.core.model.StreamId
import com.sideroca.shinian.core.model.TextBlock
import com.sideroca.shinian.core.model.TextSpan
import com.sideroca.shinian.core.model.TextStream
import com.sideroca.shinian.core.model.TextStyle
import com.sideroca.shinian.core.paper.PaperAutoContext
import com.sideroca.shinian.core.paper.PaperAutoProfile
import com.sideroca.shinian.core.paper.PaperLumaImage
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Flow 编辑器接入自动纸底：开关/强度、手动优先、默认关、深色主题、缓存切换与不挡字。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PaperAutoEditorTest {
    private lateinit var app: Context
    private val createdBitmaps = ArrayList<Bitmap>()
    private var oldStrength = 70

    private data class RoundCall(val rect: RectF, val color: Int)

    /** View 级渲染记录画布：记录纸底 drawRoundRect 和文字 drawText 的顺序/颜色（Robolectric LEGACY 下稳定）。 */
    private class RecordingCanvas(bmp: Bitmap) : Canvas(bmp) {
        val rounds = ArrayList<RoundCall>()
        val textColors = ArrayList<Int>()
        val ops = ArrayList<String>()

        fun reset() {
            rounds.clear(); textColors.clear(); ops.clear()
        }

        override fun drawRoundRect(rect: RectF, rx: Float, ry: Float, paint: Paint) {
            rounds.add(RoundCall(RectF(rect), paint.color))
            ops.add("round")
            super.drawRoundRect(rect, rx, ry, paint)
        }

        override fun drawRoundRect(left: Float, top: Float, right: Float, bottom: Float, rx: Float, ry: Float, paint: Paint) {
            rounds.add(RoundCall(RectF(left, top, right, bottom), paint.color))
            ops.add("round")
            super.drawRoundRect(left, top, right, bottom, rx, ry, paint)
        }

        override fun drawText(text: String, x: Float, y: Float, paint: Paint) {
            textColors.add(paint.color)
            ops.add("text")
            super.drawText(text, x, y, paint)
        }

        override fun drawText(text: String, start: Int, end: Int, x: Float, y: Float, paint: Paint) {
            drawText(text.substring(start, end), x, y, paint)
        }

        override fun drawText(text: CharSequence, start: Int, end: Int, x: Float, y: Float, paint: Paint) {
            drawText(text.subSequence(start, end).toString(), x, y, paint)
        }
    }

    @Before
    fun setUp() {
        app = RuntimeEnvironment.getApplication()
        Settings.init(app)
        oldStrength = Settings.paperVeilStrength()
        clearTestPrefs()
    }

    @After
    fun tearDown() {
        Settings.setPaperVeilStrength(oldStrength)
        clearTestPrefs()
        for (b in createdBitmaps) {
            try { b.recycle() } catch (_: Throwable) {}
        }
    }

    private fun clearTestPrefs() {
        app.getSharedPreferences("shinian", Context.MODE_PRIVATE).edit()
            .remove("note_paper_backdrop_99001")
            .remove("note_paper_backdrop_99002")
            .remove("note_paper_auto_strength_99001")
            .remove("note_paper_auto_strength_99002")
            .commit()
    }

    private fun article(text: String, spans: List<TextSpan> = emptyList()): Article {
        val b = BlockId("b")
        return Article(
            id = "paper-test",
            blocks = mapOf(b to TextBlock(b, text, spans)),
            logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(0f, 0f), listOf(b))),
            mediaPlacements = emptyMap()
        )
    }

    private fun autoContext(
        color: Int,
        strength: Float = 0.9f,
        lumaValue: Float = 0.02f,
        enabled: Boolean = true
    ): PaperAutoContext {
        val luma = PaperLumaImage(4, 4, FloatArray(16) { lumaValue })
        val profile = PaperAutoProfile(
            enabled = enabled,
            color = color,
            heightPct = 35,
            strength = strength,
            threshold = 4.5f,
            averageLuminance = lumaValue,
            worstContrast = 1f,
            needsBackdrop = enabled
        )
        return PaperAutoContext(luma, profile, scrimPct = 0, scrimColor = Color.WHITE)
    }

    private fun render(
        text: String,
        spans: List<TextSpan> = emptyList(),
        auto: PaperAutoContext? = null,
        textColor: Int = Color.TRANSPARENT
    ): Pair<ShinianEditorView, RecordingCanvas> {
        val v = ShinianEditorView(app)
        v.pictureCacheDisabled = true
        v.baseFontPx = 22f
        v.lineSpacingExtraPx = 0f
        v.textColor = textColor
        v.paperColor = Color.TRANSPARENT
        v.drawPaperBackground = false
        v.setArticle(article(text, spans))
        v.measure(
            View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        v.layout(0, 0, v.measuredWidth, v.measuredHeight)
        if (auto != null) v.applyAutoPaper(auto)
        val backing = Bitmap.createBitmap(v.width.coerceAtLeast(1), v.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        createdBitmaps.add(backing)
        val canvas = RecordingCanvas(backing)
        v.draw(canvas)
        return v to canvas
    }

    private fun roundsOf(canvas: RecordingCanvas, rgb: Int): List<RoundCall> =
        canvas.rounds.filter { r ->
            ((r.color ushr 24) and 0xFF) > 0 && (r.color and 0x00FFFFFF) == (rgb and 0x00FFFFFF)
        }

    @Test
    fun autoPaperDrawsOnlyWhenEnabledAndDoesNotChangeLayout() {
        val (vOff, offCanvas) = render("测试自动纸底", auto = null)
        assertTrue("默认关闭/未传上下文时不应画纸底", roundsOf(offCanvas, Color.BLUE).isEmpty())

        val (vOn, onCanvas) = render("测试自动纸底", auto = autoContext(Color.BLUE))
        val blue = roundsOf(onCanvas, Color.BLUE)
        assertTrue("启用且壁纸对比不足时应画自动纸底（羽化三层），实际=${blue.size}", blue.size >= 3)
        assertTrue("纸底矩形应有正宽高", blue.all { it.rect.width() > 0f && it.rect.height() > 0f })

        // 不改排版：同一文章/宽度下视觉行与行高一致，测量高度一致
        val cfg = com.sideroca.shinian.core.layout.StreamLayoutConfig(
            contentWidth = vOn.contentWidthForMedia(),
            baseFontPx = vOn.baseFontPx,
            lineSpacingMultiplier = vOn.lineSpacingMultiplier,
            lineSpacingExtra = vOn.lineSpacingExtraPx,
            textMediaGapPx = 3f * vOn.resources.displayMetrics.density,
            minTextWidth = vOn.baseFontPx * 0.7f,
            mediaVerticalPad = vOn.lineSpacingExtraPx
        )
        val measurer = AndroidTextMeasurer(android.text.TextPaint().apply { textSize = vOn.baseFontPx }, vOn.baseFontPx)
        val pOff = vOff.session!!.layout(cfg, measurer)
        val pOn = vOn.session!!.layout(cfg, measurer)
        assertEquals(
            pOff.streams.map { it.lines.map { l -> l.y to l.height } },
            pOn.streams.map { it.lines.map { l -> l.y to l.height } }
        )
        assertEquals("自动纸底不应改变 View 高度", vOff.measuredHeight, vOn.measuredHeight)
    }

    @Test
    fun strengthZeroDoesNotDrawAndStrengthAffectsBackdrop() {
        val (_, zeroCanvas) = render("强度测试", auto = autoContext(Color.BLUE, strength = 0f))
        assertTrue("强度 0 不画纸底", roundsOf(zeroCanvas, Color.BLUE).isEmpty())

        val (_, strongCanvas) = render("强度测试", auto = autoContext(Color.BLUE, strength = 1f))
        val strong = roundsOf(strongCanvas, Color.BLUE)
        assertTrue("强度拉满应画出纸底", strong.isNotEmpty())
        // 内层 alpha 应大于外层（三层羽化不是实心矩形）
        val alphas = strong.map { (it.color ushr 24) and 0xFF }
        assertTrue("应同时存在不同透明度的羽化层", alphas.toSet().size >= 2)

        // applyAutoPaper(null) 关闭后重绘不再画
        val (v, canvas) = render("强度测试", auto = autoContext(Color.BLUE, strength = 1f))
        assertTrue(roundsOf(canvas, Color.BLUE).isNotEmpty())
        v.applyAutoPaper(null)
        canvas.reset()
        v.draw(canvas)
        assertTrue("清空自动纸底上下文后应不再画", roundsOf(canvas, Color.BLUE).isEmpty())
    }

    @Test
    fun switchingAutoPaperContextReplacesBackdropColor() {
        val (v, canvas) = render("切换壁纸", auto = autoContext(Color.BLUE))
        assertTrue(roundsOf(canvas, Color.BLUE).isNotEmpty())
        // 模拟切换壁纸/纸色后刷新缓存上下文：换绿色上下文，不应残留蓝色
        v.applyAutoPaper(autoContext(Color.GREEN))
        canvas.reset()
        v.draw(canvas)
        assertTrue("旧壁纸纸底不应残留", roundsOf(canvas, Color.BLUE).isEmpty())
        assertTrue("新上下文应画出新纸底", roundsOf(canvas, Color.GREEN).isNotEmpty())
    }

    @Test
    fun manualPaperColorWinsAndAutoSkipsOnlyThatParagraph() {
        // 第一段手动绿纸底；第二段普通文本 → 自动纸底只画第二段
        val spans = listOf(TextSpan(0, 1, TextStyle(paperColor = Color.GREEN, paperHeightPct = 35)))
        val (_, canvas) = render("甲\n乙", spans, auto = autoContext(Color.BLUE))
        assertTrue("手动纸底仍应画出", roundsOf(canvas, Color.GREEN).isNotEmpty())
        assertTrue("无手动纸底的第二段应有自动纸底", roundsOf(canvas, Color.BLUE).isNotEmpty())
        // 整段都手动纸底 → 自动纸底完全跳过
        val spansAll = listOf(TextSpan(0, 3, TextStyle(paperColor = Color.GREEN, paperHeightPct = 35)))
        val (_, canvasAll) = render("甲乙丙", spansAll, auto = autoContext(Color.BLUE))
        assertTrue(roundsOf(canvasAll, Color.GREEN).isNotEmpty())
        assertTrue("手动纸底段应跳过自动纸底", roundsOf(canvasAll, Color.BLUE).isEmpty())
    }

    @Test
    fun paperAutoExcludeSkipsAutoBackdropButOtherParagraphStillGetsIt() {
        val spans = listOf(TextSpan(0, 1, TextStyle(paperAutoExclude = true)))
        val (_, canvas) = render("甲\n乙", spans, auto = autoContext(Color.BLUE))
        assertTrue("未排除的第二段应有自动纸底", roundsOf(canvas, Color.BLUE).isNotEmpty())
        val spansAll = listOf(TextSpan(0, 3, TextStyle(paperAutoExclude = true)))
        val (_, canvasAll) = render("甲乙丙", spansAll, auto = autoContext(Color.BLUE))
        assertTrue("paperAutoExclude 整段不画自动纸底", roundsOf(canvasAll, Color.BLUE).isEmpty())
    }

    @Test
    fun darkThemePaperColorDrawsWithLightText() {
        // 深色主题：亮壁纸 + 浅字，纸底颜色为深色，仍应画在透明画布上
        val (_, canvas) = render(
            "深色主题",
            auto = autoContext(0xFF102030.toInt(), lumaValue = 0.95f),
            textColor = Color.WHITE
        )
        assertTrue("深色主题应画深色纸底", roundsOf(canvas, 0xFF102030.toInt()).isNotEmpty())
    }

    @Test
    fun settingsToggleAndStrengthArePerNoteWithSafeDefaults() {
        Settings.setPaperVeilStrength(64)
        assertEquals("默认关闭（旧笔记不变）", false, Settings.notePaperBackdrop(99001))
        assertEquals("未单独设置时强度跟随全局", 64, Settings.notePaperAutoStrength(99001))
        Settings.setNotePaperBackdrop(99001, true)
        assertEquals(true, Settings.notePaperBackdrop(99001))
        assertEquals("另一篇笔记不受影响", false, Settings.notePaperBackdrop(99002))
        Settings.setNotePaperAutoStrength(99001, 85)
        assertEquals(85, Settings.notePaperAutoStrength(99001))
        assertEquals(64, Settings.notePaperAutoStrength(99002))
        Settings.setNotePaperAutoStrength(99001, -5)
        assertEquals(0, Settings.notePaperAutoStrength(99001))
        Settings.setNotePaperAutoStrength(99001, 999)
        assertEquals(100, Settings.notePaperAutoStrength(99001))
        assertFalse(Settings.notePaperBackdrop(99002))
    }

    @Test
    fun autoBackdropIsDrawnBelowOpaqueText() {
        // 文本不透明红色；自动纸底蓝色先画，文字后画 → 操作顺序里纸底在所有文字之前
        val (_, canvas) = render("A", auto = autoContext(Color.BLUE), textColor = Color.RED)
        val blue = roundsOf(canvas, Color.BLUE)
        assertTrue("应有自动纸底，实际=${blue.size}", blue.isNotEmpty())
        assertTrue("应画出文字", canvas.textColors.isNotEmpty())
        val firstText = canvas.ops.indexOf("text")
        val lastRound = canvas.ops.lastIndexOf("round")
        assertTrue("纸底必须先于文字绘制（不挡字），ops=${canvas.ops}", lastRound >= 0 && firstText > lastRound)
    }

    @Test
    fun longTextRendersBackdropWithoutCrash() {
        val text = "长文本自动纸底测试".repeat(80)
        val (_, canvas) = render(text, auto = autoContext(Color.BLUE))
        assertTrue("长文本应画出文字", canvas.textColors.isNotEmpty())
        assertTrue("长文本应画出自动纸底", roundsOf(canvas, Color.BLUE).isNotEmpty())
    }

    @Test
    fun rapidAutoPaperToggleAndRedrawIsStable() {
        val (v, canvas) = render("快速切换", auto = autoContext(Color.BLUE))
        for (i in 0 until 12) {
            val ctx = when (i % 3) {
                0 -> null
                1 -> autoContext(Color.BLUE, strength = if (i % 2 == 0) 0.9f else 0.2f)
                else -> autoContext(Color.GREEN, strength = 0.8f)
            }
            v.applyAutoPaper(ctx)
            canvas.reset()
            v.draw(canvas)
            when (i % 3) {
                0 -> {
                    assertTrue("轮次 $i 关闭时不应有纸底", canvas.rounds.none { r ->
                        ((r.color ushr 24) and 0xFF) > 0
                    })
                }
                1 -> assertTrue("轮次 $i 蓝色纸底", roundsOf(canvas, Color.BLUE).isNotEmpty())
                else -> assertTrue("轮次 $i 绿色纸底", roundsOf(canvas, Color.GREEN).isNotEmpty())
            }
        }
    }
}

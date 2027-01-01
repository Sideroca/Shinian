package com.sideroca.shinian.editor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import com.sideroca.shinian.Settings
import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.InlineObject
import com.sideroca.shinian.core.model.StreamAnchor
import com.sideroca.shinian.core.model.StreamId
import com.sideroca.shinian.core.model.TextBlock
import com.sideroca.shinian.core.model.TextSpan
import com.sideroca.shinian.core.model.TextStream
import com.sideroca.shinian.core.model.TextStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * 用户可见渲染契约（Robolectric 记录 Canvas 绘制指令）：
 * 删除线颜色/位置/粗细、阴影浓度、引用竖条、分割线 5 线型、折叠底色浓度、下划线样式都由
 * ShinianEditorView.theme() 读取 Settings 后真正进入绘制调用。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EditorPageRendererStyleTest {

    private lateinit var ctx: Context

    private data class LineRec(
        val x1: Float, val y1: Float, val x2: Float, val y2: Float,
        val color: Int, val strokeWidth: Float
    )
    private data class RectRec(val l: Float, val t: Float, val r: Float, val b: Float, val color: Int)
    private data class RoundRec(val l: Float, val t: Float, val r: Float, val b: Float, val color: Int)
    private data class CircleRec(val cx: Float, val cy: Float, val radius: Float, val color: Int)
    private data class PathRec(val color: Int)
    private data class TextRec(
        val text: String, val x: Float, val y: Float, val color: Int, val textSize: Float,
        val shadowRadius: Float, val shadowDx: Float, val shadowDy: Float, val shadowColor: Int
    )

    private class RecordingCanvas : Canvas(Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)) {
        val lines = ArrayList<LineRec>()
        val rects = ArrayList<RectRec>()
        val rounds = ArrayList<RoundRec>()
        val circles = ArrayList<CircleRec>()
        val paths = ArrayList<PathRec>()
        val texts = ArrayList<TextRec>()

        override fun drawLine(startX: Float, startY: Float, stopX: Float, stopY: Float, paint: Paint) {
            lines.add(LineRec(startX, startY, stopX, stopY, paint.color, paint.strokeWidth))
        }

        override fun drawRect(left: Float, top: Float, right: Float, bottom: Float, paint: Paint) {
            rects.add(RectRec(left, top, right, bottom, paint.color))
        }

        override fun drawRect(rect: RectF, paint: Paint) {
            rects.add(RectRec(rect.left, rect.top, rect.right, rect.bottom, paint.color))
        }

        override fun drawRoundRect(rect: RectF, rx: Float, ry: Float, paint: Paint) {
            rounds.add(RoundRec(rect.left, rect.top, rect.right, rect.bottom, paint.color))
        }

        override fun drawCircle(cx: Float, cy: Float, radius: Float, paint: Paint) {
            circles.add(CircleRec(cx, cy, radius, paint.color))
        }

        override fun drawPath(path: Path, paint: Paint) {
            paths.add(PathRec(paint.color))
        }

        override fun drawText(text: String, x: Float, y: Float, paint: Paint) {
            val sp = org.robolectric.Shadows.shadowOf(paint)
            texts.add(TextRec(
                text, x, y, paint.color, paint.textSize,
                sp.shadowRadius, sp.shadowDx, sp.shadowDy, sp.shadowColor
            ))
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
        ctx = RuntimeEnvironment.getApplication()
        ctx.getSharedPreferences("shinian", Context.MODE_PRIVATE).edit().clear().commit()
        Settings.init(ctx as android.app.Application)
    }

    private fun textArticle(text: String, style: TextStyle? = null, objects: List<InlineObject> = emptyList()): Article {
        val b = BlockId("b")
        val block = TextBlock(
            b, text,
            spans = if (style != null) listOf(TextSpan(0, text.length, style)) else emptyList(),
            objects = objects
        )
        return Article(
            id = "a",
            blocks = mapOf(b to block),
            logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(10f, 10f), listOf(b))),
            mediaPlacements = emptyMap()
        )
    }

    private fun record(article: Article, viewWidth: Int = 320): RecordingCanvas {
        val v = ShinianEditorView(ctx)
        v.pictureCacheDisabled = true
        v.drawPaperBackground = false
        v.paperColor = Color.TRANSPARENT
        v.textColor = Color.BLACK
        v.accentColor = Color.RED
        v.setArticle(article)
        v.measure(
            View.MeasureSpec.makeMeasureSpec(viewWidth, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        v.layout(0, 0, v.measuredWidth, v.measuredHeight)
        // 第二次 measure/layout：让首屏测量时宽为 0 的 page 缓存按真实宽度重排
        v.measure(
            View.MeasureSpec.makeMeasureSpec(viewWidth, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        v.layout(0, 0, v.measuredWidth, v.measuredHeight)
        val canvas = RecordingCanvas()
        v.draw(canvas)
        return canvas
    }

    private fun isRed(c: Int): Boolean = Color.alpha(c) > 0 && Color.red(c) > 140 && Color.green(c) < 110 && Color.blue(c) < 110
    private fun isBlue(c: Int): Boolean = Color.alpha(c) > 0 && Color.blue(c) > 140 && Color.red(c) < 110 && Color.green(c) < 110
    private fun isGreen(c: Int): Boolean = Color.alpha(c) > 0 && Color.green(c) > 120 && Color.red(c) < 110 && Color.blue(c) < 110

    @Test
    fun strikeColorPositionAndWidthChangeRenderedDrawCalls() {
        Settings.setStrikeWidthDp(3f)
        Settings.setStrikePosPct(0)
        Settings.setStrikeColor(Color.RED)
        val red = record(textArticle("口口", TextStyle(strike = true)))
        val redLines = red.lines.filter { isRed(it.color) }
        assertTrue("应画出红色删除线，实际 lines=${red.lines.size}", redLines.isNotEmpty())
        assertEquals(3f * ctx.resources.displayMetrics.density, redLines.first().strokeWidth, 0.05f)

        Settings.setStrikeColor(Color.BLUE)
        val blue = record(textArticle("口口", TextStyle(strike = true)))
        assertTrue("蓝色删除线应画出", blue.lines.any { isBlue(it.color) })
        assertTrue("换色后不应残留旧红色删除线", blue.lines.none { isRed(it.color) })

        Settings.setStrikeColor(Color.RED)
        Settings.setStrikePosPct(-30)
        val up = record(textArticle("口口", TextStyle(strike = true))).lines.filter { isRed(it.color) }.first()
        Settings.setStrikePosPct(30)
        val down = record(textArticle("口口", TextStyle(strike = true))).lines.filter { isRed(it.color) }.first()
        assertTrue("删除线下移后 y 应变大：up=${up.y1} down=${down.y1}", down.y1 > up.y1 + 1f)

        Settings.setStrikePosPct(0)
        Settings.setStrikeWidthDp(0.5f)
        val thin = record(textArticle("口口", TextStyle(strike = true))).lines.filter { isRed(it.color) }.first()
        Settings.setStrikeWidthDp(4f)
        val thick = record(textArticle("口口", TextStyle(strike = true))).lines.filter { isRed(it.color) }.first()
        assertTrue("粗细应影响 strokeWidth：thin=${thin.strokeWidth} thick=${thick.strokeWidth}", thick.strokeWidth > thin.strokeWidth)
    }

    @Test
    fun shadowColorAndAlphaChangeRenderedTextPaint() {
        val oldRadius = Settings.shadowRadiusDp()
        val oldDx = Settings.shadowDxDp()
        val oldDy = Settings.shadowDyDp()
        val oldColor = Settings.shadowColor()
        val oldAlpha = Settings.shadowAlpha()
        try {
        Settings.setShadowRadiusDp(2f)
        Settings.setShadowDxDp(3f)
        Settings.setShadowDyDp(4f)
        Settings.setShadowColor(Color.GREEN)
        Settings.setShadowAlpha(100)
        val visible = record(textArticle("口", TextStyle(shadow = true)))
        val text = visible.texts.firstOrNull { it.text.isNotEmpty() }
        assertTrue("应画出文字", text != null)
        assertEquals(Color.GREEN, text!!.shadowColor)
        assertEquals(2f * ctx.resources.displayMetrics.density, text.shadowRadius, 0.05f)
        assertEquals(3f * ctx.resources.displayMetrics.density, text.shadowDx, 0.05f)
        assertEquals(4f * ctx.resources.displayMetrics.density, text.shadowDy, 0.05f)

        Settings.setShadowAlpha(0)
        val transparent = record(textArticle("口", TextStyle(shadow = true)))
        val t2 = transparent.texts.first { it.text.isNotEmpty() }
        assertEquals(0, Color.alpha(t2.shadowColor))
        // 关闭 shadow 的普通文字不带阴影
        val plain = record(textArticle("口", TextStyle(shadow = false)))
        assertEquals(0, Color.alpha(plain.texts.first { it.text.isNotEmpty() }.shadowColor))
        } finally {
            Settings.setShadowRadiusDp(oldRadius)
            Settings.setShadowDxDp(oldDx)
            Settings.setShadowDyDp(oldDy)
            Settings.setShadowColor(oldColor)
            Settings.setShadowAlpha(oldAlpha)
        }
    }

    @Test
    fun quoteBarConsumesWidthColorAndTextAlpha() {
        Settings.setQuoteBarWidthDp(4f)
        Settings.setQuoteGapDp(8f)
        Settings.setQuoteBarColor(Color.RED)
        Settings.setQuoteTextAlphaPct(100)
        val red = record(textArticle("引用", TextStyle(quoteIndent = 24f)))
        val redBars = red.rounds.filter { isRed(it.color) }
        assertTrue("引用竖条应画出，实际 rounds=${red.rounds.size}", redBars.isNotEmpty())
        val wideWidth = redBars.first().r - redBars.first().l
        assertEquals(4f * ctx.resources.displayMetrics.density, wideWidth, 0.05f)
        val fullText = red.texts.first { it.text.contains("引") || it.text.contains("用") }
        assertEquals(255, Color.alpha(fullText.color))

        Settings.setQuoteBarColor(Color.BLUE)
        val blue = record(textArticle("引用", TextStyle(quoteIndent = 24f)))
        assertTrue("引用竖条换色应生效", blue.rounds.any { isBlue(it.color) })
        assertTrue("换色后不应残留旧红色竖条", blue.rounds.none { isRed(it.color) })

        Settings.setQuoteBarColor(Color.RED)
        Settings.setQuoteBarWidthDp(1f)
        val narrow = record(textArticle("引用", TextStyle(quoteIndent = 24f))).rounds.filter { isRed(it.color) }.first()
        assertTrue("引用竖条宽度变化应生效", (narrow.r - narrow.l) < wideWidth)

        Settings.setQuoteBarColor(Color.TRANSPARENT)
        Settings.setQuoteTextAlphaPct(40)
        val dim = record(textArticle("引用", TextStyle(quoteIndent = 24f)))
        val dimText = dim.texts.first { it.text.contains("引") || it.text.contains("用") }
        assertEquals((255 * 40 / 100), Color.alpha(dimText.color))
    }

    @Test
    fun dividerFiveStylesRenderDifferentDrawOps() {
        fun styleRecords(style: Int): RecordingCanvas {
            val obj = InlineObject(
                BlockId("o"), 0, 1, width = 180f, ascent = -12f, descent = 12f,
                kind = "divider", payload = mapOf("style" to style.toString(), "stepPct" to "78")
            )
            return record(textArticle("\uE003", objects = listOf(obj)))
        }
        val r0 = styleRecords(0)
        val r1 = styleRecords(1)
        val r2 = styleRecords(2)
        val r3 = styleRecords(3)
        val r4 = styleRecords(4)
        assertTrue("细线应画出", r0.rounds.isNotEmpty() || r0.rects.isNotEmpty())
        val h0 = r0.rounds.firstOrNull()?.let { it.b - it.t } ?: (r0.rects.first().b - r0.rects.first().t)
        val h1 = r1.rounds.firstOrNull()?.let { it.b - it.t } ?: (r1.rects.first().b - r1.rects.first().t)
        assertTrue("粗线应比细线更厚：h0=$h0 h1=$h1", h1 > h0)
        assertEquals("双线应画两条线段", 2, r2.rects.size)
        assertTrue("虚线应拆成多段（>5）", r3.rects.size > 5)
        assertTrue("点线应画多个圆点（>5）", r4.circles.size > 5)
        // 五线型都应使用主题强调色（红）的半透明
        assertTrue(r0.rounds.all { isRed(it.color) })
        assertTrue(r2.rects.all { isRed(it.color) })
        assertTrue(r3.rects.all { isRed(it.color) })
        assertTrue(r4.circles.all { isRed(it.color) })
    }

    @Test
    fun foldChipAlphaPctChangesBackgroundPaint() {
        val obj = InlineObject(
            BlockId("o"), 0, 1, width = 120f, ascent = -12f, descent = 12f,
            kind = "fold", payload = mapOf("title" to "标题", "shape" to "pill")
        )
        Settings.setFoldChipAlphaPct(100)
        val full = record(textArticle("\uE003", objects = listOf(obj))).paths.first { isRed(it.color) }
        Settings.setFoldChipAlphaPct(30)
        val faint = record(textArticle("\uE003", objects = listOf(obj))).paths.first { isRed(it.color) }
        val aFull = Color.alpha(full.color)
        val aFaint = Color.alpha(faint.color)
        assertTrue("折叠底色浓度应降低 alpha：full=$aFull faint=$aFaint", aFaint < aFull)
        assertEquals(34, aFull)
    }

    @Test
    fun underlineStyleColorsAndRendersDrawCalls() {
        val style = TextStyle(
            underline = true,
            underlineColor = Color.RED,
            underlineOffsetEm = 0.2f,
            underlineWidthEm = 0.08f
        )
        val red = record(textArticle("口口", style))
        val lines = red.lines.filter { isRed(it.color) }
        assertTrue("红色下划线应画出", lines.isNotEmpty())
        val thick = lines.first().strokeWidth
        val thin = record(textArticle("口口", style.copy(underlineWidthEm = 0.02f)))
            .lines.filter { isRed(it.color) }.first().strokeWidth
        assertTrue("下划线粗细应影响 strokeWidth：thin=$thin thick=$thick", thick > thin)
    }
}

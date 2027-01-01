package com.sideroca.shinian.editor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import com.sideroca.shinian.Settings
import com.sideroca.shinian.core.edit.EditorPerfCounters
import com.sideroca.shinian.core.edit.EditorSession
import com.sideroca.shinian.core.flow.FlowRegion
import com.sideroca.shinian.core.flow.FlowRing
import com.sideroca.shinian.core.flow.FlowPoint
import com.sideroca.shinian.core.layout.LayoutMode
import com.sideroca.shinian.core.layout.StreamLayoutConfig
import com.sideroca.shinian.core.layout.TextMeasurer
import com.sideroca.shinian.core.layout.TextMetrics
import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.StreamAnchor
import com.sideroca.shinian.core.model.StreamId
import com.sideroca.shinian.core.model.TextBlock
import com.sideroca.shinian.core.model.TextSpan
import com.sideroca.shinian.core.model.TextStream
import com.sideroca.shinian.core.model.TextStyle
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * 长文性能确定性回归（不靠时间阈值）：测量缓存命中、样式二分复用、Picture 静态层缓存、
 * 光标闪烁辅助层独立刷新、页面高度未变不 requestLayout。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EditorPerformanceTest {
    private fun context(): Context = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() {
        Settings.init(context() as android.app.Application)
        EditorPerfCounters.reset()
        EditorPerfCounters.enabled = true
    }

    @After
    fun tearDown() {
        EditorPerfCounters.reset()
        EditorPerfCounters.enabled = false
    }

    private val fixedMeasurer = object : TextMeasurer {
        override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
        override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) =
            TextMetrics(fontSizePx * 0.6f, -fontSizePx, fontSizePx * 0.3f)
    }

    private fun singleBlockArticle(text: String, spans: List<TextSpan> = emptyList()): Article {
        val b = BlockId("b")
        return Article(
            id = "a",
            blocks = mapOf(b to TextBlock(b, text, spans)),
            logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(0f, 0f), listOf(b))),
            mediaPlacements = emptyMap()
        )
    }

    private fun measureAndLayout(v: ShinianEditorView, width: Int = 360) {
        // 与既有 UI 测试一致：首次 measure 时 View.width 还是 0，第二次按真实宽度重排并稳定高度
        repeat(2) {
            v.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            v.layout(0, 0, v.measuredWidth, v.measuredHeight)
        }
    }

    @Test
    fun longText5000WithManyStylesReusesMeasureCacheAcrossLayouts() {
        val text = "测试长文排版缓存性能，包含中文标点与数字12345。".repeat(260) // ~5000 chars
        val spans = ArrayList<TextSpan>()
        var i = 0
        while (i + 10 <= text.length) {
            spans.add(TextSpan(i, i + 10, TextStyle(color = if ((i / 10) % 2 == 0) 0xFFFF0000.toInt() else 0xFF0000FF.toInt())))
            i += 10
        }
        val article = singleBlockArticle(text, spans)
        val cfg = StreamLayoutConfig(
            contentWidth = 320f, baseFontPx = 15f, layoutMode = LayoutMode.POLYGON_V2, simpleFlow = true
        )
        val session = EditorSession(article)
        EditorPerfCounters.reset()
        session.layout(cfg, fixedMeasurer)
        val firstMisses = EditorPerfCounters.measureMisses
        val firstHits = EditorPerfCounters.measureHits
        assertTrue("首次排版应有真实测量 miss", firstMisses > 0)
        assertEquals(1L, EditorPerfCounters.layoutCalls)
        assertTrue("多色多样式不应溢出全局缓存", firstMisses <= 6000)

        EditorPerfCounters.reset()
        session.layout(cfg, fixedMeasurer)
        assertEquals(1L, EditorPerfCounters.layoutCalls)
        assertEquals("同一文档第二次排版应完全命中测量缓存", 0L, EditorPerfCounters.measureMisses)
        assertTrue("第二次排版应有大量命中（firstHits=$firstHits）", EditorPerfCounters.measureHits > 0)
    }

    @Test
    fun flowPage2000ReusesMeasureCacheAcrossLayouts() {
        val b = BlockId("b")
        val text = "竖排与横排手画区域排版缓存复用测试。".repeat(110) // ~2000 chars
        val region = FlowRegion(
            id = "r1", pageIndex = 0,
            rings = listOf(FlowRing(listOf(
                FlowPoint(0f, 0f), FlowPoint(320f, 0f), FlowPoint(320f, 3000f), FlowPoint(0f, 3000f)
            ))),
            order = 1, referenceWidth = 320f
        )
        val article = Article(
            id = "a",
            blocks = mapOf(b to TextBlock(b, text)),
            logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(0f, 0f), listOf(b))),
            mediaPlacements = emptyMap(),
            flowRegions = listOf(region),
            flowBlockRegions = mapOf(b to "r1")
        )
        val cfg = StreamLayoutConfig(
            contentWidth = 320f, baseFontPx = 15f, layoutMode = LayoutMode.POLYGON_V2, simpleFlow = true
        )
        val session = EditorSession(article)
        EditorPerfCounters.reset()
        session.layout(cfg, fixedMeasurer)
        assertTrue(EditorPerfCounters.measureMisses > 0)
        EditorPerfCounters.reset()
        session.layout(cfg, fixedMeasurer)
        assertEquals("flow 页第二次排版应复用测量缓存", 0L, EditorPerfCounters.measureMisses)
        assertEquals(1L, EditorPerfCounters.layoutCalls)
        assertTrue(EditorPerfCounters.measureHits > 0)
    }

    @Test
    fun pictureCacheAvoidsRedrawingStaticTextUntilPageSelectionOrSearchChanges() {
        val v = ShinianEditorView(context())
        v.setArticle(singleBlockArticle("这是一段用于验证静态绘制层缓存的长文本。".repeat(30)))
        measureAndLayout(v)
        val bmp = Bitmap.createBitmap(v.measuredWidth.coerceAtLeast(1), v.measuredHeight.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        EditorPerfCounters.reset()
        v.draw(canvas)
        assertEquals("第一次应录制静态层", 1L, EditorPerfCounters.pictureCacheMisses)
        assertEquals(1L, EditorPerfCounters.drawCalls)
        val styleFirst = EditorPerfCounters.styleLookups

        v.draw(canvas)
        assertEquals("同状态第二次应直接复用 Picture（不重走正文绘制）", 1L, EditorPerfCounters.pictureCacheHits)
        assertEquals(1L, EditorPerfCounters.pictureCacheMisses)
        assertEquals(1L, EditorPerfCounters.drawCalls)
        assertEquals(styleFirst, EditorPerfCounters.styleLookups)

        // 选区变化：需要重绘一次含选区高亮的静态层
        val s = v.currentSession()!!
        s.selectTextRange(BlockId("b"), 0, 2)
        v.invalidate()
        v.draw(canvas)
        assertEquals(2L, EditorPerfCounters.pictureCacheMisses)
        assertEquals(2L, EditorPerfCounters.drawCalls)

        // 仅光标移动（无选区状态不变）不应再重建
        v.clearSelectionNow()
        v.draw(canvas) // 清除选区后重建一次
        val missAfterClear = EditorPerfCounters.pictureCacheMisses
        val hitBefore = EditorPerfCounters.pictureCacheHits
        v.draw(canvas)
        assertEquals(missAfterClear, EditorPerfCounters.pictureCacheMisses)
        assertEquals(hitBefore + 1, EditorPerfCounters.pictureCacheHits)

        bmp.recycle()
    }

    @Test
    fun typingSameHeightSkipsRequestLayoutAndNewlineRequestsLayout() {
        val v = ShinianEditorView(context())
        v.setArticle(singleBlockArticle("abc"))
        measureAndLayout(v)
        EditorPerfCounters.reset()
        assertTrue(v.insertPlainText("d"))
        assertEquals(
            "同一行内输入页面高度未变，不应 requestLayout (calls=${EditorPerfCounters.requestLayoutCalls}, skipped=${EditorPerfCounters.requestLayoutSkipped}, measured=${v.measuredHeight}, desired=${v.lastDocumentDesiredHeight})",
            0L, EditorPerfCounters.requestLayoutCalls
        )
        assertEquals(1L, EditorPerfCounters.requestLayoutSkipped)

        assertTrue(v.insertPlainText("\n"))
        assertTrue("新增换行改变页面高度，应 requestLayout", EditorPerfCounters.requestLayoutCalls >= 1L)
    }

    @Test
    fun invalidateAssistOnlyDoesNotRequestPageInvalidationPath() {
        val v = ShinianEditorView(context())
        v.setArticle(singleBlockArticle("abc"))
        measureAndLayout(v)
        val chrome = View(context())
        v.attachChromeOverlay(chrome)
        EditorPerfCounters.reset()
        v.invalidateAssistOnly()
        assertEquals(1L, EditorPerfCounters.chromeOnlyInvalidates)
        assertEquals(0L, EditorPerfCounters.requestLayoutCalls)
    }
}

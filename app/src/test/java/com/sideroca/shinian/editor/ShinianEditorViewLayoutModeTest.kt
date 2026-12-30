package com.sideroca.shinian.editor

import android.content.Context
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import com.sideroca.shinian.core.edit.EditInvariants
import com.sideroca.shinian.core.edit.SelectionHandles
import com.sideroca.shinian.core.layout.CaretPosition
import com.sideroca.shinian.core.layout.LayoutMode
import com.sideroca.shinian.core.layout.PageHit
import com.sideroca.shinian.core.layout.StreamLayoutConfig
import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.LayoutContourMode
import com.sideroca.shinian.core.model.MediaBlock
import com.sideroca.shinian.core.model.MediaKind
import com.sideroca.shinian.core.model.MediaPlacement
import com.sideroca.shinian.core.model.MediaShape
import com.sideroca.shinian.core.model.StreamAnchor
import com.sideroca.shinian.core.model.StreamId
import com.sideroca.shinian.core.model.TextBlock
import com.sideroca.shinian.core.model.TextStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/**
 * View 级 Robolectric：新/旧 layoutMode 下真实触摸点击、长按选区、IME 提交、
 * 媒体插入落点与选区矩形都走 ShinianEditorView 的实际排版/命中。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ShinianEditorViewLayoutModeTest {
    private fun context(): Context = org.robolectric.RuntimeEnvironment.getApplication()

    private fun measureAndLayout(v: ShinianEditorView, widthPx: Int = 360) {
        v.measure(
            View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        v.layout(0, 0, v.measuredWidth, v.measuredHeight)
    }

    private fun legacyArticle(): Article {
        val l = BlockId("l"); val mId = BlockId("m")
        return Article(
            id = "a",
            blocks = mapOf(
                l to TextBlock(l, "left text"),
                mId to MediaBlock(mId, MediaKind.IMAGE)
            ),
            logicalOrder = listOf(l, mId),
            streams = listOf(
                TextStream(StreamId("left"), 0, StreamAnchor(1f, 1f), listOf(l)),
                TextStream(StreamId("right"), 0, StreamAnchor(299f, 1f), emptyList())
            ),
            mediaPlacements = mapOf(mId to MediaPlacement(0, 100f, 0f, 100f, 80f))
        )
    }

    private fun contourArticle(): Article {
        val b = BlockId("b"); val mId = BlockId("m")
        return Article(
            id = "contour",
            blocks = mapOf(
                b to TextBlock(b, "a".repeat(120)),
                mId to MediaBlock(mId, MediaKind.IMAGE)
            ),
            logicalOrder = listOf(mId, b),
            streams = listOf(TextStream(StreamId("left"), 0, StreamAnchor(1f, 1f), listOf(b))),
            mediaPlacements = mapOf(
                mId to MediaPlacement(
                    0, 150f, 0f, 100f, 100f,
                    shape = MediaShape.CUSTOM,
                    customPolygonPoints = "0,0;1,0;1,1;0.2,1",
                    layoutContour = LayoutContourMode.OCCUPANCY_SHAPE
                )
            )
        )
    }

    private fun tap(v: ShinianEditorView, x: Float, y: Float) {
        val now = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0)
        assertTrue(v.onTouchEvent(down))
        down.recycle()
        val up = MotionEvent.obtain(now, now + 20, MotionEvent.ACTION_UP, x, y, 0)
        assertTrue(v.onTouchEvent(up))
        up.recycle()
    }

    private fun longPress(v: ShinianEditorView, x: Float, y: Float) {
        val now = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0)
        assertTrue(v.onTouchEvent(down))
        down.recycle()
        ShadowLooper.idleMainLooper(400, TimeUnit.MILLISECONDS)
        val up = MotionEvent.obtain(now, now + 450, MotionEvent.ACTION_UP, x, y, 0)
        assertTrue(v.onTouchEvent(up))
        up.recycle()
    }

    @Test
    fun legacyModeRealTouchClickAndImeCommitUpdateCaretAndText() {
        val v = ShinianEditorView(context())
        v.setArticle(legacyArticle())
        measureAndLayout(v)
        val s = v.session!!
        val page = v.debugPageForTest()!!
        val line = page.stream(StreamId("left"))!!.lines.first()
        val glyph = line.glyphs[1]
        tap(
            v,
            v.paddingLeft + glyph.x + glyph.width / 2f,
            v.paddingTop + line.y + line.height / 2f
        )
        assertNotNull(s.caret)
        assertEquals(BlockId("l"), s.caret!!.blockId)
        assertEquals(StreamId("left"), s.caret!!.streamId)
        assertTrue("点击第二个字形附近 offset 应约为 2，实际=${s.caret!!.offsetInBlock}", s.caret!!.offsetInBlock in 1..3)
        assertNotNull(page.resolveCaret(s.caret!!))
        val ic = v.onCreateInputConnection(EditorInfo())!!
        ic.commitText("X", 1)
        val updated = v.currentArticle()!!
        assertTrue((updated.blocks[BlockId("l")] as TextBlock).text.contains("X"))
        val p2 = v.debugPageForTest()!!
        assertNotNull(p2.resolveCaret(s.caret!!))
        assertEquals(StreamId("left"), s.caret!!.streamId)
        // 右区空白点击仍进入右侧空区（新/旧模式都保留）
        val rightEmpty = p2.streams.firstOrNull { it.lines.isEmpty() && it.region.x0 >= 200f }
        assertNotNull(rightEmpty)
        tap(v, v.paddingLeft + rightEmpty!!.region.x0 + 10f, v.paddingTop + 20f)
        assertNull(s.caret!!.blockId)
        assertTrue((s.caret!!.virtualY ?: 0f).isFinite())
    }

    @Test
    fun polygonModeRealTouchClickOnContourShortLineAndImeCommit() {
        val v = ShinianEditorView(context())
        v.layoutModeOverride = LayoutMode.POLYGON_V2
        v.setArticle(contourArticle())
        measureAndLayout(v)
        val s = v.session!!
        val page = v.debugPageForTest()!!
        assertEquals(LayoutMode.POLYGON_V2, page.config.layoutMode)
        val leftStream = page.stream(StreamId("left"))!!
        // 选一条较短的底部轮廓行（x1 < 区域包络右缘）
        val line = leftStream.lines.lastOrNull { it.glyphs.isNotEmpty() && it.x1 < leftStream.region.x1 - 0.5f }
            ?: leftStream.lines.last { it.glyphs.isNotEmpty() }
        val glyph = line.glyphs[1]
        tap(
            v,
            v.paddingLeft + glyph.x + glyph.width / 2f,
            v.paddingTop + line.y + line.height / 2f
        )
        assertNotNull(s.caret)
        assertEquals(BlockId("b"), s.caret!!.blockId)
        assertEquals(StreamId("left"), s.caret!!.streamId)
        assertEquals(line.rowIndex, s.caret!!.rowHint)
        assertTrue(page.resolveCaret(s.caret!!) != null)
        val before = (s.article.blocks[BlockId("b")] as TextBlock).text
        val ic = v.onCreateInputConnection(EditorInfo())!!
        ic.commitText("发", 1)
        val after = (s.article.blocks[BlockId("b")] as TextBlock).text
        assertEquals(before.length + 1, after.length)
        assertTrue(after.contains("发"))
        val p2 = v.debugPageForTest()!!
        assertNotNull(p2.resolveCaret(s.caret!!))
        assertTrue(EditInvariants.check(s.article, p2, s.caret, s.selectionAnchor).isEmpty())
    }

    @Test
    fun polygonModeLongPressSelectionProvidesValidHighlightAndHandles() {
        val v = ShinianEditorView(context())
        v.layoutModeOverride = LayoutMode.POLYGON_V2
        v.setArticle(contourArticle())
        measureAndLayout(v)
        val s = v.session!!
        val page = v.debugPageForTest()!!
        val line = page.stream(StreamId("left"))!!.lines.first { it.glyphs.size >= 2 }
        val glyph = line.glyphs[1]
        longPress(
            v,
            v.paddingLeft + glyph.x + glyph.width / 2f,
            v.paddingTop + line.y + line.height / 2f
        )
        assertTrue("轮廓模式下长按应产生选区", s.hasSelection())
        assertNotNull("选区应有非空高亮包围盒", v.selectionRectInView())
        val rect = v.selectionRectInView()!!
        assertTrue(rect.width() > 0f && rect.height() > 0f)
        assertTrue(EditInvariants.check(s.article, page, s.caret, s.selectionAnchor).isEmpty())
        // 真实拖动手柄：从 SelectionHandles 解析出的手柄坐标拖到下一行字形处，选区应变化且仍可解析。
        val handles = SelectionHandles.resolve(s.article, page, s.selectionAnchor, s.caret)
        assertNotNull(handles)
        val handle = handles!!.second ?: handles.first
        assertNotNull("长按选区应有可拖手柄", handle)
        val beforeRange = s.selectedTextRanges().singleOrNull()
        val nextLine = page.stream(StreamId("left"))!!.lines.firstOrNull { it.rowIndex > line.rowIndex && it.glyphs.isNotEmpty() }
        if (nextLine != null) {
            val g2 = nextLine.glyphs.last()
            val hx = v.paddingLeft + handle!!.x
            val hy = v.paddingTop + handle.y
            val tx = v.paddingLeft + g2.x + g2.width / 2f
            val ty = v.paddingTop + nextLine.y + nextLine.height / 2f
            val now = SystemClock.uptimeMillis()
            val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, hx, hy, 0)
            assertTrue(v.onTouchEvent(down))
            down.recycle()
            val move = MotionEvent.obtain(now, now + 30, MotionEvent.ACTION_MOVE, tx, ty, 0)
            assertTrue(v.onTouchEvent(move))
            move.recycle()
            val up = MotionEvent.obtain(now, now + 60, MotionEvent.ACTION_UP, tx, ty, 0)
            assertTrue(v.onTouchEvent(up))
            up.recycle()
            assertTrue("拖动后应仍有选区", s.hasSelection())
            assertTrue("拖动应改变选区范围", s.selectedTextRanges() != beforeRange)
        }
        val p2 = v.debugPageForTest()!!
        assertNotNull(p2.resolveCaret(s.caret!!))
        assertNotNull(p2.resolveCaret(s.selectionAnchor!!))
        assertTrue(EditInvariants.check(s.article, p2, s.caret, s.selectionAnchor).isEmpty())
    }

    @Test
    fun polygonModeTapEmptyRightRegionThenImeCommitMaterializesStream() {
        val v = ShinianEditorView(context())
        v.layoutModeOverride = LayoutMode.POLYGON_V2
        val l = BlockId("l"); val mId = BlockId("m")
        val article = Article(
            id = "empty-right",
            blocks = mapOf(
                l to TextBlock(l, "left"),
                mId to MediaBlock(mId, MediaKind.IMAGE)
            ),
            logicalOrder = listOf(l, mId),
            streams = listOf(TextStream(StreamId("left"), 0, StreamAnchor(1f, 1f), listOf(l))),
            mediaPlacements = mapOf(
                mId to MediaPlacement(
                    0, 100f, 0f, 100f, 80f,
                    shape = MediaShape.CUSTOM,
                    customPolygonPoints = "0,0;1,0;1,1;0,1",
                    layoutContour = LayoutContourMode.OCCUPANCY_SHAPE
                )
            )
        )
        v.setArticle(article)
        measureAndLayout(v)
        val s = v.session!!
        val page = v.debugPageForTest()!!
        assertEquals(LayoutMode.POLYGON_V2, page.config.layoutMode)
        val rightEmpty = page.streams.firstOrNull { it.lines.isEmpty() && it.region.x0 >= 200f }
            ?: error("no empty right contour region")
        tap(v, v.paddingLeft + rightEmpty.region.x0 + 12f, v.paddingTop + 20f)
        assertNotNull(s.caret)
        assertNull(s.caret!!.blockId)
        val ic = v.onCreateInputConnection(EditorInfo())!!
        ic.commitText("右", 1)
        assertTrue(s.article.streams.size >= 2)
        val newStream = s.article.streams.first { it.id != StreamId("left") }
        assertTrue("右区新流应锚定在右侧 span", newStream.home!!.x0 >= 200f)
        val text = newStream.blockIds.joinToString("") { (s.article.blocks[it] as TextBlock).text }
        assertEquals("右", text)
        val p2 = v.debugPageForTest()!!
        assertNotNull(p2.resolveCaret(s.caret!!))
        assertTrue(EditInvariants.check(s.article, p2, s.caret, s.selectionAnchor).isEmpty())
    }

    @Test
    fun polygonModeMediaInsertionPlacementAndInsertAtCaretKeepCaretResolvable() {
        val v = ShinianEditorView(context())
        v.layoutModeOverride = LayoutMode.POLYGON_V2
        v.setArticle(contourArticle())
        measureAndLayout(v)
        val s = v.session!!
        val page = v.debugPageForTest()!!
        val line = page.stream(StreamId("left"))!!.lines.first { it.glyphs.size >= 2 }
        val lastGlyph = line.glyphs.last()
        tap(
            v,
            v.paddingLeft + lastGlyph.x + lastGlyph.width - 1f,
            v.paddingTop + line.y + line.height / 2f
        )
        assertNotNull(s.caret)
        val placement = v.mediaInsertionPlacement(40f, 30f)
        assertNotNull("轮廓模式短行尾应能算出插入位置", placement)
        assertTrue(placement!!.x >= -0.01f && placement.x + placement.width <= v.contentWidthForMedia() + 0.01f)
        val media = MediaBlock(BlockId("newm"), MediaKind.IMAGE, "/tmp/x.png")
        val pl = MediaPlacement(
            0, placement.x, placement.y, placement.width, placement.height,
            shape = MediaShape.CUSTOM,
            customPolygonPoints = "0,0;1,0;0.5,1",
            layoutContour = LayoutContourMode.OCCUPANCY_SHAPE
        )
        assertTrue(v.insertMediaAtCaret(media, pl))
        val p2 = v.debugPageForTest()!!
        assertTrue(v.currentArticle()!!.mediaPlacements.containsKey(BlockId("newm")))
        val allText = v.currentArticle()!!.blocks.values.filterIsInstance<TextBlock>().joinToString("") { it.text }
        assertEquals("a".repeat(120), allText)
        assertNotNull("插入媒体后光标必须落在可解析位置", s.caret?.let { p2.resolveCaret(it) })
        assertTrue(EditInvariants.check(s.article, p2, s.caret, s.selectionAnchor).isEmpty())
    }
}

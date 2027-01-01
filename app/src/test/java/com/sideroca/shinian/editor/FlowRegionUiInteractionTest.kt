package com.sideroca.shinian.editor

import android.content.Context
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import com.sideroca.shinian.Settings
import com.sideroca.shinian.core.flow.SketchCorrectionMode
import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.StreamAnchor
import com.sideroca.shinian.core.model.StreamId
import com.sideroca.shinian.core.model.TextBlock
import com.sideroca.shinian.core.model.TextStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 画区 ✔/✘ 待确认、撤销重做、轮廓临时/常驻隐藏等 UI 交互（Robolectric）。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FlowRegionUiInteractionTest {
    private fun context(): Context = org.robolectric.RuntimeEnvironment.getApplication()

    private fun measureAndLayout(v: ShinianEditorView, widthPx: Int = 360) {
        v.measure(
            View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        v.layout(0, 0, v.measuredWidth, v.measuredHeight)
    }

    private fun emptyArticle(): Article = Article(
        id = "a", blocks = emptyMap(), logicalOrder = emptyList(),
        streams = emptyList(), mediaPlacements = emptyMap()
    )

    private fun dragRect(v: ShinianEditorView, x0: Float, y0: Float, x1: Float, y1: Float) {
        val t = SystemClock.uptimeMillis()
        fun ev(action: Int, x: Float, y: Float, time: Long) {
            val e = MotionEvent.obtain(t, time, action, x, y, 0)
            try { assertTrue(v.onTouchEvent(e)) } finally { e.recycle() }
        }
        ev(MotionEvent.ACTION_DOWN, v.paddingLeft + x0, v.paddingTop + y0, t)
        ev(MotionEvent.ACTION_MOVE, v.paddingLeft + x1, v.paddingTop + y1, t + 20)
        ev(MotionEvent.ACTION_UP, v.paddingLeft + x1, v.paddingTop + y1, t + 40)
    }

    private fun penDown(v: ShinianEditorView, x: Float, y: Float, tapTime: Long) {
        val e = MotionEvent.obtain(tapTime, tapTime, MotionEvent.ACTION_DOWN, v.paddingLeft + x, v.paddingTop + y, 0)
        try { assertTrue(v.onTouchEvent(e)) } finally { e.recycle() }
    }

    @Test
    fun drawRectEntersPendingPreviewAndOnlyConfirmCommitsOneUndo() {
        val v = ShinianEditorView(context())
        v.setArticle(emptyArticle())
        measureAndLayout(v)
        val pendingEvents = ArrayList<Boolean>()
        v.onFlowPendingConfirmationChanged = { pendingEvents.add(it) }
        assertTrue(v.startFlowRegionDrawMode(SketchCorrectionMode.RAW))
        dragRect(v, 40f, 30f, 200f, 130f)
        // 画完只进入预览：Article/撤销栈/排版都不变。
        assertTrue(v.hasPendingFlowRegion)
        assertTrue(v.session!!.article.flowRegions.isEmpty())
        assertEquals(0, v.session!!.undoDepth)
        assertEquals(listOf(true), pendingEvents)

        assertTrue(v.confirmPendingFlowRegion())
        assertFalse(v.hasPendingFlowRegion)
        assertFalse(pendingEvents.last())
        assertEquals(1, v.session!!.article.flowRegions.size)
        assertEquals(1, v.session!!.undoDepth)

        // 一次撤销恢复画区前，前进恢复。
        assertTrue(v.undo())
        assertTrue(v.session!!.article.flowRegions.isEmpty())
        assertTrue(v.redo())
        assertEquals(1, v.session!!.article.flowRegions.size)
    }

    @Test
    fun cancelPendingDiscardDoesNotTouchArticleOrUndo() {
        val v = ShinianEditorView(context())
        v.setArticle(emptyArticle())
        measureAndLayout(v)
        val pendingEvents = ArrayList<Boolean>()
        v.onFlowPendingConfirmationChanged = { pendingEvents.add(it) }
        assertTrue(v.startFlowRegionDrawMode(SketchCorrectionMode.RAW))
        dragRect(v, 30f, 20f, 180f, 120f)
        assertTrue(v.hasPendingFlowRegion)
        val before = v.session!!.article
        val undoBefore = v.session!!.undoDepth
        assertTrue(v.cancelPendingFlowRegion())
        assertFalse(v.hasPendingFlowRegion)
        assertEquals(before, v.session!!.article)
        assertEquals(undoBefore, v.session!!.undoDepth)
        assertEquals(listOf(true, false), pendingEvents)
    }

    @Test
    fun polygonDrawAlsoWaitsForConfirmationAndCancelDiscards() {
        val v = ShinianEditorView(context())
        v.setArticle(emptyArticle())
        measureAndLayout(v)
        assertTrue(v.startFlowPolygonDrawMode(SketchCorrectionMode.RAW))
        penDown(v, 30f, 20f, 1000L)
        penDown(v, 180f, 20f, 2000L)
        penDown(v, 180f, 130f, 3000L)
        // 点回起点闭合 → 进入待确认预览，不直接写入
        penDown(v, 30f, 20f, 4000L)
        assertTrue(v.hasPendingFlowRegion)
        assertTrue(v.session!!.article.flowRegions.isEmpty())
        assertEquals(0, v.session!!.undoDepth)
        assertTrue(v.cancelPendingFlowRegion())
        assertTrue(v.session!!.article.flowRegions.isEmpty())
        assertEquals(0, v.session!!.undoDepth)
    }

    @Test
    fun undoWhilePendingCancelsPreviewInsteadOfUndoingDocument() {
        val v = ShinianEditorView(context())
        v.setArticle(emptyArticle())
        measureAndLayout(v)
        assertTrue(v.startFlowRegionDrawMode(SketchCorrectionMode.RAW))
        dragRect(v, 40f, 30f, 200f, 130f)
        assertTrue(v.hasPendingFlowRegion)
        val before = v.session!!.article
        assertTrue(v.undo())
        assertFalse(v.hasPendingFlowRegion)
        assertEquals(before, v.session!!.article)
        assertEquals(0, v.session!!.undoDepth)
    }

    @Test
    fun flowOutlineTempHiddenIsPerPageAndToggleable() {
        val v = ShinianEditorView(context())
        v.setArticle(emptyArticle())
        measureAndLayout(v)
        assertFalse(v.isFlowRegionOutlineTempHidden())
        assertTrue(v.toggleFlowRegionOutlineTempHidden())
        assertTrue(v.isFlowRegionOutlineTempHidden())
        assertFalse(v.toggleFlowRegionOutlineTempHidden())
        assertFalse(v.isFlowRegionOutlineTempHidden())
    }

    @Test
    fun flowOutlinePersistentSettingRoundTrips() {
        val app = context() as android.app.Application
        Settings.init(app)
        val old = Settings.flowRegionOutlineHidden()
        try {
            Settings.setFlowRegionOutlineHidden(true)
            assertTrue(Settings.flowRegionOutlineHidden())
            Settings.setFlowRegionOutlineHidden(false)
            assertFalse(Settings.flowRegionOutlineHidden())
        } finally {
            Settings.setFlowRegionOutlineHidden(old)
        }
    }

    @Test
    fun editModeDragRegionMovesAndUndoRedoRestoresAndResetsAuxState() {
        val v = ShinianEditorView(context())
        v.setArticle(emptyArticle())
        measureAndLayout(v)
        assertTrue(v.startFlowRegionDrawMode(SketchCorrectionMode.RAW))
        dragRect(v, 40f, 30f, 200f, 130f)
        assertTrue(v.confirmPendingFlowRegion())
        measureAndLayout(v)
        assertEquals(1, v.session!!.undoDepth)
        assertTrue(v.toggleFlowRegionEditMode())
        assertTrue(v.flowEditModeActive)

        // 从区域内部拖动整体移动（>touchSlop）→ 一次 replace + 一次 undo。
        val t = SystemClock.uptimeMillis()
        fun ev(action: Int, x: Float, y: Float, time: Long) {
            val e = MotionEvent.obtain(t, time, action, v.paddingLeft + x, v.paddingTop + y, 0)
            try { assertTrue(v.onTouchEvent(e)) } finally { e.recycle() }
        }
        ev(MotionEvent.ACTION_DOWN, 120f, 80f, t)
        ev(MotionEvent.ACTION_MOVE, 150f, 100f, t + 20)
        ev(MotionEvent.ACTION_UP, 150f, 100f, t + 40)
        assertEquals(2, v.session!!.undoDepth)
        val movedLeft = v.session!!.article.flowRegions.single().rings.first().points.minOf { it.x }
        assertEquals(70f, movedLeft, 0.5f)

        assertTrue(v.undo())
        assertFalse("撤销应退出编辑模式辅助层", v.flowEditModeActive)
        val restoredLeft = v.session!!.article.flowRegions.single().rings.first().points.minOf { it.x }
        assertEquals(40f, restoredLeft, 0.5f)
        assertTrue(v.redo())
        val redoneLeft = v.session!!.article.flowRegions.single().rings.first().points.minOf { it.x }
        assertEquals(70f, redoneLeft, 0.5f)
    }

    @Test
    fun tinyTapJitterInEditModeDoesNotCreateMicroMoveUndo() {
        val v = ShinianEditorView(context())
        v.setArticle(emptyArticle())
        measureAndLayout(v)
        assertTrue(v.startFlowRegionDrawMode(SketchCorrectionMode.RAW))
        dragRect(v, 40f, 30f, 200f, 130f)
        assertTrue(v.confirmPendingFlowRegion())
        measureAndLayout(v)
        assertEquals(1, v.session!!.undoDepth)
        assertTrue(v.toggleFlowRegionEditMode())
        val t = SystemClock.uptimeMillis()
        fun ev(action: Int, x: Float, y: Float, time: Long) {
            val e = MotionEvent.obtain(t, time, action, v.paddingLeft + x, v.paddingTop + y, 0)
            try { assertTrue(v.onTouchEvent(e)) } finally { e.recycle() }
        }
        val before = v.session!!.article.flowRegions.single()
        ev(MotionEvent.ACTION_DOWN, 120f, 80f, t)
        ev(MotionEvent.ACTION_MOVE, 121f, 81f, t + 20)
        ev(MotionEvent.ACTION_UP, 121f, 81f, t + 40)
        assertEquals(1, v.session!!.undoDepth)
        assertEquals(before, v.session!!.article.flowRegions.single())
    }
}

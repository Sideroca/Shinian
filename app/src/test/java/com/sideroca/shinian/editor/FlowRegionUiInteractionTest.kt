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
import org.junit.Assert.assertNotNull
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


    private fun tapAt(v: ShinianEditorView, x: Float, y: Float, time: Long) {
        val t = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, v.paddingLeft + x, v.paddingTop + y, 0)
        try { assertTrue(v.onTouchEvent(down)) } finally { down.recycle() }
        val up = MotionEvent.obtain(t, t + 20, MotionEvent.ACTION_UP, v.paddingLeft + x, v.paddingTop + y, 0)
        try { assertTrue(v.onTouchEvent(up)) } finally { up.recycle() }
    }

    private fun createConfirmedRect(v: ShinianEditorView, x0: Float = 40f, y0: Float = 30f, x1: Float = 200f, y1: Float = 130f): String {
        assertTrue(v.startFlowRegionDrawMode(SketchCorrectionMode.RAW))
        dragRect(v, x0, y0, x1, y1)
        assertTrue(v.confirmPendingFlowRegion())
        measureAndLayout(v)
        return v.session!!.article.flowRegions.last().id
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

    @Test
    fun scaleHandleDragScalesRingsAndCommitsOneUndoWithJitterGuard() {
        val v = ShinianEditorView(context())
        v.setArticle(emptyArticle())
        measureAndLayout(v)
        val rid = createConfirmedRect(v)
        assertEquals(1, v.session!!.undoDepth)
        assertTrue(v.toggleFlowRegionEditMode())
        val t = SystemClock.uptimeMillis()
        fun ev(action: Int, x: Float, y: Float, time: Long) {
            val e = MotionEvent.obtain(t, time, action, v.paddingLeft + x, v.paddingTop + y, 0)
            try { assertTrue(v.onTouchEvent(e)) } finally { e.recycle() }
        }
        // 手柄在 bounds(40..200, 30..130) 右下角外 16dp：216,146
        // 微抖不产生假缩放 undo
        ev(MotionEvent.ACTION_DOWN, 216f, 146f, t)
        ev(MotionEvent.ACTION_MOVE, 217f, 147f, t + 10)
        ev(MotionEvent.ACTION_UP, 217f, 147f, t + 20)
        assertEquals(1, v.session!!.undoDepth)
        // 向右 40 / 向下 20 → sx=1.25, sy=1.2（左上固定）
        ev(MotionEvent.ACTION_DOWN, 216f, 146f, t + 100)
        ev(MotionEvent.ACTION_MOVE, 256f, 166f, t + 120)
        ev(MotionEvent.ACTION_UP, 256f, 166f, t + 140)
        assertEquals(2, v.session!!.undoDepth)
        val scaled = v.session!!.article.flowRegions.single()
        val xs = scaled.rings.first().points.map { it.x }
        val ys = scaled.rings.first().points.map { it.y }
        assertEquals(40f, xs.min(), 0.6f)
        assertEquals(240f, xs.max(), 0.6f)
        assertEquals(30f, ys.min(), 0.6f)
        assertEquals(150f, ys.max(), 0.6f)
        assertTrue(v.undo())
        val restored = v.session!!.article.flowRegions.single()
        assertEquals(200f, restored.rings.first().points.map { it.x }.max(), 0.6f)
        assertTrue(v.redo())
        assertEquals(240f, v.session!!.article.flowRegions.single().rings.first().points.map { it.x }.max(), 0.6f)
    }

    @Test
    fun addHoleByPolygonUsesEvenOddAndDeleteHoleUndo() {
        val v = ShinianEditorView(context())
        v.setArticle(emptyArticle())
        measureAndLayout(v)
        val rid = createConfirmedRect(v)
        assertEquals(1, v.session!!.undoDepth)
        assertTrue(v.startFlowHoleDraw(rid))
        val t = 1000L
        penDown(v, 80f, 50f, t)
        penDown(v, 160f, 50f, t + 1000)
        penDown(v, 160f, 110f, t + 2000)
        penDown(v, 80f, 110f, t + 3000)
        penDown(v, 80f, 50f, t + 4000) // 点回起点闭合
        val withHole = v.session!!.article.flowRegions.single()
        assertEquals(2, withHole.rings.size)
        assertEquals(2, v.session!!.undoDepth)
        val cw = v.contentWidthForMedia()
        val scale = cw / withHole.referenceWidth.coerceAtLeast(1f)
        assertTrue("外环内应可写", com.sideroca.shinian.core.flow.FlowRegionGeometry.contains(withHole, 50f, 40f, scale))
        assertFalse("洞中心 even-odd 不算区域", com.sideroca.shinian.core.flow.FlowRegionGeometry.contains(withHole, 120f, 80f, scale))
        assertTrue(v.removeFlowHole(rid, 0))
        val noHole = v.session!!.article.flowRegions.single()
        assertEquals(1, noHole.rings.size)
        assertTrue(com.sideroca.shinian.core.flow.FlowRegionGeometry.contains(noHole, 120f, 80f, scale))
        assertEquals(3, v.session!!.undoDepth)
        assertTrue(v.undo())
        assertEquals(2, v.session!!.article.flowRegions.single().rings.size)
    }

    @Test
    fun startEndAndMarkersSetClearPickAndUndo() {
        val v = ShinianEditorView(context())
        v.setArticle(emptyArticle())
        measureAndLayout(v)
        val rid = createConfirmedRect(v)
        assertTrue(v.setFlowRegionStartAt(rid, 60f, 50f))
        assertTrue(v.setFlowRegionEndAt(rid, 180f, 110f))
        assertTrue(v.addFlowMarkerAt(rid, 100f, 60f))
        assertTrue(v.addFlowMarkerAt(rid, 150f, 100f))
        var r = v.session!!.article.flowRegions.single()
        assertEquals(60f, r.start!!.x, 0.5f)
        assertEquals(50f, r.start!!.y, 0.5f)
        assertEquals(180f, r.end!!.x, 0.5f)
        assertEquals(listOf(1, 2), r.markers.map { it.number })
        // 拾取模式点区域内一点设置起点
        assertTrue(v.startFlowStartPick(rid))
        tapAt(v, 90f, 80f, 5000L)
        r = v.session!!.article.flowRegions.single()
        assertEquals(90f, r.start!!.x, 0.5f)
        // 洞内/区域外拒绝
        assertFalse(v.addFlowMarkerAt(rid, 5f, 5f))
        assertTrue(v.removeLastFlowMarker(rid))
        assertEquals(1, v.session!!.article.flowRegions.single().markers.size)
        assertTrue(v.clearFlowMarkers(rid))
        assertTrue(v.session!!.article.flowRegions.single().markers.isEmpty())
        assertTrue(v.clearFlowRegionStart(rid))
        assertTrue(v.clearFlowRegionEnd(rid))
        r = v.session!!.article.flowRegions.single()
        assertTrue(r.start == null && r.end == null)
        assertTrue(v.undo())
        assertTrue(v.session!!.article.flowRegions.single().end != null)
    }

    @Test
    fun anchorPlaceReorderDeleteAndUndo() {
        val v = ShinianEditorView(context())
        v.setArticle(emptyArticle())
        measureAndLayout(v)
        val rid = createConfirmedRect(v)
        val s = v.session!!
        assertTrue(v.startFlowAnchorPlaceMode())
        tapAt(v, 100f, 60f, 1000L)
        assertTrue(v.startFlowAnchorPlaceMode())
        tapAt(v, 150f, 100f, 2000L)
        var r = s.article.flowRegions.single()
        assertEquals(2, r.anchors.size)
        val sorted = r.anchors.sortedBy { it.order }
        val firstId = sorted[0].id
        val secondId = sorted[1].id
        val undoBefore = s.undoDepth
        assertTrue(v.moveFlowAnchorOrder(rid, secondId, -1))
        r = s.article.flowRegions.single()
        assertEquals(sorted[1].order, r.anchors.first { it.id == firstId }.order)
        assertEquals(sorted[0].order, r.anchors.first { it.id == secondId }.order)
        assertEquals(undoBefore + 1, s.undoDepth)
        assertTrue(v.deleteFlowAnchor(rid, secondId))
        assertEquals(1, s.article.flowRegions.single().anchors.size)
        assertTrue(v.undo())
        assertEquals(2, s.article.flowRegions.single().anchors.size)
    }

    @Test
    fun regionListOperationsOrderHiddenCorrectionDeleteUndo() {
        val v = ShinianEditorView(context())
        v.setArticle(emptyArticle())
        measureAndLayout(v)
        val r1 = createConfirmedRect(v, 40f, 20f, 160f, 90f)
        val r2 = createConfirmedRect(v, 40f, 110f, 160f, 180f)
        assertEquals(2, v.session!!.article.flowRegions.size)
        val byId = v.session!!.article.flowRegions.associateBy { it.id }
        assertTrue(byId.getValue(r2).order > byId.getValue(r1).order)
        val undoBefore = v.session!!.undoDepth
        assertTrue(v.moveFlowRegionOrder(r2, -1))
        assertEquals(undoBefore + 1, v.session!!.undoDepth)
        val afterSwap = v.session!!.article.flowRegions.associateBy { it.id }
        assertTrue(afterSwap.getValue(r2).order < afterSwap.getValue(r1).order)
        assertTrue(v.toggleFlowRegionHiddenVertices(r1))
        assertTrue(v.session!!.article.flowRegions.first { it.id == r1 }.hiddenVertices)
        assertTrue(v.switchFlowRegionCorrection(r1, SketchCorrectionMode.POLYGONIZE))
        assertTrue(v.deleteFlowRegion(r2))
        assertEquals(1, v.session!!.article.flowRegions.size)
        assertTrue(v.undo())
        assertEquals(2, v.session!!.article.flowRegions.size)
    }

    @Test
    fun flowFramePresetSwitchVerticalAngledRibbonAndUndo() {
        val v = ShinianEditorView(context())
        v.setArticle(emptyArticle())
        measureAndLayout(v)
        val rid = createConfirmedRect(v)
        val undoBase = v.session!!.undoDepth
        assertTrue(v.setFlowRegionFrame(rid, com.sideroca.shinian.core.flow.FlowFrameSpec.verticalLtr()))
        assertEquals(com.sideroca.shinian.core.flow.FlowFramePreset.VERTICAL_LTR, v.session!!.article.flowRegions.single().flowFrame!!.preset)
        assertEquals(undoBase + 1, v.session!!.undoDepth)
        measureAndLayout(v)
        assertTrue(v.setFlowRegionFrame(rid, com.sideroca.shinian.core.flow.FlowFrameSpec.verticalRtl()))
        assertEquals(com.sideroca.shinian.core.flow.FlowFramePreset.VERTICAL_RTL, v.session!!.article.flowRegions.single().flowFrame!!.preset)
        assertTrue(v.setFlowRegionFrame(rid, com.sideroca.shinian.core.flow.FlowFrameSpec.angled(30f, shearDeg = 5f)))
        val angled = v.session!!.article.flowRegions.single().flowFrame!!
        assertEquals(com.sideroca.shinian.core.flow.FlowFramePreset.ANGLED, angled.preset)
        assertEquals(30f, angled.angleDeg, 0.01f)
        assertEquals(5f, angled.shearDeg, 0.01f)
        assertTrue(v.setFlowRegionFrame(rid, com.sideroca.shinian.core.flow.FlowFrameSpec.ribbon(
            listOf(com.sideroca.shinian.core.flow.FlowPoint(40f, 80f), com.sideroca.shinian.core.flow.FlowPoint(200f, 80f)),
            width = 40f, glyphFollowPath = true
        )))
        val ribbon = v.session!!.article.flowRegions.single().flowFrame!!
        assertEquals(com.sideroca.shinian.core.flow.FlowFramePreset.RIBBON, ribbon.preset)
        assertTrue(ribbon.glyphFollowPath)
        // 空/非法 Ribbon 中心线拒绝，不产生 undo
        val undoBeforeBad = v.session!!.undoDepth
        assertFalse(v.setFlowRegionFrame(rid, com.sideroca.shinian.core.flow.FlowFrameSpec.ribbon(emptyList(), 30f)))
        assertEquals(undoBeforeBad, v.session!!.undoDepth)
        // 恢复默认横排
        assertTrue(v.setFlowRegionFrame(rid, null))
        assertTrue(v.session!!.article.flowRegions.single().flowFrame == null)
        assertTrue(v.undo())
        assertEquals(com.sideroca.shinian.core.flow.FlowFramePreset.RIBBON, v.session!!.article.flowRegions.single().flowFrame!!.preset)
        assertTrue(v.redo())
        assertTrue(v.session!!.article.flowRegions.single().flowFrame == null)
    }

    @Test
    fun verticalAnchorSnapUsesFrameGridAndMoveSyncsFlowFrame() {
        val v = ShinianEditorView(context())
        v.setArticle(emptyArticle())
        measureAndLayout(v)
        val rid = createConfirmedRect(v)
        assertTrue(v.setFlowRegionFrame(rid, com.sideroca.shinian.core.flow.FlowFrameSpec.angled(20f)))
        measureAndLayout(v)
        val rBefore = v.session!!.article.flowRegions.single()
        val cw = v.contentWidthForMedia()
        val sx = cw / rBefore.referenceWidth.coerceAtLeast(1f)
        assertTrue(v.startFlowAnchorPlaceMode())
        tapAt(v, 100f, 80f, 1000L)
        val withAnchor = v.session!!.article.flowRegions.single()
        assertEquals(1, withAnchor.anchors.size)
        val grid = v.session!!.flowRegionGrid(rid)
        val lh = grid?.validLineHeight ?: 13f
        val expected = com.sideroca.shinian.core.flow.FlowAnchorPlan.snapAnchorPoint(rBefore, cw, lh, 100f, 80f)!!
        assertEquals(expected.x, withAnchor.anchors.single().x * sx, 0.6f)
        assertEquals(expected.y, withAnchor.anchors.single().y, 0.6f)
        // 拖动整体移动时同步平移 flowFrame origin（reference 坐标）
        measureAndLayout(v)
        assertTrue(v.toggleFlowRegionEditMode())
        val t = SystemClock.uptimeMillis()
        fun ev(action: Int, x: Float, y: Float, time: Long) {
            val e = MotionEvent.obtain(t, time, action, v.paddingLeft + x, v.paddingTop + y, 0)
            try { assertTrue(v.onTouchEvent(e)) } finally { e.recycle() }
        }
        val oldFrame = withAnchor.flowFrame!!
        val oldOriginX = oldFrame.originX
        val oldOriginY = oldFrame.originY
        ev(MotionEvent.ACTION_DOWN, 130f, 60f, t)
        ev(MotionEvent.ACTION_MOVE, 150f, 70f, t + 20)
        ev(MotionEvent.ACTION_UP, 150f, 70f, t + 40)
        val moved = v.session!!.article.flowRegions.single()
        val movedFrame = moved.flowFrame ?: error("move 应保留 flowFrame")
        assertEquals(oldOriginX + 20f / sx, movedFrame.originX, 0.6f)
        assertEquals(oldOriginY + 10f, movedFrame.originY, 0.6f)
    }

    @Test
    fun verticalFlowRegionLayoutsGloballyThroughViewHitAndDraw() {
        val b = BlockId("vb")
        val region = com.sideroca.shinian.core.flow.FlowRegion(
            id = "vr", pageIndex = 0,
            rings = listOf(com.sideroca.shinian.core.flow.FlowRing(listOf(
                com.sideroca.shinian.core.flow.FlowPoint(40f, 30f),
                com.sideroca.shinian.core.flow.FlowPoint(200f, 30f),
                com.sideroca.shinian.core.flow.FlowPoint(200f, 130f),
                com.sideroca.shinian.core.flow.FlowPoint(40f, 130f)
            ))),
            order = 1, referenceWidth = 320f,
            flowFrame = com.sideroca.shinian.core.flow.FlowFrameSpec.verticalLtr()
        )
        val article = Article(
            id = "v", blocks = mapOf(b to TextBlock(b, "ABCDEFGH")), logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("s"), 0, StreamAnchor(1f, 1f), listOf(b))),
            mediaPlacements = emptyMap(),
            flowRegions = listOf(region),
            flowBlockRegions = mapOf(b to "vr")
        )
        val v = ShinianEditorView(context())
        v.setArticle(article)
        measureAndLayout(v)
        val bmp = android.graphics.Bitmap.createBitmap(360, 600, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bmp)
        v.draw(canvas)
        val fp = v.session!!.currentFlowPage() ?: error("vertical flow page layout missing")
        val lines = fp.stories.first().flow.lines
        assertTrue(lines.isNotEmpty())
        val glyphs = lines.flatMap { it.glyphs }
        assertEquals(8, glyphs.size)
        // 竖排同列内 pageY 递增；列 pageX 递增
        val col0 = lines.first().glyphs
        assertTrue(col0.map { it.pageY }.zipWithNext().all { (a, b2) -> b2 > a })
        assertTrue(lines.map { it.pageStartX }.zipWithNext().all { (a, b2) -> b2 > a })
        val hit = com.sideroca.shinian.core.flow.FlowPageAdapter.hit(fp, glyphs.first().pageCenterX, glyphs.first().pageCenterY)
        assertTrue(hit is com.sideroca.shinian.core.layout.PageHit.Caret)
        val caretPos = (hit as com.sideroca.shinian.core.layout.PageHit.Caret).position
        assertEquals(b, caretPos.blockId)
        // 真实 View onDraw（含页面 renderer 的 flowFrame 逐字绘制）不崩
        v.session!!.setCaretPosition(caretPos)
        v.draw(canvas)
        bmp.recycle()
    }
}

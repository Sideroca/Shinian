package com.sideroca.shinian

import android.view.MotionEvent
import android.view.View
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CanvasViewTest {

    private fun ev(t: Long, action: Int, x: Float, y: Float): MotionEvent =
        MotionEvent.obtain(t, t, action, x, y, 0)

    @Test
    fun panUsesScreenPixelsEvenWhenScaled() {
        val ctx = RuntimeEnvironment.getApplication()
        val v = CanvasView(ctx)
        v.measure(
            View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY)
        )
        v.layout(0, 0, 400, 800)
        v.state = CanvasMath.State(0.6f, 0f, 0f)
        v.applyTransform()

        val t = android.os.SystemClock.uptimeMillis()
        val down = ev(t, MotionEvent.ACTION_DOWN, 100f, 100f)
        val move = ev(t + 20, MotionEvent.ACTION_MOVE, 160f, 130f)
        val up = ev(t + 40, MotionEvent.ACTION_UP, 160f, 130f)

        v.onTouchEvent(down)
        v.onTouchEvent(move)
        v.onTouchEvent(up)

        // 屏幕位移 60/30 就是 canvas 的 60/30；不能因为 scale=0.6 被放大成 100/50
        assertEquals(60f, v.state.tx, 0.01f)
        assertEquals(30f, v.state.ty, 0.01f)
        assertEquals(0.6f, v.state.scale, 0.001f)

        down.recycle(); move.recycle(); up.recycle()
    }

    @Test
    fun panIsSuppressedWhileScaleInProgressAndDoesNotJumpAfterIt() {
        val ctx = RuntimeEnvironment.getApplication()
        val v = CanvasView(ctx)
        v.measure(
            View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY)
        )
        v.layout(0, 0, 400, 800)
        v.state = CanvasMath.State(0.6f, 0f, 0f)
        v.applyTransform()

        var scaling = false
        v.isScaleInProgress = { scaling }

        val t = android.os.SystemClock.uptimeMillis()
        val down = ev(t, MotionEvent.ACTION_DOWN, 100f, 100f)
        val moveDuringScale = ev(t + 20, MotionEvent.ACTION_MOVE, 160f, 130f)
        v.onTouchEvent(down)
        scaling = true
        v.onTouchEvent(moveDuringScale)

        // 双指缩放期间，单指流不能平移画布
        assertEquals(0f, v.state.tx, 0.01f)
        assertEquals(0f, v.state.ty, 0.01f)

        scaling = false
        val moveAfterScale = ev(t + 40, MotionEvent.ACTION_MOVE, 190f, 150f)
        v.onTouchEvent(moveAfterScale)

        // 缩放结束后只补最后一段 30/20，不能把缩放期间的 60/30 一次性补进来
        assertEquals(30f, v.state.tx, 0.01f)
        assertEquals(20f, v.state.ty, 0.01f)

        down.recycle(); moveDuringScale.recycle(); moveAfterScale.recycle()
    }

    @Test
    fun emptyTapCallbackFiresOnlyForTapNotDrag() {
        val ctx = RuntimeEnvironment.getApplication()
        val v = CanvasView(ctx)
        v.measure(
            View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY)
        )
        v.layout(0, 0, 400, 800)
        var taps = 0
        v.onTapEmpty = { taps++ }

        val t = android.os.SystemClock.uptimeMillis()
        val down = ev(t, MotionEvent.ACTION_DOWN, 100f, 100f)
        val up = ev(t + 30, MotionEvent.ACTION_UP, 100f, 100f)
        v.onTouchEvent(down)
        v.onTouchEvent(up)
        assertEquals(1, taps)

        val down2 = ev(t + 500, MotionEvent.ACTION_DOWN, 100f, 100f)
        val move2 = ev(t + 520, MotionEvent.ACTION_MOVE, 160f, 130f)
        val up2 = ev(t + 540, MotionEvent.ACTION_UP, 160f, 130f)
        v.onTouchEvent(down2)
        v.onTouchEvent(move2)
        v.onTouchEvent(up2)
        assertEquals("拖动空白不能当成轻点", 1, taps)

        down.recycle(); up.recycle(); down2.recycle(); move2.recycle(); up2.recycle()
    }
}

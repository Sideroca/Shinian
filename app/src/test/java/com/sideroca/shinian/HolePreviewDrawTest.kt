package com.sideroca.shinian

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.MotionEvent
import android.view.View
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HolePreviewDrawTest {

    @Test
    fun previewHoleActuallyDrawsPixels() {
        val ctx = RuntimeEnvironment.getApplication()
        Settings.init(ctx)
        Settings.setBhStyle("legacy")
        val v = HolePreviewView(ctx)
        v.measure(
            View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY)
        )
        v.layout(0, 0, 400, 800)
        val target = View(ctx)
        target.layout(0, 0, 400, 800)
        v.showAt(200f, 400f, 28f, target)
        ShadowLooper.idleMainLooper()
        val bmp = Bitmap.createBitmap(400, 800, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(bmp))
        var lit = 0
        for (y in 0 until 800 step 4) {
            for (x in 0 until 400 step 4) {
                if ((bmp.getPixel(x, y) ushr 24) != 0) lit++
            }
        }
        assertTrue("预览黑洞没有画出任何像素", lit > 0)
    }

    @Test
    fun previewCloseChipIsClickable() {
        val ctx = RuntimeEnvironment.getApplication()
        Settings.init(ctx)
        Settings.setBhStyle("legacy")
        val v = HolePreviewView(ctx)
        v.measure(
            View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY)
        )
        v.layout(0, 0, 400, 800)
        val target = View(ctx)
        target.layout(0, 0, 400, 800)
        v.showAt(200f, 400f, 28f, target)
        ShadowLooper.idleMainLooper()
        var closed = false
        v.onCloseRequest = { closed = true }
        val d = ctx.resources.displayMetrics.density
        val x = 400f - (24f + 15f) * d
        val y = (24f + 15f) * d
        val t = android.os.SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, y, 0)
        val up = MotionEvent.obtain(t, t + 40, MotionEvent.ACTION_UP, x, y, 0)
        v.onTouchEvent(down)
        v.onTouchEvent(up)
        down.recycle()
        up.recycle()
        assertTrue("预览的 ✕ 收回按钮点不动（整页快照会锁死工具栏）", closed)
    }
}

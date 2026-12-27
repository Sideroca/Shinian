package com.sideroca.shinian

import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CardFlipViewTest {

    private fun newView(): CardFlipView {
        val ctx = RuntimeEnvironment.getApplication()
        val v = CardFlipView(ctx)
        v.measure(
            View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY)
        )
        v.layout(0, 0, 300, 300)
        return v
    }

    @Test
    fun startsOnFrontWithBackHidden() {
        val v = newView()
        assertTrue(!v.isShowingBack)
        assertEquals(View.VISIBLE, v.front.visibility)
        assertEquals(View.INVISIBLE, v.back.visibility)
        assertEquals(0f, v.rotorRotationX, 0.001f)
        assertEquals(0f, v.rotorRotationY, 0.001f)
    }

    @Test
    fun horizontalDragUpdatesRotationYAndSwapsFacePastHalfway() {
        val v = newView()
        v.beginDrag(CardFlipMath.Axis.Y)
        v.updateDrag(60f, 8f, 200f)
        // 0.3 -> 54 度；仍在正面
        assertEquals(54f, v.rotorRotationY, 0.01f)
        assertEquals(View.VISIBLE, v.front.visibility)
        assertEquals(View.INVISIBLE, v.back.visibility)

        v.updateDrag(100f, 8f, 200f)
        // 0.5 -> 90 度，跨过 90° 显示背面
        assertEquals(90f, v.rotorRotationY, 0.01f)
        assertEquals(View.INVISIBLE, v.front.visibility)
        assertEquals(View.VISIBLE, v.back.visibility)
        assertEquals(180f, v.back.rotationY, 0.01f)
        assertEquals(0f, v.rotorRotationX, 0.001f)
    }

    @Test
    fun verticalDragUpdatesRotationX() {
        val v = newView()
        v.beginDrag(CardFlipMath.Axis.X)
        v.updateDrag(5f, 120f, 200f)
        // 0.6 -> 108 度；绕水平轴翻转
        assertEquals(108f, v.rotorRotationX, 0.01f)
        assertEquals(0f, v.rotorRotationY, 0.001f)
        assertEquals(View.INVISIBLE, v.front.visibility)
        assertEquals(View.VISIBLE, v.back.visibility)
    }

    @Test
    fun releaseBelowThresholdSnapsBackToCurrentFace() {
        val v = newView()
        v.beginDrag(CardFlipMath.Axis.Y)
        v.updateDrag(80f, 0f, 200f) // 0.4 < 0.5
        v.endDrag(animate = false)
        assertTrue(!v.isShowingBack)
        assertEquals(0f, v.progress, 0.001f)
        assertEquals(0f, v.rotorRotationY, 0.001f)
        assertEquals(View.VISIBLE, v.front.visibility)
        assertEquals(View.INVISIBLE, v.back.visibility)
    }

    @Test
    fun releaseAtThresholdCommitsBackAndReverseDragReturnsFront() {
        val v = newView()
        v.beginDrag(CardFlipMath.Axis.Y)
        v.updateDrag(120f, 0f, 200f) // 0.6
        v.endDrag(animate = false)
        assertTrue(v.isShowingBack)
        assertEquals(0f, v.progress, 0.001f)
        assertEquals(View.INVISIBLE, v.front.visibility)
        assertEquals(View.VISIBLE, v.back.visibility)
        assertEquals(0f, v.rotorRotationY, 0.001f)

        // 从背面往反方向拖回 0.6，也应松手翻回正面
        v.beginDrag(CardFlipMath.Axis.Y)
        v.updateDrag(-120f, 0f, 200f)
        v.endDrag(animate = false)
        assertTrue(!v.isShowingBack)
        assertEquals(View.VISIBLE, v.front.visibility)
        assertEquals(View.INVISIBLE, v.back.visibility)
    }

    @Test
    fun cancelDragReturnsToCommittedFaceWithoutToggling() {
        val v = newView()
        v.setShowingBack(true)
        assertTrue(v.isShowingBack)
        v.beginDrag(CardFlipMath.Axis.X)
        v.updateDrag(0f, 130f, 200f)
        v.cancelDrag(animate = false)
        assertTrue(v.isShowingBack)
        assertEquals(View.VISIBLE, v.back.visibility)
        assertEquals(View.INVISIBLE, v.front.visibility)
        assertEquals(0f, v.progress, 0.001f)
    }

    @Test
    fun backContentShowsLabelTitleAndPlaceholder() {
        val ctx = RuntimeEnvironment.getApplication()
        val note = Note(id = 1L, title = "测试笔记", updatedAt = 1_700_000_000_000L)
        val back = CardFlipBackContent.build(ctx, note)
        val texts = ArrayList<String>()
        fun walk(v: View) {
            if (v is TextView) texts.add(v.text.toString())
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(back)
        assertTrue(texts.contains("背面"))
        assertTrue(texts.contains("测试笔记"))
        assertTrue(texts.any { it.contains("背面自由文本") })
    }
}

package com.sideroca.shinian

import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CardFlipViewTest {

    @Before
    fun setUp() {
        val app = RuntimeEnvironment.getApplication()
        Settings.init(app)
        Settings.setCardFlipInertia(true)
        Settings.setCardFlipInertiaStrength(CardFlipMath.DEFAULT_INERTIA_STRENGTH)
    }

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
    fun flingAddsInertiaMultiTurnsAndLandsByTotalAngleParity() {
        val v = newView()
        v.beginDrag(CardFlipMath.Axis.Y)
        v.updateDrag(30f, 0f, 200f) // 0.15 -> 27°
        assertEquals(27f, v.rotorRotationY, 0.01f)
        // 1200px/s 划过 200px 翻面距离 = 1080 deg/s；×0.5s = +540° → 27+540=567 → 吸附 540°（3×180 奇数=背面）
        v.endDrag(axisVelocityPxPerSec = 1200f, spanPx = 200f, animate = false)
        assertTrue("多圈累计 540° 应为背面", v.isShowingBack)
        assertEquals(540f, v.lastSettledTotalAngleDeg, 0.01f)
        assertEquals(0f, v.progress, 0.001f)
        assertEquals(0f, v.rotorRotationY, 0.001f)
        assertEquals(View.INVISIBLE, v.front.visibility)
        assertEquals(View.VISIBLE, v.back.visibility)
    }

    @Test
    fun flingFromBackCanCrossEvenNumberOfTurnsBackToFront() {
        val v = newView()
        v.setShowingBack(true)
        v.beginDrag(CardFlipMath.Axis.Y)
        v.updateDrag(30f, 0f, 200f) // 当前累计 180+27=207°
        v.endDrag(axisVelocityPxPerSec = 1200f, spanPx = 200f, animate = false)
        // 207+540=747 → 吸附 720°（4×180 偶数 = 正面）
        assertTrue("4 个 180° 应为正面", !v.isShowingBack)
        assertEquals(720f, v.lastSettledTotalAngleDeg, 0.01f)
        assertEquals(View.VISIBLE, v.front.visibility)
        assertEquals(View.INVISIBLE, v.back.visibility)
    }

    @Test
    fun settingsOffOrZeroStrengthDisablesFlingAndKeepsOldThreshold() {
        // 关闭惯性：即使高速轻扫也只有旧 0.5 阈值（0.15 不够，留正面）
        Settings.setCardFlipInertia(false)
        val off = newView()
        off.beginDrag(CardFlipMath.Axis.Y)
        off.updateDrag(30f, 0f, 200f)
        off.endDrag(axisVelocityPxPerSec = 1200f, spanPx = 200f, animate = false)
        assertTrue("关闭惯性后低速进度不应被甩翻", !off.isShowingBack)
        assertEquals(0f, off.lastSettledTotalAngleDeg, 0.01f)

        // 开关开着但强度=0 等效关闭
        Settings.setCardFlipInertia(true)
        Settings.setCardFlipInertiaStrength(0)
        val zero = newView()
        zero.beginDrag(CardFlipMath.Axis.Y)
        zero.updateDrag(30f, 0f, 200f)
        zero.endDrag(axisVelocityPxPerSec = 1200f, spanPx = 200f, animate = false)
        assertTrue("强度 0 不应产生甩动", !zero.isShowingBack)

        // 同样手势/速度，开启中等强度后会被甩到背面（证明是惯性而非阈值）
        Settings.setCardFlipInertiaStrength(50)
        val on = newView()
        on.beginDrag(CardFlipMath.Axis.Y)
        on.updateDrag(30f, 0f, 200f)
        on.endDrag(axisVelocityPxPerSec = 1200f, spanPx = 200f, animate = false)
        assertTrue("开启惯性后高速轻扫可继续翻到背面", on.isShowingBack)
    }

    @Test
    fun abortInertiaStopsRunningAnimationAndSnapsToNearestFace() {
        val v = newView()
        v.beginDrag(CardFlipMath.Axis.Y)
        v.updateDrag(30f, 0f, 200f)
        v.endDrag(axisVelocityPxPerSec = 1200f, spanPx = 200f, animate = true)
        assertTrue("应进入惯性动画", v.isInertiaRunning)
        assertTrue("abortInertia 应返回已中止", v.abortInertia(animate = false))
        assertTrue("中止后不应还在惯性中", !v.isInertiaRunning && !v.isAnimating)
        // 停在当前角度附近（未走完动画）时也按最近整面落定
        assertEquals(0f, v.progress, 0.001f)
        assertTrue("当前在正面一侧，落定正面", !v.isShowingBack)
    }

    @Test
    fun touchStopMotionFreezeThenSettleNearestFace() {
        val v = newView()
        v.beginDrag(CardFlipMath.Axis.Y)
        v.updateDrag(30f, 0f, 200f)
        v.endDrag(axisVelocityPxPerSec = 1200f, spanPx = 200f, animate = true)
        assertTrue(v.isInertiaRunning)
        assertTrue("惯性中再次触摸应冻结动画", v.stopMotionForTouch())
        assertTrue(!v.isAnimating && !v.isInertiaRunning)
        // 冻结后不立即跳面；轻点松手调 settleToNearestFace 才吸附
        v.settleToNearestFace(animate = false)
        assertEquals(0f, v.progress, 0.001f)
        assertTrue(!v.isShowingBack)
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
        assertTrue(texts.any { it.contains("点击进入背面笔记") })
    }
}

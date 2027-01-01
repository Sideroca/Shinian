package com.sideroca.shinian.ui

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.Button
import android.widget.FrameLayout
import android.widget.TextView
import com.sideroca.shinian.Settings
import com.sideroca.shinian.core.ui.UiActionRegistry
import com.sideroca.shinian.core.ui.UiControlDescriptor
import com.sideroca.shinian.core.ui.UiControlOverride
import com.sideroca.shinian.core.ui.UiControlRegistry
import com.sideroca.shinian.core.ui.UiHitRegion
import com.sideroca.shinian.core.ui.UiNode
import com.sideroca.shinian.core.ui.UiPack
import com.sideroca.shinian.core.ui.UiPageSpec
import com.sideroca.shinian.core.ui.UiSurfaceSpec
import com.sideroca.shinian.core.ui.UiVisualSpec
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UiEngineFoundationViewTest {
    private lateinit var app: Context
    private lateinit var activity: Activity

    @Before
    fun setUp() {
        app = RuntimeEnvironment.getApplication()
        app.getSharedPreferences("shinian", Context.MODE_PRIVATE).edit().clear().commit()
        Settings.init(app as android.app.Application)
        UiControlRuntime.savePack(app, UiPack())
        activity = Robolectric.buildActivity(com.sideroca.shinian.LogActivity::class.java).setup().get()
    }

    @After
    fun tearDown() {
        try { UiControlRuntime.savePack(app, UiPack()) } catch (_: Throwable) {}
    }

    private fun layout(v: View, w: Int = 800, h: Int = 800) {
        v.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)
        )
        v.layout(0, 0, w, h)
    }

    @Test
    fun hitOverlayDoesNotConsumeDownOrDragAndRoutesOnlyTap() {
        val ctrl = UiControlOverride(
            controlId = "home.search",
            actionId = "home.custom"
        )
        UiControlRuntime.savePack(app, UiPack(overrides = mapOf(ctrl.controlId to ctrl)))
        val root = FrameLayout(activity)
        var clicks = 0
        val btn = Button(activity).apply {
            UiControlTags.tag(this, "home.search")
            setOnClickListener { clicks++ }
        }
        root.addView(btn, FrameLayout.LayoutParams(120, 80))
        activity.setContentView(root)
        layout(root, 400, 400)
        btn.layout(0, 0, 120, 80)
        val actions = UiActionRegistry()
        var hits = 0
        actions.register("home.custom") { hits++; true }
        val overlay = UiHitOverlay.install(root, "home", actions)
        layout(root, 400, 400)
        // 旁路 View 自身不再消费 ViewGroup 分发的触摸（滚动手势留给下层）
        val probe = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 10f, 10f, 0)
        try { assertFalse("旁路层自身 dispatch 不应截触摸", overlay.dispatchTouchEvent(probe)) } finally { probe.recycle() }

        val loc = IntArray(2)
        btn.getLocationOnScreen(loc)
        val cx = loc[0] + 40f
        val cy = loc[1] + 40f
        val t0 = SystemClock.uptimeMillis()
        fun ev(action: Int, x: Float, y: Float, time: Long) =
            MotionEvent.obtain(t0, time, action, x, y, 0)
        // DOWN 不消费 → 下层 ScrollView/按钮能收到完整手势
        val down = ev(MotionEvent.ACTION_DOWN, cx, cy, t0)
        try { assertFalse("DOWN 必须放行给下层滚动/按压", UiHitOverlay.dispatchTouch(root, down)) } finally { down.recycle() }
        // 拖动超过 slop → 视为滑动，不执行覆盖动作
        val slop = ViewConfiguration.get(activity).scaledTouchSlop
        val move = ev(MotionEvent.ACTION_MOVE, cx + slop * 3f, cy, t0 + 30)
        try { assertFalse(UiHitOverlay.dispatchTouch(root, move)) } finally { move.recycle() }
        val upDrag = ev(MotionEvent.ACTION_UP, cx + slop * 3f, cy, t0 + 60)
        try { assertFalse("滑动抬手不能触发覆盖动作", UiHitOverlay.dispatchTouch(root, upDrag)) } finally { upDrag.recycle() }
        assertEquals(0, hits)

        // 真点击（位移在 slop 内、短按）→ 消费 UP 并执行覆盖动作
        val t1 = t0 + 500
        val d2 = ev(MotionEvent.ACTION_DOWN, cx, cy, t1)
        try { assertFalse(UiHitOverlay.dispatchTouch(root, d2)) } finally { d2.recycle() }
        val u2 = ev(MotionEvent.ACTION_UP, cx + 2f, cy + 1f, t1 + 50)
        try { assertTrue("有效点击应由覆盖层路由", UiHitOverlay.dispatchTouch(root, u2)) } finally { u2.recycle() }
        assertEquals(1, hits)
        assertEquals("原按钮不应同时触发", 0, clicks)
    }

    @Test
    fun controlApplierAppliesZIndexDrawOrderAndRestoresBaseline() {
        val root = FrameLayout(activity)
        val a = TextView(activity).apply { UiControlTags.tag(this, "t.a"); text = "A" }
        val b = TextView(activity).apply { UiControlTags.tag(this, "t.b"); text = "B" }
        root.addView(a, FrameLayout.LayoutParams(80, 40))
        root.addView(b, FrameLayout.LayoutParams(80, 40))
        layout(root, 200, 200)
        val descs = listOf(
            UiControlDescriptor("t.a", page = "t"),
            UiControlDescriptor("t.b", page = "t")
        )
        val ov = UiControlOverride("t.a", zIndex = 6, visual = UiVisualSpec(alpha = 0.5f))
        UiControlApplier.apply(root, UiControlRegistry(descs.associateBy { it.controlId }, mapOf(ov.controlId to ov)), app.filesDir)
        assertEquals(0.5f, a.alpha, 0.001f)
        assertTrue("zIndex 必须进入绘制层叠（translationZ）", a.translationZ >= 6f)
        assertTrue("高 zIndex 应排在低 zIndex 之前绘制", a.z > b.z)
        // 清掉覆盖：恢复基线
        UiControlApplier.apply(root, UiControlRegistry(descs.associateBy { it.controlId }, emptyMap()), app.filesDir)
        assertEquals(1f, a.alpha, 0.001f)
        assertEquals(0f, a.translationZ, 0.001f)
    }

    @Test
    fun hideTextOverrideHidesLabelAndRestores() {
        val root = FrameLayout(activity)
        val tv = TextView(activity).apply {
            UiControlTags.tag(this, "t.text")
            text = "按钮文字"
            setTextColor(Color.BLACK)
        }
        root.addView(tv, FrameLayout.LayoutParams(120, 40))
        layout(root, 200, 100)
        val descs = listOf(UiControlDescriptor("t.text", page = "t"))
        val ov = UiControlOverride("t.text", visual = UiVisualSpec(hideText = true))
        UiControlApplier.apply(root, UiControlRegistry(descs.associateBy { it.controlId }, mapOf(ov.controlId to ov)), app.filesDir)
        assertEquals("删除文字后布局/文本仍在但不可见", 0, Color.alpha(tv.currentTextColor))
        assertEquals("按钮文字", tv.text.toString())
        UiControlApplier.apply(root, UiControlRegistry(descs.associateBy { it.controlId }, emptyMap()), app.filesDir)
        assertEquals(Color.BLACK, tv.currentTextColor)
    }

    @Test
    fun pageSpecContainerControlIdHiddenAndTagging() {
        val spec = UiPageSpec(
            pageId = "t",
            root = UiNode.Column(
                id = "root", controlId = "box.root", hidden = true,
                children = listOf(
                    UiNode.Row(id = "row", controlId = "box.row", children = listOf(UiNode.Text(id = "txt", text = "你好")))
                )
            )
        )
        val renderer = UiPageSpecRenderer(
            activity, UiActionRegistry(),
            controlTag = { v, id -> UiControlTags.tag(v, id) },
            theme = activity.shinianUiThemeTokens()
        )
        val view = renderer.render(spec)
        val box = UiPageSpecViewQuery.find(view, "box.root")
        assertNotNull("Column 容器应按 controlId 打 tag", box)
        assertEquals(View.GONE, box!!.visibility)
        assertNotNull("Row 容器应按 controlId 打 tag", UiPageSpecViewQuery.find(box, "box.row"))
    }

    @Test
    fun wallPanSliderUiModeSettingAndDialogChoice() {
        assertEquals("hide", Settings.wallPanSliderUiMode())
        Settings.setWallPanSliderUiMode("dim")
        assertEquals("dim", Settings.wallPanSliderUiMode())
        Settings.setWallPanSliderUiMode("weird")
        assertEquals("hide", Settings.wallPanSliderUiMode())
        val spec = DialogPageSpecs.panSpeed("dialog.look.pan_speed", 20, 40, 18, uiMode = "dim")
        val root = spec.root as UiNode.Column
        val choice = root.children.filterIsInstance<UiNode.ChoiceList>()
            .first { it.controlId == "dialog.look.pan_speed.ui_mode" }
        assertEquals(1, choice.selectedIndex)
        assertEquals("dialog.look.pan_speed.ui_mode", choice.actionId)
        assertEquals(2, choice.items.size)
        Settings.setWallPanSliderUiMode("hide")
    }

    @Test
    fun surfaceRendererAppliesFillAndVisibility() {
        val v = View(activity)
        UiSurfaceRenderer.apply(v, UiSurfaceSpec(source = "theme", fillColor = 0xFF123456.toInt()), app.filesDir)
        assertEquals(View.VISIBLE, v.visibility)
        val bg = v.background as android.graphics.drawable.ColorDrawable
        assertEquals(0xFF123456.toInt(), bg.color)
        UiSurfaceRenderer.apply(v, UiSurfaceSpec(source = "override", visible = false), app.filesDir)
        assertEquals(View.GONE, v.visibility)
    }

    @Test
    fun catalogStoreBatchDiscoveryWritesAllOnce() {
        val ctx = activity
        UiControlCatalogStore.beginBatch()
        UiControlCatalogStore.discoverControl(ctx, "batch.page", UiControlDescriptor("batch.a", "A", page = "batch.page"))
        UiControlCatalogStore.discoverControl(ctx, "batch.page", UiControlDescriptor("batch.b", "B", page = "batch.page"))
        UiControlCatalogStore.discoverControl(ctx, "batch.page", UiControlDescriptor("batch.a", "A", page = "batch.page"))
        UiControlCatalogStore.endBatch()
        val ids = UiControlCatalogStore.discoveredDescriptors(ctx, "batch.page").map { it.controlId }.toSet()
        assertEquals(setOf("batch.a", "batch.b"), ids)
    }
}

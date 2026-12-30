package com.sideroca.shinian.ui

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import com.sideroca.shinian.R
import com.sideroca.shinian.Settings
import com.sideroca.shinian.core.ui.UiActionRegistry
import com.sideroca.shinian.core.ui.UiActionState
import com.sideroca.shinian.core.ui.UiCardSpecs
import com.sideroca.shinian.core.ui.UiControlDescriptor
import com.sideroca.shinian.core.ui.UiControlOverride
import com.sideroca.shinian.core.ui.UiControlRegistry
import com.sideroca.shinian.core.ui.UiHitKind
import com.sideroca.shinian.core.ui.UiHitRegion
import com.sideroca.shinian.core.ui.UiNode
import com.sideroca.shinian.core.ui.UiPack
import com.sideroca.shinian.core.ui.UiPageSpec
import com.sideroca.shinian.core.ui.UiShapeStyle
import com.sideroca.shinian.core.ui.UiTextStyle
import com.sideroca.shinian.core.ui.UiVisualSpec
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/**
 * Robolectric View 级回归：UiCardHost Popup 渲染/覆盖/真实点击与开关、参数输入卡、
 * UiHitOverlay 独立命中区与 zIndex、UiControlApplier 恢复基线、ClickSoundFrameLayout 不卡住。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UiCardHostViewTest {

    private lateinit var app: Context
    private lateinit var activity: Activity

    @Before
    fun setUp() {
        app = RuntimeEnvironment.getApplication()
        app.getSharedPreferences("shinian", Context.MODE_PRIVATE).edit().clear().commit()
        Settings.init(app as android.app.Application)
        UiControlRuntime.savePack(app, UiPack())
        try { UiControlRuntime.loadPack(app) } catch (_: Throwable) {}
        activity = Robolectric.buildActivity(com.sideroca.shinian.LogActivity::class.java).setup().get()
    }

    @After
    fun tearDown() {
        try { ClickSoundRuntime.testSink = null } catch (_: Throwable) {}
        try { UiControlRuntime.savePack(app, UiPack()) } catch (_: Throwable) {}
    }

    private fun idle() = ShadowLooper.idleMainLooper()

    private fun layout(v: View, w: Int = 800, h: Int = 1200) {
        v.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.AT_MOST)
        )
        v.layout(0, 0, v.measuredWidth, v.measuredHeight)
    }

    private fun touchView(v: View, action: Int, x: Float, y: Float, downTime: Long, eventTime: Long): Boolean {
        val ev = MotionEvent.obtain(downTime, eventTime, action, x, y, 0)
        return try {
            v.dispatchTouchEvent(ev)
        } finally {
            ev.recycle()
        }
    }

    private fun testCardSpec(actionIdPrefix: String): UiPageSpec = UiPageSpec(
        pageId = "card.test",
        root = UiNode.Column(
            id = "card.test.root",
            children = listOf(
                UiNode.Text(id = "card.test.title", controlId = "card.test.title", text = "标题"),
                UiNode.Slider(
                    id = "card.test.slider", label = "数值", actionId = "$actionIdPrefix.slider",
                    controlId = "card.test.slider", min = 0, max = 10, value = 3, unit = ""
                ),
                UiNode.Switch(
                    id = "card.test.switch", label = "开关", actionId = "$actionIdPrefix.switch",
                    controlId = "card.test.switch", checked = false
                ),
                UiNode.ActionRef(
                    id = "card.test.btn", label = "应用", actionId = "$actionIdPrefix.btn",
                    controlId = "card.test.btn", style = "primary"
                )
            )
        )
    )

    @Test
    fun cardHostRendersStateOverridesAndRealInteractions() {
        val pageId = "card.test"
        for (id in listOf("card.test.title", "card.test.slider", "card.test.switch", "card.test.btn")) {
            UiControlRuntime.discoverControl(app, pageId, UiControlDescriptor(controlId = id, displayName = id, page = pageId))
        }
        UiControlRuntime.savePack(
            app,
            UiPack(
                overrides = mapOf(
                    "card.test.title" to UiControlOverride(
                        controlId = "card.test.title",
                        visual = UiVisualSpec(
                            textStyle = UiTextStyle(fontSizeSp = 18f, textColor = 0xFFFF0000.toInt()),
                            shapeStyle = UiShapeStyle(fillColor = 0xFF0000FF.toInt())
                        )
                    ),
                    "card.test.btn" to UiControlOverride(
                        controlId = "card.test.btn",
                        visual = UiVisualSpec(
                            alpha = 0.7f,
                            shapeStyle = UiShapeStyle(fillColor = 0xFF00FF00.toInt()),
                            textStyle = UiTextStyle(textColor = 0xFF0000FF.toInt())
                        )
                    ),
                    "card.test.switch" to UiControlOverride(
                        controlId = "card.test.switch",
                        visual = UiVisualSpec(textStyle = UiTextStyle(fontSizeSp = 17f))
                    )
                )
            )
        )
        var sliderValue = 7
        var switchChecked = true
        var btnClicks = 0
        val actions = UiActionRegistry()
        actions.register("$pageId.slider", state = { UiActionState(value = sliderValue) }) { args ->
            sliderValue = args?.optInt("value", sliderValue) ?: sliderValue
            true
        }
        actions.register("$pageId.switch", state = { UiActionState(checked = switchChecked) }) { args ->
            switchChecked = args?.optBoolean("checked", switchChecked) ?: switchChecked
            true
        }
        actions.register("$pageId.btn") { btnClicks++; true }
        var dismissed = false
        val popup = UiCardHost.show(
            activity, activity.window.decorView, pageId, testCardSpec(pageId), actions,
            onDismiss = { dismissed = true }
        )
        idle()
        assertNotNull("卡片 Popup 未创建", popup)
        assertTrue("卡片 Popup 应已显示", popup!!.isShowing)
        val content = popup.contentView
        assertTrue("卡片根应为 ClickSoundFrameLayout", content is ClickSoundFrameLayout)
        assertEquals(pageId, (content as ClickSoundFrameLayout).clickSoundPageHint)
        layout(content)

        val title = UiPageSpecViewQuery.find(content, "card.test.title") as TextView
        assertEquals("标题", title.text.toString())
        assertEquals(18f * activity.resources.displayMetrics.scaledDensity, title.textSize, 0.6f)
        assertEquals(0xFFFF0000.toInt(), title.currentTextColor)
        assertNotNull("shapeStyle 应应用背景", title.background)
        assertTrue(title.background is GradientDrawable)

        // Slider 初值来自动作状态（7），而不是节点里的 3
        val sliderBox = UiPageSpecViewQuery.find(content, "card.test.slider")!!
        val seek = findSeekBar(sliderBox)!!
        layout(seek, 600, 60)
        assertEquals(7, seek.progress)
        // 模拟真实触摸拖滑条（fromUser=true）
        val t0 = SystemClock.uptimeMillis()
        touchView(seek, MotionEvent.ACTION_DOWN, 580f, 30f, t0, t0)
        touchView(seek, MotionEvent.ACTION_UP, 580f, 30f, t0, t0 + 40)
        assertTrue("滑条触摸应触发 action 并写入新值，实际 sliderValue=$sliderValue", sliderValue >= 8)
        assertEquals(sliderValue, seek.progress)

        // Switch 初始 checked 来自状态；真实点击切换并回调
        val sw = UiPageSpecViewQuery.find(content, "card.test.switch") as Switch
        assertTrue(sw.isChecked)
        assertEquals(17f * activity.resources.displayMetrics.scaledDensity, sw.textSize, 0.6f)
        sw.performClick()
        idle()
        assertEquals(false, sw.isChecked)
        assertEquals(false, switchChecked)
        sw.performClick()
        idle()
        assertEquals(true, sw.isChecked)
        assertEquals(true, switchChecked)

        // ActionRef 真实点击 + override 外观（alpha/shape/textStyle）
        val btn = UiPageSpecViewQuery.find(content, "card.test.btn")!!
        assertNotNull(btn.background)
        assertEquals(0.7f, btn.alpha, 0.01f)
        val btnLabel = findFirstTextView(btn)!!
        assertEquals(0xFF0000FF.toInt(), btnLabel.currentTextColor)
        btn.performClick()
        assertEquals(1, btnClicks)

        popup.dismiss()
        idle()
        assertTrue("dismiss 应回调 onDismiss", dismissed)
    }

    @Test
    fun cardParamInputCardReadsEditTextAndConfirmCancel() {
        val pageId = "card.param.jump_id"
        var confirmed: String? = "unset"
        var cancelled = false
        var popupRef: PopupWindow? = null
        val actions = UiActionRegistry()
        actions.register("$pageId.cancel") { popupRef?.dismiss(); cancelled = true; true }
        actions.register("$pageId.confirm") {
            val et = UiPageSpecViewQuery.find(popupRef?.contentView, "$pageId.input") as? EditText
            confirmed = et?.text?.toString()
            popupRef?.dismiss()
            true
        }
        val spec = UiCardSpecs.paramInput(pageId, "目标笔记编号", "123", "数字 id")
        popupRef = UiCardHost.show(activity, activity.window.decorView, pageId, spec, actions, focusable = true)
        idle()
        val popup = popupRef!!
        assertTrue(popup.isShowing)
        assertTrue("focusable 卡片应可聚焦", popup.isFocusable)
        val content = popup.contentView
        layout(content)
        val input = UiPageSpecViewQuery.find(content, "$pageId.input") as EditText
        assertEquals("123", input.text.toString())
        input.setText("456789")
        UiPageSpecViewQuery.find(content, "$pageId.confirm")!!.performClick()
        idle()
        assertEquals("456789", confirmed)
        assertFalse(popup.isShowing)

        // 取消路径
        popupRef = UiCardHost.show(activity, activity.window.decorView, pageId, spec, actions, focusable = true)
        idle()
        layout(popupRef!!.contentView)
        UiPageSpecViewQuery.find(popupRef!!.contentView, "$pageId.cancel")!!.performClick()
        idle()
        assertTrue(cancelled)
        assertFalse(popupRef!!.isShowing)
    }

    @Test
    fun hitOverlayUsesIndependentHitRegionZIndexAndFallsBackToPerformClick() {
        val root = FrameLayout(activity)
        val follow = View(activity).apply { UiControlTags.tag(this, "look.settings_bg.follow") }
        val custom = View(activity).apply { UiControlTags.tag(this, "look.settings_bg.custom") }
        root.addView(follow, FrameLayout.LayoutParams(40, 40).apply { leftMargin = 20; topMargin = 20 })
        root.addView(custom, FrameLayout.LayoutParams(40, 40).apply { leftMargin = 120; topMargin = 120 })
        activity.setContentView(root)
        layout(root, 400, 400)
        layout(follow, 40, 40)
        layout(custom, 40, 40)

        UiControlRuntime.savePack(
            app,
            UiPack(
                overrides = mapOf(
                    "look.settings_bg.follow" to UiControlOverride(
                        controlId = "look.settings_bg.follow",
                        zIndex = 1,
                        hit = UiHitRegion(UiHitKind.RECT, 0f, 0f, 300f, 300f)
                    ),
                    "look.settings_bg.custom" to UiControlOverride(
                        controlId = "look.settings_bg.custom",
                        zIndex = 5,
                        hit = UiHitRegion(UiHitKind.OVAL, 0f, 0f, 80f, 80f)
                    )
                )
            )
        )
        val hitActions = ArrayList<String>()
        val actions = UiActionRegistry()
        actions.register("look.settings_bg.follow") { hitActions.add("follow"); true }
        actions.register("look.settings_bg.custom") { hitActions.add("custom"); true }
        val overlay = UiHitOverlay.install(root, "look", actions)
        layout(root, 400, 400)
        val fl = IntArray(2); follow.getLocationOnScreen(fl)
        val cl = IntArray(2); custom.getLocationOnScreen(cl)
        val ovLoc = IntArray(2); overlay.getLocationOnScreen(ovLoc)

        // 命中 custom（zIndex 更高，覆盖 follow 的大命中区）
        val t = SystemClock.uptimeMillis()
        fun tap(rawX: Float, rawY: Float, time: Long) {
            val d = MotionEvent.obtain(time, time, MotionEvent.ACTION_DOWN, rawX, rawY, 0)
            val u = MotionEvent.obtain(time, time + 30, MotionEvent.ACTION_UP, rawX, rawY, 0)
            try {
                overlay.onTouchEvent(d)
                overlay.onTouchEvent(u)
            } finally { d.recycle(); u.recycle() }
        }
        tap(cl[0] + 20f, cl[1] + 20f, t)
        assertEquals(listOf("custom"), hitActions)
        // 落在 follow 大命中区、不在 custom -> follow
        tap(fl[0] + 5f, fl[1] + 5f, t + 100)
        assertEquals(listOf("custom", "follow"), hitActions)
        // 空白处不消费
        val blankDown = MotionEvent.obtain(t + 300, t + 300, MotionEvent.ACTION_DOWN, 390f, 390f, 0)
        try {
            assertFalse("空白处不应被命中层消费", overlay.onTouchEvent(blankDown))
        } finally { blankDown.recycle() }

        // 无 override 时命中层完全不拦截
        UiControlRuntime.savePack(app, UiPack())
        val emptyOverlayHost = FrameLayout(activity)
        val noOv = UiHitOverlay.install(emptyOverlayHost, "look", actions)
        val ev = MotionEvent.obtain(t + 500, t + 500, MotionEvent.ACTION_DOWN, 10f, 10f, 0)
        try { assertFalse(noOv.onTouchEvent(ev)) } finally { ev.recycle() }
    }

    @Test
    fun controlApplierRestoresBaselineAndAppliesChildTextStyle() {
        val root = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val tv = TextView(activity).apply {
            text = "文字"
            setTextColor(Color.BLACK)
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 13f)
            UiControlTags.tag(this, "card.test.action")
        }
        val parent = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            UiControlTags.tag(this, "card.test.parent")
        }
        parent.addView(tv)
        root.addView(parent)
        layout(root, 300, 200)

        val descriptors = listOf(
            UiControlDescriptor("card.test.action", "动作", page = "card.test"),
            UiControlDescriptor("card.test.parent", "容器", page = "card.test")
        )
        val ov = UiControlOverride(
            controlId = "card.test.parent",
            visual = UiVisualSpec(
                alpha = 0.5f,
                scaleX = 1.2f,
                offsetX = 8f,
                shapeStyle = UiShapeStyle(fillColor = 0xFF112233.toInt()),
                textStyle = UiTextStyle(fontSizeSp = 20f, textColor = 0xFFAA0000.toInt())
            )
        )
        val reg = UiControlRegistry(
            descriptors = descriptors.associateBy { it.controlId },
            overrides = mapOf(ov.controlId to ov)
        )
        UiControlApplier.apply(root, reg, app.filesDir)
        assertEquals(0.5f, parent.alpha, 0.01f)
        assertEquals(1.2f, parent.scaleX, 0.01f)
        assertEquals(8f, parent.translationX, 0.01f)
        assertEquals(20f * activity.resources.displayMetrics.scaledDensity, tv.textSize, 0.6f)
        assertEquals(0xFFAA0000.toInt(), tv.currentTextColor)

        // 再次 apply 空 override：恢复基线（不残留 alpha/textStyle/背景）
        UiControlApplier.apply(root, UiControlRegistry(descriptors.associateBy { it.controlId }, emptyMap()), app.filesDir)
        assertEquals(1f, parent.alpha, 0.01f)
        assertEquals(1f, parent.scaleX, 0.01f)
        assertEquals(0f, parent.translationX, 0.01f)
        assertEquals(13f * activity.resources.displayMetrics.scaledDensity, tv.textSize, 0.6f)
        assertEquals(Color.BLACK, tv.currentTextColor)
        assertNull(parent.background)
    }

    private fun findSeekBar(v: View): SeekBar? {
        if (v is SeekBar) return v
        if (v is ViewGroup) for (i in 0 until v.childCount) findSeekBar(v.getChildAt(i))?.let { return it }
        return null
    }

    private fun findFirstTextView(v: View): TextView? {
        if (v is TextView) return v
        if (v is ViewGroup) for (i in 0 until v.childCount) findFirstTextView(v.getChildAt(i))?.let { return it }
        return null
    }
}

package com.sideroca.shinian.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.Switch
import android.widget.TextView
import com.sideroca.shinian.LookActivity
import com.sideroca.shinian.Repo
import com.sideroca.shinian.Settings
import com.sideroca.shinian.core.ui.UiActionRegistry
import com.sideroca.shinian.core.ui.UiControlOverride
import com.sideroca.shinian.core.ui.UiControlRegistry
import com.sideroca.shinian.core.ui.UiHitKind
import com.sideroca.shinian.core.ui.UiHitRegion
import com.sideroca.shinian.core.ui.UiNode
import com.sideroca.shinian.core.ui.UiPack
import com.sideroca.shinian.core.ui.UiPageSpec
import com.sideroca.shinian.core.ui.UiPageSpecCatalog
import com.sideroca.shinian.core.ui.UiShapeStyle
import com.sideroca.shinian.core.ui.UiTabSpec
import com.sideroca.shinian.core.ui.UiTextStyle
import com.sideroca.shinian.core.ui.UiThemeTokens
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

/** 设置页 PageSpec 渲染/迁移/覆盖与 LookActivity 真实控件（lookbar 外壳、Section、Switch）。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LookPageSpecViewTest {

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
        // LookActivity/Room 单例连接跨 Robolectric 测试会变成失效指针，测试结束主动释放
        try { Repo.resetForRecovery() } catch (_: Throwable) {}
        try { UiControlRuntime.savePack(app, UiPack()) } catch (_: Throwable) {}
    }

    private fun layout(v: View, w: Int = 720, h: Int = 2400) {
        v.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.AT_MOST)
        )
        v.layout(0, 0, v.measuredWidth, v.measuredHeight)
    }

    private fun allNodes(root: UiNode): List<UiNode> {
        val out = ArrayList<UiNode>()
        fun walk(n: UiNode) {
            out.add(n)
            when (n) {
                is UiNode.Column -> n.children.forEach(::walk)
                is UiNode.Row -> n.children.forEach(::walk)
                is UiNode.Grid -> n.children.forEach(::walk)
                is UiNode.Card -> n.children.forEach(::walk)
                is UiNode.Section -> n.children.forEach(::walk)
                is UiNode.Tabs -> n.tabs.forEach { tab -> tab.children.forEach(::walk) }
                is UiNode.Stack -> n.children.forEach(::walk)
                is UiNode.Free -> n.children.forEach(::walk)
                is UiNode.Styled -> n.children.forEach(::walk)
                is UiNode.Condition -> n.children.forEach(::walk)
                is UiNode.Repeat -> n.children.forEach(::walk)
                else -> {}
            }
        }
        walk(root)
        return out
    }

    private fun collectTagged(root: View, out: MutableMap<String, View>) {
        UiControlTags.idOf(root)?.let { out[it] = root }
        if (root is ViewGroup) for (i in 0 until root.childCount) collectTagged(root.getChildAt(i), out)
    }

    @Test
    fun defaultLookSpecRendersStableControlIdsAndLookbarShell() {
        val slotRequests = ArrayList<String>()
        val discovered = ArrayList<String>()
        val marker = View(activity)
        val renderer = UiPageSpecRenderer(
            activity, UiActionRegistry(),
            slotProvider = { id, _ -> slotRequests.add(id); if (id == "look.lookbar.view") marker else null },
            theme = UiThemeTokens(),
            controlTag = { v, id -> UiControlTags.tag(v, id) },
            controlDiscovered = { id, _ -> discovered.add(id) }
        )
        val spec = SettingsPageSpec.default()
        val root = renderer.render(spec)
        layout(root)
        assertEquals(listOf("look.lookbar.view"), slotRequests)
        val lookbar = UiPageSpecViewQuery.find(root, "look.lookbar")
        assertNotNull("look.lookbar 外壳缺失", lookbar)
        assertTrue("look.lookbar 应是 Styled 外壳", lookbar is ViewGroup)
        assertNotNull("内部 lookbar view 应挂在外壳内", marker.parent)
        val expected = listOf(
            "look.lookbar", "look.section.bg", "look.section.theme", "look.section.data", "look.section.custom",
            "look.settings_bg.surface", "look.settings_bg.title", "look.settings_bg.follow",
            "look.settings_bg.custom", "look.settings_bg.choose", "look.settings_bg.status",
            "look.settings_bg.clear", "look.settings_bg.panel_title", "look.settings_bg.panel_choose",
            "look.settings_bg.panel_clear", "look.wall_pan", "look.home_ambient", "look.audio_link"
        )
        for (id in expected) {
            assertNotNull("渲染后缺少控件 $id", UiPageSpecViewQuery.find(root, id))
            assertTrue("controlDiscovered 未收到 $id", discovered.contains(id))
        }
        val switch = UiPageSpecViewQuery.find(root, "look.settings_bg.follow") as Switch
        assertEquals("跟随首页壁纸", switch.text.toString())
        // 目录可以列出全部渲染控件（含 Section/lookbar 外壳）
        val descIds = UiPageSpecCatalog.descriptors("look", spec).map { it.controlId }.toSet()
        assertTrue(descIds.containsAll(expected))
    }

    @Test
    fun overridesApplyToSectionTextStyledSwitchSliderActionAndRestore() {
        val spec = SettingsPageSpec.default()
        val renderer = UiPageSpecRenderer(
            activity, UiActionRegistry(), theme = UiThemeTokens(),
            controlTag = { v, id -> UiControlTags.tag(v, id) }
        )
        val root = renderer.render(spec)
        layout(root)
        val descriptors = UiPageSpecCatalog.descriptors("look", spec)
        val overrides = mapOf(
            "look.section.bg" to UiControlOverride(
                controlId = "look.section.bg",
                visual = UiVisualSpec(shapeStyle = UiShapeStyle(fillColor = 0xFF101010.toInt(), alpha = 0.8f))
            ),
            "look.settings_bg.title" to UiControlOverride(
                controlId = "look.settings_bg.title",
                visual = UiVisualSpec(textStyle = UiTextStyle(fontSizeSp = 18f, textColor = Color.RED))
            ),
            "look.settings_bg.follow" to UiControlOverride(
                controlId = "look.settings_bg.follow",
                visual = UiVisualSpec(
                    alpha = 0.6f,
                    shapeStyle = UiShapeStyle(fillColor = 0xFF00FF00.toInt()),
                    textStyle = UiTextStyle(fontSizeSp = 16f, textColor = Color.GREEN)
                ),
                hit = UiHitRegion(UiHitKind.OVAL, 0f, 0f, 120f, 44f)
            ),
            "look.settings_bg.choose" to UiControlOverride(
                controlId = "look.settings_bg.choose",
                visual = UiVisualSpec(
                    shapeStyle = UiShapeStyle(fillColor = 0xFF0000FF.toInt()),
                    textStyle = UiTextStyle(textColor = Color.BLUE)
                )
            ),
            "look.settings_bg.surface" to UiControlOverride(
                controlId = "look.settings_bg.surface",
                visual = UiVisualSpec(shapeStyle = UiShapeStyle(fillColor = 0xFF222222.toInt(), alpha = 0.9f))
            ),
            "look.settings_bg.clear" to UiControlOverride(controlId = "look.settings_bg.clear", hidden = true)
        )
        val reg = UiControlRegistry(descriptors.associateBy { it.controlId }, overrides)
        UiControlApplier.apply(root, reg, app.filesDir)

        val section = UiPageSpecViewQuery.find(root, "look.section.bg")!!
        assertEquals(0.8f, section.alpha, 0.01f)
        assertTrue(section.background is GradientDrawable)
        val title = UiPageSpecViewQuery.find(root, "look.settings_bg.title") as TextView
        assertEquals(18f * activity.resources.displayMetrics.scaledDensity, title.textSize, 0.6f)
        assertEquals(Color.RED, title.currentTextColor)
        val sw = UiPageSpecViewQuery.find(root, "look.settings_bg.follow") as Switch
        assertEquals(0.6f, sw.alpha, 0.01f)
        assertEquals(16f * activity.resources.displayMetrics.scaledDensity, sw.textSize, 0.6f)
        assertEquals(Color.GREEN, sw.currentTextColor)
        assertTrue(sw.background is GradientDrawable)
        assertEquals(UiHitKind.OVAL, reg.hit("look.settings_bg.follow")?.kind)
        val choose = UiPageSpecViewQuery.find(root, "look.settings_bg.choose")!!
        assertTrue(choose.background is GradientDrawable)
        val chooseLabel = findFirstTextView(choose)!!
        assertEquals(Color.BLUE, chooseLabel.currentTextColor)
        val surface = UiPageSpecViewQuery.find(root, "look.settings_bg.surface")!!
        assertEquals(0.9f, surface.alpha, 0.01f)
        assertTrue(surface.background is GradientDrawable)
        assertEquals(View.INVISIBLE, UiPageSpecViewQuery.find(root, "look.settings_bg.clear")!!.visibility)

        // 重新应用空覆盖：基线样式恢复（shape/textStyle 不残留）
        UiControlApplier.apply(root, UiControlRegistry(descriptors.associateBy { it.controlId }, emptyMap()), app.filesDir)
        assertEquals(1f, section.alpha, 0.01f)
        assertNull(section.background)
        assertEquals(14f * activity.resources.displayMetrics.scaledDensity, title.textSize, 0.6f)
        assertNull(title.background)
        assertEquals(1f, sw.alpha, 0.01f)
        assertEquals(View.VISIBLE, UiPageSpecViewQuery.find(root, "look.settings_bg.clear")!!.visibility)
        // visible=false -> GONE
        val hiddenReg = UiControlRegistry(descriptors.associateBy { it.controlId }, mapOf(
            "look.settings_bg.custom" to UiControlOverride(
                controlId = "look.settings_bg.custom",
                visual = UiVisualSpec(visible = false)
            )
        ))
        UiControlApplier.apply(root, hiddenReg, app.filesDir)
        assertEquals(View.GONE, UiPageSpecViewQuery.find(root, "look.settings_bg.custom")!!.visibility)
        UiControlApplier.apply(root, UiControlRegistry(descriptors.associateBy { it.controlId }, emptyMap()), app.filesDir)
        assertEquals(View.VISIBLE, UiPageSpecViewQuery.find(root, "look.settings_bg.custom")!!.visibility)
    }

    @Test
    fun legacyLookPackLoadsMigratedAndRendersWithoutOldSlots() {
        val old = UiPageSpec(
            pageId = "look",
            root = UiNode.Column(id = "look.root", children = listOf(
                UiNode.Section(
                    id = "sec.bg", title = "背景与声音",
                    children = listOf(
                        UiNode.NativeSlot(id = "lb", slotId = "look.lookbar"),
                        UiNode.NativeSlot(id = "bg", slotId = "look.settings_bg"),
                        UiNode.ActionRef(id = "my", label = "我的入口", actionId = "look.theme", controlId = "look.entry.mine"),
                        UiNode.NativeSlot(id = "wp", slotId = "look.wall_pan"),
                        UiNode.NativeSlot(id = "ha", slotId = "look.home_ambient"),
                        UiNode.NativeSlot(id = "al", slotId = "look.audio_link")
                    )
                ),
                UiNode.Tabs(id = "tabs", tabs = listOf(
                    UiTabSpec("adv", "高级", listOf(UiNode.NativeSlot(slotId = "look.settings_bg")))
                ))
            ))
        )
        UiControlRuntime.savePack(app, UiPack(pages = mapOf("look" to old)))
        // 磁盘旧包不应被 load 改写
        val loaded = UiControlRuntime.loadPageSpec(app, "look", SettingsPageSpec.default())
        assertTrue(allNodes(loaded.root).none { it is UiNode.NativeSlot && it.slotId == "look.settings_bg" })
        assertTrue(allNodes(loaded.root).filterIsInstance<UiNode.NativeSlot>().all { it.slotId == "look.lookbar.view" })
        assertTrue(UiControlRuntime.loadPack(app).pages["look"]!!.let { raw ->
            allNodes(raw.root).any { it is UiNode.NativeSlot && it.slotId == "look.settings_bg" }
        })
        assertTrue(allNodes(loaded.root).any { it is UiNode.ActionRef && it.controlId == "look.entry.mine" })

        val slots = ArrayList<String>()
        val marker = View(activity)
        val renderer = UiPageSpecRenderer(
            activity, UiActionRegistry(),
            slotProvider = { id, _ -> slots.add(id); if (id == "look.lookbar.view") marker else null },
            theme = UiThemeTokens(),
            controlTag = { v, id -> UiControlTags.tag(v, id) }
        )
        val root = renderer.render(loaded)
        layout(root)
        assertEquals(listOf("look.lookbar.view"), slots)
        for (id in listOf(
            "look.lookbar", "look.entry.mine", "look.settings_bg.follow", "look.settings_bg.custom",
            "look.settings_bg.choose", "look.wall_pan", "look.home_ambient", "look.audio_link"
        )) {
            assertNotNull("迁移后渲染缺少 $id", UiPageSpecViewQuery.find(root, id))
        }
        assertEquals(2, allNodes(loaded.root).count { it is UiNode.Styled && it.controlId == "look.settings_bg.surface" })
    }

    @Test
    fun catalogJsonExposesLookAndCardControlsAndSchema() {
        val lookCatalog = UiControlRuntime.catalogJson(app, "look")
        assertTrue(lookCatalog.contains("look.lookbar"))
        assertTrue(lookCatalog.contains("look.section.bg"))
        assertTrue(lookCatalog.contains("look.settings_bg.follow"))
        assertTrue(lookCatalog.contains("card.strike"))
        assertTrue(lookCatalog.contains("defaultPageSpec"))
        val cardCatalog = UiControlRuntime.catalogJson(app, "card.strike")
        assertTrue(cardCatalog.contains("card.strike.width"))
        assertTrue(cardCatalog.contains("card.strike.default_switch"))
        val descriptors = UiControlRuntime.descriptors(app, "card.strike").map { it.controlId }.toSet()
        assertTrue(descriptors.containsAll(listOf(
            "card.strike.width", "card.strike.pos", "card.strike.color",
            "card.strike.default_switch", "card.strike.reset", "card.strike.close"
        )))
        val lookDescriptors = UiControlRuntime.descriptors(app, "look").map { it.controlId }.toSet()
        assertTrue(lookDescriptors.contains("look.lookbar"))
        assertTrue(lookDescriptors.contains("look.section.bg"))
        assertTrue(lookDescriptors.contains("look.settings_bg.follow"))
        // chrome（标题/完成/搜索）由 LookActivity 启动时登记，在 smoke 测试里验证 tag 与目录
        // 通过 UiPackStore 保存覆盖后 registry 生效
        UiControlRuntime.savePack(app, UiPack(overrides = mapOf(
            "card.strike.width" to UiControlOverride(
                controlId = "card.strike.width",
                visual = UiVisualSpec(shapeStyle = UiShapeStyle(fillColor = Color.YELLOW))
            )
        )))
        val reg = UiControlRuntime.registry(app, "card.strike")
        assertEquals(Color.YELLOW, reg.visual("card.strike.width")?.shapeStyle?.fillColor)
    }

    @Test
    fun lookActivitySmokeExposesStableControlIdsAndClickInteractions() {
        val intent = Intent(app, LookActivity::class.java).putExtra("pageId", -1L)
        val act = Robolectric.buildActivity(LookActivity::class.java, intent).setup().get()
        ShadowLooper.idleMainLooper()
        val content = act.findViewById<View>(android.R.id.content)
        val tagged = LinkedHashMap<String, View>()
        collectTagged(content, tagged)
        for (id in listOf(
            "look.chrome.title", "look.chrome.done", "look.chrome.search",
            "look.lookbar", "look.lookbar.scrim", "look.lookbar.wall_custom",
            "look.section.bg", "look.section.theme", "look.section.data", "look.section.custom",
            "look.settings_bg.follow", "look.settings_bg.custom", "look.settings_bg.choose",
            "look.settings_bg.surface", "look.wall_pan", "look.home_ambient", "look.audio_link"
        )) {
            assertTrue("LookActivity 缺少稳定控件 $id；实际=${tagged.keys.take(40)}", tagged.containsKey(id))
        }
        // 真实点击“跟随首页壁纸”开关：写 Settings + 同步另一个开关
        val follow = tagged["look.settings_bg.follow"] as? Switch
        assertNotNull("follow 应为 Switch", follow)
        assertEquals("theme", Settings.settingsWallMode())
        follow!!.performClick()
        ShadowLooper.idleMainLooper()
        assertEquals("follow", Settings.settingsWallMode())
        assertTrue(follow.isChecked)
        follow.performClick()
        ShadowLooper.idleMainLooper()
        assertEquals("theme", Settings.settingsWallMode())
        assertFalse(follow.isChecked)

        // 点击完成关闭页面
        tagged["look.chrome.done"]!!.performClick()
        assertTrue("点击完成应关闭 LookActivity", act.isFinishing)
    }

    private fun findFirstTextView(v: View): TextView? {
        if (v is TextView) return v
        if (v is ViewGroup) for (i in 0 until v.childCount) findFirstTextView(v.getChildAt(i))?.let { return it }
        return null
    }
}

package com.sideroca.shinian.core.ui

import com.sideroca.shinian.ui.SettingsPageSpec
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * #11/#27/#28 纯 JVM 回归：设置页背景 PageSpec 切片、控件 override 导出改导入路径、
 * 卡片 PageSpec 契约与默认规格。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UiUiFreedomTest {

    private class MemStorage : UiPackStorage {
        val files = LinkedHashMap<String, String>()
        override fun readText(name: String): String? = files[name]?.takeIf { it.isNotEmpty() }
        override fun writeText(name: String, text: String) { files[name] = text }
        override fun length(name: String): Long = files[name]?.toByteArray(Charsets.UTF_8)?.size?.toLong() ?: 0L
        override fun copy(fromName: String, toName: String): Boolean {
            val t = files[fromName]
            if (t.isNullOrEmpty()) return false
            files[toName] = t
            return true
        }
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

    private fun controlIdsOf(spec: UiPageSpec): Set<String> =
        allNodes(spec.root).mapNotNull { n ->
            when (n) {
                is UiNode.ActionRef -> n.controlId
                is UiNode.Slider -> n.controlId
                is UiNode.Switch -> n.controlId
                is UiNode.SearchField -> n.controlId
                is UiNode.InputField -> n.controlId
                is UiNode.ChoiceList -> n.controlId
                is UiNode.ControlRef -> n.controlId
                is UiNode.Text -> n.controlId
                is UiNode.Styled -> n.controlId
                else -> null
            }?.takeIf { it.isNotBlank() }
        }.toSet()

    @Test
    fun settingsBgIsPageSpecNodesWithStableControlIds() {
        val spec = SettingsPageSpec.default()
        val nodes = allNodes(spec.root)
        // 默认不再用 NativeSlot look.settings_bg；旧 UiPack 里仍写 NativeSlot 时由宿主 slotProvider 兜底渲染
        assertTrue(nodes.none { it is UiNode.NativeSlot && it.slotId == "look.settings_bg" })
        // 其余可安全拆的入口也改为 ActionRef；只保留 look.lookbar 原生槽
        val remainingSlots = nodes.filterIsInstance<UiNode.NativeSlot>().map { it.slotId }
        assertEquals(listOf("look.lookbar"), remainingSlots)

        val ids = controlIdsOf(spec)
        for (id in listOf(
            "look.settings_bg.title", "look.settings_bg.follow", "look.settings_bg.custom",
            "look.settings_bg.choose", "look.settings_bg.status", "look.settings_bg.clear",
            "look.settings_bg.panel_title", "look.settings_bg.panel_choose", "look.settings_bg.panel_clear",
            "look.wall_pan", "look.home_ambient", "look.audio_link"
        )) {
            assertTrue("缺少稳定 controlId：$id", ids.contains(id))
        }
        val switches = nodes.filterIsInstance<UiNode.Switch>().map { it.controlId }.toSet()
        assertTrue(switches.contains("look.settings_bg.follow"))
        assertTrue(switches.contains("look.settings_bg.custom"))

        val actionIds = nodes.filterIsInstance<UiNode.ActionRef>().map { it.actionId }.toSet()
        for (aid in listOf(
            "look.settings_bg.follow", "look.settings_bg.custom", "look.settings_bg.choose",
            "look.settings_bg.clear", "look.settings_bg.panel_choose", "look.settings_bg.panel_clear",
            "look.wall_pan", "look.home_ambient", "look.audio_link"
        )) {
            assertTrue("缺少 actionId：$aid", actionIds.contains(aid) || aid in listOf("look.settings_bg.follow", "look.settings_bg.custom"))
            assertTrue("actionIds 清单缺少：$aid", SettingsPageSpec.actionIds.contains(aid))
        }
        val issues = UiPageValidator.validate(spec).filter { it.severity == "error" }
        assertTrue("默认设置页 PageSpec 不应有 error：$issues", issues.isEmpty())

        // 目录提取应包含新的稳定控件，供 UiPack.overrides 过滤/命中/编辑器使用
        val descIds = UiPageSpecCatalog.descriptors("look", spec).map { it.controlId }.toSet()
        assertTrue(descIds.containsAll(listOf(
            "look.settings_bg.follow", "look.settings_bg.custom", "look.settings_bg.choose",
            "look.settings_bg.clear", "look.settings_bg.panel_choose", "look.settings_bg.panel_clear",
            "look.settings_bg.title", "look.settings_bg.status", "look.settings_bg.surface"
        )))
    }

    @Test
    fun settingsBgOverrideSurvivesExportModifyImport() {
        val store = MemStorage()
        val pack = UiPack(
            name = "settings-bg-test",
            overrides = mapOf(
                "look.settings_bg.follow" to UiControlOverride(
                    controlId = "look.settings_bg.follow",
                    visual = UiVisualSpec(
                        shapeStyle = UiShapeStyle(cornerRadiusDp = 10f, fillColor = 0xFF223344.toInt()),
                        textStyle = UiTextStyle(fontSizeSp = 13.5f, italic = true)
                    )
                )
            ),
            pages = mapOf(
                "card.paper" to UiCardSpecs.paper(45, 60)
            )
        )
        UiPackStore.savePack(store, pack)
        val exported = UiPackStore.exportPackJson(store)
        assertTrue(exported.contains("look.settings_bg.follow"))
        val json = JSONObject(exported)
        // 模拟 AI 只改 JSON：改气泡复选框的 shapeStyle / textStyle / 可见性 / 命中区
        val ov = json.getJSONObject("overrides").getJSONObject("look.settings_bg.follow")
        ov.getJSONObject("visual").getJSONObject("shapeStyle").put("cornerRadiusDp", 18.0)
        ov.getJSONObject("visual").getJSONObject("textStyle").put("fontSizeSp", 16.0)
        ov.getJSONObject("visual").put("visible", true)
        ov.getJSONObject("hit").put("kind", "OVAL").put("width", 120.0).put("height", 60.0)
        // 再加一个气泡按钮 override
        json.getJSONObject("overrides").put(
            "look.settings_bg.choose",
            JSONObject().put("controlId", "look.settings_bg.choose").put("hidden", true)
        )
        assertTrue(UiPackStore.importPackJson(store, json.toString()))

        val loaded = UiPackStore.loadPack(store)
        assertNotNull(loaded.pages["card.paper"])
        val descs = UiPageSpecCatalog.descriptors("look", SettingsPageSpec.default())
        val registry = UiControlRegistryBuilder.build(descs, loaded.overrides, loaded.batch, "look")
        val visual = registry.visual("look.settings_bg.follow")
        assertNotNull(visual)
        assertEquals(18f, visual!!.shapeStyle?.cornerRadiusDp)
        assertEquals(16f, visual.textStyle?.fontSizeSp)
        assertEquals(true, visual.visible)
        assertEquals(UiHitKind.OVAL, registry.hit("look.settings_bg.follow")?.kind)
        assertEquals(120f, registry.hit("look.settings_bg.follow")?.width)
        assertTrue(registry.overrides.containsKey("look.settings_bg.choose"))
        assertEquals(true, registry.overrides["look.settings_bg.choose"]?.hidden)
    }

    @Test
    fun legacyPackWithSettingsBgNativeSlotStillLoadsAndRoundTrips() {
        // 旧 UiPack.pages.look 里仍写 NativeSlot look.settings_bg：解析不能坏，默认新树不会覆盖旧包。
        val oldSpec = UiPageSpec(
            pageId = "look",
            root = UiNode.Column(children = listOf(UiNode.NativeSlot(slotId = "look.settings_bg")))
        )
        val pack = UiPack(pages = mapOf("look" to oldSpec))
        val copy = UiPack.fromJson(JSONObject(pack.toJson().toString()))
        val slot = allNodes(copy.pages["look"]!!.root).filterIsInstance<UiNode.NativeSlot>().firstOrNull()
        assertEquals("look.settings_bg", slot?.slotId)
        // 旧包保留在 UiPackStore 里，新默认树只作为 default 传入，不会覆盖 pages.look
        val store = MemStorage()
        UiPackStore.savePack(store, pack)
        val loaded = UiPackStore.loadPageSpec(store, "look", SettingsPageSpec.default())
        assertTrue(allNodes(loaded.root).any { it is UiNode.NativeSlot && it.slotId == "look.settings_bg" })
    }

    @Test
    fun cardSpecsAreValidOverridableAndHostIndependent() {
        val paper = UiCardSpecs.paper(40, 60)
        val font = UiCardSpecs.fontSize(120, 100, 45)
        for (spec in listOf(paper, font)) {
            assertEquals(0, UiPageValidator.validate(spec).count { it.severity == "error" })
            val round = UiPageSpec.fromJson(JSONObject(spec.toJson().toString()))
            assertEquals(spec.pageId, round.pageId)
            assertEquals(spec.toJson().toString(), round.toJson().toString())
            val ids = controlIdsOf(spec)
            assertTrue(ids.isNotEmpty())
            assertTrue(ids.all { it.startsWith(spec.pageId + ".") })
        }
        assertTrue(UiCardSpecs.actionIds(paper).containsAll(listOf(
            "card.paper.height", "card.paper.default_height", "card.paper.color",
            "card.paper.set_default_color", "card.paper.clear", "card.paper.cancel", "card.paper.apply"
        )))
        assertTrue(UiCardSpecs.actionIds(font).containsAll(listOf(
            "card.font_size.current", "card.font_size.default", "card.font_size.preset_85",
            "card.font_size.preset_180", "card.font_size.cancel", "card.font_size.reset",
            "card.font_size.set_default", "card.font_size.apply"
        )))
        val paperIds = controlIdsOf(paper)
        assertTrue(paperIds.containsAll(listOf(
            "card.paper.title", "card.paper.height", "card.paper.default_height",
            "card.paper.color", "card.paper.set_default_color",
            "card.paper.clear", "card.paper.cancel", "card.paper.apply"
        )))
        val fontIds = controlIdsOf(font)
        assertTrue(fontIds.containsAll(listOf(
            "card.font_size.value", "card.font_size.current", "card.font_size.default",
            "card.font_size.preset_85", "card.font_size.preset_180",
            "card.font_size.cancel", "card.font_size.reset", "card.font_size.set_default", "card.font_size.apply"
        )))
        assertTrue(UiCardSpecs.isCardPage("card.paper"))
        assertFalse(UiCardSpecs.isCardPage("look"))
        assertEquals("card.x", UiCardSpecs.pageId("x"))
        assertEquals("card.x", UiCardSpecs.pageId("card.x"))

        // 卡片 PageSpec 可被 UiPack.pages 整卡覆盖，也可按 controlId 覆盖外观/命中
        val pack = UiPack(
            pages = mapOf(UiCardSpecs.PAPER to paper),
            overrides = mapOf(
                "card.paper.apply" to UiControlOverride(
                    controlId = "card.paper.apply",
                    visual = UiVisualSpec(shapeStyle = UiShapeStyle(cornerRadiusDp = 14f)),
                    hit = UiHitRegion(UiHitKind.RECT, 0f, 0f, 140f, 60f)
                )
            )
        )
        val resolved = UiCardSpecs.resolveSpec(pack, UiCardSpecs.PAPER, UiCardSpecs.paper(10, 10))
        assertTrue(allNodes(resolved.root).any { it is UiNode.Slider && it.controlId == "card.paper.height" && it.value == 40 })
        val descs = UiPageSpecCatalog.descriptors(UiCardSpecs.PAPER, paper)
        val registry = UiControlRegistryBuilder.build(descs, pack.overrides, emptyList(), UiCardSpecs.PAPER)
        assertEquals(14f, registry.visual("card.paper.apply")?.shapeStyle?.cornerRadiusDp)
        assertEquals(140f, registry.hit("card.paper.apply")?.width)
        // 非卡片页解析不到默认规格
        assertEquals(null, UiCardSpecs.defaultSpec("card.unknown"))
    }

    @Test
    fun textAndStyledNodeControlIdsAndActionStateExtrasRoundTrip() {
        val spec = UiPageSpec(
            pageId = "look",
            root = UiNode.Column(children = listOf(
                UiNode.Text(id = "t", text = "标题", style = "body", controlId = "look.t"),
                UiNode.Styled(id = "s", controlId = "look.s", children = listOf(
                    UiNode.Text(id = "t2", text = "子", controlId = "look.t2")
                ))
            ))
        )
        val copy = UiPageSpec.fromJson(JSONObject(spec.toJson().toString()))
        val children = (copy.root as UiNode.Column).children
        assertEquals("look.t", (children[0] as UiNode.Text).controlId)
        assertEquals("look.s", (children[1] as UiNode.Styled).controlId)
        assertEquals("look.t2", (((children[1] as UiNode.Styled).children[0]) as UiNode.Text).controlId)
        assertEquals(setOf("look.t", "look.t2", "look.s"), controlIdsOf(copy))

        val actions = UiActionRegistry()
        actions.register("card.paper.height", state = {
            UiActionState(checked = true, value = 42, label = "高度")
        }) { true }
        val st = actions.state("card.paper.height")
        assertEquals(true, st?.checked)
        assertEquals(42, st?.value)
        assertEquals("高度", st?.label)
    }
}

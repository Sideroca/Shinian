package com.sideroca.shinian.core.ui

import com.sideroca.shinian.ui.DialogPageSpecs
import com.sideroca.shinian.ui.SettingsPageSpec
import com.sideroca.shinian.ui.UiPageNodeMath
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
                is UiNode.Section -> n.controlId
                else -> null
            }?.takeIf { it.isNotBlank() }
        }.toSet()

    @Test
    fun settingsBgIsPageSpecNodesWithStableControlIds() {
        val spec = SettingsPageSpec.default()
        val nodes = allNodes(spec.root)
        // 默认不再用 NativeSlot look.settings_bg；旧 UiPack 里仍写 NativeSlot 时由宿主 slotProvider 兜底渲染
        assertTrue(nodes.none { it is UiNode.NativeSlot && it.slotId == "look.settings_bg" })
        // 其余可安全拆的入口也改为 ActionRef；look.lookbar 变成 Styled 外壳 + 内部 view 槽
        val remainingSlots = nodes.filterIsInstance<UiNode.NativeSlot>().map { it.slotId }
        assertEquals(listOf("look.lookbar.view"), remainingSlots)

        val ids = controlIdsOf(spec)
        for (id in listOf(
            "look.lookbar", "look.section.bg", "look.section.theme", "look.section.data", "look.section.custom",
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
        val hitObj = ov.optJSONObject("hit") ?: JSONObject().also { ov.put("hit", it) }
        hitObj.put("kind", "OVAL").put("width", 120.0).put("height", 60.0)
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
    fun legacyLookNativeSlotsMigrateAtLoadPreservingOtherNodes() {
        val old = UiPageSpec(
            pageId = "look",
            root = UiNode.Column(
                id = "look.root",
                children = listOf(
                    UiNode.Section(
                        id = "sec.bg",
                        title = "背景与声音",
                        children = listOf(
                            UiNode.NativeSlot(id = "lookbar_slot", slotId = "look.lookbar"),
                            UiNode.NativeSlot(id = "settings_bg_slot", slotId = "look.settings_bg"),
                            UiNode.ActionRef(
                                id = "custom.entry",
                                label = "用户自己加的入口",
                                actionId = "look.custom_style",
                                controlId = "look.entry.custom"
                            ),
                            UiNode.NativeSlot(id = "wall_slot", slotId = "look.wall_pan"),
                            UiNode.NativeSlot(id = "ambient_slot", slotId = "look.home_ambient"),
                            UiNode.NativeSlot(id = "audio_slot", slotId = "look.audio_link")
                        )
                    ),
                    UiNode.Tabs(
                        id = "look.tabs",
                        tabs = listOf(
                            UiTabSpec(
                                "advanced", "高级",
                                listOf(UiNode.NativeSlot(slotId = "look.settings_bg"))
                            )
                        )
                    )
                )
            )
        )
        val migrated = SettingsPageSpec.migrateLegacy(old)
        assertEquals("look", migrated.pageId)
        val nodes = allNodes(migrated.root)
        assertTrue(nodes.none { it is UiNode.NativeSlot && it.slotId == "look.settings_bg" })
        assertTrue(nodes.none { it is UiNode.NativeSlot && it.slotId == "look.wall_pan" })
        assertTrue(nodes.none { it is UiNode.NativeSlot && it.slotId == "look.home_ambient" })
        assertTrue(nodes.none { it is UiNode.NativeSlot && it.slotId == "look.audio_link" })
        // 旧 look.lookbar 槽迁移为 Styled 外壳 + 内部 look.lookbar.view 槽
        assertEquals(listOf("look.lookbar.view"), nodes.filterIsInstance<UiNode.NativeSlot>().map { it.slotId })
        // 新 settings_bg 节点与子控件稳定 id 出现（包括 Tabs 内那一个旧槽）
        val ids = controlIdsOf(migrated)
        assertTrue(ids.containsAll(listOf(
            "look.lookbar", "look.settings_bg.follow", "look.settings_bg.custom", "look.settings_bg.choose",
            "look.settings_bg.surface", "look.wall_pan", "look.home_ambient", "look.audio_link"
        )))
        assertEquals(2, nodes.count { it is UiNode.Styled && it.controlId == "look.settings_bg.surface" })
        // 用户自己加的节点原样保留，位置/顺序保持
        val sec = ((migrated.root as UiNode.Column).children[0]) as UiNode.Section
        assertEquals("look.lookbar", (sec.children[0] as UiNode.Styled).controlId)
        assertEquals("look.settings_bg.surface", (sec.children[1] as UiNode.Styled).controlId)
        assertEquals("look.entry.custom", (sec.children[2] as UiNode.ActionRef).controlId)
        assertEquals("look.wall_pan", (sec.children[3] as UiNode.ActionRef).controlId)
        assertEquals("look.home_ambient", (sec.children[4] as UiNode.ActionRef).controlId)
        assertEquals("look.audio_link", (sec.children[5] as UiNode.ActionRef).controlId)
        // 幂等
        val twice = SettingsPageSpec.migrateLegacy(migrated)
        assertEquals(migrated.toJson().toString(), twice.toJson().toString())
        // 纯 core 替换器也能处理 Styled/嵌套容器
        val nested = UiNode.Column(children = listOf(
            UiNode.Styled(children = listOf(UiNode.NativeSlot(slotId = "x"))),
            UiNode.Condition(children = listOf(UiNode.NativeSlot(slotId = "x")))
        ))
        val replaced = UiPageSpecMigrations.replaceNativeSlot(nested, "x", UiNode.Text(text = "新"))
        val replacedNodes = allNodes(replaced)
        assertTrue(replacedNodes.none { it is UiNode.NativeSlot })
        assertEquals(2, replacedNodes.count { it is UiNode.Text && it.text == "新" })
    }

    @Test
    fun migratedLookSpecStillWorksWithOverridesAndLegacyPackStore() {
        val oldSpec = UiPageSpec(
            pageId = "look",
            root = UiNode.Column(children = listOf(
                UiNode.NativeSlot(slotId = "look.settings_bg"),
                UiNode.NativeSlot(slotId = "look.wall_pan")
            ))
        )
        val store = MemStorage()
        UiPackStore.savePack(store, UiPack(pages = mapOf("look" to oldSpec)))
        val raw = UiPackStore.loadPageSpec(store, "look", SettingsPageSpec.default())
        val migrated = SettingsPageSpec.migrateLegacy(raw)
        val descIds = UiPageSpecCatalog.descriptors("look", migrated).map { it.controlId }.toSet()
        assertTrue(descIds.contains("look.settings_bg.follow"))
        assertTrue(descIds.contains("look.settings_bg.choose"))
        assertTrue(descIds.contains("look.wall_pan"))
        val pack = UiPack(
            pages = mapOf("look" to migrated),
            overrides = mapOf(
                "look.settings_bg.custom" to UiControlOverride(
                    controlId = "look.settings_bg.custom",
                    visual = UiVisualSpec(
                        shapeStyle = UiShapeStyle(cornerRadiusDp = 16f),
                        textStyle = UiTextStyle(fontSizeSp = 15f)
                    ),
                    hit = UiHitRegion(UiHitKind.RECT, 0f, 0f, 200f, 56f)
                )
            )
        )
        val registry = UiControlRegistryBuilder.build(
            UiPageSpecCatalog.descriptors("look", migrated),
            pack.overrides, pack.batch, "look"
        )
        assertEquals(16f, registry.visual("look.settings_bg.custom")?.shapeStyle?.cornerRadiusDp)
        assertEquals(15f, registry.visual("look.settings_bg.custom")?.textStyle?.fontSizeSp)
        assertEquals(200f, registry.hit("look.settings_bg.custom")?.width)
    }

    @Test
    fun sliderParamCardsAreValidAndRoundTripWithDisplayScale() {
        for (id in listOf(
            UiCardSpecs.BOLD, UiCardSpecs.ITALIC, UiCardSpecs.ALPHA,
            UiCardSpecs.QUOTE, UiCardSpecs.PARA_GAP
        )) {
            val spec = UiCardSpecs.defaultSpec(id)!!
            assertEquals(id, spec.pageId)
            assertEquals(0, UiPageValidator.validate(spec).count { it.severity == "error" })
            val ids = controlIdsOf(spec)
            assertTrue(ids.containsAll(listOf(
                "$id.current", "$id.default", "$id.cancel", "$id.apply", "$id.title", "$id.hint"
            )))
            val actionIds = UiCardSpecs.actionIds(spec).toSet()
            assertTrue(actionIds.containsAll(listOf(
                "$id.current", "$id.default", "$id.cancel", "$id.apply"
            )))
            val round = UiPageSpec.fromJson(JSONObject(spec.toJson().toString()))
            assertEquals(spec.toJson().toString(), round.toJson().toString())
        }
        val bold = UiCardSpecs.bold(28, 100)
        val boldSliders = allNodes(bold.root).filterIsInstance<UiNode.Slider>()
        assertEquals(2, boldSliders.size)
        assertEquals(28, boldSliders[0].value)
        assertEquals(0.01f, boldSliders[0].valueScale)
        assertEquals(2, boldSliders[0].valueDecimals)
        val boldJson = JSONObject(bold.toJson().toString())
        val rootChildren = boldJson.getJSONObject("root").getJSONArray("children")
        val sliderObj = rootChildren.getJSONObject(1)
        assertEquals(0.01, sliderObj.getDouble("valueScale"), 1e-6)
        val roundSlider = UiPageSpec.fromJson(bold.toJson()).root.let {
            (it as UiNode.Column).children[1] as UiNode.Slider
        }
        assertEquals(0.01f, roundSlider.valueScale)
        assertEquals(2, roundSlider.valueDecimals)

        // 显示格式化：28 → 0.28；整数不变
        assertEquals("加粗力度：0.28", UiPageNodeMath.sliderLabel("加粗力度", 28, "", 0.01f, 2))
        assertEquals("加粗力度：1.00", UiPageNodeMath.sliderLabel("加粗力度", 100, "", 0.01f, 2))
        assertEquals("引用缩进：16 px", UiPageNodeMath.sliderLabel("引用缩进", 16, " px"))
        assertEquals("文字透明度：180 / 255", UiPageNodeMath.sliderLabel("文字透明度", 180, " / 255"))
        // 覆盖 + 批次组合：卡片控件可走 override，继承页规格
        val spec = UiCardSpecs.alpha(120, 200)
        val pack = UiPack(
            pages = mapOf(UiCardSpecs.ALPHA to spec),
            overrides = mapOf(
                "card.alpha.apply" to UiControlOverride(
                    controlId = "card.alpha.apply",
                    visual = UiVisualSpec(shapeStyle = UiShapeStyle(fillColor = 0xFF223344.toInt())),
                    hit = UiHitRegion(UiHitKind.OVAL, 0f, 0f, 100f, 44f)
                )
            ),
            batch = listOf(UiBatchRule(targets = "card.alpha.*", fillColor = 0x11223344, backgroundOnly = true))
        )
        val resolved = UiCardSpecs.resolveSpec(pack, UiCardSpecs.ALPHA, UiCardSpecs.alpha(10, 10))
        val alphaSliders = allNodes(resolved.root).filterIsInstance<UiNode.Slider>()
        assertEquals(120, alphaSliders[0].value)
        assertEquals(200, alphaSliders[1].value)
        val registry = UiControlRegistryBuilder.build(
            UiPageSpecCatalog.descriptors(UiCardSpecs.ALPHA, spec),
            pack.overrides, pack.batch, UiCardSpecs.ALPHA
        )
        // 显式 override 优先于 batch
        assertEquals(0xFF223344.toInt(), registry.visual("card.alpha.apply")?.shapeStyle?.fillColor)
        assertTrue(registry.overrides.containsKey("card.alpha.apply"))
        assertEquals(100f, registry.hit("card.alpha.apply")?.width)
    }

    @Test
    fun lookParameterDialogSpecsArePageSpecWithDynamicValues() {
        val ambient = DialogPageSpecs.lookHomeAmbient(
            "dialog.look.home_ambient", 60, "当前：未设置", "启用"
        )
        assertEquals(0, UiPageValidator.validate(ambient).count { it.severity == "error" })
        val ambientIds = controlIdsOf(ambient)
        assertTrue(ambientIds.containsAll(listOf(
            "dialog.look.home_ambient.status", "dialog.look.home_ambient.volume",
            "dialog.look.home_ambient.toggle", "dialog.look.home_ambient.pick",
            "dialog.look.home_ambient.remove", "dialog.look.home_ambient.confirm"
        )))
        val ambientSlider = allNodes(ambient.root).filterIsInstance<UiNode.Slider>().first()
        assertEquals(60, ambientSlider.value)
        assertTrue(allNodes(ambient.root).none { it is UiNode.NativeSlot })

        val link = DialogPageSpecs.lookAudioLink(
            "dialog.look.audio_link",
            "{\"widthDp\":1.6,\"alphaPct\":100,\"glowPct\":45}",
            1.6f, 88, 30, "当前：默认银白细线（未导入图片）"
        )
        assertEquals(0, UiPageValidator.validate(link).count { it.severity == "error" })
        val linkNodes = allNodes(link.root)
        assertTrue(linkNodes.none { it is UiNode.NativeSlot })
        val width = linkNodes.filterIsInstance<UiNode.Slider>().first { it.controlId.endsWith(".width") }
        assertEquals(160, width.value)
        assertEquals(0.01f, width.valueScale)
        assertEquals(1, width.valueDecimals)
        val jsonInput = linkNodes.filterIsInstance<UiNode.InputField>().first { it.controlId == "dialog.look.audio_link.json" }
        assertEquals(false, jsonInput.singleLine)
        assertEquals(
            setOf("dialog.look.audio_link.width", "dialog.look.audio_link.alpha", "dialog.look.audio_link.glow",
                "dialog.look.audio_link.choose_image", "dialog.look.audio_link.clear_image",
                "dialog.look.audio_link.apply_json", "dialog.look.audio_link.reset_default",
                "dialog.look.audio_link.confirm"),
            UiCardSpecs.actionIds(link).toSet()
        )

        val pan = DialogPageSpecs.panSpeed("dialog.look.pan_speed", 20, 40, 18, sliderMs = 800)
        assertEquals(0, UiPageValidator.validate(pan).count { it.severity == "error" })
        val panNodes = allNodes(pan.root)
        assertTrue(panNodes.none { it is UiNode.NativeSlot && it.slotId == "dialog.look.pan_speed.ms_row" })
        val msInput = panNodes.filterIsInstance<UiNode.InputField>()
            .first { it.controlId == "dialog.look.pan_speed.ms_input" }
        assertEquals("0.80", msInput.value)
        assertTrue(panNodes.any { it is UiNode.NativeSlot && it.slotId == "dialog.look.pan_speed.preview" })
    }

    @Test
    fun strikeAndShadowCardsDefineStableControlsDefaultsAndOverrides() {
        val strike = UiCardSpecs.defaultSpec(UiCardSpecs.STRIKE)!!
        assertEquals("card.strike", strike.pageId)
        assertEquals(0, UiPageValidator.validate(strike).count { it.severity == "error" })
        val strikeIds = controlIdsOf(strike)
        assertTrue(strikeIds.containsAll(listOf(
            "card.strike.title", "card.strike.hint", "card.strike.width", "card.strike.pos",
            "card.strike.color", "card.strike.follow", "card.strike.default_switch",
            "card.strike.reset", "card.strike.close"
        )))
        assertEquals(
            setOf("card.strike.width", "card.strike.pos", "card.strike.color",
                "card.strike.follow", "card.strike.default_switch",
                "card.strike.reset", "card.strike.close"),
            UiCardSpecs.actionIds(strike).toSet()
        )
        val strikeSliders = allNodes(strike.root).filterIsInstance<UiNode.Slider>()
        val width = strikeSliders.first { it.controlId == "card.strike.width" }
        assertEquals(11, width.value)
        assertEquals(0.1f, width.valueScale)
        assertEquals(1, width.valueDecimals)
        assertEquals("dp", width.unit)
        val pos = strikeSliders.first { it.controlId == "card.strike.pos" }
        assertEquals(0, pos.value)
        assertEquals(-30, pos.min)
        assertEquals(30, pos.max)
        assertEquals("%", pos.unit)

        val shadow = UiCardSpecs.defaultSpec(UiCardSpecs.SHADOW)!!
        assertEquals("card.shadow", shadow.pageId)
        assertEquals(0, UiPageValidator.validate(shadow).count { it.severity == "error" })
        val shadowIds = controlIdsOf(shadow)
        assertTrue(shadowIds.containsAll(listOf(
            "card.shadow.title", "card.shadow.hint", "card.shadow.radius", "card.shadow.dx",
            "card.shadow.dy", "card.shadow.alpha", "card.shadow.color", "card.shadow.default_switch",
            "card.shadow.reset", "card.shadow.close"
        )))
        assertEquals(
            setOf("card.shadow.radius", "card.shadow.dx", "card.shadow.dy", "card.shadow.alpha",
                "card.shadow.color", "card.shadow.default_switch",
                "card.shadow.reset", "card.shadow.close"),
            UiCardSpecs.actionIds(shadow).toSet()
        )
        val shadowSliders = allNodes(shadow.root).filterIsInstance<UiNode.Slider>()
        assertEquals(40, shadowSliders.first { it.controlId == "card.shadow.radius" }.value)
        assertEquals(0, shadowSliders.first { it.controlId == "card.shadow.dx" }.value)
        assertEquals(20, shadowSliders.first { it.controlId == "card.shadow.dy" }.value)
        assertEquals(40, shadowSliders.first { it.controlId == "card.shadow.alpha" }.value)
        assertEquals("粗细：1.1dp", UiPageNodeMath.sliderLabel("粗细", 11, "dp", 0.1f, 1))

        assertEquals("修改颜色（当前跟随文字）", UiCardSpecs.strikeColorLabel(0))
        assertEquals("修改颜色：#12AB34", UiCardSpecs.strikeColorLabel(0xFF12AB34.toInt()))
        assertEquals("阴影颜色：#000000", UiCardSpecs.shadowColorLabel(0xFF000000.toInt()))
        assertEquals("阴影颜色：#12AB34", UiCardSpecs.shadowColorLabel(0xFF12AB34.toInt()))

        // 与其它卡一致的 JSON 往返 + 覆盖/批次组合
        for (spec in listOf(strike, shadow)) {
            val round = UiPageSpec.fromJson(JSONObject(spec.toJson().toString()))
            assertEquals(spec.toJson().toString(), round.toJson().toString())
        }
        val custom = UiCardSpecs.strike(35, -12, 0xFFAA0000.toInt())
        val pack = UiPack(
            pages = mapOf(UiCardSpecs.STRIKE to custom),
            overrides = mapOf(
                "card.strike.color" to UiControlOverride(
                    controlId = "card.strike.color",
                    visual = UiVisualSpec(shapeStyle = UiShapeStyle(cornerRadiusDp = 13f)),
                    hit = UiHitRegion(UiHitKind.RECT, 0f, 0f, 160f, 48f)
                )
            ),
            batch = listOf(UiBatchRule(targets = "card.strike.*", fillColor = 0x11223344, backgroundOnly = true))
        )
        val resolved = UiCardSpecs.resolveSpec(pack, UiCardSpecs.STRIKE, UiCardSpecs.strike())
        val resolvedSliders = allNodes(resolved.root).filterIsInstance<UiNode.Slider>()
        assertEquals(35, resolvedSliders.first { it.controlId == "card.strike.width" }.value)
        assertEquals(-12, resolvedSliders.first { it.controlId == "card.strike.pos" }.value)
        val registry = UiControlRegistryBuilder.build(
            UiPageSpecCatalog.descriptors(UiCardSpecs.STRIKE, custom),
            pack.overrides, pack.batch, UiCardSpecs.STRIKE
        )
        assertEquals(13f, registry.visual("card.strike.color")?.shapeStyle?.cornerRadiusDp)
        assertEquals(160f, registry.hit("card.strike.color")?.width)
    }

    @Test
    fun newStyleCardsAndShellCardsExposeStableControlsAndRoundTrip() {
        val specs = listOf(
            UiCardSpecs.underline(0xFF112233.toInt(), 20, 6, false),
            UiCardSpecs.sizeDown(90, 90),
            UiCardSpecs.sizeUp(112, 112),
            UiCardSpecs.quote(16, 16, 30, 8, 0, 100),
            UiCardSpecs.divider(2, 60),
            UiCardSpecs.indent(3, true),
            UiCardSpecs.paramInput("card.param.color", "字色", "0xFF112233", "ARGB"),
            UiCardSpecs.nativeShell(UiCardSpecs.FOLD_STYLE)
        )
        for (spec in specs) {
            assertEquals(0, UiPageValidator.validate(spec).count { it.severity == "error" })
            val round = UiPageSpec.fromJson(JSONObject(spec.toJson().toString()))
            assertEquals(spec.toJson().toString(), round.toJson().toString())
            assertTrue(controlIdsOf(spec).isNotEmpty())
        }
        assertTrue(controlIdsOf(specs[0]).containsAll(listOf(
            "card.underline.color", "card.underline.offset", "card.underline.width",
            "card.underline.default_switch", "card.underline.follow_color",
            "card.underline.save_default", "card.underline.cancel", "card.underline.apply", "card.underline.off"
        )))
        assertTrue(UiCardSpecs.actionIds(specs[0]).contains("card.underline.save_default"))
        assertTrue(controlIdsOf(specs[3]).containsAll(listOf(
            "card.quote.current", "card.quote.default", "card.quote.bar_width", "card.quote.bar_gap",
            "card.quote.text_alpha", "card.quote.bar_color", "card.quote.bar_follow",
            "card.quote.bar_reset", "card.quote.apply", "card.quote.cancel", "card.quote.close"
        )))
        assertTrue(controlIdsOf(specs[4]).containsAll(listOf(
            "card.divider.current", "card.divider.style_0", "card.divider.style_4",
            "card.divider.step", "card.divider.reset", "card.divider.close"
        )))
        val dividerSliders = allNodes(specs[4].root).filterIsInstance<UiNode.Slider>()
        assertEquals(60, dividerSliders.first { it.controlId == "card.divider.step" }.value)
        val divText = allNodes(specs[4].root).filterIsInstance<UiNode.Text>().first { it.controlId == "card.divider.current" }
        assertTrue(divText.text.contains("双线"))
        assertTrue(controlIdsOf(specs[5]).containsAll(listOf(
            "card.indent.count", "card.indent.half_width", "card.indent.reset", "card.indent.close"
        )))
        assertTrue(controlIdsOf(specs[7]).contains("card.fold_style.content"))
        // 外壳卡片默认规格也能从 defaultSpec 查到（供 UiControlRuntime.descriptors 使用）
        for (id in UiCardSpecs.SHELL_PAGE_IDS) {
            val d = UiCardSpecs.defaultSpec(id)
            assertTrue("缺少外壳卡默认规格：$id", d != null)
            assertTrue(controlIdsOf(d!!).contains("$id.content"))
        }
        assertTrue(UiCardSpecs.defaultSpec("card.param.some")!!.pageId == "card.param.some")
        // Section controlId 往返
        val section = UiPageSpec(
            "look", root = UiNode.Column(children = listOf(
                UiNode.Section(id = "s", title = "分区", controlId = "look.section.test", children = listOf(
                    UiNode.Text(id = "t", text = "x", controlId = "look.t")
                ))
            ))
        )
        val secCopy = UiPageSpec.fromJson(JSONObject(section.toJson().toString()))
        val sec = (secCopy.root as UiNode.Column).children[0] as UiNode.Section
        assertEquals("look.section.test", sec.controlId)
        assertEquals("look.section.test", (UiPageSpecCatalog.descriptors("look", section).first { it.controlId == "look.section.test" }).controlId)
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

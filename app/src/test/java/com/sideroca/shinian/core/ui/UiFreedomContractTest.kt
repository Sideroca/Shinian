package com.sideroca.shinian.core.ui

import com.sideroca.shinian.ui.SettingsPageSpec
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.random.Random

/**
 * UI 自由度契约回归（#11/#27/#28/#12）：
 * - 18 项卡片（完整 PageSpec + nativeShell）类型/默认规格/动作/override+batch；
 * - card.param.* 与 card.media 契约；
 * - 旧 UiPack JSON golden 兼容（缺省新字段不写、旧 NativeSlot 可迁移）；
 * - 旧 look 迁移边界与固定 seed fuzz。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UiFreedomContractTest {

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

    private fun fullCardIds() = listOf(
        UiCardSpecs.PAPER, UiCardSpecs.FONT_SIZE, UiCardSpecs.BOLD, UiCardSpecs.ITALIC,
        UiCardSpecs.ALPHA, UiCardSpecs.QUOTE, UiCardSpecs.PARA_GAP, UiCardSpecs.STRIKE,
        UiCardSpecs.SHADOW, UiCardSpecs.UNDERLINE, UiCardSpecs.SIZE_DOWN, UiCardSpecs.SIZE_UP,
        UiCardSpecs.DIVIDER, UiCardSpecs.INDENT
    )

    @Test
    fun allEighteenPlusCardsHaveValidDefaultsAndStableControls() {
        val full = fullCardIds()
        val all = full + UiCardSpecs.SHELL_PAGE_IDS
        assertEquals(18, full.size + 4) // 14 完整 + 4 个原生入口（media/param/…按清单计 18 项）
        for (id in all) {
            val spec = UiCardSpecs.defaultSpec(id)
            assertNotNull("缺少默认卡片规格：$id", spec)
            assertEquals(id, spec!!.pageId)
            val errors = UiPageValidator.validate(spec).filter { it.severity == "error" }
            assertTrue("卡片 $id 校验失败：$errors", errors.isEmpty())
            val round = UiPageSpec.fromJson(JSONObject(spec.toJson().toString()))
            assertEquals("卡片 $id JSON 往返变化", spec.toJson().toString(), round.toJson().toString())
            val ids = controlIdsOf(spec)
            assertTrue("卡片 $id 没有稳定 controlId", ids.isNotEmpty())
            if (id in UiCardSpecs.SHELL_PAGE_IDS) {
                assertTrue("外壳卡 $id 应含 $id.content", ids.contains("$id.content"))
                val slot = allNodes(spec.root).filterIsInstance<UiNode.NativeSlot>()
                assertEquals(1, slot.size)
                assertEquals("content", slot[0].slotId)
            } else {
                assertTrue(ids.all { it.startsWith("$id.") })
                // 每个可交互节点都有 actionId
                for (n in allNodes(spec.root)) {
                    when (n) {
                        is UiNode.ActionRef -> assertTrue("$id ActionRef 缺 actionId：${n.id}", n.actionId.isNotBlank())
                        is UiNode.Slider -> assertTrue("$id Slider 缺 actionId：${n.id}", n.actionId.isNotBlank())
                        is UiNode.Switch -> assertTrue("$id Switch 缺 actionId：${n.id}", n.actionId.isNotBlank())
                        else -> {}
                    }
                }
                val declared = UiCardSpecs.actionIds(spec).toSet()
                assertEquals("$id actionIds 有重复", declared.size, UiCardSpecs.actionIds(spec).size)
                for (n in allNodes(spec.root)) {
                    val aid = when (n) {
                        is UiNode.ActionRef -> n.actionId
                        is UiNode.Slider -> n.actionId
                        is UiNode.Switch -> n.actionId
                        else -> ""
                    }
                    if (aid.isNotBlank()) assertTrue("$id actionIds 未列出 $aid", declared.contains(aid))
                }
                // 目录可提取所有 controlId（供 override/命中/编辑器）
                val descIds = UiPageSpecCatalog.descriptors(id, spec).map { it.controlId }.toSet()
                assertTrue("$id 目录缺控件：${ids - descIds}", descIds.containsAll(ids))
            }
        }
        // 关键卡片的稳定控件契约
        val expectedByCard = mapOf(
            UiCardSpecs.PAPER to listOf("height", "default_height", "color", "set_default_color", "clear", "cancel", "apply"),
            UiCardSpecs.FONT_SIZE to listOf("current", "default", "reset", "set_default", "apply"),
            UiCardSpecs.BOLD to listOf("current", "default", "cancel", "apply"),
            UiCardSpecs.ITALIC to listOf("current", "default", "cancel", "apply"),
            UiCardSpecs.ALPHA to listOf("current", "default", "cancel", "apply"),
            UiCardSpecs.QUOTE to listOf("current", "default", "bar_width", "bar_gap", "text_alpha", "bar_color", "bar_follow", "bar_reset", "cancel", "apply", "close"),
            UiCardSpecs.PARA_GAP to listOf("current", "default", "cancel", "apply"),
            UiCardSpecs.STRIKE to listOf("width", "pos", "color", "follow", "default_switch", "reset", "close"),
            UiCardSpecs.SHADOW to listOf("radius", "dx", "dy", "alpha", "color", "default_switch", "reset", "close"),
            UiCardSpecs.UNDERLINE to listOf("color", "offset", "width", "default_switch", "follow_color", "save_default", "cancel", "apply", "off"),
            UiCardSpecs.SIZE_DOWN to listOf("current", "default", "cancel", "apply"),
            UiCardSpecs.SIZE_UP to listOf("current", "default", "cancel", "apply"),
            UiCardSpecs.DIVIDER to listOf("current", "style_0", "style_4", "step", "reset", "close"),
            UiCardSpecs.INDENT to listOf("count", "half_width", "reset", "close")
        )
        for ((id, suffixes) in expectedByCard) {
            val ids = controlIdsOf(UiCardSpecs.defaultSpec(id)!!)
            for (s in suffixes) assertTrue("卡片 $id 缺 controlId $id.$s", ids.contains("$id.$s"))
        }
        val quoteSpec = UiCardSpecs.defaultSpec(UiCardSpecs.QUOTE)!!
        assertTrue(allNodes(quoteSpec.root).filterIsInstance<UiNode.Slider>().any {
            it.controlId == "card.quote.bar_width" && it.valueScale == 0.1f && it.valueDecimals == 1
        })
        val dividerSpec = UiCardSpecs.defaultSpec(UiCardSpecs.DIVIDER)!!
        assertEquals(5, allNodes(dividerSpec.root).count { it is UiNode.ActionRef && it.id.startsWith("card.divider.style_") })
        val strikeSliders = allNodes(UiCardSpecs.defaultSpec(UiCardSpecs.STRIKE)!!.root).filterIsInstance<UiNode.Slider>()
        assertEquals(11, strikeSliders.first { it.controlId == "card.strike.width" }.value)
        assertEquals(-30, strikeSliders.first { it.controlId == "card.strike.pos" }.min)
        val shadowSliders = allNodes(UiCardSpecs.defaultSpec(UiCardSpecs.SHADOW)!!.root).filterIsInstance<UiNode.Slider>()
        assertEquals(20, shadowSliders.first { it.controlId == "card.shadow.dy" }.value)
        assertEquals(40, shadowSliders.first { it.controlId == "card.shadow.alpha" }.value)
    }

    @Test
    fun cardParamInputAndMediaShellContracts() {
        val paramId = "card.param.jump_id"
        val p = UiCardSpecs.paramInput(paramId, "目标笔记编号", "123", "数字 id")
        assertEquals(paramId, p.pageId)
        assertEquals(0, UiPageValidator.validate(p).count { it.severity == "error" })
        val ids = controlIdsOf(p)
        assertTrue(ids.containsAll(listOf("$paramId.title", "$paramId.hint", "$paramId.input", "$paramId.cancel", "$paramId.confirm")))
        assertEquals(setOf("$paramId.cancel", "$paramId.confirm"), UiCardSpecs.actionIds(p).toSet())
        val input = allNodes(p.root).filterIsInstance<UiNode.InputField>().single()
        assertEquals("123", input.value)
        assertEquals("数字 id", input.hint)
        assertTrue(input.singleLine)
        // defaultSpec 对任意 card.param.* 都能给出同构契约（用于目录/override 过滤）
        val generic = UiCardSpecs.defaultSpec(paramId)!!
        assertEquals(paramId, generic.pageId)
        assertTrue(controlIdsOf(generic).containsAll(listOf("$paramId.input", "$paramId.confirm", "$paramId.cancel")))
        // 非法/超长输入往返不丢
        val longValue = "x".repeat(8192) + "\"\\\n"
        val longSpec = UiCardSpecs.paramInput(paramId, "长文本", longValue, "hint")
        val round = UiPageSpec.fromJson(JSONObject(longSpec.toJson().toString()))
        val roundInput = allNodes(round.root).filterIsInstance<UiNode.InputField>().single()
        assertEquals(longValue, roundInput.value)

        // card.media 两页卡沿用 showTwoPageCard，但仍提供 PageSpec 外壳默认规格
        val media = UiCardSpecs.defaultSpec(UiCardSpecs.MEDIA)!!
        assertEquals("card.media", media.pageId)
        assertTrue(controlIdsOf(media).contains("card.media.content"))
        assertNotNull(UiCardSpecs.defaultSpec(UiCardSpecs.MEDIA)?.let { UiPageSpecCatalog.descriptors("card.media", it) })
    }

    @Test
    fun cardOverridesAndBatchCombineDeterministicallyWithAllFields() {
        val spec = UiCardSpecs.strike(33, -11, 0xFFAA0000.toInt(), defaultOn = true)
        val descs = UiPageSpecCatalog.descriptors(UiCardSpecs.STRIKE, spec)
        val explicit = UiControlOverride(
            controlId = "card.strike.width",
            visual = UiVisualSpec(
                shapeStyle = UiShapeStyle(cornerRadiusDp = 12f, strokeColor = 0xFF112233.toInt(), strokeWidthDp = 2f),
                textStyle = UiTextStyle(fontSizeSp = 15f, fontWeight = 700, italic = true),
                alpha = 0.8f,
                visible = true
            ),
            hit = UiHitRegion(UiHitKind.OVAL, 1f, 2f, 120f, 44f),
            clickSound = "clicks/strike.ogg"
        )
        val hidden = UiControlOverride("card.strike.close", hidden = true)
        val pack = UiPack(
            overrides = mapOf(explicit.controlId to explicit, hidden.controlId to hidden),
            batch = listOf(UiBatchRule(targets = "card.strike.*", fillColor = 0x22334455, alpha = 0.5f, backgroundOnly = true)),
            pages = mapOf(UiCardSpecs.STRIKE to spec)
        )
        val round = UiPack.fromJson(JSONObject(pack.toJson().toString()))
        assertEquals("clicks/strike.ogg", round.overrides["card.strike.width"]?.clickSound)
        assertEquals(UiHitKind.OVAL, round.overrides["card.strike.width"]?.hit?.kind)
        assertEquals(0.8f, round.overrides["card.strike.width"]?.visual?.alpha)

        val reg = UiControlRegistryBuilder.build(descs, round.overrides, round.batch, UiCardSpecs.STRIKE)
        // 显式 override 优先于批量涂装
        assertEquals(0xFF112233.toInt(), reg.visual("card.strike.width")?.shapeStyle?.strokeColor)
        assertEquals(15f, reg.visual("card.strike.width")?.textStyle?.fontSizeSp)
        assertEquals(120f, reg.hit("card.strike.width")?.width)
        assertEquals("clicks/strike.ogg", reg.overrides["card.strike.width"]?.clickSound)
        // 未显式覆盖的控件拿到 batch fillColor
        assertEquals(0x22334455, reg.visual("card.strike.pos")?.fillColor)
        assertEquals(0.5f, reg.visual("card.strike.pos")!!.alpha, 0.001f)
        // hidden 的可见性
        assertNull(reg.visual("card.strike.close"))
        assertTrue(reg.overrides.containsKey("card.strike.close"))
        // 批次目标 card.strike.* 不应污染 look 页控件
        val lookDescs = UiPageSpecCatalog.descriptors("look", SettingsPageSpec.default())
        val other = UiControlRegistryBuilder.build(lookDescs, emptyMap(), round.batch, "look")
        assertTrue(other.overrides.isEmpty())
    }

    @Test
    fun oldPackJsonGoldenCompatibilityDoesNotAddNewKeys() {
        val oldJson = """
            {
              "formatVersion": 1,
              "name": "旧包",
              "baseThemeId": "song",
              "overrides": {
                "home.search": {
                  "controlId": "home.search",
                  "removed": false,
                  "hidden": false,
                  "zIndex": 0,
                  "visual": {
                    "normalImage": "images/s.png",
                    "pressedImage": "",
                    "selectedImage": "",
                    "disabledImage": "",
                    "fit": "FIT_CENTER",
                    "alpha": 1.0,
                    "scaleX": 1.0,
                    "scaleY": 1.0,
                    "rotationDeg": 0.0,
                    "offsetX": 0.0,
                    "offsetY": 0.0,
                    "visible": true,
                    "effectJson": ""
                  },
                  "hit": {
                    "kind": "RECT", "x": 0, "y": 0, "width": 0, "height": 0,
                    "rotationDeg": 0, "enabled": true, "points": []
                  }
                }
              },
              "pages": {
                "look": {
                  "pageId": "look",
                  "title": "外观",
                  "version": 1,
                  "root": {
                    "type": "Column",
                    "id": "look.root",
                    "children": [
                      { "type": "NativeSlot", "id": "s1", "slotId": "look.settings_bg", "kind": "" },
                      { "type": "ActionRef", "id": "e1", "label": "旧入口", "actionId": "look.theme", "controlId": "look.entry.old" }
                    ]
                  }
                }
              }
            }
        """.trimIndent()
        val pack = UiPack.fromJson(JSONObject(oldJson))
        val out = pack.toJson()
        val outStr = out.toString()
        assertFalse("旧包不应被写出 clickSound", outStr.contains("clickSound"))
        assertFalse("旧包不应被写出 audioBar", outStr.contains("audioBar"))
        assertFalse(outStr.contains("card."))
        assertFalse(out.getJSONObject("overrides").getJSONObject("home.search").has("clickSound"))
        // 旧 JSON 语义零变化
        val copy = UiPack.fromJson(JSONObject(outStr))
        assertEquals("旧包", copy.name)
        assertEquals("home.search", copy.overrides["home.search"]?.controlId)
        assertEquals("images/s.png", copy.overrides["home.search"]?.visual?.normalImage)
        val rawLook = copy.pages["look"]!!
        val slot = allNodes(rawLook.root).filterIsInstance<UiNode.NativeSlot>().single()
        assertEquals("look.settings_bg", slot.slotId)
        // 加载时迁移：旧 NativeSlot 被替换，用户自定义入口保留；迁移后再迁移幂等
        val migrated = SettingsPageSpec.migrateLegacy(rawLook)
        val migratedNodes = allNodes(migrated.root)
        assertTrue(migratedNodes.none { it is UiNode.NativeSlot && it.slotId == "look.settings_bg" })
        assertTrue(migratedNodes.any { it is UiNode.ActionRef && it.controlId == "look.entry.old" })
        assertTrue(controlIdsOf(migrated).containsAll(listOf("look.settings_bg.follow", "look.settings_bg.custom", "look.settings_bg.choose")))
        assertEquals(migrated.toJson().toString(), SettingsPageSpec.migrateLegacy(migrated).toJson().toString())
        // 原对象不应被迁移原地修改
        assertTrue(allNodes(rawLook.root).any { it is UiNode.NativeSlot && it.slotId == "look.settings_bg" })
    }

    @Test
    fun lookMigrationEdgeCasesAndDeterministicFuzz() {
        val default = SettingsPageSpec.default()
        // 空 root / 空 pageId / Unknown 节点不崩且保留
        val empty = UiPageSpec(pageId = "", root = UiNode.Column())
        assertEquals(empty.toJson().toString(), SettingsPageSpec.migrateLegacy(empty).toJson().toString())
        val unknown = UiPageSpec(
            "look",
            root = UiNode.Column(children = listOf(
                UiNode.Unknown("u", "FutureNode"),
                UiNode.NativeSlot(slotId = "look.settings_bg")
            ))
        )
        val migrated = SettingsPageSpec.migrateLegacy(unknown)
        val nodes = allNodes(migrated.root)
        assertTrue(nodes.any { it is UiNode.Unknown && it.type == "FutureNode" })
        assertTrue(nodes.any { it is UiNode.Styled && it.controlId == "look.settings_bg.surface" })
        assertTrue(SettingsPageSpec.migrateLegacy(migrated).toJson().toString() == migrated.toJson().toString())

        // 固定 seed fuzz：随机嵌套含旧槽/未知节点/Tabs 的 look 树，迁移后必须幂等且无旧槽
        val seed = 0x5EED1231
        val rnd = Random(seed)
        val legacySlots = listOf("look.lookbar", "look.settings_bg", "look.wall_pan", "look.home_ambient", "look.audio_link")
        fun randTree(depth: Int, counter: IntArray): UiNode {
            val id = "n${counter[0]++}"
            if (depth <= 0 || rnd.nextInt(4) == 0) {
                return when (rnd.nextInt(4)) {
                    0 -> UiNode.NativeSlot(id = id, slotId = legacySlots[rnd.nextInt(legacySlots.size)])
                    1 -> UiNode.Text(id = id, text = "t".repeat(rnd.nextInt(1, 40)), controlId = "look.custom.$id")
                    2 -> UiNode.ActionRef(id = id, label = "a", actionId = "look.theme", controlId = "look.custom.$id")
                    else -> UiNode.Unknown(id, "Future${rnd.nextInt(5)}")
                }
            }
            val kids = List(rnd.nextInt(0, 5)) { randTree(depth - 1, counter) }
            return when (rnd.nextInt(5)) {
                0 -> UiNode.Column(id = id, children = kids)
                1 -> UiNode.Section(id = id, title = "s$id", children = kids)
                2 -> UiNode.Styled(id = id, controlId = "look.custom.$id", children = kids)
                3 -> UiNode.Tabs(id = id, tabs = listOf(UiTabSpec("t$id", "tab", kids)))
                else -> UiNode.Condition(id = id, children = kids)
            }
        }
        repeat(80) { iter ->
            val counter = intArrayOf(0)
            val tree = randTree(4, counter)
            val spec = UiPageSpec("look", root = tree)
            val beforeIds = allNodes(spec.root).mapNotNull { n ->
                when (n) {
                    is UiNode.Text -> n.controlId
                    is UiNode.ActionRef -> n.controlId
                    is UiNode.Styled -> n.controlId.takeIf { it.startsWith("look.custom.") }
                    else -> null
                }
            }.toSet()
            val mig = try {
                SettingsPageSpec.migrateLegacy(spec)
            } catch (t: Throwable) {
                throw AssertionError("seed=$seed iter=$iter 迁移异常：${t.message}", t)
            }
            val afterNodes = allNodes(mig.root)
            assertTrue(
                "seed=$seed iter=$iter 迁移后仍残留旧槽：${afterNodes.filterIsInstance<UiNode.NativeSlot>().map { it.slotId }}",
                afterNodes.filterIsInstance<UiNode.NativeSlot>().all { it.slotId == "look.lookbar.view" }
            )
            assertTrue("seed=$seed iter=$iter 迁移丢了自定义节点", controlIdsOf(mig).containsAll(beforeIds))
            assertEquals(
                "seed=$seed iter=$iter 迁移不幂等",
                mig.toJson().toString(), SettingsPageSpec.migrateLegacy(mig).toJson().toString()
            )
            assertEquals("seed=$seed iter=$iter pageId 被改", "look", mig.pageId)
        }
    }

    @Test
    fun uiPackRoundTripFuzzAndDegenerateValuesStayStable() {
        val seed = 0xC0FFEE
        val rnd = Random(seed)
        val descriptors = UiPageSpecCatalog.descriptors("look", SettingsPageSpec.default())
        val ids = descriptors.map { it.controlId }
        assertTrue(ids.contains("look.settings_bg.follow"))
        repeat(60) { iter ->
            val overrides = LinkedHashMap<String, UiControlOverride>()
            repeat(rnd.nextInt(1, 12)) {
                val id = ids[rnd.nextInt(ids.size)]
                val visual = UiVisualSpec(
                    alpha = if (rnd.nextBoolean()) rnd.nextFloat() else Float.NaN,
                    scaleX = rnd.nextFloat() * 3f - 1f,
                    visible = rnd.nextBoolean(),
                    shapeStyle = if (rnd.nextBoolean()) UiShapeStyle(
                        cornerRadiusDp = rnd.nextFloat() * 40f,
                        fillColor = rnd.nextInt(),
                        strokeWidthDp = rnd.nextFloat() * 5f
                    ) else null,
                    textStyle = if (rnd.nextBoolean()) UiTextStyle(
                        fontSizeSp = rnd.nextFloat() * 30f,
                        italic = rnd.nextBoolean(),
                        textColor = rnd.nextInt()
                    ) else null
                )
                val hit = if (rnd.nextBoolean()) UiHitRegion(
                    kind = UiHitKind.values()[rnd.nextInt(UiHitKind.values().size)],
                    x = rnd.nextFloat() * 100f - 50f, y = rnd.nextFloat() * 100f - 50f,
                    width = rnd.nextFloat() * 200f, height = rnd.nextFloat() * 200f,
                    rotationDeg = rnd.nextFloat() * 720f - 360f,
                    points = if (rnd.nextBoolean()) listOf(UiPoint(0.5f, 0f), UiPoint(1f, 1f), UiPoint(0f, 1f)) else emptyList(),
                    enabled = rnd.nextBoolean()
                ) else UiHitRegion()
                overrides[id] = UiControlOverride(
                    controlId = id,
                    removed = rnd.nextInt(10) == 0,
                    hidden = rnd.nextInt(10) == 0,
                    actionId = if (rnd.nextBoolean()) "look.theme" else null,
                    zIndex = rnd.nextInt(-5, 10),
                    visual = visual,
                    hit = hit,
                    clickSound = if (rnd.nextBoolean()) "audio/clicks/${iter}.ogg" else ""
                )
            }
            val pack = UiPack(
                name = "fuzz-$iter",
                overrides = overrides,
                pages = mapOf(
                    "look" to SettingsPageSpec.default(),
                    UiCardSpecs.STRIKE to UiCardSpecs.strike(rnd.nextInt(5, 41), rnd.nextInt(-30, 31), 0xFF000000.toInt(), rnd.nextBoolean()),
                    UiCardSpecs.SHADOW to UiCardSpecs.shadow(rnd.nextInt(0, 161), rnd.nextInt(-100, 101), rnd.nextInt(-100, 101), 0xFF112233.toInt(), rnd.nextInt(0, 101), rnd.nextBoolean())
                ),
                theme = UiThemeSpec(paletteId = "song", colors = mapOf("accent" to rnd.nextInt())),
                audio = mapOf("click" to "audio/c${iter}.ogg", "click.tap" to "audio/t${iter}.ogg")
            )
            val json = pack.toJson().toString()
            val copy = try {
                UiPack.fromJson(JSONObject(json))
            } catch (t: Throwable) {
                throw AssertionError("seed=$seed iter=$iter pack 往返解析失败", t)
            }
            assertEquals("seed=$seed iter=$iter pack 字段数量变化", pack.overrides.size, copy.overrides.size)
            assertEquals("seed=$seed iter=$iter pages 丢失", pack.pages.keys, copy.pages.keys)
            val reg = try {
                UiControlRegistryBuilder.build(descriptors, copy.overrides, emptyList(), "look")
            } catch (t: Throwable) {
                throw AssertionError("seed=$seed iter=$iter registry 构建异常", t)
            }
            assertTrue("seed=$seed iter=$iter registry 不应包含未知控件", reg.overrides.keys.all { it in ids })
            // 二次序列化稳定（除了 JSON 数字格式一致）
            assertEquals("seed=$seed iter=$iter 二次序列化不稳定", copy.toJson().toString(), UiPack.fromJson(JSONObject(copy.toJson().toString())).toJson().toString())
        }
        // 退化值：损坏 JSON → 默认空包；空 overrides/pages 不写空对象
        val empty = UiPack()
        val emptyJson = empty.toJson()
        assertFalse(emptyJson.has("pages"))
        assertFalse(emptyJson.has("wallpapers"))
        assertFalse(emptyJson.has("batch"))
        assertFalse(emptyJson.has("theme"))
        assertFalse(emptyJson.has("audio"))
        assertEquals(UiPack(), UiPackStore.parsePack("{broken"))
        assertEquals(UiPack(), UiPackStore.parsePack(""))
        assertEquals(UiPack(), UiPackStore.parsePack(null))
        // 无效枚举/颜色/负数数值容错
        val bad = JSONObject(
            """{"formatVersion":1,"name":"bad","overrides":{"look.settings_bg.follow":{"controlId":"look.settings_bg.follow",
               "visual":{"fit":"NOPE","alpha":"oops","fillColor":"#ZZZZZZ","tintColor":"","shapeStyle":{"cornerRadiusDp":"bad"}},
               "hit":{"kind":"TRIANGLE","width":-5,"height":0,"points":[[0.5]]}}}}"""
        )
        val badPack = UiPack.fromJson(bad)
        assertEquals(UiImageFit.FIT_CENTER, badPack.overrides["look.settings_bg.follow"]?.visual?.fit)
        assertEquals(null, badPack.overrides["look.settings_bg.follow"]?.visual?.fillColor)
        assertEquals(UiHitKind.RECT, badPack.overrides["look.settings_bg.follow"]?.hit?.kind)
        assertFalse(badPack.overrides["look.settings_bg.follow"]!!.hit.contains(0f, 0f))
    }
}

package com.sideroca.shinian.core.ui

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

/** P0 引擎地基：增量覆盖补丁/默认基线/旧包迁移/merge-diff 回滚/统一命中/容器 controlId。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UiEngineFoundationTest {

    private class MemStorage : UiPackStorage {
        val files = LinkedHashMap<String, String>()
        override fun readText(name: String): String? = files[name]?.takeIf { it.isNotEmpty() }
        override fun writeText(name: String, text: String) { files[name] = text }
        override fun length(name: String): Long = files[name]?.toByteArray(Charsets.UTF_8)?.size?.toLong() ?: 0L
        override fun copy(fromName: String, toName: String): Boolean {
            val t = files[fromName] ?: return false
            files[toName] = t
            return true
        }
    }

    @Test
    fun clickSoundOnlyOverrideDoesNotFreezeVisualOrHit() {
        val ov = UiControlOverride("home.search", clickSound = "/a/click.ogg")
        val json = ov.toJson()
        assertEquals("home.search", json.getString("controlId"))
        assertEquals("/a/click.ogg", json.getString("clickSound"))
        assertFalse("只改点击音不应写出 visual 快照", json.has("visual"))
        assertFalse("只改点击音不应写出 hit 快照", json.has("hit"))
        assertFalse(json.has("removed"))
        assertFalse(json.has("hidden"))
        assertFalse(json.has("zIndex"))

        val desc = UiControlDescriptor(
            controlId = "home.search",
            defaultVisual = UiVisualSpec(normalImage = "default/search.png", alpha = 0.6f, fit = UiImageFit.STRETCH),
            defaultHit = UiHitRegion(UiHitKind.OVAL, 1f, 2f, 40f, 30f)
        )
        val reg = UiControlRegistry(mapOf(desc.controlId to desc), mapOf(ov.controlId to ov))
        val v = reg.visual(desc.controlId)!!
        assertEquals("默认基线必须保留", "default/search.png", v.normalImage)
        assertEquals(0.6f, v.alpha, 0.0001f)
        assertEquals(UiImageFit.STRETCH, v.fit)
        val h = reg.hit(desc.controlId)!!
        assertEquals(UiHitKind.OVAL, h.kind)
        assertEquals(40f, h.width)
    }

    @Test
    fun legacyFullSnapshotMigratesAndDefaultSkinUpgradeReachesOldPage() {
        val legacy = JSONObject(
            """{
              "controlId":"home.search",
              "removed":false,"hidden":false,"zIndex":0,
              "visual":{
                "normalImage":"","pressedImage":"","selectedImage":"","disabledImage":"",
                "fit":"FIT_CENTER","alpha":0.8,"scaleX":1.0,"scaleY":1.0,
                "rotationDeg":0.0,"offsetX":0.0,"offsetY":0.0,"visible":true,"effectJson":""
              },
              "hit":{"kind":"RECT","x":0,"y":0,"width":0,"height":0,"rotationDeg":0,"enabled":true,"points":[]}
            }"""
        )
        val ov = UiControlOverride.fromJson(legacy)
        // 旧全量快照里的默认字段迁移为增量补丁：只保留真正非默认的 alpha
        assertEquals(0.8f, ov.visual.alpha)
        assertFalse("旧默认 normalImage 不应写死", ov.visual.patchFieldNames().contains("normalImage"))
        assertFalse("旧默认 fit 不应写死", ov.visual.patchFieldNames().contains("fit"))
        assertTrue("旧默认 hit 应迁移成空补丁", ov.hit.isPatchEmpty())
        assertFalse(ov.hidden)
        assertFalse(ov.removed)

        // 模拟 App 升级默认皮肤：旧页面只存 alpha，其他字段跟随新默认
        val upgraded = UiControlDescriptor(
            controlId = "home.search",
            defaultVisual = UiVisualSpec(normalImage = "new_default.png", alpha = 0.6f, fit = UiImageFit.TILE),
            defaultHit = UiHitRegion(UiHitKind.OVAL, 0f, 0f, 99f, 88f)
        )
        val reg = UiControlRegistry(mapOf(upgraded.controlId to upgraded), mapOf(ov.controlId to ov))
        val v = reg.visual("home.search")!!
        assertEquals("new_default.png", v.normalImage)
        assertEquals(0.8f, v.alpha, 0.0001f)
        assertEquals(UiImageFit.TILE, v.fit)
        val h = reg.hit("home.search")!!
        assertEquals(UiHitKind.OVAL, h.kind)
        assertEquals(99f, h.width)
    }

    @Test
    fun explicitDefaultFieldsOverlayBaselineAndRoundTrip() {
        val desc = UiControlDescriptor(
            controlId = "look.wall",
            defaultVisual = UiVisualSpec(alpha = 0.4f),
            defaultHit = UiHitRegion(UiHitKind.OVAL, 0f, 0f, 50f, 50f)
        )
        val ov = UiControlOverride(
            controlId = "look.wall",
            visual = UiVisualSpec(alpha = 1f).explicit("alpha"),
            hit = UiHitRegion(UiHitKind.RECT).explicit("kind")
        )
        val json = ov.toJson()
        assertEquals(1.0, json.getJSONObject("visual").getDouble("alpha"), 0.0001)
        assertEquals("RECT", json.getJSONObject("hit").getString("kind"))
        val back = UiControlOverride.fromJson(JSONObject(json.toString()))
        val reg = UiControlRegistry(mapOf(desc.controlId to desc), mapOf(back.controlId to back))
        assertEquals(1f, reg.visual("look.wall")!!.alpha, 0.0001f)
        assertEquals(UiHitKind.RECT, reg.hit("look.wall")!!.kind)
    }

    @Test
    fun unknownOverrideSurvivesRegistryAndBatchStillFillsRegisteredOnly() {
        val desc = UiControlDescriptor("look.a", "A", page = "look")
        val unknown = UiControlOverride("dialog.future.ok", hidden = true)
        val batch = listOf(UiBatchRule(id = "b", targets = "*", fillColor = 0x11223344))
        val reg = UiControlRegistryBuilder.build(listOf(desc), mapOf("dialog.future.ok" to unknown), batch, "look")
        assertTrue("未登记控件覆盖不能被 registry 丢弃", reg.overrides.containsKey("dialog.future.ok"))
        assertEquals(true, reg.overrides["dialog.future.ok"]!!.hidden)
        assertNotNull(reg.visual("look.a"))
        assertEquals(0x11223344, reg.visual("look.a")!!.fillColor)
    }

    @Test
    fun mergePackIsFieldLevelAndPatchRoundTripRollsBack() {
        val base = UiPack(
            name = "base",
            overrides = mapOf(
                "home.search" to UiControlOverride(
                    "home.search",
                    visual = UiVisualSpec(normalImage = "old.png", alpha = 0.5f),
                    hit = UiHitRegion(UiHitKind.OVAL, 0f, 0f, 80f, 60f)
                ),
                "home.tidy" to UiControlOverride("home.tidy", hidden = true)
            ),
            pages = mapOf("look" to UiPageSpec("look", title = "旧")),
            audio = mapOf("click" to "a.ogg")
        )
        val patch = UiPack(
            overrides = mapOf(
                "home.search" to UiControlOverride(
                    "home.search",
                    visual = UiVisualSpec(normalImage = "new.png"),
                    actionId = "home.custom"
                ),
                "dialog.reset.ok" to UiControlOverride("dialog.reset.ok", removed = true)
            ),
            pages = mapOf("look" to UiPageSpec("look", title = "新")),
            audio = mapOf("click.tap" to "tap.ogg")
        )
        val merged = UiPackMutations.mergePack(base, patch)
        val ov = merged.overrides["home.search"]!!
        assertEquals("字段级合并要保留原 alpha", 0.5f, ov.visual.alpha, 0.0001f)
        assertEquals("new.png", ov.visual.normalImage)
        assertEquals("原命中区保留", UiHitKind.OVAL, ov.hit.kind)
        assertEquals("home.custom", ov.actionId)
        assertEquals("未在 patch 中的控件保留", true, merged.overrides["home.tidy"]!!.hidden)
        assertEquals("新控件写入（即使未登记）", true, merged.overrides.containsKey("dialog.reset.ok"))
        assertEquals("新", merged.pages["look"]!!.title)
        assertEquals("a.ogg", merged.audio["click"])
        assertEquals("tap.ogg", merged.audio["click.tap"])

        // 差分补丁 → 应用 → 回滚
        val to = merged.copy(
            overrides = merged.overrides - "home.tidy" + ("note.undo" to UiControlOverride("note.undo", hidden = true)),
            pages = mapOf("look" to UiPageSpec("look", title = "最终")),
            audio = mapOf("click" to "b.ogg"),
            theme = UiThemeSpec(paletteId = "song"),
            name = "final"
        )
        val diff = UiPackDiff.diff(merged, to)
        assertTrue("删除项必须进 removeOverrides", diff.removeOverrides.contains("home.tidy"))
        assertEquals(to, diff.applyTo(merged))
        val rollback = UiPackDiff.rollback(merged, to)
        assertEquals("回滚必须精确还原", merged, rollback.applyTo(to))
        // 补丁 JSON 往返仍可应用
        val patchBack = UiPackPatch.fromJson(JSONObject(diff.toJson().toString()))
        assertEquals(to, patchBack.applyTo(merged))
    }

    @Test
    fun storeMergeAndPatchImportBackupAndRejectNoop() {
        val store = MemStorage()
        val base = UiPack(
            overrides = mapOf(
                "home.search" to UiControlOverride(
                    "home.search",
                    visual = UiVisualSpec(normalImage = "old.png", alpha = 0.5f)
                )
            )
        )
        UiPackStore.savePack(store, base)
        val patch = UiPack(name = "", overrides = mapOf(
            "home.search" to UiControlOverride("home.search", visual = UiVisualSpec(alpha = 0.9f))
        ))
        assertTrue(UiPackStore.mergePackJson(store, patch.toJson().toString()))
        val merged = UiPackStore.loadPack(store)
        assertEquals("old.png", merged.overrides["home.search"]!!.visual.normalImage)
        assertEquals(0.9f, merged.overrides["home.search"]!!.visual.alpha, 0.0001f)
        assertTrue("修改前已备份", UiPackStore.hasBackup(store))
        // 相同内容 merge 不产生新历史
        val histBefore = UiPackStore.loadHistory(store).size
        assertFalse(UiPackStore.mergePackJson(store, patch.toJson().toString()))
        assertEquals(histBefore, UiPackStore.loadHistory(store).size)
        // 差分补丁导入 + 回滚
        val target = merged.copy(overrides = merged.overrides - "home.search")
        val diff = UiPackDiff.diff(merged, target)
        assertTrue(UiPackStore.applyPatchJson(store, diff.toJson().toString()))
        assertEquals(target, UiPackStore.loadPack(store))
        val rollback = UiPackDiff.rollback(merged, target)
        assertTrue(UiPackStore.applyPatchJson(store, rollback.toJson().toString()))
        assertEquals(merged, UiPackStore.loadPack(store))
        assertFalse("坏 JSON 不落盘", UiPackStore.applyPatchJson(store, "not-json"))
    }

    @Test
    fun unifiedHitLocalCoordinatesAndPriority() {
        val desc = UiControlDescriptor(
            "look.a",
            defaultHit = UiHitRegion(UiHitKind.RECT, 0f, 0f, 0f, 0f) // 0 宽高 = 沿用 View 尺寸
        )
        val big = UiControlOverride(
            "look.b", zIndex = 5,
            hit = UiHitRegion(UiHitKind.OVAL, 0f, 0f, 100f, 100f)
        )
        val small = UiControlOverride(
            "look.a", zIndex = 1
        )
        val reg = UiControlRegistry(mapOf("look.a" to desc), mapOf("look.a" to small, "look.b" to big))
        // 统一排序：zIndex 高优先
        assertEquals(listOf("look.b", "look.a"), UiControlHitTest.orderedHitIds(reg))
        // 本地坐标：100x100 控件默认命中区覆盖 (90,90)，超出不命中
        val hitA = reg.hit("look.a")!!
        assertTrue(UiControlHitTest.containsLocal(hitA, 100f, 100f, 90f, 90f))
        assertFalse(UiControlHitTest.containsLocal(hitA, 100f, 100f, 110f, 10f))
        // 同坐标空间按 zIndex 选中 b
        assertEquals("look.b", UiControlHitTest.pick(reg, 20f, 20f))
        // effectiveHit 统一宽高 0 回退
        val eff = UiControlHitTest.effectiveHit(hitA, 100f, 50f)
        assertEquals(100f, eff.width)
        assertEquals(50f, eff.height)
        // 仅 zIndex 变化不算“改命中”：仍不应拦截滚动
        assertFalse(UiHitOverlayInterceptProbe.intercepts(UiControlOverride("x", zIndex = 9)))
        assertTrue(UiHitOverlayInterceptProbe.intercepts(UiControlOverride("x", actionId = "a")))
        assertTrue(UiHitOverlayInterceptProbe.intercepts(UiControlOverride("x", hit = UiHitRegion(UiHitKind.NONE))))
    }

    /** core 侧不直接依赖 ui.UiHitOverlay：用规则等价检查（真正的拦截规则另在 ui 测试覆盖）。 */
    private object UiHitOverlayInterceptProbe {
        fun intercepts(ov: UiControlOverride): Boolean = ov.actionId != null || !ov.hit.isPatchEmpty()
    }

    @Test
    fun containerNodesCarryControlIdHiddenAndRoundTrip() {
        val nodes: List<UiNode> = listOf(
            UiNode.Column(id = "col", controlId = "box.col", hidden = true),
            UiNode.Row(id = "row", controlId = "box.row"),
            UiNode.Grid(id = "grid", columns = 2, controlId = "box.grid"),
            UiNode.Card(id = "card", title = "卡", controlId = "box.card"),
            UiNode.Tabs(id = "tabs", controlId = "box.tabs"),
            UiNode.Stack(id = "stack", controlId = "box.stack"),
            UiNode.Free(id = "free", controlId = "box.free"),
            UiNode.Condition(id = "cond", actionId = "a", controlId = "box.cond"),
            UiNode.Repeat(id = "rep", templateId = "t", count = 2, controlId = "box.rep"),
            UiNode.Section(id = "sec", title = "节", controlId = "box.sec", hidden = true)
        )
        val spec = UiPageSpec("p", root = UiNode.Column(id = "root", children = nodes, controlId = "box.root", hidden = true))
        val round = UiPageSpec.fromJson(JSONObject(spec.toJson().toString()))
        assertEquals("容器/区块 controlId+hidden JSON 往返必须稳定", spec.toJson().toString(), round.toJson().toString())
        val ids = UiPageSpecCatalog.descriptors("p", spec).map { it.controlId }.toSet()
        assertTrue(ids.containsAll(listOf(
            "box.root", "box.col", "box.row", "box.grid", "box.card", "box.tabs",
            "box.stack", "box.free", "box.cond", "box.rep", "box.sec"
        )))
        val scene = UiSceneBackend().render(spec, UiRenderEnvironment(UiActionRegistry()))
        assertEquals("box.root", scene.controlId)
        assertEquals("true", scene.attrs["hidden"])
        // 旧 JSON（无新字段）不凭空写出 controlId/hidden
        val old = UiPageSpec.fromJson(JSONObject("""{"pageId":"p","root":{"type":"Column","id":"c","children":[]}}"""))
        val json = old.toJson().getJSONObject("root")
        assertFalse(json.has("controlId"))
        assertFalse(json.has("hidden"))
    }
}

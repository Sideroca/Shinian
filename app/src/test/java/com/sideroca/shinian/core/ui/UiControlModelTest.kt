package com.sideroca.shinian.core.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UiControlModelTest {
    @Test
    fun visualAndHitRegionAreIndependent() {
        val tinyVisualBigHit = UiControlOverride(
            controlId = "test.unequal",
            visual = UiVisualSpec(alpha = 1f),
            hit = UiHitRegion(UiHitKind.RECT, x = 10f, y = 10f, width = 100f, height = 100f)
        )
        assertTrue(tinyVisualBigHit.hit.contains(15f, 15f))
        assertTrue(tinyVisualBigHit.hit.contains(105f, 105f))
        assertFalse(tinyVisualBigHit.hit.contains(111f, 111f))
    }

    @Test
    fun rotatedHitRegionTransformsBack() {
        val r = UiHitRegion(UiHitKind.RECT, x = 0f, y = 0f, width = 20f, height = 4f, rotationDeg = 90f)
        // 围绕中心(10,2)旋转 90°，视觉上变成 4×20 竖条
        assertTrue(r.contains(10f, 0.5f))
        assertTrue(r.contains(10f, 10f))
        assertFalse(r.contains(0.5f, 2f))
    }

    @Test
    fun removedControlIsNotHit() {
        val ov = UiControlOverride(
            controlId = "a",
            removed = true,
            hit = UiHitRegion(UiHitKind.RECT, 0f, 0f, 100f, 100f)
        )
        assertNull(UiControlHitTest.pick(50f, 50f, listOf(ov)))
    }

    @Test
    fun highestZIndexWins() {
        val a = UiControlOverride("a", zIndex = 1, hit = UiHitRegion(UiHitKind.RECT, 0f, 0f, 100f, 100f))
        val b = UiControlOverride("b", zIndex = 5, hit = UiHitRegion(UiHitKind.OVAL, 0f, 0f, 100f, 100f))
        assertEquals("b", UiControlHitTest.pick(50f, 50f, listOf(a, b)))
    }

    @Test
    fun templateSheetJsonRoundTripKeepsSlotBoxes() {
        val sheet = UiTemplateSheet(
            templateId = "home_v1",
            page = "home",
            width = 1080,
            height = 720,
            slots = listOf(
                UiTemplateSlot("A01", "home.search", "home", 41, 32, 300, 120, placeholderHash = "abc")
            )
        )
        val copy = UiTemplateSheet.fromJson(sheet.toJson())
        assertEquals("home_v1", copy.templateId)
        assertEquals(1, copy.slots.size)
        assertEquals(300, copy.slots[0].width)
        assertEquals("home.search", copy.slots[0].controlId)
    }

    @Test
    fun surfaceDescriptorCanBeOverriddenWithoutHit() {
        val desc = UiControlDescriptor(
            controlId = "home.wallpaper",
            displayName = "首页壁纸",
            kind = UiControlKind.SURFACE,
            defaultVisual = UiVisualSpec(fit = UiImageFit.STRETCH)
        )
        val registry = UiControlRegistry(descriptors = mapOf(desc.controlId to desc))
            .apply(UiPack(overrides = mapOf(desc.controlId to UiControlOverride(
                controlId = desc.controlId,
                visual = UiVisualSpec(normalImage = "images/wall.png", fit = UiImageFit.STRETCH),
                hit = UiHitRegion(UiHitKind.NONE)
            ))))
        assertEquals("images/wall.png", registry.visual(desc.controlId)?.normalImage)
        assertNull(UiControlHitTest.pick(registry, 10f, 10f))
    }

    @Test
    fun pageSpecCanExpressSettingsPanelHomeAndDialogWithSameNodes() {
        // 设置页：标签 + 折叠 + 滑条/条目
        val settings = UiPageSpec(
            pageId = "look",
            title = "外观",
            root = UiNode.Tabs(
                tabs = listOf(
                    UiTabSpec("appearance", "外观", listOf(
                        UiNode.Section("look_bg", "背景", collapsible = true, children = listOf(
                            UiNode.NativeSlot("slot_lookbar", "look.lookbar"),
                            UiNode.ActionRef("e1", "主题与UI", actionId = "look.theme_mix", controlId = "look.entry.theme")
                        ))
                    )),
                    UiTabSpec("data", "数据", listOf(
                        UiNode.ActionRef("e2", "备份与恢复", actionId = "look.backup")
                    ))
                )
            )
        )
        // 笔记底部操作面板：网格 + 动作引用
        val notePanel = UiPageSpec(
            pageId = "note",
            root = UiNode.Grid(columns = 5, children = listOf(
                UiNode.ActionRef("b", "B", actionId = "editor.bold", controlId = "editor.tool.bold"),
                UiNode.ActionRef("i", "I", actionId = "editor.italic", controlId = "editor.tool.italic")
            ))
        )
        // 首页：动态卡片重复模板 + 内容槽
        val home = UiPageSpec(
            pageId = "home",
            root = UiNode.Column(children = listOf(
                UiNode.NativeSlot("slot_canvas", "home.canvas"),
                UiNode.Repeat("cards", "note_card", count = 3, children = listOf(
                    UiNode.Card(children = listOf(UiNode.ControlRef("cover", "home.card.surface", "封面")))
                ))
            ))
        )
        // 弹窗卡片
        val dialog = UiPageSpec(
            pageId = "dialog.media",
            root = UiNode.Card(children = listOf(
                UiNode.Text("title", "视频", style = "title"),
                UiNode.Row(children = listOf(
                    UiNode.ActionRef("ok", "确定", actionId = "dialog.ok"),
                    UiNode.ActionRef("cancel", "取消", actionId = "dialog.cancel")
                ))
            ))
        )
        for (p in listOf(settings, notePanel, home, dialog)) {
            val copy = UiPageSpec.fromJson(p.toJson())
            assertEquals(p.pageId, copy.pageId)
            assertTrue(UiPageCodec.nodeToJson(p.root).toString().length > 20)
            assertTrue(UiPageCodec.nodeToJson(copy.root).toString() == UiPageCodec.nodeToJson(p.root).toString())
        }
        // 未知节点保留类型并交给校验器报错（不再静默变空容器）
        val unknown = UiPageCodec.nodeFromJson(org.json.JSONObject().put("type", "Future3DNode"))
        assertTrue(unknown is UiNode.Unknown)
        val bad = UiPageSpec("x", root = unknown)
        assertTrue(UiPageValidator.validate(bad).any { it.severity == "error" && it.message.contains("Future3DNode") })
    }

    @Test
    fun extendedNodesValidateAndMapToSceneBackendWithoutAndroid() {
        val page = UiPageSpec(
            pageId = "look",
            root = UiNode.Column(children = listOf(
                UiNode.Slider("size", "字号", actionId = "look.note_font_size", min = 12, max = 24, value = 15, unit = "sp"),
                UiNode.Switch("ball", "悬浮球", actionId = "look.ui_edit_ball", checked = true),
                UiNode.SearchField("search", "搜索设置", actionId = "look.search"),
                UiNode.Condition("cond", "look.ui_edit_ball", whenSelected = true, children = listOf(
                    UiNode.Text("hint", "已开启")
                )),
                UiNode.Stack("stack", listOf(UiNode.Text("s", "叠层"))),
                UiNode.Free("free", listOf(UiNode.Text("f", "自由")))
            ))
        )
        val copy = UiPageSpec.fromJson(page.toJson())
        assertEquals(UiPageCodec.nodeToJson(page.root).toString(), UiPageCodec.nodeToJson(copy.root).toString())
        assertTrue(UiPageValidator.validate(page).isEmpty())

        // 纯 JVM 3D/非 Android 后端映射桩：同一 PageSpec 不改就能交给另一个后端
        val scene = UiSceneBackend().render(page, UiRenderEnvironment(UiActionRegistry()))
        assertEquals("Column", scene.type)
        assertEquals(listOf("Slider", "Switch", "SearchField", "Condition", "Stack", "Free"), scene.children.map { it.type })
        assertEquals("look.note_font_size", scene.children[0].actionId)
        assertEquals("look.ui_edit_ball", scene.children[1].actionId)

        // UiPack.pages 往返
        val pack = UiPack(
            pages = mapOf("look" to page),
            wallpapers = mapOf("home" to UiWallpaperSpec("wallpapers/home.png", fit = "COVER", crop = listOf(0.1f, 0.1f, 0.9f, 0.9f))),
            batch = listOf(UiBatchRule(id = "oil", targets = "home.*", exclude = "home.search", image = "images/oil.png", fit = UiImageFit.TILE, backgroundOnly = true)),
            theme = UiThemeSpec("song", colors = mapOf("accent" to 0xFF5AA4AE.toInt()), shapes = mapOf("cardRadius" to 8f), effects = mapOf("solidBtn" to true), fontFamily = "serif", noteFontSizeSp = 15f, bodyStrokePct = 2, audioBar = UiAudioBarSpec(bg = "paper", border = "#112233", play = "accent", text = "text", progress = "accent")),
            audio = mapOf("delete" to "audio/delete.mp3", "ambient" to "audio/ambient.mp3")
        )
        val pack2 = UiPack.fromJson(pack.toJson())
        assertEquals("wallpapers/home.png", pack2.wallpapers["home"]?.path)
        assertEquals("song", pack2.theme?.paletteId)
        assertEquals(0xFF5AA4AE.toInt(), pack2.theme?.colors?.get("accent"))
        assertEquals(8f, pack2.theme?.shapes?.get("cardRadius"))
        assertTrue(pack2.theme?.effects?.get("solidBtn") == true)
        assertEquals("serif", pack2.theme?.fontFamily)
        assertEquals(15f, pack2.theme?.noteFontSizeSp)
        assertEquals(2, pack2.theme?.bodyStrokePct)
        assertEquals("paper", pack2.theme?.audioBar?.bg)
        assertEquals("#FF112233", pack2.theme?.audioBar?.border)
        assertEquals("accent", pack2.theme?.audioBar?.play)
        assertEquals("text", pack2.theme?.audioBar?.text)
        // 旧 JSON 没有 audioBar 字段：解码默认不写回，视觉零变化
        val oldTheme = UiThemeSpec.fromJson(org.json.JSONObject("{\"paletteId\":\"song\"}"))!!
        assertTrue(oldTheme.audioBar.isDefault)
        assertFalse(oldTheme.toJson().has("audioBar"))
        assertEquals("audio/delete.mp3", pack2.audio["delete"])
        assertEquals("audio/ambient.mp3", pack2.audio["ambient"])
        assertEquals("oil", pack2.batch.firstOrNull()?.id)
        assertTrue(pack2.batch.first().matches("home.tidy", "home"))
        assertFalse(pack2.batch.first().matches("home.search", "home"))
        assertEquals("COVER", pack2.wallpapers["home"]?.fit)
        assertEquals(listOf(0.1f, 0.1f, 0.9f, 0.9f), pack2.wallpapers["home"]?.crop)
        assertEquals("Column", pack2.pages["look"]?.root?.let { if (it is UiNode.Column) it.javaClass.simpleName else "" })
        assertEquals(UiPageCodec.nodeToJson(page.root).toString(), UiPageCodec.nodeToJson(pack2.pages["look"]!!.root).toString())
    }

    @Test
    fun dialogInputAndChoiceNodesRoundTrip() {
        val page = UiPageSpec(
            "dialog.test",
            root = UiNode.Column(children = listOf(
                UiNode.InputField("name", "名字", "默认", "输入名字", "dialog.ok", "dialog.input", true),
                UiNode.ChoiceList("pick", "选择", listOf("甲", "乙"), 1, "dialog.pick", "dialog.choice")
            ))
        )
        val copy = UiPageSpec.fromJson(page.toJson())
        val col = copy.root as UiNode.Column
        val inp = col.children[0] as UiNode.InputField
        val ch = col.children[1] as UiNode.ChoiceList
        assertEquals("默认", inp.value)
        assertEquals("dialog.ok", inp.actionId)
        assertEquals(listOf("甲", "乙"), ch.items)
        assertEquals(1, ch.selectedIndex)
        assertEquals("dialog.pick", ch.actionId)
    }

    @Test
    fun pageSpecCatalogExtractsActionAndControlRefs() {
        val page = UiPageSpec(
            "look",
            root = UiNode.Column(children = listOf(
                UiNode.Section(title = "s", children = listOf(
                    UiNode.ActionRef(label = "主题", actionId = "look.theme", controlId = "look.entry.theme"),
                    UiNode.Slider(label = "字号", actionId = "look.font_size", controlId = "look.entry.size")
                ))
            ))
        )
        val list = UiPageSpecCatalog.descriptors("look", page)
        assertEquals(2, list.size)
        assertEquals("look.entry.theme", list[0].controlId)
        assertEquals("look.theme", list[0].actionId)
        assertEquals("look.entry.size", list[1].controlId)
    }

    @Test
    fun xitingPaletteCodecParsesSlotsShapeEffectsDerivedAndMapsToThemeTokens() {
        val json = """
            {"palettes":[
              {"id":"test_pal","name":"测试配色","section":"modern","isDark":false,"group":"",
               "colors":{"bg":"#F7F8FA","card":"#FFFFFF","accent":"#4D6BFE","text":"#1F2329",
                         "subText":"#828A9B","panelBg":"#FFFFFF","panelText":"#1F2329","panelSub":"#828A9B",
                         "barBg":"#F0C239","barText":"#1F2329","cardStroke":"#E3E7EF"},
               "shape":{"cardRadius":8,"btnRadius":10},
               "effects":{"elev":0,"solidBtn":false},
               "derived":{"gen":"#86CBD5","ball":"#B4DFE4","genText":"#FFFFFF"}}
            ]}
        """.trimIndent()
        val list = UiPaletteCodec.parse(json)
        assertEquals(1, list.size)
        val p = list[0]
        assertEquals("test_pal", p.id)
        assertEquals(11, p.colors.size)
        assertEquals(8f, p.shape("cardRadius", 12f))
        assertFalse(p.effect("solidBtn", true))
        assertEquals("#86CBD5", String.format("#%06X", p.derivedColor("gen")!! and 0xFFFFFF))

        val tokens = UiThemeTokens.fromPalette(p)
        assertEquals("test_pal", tokens.paletteId)
        assertEquals(p.color("text"), tokens.ink)
        assertEquals(p.color("accent"), tokens.accent)
        assertEquals(8f, tokens.cardRadius)
        assertEquals(10f, tokens.btnRadius)
        assertFalse(tokens.solidBtn)
    }

    @Test
    fun textStyleRoundTripsInPageSpecNodes() {
        val style = UiTextStyle(
            fontFamily = "serif", fontSizeSp = 21.5f, fontWeight = 700, italic = true,
            skewXDeg = -8f, textColor = 0xFF33454F.toInt(), letterSpacing = 0.04f,
            lineSpacingMult = 1.2f, lineSpacingAddDp = 2f, gravity = "center",
            maxLines = 1, ellipsize = "end"
        )
        val text = UiNode.Text("t", "设置", "title", style)
        val action = UiNode.ActionRef("a", "主题", "", "look.theme_mix", "look.entry.theme", "entry", true, style)
        val page = UiPageSpec("look", root = UiNode.Column(children = listOf(text, action)))
        val copy = UiPageSpec.fromJson(page.toJson())
        val c0 = (copy.root as UiNode.Column).children[0] as UiNode.Text
        val c1 = (copy.root as UiNode.Column).children[1] as UiNode.ActionRef
        assertEquals(21.5f, c0.textStyle?.fontSizeSp)
        assertTrue(c0.textStyle?.italic == true)
        assertEquals(-8f, c0.textStyle?.skewXDeg)
        assertEquals(0xFF33454F.toInt(), c0.textStyle?.textColor)
        assertEquals(700, c1.textStyle?.fontWeight)
        assertEquals("serif", c1.textStyle?.fontFamily)
        assertEquals("center", c1.textStyle?.gravity)
    }

    @Test
    fun shapeStyleStyledNodeRoundTrips() {
        val style = UiShapeStyle(
            fillColor = 0xCCF7F3E8.toInt(),
            imagePath = "images/card_bg.png",
            imageFit = UiImageFit.FIT_CENTER,
            gradientStartColor = 0xFF33454F.toInt(), gradientEndColor = 0xFF5AA4AE.toInt(),
            gradientAngleDeg = 90f, cornerRadiusDp = 14f,
            cornerRadiiDp = listOf(4f, 8f, 8f, 4f),
            strokeColor = 0xFF9FBFBF.toInt(), strokeWidthDp = 1.5f,
            elevationDp = 3f, paddingDp = 10f, paddingHorizontalDp = 12f,
            paddingVerticalDp = 8f, alpha = 0.92f, visible = true
        )
        val node = UiNode.Styled("card1", style, weight = 1.5f, widthDp = 120f, heightDp = 60f, anchorX = 0.5f, anchorY = 1f, children = listOf(UiNode.Text("t", "测试", "body")))
        val page = UiPageSpec("p", root = node)
        val copy = UiPageSpec.fromJson(page.toJson()).root as UiNode.Styled
        val s = copy.shapeStyle!!
        assertEquals("images/card_bg.png", s.imagePath)
        assertEquals(UiImageFit.FIT_CENTER, s.imageFit)
        assertEquals(14f, s.cornerRadiusDp)
        assertEquals(listOf(4f, 8f, 8f, 4f), s.cornerRadiiDp)
        assertEquals(0xFF33454F.toInt(), s.gradientStartColor)
        assertEquals(90f, s.gradientAngleDeg)
        assertEquals(1.5f, s.strokeWidthDp)
        assertEquals(3f, s.elevationDp)
        assertEquals(1.5f, copy.weight)
        assertEquals(120f, copy.widthDp)
        assertEquals(60f, copy.heightDp)
        assertEquals(0.5f, copy.anchorX)
        assertEquals(1f, copy.anchorY)
        assertTrue(copy.children.size == 1)
        val scene = UiSceneBackend().render(page, UiRenderEnvironment(UiActionRegistry()))
        assertEquals("Styled", scene.type)
    }

    @Test
    fun visualSpecCarriesTextAndShapeStyles() {
        val v = UiVisualSpec(
            fillColor = 0xCCFFFFFF.toInt(),
            textStyle = UiTextStyle(italic = true, skewXDeg = -6f, textColor = 0xFF112233.toInt()),
            shapeStyle = UiShapeStyle(cornerRadiusDp = 9f, strokeColor = 0xFF334455.toInt(), strokeWidthDp = 1.2f),
            spriteSheet = UiSpriteSheetSpec("sheet.png", columns = 4, rows = 2, fps = 10, loop = true),
            lottie = UiLottieSpec("anim.json", loop = true, speed = 1.25f)
        )
        val c = UiVisualSpec.fromJson(v.toJson())
        assertEquals("anim.json", c.lottie?.path)
        assertEquals(1.25f, c.lottie?.speed)
        assertEquals("sheet.png", c.spriteSheet?.image)
        assertEquals(4, c.spriteSheet?.columns)
        assertEquals(2, c.spriteSheet?.rows)
        assertEquals(10, c.spriteSheet?.fps)
        assertTrue(c.textStyle?.italic == true)
        assertEquals(-6f, c.textStyle?.skewXDeg)
        assertEquals(0xFF112233.toInt(), c.textStyle?.textColor)
        assertEquals(9f, c.shapeStyle?.cornerRadiusDp)
        assertEquals(0xFF334455.toInt(), c.shapeStyle?.strokeColor)
        assertEquals(v.fillColor, c.fillColor)
    }

    @Test
    fun motionAndTransitionSpecRoundTripAndValidate() {
        val m = UiMotionSpec(type = "slideUp", durationMs = 320, delayMs = 20, easing = "easeOutCubic", fromAlpha = 0f, fromY = 36f)
        val copy = UiMotionSpec.fromJson(m.toJson())
        assertEquals(m.type, copy.type)
        assertEquals(m.durationMs, copy.durationMs)
        assertEquals(m.fromY, copy.fromY)
        assertTrue(UiEasing.isKnown(copy.easing))
        assertTrue(UiEasing.value("easeOutCubic", 0.5f) > 0.5f)
        val t = UiTransitionSpec(type = "fade", durationMs = 240, motion = m)
        val page = UiPageSpec(pageId = "p", enterMotion = m, transition = t)
        val round = UiPageSpec.fromJson(page.toJson())
        assertEquals("slideUp", round.enterMotion?.type)
        assertEquals("fade", round.transition?.type)
        assertEquals("easeOutCubic", round.transition?.motion?.easing)
        assertTrue(UiPageValidator.validate(UiPageSpec(pageId = "bad", enterMotion = UiMotionSpec(durationMs = -1))).any { it.severity == "error" })
        assertTrue(UiPageValidator.validate(UiPageSpec(pageId = "bad2", enterMotion = UiMotionSpec(easing = "nope"))).any { it.severity == "warning" })
    }

    @Test
    fun templateBuilderLaysOutKnownDescriptorsWithoutOverlap() {
        val descs = listOf(
            UiControlDescriptor("home.search", "搜索", "A01", "home", "home.search"),
            UiControlDescriptor("home.appearance", "外观", "A02", "home", "home.appearance"),
            UiControlDescriptor("other.x", "其他", "B01", "other", "other.x")
        )
        val sheet = UiTemplateBuilder.build("home", descs, columns = 2)
        assertEquals(2, sheet.slots.size)
        assertEquals("home.search", sheet.slots[0].controlId)
        assertEquals("A02", sheet.slots[1].code)
        assertTrue(sheet.width > sheet.slots[1].x + sheet.slots[1].width)
        assertTrue(UiTemplateBuilder.slotByCode(sheet, "A02") != null)
    }

    @Test
    fun actionRegistryExecutesAndReportsState() {
        val actions = UiActionRegistry()
        var ran = 0
        var enabled = false
        actions.register("home.search", state = { UiActionState(enabled = enabled, label = "搜索") }) {
            ran++
            true
        }
        assertEquals("搜索", actions.state("home.search")?.label)
        assertFalse(actions.execute("home.search"))
        enabled = true
        assertTrue(actions.execute("home.search"))
        assertEquals(1, ran)
        assertFalse(actions.execute("missing.action"))
    }

    @Test
    fun packJsonRoundTrip() {
        val pack = UiPack(
            name = "梵高主题",
            baseThemeId = "van-gogh",
            overrides = mapOf(
                "home.search" to UiControlOverride(
                    controlId = "home.search",
                    visual = UiVisualSpec(normalImage = "images/search.png", fit = UiImageFit.FIT_CENTER, effectJson = "{\"glow\":2}"),
                    hit = UiHitRegion(UiHitKind.POLYGON, 10f, 10f, 80f, 80f, points = listOf(
                        UiPoint(0.5f, 0f), UiPoint(1f, 1f), UiPoint(0f, 1f)
                    ))
                )
            )
        )
        val copy = UiPack.fromJson(pack.toJson())
        assertEquals("梵高主题", copy.name)
        assertEquals("home.search", copy.overrides["home.search"]?.controlId)
        assertEquals(UiImageFit.FIT_CENTER, copy.overrides["home.search"]?.visual?.fit)
        assertTrue(copy.overrides["home.search"]!!.hit.contains(50f, 50f))
    }

    @Test
    fun controlOverrideClickSoundIsOptionalAndJsonCompatible() {
        val old = UiControlOverride.fromJson(org.json.JSONObject().put("controlId", "home.search"))
        assertEquals("", old.clickSound)
        val withSound = UiControlOverride(
            controlId = "home.search",
            clickSound = "/files/clicks/control_home_search.ogg"
        )
        val round = UiControlOverride.fromJson(withSound.toJson())
        assertEquals("/files/clicks/control_home_search.ogg", round.clickSound)
        // 空值不写入 JSON（旧数据/导出保持干净）
        assertFalse(UiControlOverride("home.search").toJson().has("clickSound"))
    }

    @Test
    fun legacyPackJsonWithoutClickFieldsRoundTripsWithoutAddingThem() {
        val legacy = org.json.JSONObject(
            """{"formatVersion":1,"name":"旧包","overrides":{"home.search":{"controlId":"home.search","removed":false,"hidden":false,"zIndex":0}},"audio":{"delete":"audio/delete.mp3"}}"""
        )
        val pack = UiPack.fromJson(legacy)
        assertEquals("", pack.overrides["home.search"]?.clickSound)
        assertEquals("audio/delete.mp3", pack.audio["delete"])
        val out = pack.toJson()
        assertFalse(out.getJSONObject("overrides").getJSONObject("home.search").has("clickSound"))
        assertEquals("audio/delete.mp3", out.getJSONObject("audio").optString("delete"))
        // 新包带 clickSound 时才写出 clickSound；audio 的 click.* key 原样保留
        val withSound = UiPack(
            overrides = mapOf("home.search" to UiControlOverride("home.search", clickSound = "/a/c.ogg")),
            audio = mapOf("click" to "/a/click.ogg", "click.tap" to "/a/tap.ogg")
        )
        val out2 = withSound.toJson()
        assertEquals("/a/c.ogg", out2.getJSONObject("overrides").getJSONObject("home.search").optString("clickSound"))
        assertEquals("/a/click.ogg", out2.getJSONObject("audio").optString("click"))
        assertEquals("/a/tap.ogg", out2.getJSONObject("audio").optString("click.tap"))
        val back = UiPack.fromJson(out2)
        assertEquals("/a/c.ogg", back.overrides["home.search"]?.clickSound)
        assertEquals("/a/click.ogg", back.audio["click"])
        assertEquals("/a/tap.ogg", back.audio["click.tap"])
    }
}

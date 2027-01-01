package com.sideroca.shinian.core.ui

/**
 * 统一卡片 PageSpec 契约（#11）：
 * 参数卡不再只能是 Android 原生 `EditorUiKit.showCard(content)`，而是与页面/弹窗共用同一份
 * `UiPageSpec`：
 * - 页面 id 约定 `card.<id>`，存放在 `UiPack.pages["card.<id>"]`，AI 可整卡改层级/文案/样式；
 * - 卡片内控件使用稳定 `controlId`（`card.<id>.*`）与 `actionId`，可走 `UiPack.overrides`
 *   改外观（shapeStyle/textStyle/图片/可见性）与命中区（hit/removed/hidden）；
 * - 动态初值/选中态由 `UiActionState.value` / `.checked` / `.label` 提供，不写死在 JSON；
 * - Android 宿主（`ui/UiCardHost`）只负责弹窗容器、渲染与覆盖应用；未迁移的旧卡继续走
 *   `EditorUiKit.showCard`，互不影响。
 */
object UiCardSpecs {
    const val PAGE_PREFIX = "card."
    const val PAPER = "card.paper"
    const val FONT_SIZE = "card.font_size"
    const val BOLD = "card.bold"
    const val ITALIC = "card.italic"
    const val ALPHA = "card.alpha"
    const val QUOTE = "card.quote"
    const val PARA_GAP = "card.para_gap"
    const val STRIKE = "card.strike"
    const val SHADOW = "card.shadow"
    const val UNDERLINE = "card.underline"
    const val SIZE_DOWN = "card.size_down"
    const val SIZE_UP = "card.size_up"
    const val DIVIDER = "card.divider"
    const val INDENT = "card.indent"

    /** 仍以旧原生内容承载、但已有 PageSpec 外壳 + 稳定 controlId 的卡片 pageId。 */
    const val NOTE_FONT = "card.note.font"
    const val CHAR_SPACING = "card.char_spacing"
    const val GLYPH_DEFAULTS = "card.glyph_defaults"
    const val MEDIA_RESIZE = "card.media.resize"
    const val MEDIA = "card.media"
    const val FOLD_STYLE = "card.fold_style"
    const val CLEANUP = "card.cleanup"
    const val NOTE_APPEARANCE = "card.note.appearance"
    const val NOTE_COVER_VIDEO = "card.note.cover_video"
    const val NOTE_AMBIENT = "card.note.ambient"
    const val REGION_HINT = "card.region_hint"
    const val NOTE_FORM = "card.note.form"
    const val HOME_COVER = "card.home.cover"
    const val HOME_CARD_MENU = "card.home.card_menu"
    const val CUSTOM_MODE_BALL = "card.custom_mode.ball"
    const val NOTE_AUDIO = "card.note.audio"

    val SHELL_PAGE_IDS: List<String> = listOf(
        NOTE_FONT, CHAR_SPACING, GLYPH_DEFAULTS, MEDIA_RESIZE, MEDIA, FOLD_STYLE,
        CLEANUP, NOTE_APPEARANCE, NOTE_COVER_VIDEO, NOTE_AMBIENT, REGION_HINT,
        NOTE_FORM, HOME_COVER, HOME_CARD_MENU, CUSTOM_MODE_BALL, NOTE_AUDIO
    )

    const val DEFAULT_SLIDER_HINT =
        "「当前值」只应用到这次选中的文字；「默认值」是持久状态机：之后新输入的文字都按它来（重启仍生效）。"

    fun pageId(cardId: String): String =
        if (cardId.startsWith(PAGE_PREFIX)) cardId else PAGE_PREFIX + cardId

    fun isCardPage(pageId: String): Boolean = pageId.startsWith(PAGE_PREFIX)

    /** 纸底参数卡（原 EditorPanelController.showPaperCard）。 */
    fun paper(currentHeight: Int, defaultHeight: Int, autoStrength: Int = 70): UiPageSpec = UiPageSpec(
        pageId = PAPER,
        title = "纸底",
        root = UiNode.Column(
            id = "card.paper.root",
            spacingDp = 6f,
            children = listOf(
                UiNode.Text(
                    id = "card.paper.title",
                    controlId = "card.paper.title",
                    text = "纸底",
                    style = "title",
                    textStyle = UiTextStyle(fontSizeSp = 16f, fontWeight = 600)
                ),
                UiNode.Slider(
                    id = "card.paper.height",
                    label = "当前高度",
                    actionId = "card.paper.height",
                    controlId = "card.paper.height",
                    min = 10, max = 100,
                    value = currentHeight.coerceIn(10, 100),
                    unit = "%"
                ),
                UiNode.Slider(
                    id = "card.paper.default_height",
                    label = "默认高度",
                    actionId = "card.paper.default_height",
                    controlId = "card.paper.default_height",
                    min = 10, max = 100,
                    value = defaultHeight.coerceIn(10, 100),
                    unit = "%"
                ),
                UiNode.Slider(
                    id = "card.paper.auto_strength",
                    label = "自动纸底强度",
                    desc = "按壁纸对比度自动垫底时的最大强度（需在笔记外观开启自动纸底）",
                    actionId = "card.paper.auto_strength",
                    controlId = "card.paper.auto_strength",
                    min = 0, max = 100,
                    value = autoStrength.coerceIn(0, 100),
                    unit = "%"
                ),
                UiNode.ActionRef(
                    id = "card.paper.color",
                    label = "纸底颜色：点击选择",
                    actionId = "card.paper.color",
                    controlId = "card.paper.color",
                    style = "pill"
                ),
                UiNode.ActionRef(
                    id = "card.paper.set_default_color",
                    label = "把当前颜色设为默认",
                    actionId = "card.paper.set_default_color",
                    controlId = "card.paper.set_default_color",
                    style = "pill"
                ),
                UiNode.Row(
                    id = "card.paper.buttons",
                    spacingDp = 8f,
                    children = listOf(
                        UiNode.ActionRef(
                            id = "card.paper.clear",
                            label = "去纸底",
                            actionId = "card.paper.clear",
                            controlId = "card.paper.clear",
                            style = "pill"
                        ),
                        UiNode.ActionRef(
                            id = "card.paper.cancel",
                            label = "取消",
                            actionId = "card.paper.cancel",
                            controlId = "card.paper.cancel",
                            style = "pill"
                        ),
                        UiNode.ActionRef(
                            id = "card.paper.apply",
                            label = "应用",
                            actionId = "card.paper.apply",
                            controlId = "card.paper.apply",
                            style = "primary"
                        )
                    )
                )
            )
        )
    )

    /** 字号参数卡（原 EditorPanelController.showFontSizeCard）；basePx 只用于预览文案。 */
    fun fontSize(currentPct: Int, defaultPct: Int, basePx: Int, hasSelection: Boolean = true): UiPageSpec {
        fun labelFor(pct: Int): String = "$pct% · 约${(basePx * pct / 100f).toInt()}px"
        val presets = listOf(85 to "小", 100 to "标准", 115 to "较大", 130 to "大", 150 to "超大", 180 to "特大")
        val presetNodes = ArrayList<UiNode>()
        for ((pct, name) in presets) {
            presetNodes.add(
                UiNode.ActionRef(
                    id = "card.font_size.preset_$pct",
                    label = "$name $pct%",
                    actionId = "card.font_size.preset_$pct",
                    controlId = "card.font_size.preset_$pct",
                    style = "pill"
                )
            )
        }
        return UiPageSpec(
            pageId = FONT_SIZE,
            title = "字号",
            root = UiNode.Column(
                id = "card.font_size.root",
                spacingDp = 6f,
                children = listOf(
                    UiNode.Text(
                        id = "card.font_size.title",
                        controlId = "card.font_size.title",
                        text = "字号",
                        style = "title",
                        textStyle = UiTextStyle(fontSizeSp = 16f, fontWeight = 600)
                    ),
                    UiNode.Text(
                        id = "card.font_size.hint",
                        controlId = "card.font_size.hint",
                        text = "「当前字号」改选中的文字（无选区则作为下一次输入字号），改完点下方按钮生效；「默认字号」是持久状态机，拖动即保存，之后新输入的文字都按它来（无选区时会同步当前字号）。",
                        style = "hint"
                    ),
                    UiNode.Text(
                        id = "card.font_size.value",
                        controlId = "card.font_size.value",
                        text = labelFor(currentPct),
                        style = "body",
                        textStyle = UiTextStyle(fontSizeSp = 14f)
                    ),
                    UiNode.Slider(
                        id = "card.font_size.current",
                        label = "当前字号",
                        actionId = "card.font_size.current",
                        controlId = "card.font_size.current",
                        min = 50, max = 300,
                        value = currentPct.coerceIn(50, 300),
                        unit = "%"
                    ),
                    UiNode.Grid(
                        id = "card.font_size.presets",
                        columns = 3,
                        spacingDp = 6f,
                        children = presetNodes
                    ),
                    UiNode.Slider(
                        id = "card.font_size.default",
                        label = "默认字号",
                        actionId = "card.font_size.default",
                        controlId = "card.font_size.default",
                        min = 50, max = 300,
                        value = defaultPct.coerceIn(50, 300),
                        unit = "%"
                    ),
                    UiNode.Grid(
                        id = "card.font_size.buttons",
                        columns = 2,
                        spacingDp = 6f,
                        children = listOf(
                            UiNode.ActionRef(
                                id = "card.font_size.reset",
                                label = "恢复初始",
                                actionId = "card.font_size.reset",
                                controlId = "card.font_size.reset",
                                style = "pill"
                            ),
                            UiNode.ActionRef(
                                id = "card.font_size.set_default",
                                label = "设为默认",
                                actionId = "card.font_size.set_default",
                                controlId = "card.font_size.set_default",
                                style = "pill"
                            ),
                            UiNode.ActionRef(
                                id = "card.font_size.cancel",
                                label = "取消",
                                actionId = "card.font_size.cancel",
                                controlId = "card.font_size.cancel",
                                style = "pill"
                            ),
                            UiNode.ActionRef(
                                id = "card.font_size.apply",
                                label = if (hasSelection) "应用到选中" else "设为下次输入字号",
                                actionId = "card.font_size.apply",
                                controlId = "card.font_size.apply",
                                style = "primary"
                            )
                        )
                    )
                )
            )
        )
    }

    /**
     * 通用双滑条参数卡（当前值 + 持久化默认值 + 取消/应用）：
     * 对应原 EditorPanelController.showSliderCard 的加粗/斜体/透明/引用/段距等卡片。
     * 动作 id 约定：`$pageId.current` / `.default` / `.cancel` / `.apply`。
     */
    fun sliderCard(
        cardId: String,
        title: String,
        min: Int,
        max: Int,
        current: Int,
        default: Int,
        unit: String = "",
        valueScale: Float = 1f,
        valueDecimals: Int = 0,
        hint: String = DEFAULT_SLIDER_HINT,
        currentLabel: String = "当前值",
        defaultLabel: String = "默认值",
        applyLabel: String = "应用",
        cancelLabel: String = "取消"
    ): UiPageSpec {
        val pid = pageId(cardId)
        return UiPageSpec(
            pageId = pid,
            title = title,
            root = UiNode.Column(
                id = "$pid.root",
                spacingDp = 6f,
                children = listOf(
                    UiNode.Text(
                        id = "$pid.title",
                        controlId = "$pid.title",
                        text = title,
                        style = "title",
                        textStyle = UiTextStyle(fontSizeSp = 16f, fontWeight = 600)
                    ),
                    UiNode.Slider(
                        id = "$pid.current",
                        label = currentLabel,
                        actionId = "$pid.current",
                        controlId = "$pid.current",
                        min = min, max = max,
                        value = current.coerceIn(min, max),
                        unit = unit,
                        valueScale = valueScale,
                        valueDecimals = valueDecimals
                    ),
                    UiNode.Slider(
                        id = "$pid.default",
                        label = defaultLabel,
                        actionId = "$pid.default",
                        controlId = "$pid.default",
                        min = min, max = max,
                        value = default.coerceIn(min, max),
                        unit = unit,
                        valueScale = valueScale,
                        valueDecimals = valueDecimals
                    ),
                    UiNode.Text(
                        id = "$pid.hint",
                        controlId = "$pid.hint",
                        text = hint,
                        style = "hint"
                    ),
                    UiNode.Row(
                        id = "$pid.buttons",
                        spacingDp = 8f,
                        children = listOf(
                            UiNode.ActionRef(
                                id = "$pid.cancel",
                                label = cancelLabel,
                                actionId = "$pid.cancel",
                                controlId = "$pid.cancel",
                                style = "pill"
                            ),
                            UiNode.ActionRef(
                                id = "$pid.apply",
                                label = applyLabel,
                                actionId = "$pid.apply",
                                controlId = "$pid.apply",
                                style = "primary"
                            )
                        )
                    )
                )
            )
        )
    }

    fun bold(current: Int = 100, default: Int = 100): UiPageSpec =
        sliderCard(BOLD, "加粗力度", 10, 160, current, default, valueScale = 0.01f, valueDecimals = 2)

    fun italic(current: Int = 28, default: Int = 28): UiPageSpec =
        sliderCard(ITALIC, "斜体倾斜", 5, 80, current, default, valueScale = 0.01f, valueDecimals = 2)

    fun alpha(current: Int = 180, default: Int = 180): UiPageSpec =
        sliderCard(ALPHA, "文字透明度", 0, 255, current, default, unit = " / 255")

    /**
     * 引用卡：缩进当前/默认 + 引用竖条样式（宽度/间距/颜色/文字淡化，全局立即生效）。
     * 动作 id：card.quote.current/default/cancel/apply 沿用；新增 bar_width/bar_gap/bar_color/bar_follow/text_alpha/bar_reset。
     */
    fun quote(
        current: Int = 16,
        default: Int = 16,
        barWidthTenthsDp: Int = 30,
        barGapDp: Int = 8,
        barColor: Int = 0,
        textAlphaPct: Int = 100
    ): UiPageSpec {
        val pid = QUOTE
        return UiPageSpec(
            pageId = pid,
            title = "引用",
            root = UiNode.Column(
                id = "$pid.root",
                spacingDp = 6f,
                children = listOf(
                    UiNode.Text(
                        id = "$pid.title",
                        controlId = "$pid.title",
                        text = "引用",
                        style = "title",
                        textStyle = UiTextStyle(fontSizeSp = 16f, fontWeight = 600)
                    ),
                    UiNode.Slider(
                        id = "$pid.current",
                        label = "引用缩进",
                        actionId = "$pid.current",
                        controlId = "$pid.current",
                        min = 4, max = 200,
                        value = current.coerceIn(4, 200),
                        unit = " px"
                    ),
                    UiNode.Slider(
                        id = "$pid.default",
                        label = "默认引用缩进",
                        actionId = "$pid.default",
                        controlId = "$pid.default",
                        min = 4, max = 200,
                        value = default.coerceIn(4, 200),
                        unit = " px"
                    ),
                    UiNode.Text(
                        id = "$pid.hint",
                        controlId = "$pid.hint",
                        text = DEFAULT_SLIDER_HINT,
                        style = "hint"
                    ),
                    UiNode.Text(
                        id = "$pid.bar_title",
                        controlId = "$pid.bar_title",
                        text = "引用竖条样式（全局立即生效）",
                        style = "subtitle"
                    ),
                    UiNode.Slider(
                        id = "$pid.bar_width",
                        label = "竖条宽度",
                        actionId = "$pid.bar_width",
                        controlId = "$pid.bar_width",
                        min = 10, max = 100,
                        value = barWidthTenthsDp.coerceIn(10, 100),
                        unit = "dp",
                        valueScale = 0.1f,
                        valueDecimals = 1
                    ),
                    UiNode.Slider(
                        id = "$pid.bar_gap",
                        label = "竖条左边距",
                        actionId = "$pid.bar_gap",
                        controlId = "$pid.bar_gap",
                        min = 0, max = 40,
                        value = barGapDp.coerceIn(0, 40),
                        unit = "dp"
                    ),
                    UiNode.Slider(
                        id = "$pid.text_alpha",
                        label = "引用文字浓度",
                        actionId = "$pid.text_alpha",
                        controlId = "$pid.text_alpha",
                        min = 20, max = 100,
                        value = textAlphaPct.coerceIn(20, 100),
                        unit = "%"
                    ),
                    UiNode.ActionRef(
                        id = "$pid.bar_color",
                        label = if (barColor == 0) "修改竖条颜色（当前跟随强调色）" else String.format(java.util.Locale.US, "修改竖条颜色：#%06X", barColor and 0xFFFFFF),
                        actionId = "$pid.bar_color",
                        controlId = "$pid.bar_color",
                        style = "pill"
                    ),
                    UiNode.ActionRef(
                        id = "$pid.bar_follow",
                        label = "竖条跟随强调色",
                        actionId = "$pid.bar_follow",
                        controlId = "$pid.bar_follow",
                        style = "pill"
                    ),
                    UiNode.Grid(
                        id = "$pid.buttons",
                        columns = 2,
                        spacingDp = 6f,
                        children = listOf(
                            UiNode.ActionRef(
                                id = "$pid.cancel", label = "取消",
                                actionId = "$pid.cancel", controlId = "$pid.cancel", style = "pill"
                            ),
                            UiNode.ActionRef(
                                id = "$pid.apply", label = "应用缩进",
                                actionId = "$pid.apply", controlId = "$pid.apply", style = "primary"
                            ),
                            UiNode.ActionRef(
                                id = "$pid.bar_reset", label = "恢复竖条默认",
                                actionId = "$pid.bar_reset", controlId = "$pid.bar_reset", style = "pill"
                            ),
                            UiNode.ActionRef(
                                id = "$pid.close", label = "完成",
                                actionId = "$pid.close", controlId = "$pid.close", style = "pill"
                            )
                        )
                    )
                )
            )
        )
    }

    fun paraGap(current: Int = 6, default: Int = 6): UiPageSpec =
        sliderCard(PARA_GAP, "段距额外像素", -60, 120, current, default, unit = " px")

    fun sizeDown(current: Int = 90, default: Int = 90): UiPageSpec =
        sliderCard(SIZE_DOWN, "缩小比例", 50, 99, current, default, valueScale = 0.01f, valueDecimals = 2)

    fun sizeUp(current: Int = 112, default: Int = 112): UiPageSpec =
        sliderCard(SIZE_UP, "放大比例", 101, 200, current, default, valueScale = 0.01f, valueDecimals = 2)

    fun underlineColorLabel(color: Int?): String =
        if (color == null) "修改下划线颜色（当前跟随文字）"
        else String.format(java.util.Locale.US, "修改下划线颜色：#%06X", color and 0xFFFFFF)

    /** 下划线卡：颜色/间距/粗细（写入选中文字）+ 新文字默认开关/保存默认 + 应用/关闭下划线。 */
    fun underline(
        color: Int? = null,
        offsetHundredths: Int = 14,
        widthHundredths: Int = 5,
        defaultOn: Boolean = false
    ): UiPageSpec {
        val pid = UNDERLINE
        return UiPageSpec(
            pageId = pid,
            title = "下划线",
            root = UiNode.Column(
                id = "$pid.root",
                spacingDp = 6f,
                children = listOf(
                    UiNode.Text(
                        id = "$pid.title", controlId = "$pid.title", text = "下划线", style = "title",
                        textStyle = UiTextStyle(fontSizeSp = 16f, fontWeight = 600)
                    ),
                    UiNode.Row(
                        id = "$pid.color_row",
                        spacingDp = 6f,
                        children = listOf(
                            UiNode.ActionRef(
                                id = "$pid.color",
                                label = underlineColorLabel(color),
                                actionId = "$pid.color",
                                controlId = "$pid.color",
                                style = "pill"
                            ),
                            UiNode.ActionRef(
                                id = "$pid.follow_color", label = "跟随文字颜色",
                                actionId = "$pid.follow_color", controlId = "$pid.follow_color", style = "pill"
                            )
                        )
                    ),
                    UiNode.Slider(
                        id = "$pid.offset",
                        label = "离基线间距",
                        actionId = "$pid.offset",
                        controlId = "$pid.offset",
                        min = 0, max = 80,
                        value = offsetHundredths.coerceIn(0, 80),
                        unit = "em",
                        valueScale = 0.01f,
                        valueDecimals = 2
                    ),
                    UiNode.Slider(
                        id = "$pid.width",
                        label = "下划线粗细",
                        actionId = "$pid.width",
                        controlId = "$pid.width",
                        min = 1, max = 30,
                        value = widthHundredths.coerceIn(1, 30),
                        unit = "em",
                        valueScale = 0.01f,
                        valueDecimals = 2
                    ),
                    UiNode.Switch(
                        id = "$pid.default_switch",
                        label = "新文字默认加下划线",
                        actionId = "$pid.default_switch",
                        controlId = "$pid.default_switch",
                        checked = defaultOn
                    ),
                    UiNode.Grid(
                        id = "$pid.buttons",
                        columns = 2,
                        spacingDp = 6f,
                        children = listOf(
                            UiNode.ActionRef(
                                id = "$pid.reset_style", label = "恢复初始",
                                actionId = "$pid.reset_style", controlId = "$pid.reset_style", style = "pill"
                            ),
                            UiNode.ActionRef(
                                id = "$pid.save_default", label = "设为默认",
                                actionId = "$pid.save_default", controlId = "$pid.save_default", style = "pill"
                            ),
                            UiNode.ActionRef(
                                id = "$pid.off", label = "关闭下划线",
                                actionId = "$pid.off", controlId = "$pid.off", style = "pill"
                            ),
                            UiNode.ActionRef(
                                id = "$pid.cancel", label = "取消",
                                actionId = "$pid.cancel", controlId = "$pid.cancel", style = "pill"
                            ),
                            UiNode.ActionRef(
                                id = "$pid.apply", label = "应用",
                                actionId = "$pid.apply", controlId = "$pid.apply", style = "primary"
                            )
                        )
                    )
                )
            )
        )
    }

    /** 分割线卡：线型（细/粗/双/虚线/点线）+ 每次插入占整行宽度比例；长按不再重复插入。 */
    fun divider(styleIndex: Int = 0, stepPct: Int = 78): UiPageSpec {
        val pid = DIVIDER
        val styles = listOf("细线 ─", "粗线 ━", "双线 ═", "虚线 ┈", "点线 ┄")
        val styleNodes = ArrayList<UiNode>()
        for (i in styles.indices) {
            styleNodes.add(
                UiNode.ActionRef(
                    id = "$pid.style_$i",
                    label = styles[i],
                    actionId = "$pid.style_$i",
                    controlId = "$pid.style_$i",
                    style = "pill"
                )
            )
        }
        return UiPageSpec(
            pageId = pid,
            title = "分割线",
            root = UiNode.Column(
                id = "$pid.root",
                spacingDp = 6f,
                children = listOf(
                    UiNode.Text(
                        id = "$pid.title", controlId = "$pid.title", text = "分割线", style = "title",
                        textStyle = UiTextStyle(fontSizeSp = 16f, fontWeight = 600)
                    ),
                    UiNode.Text(
                        id = "$pid.current",
                        controlId = "$pid.current",
                        text = "当前线型：${styles[styleIndex.coerceIn(0, 4)]}",
                        style = "body"
                    ),
                    UiNode.Grid(
                        id = "$pid.styles",
                        columns = 3,
                        spacingDp = 6f,
                        children = styleNodes
                    ),
                    UiNode.Slider(
                        id = "$pid.step",
                        label = "每次插入占整行宽度",
                        actionId = "$pid.step",
                        controlId = "$pid.step",
                        min = 20, max = 100,
                        value = stepPct.coerceIn(20, 100),
                        unit = "%"
                    ),
                    UiNode.Row(
                        id = "$pid.buttons",
                        spacingDp = 8f,
                        children = listOf(
                            UiNode.ActionRef(
                                id = "$pid.reset", label = "恢复默认",
                                actionId = "$pid.reset", controlId = "$pid.reset", style = "pill"
                            ),
                            UiNode.ActionRef(
                                id = "$pid.close", label = "完成",
                                actionId = "$pid.close", controlId = "$pid.close", style = "primary"
                            )
                        )
                    )
                )
            )
        )
    }

    /** 缩进卡：每次插入全角空格数 + 全角/半角切换（Settings.indentCount/indentHalfWidth 真正生效）。 */
    fun indent(count: Int = 2, halfWidth: Boolean = false): UiPageSpec {
        val pid = INDENT
        return UiPageSpec(
            pageId = pid,
            title = "缩进",
            root = UiNode.Column(
                id = "$pid.root",
                spacingDp = 6f,
                children = listOf(
                    UiNode.Text(
                        id = "$pid.title", controlId = "$pid.title", text = "缩进", style = "title",
                        textStyle = UiTextStyle(fontSizeSp = 16f, fontWeight = 600)
                    ),
                    UiNode.Slider(
                        id = "$pid.count",
                        label = "每段缩进字数",
                        actionId = "$pid.count",
                        controlId = "$pid.count",
                        min = 1, max = 6,
                        value = count.coerceIn(1, 6),
                        unit = " 格"
                    ),
                    UiNode.Switch(
                        id = "$pid.half_width",
                        label = "半角空格（默认全角两格）",
                        actionId = "$pid.half_width",
                        controlId = "$pid.half_width",
                        checked = halfWidth
                    ),
                    UiNode.Row(
                        id = "$pid.buttons",
                        spacingDp = 8f,
                        children = listOf(
                            UiNode.ActionRef(
                                id = "$pid.reset", label = "恢复默认",
                                actionId = "$pid.reset", controlId = "$pid.reset", style = "pill"
                            ),
                            UiNode.ActionRef(
                                id = "$pid.close", label = "完成",
                                actionId = "$pid.close", controlId = "$pid.close", style = "primary"
                            )
                        )
                    )
                )
            )
        )
    }

    /** 文本参数输入卡（原 EditorPanelController.showParamDialog 通用分支）。 */
    fun paramInput(pageId: String, title: String, value: String, hint: String): UiPageSpec {
        val pid = pageId
        return UiPageSpec(
            pageId = pid,
            title = title,
            root = UiNode.Column(
                id = "$pid.root",
                spacingDp = 6f,
                children = listOf(
                    UiNode.Text(
                        id = "$pid.title", controlId = "$pid.title", text = title, style = "title",
                        textStyle = UiTextStyle(fontSizeSp = 16f, fontWeight = 600)
                    ),
                    UiNode.Text(
                        id = "$pid.hint", controlId = "$pid.hint", text = hint, style = "hint"
                    ),
                    UiNode.InputField(
                        id = "$pid.input",
                        label = "",
                        value = value,
                        hint = hint,
                        controlId = "$pid.input",
                        singleLine = true
                    ),
                    UiNode.Row(
                        id = "$pid.buttons",
                        spacingDp = 8f,
                        children = listOf(
                            UiNode.ActionRef(
                                id = "$pid.cancel", label = "取消",
                                actionId = "$pid.cancel", controlId = "$pid.cancel", style = "pill"
                            ),
                            UiNode.ActionRef(
                                id = "$pid.confirm", label = "确定",
                                actionId = "$pid.confirm", controlId = "$pid.confirm", style = "primary"
                            )
                        )
                    )
                )
            )
        )
    }

    /** 旧原生内容卡片的 PageSpec 外壳：Styled(controlId = card.<id>.content) + NativeSlot(content)。 */
    fun nativeShell(pageId: String): UiPageSpec = UiPageSpec(
        pageId = pageId,
        title = "",
        root = UiNode.Column(
            id = "$pageId.root",
            spacingDp = 0f,
            paddingDp = 0f,
            children = listOf(
                UiNode.Styled(
                    id = "$pageId.content",
                    controlId = "$pageId.content",
                    children = listOf(
                        UiNode.NativeSlot(id = "$pageId.slot", slotId = "content", kind = "view")
                    )
                )
            )
        )
    )

    fun strikeColorLabel(color: Int): String =
        if (color == 0) "修改颜色（当前跟随文字）"
        else String.format(java.util.Locale.US, "修改颜色：#%06X", color and 0xFFFFFF)

    fun shadowColorLabel(color: Int): String =
        String.format(java.util.Locale.US, "阴影颜色：#%06X", color and 0xFFFFFF)

    /** S 中划线参数卡：粗细（0.5–4.0dp，存十分位整数）、上下位置（-30..30%）、颜色/跟随文字、新文字默认开关、恢复默认。 */
    fun strike(widthTenths: Int = 11, posPct: Int = 0, color: Int = 0, defaultOn: Boolean = false): UiPageSpec {
        val pid = STRIKE
        return UiPageSpec(
            pageId = pid,
            title = "中划线",
            root = UiNode.Column(
                id = "$pid.root",
                spacingDp = 6f,
                children = listOf(
                    UiNode.Text(
                        id = "$pid.title",
                        controlId = "$pid.title",
                        text = "中划线",
                        style = "title",
                        textStyle = UiTextStyle(fontSizeSp = 16f, fontWeight = 600)
                    ),
                    UiNode.Text(
                        id = "$pid.hint",
                        controlId = "$pid.hint",
                        text = "修改立即应用到所有中划线文字；点按面板 S 可开关选中文字的中划线。",
                        style = "hint"
                    ),
                    UiNode.Slider(
                        id = "$pid.width",
                        label = "粗细",
                        actionId = "$pid.width",
                        controlId = "$pid.width",
                        min = 5, max = 40,
                        value = widthTenths.coerceIn(5, 40),
                        unit = "dp",
                        valueScale = 0.1f,
                        valueDecimals = 1
                    ),
                    UiNode.Slider(
                        id = "$pid.pos",
                        label = "上下位置",
                        desc = "负值上移，正值下移（0 = 文字中线，按字号百分比）",
                        actionId = "$pid.pos",
                        controlId = "$pid.pos",
                        min = -30, max = 30,
                        value = posPct.coerceIn(-30, 30),
                        unit = "%"
                    ),
                    UiNode.Row(
                        id = "$pid.color_row",
                        spacingDp = 6f,
                        children = listOf(
                            UiNode.ActionRef(
                                id = "$pid.color",
                                label = strikeColorLabel(color),
                                actionId = "$pid.color",
                                controlId = "$pid.color",
                                style = "pill"
                            ),
                            UiNode.ActionRef(
                                id = "$pid.follow",
                                label = "跟随文字颜色",
                                actionId = "$pid.follow",
                                controlId = "$pid.follow",
                                style = "pill"
                            )
                        )
                    ),
                    UiNode.Switch(
                        id = "$pid.default_switch",
                        label = "新文字默认加中划线",
                        actionId = "$pid.default_switch",
                        controlId = "$pid.default_switch",
                        checked = defaultOn
                    ),
                    UiNode.Row(
                        id = "$pid.buttons",
                        spacingDp = 8f,
                        children = listOf(
                            UiNode.ActionRef(
                                id = "$pid.reset",
                                label = "恢复默认",
                                actionId = "$pid.reset",
                                controlId = "$pid.reset",
                                style = "pill"
                            ),
                            UiNode.ActionRef(
                                id = "$pid.close",
                                label = "完成",
                                actionId = "$pid.close",
                                controlId = "$pid.close",
                                style = "primary"
                            )
                        )
                    )
                )
            )
        )
    }

    /** 阴影参数卡：模糊半径/水平偏移/垂直偏移（十分位 dp）、颜色、浓度、新文字默认开关、恢复默认。 */
    fun shadow(
        radiusTenths: Int = 40,
        dxTenths: Int = 0,
        dyTenths: Int = 20,
        color: Int = 0xFF000000.toInt(),
        alphaPct: Int = 40,
        defaultOn: Boolean = false
    ): UiPageSpec {
        val pid = SHADOW
        return UiPageSpec(
            pageId = pid,
            title = "阴影",
            root = UiNode.Column(
                id = "$pid.root",
                spacingDp = 6f,
                children = listOf(
                    UiNode.Text(
                        id = "$pid.title",
                        controlId = "$pid.title",
                        text = "阴影",
                        style = "title",
                        textStyle = UiTextStyle(fontSizeSp = 16f, fontWeight = 600)
                    ),
                    UiNode.Text(
                        id = "$pid.hint",
                        controlId = "$pid.hint",
                        text = "修改立即应用到所有阴影文字；点按面板「阴影」可开关选中文字的阴影。",
                        style = "hint"
                    ),
                    UiNode.Slider(
                        id = "$pid.radius",
                        label = "模糊半径",
                        actionId = "$pid.radius",
                        controlId = "$pid.radius",
                        min = 0, max = 160,
                        value = radiusTenths.coerceIn(0, 160),
                        unit = "dp",
                        valueScale = 0.1f,
                        valueDecimals = 1
                    ),
                    UiNode.Slider(
                        id = "$pid.dx",
                        label = "水平偏移 X",
                        actionId = "$pid.dx",
                        controlId = "$pid.dx",
                        min = -100, max = 100,
                        value = dxTenths.coerceIn(-100, 100),
                        unit = "dp",
                        valueScale = 0.1f,
                        valueDecimals = 1
                    ),
                    UiNode.Slider(
                        id = "$pid.dy",
                        label = "垂直偏移 Y",
                        actionId = "$pid.dy",
                        controlId = "$pid.dy",
                        min = -100, max = 100,
                        value = dyTenths.coerceIn(-100, 100),
                        unit = "dp",
                        valueScale = 0.1f,
                        valueDecimals = 1
                    ),
                    UiNode.Slider(
                        id = "$pid.alpha",
                        label = "浓度",
                        actionId = "$pid.alpha",
                        controlId = "$pid.alpha",
                        min = 0, max = 100,
                        value = alphaPct.coerceIn(0, 100),
                        unit = "%"
                    ),
                    UiNode.ActionRef(
                        id = "$pid.color",
                        label = shadowColorLabel(color),
                        actionId = "$pid.color",
                        controlId = "$pid.color",
                        style = "pill"
                    ),
                    UiNode.Switch(
                        id = "$pid.default_switch",
                        label = "新文字默认加阴影",
                        actionId = "$pid.default_switch",
                        controlId = "$pid.default_switch",
                        checked = defaultOn
                    ),
                    UiNode.Row(
                        id = "$pid.buttons",
                        spacingDp = 8f,
                        children = listOf(
                            UiNode.ActionRef(
                                id = "$pid.reset",
                                label = "恢复默认",
                                actionId = "$pid.reset",
                                controlId = "$pid.reset",
                                style = "pill"
                            ),
                            UiNode.ActionRef(
                                id = "$pid.close",
                                label = "完成",
                                actionId = "$pid.close",
                                controlId = "$pid.close",
                                style = "primary"
                            )
                        )
                    )
                )
            )
        )
    }

    /** 无动态初值时的默认规格：用于控件目录（descriptor 只依赖 id/label/actionId，不依赖当前值）。 */
    fun defaultSpec(pageId: String): UiPageSpec? = when (pageId) {
        PAPER -> paper(currentHeight = 35, defaultHeight = 35)
        FONT_SIZE -> fontSize(currentPct = 100, defaultPct = 100, basePx = 0)
        BOLD -> bold()
        ITALIC -> italic()
        ALPHA -> alpha()
        QUOTE -> quote()
        PARA_GAP -> paraGap()
        STRIKE -> strike()
        SHADOW -> shadow()
        UNDERLINE -> underline()
        SIZE_DOWN -> sizeDown()
        SIZE_UP -> sizeUp()
        DIVIDER -> divider()
        INDENT -> indent()
        in SHELL_PAGE_IDS -> nativeShell(pageId)
        else -> if (pageId.startsWith("card.param.")) {
            paramInput(pageId, "参数", "", "参数")
        } else null
    }

    fun allDefaultSpecs(): List<UiPageSpec> = listOf(
        paper(currentHeight = 35, defaultHeight = 35),
        fontSize(currentPct = 100, defaultPct = 100, basePx = 0),
        bold(), italic(), alpha(), quote(), paraGap(), strike(), shadow(),
        underline(), sizeDown(), sizeUp(), divider(), indent()
    ) + SHELL_PAGE_IDS.map { nativeShell(it) }

    /** 解析卡片 PageSpec：UiPack.pages 里有覆盖就用覆盖（AI 可整卡重排），否则用调用方给的默认规格。 */
    fun resolveSpec(pack: UiPack, pageId: String, default: UiPageSpec): UiPageSpec =
        pack.pages[pageId] ?: default

    /** 列出卡片规格里会调用的 actionId（供 catalog/校验/宿主对齐）。 */
    fun actionIds(spec: UiPageSpec): List<String> {
        val out = LinkedHashSet<String>()
        fun walk(n: UiNode) {
            when (n) {
                is UiNode.ActionRef -> if (n.actionId.isNotBlank()) out.add(n.actionId)
                is UiNode.Slider -> if (n.actionId.isNotBlank()) out.add(n.actionId)
                is UiNode.Switch -> if (n.actionId.isNotBlank()) out.add(n.actionId)
                is UiNode.SearchField -> if (n.actionId.isNotBlank()) out.add(n.actionId)
                is UiNode.InputField -> if (n.actionId.isNotBlank()) out.add(n.actionId)
                is UiNode.ChoiceList -> if (n.actionId.isNotBlank()) out.add(n.actionId)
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
        walk(spec.root)
        return out.toList()
    }
}

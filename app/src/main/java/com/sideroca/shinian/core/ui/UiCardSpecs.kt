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

    const val DEFAULT_SLIDER_HINT =
        "「当前值」只应用到这次选中的文字；「默认值」是持久状态机：之后新输入的文字都按它来（重启仍生效）。"

    fun pageId(cardId: String): String =
        if (cardId.startsWith(PAGE_PREFIX)) cardId else PAGE_PREFIX + cardId

    fun isCardPage(pageId: String): Boolean = pageId.startsWith(PAGE_PREFIX)

    /** 纸底参数卡（原 EditorPanelController.showPaperCard）。 */
    fun paper(currentHeight: Int, defaultHeight: Int): UiPageSpec = UiPageSpec(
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
    fun fontSize(currentPct: Int, defaultPct: Int, basePx: Int): UiPageSpec {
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
                        text = "「当前字号」只改选中的文字（无选区则给下一次输入）；「默认字号」是持久状态机：之后新输入的文字都按它来，重启仍生效。",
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
                                id = "card.font_size.cancel",
                                label = "取消",
                                actionId = "card.font_size.cancel",
                                controlId = "card.font_size.cancel",
                                style = "pill"
                            ),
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
                                id = "card.font_size.apply",
                                label = "应用到选中",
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

    fun quote(current: Int = 16, default: Int = 16): UiPageSpec =
        sliderCard(QUOTE, "引用缩进", 4, 200, current, default, unit = " px")

    fun paraGap(current: Int = 6, default: Int = 6): UiPageSpec =
        sliderCard(PARA_GAP, "段距额外像素", -60, 120, current, default, unit = " px")

    /** 无动态初值时的默认规格：用于控件目录（descriptor 只依赖 id/label/actionId，不依赖当前值）。 */
    fun defaultSpec(pageId: String): UiPageSpec? = when (pageId) {
        PAPER -> paper(currentHeight = 35, defaultHeight = 35)
        FONT_SIZE -> fontSize(currentPct = 100, defaultPct = 100, basePx = 0)
        BOLD -> bold()
        ITALIC -> italic()
        ALPHA -> alpha()
        QUOTE -> quote()
        PARA_GAP -> paraGap()
        else -> null
    }

    fun allDefaultSpecs(): List<UiPageSpec> = listOf(
        paper(currentHeight = 35, defaultHeight = 35),
        fontSize(currentPct = 100, defaultPct = 100, basePx = 0),
        bold(), italic(), alpha(), quote(), paraGap()
    )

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

package com.sideroca.shinian.editor.panel

import android.text.InputType
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.sideroca.shinian.core.action.BuiltInActions
import com.sideroca.shinian.core.action.EditorActionIds
import com.sideroca.shinian.core.action.EditorActionRegistry
import com.sideroca.shinian.core.action.EditorActionState
import com.sideroca.shinian.core.edit.EditorSession
import com.sideroca.shinian.Settings
import com.sideroca.shinian.editor.ui.EditorUiKit
import com.sideroca.shinian.ui.UiPageSpecViewQuery

/**
 * 面板控制器：把 ToolPanel 的点击/长按接到统一动作层。
 * 面板本身不认识样式/撤销/会话；页面只需要提供“当前会话”和“修改后刷新”两个回调。
 */
class EditorPanelController(
    private val panel: EditorToolPanel,
    private val getSession: () -> EditorSession?,
    private val registry: EditorActionRegistry = BuiltInActions.registry,
    private val onChanged: () -> Unit,
    private val onCustomTool: (String) -> Unit = {},
    private val onCustomLongTool: (String) -> Unit = onCustomTool,
    /** 默认值（字号/透明度等）改了：通知页面把新的默认状态机套到当前会话。 */
    private val onDefaultsChanged: () -> Unit = {},
    /** 单篇笔记 id（纸底卡片里的自动纸底强度按 noteId 保存；未注入时仅回退全局）。 */
    private val getNoteId: () -> Long = { -1L },
    /** 自动纸底强度变化后刷新当前页自动纸底缓存。 */
    private val onPaperAutoChanged: () -> Unit = {}
) {
    private var tools: List<PanelToolSpec> = orderedTools()

    private fun orderedTools(): List<PanelToolSpec> {
        val base = EditorPanelSpecs.defaultTools()
        val byId = base.associateBy { it.id }
        val rawSaved = try { Settings.flowToolOrder() } catch (_: Throwable) { emptyList() }
        // 旧面板的 A+/A- 两按钮合并成「字号」一个按钮：把旧顺序里的两个 id 原位并成 font_size。
        val saved = rawSaved.map {
            if (it == "size_up" || it == "size_down") "font_size" else it
        }.distinct()
        val ordered = ArrayList<PanelToolSpec>()
        for (id in saved) {
            val sp = byId[id] ?: continue
            if (ordered.none { it.id == sp.id }) ordered.add(sp)
        }
        for (sp in base) if (ordered.none { it.id == sp.id }) ordered.add(sp)
        val normalized = normalizeSpecialOrder(ordered)
        // 旧的已保存顺序也顺一下：图片/视频/音频相邻
        if (rawSaved.isNotEmpty() && normalized.map { it.id } != rawSaved) {
            try { Settings.setFlowToolOrder(normalized.map { it.id }) } catch (_: Throwable) {}
        }
        return normalized
    }

    private fun normalizeSpecialOrder(input: List<PanelToolSpec>): List<PanelToolSpec> {
        val m = input.toMutableList()
        val upIdx = m.indexOfFirst { it.id == "size_up" }
        val downIdx = m.indexOfFirst { it.id == "size_down" }
        if (upIdx >= 0 && downIdx >= 0) {
            val up = m.removeAt(upIdx)
            val downPos = m.indexOfFirst { it.id == "size_down" }
            val down = m.removeAt(downPos)
            val at = minOf(upIdx, downIdx).coerceIn(0, m.size)
            m.add(at, up)
            m.add(at + 1, down)
        }
        val bookIdx = m.indexOfFirst { it.id == "book_mode" }
        val newPageIdx = m.indexOfFirst { it.id == "new_page" }
        if (bookIdx >= 0 && newPageIdx >= 0 && bookIdx != newPageIdx + 1) {
            val book = m.removeAt(bookIdx)
            val at = m.indexOfFirst { it.id == "new_page" }
            m.add((at + 1).coerceIn(0, m.size), book)
        }
        val mediaIds = listOf("image", "video", "gif", "audio")
        val media = mediaIds.mapNotNull { id -> m.firstOrNull { it.id == id } }
        if (media.isNotEmpty()) {
            val at = media.map { item -> m.indexOfFirst { it.id == item.id } }.min()
            media.map { item -> m.indexOfFirst { it.id == item.id } }
                .sortedDescending()
                .forEach { m.removeAt(it) }
            m.addAll(at.coerceIn(0, m.size), media)
        }
        return m
    }

    init {
        bindTools()
    }

    private fun bindTools() {
        panel.bind(tools, ::handleTap, ::handleLongPress, ::handleReorder)
    }

    private fun handleReorder(fromId: String, toId: String) {
        val a = tools.indexOfFirst { it.id == fromId }
        val b = tools.indexOfFirst { it.id == toId }
        if (a < 0 || b < 0 || a == b) return
        val m = tools.toMutableList()
        val tmp = m[a]; m[a] = m[b]; m[b] = tmp
        tools = m
        try { Settings.setFlowToolOrder(m.map { it.id }) } catch (_: Throwable) {}
        bindTools()
        refresh()
    }

    fun refresh() {
        val s = getSession()
        val states = HashMap<String, EditorActionState?>()
        for (spec in tools) {
            val actionId = spec.actionId ?: continue
            states[actionId] = if (s == null) null else registry.state(actionId, s)
        }
        panel.refreshStates(states)
    }

    /** 给本地 AI / 脚本/快捷键直接执行面板工具（不走弹窗，参数由 arg 传入）。 */
    fun invokeTool(id: String, arg: String? = null): Boolean {
        val spec = tools.firstOrNull { it.id == id } ?: return false
        val actionId = spec.actionId ?: return false
        val s = getSession() ?: return false
        val useArg = arg ?: if (spec.argRequiredOnTap) normalizeArg(actionId, defaultArgFor(spec)) else null
        val ok = registry.execute(actionId, s, useArg)
        if (ok) {
            recordUsage(spec)
            onChanged()
        }
        refresh()
        return ok
    }

    /** 选区快捷按钮等外部入口按面板同样方式点按某个工具（含自定义工具与参数卡路由）。 */
    fun tapTool(id: String): Boolean {
        val spec = tools.firstOrNull { it.id == id } ?: return false
        handleTap(spec)
        return true
    }

    private fun recordUsage(spec: PanelToolSpec) {
        try { Settings.recordToolUsage(spec.id) } catch (_: Throwable) {}
    }

    /** 按钮持久化默认参数：已保存优先；B/I 兼容旧 Settings.boldWeight/italicSkew。 */
    private fun defaultArgFor(spec: PanelToolSpec): String {
        val saved = try { Settings.toolDefaultArg(spec.id) } catch (_: Throwable) { null }
        if (!saved.isNullOrBlank()) return saved
        return when (spec.actionId) {
            EditorActionIds.BOLD -> Settings.boldWeight().toString()
            EditorActionIds.ITALIC -> Settings.italicSkew().toString()
            // 字号默认用持久化“绝对比例”（重启仍生效），不再沿用 A+/A- 的乘倍率。
            EditorActionIds.FONT_SIZE -> (Settings.defaultTextFontScale() ?: 1f).toString()
            EditorActionIds.ALPHA -> Settings.defaultTextAlpha()?.toString() ?: (spec.defaultArg ?: "180")
            // 纸底默认跟随“笔记纸色/主题纸色 + 纸底高度设置”，不再写死黄色。
            EditorActionIds.PAPER -> {
                val color = try { Settings.paperColor("note") } catch (_: Throwable) { 0xFFF4F6F9.toInt() }
                val pct = try { Settings.paperVeilHeight() } catch (_: Throwable) { 35 }
                "$color,$pct"
            }
            else -> spec.defaultArg ?: ""
        }
    }

    private fun saveDefaultArg(spec: PanelToolSpec, arg: String) {
        try { Settings.setToolDefaultArg(spec.id, arg) } catch (_: Throwable) {}
        when (spec.actionId) {
            EditorActionIds.BOLD -> arg.toFloatOrNull()?.let { try { Settings.setBoldWeight(it) } catch (_: Throwable) {} }
            EditorActionIds.ITALIC -> arg.toFloatOrNull()?.let { try { Settings.setItalicSkew(it) } catch (_: Throwable) {} }
            else -> {}
        }
    }

    private fun handleTap(spec: PanelToolSpec) {
        recordUsage(spec)
        val actionId = spec.actionId
        if (actionId == null) {
            onCustomTool(spec.id)
            return
        }
        if (spec.argRequiredOnTap) {
            showParamDialog(spec, defaultArgFor(spec))
            return
        }
        // B / I：选中文字已加粗/斜体 -> 点按关闭；未加粗 -> 点按使用持久化默认值
        if (actionId == EditorActionIds.BOLD || actionId == EditorActionIds.ITALIC) {
            val st = getSession()?.styleAtSelectionStart() ?: return
            val already = if (actionId == EditorActionIds.BOLD) st.bold > 0f else st.italicSkew > 0f
            if (already) execute(spec, null) else execute(spec, defaultArgFor(spec))
            return
        }
        // 其余带默认参数的按钮（A+/A-/引用等）点按也应走持久化默认值，不能退回动作层的写死值
        execute(spec, if (spec.defaultArg != null) defaultArgFor(spec) else null)
    }

    private fun handleLongPress(spec: PanelToolSpec) {
        recordUsage(spec)
        val actionId = spec.actionId
        if (actionId == null) {
            onCustomLongTool(spec.id)
            return
        }
        val action = registry.get(actionId) ?: return
        if (action.longPressDescription != null) {
            showParamDialog(spec, defaultArgFor(spec))
        }
    }

    private fun showParamDialog(spec: PanelToolSpec, initial: String) {
        val ctx = panel.context
        val act = ctx as? android.app.Activity
        val actionId = spec.actionId ?: return
        val s = getSession()
        // 旧版颜色盘 / 纸底长按参数卡
        if (act != null && s != null) {
            when (actionId) {
                EditorActionIds.COLOR -> {
                    val initial = s.styleAtSelectionStart().color ?: 0xFF1F2329.toInt()
                    EditorUiKit.showColorPalette(act, "字色", initial) { c ->
                        // 无选区时同时写入持久化默认字色：移动光标/切后台回来新输入仍沿用该字色；
                        // 有选区只改当前选中段，避免一次给选区上色把全局默认也悄悄改掉。
                        if (!s.hasSelection()) {
                            try { Settings.setDefaultTextColor(if (c == 0) null else c) } catch (_: Throwable) {}
                        }
                        if (c == 0) applyActionById(EditorActionIds.CLEAR_COLOR, null)
                        else execute(spec, c.toString())
                        if (!s.hasSelection()) onDefaultsChanged()
                    }
                    return
                }
                EditorActionIds.PAPER -> {
                    val defColor = try { Settings.paperColor("note") } catch (_: Throwable) { 0xFFF4F6F9.toInt() }
                    val defHeight = try { Settings.paperVeilHeight() } catch (_: Throwable) { 35 }
                    showPaperCard(act, defColor, defHeight)
                    return
                }
                EditorActionIds.UNDERLINE -> {
                    showUnderlineCard(act, s)
                    return
                }
                EditorActionIds.BOLD -> {
                    val def = (defaultArgFor(spec).toFloatOrNull() ?: Settings.boldWeight()).coerceIn(0.1f, 1.6f)
                    val cur = s.styleAtSelectionStart().bold
                    val init = ((if (cur > 0f) cur else def) * 100f).toInt().coerceIn(10, 160)
                    val defInit = (def * 100f).toInt().coerceIn(10, 160)
                    showSliderToolCard(
                        act, spec, com.sideroca.shinian.core.ui.UiCardSpecs.BOLD, "加粗力度",
                        10, 160, init, defInit, valueScale = 0.01f, valueDecimals = 2,
                        onDefaultChange = { v ->
                            Settings.setDefaultTextBold(v / 100f)
                            onDefaultsChanged()
                        }
                    )
                    return
                }
                EditorActionIds.ITALIC -> {
                    val def = (defaultArgFor(spec).toFloatOrNull() ?: Settings.italicSkew()).coerceIn(0.05f, 0.8f)
                    val cur = s.styleAtSelectionStart().italicSkew
                    val init = ((if (cur > 0f) cur else def) * 100f).toInt().coerceIn(5, 80)
                    val defInit = (def * 100f).toInt().coerceIn(5, 80)
                    showSliderToolCard(
                        act, spec, com.sideroca.shinian.core.ui.UiCardSpecs.ITALIC, "斜体倾斜",
                        5, 80, init, defInit, valueScale = 0.01f, valueDecimals = 2,
                        onDefaultChange = { v ->
                            Settings.setDefaultTextItalic(v / 100f)
                            onDefaultsChanged()
                        }
                    )
                    return
                }
                EditorActionIds.ALPHA -> {
                    val def = (defaultArgFor(spec).toIntOrNull() ?: 180).coerceIn(0, 255)
                    val cur = s.styleAtSelectionStart().alpha.coerceIn(0, 255)
                    val init = if (cur != 255) cur else def
                    showSliderToolCard(
                        act, spec, com.sideroca.shinian.core.ui.UiCardSpecs.ALPHA, "文字透明度",
                        0, 255, init, def, unit = " / 255",
                        onDefaultChange = { v ->
                            Settings.setDefaultTextAlpha(v)
                            onDefaultsChanged()
                        }
                    )
                    return
                }
                EditorActionIds.FONT_SIZE -> {
                    showFontSizeCard(act, spec)
                    return
                }
                EditorActionIds.QUOTE -> {
                    val def = (defaultArgFor(spec).toIntOrNull() ?: 16).coerceIn(4, 200)
                    val cur = s.styleAtSelectionStart().quoteIndent
                    val init = (if (cur > 0f) cur else def.toFloat()).toInt().coerceIn(4, 200)
                    showQuoteCard(act, spec, init, def)
                    return
                }
                EditorActionIds.PARA_GAP -> {
                    val def = (defaultArgFor(spec).toIntOrNull() ?: 6).coerceIn(-60, 120)
                    val cur = s.styleAtSelectionStart().paragraphGapPx.toInt().coerceIn(-60, 120)
                    val init = if (cur != 0) cur else def
                    showSliderToolCard(
                        act, spec, com.sideroca.shinian.core.ui.UiCardSpecs.PARA_GAP, "段距额外像素",
                        -60, 120, init, def, unit = " px",
                        onDefaultChange = { v ->
                            Settings.setDefaultTextParaGapPx(v.toFloat())
                            onDefaultsChanged()
                        }
                    )
                    return
                }
                EditorActionIds.STRIKE -> {
                    showStrikeCard(act)
                    return
                }
                EditorActionIds.SHADOW -> {
                    showShadowCard(act)
                    return
                }
                EditorActionIds.SIZE_DOWN -> {
                    val def = ((defaultArgFor(spec).toFloatOrNull() ?: 0.9f) * 100f).toInt().coerceIn(50, 99)
                    showSliderToolCard(
                        act, spec, com.sideroca.shinian.core.ui.UiCardSpecs.SIZE_DOWN, "缩小比例",
                        50, 99, def, def, valueScale = 0.01f, valueDecimals = 2
                    )
                    return
                }
                EditorActionIds.SIZE_UP -> {
                    val def = ((defaultArgFor(spec).toFloatOrNull() ?: 1.12f) * 100f).toInt().coerceIn(101, 200)
                    showSliderToolCard(
                        act, spec, com.sideroca.shinian.core.ui.UiCardSpecs.SIZE_UP, "放大比例",
                        101, 200, def, def, valueScale = 0.01f, valueDecimals = 2
                    )
                    return
                }
            }
        }
        if (act != null) {
            val cardId = "card.param.${spec.id}"
            val initValue = initial.ifBlank { defaultArgFor(spec) }
            val hint = spec.paramHint ?: "参数"
            var popup: android.widget.PopupWindow? = null
            val actions = com.sideroca.shinian.core.ui.UiActionRegistry()
            actions.register("$cardId.cancel") { popup?.dismiss(); true }
            actions.register("$cardId.confirm") {
                val input = com.sideroca.shinian.ui.UiPageSpecViewQuery.find(popup?.contentView, "$cardId.input") as? EditText
                val raw = input?.text?.toString() ?: ""
                val normalized = normalizeArg(actionId, raw)
                if (normalized == null) {
                    android.widget.Toast.makeText(ctx, "参数格式不对", android.widget.Toast.LENGTH_SHORT).show()
                } else {
                    execute(spec, normalized)
                    popup?.dismiss()
                }
                true
            }
            val defaultSpec = com.sideroca.shinian.core.ui.UiCardSpecs.paramInput(cardId, spec.label, initValue, hint)
            popup = com.sideroca.shinian.ui.UiCardHost.show(
                act, panel, cardId, defaultSpec, actions, focusable = true
            )
            return
        }
        // 非 Activity 上下文兜底
        val input = EditText(ctx).apply {
            setText(initial)
            hint = spec.paramHint ?: "参数"
            inputType = InputType.TYPE_CLASS_TEXT
            setSelection(text.length)
        }
        AlertDialog.Builder(ctx)
            .setTitle(spec.label)
            .setMessage(spec.paramHint ?: "")
            .setView(input)
            .setPositiveButton("确定") { _, _ ->
                val raw = input.text?.toString() ?: ""
                val normalized = normalizeArg(actionId, raw)
                if (normalized == null) Toast.makeText(ctx, "参数格式不对", Toast.LENGTH_SHORT).show()
                else execute(spec, normalized)
            }
            .setNegativeButton("取消", null)
            .show().also { dlg ->
                (ctx as? android.app.Activity)?.let { com.sideroca.shinian.ui.UiDialogControls.attach(it, dlg) }
            }
    }

    /**
     * 统一双滑条参数卡（加粗/斜体/透明/引用/段距）：UiCardSpecs.sliderCard + UiCardHost，
     * 保留原行为：当前值只在点「应用」时写入选中文字；默认值拖动即持久化。
     */
    private fun showSliderToolCard(
        act: android.app.Activity,
        spec: PanelToolSpec,
        cardId: String,
        title: String,
        min: Int,
        max: Int,
        initial: Int,
        defaultInitial: Int,
        unit: String = "",
        valueScale: Float = 1f,
        valueDecimals: Int = 0,
        onDefaultChange: ((Int) -> Unit)? = null
    ) {
        var chosen = initial.coerceIn(min, max)
        var defVal = defaultInitial.coerceIn(min, max)
        var popup: android.widget.PopupWindow? = null
        val actions = com.sideroca.shinian.core.ui.UiActionRegistry()
        fun argOf(v: Int): String = if (valueScale == 1f) v.toString() else (v * valueScale).toString()
        actions.register(
            "$cardId.current",
            state = { com.sideroca.shinian.core.ui.UiActionState(value = chosen) }
        ) { args ->
            chosen = (args?.optInt("value", chosen) ?: chosen).coerceIn(min, max)
            true
        }
        actions.register(
            "$cardId.default",
            state = { com.sideroca.shinian.core.ui.UiActionState(value = defVal) }
        ) { args ->
            val v = (args?.optInt("value", defVal) ?: defVal).coerceIn(min, max)
            defVal = v
            saveDefaultArg(spec, argOf(v))
            onDefaultChange?.invoke(v)
            true
        }
        actions.register("$cardId.cancel") { popup?.dismiss(); true }
        actions.register("$cardId.apply") {
            execute(spec, argOf(chosen))
            popup?.dismiss()
            true
        }
        val defaultSpec = com.sideroca.shinian.core.ui.UiCardSpecs.sliderCard(
            cardId, title, min, max, chosen, defVal, unit, valueScale, valueDecimals
        )
        popup = com.sideroca.shinian.ui.UiCardHost.show(act, panel, cardId, defaultSpec, actions)
    }

    private fun showSliderCard(
        act: android.app.Activity,
        title: String,
        min: Int,
        max: Int,
        initial: Int,
        fmt: (Int) -> String,
        onApply: (Int) -> Unit,
        defaultInitial: Int? = null,
        onDefaultChange: ((Int) -> Unit)? = null
    ) {
        var chosen = initial
        var defaultVal = defaultInitial ?: initial
        val box = EditorUiKit.box(act)
        box.addView(EditorUiKit.title(act, title))
        box.addView(EditorUiKit.sliderRow(act, "当前值", min, max, initial, fmt) { chosen = it })
        if (defaultInitial != null) {
            box.addView(EditorUiKit.sliderRow(act, "默认值", min, max, defaultInitial, fmt) { def ->
                defaultVal = def
                onDefaultChange?.invoke(def)
            })
            box.addView(EditorUiKit.hint(act, "「当前值」只应用到这次选中的文字；「默认值」是持久状态机：之后新输入的文字都按它来（重启仍生效）。"))
        }
        var popup: android.widget.PopupWindow? = null
        val row = android.widget.LinearLayout(act).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.END
            setPadding(0, EditorUiKit.dp(act, 10f), 0, 0)
        }
        row.addView(EditorUiKit.chip(act, "取消") { popup?.dismiss() })
        row.addView(EditorUiKit.chip(act, "应用", selected = true) {
            onApply(chosen)
            popup?.dismiss()
        }, android.widget.LinearLayout.LayoutParams(
            android.widget.LinearLayout.LayoutParams.WRAP_CONTENT,
            android.widget.LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { marginStart = EditorUiKit.dp(act, 8f) })
        box.addView(row)
        popup = EditorUiKit.showCard(act, panel, box)
    }

    /**
     * 统一“字号”卡片：预设档位 + 当前字号滑条 + 持久化默认字号 + 恢复初始。
     * 字号用绝对比例（作用于 baseFontPx 的倍率）表示，同时显示换算后的 px，不再用 A+/A- 乘倍率。
     */
    private fun showFontSizeCard(act: android.app.Activity, spec: PanelToolSpec) {
        val s = getSession() ?: return
        val basePx = android.util.TypedValue.applyDimension(
            android.util.TypedValue.COMPLEX_UNIT_SP,
            Settings.noteFontSize(),
            act.resources.displayMetrics
        )
        fun labelFor(pct: Int): String = "$pct% · 约${(basePx * pct / 100f).toInt()}px"
        var chosen = Math.round(s.styleAtSelectionStart().fontScale.coerceIn(0.5f, 3f) * 100f)
            .coerceIn(50, 300)
        var defPct = Math.round((Settings.defaultTextFontScale() ?: 1f) * 100f).coerceIn(50, 300)
        var popup: android.widget.PopupWindow? = null
        val actions = com.sideroca.shinian.core.ui.UiActionRegistry()
        fun syncValueText() {
            popup?.contentView?.let { root ->
                UiPageSpecViewQuery.setText(root, "card.font_size.value", labelFor(chosen))
            }
        }
        actions.register(
            "card.font_size.current",
            state = { com.sideroca.shinian.core.ui.UiActionState(value = chosen) }
        ) { args ->
            chosen = (args?.optInt("value", chosen) ?: chosen).coerceIn(50, 300)
            syncValueText()
            true
        }
        actions.register(
            "card.font_size.default",
            state = { com.sideroca.shinian.core.ui.UiActionState(value = defPct) }
        ) { args ->
            val v = (args?.optInt("value", defPct) ?: defPct).coerceIn(50, 300)
            defPct = v
            Settings.setDefaultTextFontScale(v / 100f)
            onDefaultsChanged()
            // 无选区时，“当前字号”就是跟着默认状态机走的；同步滑条/标签，
            // 否则用户拖了默认字号再点“应用到选中”会把旧 chosen 写回去，看起来完全不生效。
            if (!s.hasSelection()) {
                chosen = v
                popup?.contentView?.let { root ->
                    UiPageSpecViewQuery.setSliderProgress(root, "card.font_size.current", 50, 300, v)
                    UiPageSpecViewQuery.setText(root, "card.font_size.value", labelFor(v))
                }
            }
            true
        }
        val presets = listOf(85 to "小", 100 to "标准", 115 to "较大", 130 to "大", 150 to "超大", 180 to "特大")
        for ((pct, _) in presets) {
            actions.register("card.font_size.preset_$pct") {
                chosen = pct
                popup?.contentView?.let { root ->
                    UiPageSpecViewQuery.setSliderProgress(root, "card.font_size.current", 50, 300, pct)
                    UiPageSpecViewQuery.setText(root, "card.font_size.value", labelFor(pct))
                }
                true
            }
        }
        actions.register("card.font_size.cancel") { popup?.dismiss(); true }
        actions.register("card.font_size.reset") {
            chosen = 100
            defPct = 100
            Settings.setDefaultTextFontScale(null)
            onDefaultsChanged()
            execute(spec, "1.0")
            android.widget.Toast.makeText(act, "已恢复初始字号（100%）", android.widget.Toast.LENGTH_SHORT).show()
            popup?.dismiss()
            true
        }
        actions.register("card.font_size.set_default") {
            Settings.setDefaultTextFontScale(chosen / 100f)
            onDefaultsChanged()
            android.widget.Toast.makeText(act, "默认字号已设为 ${chosen}%", android.widget.Toast.LENGTH_SHORT).show()
            popup?.dismiss()
            true
        }
        actions.register("card.font_size.apply") {
            execute(spec, (chosen / 100f).toString())
            popup?.dismiss()
            true
        }
        val defaultSpec = com.sideroca.shinian.core.ui.UiCardSpecs.fontSize(chosen, defPct, basePx.toInt(), hasSelection = s.hasSelection())
        popup = com.sideroca.shinian.ui.UiCardHost.show(
            act, panel, com.sideroca.shinian.core.ui.UiCardSpecs.FONT_SIZE, defaultSpec, actions
        )
    }

    private fun showUnderlineCard(act: android.app.Activity, s: EditorSession) {
        val cur = s.styleAtSelectionStart()
        var color: Int? = cur.underlineColor
        var offset = Math.round((cur.underlineOffsetEm ?: 0.14f) * 100f).toInt().coerceIn(0, 80)
        var width = Math.round((cur.underlineWidthEm ?: 0.05f) * 100f).toInt().coerceIn(1, 30)
        var defaultOn = Settings.defaultTextUnderline() == true
        var popup: android.widget.PopupWindow? = null
        val actions = com.sideroca.shinian.core.ui.UiActionRegistry()
        fun colorLabel(): String = com.sideroca.shinian.core.ui.UiCardSpecs.underlineColorLabel(color)
        actions.register("card.underline.color") {
            EditorUiKit.showColorPalette(act, "下划线颜色", color ?: cur.color ?: 0xFF1F2329.toInt()) { c ->
                color = if (c == 0) null else c
                popup?.contentView?.let { root ->
                    UiPageSpecViewQuery.setActionLabel(root, "card.underline.color", colorLabel())
                }
            }
            true
        }
        actions.register(
            "card.underline.offset",
            state = { com.sideroca.shinian.core.ui.UiActionState(value = offset) }
        ) { args ->
            offset = (args?.optInt("value", offset) ?: offset).coerceIn(0, 80)
            true
        }
        actions.register(
            "card.underline.width",
            state = { com.sideroca.shinian.core.ui.UiActionState(value = width) }
        ) { args ->
            width = (args?.optInt("value", width) ?: width).coerceIn(1, 30)
            true
        }
        actions.register(
            "card.underline.default_switch",
            state = { com.sideroca.shinian.core.ui.UiActionState(checked = defaultOn) }
        ) { args ->
            defaultOn = args?.optBoolean("checked", !defaultOn) ?: !defaultOn
            Settings.setDefaultTextUnderline(defaultOn)
            if (defaultOn) {
                Settings.setDefaultTextUnderlineColor(if (color == null) 0 else color)
                Settings.setDefaultTextUnderlineOffsetEm(offset / 100f)
                Settings.setDefaultTextUnderlineWidthEm(width / 100f)
            }
            onDefaultsChanged()
            true
        }
        actions.register("card.underline.follow_color") {
            color = null
            popup?.contentView?.let { root ->
                UiPageSpecViewQuery.setActionLabel(root, "card.underline.color", colorLabel())
            }
            true
        }
        actions.register("card.underline.save_default") {
            defaultOn = true
            Settings.setDefaultTextUnderline(true)
            Settings.setDefaultTextUnderlineColor(if (color == null) 0 else color)
            Settings.setDefaultTextUnderlineOffsetEm(offset / 100f)
            Settings.setDefaultTextUnderlineWidthEm(width / 100f)
            popup?.contentView?.let { root ->
                UiPageSpecViewQuery.setSwitchChecked(root, "card.underline.default_switch", true)
            }
            onDefaultsChanged()
            android.widget.Toast.makeText(act, "下划线当前样式已设为新文字默认", android.widget.Toast.LENGTH_SHORT).show()
            true
        }
        actions.register("card.underline.reset_style") {
            color = null
            offset = 14
            width = 5
            defaultOn = Settings.defaultTextUnderline() == true
            popup?.contentView?.let { root ->
                UiPageSpecViewQuery.setSliderProgress(root, "card.underline.offset", 0, 80, offset)
                UiPageSpecViewQuery.setSliderProgress(root, "card.underline.width", 1, 30, width)
                UiPageSpecViewQuery.setActionLabel(root, "card.underline.color", colorLabel())
                UiPageSpecViewQuery.setSwitchChecked(root, "card.underline.default_switch", defaultOn)
            }
            true
        }
        actions.register("card.underline.cancel") { popup?.dismiss(); true }
        actions.register("card.underline.apply") {
            s.applyOrStoreStyle { st ->
                st.copy(
                    underline = true,
                    underlineColor = color,
                    underlineOffsetEm = offset / 100f,
                    underlineWidthEm = width / 100f
                )
            }
            onChanged()
            popup?.dismiss()
            true
        }
        actions.register("card.underline.off") {
            s.applyOrStoreStyle { st ->
                st.copy(underline = false, underlineColor = null, underlineOffsetEm = null, underlineWidthEm = null)
            }
            onChanged()
            popup?.dismiss()
            true
        }
        val defaultSpec = com.sideroca.shinian.core.ui.UiCardSpecs.underline(color, offset, width, defaultOn)
        popup = com.sideroca.shinian.ui.UiCardHost.show(
            act, panel, com.sideroca.shinian.core.ui.UiCardSpecs.UNDERLINE, defaultSpec, actions
        )
    }

    private fun showPaperCard(act: android.app.Activity, initialColor: Int, initialHeight: Int) {
        val s = getSession() ?: return
        val st = s.styleAtSelectionStart()
        val spec = tools.firstOrNull { it.actionId == EditorActionIds.PAPER } ?: return
        val saved = defaultArgFor(spec).split(',').map { it.trim() }
        val defColor = saved.getOrNull(0)?.toLongOrNull()?.toInt() ?: initialColor
        val defHeight = (saved.getOrNull(1)?.toIntOrNull() ?: initialHeight).coerceIn(10, 100)
        var defaultColor = defColor
        var defaultHeight = defHeight
        var chosenColor = st.paperColor ?: defColor
        var chosenHeight = if (st.paperColor != null) st.paperHeightPct.coerceIn(10, 100) else defHeight
        var popup: android.widget.PopupWindow? = null
        val noteId = try { getNoteId() } catch (_: Throwable) { -1L }
        var autoStrength = try {
            if (noteId > 0) Settings.notePaperAutoStrength(noteId) else 70
        } catch (_: Throwable) { 70 }.coerceIn(0, 100)
        val actions = com.sideroca.shinian.core.ui.UiActionRegistry()
        actions.register(
            "card.paper.auto_strength",
            state = { com.sideroca.shinian.core.ui.UiActionState(value = autoStrength) }
        ) { args ->
            autoStrength = (args?.optInt("value", autoStrength) ?: autoStrength).coerceIn(0, 100)
            try {
                if (noteId > 0) Settings.setNotePaperAutoStrength(noteId, autoStrength)
            } catch (_: Throwable) {}
            try { onPaperAutoChanged() } catch (_: Throwable) {}
            true
        }
        actions.register(
            "card.paper.height",
            state = { com.sideroca.shinian.core.ui.UiActionState(value = chosenHeight) }
        ) { args ->
            chosenHeight = (args?.optInt("value", chosenHeight) ?: chosenHeight).coerceIn(10, 100)
            true
        }
        actions.register(
            "card.paper.default_height",
            state = { com.sideroca.shinian.core.ui.UiActionState(value = defaultHeight) }
        ) { args ->
            val v = (args?.optInt("value", defaultHeight) ?: defaultHeight).coerceIn(10, 100)
            defaultHeight = v
            saveDefaultArg(spec, "$defaultColor,$defaultHeight")
            true
        }
        actions.register("card.paper.color") {
            EditorUiKit.showColorPalette(act, "纸底颜色", chosenColor) { c ->
                chosenColor = if (c == 0) Settings.paperColor("note") else c
            }
            true
        }
        actions.register("card.paper.set_default_color") {
            defaultColor = chosenColor
            saveDefaultArg(spec, "$defaultColor,$defaultHeight")
            true
        }
        actions.register("card.paper.clear") {
            applyActionById(EditorActionIds.CLEAR_PAPER, null)
            popup?.dismiss()
            true
        }
        actions.register("card.paper.cancel") { popup?.dismiss(); true }
        actions.register("card.paper.apply") {
            execute(spec, "$chosenColor,$chosenHeight")
            popup?.dismiss()
            true
        }
        val defaultSpec = com.sideroca.shinian.core.ui.UiCardSpecs.paper(chosenHeight, defaultHeight, autoStrength)
        popup = com.sideroca.shinian.ui.UiCardHost.show(
            act, panel, com.sideroca.shinian.core.ui.UiCardSpecs.PAPER, defaultSpec, actions
        )
    }

    /** S 中划线参数卡：粗细/上下位置/颜色（或跟随文字）/恢复默认；改动直接写 Settings 并触发重绘。 */
    /** 引用卡：缩进当前/默认（写入选中/默认状态机）+ 引用竖条样式（全局立即生效）。 */
    private fun showQuoteCard(act: android.app.Activity, spec: PanelToolSpec, initial: Int, defaultInitial: Int) {
        var chosen = initial.coerceIn(4, 200)
        var defVal = defaultInitial.coerceIn(4, 200)
        var barWidthTenths = Math.round(Settings.quoteBarWidthDp() * 10f).coerceIn(10, 100)
        var barGap = Settings.quoteGapDp().toInt().coerceIn(0, 40)
        var barColor = Settings.quoteBarColor()
        var textAlpha = Settings.quoteTextAlphaPct().coerceIn(20, 100)
        var popup: android.widget.PopupWindow? = null
        val actions = com.sideroca.shinian.core.ui.UiActionRegistry()
        fun barColorLabel(): String =
            if (barColor == 0) "竖条颜色：跟随强调色"
            else String.format(java.util.Locale.US, "竖条颜色：#%06X", barColor and 0xFFFFFF)
        fun updateBarViews() {
            popup?.contentView?.let { root ->
                UiPageSpecViewQuery.setSliderProgress(root, "card.quote.bar_width", 10, 100, barWidthTenths)
                UiPageSpecViewQuery.setSliderProgress(root, "card.quote.bar_gap", 0, 40, barGap)
                UiPageSpecViewQuery.setSliderProgress(root, "card.quote.text_alpha", 20, 100, textAlpha)
                UiPageSpecViewQuery.setActionLabel(root, "card.quote.bar_color", barColorLabel())
            }
        }
        actions.register(
            "card.quote.current",
            state = { com.sideroca.shinian.core.ui.UiActionState(value = chosen) }
        ) { args ->
            chosen = (args?.optInt("value", chosen) ?: chosen).coerceIn(4, 200)
            true
        }
        actions.register(
            "card.quote.default",
            state = { com.sideroca.shinian.core.ui.UiActionState(value = defVal) }
        ) { args ->
            val v = (args?.optInt("value", defVal) ?: defVal).coerceIn(4, 200)
            defVal = v
            saveDefaultArg(spec, v.toString())
            Settings.setDefaultTextQuoteIndent(v.toFloat())
            onDefaultsChanged()
            true
        }
        actions.register(
            "card.quote.bar_width",
            state = { com.sideroca.shinian.core.ui.UiActionState(value = barWidthTenths) }
        ) { args ->
            barWidthTenths = (args?.optInt("value", barWidthTenths) ?: barWidthTenths).coerceIn(10, 100)
            Settings.setQuoteBarWidthDp(barWidthTenths / 10f)
            onDefaultsChanged()
            true
        }
        actions.register(
            "card.quote.bar_gap",
            state = { com.sideroca.shinian.core.ui.UiActionState(value = barGap) }
        ) { args ->
            barGap = (args?.optInt("value", barGap) ?: barGap).coerceIn(0, 40)
            Settings.setQuoteGapDp(barGap.toFloat())
            onDefaultsChanged()
            true
        }
        actions.register(
            "card.quote.text_alpha",
            state = { com.sideroca.shinian.core.ui.UiActionState(value = textAlpha) }
        ) { args ->
            textAlpha = (args?.optInt("value", textAlpha) ?: textAlpha).coerceIn(20, 100)
            Settings.setQuoteTextAlphaPct(textAlpha)
            onDefaultsChanged()
            true
        }
        actions.register("card.quote.bar_color") {
            EditorUiKit.showColorPalette(act, "引用竖条颜色", if (barColor != 0) barColor else 0xFF1F2329.toInt()) { c ->
                barColor = if (c == 0) 0 else (c or 0xFF000000.toInt())
                Settings.setQuoteBarColor(barColor)
                popup?.contentView?.let { root ->
                    UiPageSpecViewQuery.setActionLabel(root, "card.quote.bar_color", barColorLabel())
                }
                onDefaultsChanged()
            }
            true
        }
        actions.register("card.quote.bar_follow") {
            barColor = 0
            Settings.setQuoteBarColor(0)
            popup?.contentView?.let { root ->
                UiPageSpecViewQuery.setActionLabel(root, "card.quote.bar_color", barColorLabel())
            }
            onDefaultsChanged()
            true
        }
        actions.register("card.quote.bar_reset") {
            barWidthTenths = 30
            barGap = 8
            barColor = 0
            textAlpha = 100
            Settings.setQuoteBarWidthDp(3f)
            Settings.setQuoteGapDp(8f)
            Settings.setQuoteBarColor(0)
            Settings.setQuoteTextAlphaPct(100)
            updateBarViews()
            onDefaultsChanged()
            true
        }
        actions.register("card.quote.cancel") { popup?.dismiss(); true }
        actions.register("card.quote.apply") {
            execute(spec, chosen.toString())
            popup?.dismiss()
            true
        }
        actions.register("card.quote.close") { popup?.dismiss(); true }
        val defaultSpec = com.sideroca.shinian.core.ui.UiCardSpecs.quote(
            chosen, defVal, barWidthTenths, barGap, barColor, textAlpha
        )
        popup = com.sideroca.shinian.ui.UiCardHost.show(
            act, panel, com.sideroca.shinian.core.ui.UiCardSpecs.QUOTE, defaultSpec, actions
        )
    }

    private fun showStrikeCard(act: android.app.Activity) {
        var widthTenths = Math.round(Settings.strikeWidthDp() * 10f).coerceIn(5, 40)
        var posPct = Settings.strikePosPct().coerceIn(-30, 30)
        var color = Settings.strikeColor()
        var defaultOn = Settings.defaultTextStrike() == true
        var popup: android.widget.PopupWindow? = null
        val actions = com.sideroca.shinian.core.ui.UiActionRegistry()
        fun colorLabel(): String = com.sideroca.shinian.core.ui.UiCardSpecs.strikeColorLabel(color)
        actions.register(
            "card.strike.width",
            state = { com.sideroca.shinian.core.ui.UiActionState(value = widthTenths) }
        ) { args ->
            widthTenths = (args?.optInt("value", widthTenths) ?: widthTenths).coerceIn(5, 40)
            Settings.setStrikeWidthDp(widthTenths / 10f)
            onDefaultsChanged()
            true
        }
        actions.register(
            "card.strike.pos",
            state = { com.sideroca.shinian.core.ui.UiActionState(value = posPct) }
        ) { args ->
            posPct = (args?.optInt("value", posPct) ?: posPct).coerceIn(-30, 30)
            Settings.setStrikePosPct(posPct)
            onDefaultsChanged()
            true
        }
        actions.register("card.strike.color") {
            EditorUiKit.showColorPalette(
                act, "中划线颜色", if (color != 0) color else 0xFF1F2329.toInt()
            ) { c ->
                color = if (c == 0) 0 else (c or 0xFF000000.toInt())
                Settings.setStrikeColor(color)
                popup?.contentView?.let { root ->
                    UiPageSpecViewQuery.setActionLabel(root, "card.strike.color", colorLabel())
                }
                onDefaultsChanged()
            }
            true
        }
        actions.register("card.strike.follow") {
            color = 0
            Settings.setStrikeColor(0)
            popup?.contentView?.let { root ->
                UiPageSpecViewQuery.setActionLabel(root, "card.strike.color", colorLabel())
            }
            onDefaultsChanged()
            true
        }
        actions.register("card.strike.reset") {
            widthTenths = 11
            posPct = 0
            color = 0
            Settings.setStrikeWidthDp(1.1f)
            Settings.setStrikePosPct(0)
            Settings.setStrikeColor(0)
            popup?.contentView?.let { root ->
                UiPageSpecViewQuery.setSliderProgress(root, "card.strike.width", 5, 40, 11)
                UiPageSpecViewQuery.setSliderProgress(root, "card.strike.pos", -30, 30, 0)
                UiPageSpecViewQuery.setActionLabel(root, "card.strike.color", colorLabel())
            }
            onDefaultsChanged()
            true
        }
        actions.register(
            "card.strike.default_switch",
            state = { com.sideroca.shinian.core.ui.UiActionState(checked = defaultOn) }
        ) { args ->
            defaultOn = args?.optBoolean("checked", !defaultOn) ?: !defaultOn
            Settings.setDefaultTextStrike(defaultOn)
            onDefaultsChanged()
            true
        }
        actions.register("card.strike.close") { popup?.dismiss(); true }
        val defaultSpec = com.sideroca.shinian.core.ui.UiCardSpecs.strike(widthTenths, posPct, color, defaultOn)
        popup = com.sideroca.shinian.ui.UiCardHost.show(
            act, panel, com.sideroca.shinian.core.ui.UiCardSpecs.STRIKE, defaultSpec, actions
        )
    }

    /** 阴影参数卡：模糊半径/X/Y 偏移/颜色/浓度/恢复默认；改动直接写 Settings 并触发重绘。 */
    private fun showShadowCard(act: android.app.Activity) {
        var radiusTenths = Math.round(Settings.shadowRadiusDp() * 10f).coerceIn(0, 160)
        var dxTenths = Math.round(Settings.shadowDxDp() * 10f).coerceIn(-100, 100)
        var dyTenths = Math.round(Settings.shadowDyDp() * 10f).coerceIn(-100, 100)
        var alphaPct = Settings.shadowAlpha().coerceIn(0, 100)
        var color = Settings.shadowColor()
        var defaultOn = Settings.defaultTextShadow() == true
        var popup: android.widget.PopupWindow? = null
        val actions = com.sideroca.shinian.core.ui.UiActionRegistry()
        fun colorLabel(): String = com.sideroca.shinian.core.ui.UiCardSpecs.shadowColorLabel(color)
        fun updateAllViews() {
            popup?.contentView?.let { root ->
                UiPageSpecViewQuery.setSliderProgress(root, "card.shadow.radius", 0, 160, radiusTenths)
                UiPageSpecViewQuery.setSliderProgress(root, "card.shadow.dx", -100, 100, dxTenths)
                UiPageSpecViewQuery.setSliderProgress(root, "card.shadow.dy", -100, 100, dyTenths)
                UiPageSpecViewQuery.setSliderProgress(root, "card.shadow.alpha", 0, 100, alphaPct)
                UiPageSpecViewQuery.setActionLabel(root, "card.shadow.color", colorLabel())
            }
        }
        actions.register(
            "card.shadow.radius",
            state = { com.sideroca.shinian.core.ui.UiActionState(value = radiusTenths) }
        ) { args ->
            radiusTenths = (args?.optInt("value", radiusTenths) ?: radiusTenths).coerceIn(0, 160)
            Settings.setShadowRadiusDp(radiusTenths / 10f)
            onDefaultsChanged()
            true
        }
        actions.register(
            "card.shadow.dx",
            state = { com.sideroca.shinian.core.ui.UiActionState(value = dxTenths) }
        ) { args ->
            dxTenths = (args?.optInt("value", dxTenths) ?: dxTenths).coerceIn(-100, 100)
            Settings.setShadowDxDp(dxTenths / 10f)
            onDefaultsChanged()
            true
        }
        actions.register(
            "card.shadow.dy",
            state = { com.sideroca.shinian.core.ui.UiActionState(value = dyTenths) }
        ) { args ->
            dyTenths = (args?.optInt("value", dyTenths) ?: dyTenths).coerceIn(-100, 100)
            Settings.setShadowDyDp(dyTenths / 10f)
            onDefaultsChanged()
            true
        }
        actions.register(
            "card.shadow.alpha",
            state = { com.sideroca.shinian.core.ui.UiActionState(value = alphaPct) }
        ) { args ->
            alphaPct = (args?.optInt("value", alphaPct) ?: alphaPct).coerceIn(0, 100)
            Settings.setShadowAlpha(alphaPct)
            onDefaultsChanged()
            true
        }
        actions.register("card.shadow.color") {
            EditorUiKit.showColorPalette(act, "阴影颜色", color) { c ->
                color = if (c == 0) 0xFF000000.toInt() else (c or 0xFF000000.toInt())
                Settings.setShadowColor(color)
                popup?.contentView?.let { root ->
                    UiPageSpecViewQuery.setActionLabel(root, "card.shadow.color", colorLabel())
                }
                onDefaultsChanged()
            }
            true
        }
        actions.register("card.shadow.reset") {
            radiusTenths = 40
            dxTenths = 0
            dyTenths = 20
            alphaPct = 40
            color = 0xFF000000.toInt()
            Settings.setShadowRadiusDp(4f)
            Settings.setShadowDxDp(0f)
            Settings.setShadowDyDp(2f)
            Settings.setShadowAlpha(40)
            Settings.setShadowColor(color)
            updateAllViews()
            onDefaultsChanged()
            true
        }
        actions.register(
            "card.shadow.default_switch",
            state = { com.sideroca.shinian.core.ui.UiActionState(checked = defaultOn) }
        ) { args ->
            defaultOn = args?.optBoolean("checked", !defaultOn) ?: !defaultOn
            Settings.setDefaultTextShadow(defaultOn)
            onDefaultsChanged()
            true
        }
        actions.register("card.shadow.close") { popup?.dismiss(); true }
        val defaultSpec = com.sideroca.shinian.core.ui.UiCardSpecs.shadow(
            radiusTenths, dxTenths, dyTenths, color, alphaPct, defaultOn
        )
        popup = com.sideroca.shinian.ui.UiCardHost.show(
            act, panel, com.sideroca.shinian.core.ui.UiCardSpecs.SHADOW, defaultSpec, actions
        )
    }

    private fun applyActionById(actionId: String, arg: String?) {
        val s = getSession() ?: return
        if (registry.execute(actionId, s, arg)) {
            onChanged()
        }
        refresh()
    }

    private fun execute(spec: PanelToolSpec, arg: String?) {
        val s = getSession() ?: return
        val actionId = spec.actionId ?: return
        val ok = registry.execute(actionId, s, arg)
        if (ok) onChanged()
        refresh()
    }

    /** 面板参数输入统一在这里转成动作层能读的十进制 ARGB/数字；支持 #RRGGBB、#AARRGGBB、0x...。 */
    private fun normalizeArg(actionId: String, raw: String): String? {
        val t = raw.trim()
        if (t.isEmpty()) return null
        if (actionId == EditorActionIds.PAPER) {
            val parts = t.split(',').map { it.trim() }
            val color = parseColorToken(parts.getOrNull(0) ?: return null) ?: return null
            val pct = parts.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 100) ?: 35
            return "$color,$pct"
        }
        if (actionId == EditorActionIds.COLOR) {
            return parseColorToken(t)
        }
        return t
    }

    private fun parseColorToken(raw: String): String? {
        val t = raw.trim()
        if (t.startsWith("#")) {
            val h = t.substring(1)
            val full = when (h.length) {
                6 -> "FF$h"
                8 -> h
                else -> return null
            }
            val n = full.toLongOrNull(16) ?: return null
            return n.toInt().toString()
        }
        if (t.startsWith("0x", ignoreCase = true)) {
            val n = t.substring(2).toLongOrNull(16) ?: return null
            return n.toInt().toString()
        }
        return t.toLongOrNull()?.toInt()?.toString()
    }
}

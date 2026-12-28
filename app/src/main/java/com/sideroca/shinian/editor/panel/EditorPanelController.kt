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
    private val onCustomLongTool: (String) -> Unit = onCustomTool
) {
    private var tools: List<PanelToolSpec> = orderedTools()

    private fun orderedTools(): List<PanelToolSpec> {
        val base = EditorPanelSpecs.defaultTools()
        val byId = base.associateBy { it.id }
        val saved = try { Settings.flowToolOrder() } catch (_: Throwable) { emptyList() }
        val ordered = ArrayList<PanelToolSpec>()
        for (id in saved) {
            val sp = byId[id] ?: continue
            if (ordered.none { it.id == sp.id }) ordered.add(sp)
        }
        for (sp in base) if (ordered.none { it.id == sp.id }) ordered.add(sp)
        return ordered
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
        val useArg = arg ?: if (spec.argRequiredOnTap) normalizeArg(actionId, spec.defaultArg.orEmpty()) else null
        val ok = registry.execute(actionId, s, useArg)
        if (ok) onChanged()
        refresh()
        return ok
    }

    private fun handleTap(spec: PanelToolSpec) {
        val actionId = spec.actionId
        if (actionId == null) {
            onCustomTool(spec.id)
            return
        }
        if (spec.argRequiredOnTap) {
            showParamDialog(spec, spec.defaultArg ?: "")
            return
        }
        execute(spec, null)
    }

    private fun handleLongPress(spec: PanelToolSpec) {
        val actionId = spec.actionId
        if (actionId == null) {
            onCustomLongTool(spec.id)
            return
        }
        val action = registry.get(actionId) ?: return
        if (action.longPressDescription != null) {
            showParamDialog(spec, spec.defaultArg ?: "")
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
                    EditorUiKit.showColorPalette(act, "字色") { c ->
                        if (c == 0) applyActionById(EditorActionIds.CLEAR_COLOR, null)
                        else execute(spec, c.toString())
                    }
                    return
                }
                EditorActionIds.PAPER -> {
                    showPaperCard(act, 0xFFFFE8A3.toInt(), 35)
                    return
                }
                EditorActionIds.BOLD -> {
                    val cur = s.styleAtSelectionStart().bold
                    val init = ((if (cur > 0f) cur else Settings.boldWeight().coerceAtLeast(0.1f)) * 100f).toInt().coerceIn(10, 160)
                    showSliderCard(act, "加粗力度", 10, 160, init, { String.format("%.2f", it / 100f) }) { v ->
                        execute(spec, (v / 100f).toString())
                    }
                    return
                }
                EditorActionIds.ITALIC -> {
                    val cur = s.styleAtSelectionStart().italicSkew
                    val init = ((if (cur > 0f) cur else 0.28f) * 100f).toInt().coerceIn(5, 80)
                    showSliderCard(act, "斜体倾斜", 5, 80, init, { String.format("%.2f", it / 100f) }) { v ->
                        execute(spec, (v / 100f).toString())
                    }
                    return
                }
                EditorActionIds.ALPHA -> {
                    val init = s.styleAtSelectionStart().alpha.coerceIn(0, 255)
                    showSliderCard(act, "文字透明度", 0, 255, init, { "$it / 255" }) { v ->
                        execute(spec, v.toString())
                    }
                    return
                }
                EditorActionIds.QUOTE -> {
                    val cur = s.styleAtSelectionStart().quoteIndent
                    val init = (if (cur > 0f) cur else 16f).toInt().coerceIn(4, 200)
                    showSliderCard(act, "引用缩进", 4, 200, init, { "$it px" }) { v ->
                        execute(spec, v.toString())
                    }
                    return
                }
                EditorActionIds.PARA_GAP -> {
                    val cur = s.styleAtSelectionStart().paragraphGapPx.toInt().coerceIn(-60, 120)
                    showSliderCard(act, "段距额外像素", -60, 120, cur, { "$it px" }) { v ->
                        execute(spec, v.toString())
                    }
                    return
                }
                EditorActionIds.SIZE_DOWN -> {
                    showSliderCard(act, "缩小比例", 50, 99, 90, { String.format("×%.2f", it / 100f) }) { v ->
                        execute(spec, (v / 100f).toString())
                    }
                    return
                }
                EditorActionIds.SIZE_UP -> {
                    showSliderCard(act, "放大比例", 101, 200, 112, { String.format("×%.2f", it / 100f) }) { v ->
                        execute(spec, (v / 100f).toString())
                    }
                    return
                }
            }
        }
        if (act != null) {
            val box = EditorUiKit.box(act)
            box.addView(EditorUiKit.title(act, spec.label))
            if (!spec.paramHint.isNullOrBlank()) box.addView(EditorUiKit.hint(act, spec.paramHint ?: ""))
            val input = EditorUiKit.field(act, initial, spec.paramHint ?: "参数")
            box.addView(input, android.widget.LinearLayout.LayoutParams(
                android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                android.widget.LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = EditorUiKit.dp(act, 6f) })
            var popup: android.widget.PopupWindow? = null
            val row = android.widget.LinearLayout(act).apply {
                orientation = android.widget.LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.END
                setPadding(0, EditorUiKit.dp(act, 10f), 0, 0)
            }
            row.addView(EditorUiKit.chip(act, "取消") { popup?.dismiss() })
            row.addView(EditorUiKit.chip(act, "确定", selected = true) {
                val raw = input.text?.toString() ?: ""
                val normalized = normalizeArg(actionId, raw)
                if (normalized == null) {
                    android.widget.Toast.makeText(ctx, "参数格式不对", android.widget.Toast.LENGTH_SHORT).show()
                } else {
                    execute(spec, normalized)
                    popup?.dismiss()
                }
            }, android.widget.LinearLayout.LayoutParams(
                android.widget.LinearLayout.LayoutParams.WRAP_CONTENT,
                android.widget.LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = EditorUiKit.dp(act, 8f) })
            box.addView(row, android.widget.LinearLayout.LayoutParams(
                android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                android.widget.LinearLayout.LayoutParams.WRAP_CONTENT
            ))
            popup = EditorUiKit.showCard(act, panel, box, focusable = true)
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
            .show()
    }

    private fun showSliderCard(
        act: android.app.Activity,
        title: String,
        min: Int,
        max: Int,
        initial: Int,
        fmt: (Int) -> String,
        onApply: (Int) -> Unit
    ) {
        var chosen = initial
        val box = EditorUiKit.box(act)
        box.addView(EditorUiKit.title(act, title))
        box.addView(EditorUiKit.sliderRow(act, title, min, max, initial, fmt) { chosen = it })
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

    private fun showPaperCard(act: android.app.Activity, initialColor: Int, initialHeight: Int) {
        val s = getSession() ?: return
        val st = s.styleAtSelectionStart()
        var chosenColor = st.paperColor ?: initialColor
        var chosenHeight = st.paperHeightPct.coerceIn(10, 100)
        val spec = tools.firstOrNull { it.actionId == EditorActionIds.PAPER } ?: return
        val box = EditorUiKit.box(act)
        box.addView(EditorUiKit.title(act, "纸底"))
        box.addView(EditorUiKit.sliderRow(act, "纸底高度", 10, 100, chosenHeight, { "$it%" }) { chosenHeight = it })
        val colorLabel = EditorUiKit.chip(act, "纸底颜色：点击选择") {
            EditorUiKit.showColorPalette(act, "纸底颜色") { c ->
                chosenColor = if (c == 0) Settings.paperColor("note") else c
            }
        }
        box.addView(colorLabel, android.widget.LinearLayout.LayoutParams(
            android.widget.LinearLayout.LayoutParams.WRAP_CONTENT,
            android.widget.LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = EditorUiKit.dp(act, 6f) })
        var popup: android.widget.PopupWindow? = null
        val row = android.widget.LinearLayout(act).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.END
            setPadding(0, EditorUiKit.dp(act, 10f), 0, 0)
        }
        row.addView(EditorUiKit.chip(act, "清除") {
            applyActionById(EditorActionIds.CLEAR_PAPER, null)
            popup?.dismiss()
        })
        row.addView(EditorUiKit.chip(act, "取消") { popup?.dismiss() }, android.widget.LinearLayout.LayoutParams(
            android.widget.LinearLayout.LayoutParams.WRAP_CONTENT,
            android.widget.LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { marginStart = EditorUiKit.dp(act, 8f) })
        row.addView(EditorUiKit.chip(act, "应用", selected = true) {
            execute(spec, "$chosenColor,$chosenHeight")
            popup?.dismiss()
        }, android.widget.LinearLayout.LayoutParams(
            android.widget.LinearLayout.LayoutParams.WRAP_CONTENT,
            android.widget.LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { marginStart = EditorUiKit.dp(act, 8f) })
        box.addView(row)
        popup = EditorUiKit.showCard(act, panel, box)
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

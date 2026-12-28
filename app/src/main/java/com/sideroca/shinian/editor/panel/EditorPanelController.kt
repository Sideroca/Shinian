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
                val normalized = normalizeArg(spec.actionId ?: "", raw)
                if (normalized == null) {
                    Toast.makeText(ctx, "参数格式不对", Toast.LENGTH_SHORT).show()
                } else {
                    execute(spec, normalized)
                }
            }
            .setNegativeButton("取消", null)
            .show()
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

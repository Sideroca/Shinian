package com.sideroca.shinian.core.ui

data class UiPageIssue(
    val severity: String, // error / warning
    val path: String,
    val message: String
)

/** PageSpec 导入/应用前校验：未知节点、缺动作、重复 id、空标签页等，避免 AI 写出结构后静默丢内容。 */
object UiPageValidator {
    fun validate(page: UiPageSpec): List<UiPageIssue> {
        val out = ArrayList<UiPageIssue>()
        if (page.pageId.isBlank()) out.add(UiPageIssue("error", "pageId", "pageId 为空"))
        if (page.version <= 0) out.add(UiPageIssue("error", "version", "version 必须 >= 1"))
        page.enterMotion?.let { m ->
            if (m.durationMs < 0) out.add(UiPageIssue("error", "enterMotion.durationMs", "时长不能为负"))
            if (!UiEasing.isKnown(m.easing)) out.add(UiPageIssue("warning", "enterMotion.easing", "未知缓动：${m.easing}"))
        }
        page.transition?.let { t ->
            if (t.durationMs < 0) out.add(UiPageIssue("error", "transition.durationMs", "时长不能为负"))
            if (!UiEasing.isKnown(t.easing)) out.add(UiPageIssue("warning", "transition.easing", "未知缓动：${t.easing}"))
        }
        val ids = HashSet<String>()
        fun walk(n: UiNode, path: String) {
            if (n is UiNode.Unknown) {
                out.add(UiPageIssue("error", path, "未知节点类型：${n.type.ifBlank { "?" }}"))
                return
            }
            val id = when (n) {
                is UiNode.Column -> n.id; is UiNode.Row -> n.id; is UiNode.Grid -> n.id
                is UiNode.Card -> n.id; is UiNode.Section -> n.id; is UiNode.Tabs -> n.id
                is UiNode.Text -> n.id; is UiNode.ActionRef -> n.id; is UiNode.ControlRef -> n.id
                is UiNode.NativeSlot -> n.id; is UiNode.Repeat -> n.id; is UiNode.Divider -> n.id
                is UiNode.Slider -> n.id; is UiNode.Switch -> n.id; is UiNode.SearchField -> n.id
                is UiNode.InputField -> n.id; is UiNode.ChoiceList -> n.id
                is UiNode.Condition -> n.id; is UiNode.Stack -> n.id; is UiNode.Free -> n.id
                is UiNode.Styled -> n.id; is UiNode.Unknown -> n.id; is UiNode.Spacer -> ""
            }
            if (id.isNotBlank()) {
                if (!ids.add(id)) out.add(UiPageIssue("warning", path, "重复节点 id：$id"))
            }
            when (n) {
                is UiNode.ActionRef -> if (n.actionId.isBlank()) out.add(UiPageIssue("error", path, "ActionRef 缺少 actionId"))
                is UiNode.Slider -> if (n.actionId.isBlank()) out.add(UiPageIssue("warning", path, "Slider 缺少 actionId"))
                is UiNode.Switch -> if (n.actionId.isBlank()) out.add(UiPageIssue("warning", path, "Switch 缺少 actionId"))
                is UiNode.SearchField -> if (n.actionId.isBlank()) out.add(UiPageIssue("warning", path, "SearchField 缺少 actionId"))
                is UiNode.ControlRef -> if (n.controlId.isBlank()) out.add(UiPageIssue("error", path, "ControlRef 缺少 controlId"))
                is UiNode.NativeSlot -> if (n.slotId.isBlank()) out.add(UiPageIssue("error", path, "NativeSlot 缺少 slotId"))
                is UiNode.Tabs -> if (n.tabs.isEmpty()) out.add(UiPageIssue("warning", path, "Tabs 没有标签页"))
                else -> {}
            }
            when (n) {
                is UiNode.Column -> n.children.forEachIndexed { i, c -> walk(c, "$path.children[$i]") }
                is UiNode.Row -> n.children.forEachIndexed { i, c -> walk(c, "$path.children[$i]") }
                is UiNode.Grid -> n.children.forEachIndexed { i, c -> walk(c, "$path.children[$i]") }
                is UiNode.Card -> n.children.forEachIndexed { i, c -> walk(c, "$path.children[$i]") }
                is UiNode.Section -> {
                    if (n.title.isBlank()) out.add(UiPageIssue("warning", path, "Section 标题为空"))
                    n.children.forEachIndexed { i, c -> walk(c, "$path.children[$i]") }
                }
                is UiNode.Tabs -> n.tabs.forEachIndexed { ti, tab ->
                    if (tab.label.isBlank()) out.add(UiPageIssue("warning", "$path.tabs[$ti]", "标签页标题为空"))
                    tab.children.forEachIndexed { i, c -> walk(c, "$path.tabs[$ti].children[$i]") }
                }
                is UiNode.Repeat -> n.children.forEachIndexed { i, c -> walk(c, "$path.children[$i]") }
                is UiNode.Condition -> n.children.forEachIndexed { i, c -> walk(c, "$path.children[$i]") }
                is UiNode.Stack -> n.children.forEachIndexed { i, c -> walk(c, "$path.children[$i]") }
                is UiNode.Free -> n.children.forEachIndexed { i, c -> walk(c, "$path.children[$i]") }
                is UiNode.Styled -> n.children.forEachIndexed { i, c -> walk(c, "$path.children[$i]") }
                else -> {}
            }
        }
        walk(page.root, "root")
        return out
    }
}

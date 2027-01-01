package com.sideroca.shinian.core.ui

/** 从 PageSpec 页面树提取可登记控件（ActionRef/Slider/Switch/SearchField/ControlRef），供无 ctx 的静态目录使用。 */
object UiPageSpecCatalog {
    fun descriptors(page: String, spec: UiPageSpec): List<UiControlDescriptor> {
        val out = ArrayList<UiControlDescriptor>()
        val seen = HashSet<String>()
        fun add(id: String, label: String, actionId: String) {
            if (id.isBlank() || !seen.add(id)) return
            out.add(
                UiControlDescriptor(
                    controlId = id,
                    displayName = label,
                    page = page,
                    actionId = actionId,
                    kind = if (id.contains("surface")) UiControlKind.SURFACE else UiControlKind.CONTROL,
                    defaultHit = if (id.contains("surface")) UiHitRegion(UiHitKind.NONE) else UiHitRegion()
                )
            )
        }
        fun walk(n: UiNode?) {
            if (n == null) return
            when (n) {
                is UiNode.ActionRef -> add(n.controlId, n.label, n.actionId)
                is UiNode.Slider -> add(n.controlId, n.label, n.actionId)
                is UiNode.Switch -> add(n.controlId, n.label, n.actionId)
                is UiNode.SearchField -> add(n.controlId, n.controlId, n.actionId)
                is UiNode.InputField -> add(n.controlId, n.label, n.actionId)
                is UiNode.ChoiceList -> add(n.controlId, n.label, n.actionId)
                is UiNode.ControlRef -> add(n.controlId, n.label, "")
                is UiNode.Text -> add(n.controlId, n.text.take(28), "")
                is UiNode.Section -> {
                    add(n.controlId, n.title.take(28), "")
                    n.children.forEach { walk(it) }
                }
                is UiNode.Styled -> {
                    add(n.controlId, n.id, "")
                    n.children.forEach { walk(it) }
                }
                is UiNode.Column -> { add(n.controlId, n.id, ""); n.children.forEach { walk(it) } }
                is UiNode.Row -> { add(n.controlId, n.id, ""); n.children.forEach { walk(it) } }
                is UiNode.Grid -> { add(n.controlId, n.id, ""); n.children.forEach { walk(it) } }
                is UiNode.Card -> { add(n.controlId, n.title.ifBlank { n.id }, ""); n.children.forEach { walk(it) } }
                is UiNode.Tabs -> { add(n.controlId, n.id, ""); n.tabs.forEach { tab -> tab.children.forEach { walk(it) } } }
                is UiNode.Repeat -> { add(n.controlId, n.templateId.ifBlank { n.id }, ""); n.children.forEach { walk(it) } }
                is UiNode.Condition -> { add(n.controlId, n.actionId.ifBlank { n.id }, ""); n.children.forEach { walk(it) } }
                is UiNode.Stack -> { add(n.controlId, n.id, ""); n.children.forEach { walk(it) } }
                is UiNode.Free -> { add(n.controlId, n.id, ""); n.children.forEach { walk(it) } }
                else -> {}
            }
        }
        walk(spec.root)
        return out
    }
}

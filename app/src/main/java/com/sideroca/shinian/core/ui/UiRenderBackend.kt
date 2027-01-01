package com.sideroca.shinian.core.ui

/** 渲染后端拿到的宿主环境：动作表 + 可选的原生槽/已有控件提供器（宿主自己注入，核心不依赖 Android/Activity）。 */
data class UiRenderEnvironment(
    val actions: UiActionRegistry,
    val slotProvider: ((String, String) -> Any?)? = null,
    val controlProvider: ((String) -> Any?)? = null,
    /** Repeat 的数据绑定入口：宿主按 templateId 返回当前条数；返回 null 用节点里的固定 count。 */
    val repeatCountProvider: ((String) -> Int?)? = null
)

interface UiRenderBackend<T> {
    fun render(page: UiPageSpec, env: UiRenderEnvironment): T
}

/** 未来 3D/Renderer 的中间场景节点（纯数据，不含 Android View）。 */
data class UiSceneNode(
    val type: String,
    val id: String = "",
    val text: String = "",
    val actionId: String = "",
    val controlId: String = "",
    val children: List<UiSceneNode> = emptyList(),
    val attrs: Map<String, String> = emptyMap()
)

/**
 * 纯 JVM 场景映射桩：证明同一份 PageSpec 可以交给非 Android 后端。
 * 以后 3D 后端把 UiSceneNode 投到墙面/面板/3D 场景即可；这里先保留节点、动作、控件、槽语义。
 */
class UiSceneBackend : UiRenderBackend<UiSceneNode> {
    override fun render(page: UiPageSpec, env: UiRenderEnvironment): UiSceneNode = map(page.root)

    private fun map(n: UiNode): UiSceneNode = when (n) {
        is UiNode.Column -> UiSceneNode("Column", n.id, controlId = n.controlId, attrs = mapOf("spacingDp" to n.spacingDp.toString(), "paddingDp" to n.paddingDp.toString(), "hidden" to n.hidden.toString()), children = n.children.map(::map))
        is UiNode.Row -> UiSceneNode("Row", n.id, controlId = n.controlId, attrs = mapOf("spacingDp" to n.spacingDp.toString(), "hidden" to n.hidden.toString()), children = n.children.map(::map))
        is UiNode.Grid -> UiSceneNode("Grid", n.id, controlId = n.controlId, attrs = mapOf("columns" to n.columns.toString(), "hidden" to n.hidden.toString()), children = n.children.map(::map))
        is UiNode.Card -> UiSceneNode("Card", n.id, text = n.title, controlId = n.controlId, attrs = mapOf("hidden" to n.hidden.toString()), children = n.children.map(::map))
        is UiNode.Section -> UiSceneNode("Section", n.id, text = n.title, attrs = mapOf("collapsible" to n.collapsible.toString(), "defaultOpen" to n.defaultOpen.toString()), children = n.children.map(::map))
        is UiNode.Tabs -> UiSceneNode("Tabs", n.id, controlId = n.controlId, attrs = mapOf("hidden" to n.hidden.toString()), children = n.tabs.map { UiSceneNode("Tab", it.id, text = it.label, children = it.children.map(::map)) })
        is UiNode.Text -> UiSceneNode("Text", n.id, text = n.text, controlId = n.controlId, attrs = mapOf("style" to n.style))
        is UiNode.ActionRef -> UiSceneNode("ActionRef", n.id, text = n.label, actionId = n.actionId, controlId = n.controlId, attrs = mapOf("desc" to n.desc, "style" to n.style))
        is UiNode.ControlRef -> UiSceneNode("ControlRef", n.id, text = n.label, controlId = n.controlId)
        is UiNode.NativeSlot -> UiSceneNode("NativeSlot", n.id, attrs = mapOf("slotId" to n.slotId, "kind" to n.kind))
        is UiNode.Repeat -> UiSceneNode("Repeat", n.id, controlId = n.controlId, attrs = mapOf("templateId" to n.templateId, "count" to n.count.toString(), "hidden" to n.hidden.toString()), children = n.children.map(::map))
        is UiNode.Slider -> UiSceneNode("Slider", n.id, text = n.label, actionId = n.actionId, controlId = n.controlId, attrs = mapOf("min" to n.min.toString(), "max" to n.max.toString(), "value" to n.value.toString(), "unit" to n.unit))
        is UiNode.Switch -> UiSceneNode("Switch", n.id, text = n.label, actionId = n.actionId, controlId = n.controlId, attrs = mapOf("checked" to n.checked.toString()))
        is UiNode.SearchField -> UiSceneNode("SearchField", n.id, text = n.hint, actionId = n.actionId, controlId = n.controlId)
        is UiNode.InputField -> UiSceneNode("InputField", n.id, text = n.label, actionId = n.actionId, controlId = n.controlId, attrs = mapOf("value" to n.value, "hint" to n.hint, "singleLine" to n.singleLine.toString()))
        is UiNode.ChoiceList -> UiSceneNode("ChoiceList", n.id, text = n.label, actionId = n.actionId, controlId = n.controlId, attrs = mapOf("selectedIndex" to n.selectedIndex.toString(), "items" to n.items.joinToString("|")))
        is UiNode.Condition -> UiSceneNode("Condition", n.id, actionId = n.actionId, controlId = n.controlId, attrs = mapOf("whenSelected" to n.whenSelected.toString(), "hidden" to n.hidden.toString()), children = n.children.map(::map))
        is UiNode.Stack -> UiSceneNode("Stack", n.id, controlId = n.controlId, attrs = mapOf("hidden" to n.hidden.toString()), children = n.children.map(::map))
        is UiNode.Free -> UiSceneNode("Free", n.id, controlId = n.controlId, attrs = mapOf("hidden" to n.hidden.toString()), children = n.children.map(::map))
        is UiNode.Styled -> {
            val attrs = HashMap<String, String>()
            n.shapeStyle?.toJson()?.let { o ->
                for (k in o.keys()) attrs[k] = o.optString(k, "")
            }
            n.weight?.let { attrs["weight"] = it.toString() }
            n.widthDp?.let { attrs["widthDp"] = it.toString() }
            n.heightDp?.let { attrs["heightDp"] = it.toString() }
            n.xDp?.let { attrs["xDp"] = it.toString() }
            n.yDp?.let { attrs["yDp"] = it.toString() }
            n.anchorX?.let { attrs["anchorX"] = it.toString() }
            n.anchorY?.let { attrs["anchorY"] = it.toString() }
            if (n.videoPath.isNotBlank()) attrs["videoPath"] = n.videoPath
            n.spriteSheet?.let { attrs["spriteSheet"] = it.image }
            n.lottie?.let { attrs["lottie"] = it.path }
            UiSceneNode("Styled", n.id, controlId = n.controlId, children = n.children.map(::map), attrs = attrs)
        }
        is UiNode.Spacer -> UiSceneNode("Spacer", attrs = mapOf("heightDp" to n.heightDp.toString()))
        is UiNode.Divider -> UiSceneNode("Divider", n.id)
        is UiNode.Unknown -> UiSceneNode("Unknown", n.id, attrs = mapOf("type" to n.type))
    }
}

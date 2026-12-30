package com.sideroca.shinian.core.ui

/**
 * PageSpec 结构迁移/兼容的纯 JVM 规则：
 * - 旧 UiPack.pages 里保存的 NativeSlot 黑盒在加载时可原地替换成新的 PageSpec 节点，
 *   其余节点、顺序、id、Tab 结构全部保留；
 * - 不修改磁盘上的原始 JSON（由宿主决定是否保存回写），旧包仍可回退。
 */
object UiPageSpecMigrations {

    fun hasNativeSlot(spec: UiPageSpec, slotId: String): Boolean =
        findNativeSlot(spec.root, slotId) != null

    fun findNativeSlot(root: UiNode, slotId: String): UiNode.NativeSlot? = when (root) {
        is UiNode.NativeSlot -> if (root.slotId == slotId) root else null
        else -> childrenOf(root).firstNotNullOfOrNull { findNativeSlot(it, slotId) }
    }

    /** 把 root 树里所有 slotId 匹配的 NativeSlot 替换成 replacement；其它节点原样复制保留。 */
    fun replaceNativeSlot(root: UiNode, slotId: String, replacement: UiNode): UiNode =
        replaceNativeSlot(root, mapOf(slotId to replacement))

    /** 一次替换多个 slotId（例如设置页旧 NativeSlot 集体迁移）。 */
    fun replaceNativeSlot(root: UiNode, replacements: Map<String, UiNode>): UiNode {
        if (replacements.isEmpty()) return root
        return when (root) {
            is UiNode.NativeSlot -> replacements[root.slotId] ?: root
            is UiNode.Column -> root.copy(children = root.children.map { replaceNativeSlot(it, replacements) })
            is UiNode.Row -> root.copy(children = root.children.map { replaceNativeSlot(it, replacements) })
            is UiNode.Grid -> root.copy(children = root.children.map { replaceNativeSlot(it, replacements) })
            is UiNode.Card -> root.copy(children = root.children.map { replaceNativeSlot(it, replacements) })
            is UiNode.Section -> root.copy(children = root.children.map { replaceNativeSlot(it, replacements) })
            is UiNode.Stack -> root.copy(children = root.children.map { replaceNativeSlot(it, replacements) })
            is UiNode.Free -> root.copy(children = root.children.map { replaceNativeSlot(it, replacements) })
            is UiNode.Styled -> root.copy(children = root.children.map { replaceNativeSlot(it, replacements) })
            is UiNode.Condition -> root.copy(children = root.children.map { replaceNativeSlot(it, replacements) })
            is UiNode.Repeat -> root.copy(children = root.children.map { replaceNativeSlot(it, replacements) })
            is UiNode.Tabs -> root.copy(tabs = root.tabs.map { tab ->
                tab.copy(children = tab.children.map { replaceNativeSlot(it, replacements) })
            })
            else -> root
        }
    }

    fun replaceNativeSlot(spec: UiPageSpec, slotId: String, replacement: UiNode): UiPageSpec =
        spec.copy(root = replaceNativeSlot(spec.root, slotId, replacement))

    fun replaceNativeSlot(spec: UiPageSpec, replacements: Map<String, UiNode>): UiPageSpec =
        if (replacements.isEmpty()) spec else spec.copy(root = replaceNativeSlot(spec.root, replacements))

    fun childrenOf(node: UiNode): List<UiNode> = when (node) {
        is UiNode.Column -> node.children
        is UiNode.Row -> node.children
        is UiNode.Grid -> node.children
        is UiNode.Card -> node.children
        is UiNode.Section -> node.children
        is UiNode.Stack -> node.children
        is UiNode.Free -> node.children
        is UiNode.Styled -> node.children
        is UiNode.Condition -> node.children
        is UiNode.Repeat -> node.children
        is UiNode.Tabs -> node.tabs.flatMap { it.children }
        else -> emptyList()
    }
}

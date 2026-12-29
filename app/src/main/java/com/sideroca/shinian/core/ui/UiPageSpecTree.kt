package com.sideroca.shinian.core.ui

/**
 * PageSpec 树操作纯函数：供结构编辑器做深层节点定位/重排/删除/替换，不依赖 Android。
 * path 是相对根节点 children 的下标序列；root 本身用空 path。
 */
object UiPageSpecTree {
    fun children(node: UiNode): List<UiNode>? = when (node) {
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
        else -> null
    }

    fun withChildren(node: UiNode, children: List<UiNode>): UiNode? = when (node) {
        is UiNode.Column -> node.copy(children = children)
        is UiNode.Row -> node.copy(children = children)
        is UiNode.Grid -> node.copy(children = children)
        is UiNode.Card -> node.copy(children = children)
        is UiNode.Section -> node.copy(children = children)
        is UiNode.Stack -> node.copy(children = children)
        is UiNode.Free -> node.copy(children = children)
        is UiNode.Styled -> node.copy(children = children)
        is UiNode.Condition -> node.copy(children = children)
        is UiNode.Repeat -> node.copy(children = children)
        else -> null
    }

    fun nodeAt(root: UiNode, path: List<Int>): UiNode? {
        var cur = root
        for (i in path) {
            val list = children(cur) ?: return null
            cur = list.getOrNull(i) ?: return null
        }
        return cur
    }

    /** 替换 path 对应节点（空 path 替换 root）；路径非法返回 null。 */
    fun updateAt(root: UiNode, path: List<Int>, transform: (UiNode) -> UiNode): UiNode? {
        if (path.isEmpty()) return transform(root)
        val head = path.first()
        val list = children(root) ?: return null
        if (head !in list.indices) return null
        val replaced = updateAt(list[head], path.drop(1), transform) ?: return null
        val next = list.toMutableList()
        next[head] = replaced
        return withChildren(root, next)
    }

    fun moveChild(root: UiNode, parentPath: List<Int>, index: Int, delta: Int): UiNode? {
        val parent = nodeAt(root, parentPath) ?: return null
        val list = children(parent)?.toMutableList() ?: return null
        val to = index + delta
        if (index !in list.indices || to !in list.indices) return null
        val tmp = list[index]
        list[index] = list[to]
        list[to] = tmp
        return updateAt(root, parentPath) { p -> withChildren(p, list) ?: p }
    }

    fun removeChild(root: UiNode, parentPath: List<Int>, index: Int): UiNode? {
        val parent = nodeAt(root, parentPath) ?: return null
        val list = children(parent)?.toMutableList() ?: return null
        if (index !in list.indices) return null
        list.removeAt(index)
        return updateAt(root, parentPath) { p -> withChildren(p, list) ?: p }
    }

    fun insertChild(root: UiNode, parentPath: List<Int>, index: Int, child: UiNode): UiNode? {
        val parent = nodeAt(root, parentPath) ?: return null
        val list = children(parent)?.toMutableList() ?: return null
        if (index !in 0..list.size) return null
        list.add(index, child)
        return updateAt(root, parentPath) { p -> withChildren(p, list) ?: p }
    }

    // ───────── Tabs 标签页深层操作（tabChildren 当作虚拟 Column children 复用上面的纯函数） ─────────

    fun tabChildren(tabs: UiNode.Tabs, tabIndex: Int): List<UiNode>? =
        tabs.tabs.getOrNull(tabIndex)?.children

    fun withTabChildren(tabs: UiNode.Tabs, tabIndex: Int, newChildren: List<UiNode>): UiNode.Tabs? {
        if (tabIndex !in tabs.tabs.indices) return null
        val next = tabs.tabs.toMutableList()
        next[tabIndex] = next[tabIndex].copy(children = newChildren)
        return tabs.copy(tabs = next)
    }

    /** 取某个标签页内 path 指向的节点；path[0] 是该标签页 children 的下标。 */
    fun nodeAtTab(tabs: UiNode.Tabs, tabIndex: Int, tabChildPath: List<Int>): UiNode? {
        val list = tabChildren(tabs, tabIndex) ?: return null
        if (tabChildPath.isEmpty()) return null
        return nodeAt(UiNode.Column(children = list), tabChildPath)
    }

    fun updateTabNode(
        tabs: UiNode.Tabs,
        tabIndex: Int,
        tabChildPath: List<Int>,
        transform: (UiNode) -> UiNode
    ): UiNode.Tabs? {
        val list = tabChildren(tabs, tabIndex) ?: return null
        if (tabChildPath.isEmpty()) return null
        val nextRoot = updateAt(UiNode.Column(children = list), tabChildPath, transform) ?: return null
        val nextChildren = (nextRoot as? UiNode.Column)?.children ?: return null
        return withTabChildren(tabs, tabIndex, nextChildren)
    }

    /** 在某个标签页内重排同级节点：tabParentPath 是标签页 children 内的父路径（空=标签页顶层）。 */
    fun moveTabChild(
        tabs: UiNode.Tabs,
        tabIndex: Int,
        tabParentPath: List<Int>,
        index: Int,
        delta: Int
    ): UiNode.Tabs? {
        val list = tabChildren(tabs, tabIndex) ?: return null
        val nextRoot = moveChild(UiNode.Column(children = list), tabParentPath, index, delta) ?: return null
        val nextChildren = (nextRoot as? UiNode.Column)?.children ?: return null
        return withTabChildren(tabs, tabIndex, nextChildren)
    }

    fun removeTabChild(
        tabs: UiNode.Tabs,
        tabIndex: Int,
        tabParentPath: List<Int>,
        index: Int
    ): UiNode.Tabs? {
        val list = tabChildren(tabs, tabIndex) ?: return null
        val nextRoot = removeChild(UiNode.Column(children = list), tabParentPath, index) ?: return null
        val nextChildren = (nextRoot as? UiNode.Column)?.children ?: return null
        return withTabChildren(tabs, tabIndex, nextChildren)
    }

    fun insertTabChild(
        tabs: UiNode.Tabs,
        tabIndex: Int,
        tabParentPath: List<Int>,
        index: Int,
        child: UiNode
    ): UiNode.Tabs? {
        val list = tabChildren(tabs, tabIndex) ?: return null
        val nextRoot = insertChild(UiNode.Column(children = list), tabParentPath, index, child) ?: return null
        val nextChildren = (nextRoot as? UiNode.Column)?.children ?: return null
        return withTabChildren(tabs, tabIndex, nextChildren)
    }

    // ───────── Tabs 标签页本身：改名/新增/删除/排序（删除后至少保留 1 个标签页） ─────────

    fun renameTab(tabs: UiNode.Tabs, tabIndex: Int, newLabel: String): UiNode.Tabs? {
        if (tabIndex !in tabs.tabs.indices) return null
        val next = tabs.tabs.toMutableList()
        next[tabIndex] = next[tabIndex].copy(label = newLabel)
        return tabs.copy(tabs = next)
    }

    fun addTab(tabs: UiNode.Tabs, tab: UiTabSpec, index: Int = tabs.tabs.size): UiNode.Tabs? {
        if (index !in 0..tabs.tabs.size) return null
        val next = tabs.tabs.toMutableList()
        next.add(index, tab)
        return tabs.copy(tabs = next)
    }

    /** 删除标签页；至少保留 1 个标签页，最后一个不允许删除（返回 null）。 */
    fun deleteTab(tabs: UiNode.Tabs, tabIndex: Int): UiNode.Tabs? {
        if (tabs.tabs.size <= 1) return null
        if (tabIndex !in tabs.tabs.indices) return null
        val next = tabs.tabs.toMutableList()
        next.removeAt(tabIndex)
        return tabs.copy(tabs = next)
    }

    fun moveTab(tabs: UiNode.Tabs, tabIndex: Int, delta: Int): UiNode.Tabs? {
        val to = tabIndex + delta
        if (tabIndex !in tabs.tabs.indices || to !in tabs.tabs.indices) return null
        val next = tabs.tabs.toMutableList()
        val tmp = next[tabIndex]
        next[tabIndex] = next[to]
        next[to] = tmp
        return tabs.copy(tabs = next)
    }
}

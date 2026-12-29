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
}

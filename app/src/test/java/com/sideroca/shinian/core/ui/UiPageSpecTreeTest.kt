package com.sideroca.shinian.core.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class UiPageSpecTreeTest {
    private fun sample(): UiNode.Column = UiNode.Column(
        id = "root",
        children = listOf(
            UiNode.Section(
                id = "sec", title = "S", children = listOf(
                    UiNode.Text(id = "t1", text = "一"),
                    UiNode.Text(id = "t2", text = "二")
                )
            ),
            UiNode.Text(id = "t3", text = "三")
        )
    )

    @Test
    fun nodeAtAndUpdateDeepNode() {
        val root = sample()
        val deep = UiPageSpecTree.nodeAt(root, listOf(0, 1))
        assertEquals("t2", (deep as UiNode.Text).id)
        val next = UiPageSpecTree.updateAt(root, listOf(0, 1)) { (it as UiNode.Text).copy(text = "改") }!!
        val changed = UiPageSpecTree.nodeAt(next, listOf(0, 1)) as UiNode.Text
        assertEquals("改", changed.text)
        assertEquals("t1", (UiPageSpecTree.nodeAt(next, listOf(0, 0)) as UiNode.Text).id)
    }

    @Test
    fun moveRemoveInsertChildren() {
        val root = sample()
        val moved = UiPageSpecTree.moveChild(root, listOf(0), 0, 1)!!
        assertEquals("t2", (UiPageSpecTree.nodeAt(moved, listOf(0, 0)) as UiNode.Text).id)
        val removed = UiPageSpecTree.removeChild(moved, listOf(0), 0)!!
        val sec = UiPageSpecTree.nodeAt(removed, listOf(0)) as UiNode.Section
        assertEquals(1, sec.children.size)
        val inserted = UiPageSpecTree.insertChild(removed, listOf(0), 0, UiNode.Text(id = "t0", text = "零"))!!
        assertEquals("t0", (UiPageSpecTree.nodeAt(inserted, listOf(0, 0)) as UiNode.Text).id)
    }

    @Test
    fun invalidPathReturnsNull() {
        val root = sample()
        assertNull(UiPageSpecTree.nodeAt(root, listOf(9)))
        assertNull(UiPageSpecTree.updateAt(root, listOf(0, 99)) { it })
        assertNull(UiPageSpecTree.moveChild(root, listOf(0), 1, 1))
        assertNotNull(UiPageSpecTree.nodeAt(root, listOf(1)))
    }

    private fun sampleTabs(): UiNode.Tabs = UiNode.Tabs(
        id = "tabs",
        tabs = listOf(
            UiTabSpec(id = "a", label = "A", children = listOf(
                UiNode.Text(id = "t1", text = "一"),
                UiNode.Column(id = "col", children = listOf(
                    UiNode.Text(id = "t2", text = "二"),
                    UiNode.Text(id = "t3", text = "三")
                ))
            )),
            UiTabSpec(id = "b", label = "B", children = listOf(
                UiNode.Text(id = "t4", text = "四")
            ))
        )
    )

    @Test
    fun tabsDeepNodeAccessUpdateMoveRemove() {
        val tabs = sampleTabs()
        assertEquals("t3", (UiPageSpecTree.nodeAtTab(tabs, 0, listOf(1, 1)) as UiNode.Text).id)
        assertNull(UiPageSpecTree.nodeAtTab(tabs, 0, emptyList()))
        assertNull(UiPageSpecTree.nodeAtTab(tabs, 9, listOf(0)))
        assertNull(UiPageSpecTree.nodeAtTab(tabs, 0, listOf(9)))

        val updated = UiPageSpecTree.updateTabNode(tabs, 0, listOf(1, 0)) {
            (it as UiNode.Text).copy(text = "改二")
        }!!
        assertEquals("改二", (UiPageSpecTree.nodeAtTab(updated, 0, listOf(1, 0)) as UiNode.Text).text)
        // 其它标签页不受影响
        assertEquals("t4", (UiPageSpecTree.nodeAtTab(updated, 1, listOf(0)) as UiNode.Text).id)

        // 标签页内二级节点重排（Column 下 t2,t3 -> t3,t2）
        val movedDeep = UiPageSpecTree.moveTabChild(tabs, 0, listOf(1), 0, 1)!!
        assertEquals("t3", (UiPageSpecTree.nodeAtTab(movedDeep, 0, listOf(1, 0)) as UiNode.Text).id)
        assertEquals("t2", (UiPageSpecTree.nodeAtTab(movedDeep, 0, listOf(1, 1)) as UiNode.Text).id)

        // 标签页顶层重排与删除
        val movedTop = UiPageSpecTree.moveTabChild(tabs, 0, emptyList(), 0, 1)!!
        assertEquals("col", (UiPageSpecTree.nodeAt(movedTop.tabs[0].children[0], emptyList()) as UiNode.Column).id)
        val removed = UiPageSpecTree.removeTabChild(tabs, 0, emptyList(), 0)!!
        assertEquals(1, removed.tabs[0].children.size)
        assertEquals("b", removed.tabs[1].id)

        val inserted = UiPageSpecTree.insertTabChild(tabs, 0, listOf(1), 0, UiNode.Text(id = "t0", text = "零"))!!
        assertEquals("t0", (UiPageSpecTree.nodeAtTab(inserted, 0, listOf(1, 0)) as UiNode.Text).id)
        assertNull(UiPageSpecTree.moveTabChild(tabs, 0, emptyList(), 1, 1))
        assertNull(UiPageSpecTree.removeTabChild(tabs, 0, emptyList(), 9))
    }

    @Test
    fun tabsRenameAddMoveDeleteKeepAtLeastOne() {
        val tabs = sampleTabs()
        val renamed = UiPageSpecTree.renameTab(tabs, 0, "改名A")!!
        assertEquals("改名A", renamed.tabs[0].label)
        assertEquals("B", renamed.tabs[1].label)
        assertNull(UiPageSpecTree.renameTab(tabs, 9, "x"))

        val moved = UiPageSpecTree.moveTab(tabs, 0, 1)!!
        assertEquals(listOf("b", "a"), moved.tabs.map { it.id })
        assertNull(UiPageSpecTree.moveTab(tabs, 0, -1))
        assertNull(UiPageSpecTree.moveTab(tabs, 1, 1))

        val added = UiPageSpecTree.addTab(tabs, UiTabSpec(id = "c", label = "C"))!!
        assertEquals(listOf("a", "b", "c"), added.tabs.map { it.id })
        val inserted = UiPageSpecTree.addTab(tabs, UiTabSpec(id = "c", label = "C"), 0)!!
        assertEquals(listOf("c", "a", "b"), inserted.tabs.map { it.id })
        assertNull(UiPageSpecTree.addTab(tabs, UiTabSpec(id = "c", label = "C"), 9))

        val deleted = UiPageSpecTree.deleteTab(tabs, 0)!!
        assertEquals(listOf("b"), deleted.tabs.map { it.id })
        val single = UiNode.Tabs(id = "t", tabs = listOf(UiTabSpec(id = "only", label = "唯一")))
        assertNull(UiPageSpecTree.deleteTab(single, 0))
        assertNull(UiPageSpecTree.deleteTab(tabs, 9))
    }
}

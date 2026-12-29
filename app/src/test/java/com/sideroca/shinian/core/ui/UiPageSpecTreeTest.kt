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

    private fun nestedRoot(): UiNode.Column = UiNode.Column(
        id = "root",
        children = listOf(
            UiNode.Text(id = "top", text = "top"),
            UiNode.Column(
                id = "outerCol",
                children = listOf(
                    UiNode.Text(id = "oc0", text = "oc0"),
                    UiNode.Tabs(
                        id = "outerTabs",
                        tabs = listOf(
                            UiTabSpec(
                                id = "a", label = "A",
                                children = listOf(
                                    UiNode.Text(id = "a0", text = "a0"),
                                    UiNode.Column(
                                        id = "aCol",
                                        children = listOf(
                                            UiNode.Text(id = "a1", text = "a1"),
                                            UiNode.Tabs(
                                                id = "innerTabs",
                                                tabs = listOf(
                                                    UiTabSpec(id = "x", label = "X", children = listOf(UiNode.Text(id = "x0", text = "x0"))),
                                                    UiTabSpec(id = "y", label = "Y", children = listOf(UiNode.Text(id = "y0", text = "y0")))
                                                )
                                            )
                                        )
                                    )
                                )
                            ),
                            UiTabSpec(id = "b", label = "B", children = listOf(UiNode.Text(id = "b0", text = "b0")))
                        )
                    )
                )
            )
        )
    )

    @Test
    fun nestedTabsPathsDeepEditAndTabOperations() {
        val root = nestedRoot()
        val outerTabs = listOf(1, 1)
        val innerTabs = listOf(1, 1, -1, 1, 1)
        val y0 = innerTabs + listOf(-2, 0)

        assertEquals("y0", (UiPageSpecTree.nodeAtPath(root, y0) as UiNode.Text).id)
        assertEquals("x0", (UiPageSpecTree.nodeAtPath(root, innerTabs + listOf(-1, 0)) as UiNode.Text).id)

        val updated = UiPageSpecTree.updateAtPath(root, y0) { (it as UiNode.Text).copy(text = "改y0") }!!
        assertEquals("改y0", (UiPageSpecTree.nodeAtPath(updated, y0) as UiNode.Text).text)
        assertEquals("x0", (UiPageSpecTree.nodeAtPath(updated, innerTabs + listOf(-1, 0)) as UiNode.Text).id)

        // 外层标签页 A 内顶层节点重排：a0 与 aCol 交换
        val a0 = listOf(1, 1, -1, 0)
        val aCol = listOf(1, 1, -1, 1)
        val moved = UiPageSpecTree.moveAtPath(root, a0, 1)!!
        assertEquals("aCol", (UiPageSpecTree.nodeAtPath(moved, a0) as UiNode.Column).id)
        assertEquals("a0", (UiPageSpecTree.nodeAtPath(moved, aCol) as UiNode.Text).id)
        assertNull(UiPageSpecTree.moveAtPath(root, a0, -1))

        // 删除与在标签页 children 中插入
        val removed = UiPageSpecTree.removeAtPath(root, a0)!!
        assertEquals(1, UiPageSpecTree.childrenAt(removed, listOf(1, 1, -1))!!.size)
        val inserted = UiPageSpecTree.insertAtPath(root, listOf(1, 1, -1), 0, UiNode.Text(id = "new0", text = "新"))!!
        assertEquals("new0", (UiPageSpecTree.nodeAtPath(inserted, listOf(1, 1, -1, 0)) as UiNode.Text).id)
        assertEquals("new0", (UiPageSpecTree.childrenAt(inserted, listOf(1, 1, -1))!!.first() as UiNode.Text).id)

        // 内层 Tabs 标签页改名/新增/移动/删除（至少保留 1 个）
        val renamed = UiPageSpecTree.renameTabAt(root, innerTabs, 1, "Y2")!!
        assertEquals("Y2", (UiPageSpecTree.nodeAtPath(renamed, innerTabs) as UiNode.Tabs).tabs[1].label)
        val added = UiPageSpecTree.addTabAt(root, innerTabs, UiTabSpec(id = "z", label = "Z"))!!
        assertEquals(listOf("x", "y", "z"), (UiPageSpecTree.nodeAtPath(added, innerTabs) as UiNode.Tabs).tabs.map { it.id })
        val tabMoved = UiPageSpecTree.moveTabAt(added, innerTabs, 1, -1)!!
        assertEquals(listOf("y", "x", "z"), (UiPageSpecTree.nodeAtPath(tabMoved, innerTabs) as UiNode.Tabs).tabs.map { it.id })
        val tabDeleted = UiPageSpecTree.deleteTabAt(root, innerTabs, 0)!!
        assertEquals(listOf("y"), (UiPageSpecTree.nodeAtPath(tabDeleted, innerTabs) as UiNode.Tabs).tabs.map { it.id })
        assertNull(UiPageSpecTree.deleteTabAt(tabDeleted, innerTabs, 0)) // 至少保留 1 个
        val rootTabDeleted = UiPageSpecTree.deleteTabAt(root, outerTabs, 0)!!
        assertEquals("b", (UiPageSpecTree.nodeAtPath(rootTabDeleted, outerTabs) as UiNode.Tabs).tabs.single().id)

        // 非法路径：非 Tabs 后接负段 / 越界 / 非节点段
        assertNull(UiPageSpecTree.nodeAtPath(root, listOf(0, -1)))
        assertNull(UiPageSpecTree.updateAtPath(root, listOf(0, -1), { it }))
        assertNull(UiPageSpecTree.nodeAtPath(root, listOf(99)))
        assertNull(UiPageSpecTree.removeAtPath(root, listOf(1, 1, -1)))
        assertNull(UiPageSpecTree.renameTabAt(root, listOf(0), 0, "no"))
    }
}

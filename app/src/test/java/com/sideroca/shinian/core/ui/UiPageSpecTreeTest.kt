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
}

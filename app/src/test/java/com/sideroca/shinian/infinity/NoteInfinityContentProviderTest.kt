package com.sideroca.shinian.infinity

import com.sideroca.shinian.Note
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NoteInfinityContentProviderTest {
    private val notes = listOf(
        Note(id = 1, title = "第一课", content = "x", updatedAt = 111L),
        Note(id = 2, title = "", content = "y", updatedAt = 222L),
        Note(id = 3, title = "空", content = "z", updatedAt = 333L)
    )

    private fun provider() = NoteInfinityContentProvider(notes, bodyText = { "正文-${it.id}" })

    @Test
    fun stableKeyAndSlotIndex() {
        val p = provider()
        assertEquals("infinity:0", p.contentKeyFor(0))
        assertEquals("infinity:1", p.contentKeyFor(1))
        assertEquals(0, p.slotIndexOf("infinity:0"))
        assertEquals(2, p.slotIndexOf("infinity:2"))
        assertNull(p.slotIndexOf("infinity:x"))
        assertNull(p.slotIndexOf("other:0"))
    }

    @Test
    fun textAndTextureSpecPerSlot() {
        val p = provider()
        assertEquals("第一课", p.titleFor("infinity:0"))
        assertEquals("正文-1", p.bodyFor("infinity:0"))
        val spec0 = p.textureSpecFor("infinity:0")
        assertNotNull(spec0)
        assertTrue(spec0!!.text.contains("第一课"))
        assertTrue(spec0.text.contains("正文-1"))
        assertEquals("infinity:0", spec0.blockId)

        // 标题为空 → 只给正文
        val spec1 = p.textureSpecFor("infinity:1")
        assertNotNull(spec1)
        assertEquals("正文-2", spec1!!.text)

        // 越界/缺数据 → null（回退占位）
        assertNull(p.textureSpecFor("infinity:99"))
        assertNull(p.textureSpecFor("infinity:abc"))
    }

    @Test
    fun updateNotesReplacesSnapshot() {
        val p = provider()
        p.updateNotes(listOf(Note(id = 9, title = "新笔记", content = "n")))
        assertEquals("新笔记", p.titleFor("infinity:0"))
        assertNull(p.textureSpecFor("infinity:1"))
        val r = p.specResolver()
        assertNotNull(r("infinity:0"))
        assertNull(r("infinity:1"))
    }
}

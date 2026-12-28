package com.sideroca.shinian.core.edit

import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.TextBlock
import org.junit.Assert.assertEquals
import org.junit.Test

class WordSelectionTest {
    private fun block(s: String) = TextBlock(BlockId("t"), s)

    @Test
    fun selectsLatinWordAndSingleCjkCharacter() {
        assertEquals(0 to 5, WordSelection.rangeAt(block("hello world"), 2))
        assertEquals(6 to 11, WordSelection.rangeAt(block("hello world"), 8))
        assertEquals(1 to 2, WordSelection.rangeAt(block("你好世界"), 1))
        assertEquals(1 to 2, WordSelection.rangeAt(block("a b"), 1))
        assertEquals(0 to 0, WordSelection.rangeAt(block(""), 0))
    }
}

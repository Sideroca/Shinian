package com.sideroca.shinian.ui

import com.sideroca.shinian.core.ui.UiNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UiPageLayoutMathTest {

    private val density = 2f
    private val plain = UiNode.Text(id = "t", text = "x")

    @Test
    fun columnAndRowLayoutRules() {
        val col0 = UiPageLayoutMath.columnChild(plain, 0, spacingPx = 12, density = density)
        assertEquals(UiPageLayoutMath.MATCH_PARENT, col0.width)
        assertEquals(UiPageLayoutMath.WRAP_CONTENT, col0.height)
        assertEquals(0f, col0.weight, 1e-6f)
        assertEquals(0, col0.marginTop)

        val col1 = UiPageLayoutMath.columnChild(plain, 1, spacingPx = 12, density = density)
        assertEquals(12, col1.marginTop)

        val styled = UiNode.Styled(widthDp = 20f, heightDp = 30f, weight = 1.5f)
        val colStyled = UiPageLayoutMath.columnChild(styled, 1, spacingPx = 12, density = density)
        assertEquals(40, colStyled.width)
        assertEquals(0, colStyled.height) // weight 时 height=0
        assertEquals(1.5f, colStyled.weight, 1e-6f)
        assertEquals(12, colStyled.marginTop)

        val row0 = UiPageLayoutMath.rowChild(plain, 0, spacingPx = 8, density = density)
        assertEquals(0, row0.width)
        assertEquals(UiPageLayoutMath.WRAP_CONTENT, row0.height)
        assertEquals(1f, row0.weight, 1e-6f)
        assertEquals(0, row0.marginStart)
        assertEquals(8, UiPageLayoutMath.rowChild(plain, 1, spacingPx = 8, density = density).marginStart)

        val fixed = UiPageLayoutMath.rowChild(UiNode.Styled(widthDp = 25f, heightDp = 10f), 1, 8, density)
        assertEquals(50, fixed.width)
        assertEquals(20, fixed.height)
        assertEquals(0f, fixed.weight, 1e-6f) // 固定宽时取消默认 weight=1
        assertEquals(8, fixed.marginStart)

        val weighted = UiPageLayoutMath.rowChild(UiNode.Styled(widthDp = 25f, weight = 2f), 0, 8, density)
        assertEquals(0, weighted.width)
        assertEquals(2f, weighted.weight, 1e-6f)
    }

    @Test
    fun gridLayoutRules() {
        assertEquals(1, UiPageLayoutMath.gridColumns(0))
        assertEquals(3, UiPageLayoutMath.gridColumns(3))

        val g0 = UiPageLayoutMath.gridChild(plain, 0, columns = 2, spacingPx = 8, density = density)
        assertEquals(0, g0.marginStart)
        assertEquals(1f, g0.weight, 1e-6f)
        val g1 = UiPageLayoutMath.gridChild(plain, 1, columns = 2, spacingPx = 8, density = density)
        assertEquals(8, g1.marginStart)
        val g2 = UiPageLayoutMath.gridChild(plain, 2, columns = 2, spacingPx = 8, density = density)
        assertEquals(0, g2.marginStart)

        val fixed = UiPageLayoutMath.gridChild(UiNode.Styled(widthDp = 15f), 1, 2, 8, density)
        assertEquals(30, fixed.width)
        assertEquals(0f, fixed.weight, 1e-6f)
    }

    @Test
    fun stackLayoutAndAnchor() {
        val s = UiPageLayoutMath.stackChild(plain, density)
        assertEquals(UiPageLayoutMath.MATCH_PARENT, s.width)
        assertEquals(UiPageLayoutMath.WRAP_CONTENT, s.height)
        assertEquals(0, s.leftMargin)
        assertEquals(0, s.topMargin)
        assertNull(s.anchorX)
        assertNull(s.anchorY)

        val styled = UiNode.Styled(
            widthDp = 30f, heightDp = 15f, xDp = 5f, yDp = -3f, anchorX = 0.5f
        )
        val ss = UiPageLayoutMath.stackChild(styled, density)
        assertEquals(60, ss.width)
        assertEquals(30, ss.height)
        assertEquals(10, ss.leftMargin)
        assertEquals(-6, ss.topMargin)
        assertEquals(0.5f, ss.anchorX!!, 1e-6f)
        assertNull(ss.anchorY)

        // 有 anchorX 而无 widthDp 时宽度按 WRAP_CONTENT
        val wrapAnchor = UiPageLayoutMath.stackChild(UiNode.Styled(anchorX = 1f), density)
        assertEquals(UiPageLayoutMath.WRAP_CONTENT, wrapAnchor.width)
        assertEquals(1f, wrapAnchor.anchorX!!, 1e-6f)
    }

    @Test
    fun anchorOffsetClampsAndFallsBack() {
        assertEquals(0, UiPageLayoutMath.anchorOffset(200, 50, 0f, 7))
        assertEquals(75, UiPageLayoutMath.anchorOffset(200, 50, 0.5f, 7))
        assertEquals(150, UiPageLayoutMath.anchorOffset(200, 50, 1f, 7))
        assertEquals(0, UiPageLayoutMath.anchorOffset(200, 50, -1f, 7))
        assertEquals(150, UiPageLayoutMath.anchorOffset(200, 50, 2f, 7))
        assertEquals(7, UiPageLayoutMath.anchorOffset(200, 50, null, 7))
        assertEquals(0, UiPageLayoutMath.anchorOffset(20, 50, 1f, 7))
    }
}

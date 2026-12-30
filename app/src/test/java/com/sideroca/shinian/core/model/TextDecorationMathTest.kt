package com.sideroca.shinian.core.model

import org.junit.Assert.assertEquals
import org.junit.Test

/** 删除线/阴影样式 math（纯 JVM，不依赖 Android）。 */
class TextDecorationMathTest {
    @Test
    fun strikeWidthConvertsDpToPxWithRangeClamp() {
        assertEquals(3.3f, TextDecorationMath.strikeWidthPx(1.1f, 3f), 1e-4f)
        // 下限保护：至少 1px
        assertEquals(1f, TextDecorationMath.strikeWidthPx(0.1f, 1f), 1e-4f)
        // 上限 4dp
        assertEquals(8f, TextDecorationMath.strikeWidthPx(99f, 2f), 1e-4f)
    }

    @Test
    fun strikeYAppliesPositionPercentAroundMidline() {
        val base = 100f
        val size = 20f
        assertEquals(94f, TextDecorationMath.strikeY(base, size, 0), 1e-4f)
        assertEquals(98f, TextDecorationMath.strikeY(base, size, 20), 1e-4f)
        assertEquals(88f, TextDecorationMath.strikeY(base, size, -30), 1e-4f)
        // 超出范围时夹到 -30..30
        assertEquals(88f, TextDecorationMath.strikeY(base, size, -99), 1e-4f)
        assertEquals(100f, TextDecorationMath.strikeY(base, size, 99), 1e-4f)
    }

    @Test
    fun strikeColorZeroFollowsTextAndOverrideWins() {
        val textColor = 0xFF112233.toInt()
        assertEquals(textColor, TextDecorationMath.strikeColor(textColor, 0))
        assertEquals(0xFFAA3300.toInt(), TextDecorationMath.strikeColor(textColor, 0xFFAA3300.toInt()))
    }

    @Test
    fun shadowLayerColorAppliesAlphaPercentOverOpaqueColor() {
        val black = 0xFF000000.toInt()
        assertEquals(102 shl 24, TextDecorationMath.shadowLayerColor(black, 40))
        assertEquals(0xFF000000.toInt(), TextDecorationMath.shadowLayerColor(black, 100))
        assertEquals(0, TextDecorationMath.shadowLayerColor(black, 0))
        // 保留 RGB，只替换 alpha
        val rgb = 0xFF336699.toInt()
        assertEquals(0x7F336699, TextDecorationMath.shadowLayerColor(rgb, 50))
        // 越界 clamp
        assertEquals(0xFF336699.toInt(), TextDecorationMath.shadowLayerColor(rgb, 999))
    }

    @Test
    fun shadowOffsetConvertsDpToPx() {
        assertEquals(8f, TextDecorationMath.shadowPx(4f, 2f), 1e-4f)
        assertEquals(-4f, TextDecorationMath.shadowPx(-2f, 2f), 1e-4f)
        assertEquals(0f, TextDecorationMath.shadowPx(0f, 3f), 1e-4f)
    }
}

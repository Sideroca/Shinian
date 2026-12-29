package com.sideroca.shinian.core.layout

import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.StreamId

/**
 * 纸面稿的统一“视觉位置 ↔ 原文位置”查询层：
 * 处理字符 glyphAdjust 的左右/上下偏移（baselineShiftY）、左右间距（已体现在 GlyphBox.x）等。
 * 命中/选区/光标/装饰以后都从这里取视觉盒，不再各自猜。
 */
class PageVisualMap(private val page: PageLayoutResult) {
    data class GlyphHit(
        val streamId: StreamId,
        val blockId: BlockId,
        val rowIndex: Int,
        val glyph: GlyphBox,
        val offset: Int,
        val affinity: CaretAffinity
    )

    fun glyphVisualTop(line: LineBox, g: GlyphBox): Float =
        line.baseline + g.ascent + g.baselineShiftY

    fun glyphVisualBottom(line: LineBox, g: GlyphBox): Float =
        line.baseline + g.descent + g.baselineShiftY

    /** 有偏移/俯仰/旋转的字形可能越出本行 y 区间：先按视觉包围盒命中它们。 */
    fun hitShiftedGlyph(x: Float, y: Float, tolerance: Float = 0.01f): GlyphHit? {
        for (st in page.streams) for (line in st.lines) {
            for (g in line.glyphs) {
                if (g.inlineObjectId != null) continue
                val shifted = kotlin.math.abs(g.baselineShiftY) >= 0.01f ||
                    kotlin.math.abs(g.pitchDeg) >= 0.01f || kotlin.math.abs(g.rotationDeg) >= 0.01f
                if (!shifted) continue
                val (l, t, r, b) = glyphVisualBounds(line, g)
                if (x >= l - tolerance && x <= r + tolerance && y >= t - tolerance && y <= b + tolerance) {
                    val up = x < (l + r) / 2f
                    return GlyphHit(
                        streamId = st.streamId,
                        blockId = line.blockId,
                        rowIndex = line.rowIndex,
                        glyph = g,
                        offset = if (up) g.from else g.to,
                        affinity = if (up) CaretAffinity.UPSTREAM else CaretAffinity.DOWNSTREAM
                    )
                }
            }
        }
        return null
    }

    /** 保守的视觉包围盒（纯 JVM，不依赖 Android Camera）：旋转/俯仰时取足够覆盖的矩形。 */
    fun glyphVisualBounds(line: LineBox, g: GlyphBox): FloatArray {
        val cx = g.x + g.width / 2f
        val cy = line.baseline + (g.ascent + g.descent) / 2f + g.baselineShiftY
        var hw = g.width / 2f
        var hh = (g.descent - g.ascent) / 2f
        if (kotlin.math.abs(g.rotationDeg) >= 0.01f) {
            val rad = Math.toRadians(g.rotationDeg.toDouble())
            val c = kotlin.math.abs(kotlin.math.cos(rad)).toFloat()
            val sn = kotlin.math.abs(kotlin.math.sin(rad)).toFloat()
            val nw = hw * c + hh * sn
            val nh = hw * sn + hh * c
            hw = nw; hh = nh
        }
        if (kotlin.math.abs(g.pitchDeg) >= 0.01f) {
            // 透视会把一侧放大；保守按 1.6 倍半高覆盖
            hh *= 1.6f
            hw *= 1.08f
        }
        return floatArrayOf(cx - hw, cy - hh, cx + hw, cy + hh)
    }
}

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

    /** 有上下偏移的字形可能越出本行 y 区间：先按视觉盒命中它们。 */
    fun hitShiftedGlyph(x: Float, y: Float, tolerance: Float = 0.01f): GlyphHit? {
        for (st in page.streams) for (line in st.lines) {
            for (g in line.glyphs) {
                if (g.inlineObjectId != null || kotlin.math.abs(g.baselineShiftY) < 0.01f) continue
                val top = glyphVisualTop(line, g)
                val bottom = glyphVisualBottom(line, g)
                if (x >= g.x - tolerance && x <= g.x + g.width + tolerance &&
                    y >= top - tolerance && y <= bottom + tolerance
                ) {
                    val up = x < g.x + g.width / 2f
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
}

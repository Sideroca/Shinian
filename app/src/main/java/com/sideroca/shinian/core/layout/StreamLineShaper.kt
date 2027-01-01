package com.sideroca.shinian.core.layout

import com.sideroca.shinian.core.model.TextBlock
import com.sideroca.shinian.core.model.TextStyle
import kotlin.math.max
import kotlin.math.min

/**
 * 单条文字流的一行排版（纯 JVM）：
 * - 旧入口按 TextRegion 右边界；新入口按显式 [right]（一行选中的 XSpan 右缘）与内容右缘标记；
 * - 输出本行 glyphs、消费到的 offset、行内 ascent/descent；
 * - 负责字符间距（视觉 x）、上下偏移、行首禁则/闭合标点回挂、行内对象占位；
 * - 不处理媒体区域归属、回退流、分页等上层逻辑（仍由 StreamLayoutEngine 负责）。
 *
 * 行判定 wrapX 只累计原始字形宽度（字号/字体决定）；字符间距只影响视觉 pen x，不改变换行。
 * 行尾回挂闭合标点带 hang=true：只视觉画到排版右缘外，不计入 wrapX/行宽/行高，也不影响后续行。
 */
internal class StreamLineShaper(
    private val cfg: StreamLayoutConfig,
    private val measurer: TextMeasurer
) {
    data class Result(
        val glyphs: List<GlyphBox>,
        val off: Int,
        val ascent: Float,
        val descent: Float
    )

    fun shapeLine(
        block: TextBlock,
        frag: TextFragment,
        lineStart: Int,
        left: Float,
        region: TextRegion
    ): Result = shapeLine(
        block, frag, lineStart, left, region.x1,
        contentRightEdge = region.x1 >= cfg.contentWidth - 0.5f
    )

    fun shapeLine(
        block: TextBlock,
        frag: TextFragment,
        lineStart: Int,
        left: Float,
        right: Float,
        contentRightEdge: Boolean,
        /** 遇到该偏移必须停下（显式跳段断点），不把该偏移及之后的字继续塞进当前 run。 */
        stopBeforeOffset: Int? = null
    ): Result {
        var off = lineStart
        var wrapX = left
        var x = left
        var hangX = left
        var hungAny = false
        var hangLimit = Float.MAX_VALUE
        var hangUsed = 0f
        var overfull = false
        val glyphs = ArrayList<GlyphBox>()
        var ascent = Float.MAX_VALUE
        var descent = -Float.MAX_VALUE

        fun canHang(cp: Int, st: TextStyle): Boolean {
            // 只可在内容区右缘回挂；紧挨行内对象时禁止（避免盖在对象上）。
            val prevIsObject = glyphs.lastOrNull()?.inlineObjectId != null
            return contentRightEdge && !prevIsObject && PunctuationRules.isHangable(cp) &&
                (st.glyphAdjust?.hangToPrevLine == true || cfg.punctuationHangEnabled)
        }

        while (off < frag.end) {
            if (stopBeforeOffset != null && off >= stopBeforeOffset && glyphs.isNotEmpty()) break
            val obj = block.objects.firstOrNull { off >= it.start && off < it.end }
            if (obj != null) {
                val objEnd = min(obj.end, frag.end).coerceAtLeast(off + 1).coerceAtMost(frag.end)
                if (objEnd <= off) break
                val rawW = obj.width.coerceAtLeast(0f)
                if (overfull || (glyphs.isNotEmpty() && wrapX + rawW > right + 0.01f)) break
                // 行内对象（音频/折叠/公式等）在空行/窄区域/右缘都不超出可用行宽/屏幕：
                // 用当前视觉 x 到右缘的剩余宽度夹住绘制宽度（对象原 width 数据不动，glyph/命中/光标按实际盒）。
                val availAtX = (right - x).coerceAtLeast(0f)
                val w = if (rawW > availAtX) availAtX else rawW
                glyphs.add(
                    GlyphBox(
                        blockId = block.id,
                        from = off,
                        to = objEnd,
                        x = x,
                        width = w,
                        ascent = obj.ascent,
                        descent = obj.descent,
                        inlineObjectId = obj.id
                    )
                )
                wrapX += w
                x += w
                off = objEnd
                ascent = min(ascent, obj.ascent)
                descent = max(descent, obj.descent)
                continue
            }
            val cp = Character.codePointAt(block.text, off)
            val cpChars = Character.charCount(cp)
            val end = min(off + cpChars, frag.end)
            if (end <= off) break
            val st = styleAt(block, off)
            val fs = cfg.baseFontPx * st.fontScale.coerceAtLeast(0.01f)
            val m = measurer.measure(cp, fs, st)
            val ga = st.glyphAdjust ?: cfg.glyphDefaults.forCodePoint(cp) ?: cfg.defaultGlyphAdjust
            val before = (ga?.spaceBeforeEm ?: 0f) * fs
            val after = (ga?.spaceAfterEm ?: 0f) * fs
            val dx = (ga?.offsetXEm ?: 0f) * fs
            val dy = (ga?.offsetYEm ?: 0f) * fs
            val pitch = ga?.pitchDeg ?: 0f
            val rotation = ga?.rotationDeg ?: 0f
            // 换行判定不能用字符间距：字符间距和字号是两回事，只挪视觉位置。
            val overflow = overfull || (glyphs.isNotEmpty() && wrapX + m.width > right + 0.01f)
            var hang = false
            if (overflow) {
                if (glyphs.isEmpty() || !canHang(cp, st)) break
                hang = true
                overfull = true
            }
            if (hang) {
                // 回挂标点“只视觉挂出”：不推进 wrapX/x，不参与行宽/行高/下一行/媒体避让/光标槽；
                // 行尾特殊槽最多只容纳一个标点宽度（B180 修 Q11：连续标点不能无限向右挂）。
                val advance = (before + m.width + after).coerceAtLeast(0.1f)
                if (hungAny && hangUsed + advance > hangLimit + 0.01f) break
                if (!hungAny) {
                    hangX = x
                    hungAny = true
                    hangLimit = advance
                }
                glyphs.add(
                    GlyphBox(
                        blockId = block.id,
                        from = off,
                        to = end,
                        x = hangX + before + dx,
                        width = m.width,
                        ascent = m.ascent,
                        descent = m.descent,
                        baselineShiftY = dy,
                        pitchDeg = pitch,
                        rotationDeg = rotation,
                        hang = true
                    )
                )
                hangX += advance
                hangUsed += advance
                off = end
                continue
            }
            glyphs.add(
                GlyphBox(
                    blockId = block.id,
                    from = off,
                    to = end,
                    x = x + before + dx,
                    width = m.width,
                    ascent = m.ascent,
                    descent = m.descent,
                    baselineShiftY = dy,
                    pitchDeg = pitch,
                    rotationDeg = rotation
                )
            )
            wrapX += m.width
            x += (before + m.width + after).coerceAtLeast(0.1f)
            off = end
            ascent = min(ascent, m.ascent)
            descent = max(descent, m.descent)
        }

        // 病态兜底：一行一个字形都没消费时强制推进一个码点，绝不死循环。
        if (off == lineStart) {
            val cp = Character.codePointAt(block.text, off)
            val end = min(off + Character.charCount(cp), frag.end)
            val st = styleAt(block, off)
            val fs = cfg.baseFontPx * st.fontScale.coerceAtLeast(0.01f)
            val m = measurer.measure(cp, fs, st)
            val ga = st.glyphAdjust ?: cfg.glyphDefaults.forCodePoint(cp) ?: cfg.defaultGlyphAdjust
            val before = (ga?.spaceBeforeEm ?: 0f) * fs
            val dx = (ga?.offsetXEm ?: 0f) * fs
            val dy = (ga?.offsetYEm ?: 0f) * fs
            glyphs.add(
                GlyphBox(
                    block.id, off, end, x + before + dx, m.width, m.ascent, m.descent,
                    baselineShiftY = dy,
                    pitchDeg = ga?.pitchDeg ?: 0f,
                    rotationDeg = ga?.rotationDeg ?: 0f
                )
            )
            off = end
            ascent = m.ascent
            descent = m.descent
        }

        if (glyphs.isEmpty()) {
            val base = measurer.base(cfg.baseFontPx)
            ascent = base.ascent
            descent = base.descent
        }
        return Result(glyphs, off, ascent, descent)
    }

    private fun styleAt(block: TextBlock, off: Int): TextStyle {
        var result = TextStyle()
        for (span in block.spans) {
            if (off >= span.start && off < span.end) result = result.merged(span.style)
        }
        return result
    }
}

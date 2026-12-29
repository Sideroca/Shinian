package com.sideroca.shinian.core.layout

import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.StreamId
import com.sideroca.shinian.core.model.TextBlock
import com.sideroca.shinian.core.model.TextStyle
import kotlin.math.max
import kotlin.math.min

/**
 * 单条文字流的排版：完全独立，不知道其他流的存在。
 * 输入是本流要写的段落片段；输出视觉行 + 放不下的片段（由上层交给回退流）。
 */
internal object StreamLayoutEngine {

    private const val MAX_INFINITY_HALF = Float.MAX_VALUE / 2f

    fun layout(
        article: Article,
        streamId: StreamId,
        region: TextRegion,
        fragments: List<TextFragment>,
        initialMinY: Float?,
        cfg: StreamLayoutConfig,
        measurer: TextMeasurer
    ): StreamLayoutResult {
        if (fragments.isEmpty()) {
            return StreamLayoutResult(streamId, region, emptyList())
        }
        val base = measurer.base(cfg.baseFontPx)
        val baseHeight = ((base.descent - base.ascent) * cfg.lineSpacingMultiplier + cfg.lineSpacingExtra)
            .coerceAtLeast(1f)
        var y = max(region.y0, initialMinY ?: region.y0)
        val lines = ArrayList<LineBox>()
        val notes = ArrayList<String>()
        var rowIndex = 0
        var fi = 0
        var pending: List<TextFragment> = emptyList()
        var pendingMinY: Float? = null
        var stopped = false
        var guard = 0

        fun canStartLine(atY: Float): Boolean =
            region.y1 >= MAX_INFINITY_HALF || atY < region.y1 - 0.5f

        fun remainingFrom(index: Int, currentOff: Int, inclusiveCurrent: Boolean): List<TextFragment> {
            val out = ArrayList<TextFragment>()
            if (index < fragments.size) {
                val f = fragments[index]
                if (inclusiveCurrent) {
                    val s = currentOff.coerceIn(f.start, f.end)
                    if (s < f.end || (f.start == f.end && inclusiveCurrent && currentOff <= f.end)) {
                        out.add(TextFragment(f.blockId, s, f.end))
                    }
                }
                for (j in (if (inclusiveCurrent) index + 1 else index) until fragments.size) {
                    out.add(fragments[j])
                }
            }
            return out
        }

        while (fi < fragments.size && !stopped && guard++ < 100_000) {
            val frag = fragments[fi]
            val block = article.blocks[frag.blockId] as? TextBlock
            if (block == null) {
                notes.add("文字流 ${streamId.value} 引用了非文字块：${frag.blockId.value}")
                fi++
                continue
            }
            if (frag.start < 0 || frag.end > block.text.length || frag.start > frag.end) {
                notes.add("文字流 ${streamId.value} 片段越界：${frag.blockId.value} ${frag.start}..${frag.end}")
                fi++
                continue
            }

            // 空段落（包括刚回车出的空行）：仍占一个视觉行，供光标站立。
            if (frag.start == frag.end) {
                if (!canStartLine(y)) {
                    pending = remainingFrom(fi, frag.start, true)
                    pendingMinY = y
                    stopped = true
                    break
                }
                val h = baseHeight
                val baseline = y - base.ascent
                val bottom = y + h
                val soft = region.y1 < MAX_INFINITY_HALF && bottom > region.y1 + 0.01f
                lines.add(
                    LineBox(
                        pageIndex = -1,
                        streamId = streamId,
                        rowIndex = rowIndex++,
                        x0 = region.x0,
                        x1 = region.x1,
                        y = y,
                        height = h,
                        baseline = baseline,
                        glyphs = emptyList(),
                        blockId = frag.blockId,
                        startOffset = frag.start,
                        endOffset = frag.end,
                        softOverflow = soft,
                        quoteIndent = 0f,
                        isGhost = true
                    )
                )
                y = bottom
                if (soft) {
                    pending = if (fi + 1 < fragments.size) fragments.subList(fi + 1, fragments.size).toList() else emptyList()
                    pendingMinY = y
                    stopped = true
                    break
                }
                fi++
                continue
            }

            var off = frag.start
            while (off < frag.end && !stopped) {
                if (!canStartLine(y)) {
                    pending = remainingFrom(fi, off, true)
                    pendingMinY = y
                    stopped = true
                    break
                }
                val lineStart = off
                val style0 = styleAt(block, off)
                val left = max(region.x0, style0.quoteIndent)
                // 行判定只用原始字形宽度（与字号/字体有关）；字符间距只影响视觉 x，不改变换行。
                var wrapX = left
                var x = left
                val glyphs = ArrayList<GlyphBox>()
                var ascent = Float.MAX_VALUE
                var descent = -Float.MAX_VALUE

                while (off < frag.end) {
                    val obj = block.objects.firstOrNull { off >= it.start && off < it.end }
                    if (obj != null) {
                        val objEnd = min(obj.end, frag.end).coerceAtLeast(off + 1).coerceAtMost(frag.end)
                        if (objEnd <= off) break
                        val w = obj.width.coerceAtLeast(0f)
                        if (glyphs.isNotEmpty() && wrapX + w > region.x1 + 0.01f) break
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
                    val ga = st.glyphAdjust ?: cfg.defaultGlyphAdjust
                    val before = (ga?.spaceBeforeEm ?: 0f) * fs
                    val after = (ga?.spaceAfterEm ?: 0f) * fs
                    val dx = (ga?.offsetXEm ?: 0f) * fs
                    val dy = (ga?.offsetYEm ?: 0f) * fs
                    // 换行判定不能用字符间距：字符间距和字号是两回事，只挪视觉位置。
                    if (glyphs.isNotEmpty() && wrapX + m.width > region.x1 + 0.01f) {
                        // 行首禁则：闭合标点允许时回挂到上一行末尾（只可在内容区右缘，紧挨媒体/对象时禁止）。
                        val edgeOk = region.x1 >= cfg.contentWidth - 0.5f
                        val allowHang = edgeOk && PunctuationRules.isHangable(cp) &&
                            (st.glyphAdjust?.hangToPrevLine == true || cfg.punctuationHangEnabled)
                        if (!allowHang) break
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
                            baselineShiftY = dy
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
                    val ga = st.glyphAdjust ?: cfg.defaultGlyphAdjust
                    val before = (ga?.spaceBeforeEm ?: 0f) * fs
                    val dx = (ga?.offsetXEm ?: 0f) * fs
                    val dy = (ga?.offsetYEm ?: 0f) * fs
                    glyphs.add(
                        GlyphBox(
                            block.id, off, end, x + before + dx, m.width, m.ascent, m.descent,
                            baselineShiftY = dy
                        )
                    )
                    off = end
                    ascent = m.ascent
                    descent = m.descent
                }

                if (glyphs.isEmpty()) {
                    ascent = base.ascent
                    descent = base.descent
                }
                // 段距挂在每段最后一条视觉行的行尾（样式来自本行末尾字符），负值不能压过字形本身高度。
                val paraGap = if (off >= frag.end && off > lineStart) {
                    styleAt(block, (off - 1).coerceAtLeast(lineStart)).paragraphGapPx
                } else 0f
                val natural = (descent - ascent).coerceAtLeast(1f)
                val h = ((descent - ascent) * cfg.lineSpacingMultiplier + cfg.lineSpacingExtra + paraGap)
                    .coerceAtLeast(natural)
                val baseline = y - ascent
                val bottom = y + h
                val soft = region.y1 < MAX_INFINITY_HALF && bottom > region.y1 + 0.01f
                lines.add(
                    LineBox(
                        pageIndex = -1,
                        streamId = streamId,
                        rowIndex = rowIndex++,
                        x0 = left,
                        x1 = region.x1,
                        y = y,
                        height = h,
                        baseline = baseline,
                        glyphs = glyphs,
                        blockId = block.id,
                        startOffset = lineStart,
                        endOffset = off,
                        softOverflow = soft,
                        quoteIndent = left - region.x0,
                        isGhost = false
                    )
                )
                y = bottom

                if (soft) {
                    val rem = ArrayList<TextFragment>()
                    if (off < frag.end) rem.add(TextFragment(frag.blockId, off, frag.end))
                    for (j in fi + 1 until fragments.size) rem.add(fragments[j])
                    pending = rem
                    pendingMinY = y
                    stopped = true
                    break
                }
            }
            if (stopped) break
            fi++
        }

        if (guard >= 100_000) notes.add("文字流 ${streamId.value} 行数保护触发")
        return StreamLayoutResult(
            streamId = streamId,
            region = region,
            lines = lines.map { it.copy(pageIndex = 0) },
            pending = pending,
            pendingMinY = pendingMinY,
            notes = notes
        )
    }

    private fun styleAt(block: TextBlock, off: Int): TextStyle {
        var result = TextStyle()
        // 多 span 可重叠（旧笔记里粗体+字号+颜色是分开的条目）；按字段合并。
        for (span in block.spans) {
            if (off >= span.start && off < span.end) result = result.merged(span.style)
        }
        return result
    }
}

package com.sideroca.shinian

/**
 * 排版层（架构总纲 ④）—— 把「文字流」按「几何」切成「行表」。
 *
 * 核心抽象：
 *   Region（可用区域）→ Line（行）→ **Interval（本行实际可写的区间，可以是多个）**
 *
 * 一行有多个区间，就同时把 一侧浮动 / 图居中四边有字 / zigzag（一行跨两边）都解决了
 * —— 不需要三套系统。
 *
 * 这张「行表」同时服务四件事（总纲 3.4）：
 *   绘制 / 点击定位 / 光标 / 选区。
 *
 * 算法就是我们验证过的那个（原型 `一行跨两边.html`，约 30 行）：
 *   给每一行算可用区间 → 每行按顺序把字填进去（左段填满，接着填右段）。
 */
class Pager(private val m: Measurer) {

    /** 量字宽。用 Paint 实现（`android.graphics.Paint.measureText`）。 */
    interface Measurer {
        /** 量 text 的 from..to 段在字号 fontPx 下的宽度 */
        fun widthOf(text: String, from: Int, to: Int, fontPx: Float): Float
    }

    // ───────────────────────── 行表 ─────────────────────────

    /** 一行里的一段文字 */
    class Piece(val x: Float, val w: Float, val from: Int, val to: Int)

    /** 一行。h 通常是行高，但可能被大字号撑高 */
    class Row(val y: Float, val h: Float, val pieces: MutableList<Piece> = mutableListOf())

    /** 媒体落点：绘制、命中测试、以后的光标都靠它 */
    class Placement(
        val offset: Int, val x: Float, val y: Float,
        val w: Float, val h: Float, val block: Doc.Block
    )

    /** 行表 */
    class Table(
        val rows: List<Row>,
        val fontPx: Float,
        val lineH: Float,
        val contentW: Float,
        val text: String,
        val placements: List<Placement> = emptyList()
    ) {

        /** 字序号 → 该字左上角坐标（用于画光标） */
        fun xyAt(offset: Int, m: Measurer): FloatArray? {
            for (r in rows) for (p in r.pieces) {
                if (offset in p.from..p.to) {
                    val dx = if (offset <= p.from) 0f
                    else m.widthOf(text, p.from, offset.coerceAtMost(text.length), fontPx)
                    return floatArrayOf(p.x + dx, r.y)
                }
            }
            return null
        }

        /** 坐标 → 字序号（用于点击定位） */
        fun offsetAt(x: Float, y: Float, m: Measurer): Int? {
            val r = rows.firstOrNull { y >= it.y && y < it.y + it.h } ?: return null
            for (p in r.pieces) {
                if (x < p.x - 2f || x > p.x + p.w + 2f) continue
                var acc = 0f
                var i = p.from
                while (i < p.to) {
                    val w = m.widthOf(text, i, i + 1, fontPx)
                    if (x <= p.x + acc + w / 2f) return i
                    acc += w
                    i++
                }
                return p.to
            }
            return r.pieces.firstOrNull()?.from
        }
    }

    // ───────────────────────── 浮动块（已激活）─────────────────────────

    private class LiveFloat(val x0: Float, val x1: Float, val y0: Float, val y1: Float, val side: String)

    // ───────────────────────── 主流程 ─────────────────────────

    fun page(
        note: Doc.Note,
        contentW: Float,
        fontPx: Float,
        lineSpacing: Float,
        maxH: Float
    ): Table {
        val lh = Geo.lineH(fontPx, lineSpacing)
        val gutter = note.layout.gutterLines * lh
        val rows = ArrayList<Row>()
        val live = ArrayList<LiveFloat>()
        val placements = ArrayList<Placement>()
        val text = note.text

        var off = 0
        var y = 0f
        var phIdx = -1                 // 已消费的占位符个数
        var guard = 0

        while (off < text.length && y < maxH && guard++ < 20000) {
            val ivs = intervalsFor(y, lh, live, contentW, gutter)
            var lineDone = false
            val row = Row(y, lh)

            for (iv in ivs) {
                if (lineDone || off >= text.length) break
                if (iv[1] <= 1f) continue

                val start = off
                var textEnd = start
                var w = 0f

                while (off < text.length) {
                    val ch = text[off]

                    // 段内换行：吃掉它，但**不写进这一段**
                    // （写进去，piece 的 from/to 会把换行符算进去，行尾就多一个字符）
                    if (ch == '\n') {
                        off++
                        lineDone = true
                        break
                    }

                    if (ch == Doc.PH) {
                        phIdx++
                        val raw = note.blockAt(phIdx)
                        if (raw == null) { off++; textEnd = off; continue }
                        // 与编辑器保持一致：独占一行的「随文」图，按左浮处理
                        // （这样"版式预览"看到的和编辑器里看到的是同一件事）
                        val alone = (off == 0 || text[off - 1] == '\n') &&
                            (off + 1 >= text.length || text[off + 1] == '\n')
                        val b = if (raw.float == Doc.FloatMode.INLINE && alone)
                            raw.copy(float = Doc.FloatMode.LEFT) else raw
                        if (b.float != Doc.FloatMode.INLINE) {
                            // 浮动块：占位符不占行宽，改为"激活"一块区域（从本行开始）
                            activate(b, y, fontPx, lineSpacing, contentW, lh, live, placements, off)
                            off++; textEnd = off
                            continue
                        }
                        // 行内块：当作一个"超大的字"
                        val bw = inlineWidth(b, fontPx, lh)
                        if (w > 0f && w + bw > iv[1]) break
                        placements.add(Placement(off, iv[0] + w, y, bw, inlineHeight(b, lh), b))
                        w += bw
                        off++; textEnd = off
                        continue
                    }

                    val cw = m.widthOf(text, off, off + 1, fontPx)
                    // 放不下 → 留给本行的下一个区间（这就是 zigzag），或下一行。
                    // w == 0 时不 break：一个字再宽也得吃掉，否则死循环。
                    if (w > 0f && w + cw > iv[1]) break
                    w += cw
                    off++; textEnd = off
                }

                // 只记录真正有字的区间（换行符不进 piece）
                if (textEnd > start) row.pieces.add(Piece(iv[0], w, start, textEnd))
            }

            if (row.pieces.isNotEmpty()) rows.add(row)
            // 空行也要占位置（否则段落间距会丢）
            y += lh

            // 显式覆盖：分栏符 → 强制换区（本批次先做最简单的处理）
            if (off < text.length && isColumnBreak(note, off)) lineDone = true
        }

        return Table(rows, fontPx, lh, contentW, note.text, placements)
    }

    private fun isColumnBreak(note: Doc.Note, off: Int): Boolean =
        note.layout.marks.any { it.offset == off && it.kind == Doc.Mark.COLUMN }

    /** 行内块的有效宽度（px） */
    private fun inlineWidth(b: Doc.Block, fontPx: Float, lh: Float): Float {
        val w = if (b.pxW > 0) b.pxW.toFloat() else fontPx * 4f
        return w.coerceAtLeast(fontPx * 1.2f)
    }

    /** 行内块的高度（用「行」表示，总纲 保险①） */
    private fun inlineHeight(b: Doc.Block, lh: Float): Float {
        val lines = if (b.lines > 0f) b.lines else 3.5f
        return lines * lh
    }

    /** 激活一个浮动块：算出它占据的矩形，并登记到 live 列表 */
    private fun activate(
        b: Doc.Block, rowY: Float, fontPx: Float, lineSpacing: Float,
        contentW: Float, lh: Float, live: MutableList<LiveFloat>,
        placements: MutableList<Placement>, offset: Int
    ) {
        val w = (if (b.pxW > 0) b.pxW.toFloat() else fontPx * 8f).coerceAtMost(contentW * 0.85f)
        // ★ 高度用「行」而不是 px（总纲 保险①）：字号一变，图跟着行高缩放，版面不崩
        val lines = if (b.lines > 0f) b.lines else (w * 0.75f / lh)
        val h = lines * lh

        val x0: Float
        val x1: Float
        when (b.float) {
            Doc.FloatMode.LEFT -> { x0 = 0f; x1 = w }
            Doc.FloatMode.RIGHT -> { x0 = contentW - w; x1 = contentW }
            else -> { x0 = (contentW - w) / 2f; x1 = (contentW + w) / 2f }   // CENTER
        }
        live.add(LiveFloat(x0, x1, rowY, rowY + h, b.float))
        placements.add(Placement(offset, x0, rowY, w, h, b))
    }

    /**
     * 本行的可用区间（可能是 2 个）。
     * 这一小段就是"绕排 / 四边有字 / zigzag"的全部秘密。
     */
    private fun intervalsFor(
        y: Float, lh: Float, live: List<LiveFloat>, contentW: Float, gutter: Float
    ): List<FloatArray> {
        var x0 = 0f
        var x1 = contentW
        var center: LiveFloat? = null

        for (f in live) {
            if (f.y1 <= y || f.y0 >= y + lh) continue          // 不碰这一行
            when (f.side) {
                Doc.FloatMode.LEFT -> x0 = maxOf(x0, f.x1 + gutter)
                Doc.FloatMode.RIGHT -> x1 = minOf(x1, f.x0 - gutter)
                else -> center = f                                  // 居中：左右各让一段
            }
        }

        return if (center != null) {
            listOf(
                floatArrayOf(x0, center.x0 - gutter - x0),      // 左区间
                floatArrayOf(center.x1 + gutter, x1 - center.x1 - gutter) // 右区间
            ).filter { it[1] > 1f }
        } else {
            listOf(floatArrayOf(x0, x1 - x0))
        }
    }
}

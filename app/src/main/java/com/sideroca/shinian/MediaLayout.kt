package com.sideroca.shinian

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.text.Spanned
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** 笔记正文里的媒体形状（只影响正文，不影响全屏播放）。 */
object MediaShape {
    const val RECT = "rect"
    const val ROUND = "round"
    const val CIRCLE = "circle"

    fun clip(canvas: Canvas, left: Float, top: Float, right: Float, bottom: Float,
             shape: String, radius: Float) {
        if (right <= left || bottom <= top) return
        when (shape) {
            ROUND -> {
                val r = radius.coerceIn(0f, min(right - left, bottom - top) / 2f)
                if (r > 0.5f) {
                    val p = Path()
                    p.addRoundRect(RectF(left, top, right, bottom), r, r, Path.Direction.CW)
                    canvas.clipPath(p)
                }
            }
            CIRCLE -> {
                val p = Path()
                p.addOval(RectF(left, top, right, bottom), Path.Direction.CW)
                canvas.clipPath(p)
            }
        }
    }

    fun shapeCode(shape: String): Int = when (shape) {
        ROUND -> 1
        CIRCLE -> 2
        else -> 0
    }
}

/** 正文媒体独立布局的小工具：新插入缩进剩余空间、扩大时挤压右侧邻居。 */
object MediaLayout {
    private fun allElementSpans(text: Spanned): List<FlowElementSpan> =
        text.getSpans(0, text.length, FlowElementSpan::class.java)
            .filter { text.getSpanStart(it) >= 0 }
            .sortedBy { text.getSpanStart(it) }

    private fun sameRow(a: FlowElementSpan, b: FlowElementSpan): Boolean {
        val ay = a.flowY(); val by = b.flowY()
        val ah = a.flowHeightPx().coerceAtLeast(1f)
        val bh = b.flowHeightPx().coerceAtLeast(1f)
        return ay < by + bh - 0.5f && ay + ah > by + 0.5f
    }

    /** 新插入的媒体放到 rowY 这一横向区域：新来的缩进已有媒体右侧剩余空间，原有媒体不动。 */
    fun placeNew(text: Spanned, elem: FlowElementSpan, contentWidth: Float, rowY: Float, gapPx: Float, anchorX: Float = 0f, fallbackY: Float = -1f, anchorGapPx: Float = gapPx) {
        val existing = allElementSpans(text).filter {
            it !== elem && it.flowHasExplicitPlacement()
        }
        val desiredW = elem.flowWidthPx().coerceAtLeast(1f)
        // 同一横向带：纵向覆盖 rowY 的媒体
        val row = existing.filter {
            val h = it.flowHeightPx().coerceAtLeast(1f)
            rowY >= it.flowY() - 0.5f || rowY < it.flowY() + h
        }.filter { it.flowY() <= rowY + 1f && it.flowY() + it.flowHeightPx() > rowY - 0.5f }
        // 光标前已有文字时：新媒体放在文字右侧，保留前置文字在左侧，不跳到最左把文字挤到右边。
        val minFit = min(48f * 2f, contentWidth * 0.18f).coerceAtLeast(1f)
        var useY = rowY
        var x = if (anchorX > 0.5f) anchorX + anchorGapPx else 0f
        for (e in row.sortedBy { it.flowX() }) {
            val r = e.flowX() + e.flowWidthPx() + gapPx
            if (r > x) x = r
        }
        if (x + minFit > contentWidth + 0.5f) {
            // 光标右侧已被文字/媒体占满：换到下一行开头，不能回 x=0 把前面的文字挤走
            useY = if (fallbackY > rowY + 0.5f) fallbackY else rowY + gapPx * 2f
            x = 0f
            for (e in existing.filter { e ->
                val h = e.flowHeightPx().coerceAtLeast(1f)
                useY >= e.flowY() - 0.5f && useY < e.flowY() + h - 0.5f
            }.sortedBy { it.flowX() }) {
                val r = e.flowX() + e.flowWidthPx() + gapPx
                if (r > x) x = r
            }
        }
        var w = desiredW
        val available = contentWidth - x
        if (x > 0.5f && available > 1f && w > available) {
            // 新来的先缩小保持比例；最小也要留一点可视宽度
            val minW = min(48f * 2f, contentWidth * 0.18f).coerceAtLeast(1f)
            w = max(minW, available)
        }
        if (w > contentWidth) w = contentWidth
        if (x + w > contentWidth && x > contentWidth - 1f) { x = 0f; w = min(desiredW, contentWidth) }
        elem.flowSetWidthPx(w)
        // 保持宽高比（flowHeightPx 由宽推导）
        val h = elem.flowHeightPx()
        // 新来的若在已有媒体右侧但已无剩余空间：允许与最右重叠（x 保持 x 或回到0避免跑出页面）
        if (x + w > contentWidth + 0.5f) x = (contentWidth - w).coerceAtLeast(0f)
        elem.flowSetPlacement(x, useY)
        if (abs(h) < 0.01f) { /* no-op */ }
    }

    /**
     * 用户修改某个媒体宽度后：只有它自己被改；若它变大导致同一横带右侧媒体超出内容宽度，
     * 右侧邻居才被挤小并顺序向左贴紧。缩小或改后面的媒体不放大、不影响其他媒体。
     */
    fun squeezeRightNeighbors(text: Spanned, selected: FlowElementSpan, contentWidth: Float, gapPx: Float, minW: Float) {
        if (!selected.flowHasExplicitPlacement()) return
        val all = allElementSpans(text)
        val right = all.filter {
            it !== selected && it.flowHasExplicitPlacement() &&
                it.flowX() >= selected.flowX() + 0.1f && sameRow(selected, it)
        }.sortedBy { it.flowX() }.toMutableList()
        if (right.isEmpty()) return
        val start = selected.flowX() + selected.flowWidthPx() + gapPx
        // 若所有右邻当前位置仍不重叠且不出界，就不动它们（保留用户拖好的间距）
        var cursorCheck = start
        var fitsAtCurrent = true
        for (e in right) {
            if (e.flowX() < cursorCheck - 0.5f) { fitsAtCurrent = false; break }
            cursorCheck = maxOf(cursorCheck, e.flowX()) + e.flowWidthPx() + gapPx
            if (cursorCheck - gapPx > contentWidth + 0.5f) { fitsAtCurrent = false; break }
        }
        if (fitsAtCurrent) return
        val originalXs = right.map { it.flowX() }
        // 收集：只有最靠近 selected 的那一组横向连续邻居才挤；先按 x 排序
        val avail = contentWidth - start - gapPx * (right.size - 1)
        if (avail <= 0.5f) return // 已无空间：允许重叠，不再动
        val widths = right.map { it.flowWidthPx().coerceAtLeast(1f) }.toMutableList()
        val sum = widths.sum()
        if (sum <= avail + 0.5f) return // 放得下就不改变任何后媒体（缩小时也不会放大它们）
        // 按比例缩小，但有最小宽度；都缩到最小仍放不下就允许重叠（保持最小）
        val floors = widthWidthsMin(widths, minW)
        val minSum = floors.sum()
        if (minSum >= avail) {
            for (i in right.indices) right[i].flowSetWidthPx(floors[i])
        } else {
            var remaining = avail - minSum
            val extraTotal = (widths.indices.sumOf { (widths[it] - floors[it]).toDouble() }).toFloat()
            if (extraTotal > 0f) {
                for (i in right.indices) {
                    val extra = (widths[i] - floors[i]) * (remaining / extraTotal)
                    right[i].flowSetWidthPx(floors[i] + extra)
                }
            }
        }
        // 右邻保留原位置，只有与选中媒体/前一个邻居重叠时才向右让到刚好不重叠；
        // 极端空间不足时允许重叠，由用户再拖动媒体调间距。
        var x = start
        for (i in right.indices) {
            val e = right[i]
            val nx = maxOf(originalXs[i], x)
            e.flowSetPlacement(nx, e.flowY())
            x = nx + e.flowWidthPx() + gapPx
        }
    }

    private fun widthWidthsMin(widths: List<Float>, minW: Float): MutableList<Float> =
        widths.map { min(it, minW).coerceAtLeast(1f) }.toMutableList()
}

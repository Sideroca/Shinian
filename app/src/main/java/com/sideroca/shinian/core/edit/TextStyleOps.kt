package com.sideroca.shinian.core.edit

import com.sideroca.shinian.core.model.InlineObject
import com.sideroca.shinian.core.model.TextBlock
import com.sideroca.shinian.core.model.TextSpan
import com.sideroca.shinian.core.model.TextStyle

/** 区间样式计算：所有格式动作都走这里，保证样式区间规范、重叠时按字段合并。 */
object TextStyleOps {

    fun styleAt(block: TextBlock, offset: Int): TextStyle {
        var st = TextStyle()
        for (sp in block.spans) {
            if (offset >= sp.start && offset < sp.end) st = st.merged(sp.style)
        }
        return st
    }

    /**
     * 对 [from,to) 应用 transform：先按所有边界切段，逐段取合并后的旧样式再变换；
     * 结果保存为不重叠的规范区间（默认样式不落盘）。
     */
    fun applyStyleRange(block: TextBlock, from: Int, to: Int, transform: (TextStyle) -> TextStyle): TextBlock {
        val len = block.text.length
        val s = from.coerceIn(0, len)
        val e = to.coerceIn(0, len)
        if (e <= s) return block
        val cuts = sortedSetOf(0, len, s, e)
        for (sp in block.spans) {
            if (sp.start in 0..len) cuts.add(sp.start)
            if (sp.end in 0..len) cuts.add(sp.end)
        }
        val points = cuts.toList()
        val out = ArrayList<TextSpan>()
        for (i in 0 until points.size - 1) {
            val a = points[i]
            val b = points[i + 1]
            if (b <= a) continue
            val cur = styleAt(block, a)
            val next = if (a >= s && b <= e) transform(cur) else cur
            if (!next.isDefault) {
                val last = out.lastOrNull()
                if (last != null && last.end == a && last.style == next) {
                    out[out.size - 1] = last.copy(end = b)
                } else {
                    out.add(TextSpan(a, b, next))
                }
            }
        }
        return block.copy(spans = out)
    }

    /** 只保留文字块前 [end) 个字符的样式/对象（跨块删除用）。 */
    fun clipPrefix(block: TextBlock, end: Int): TextBlock {
        val n = end.coerceIn(0, block.text.length)
        val spans = block.spans.mapNotNull { sp ->
            val s = sp.start.coerceIn(0, n)
            val e = sp.end.coerceIn(0, n)
            if (e > s) sp.copy(start = s, end = e) else null
        }
        val objects = block.objects.mapNotNull { o ->
            val s = o.start.coerceIn(0, n)
            val e = o.end.coerceIn(0, n)
            if (e > s) o.copy(start = s, end = e) else null
        }
        return block.copy(text = block.text.substring(0, n), spans = spans, objects = objects)
    }

    /** 只保留文字块从 [start) 起的后缀，并把偏移归零。 */
    fun clipSuffix(block: TextBlock, start: Int): TextBlock {
        val st = start.coerceIn(0, block.text.length)
        val spans = block.spans.mapNotNull { sp ->
            val s = maxOf(sp.start, st) - st
            val e = maxOf(sp.end, st) - st
            if (e > s) sp.copy(start = s, end = e) else null
        }
        val objects = block.objects.mapNotNull { o ->
            val s = maxOf(o.start, st) - st
            val e = maxOf(o.end, st) - st
            if (e > s) o.copy(start = s, end = e) else null
        }
        return block.copy(text = block.text.substring(st), spans = spans, objects = objects)
    }

    /** 按多个删除区间（原始偏移）批量删字，样式/对象跟着平移；区间可乱序。 */
    fun deleteRanges(block: TextBlock, ranges: List<IntRange>): TextBlock {
        if (ranges.isEmpty()) return block
        var text = block.text
        var spans = block.spans
        var objects = block.objects
        for (r in ranges.sortedByDescending { it.first }) {
            val s = r.first.coerceIn(0, text.length)
            val e = (r.last + 1).coerceIn(s, text.length)
            if (e <= s) continue
            val len = e - s
            spans = spans.mapNotNull { sp ->
                if (sp.end <= s) sp
                else if (sp.start >= e) sp.copy(start = sp.start - len, end = sp.end - len)
                else {
                    val ns = if (sp.start >= e) sp.start - len else minOf(sp.start, s)
                    val ne = when {
                        sp.end >= e -> sp.end - len
                        sp.end <= s -> sp.end
                        else -> s
                    }
                    sp.copy(start = ns.coerceAtLeast(0), end = ne.coerceAtLeast(0))
                        .takeIf { it.end > it.start }
                }
            }
            objects = objects.mapNotNull { o ->
                if (o.end <= s) o
                else if (o.start >= e) o.copy(start = o.start - len, end = o.end - len)
                else {
                    val ns = if (o.start >= e) o.start - len else minOf(o.start, s)
                    val ne = when {
                        o.end >= e -> o.end - len
                        o.end <= s -> o.end
                        else -> s
                    }
                    if (ne > ns) o.copy(start = ns, end = ne) else null
                }
            }
            text = text.removeRange(s, e)
        }
        return block.copy(text = text, spans = spans, objects = objects)
    }

    /** 把后缀块拼到前缀块后面（跨块删除时合并两端）。 */
    fun concatWithShift(prefix: TextBlock, suffix: TextBlock): TextBlock {
        val base = prefix.text.length
        val spans = prefix.spans + suffix.spans.map { it.copy(start = it.start + base, end = it.end + base) }
        val objects = prefix.objects + suffix.objects.map { it.copy(start = it.start + base, end = it.end + base) }
        return prefix.copy(text = prefix.text + suffix.text, spans = spans, objects = objects)
    }
}

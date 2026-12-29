package com.sideroca.shinian.core.edit

import com.sideroca.shinian.core.layout.CaretGeometry
import com.sideroca.shinian.core.layout.PageLayoutResult
import com.sideroca.shinian.core.model.Article

/** 选区两个手柄（起点/终点）的几何位置；绘制与触摸命中共用，避免两边各算一套。 */
data class SelectionHandle(
    val index: Int, // 1=起点，2=终点
    val x: Float,
    val y: Float,
    val bottom: Float,
    val caret: com.sideroca.shinian.core.layout.CaretPosition
) {
    fun hit(px: Float, py: Float, radius: Float): Boolean {
        val dx = px - x
        val dy = py - y
        return dx * dx + dy * dy <= radius * radius
    }
}

/** 两个端点各自独立解析：跨页/跨流时只返回当前页能解析到的那个手柄（可能为 null）。 */
data class SelectionHandleSet(
    val first: SelectionHandle?,
    val second: SelectionHandle?
)

object SelectionHandles {
    fun resolve(article: Article, page: PageLayoutResult, anchor: com.sideroca.shinian.core.layout.CaretPosition?, focus: com.sideroca.shinian.core.layout.CaretPosition?): SelectionHandleSet? {
        if (!SelectionMath.hasSelection(article, anchor, focus)) return null
        val (a, b) = SelectionMath.ordered(article, anchor!!, focus!!) ?: return null
        val ga = page.resolveCaret(a)
        val gb = page.resolveCaret(b)
        if (ga == null && gb == null) return null
        return SelectionHandleSet(
            ga?.let { SelectionHandle(1, it.x, handleY(it), it.bottom, a) },
            gb?.let { SelectionHandle(2, it.x, handleY(it), it.bottom, b) }
        )
    }

    private fun handleY(g: CaretGeometry): Float = (g.bottom + 4f).coerceAtLeast(g.top + 4f)
}

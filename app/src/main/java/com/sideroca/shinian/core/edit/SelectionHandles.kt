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

object SelectionHandles {
    fun resolve(article: Article, page: PageLayoutResult, anchor: com.sideroca.shinian.core.layout.CaretPosition?, focus: com.sideroca.shinian.core.layout.CaretPosition?): Pair<SelectionHandle, SelectionHandle>? {
        if (!SelectionMath.hasSelection(article, anchor, focus)) return null
        val (a, b) = SelectionMath.ordered(article, anchor!!, focus!!) ?: return null
        val ga = page.resolveCaret(a) ?: return null
        val gb = page.resolveCaret(b) ?: return null
        return Pair(
            SelectionHandle(1, ga.x, handleY(ga), ga.bottom, a),
            SelectionHandle(2, gb.x, handleY(gb), gb.bottom, b)
        )
    }

    private fun handleY(g: CaretGeometry): Float = (g.bottom + 4f).coerceAtLeast(g.top + 4f)
}

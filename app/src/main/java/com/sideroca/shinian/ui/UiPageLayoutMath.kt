package com.sideroca.shinian.ui

import com.sideroca.shinian.core.ui.UiNode

/**
 * PageSpec 容器布局的纯 JVM 计算（不依赖 Android View）：
 * Column/Row/Grid/Stack 子项尺寸/权重/间距与锚点位置规则。
 * MATCH_PARENT/WRAP_CONTENT 数值与 Android ViewGroup.LayoutParams 一致（-1/-2），
 * 但本文件不 import 任何 Android 类，方便 JVM 单测。
 */
object UiPageLayoutMath {
    const val MATCH_PARENT = -1
    const val WRAP_CONTENT = -2

    data class ChildLayout(
        val width: Int,
        val height: Int,
        val weight: Float,
        val marginStart: Int = 0,
        val marginTop: Int = 0
    )

    data class StackChildLayout(
        val width: Int,
        val height: Int,
        val leftMargin: Int = 0,
        val topMargin: Int = 0,
        val anchorX: Float? = null,
        val anchorY: Float? = null
    )

    fun dp(value: Float, density: Float): Int = (value * density).toInt()

    /** 气泡/胶囊样式按钮：内容宽度，不拉满整行（与旧设置页 pill 按钮一致）。 */
    internal fun isWrapAction(child: UiNode): Boolean =
        child is UiNode.ActionRef && child.style in setOf("pill", "bubble")

    /** Column 子项：默认 match×wrap，i>0 加 topMargin；Styled 可覆盖宽高/weight。 */
    fun columnChild(child: UiNode, index: Int, spacingPx: Int, density: Float): ChildLayout {
        var width = MATCH_PARENT
        var height = WRAP_CONTENT
        var weight = 0f
        val top = if (index > 0) spacingPx else 0
        if (isWrapAction(child)) {
            width = WRAP_CONTENT
        }
        if (child is UiNode.Styled) {
            child.widthDp?.let { width = dp(it, density) }
            child.heightDp?.let { height = dp(it, density) }
            child.weight?.let { height = 0; weight = it.coerceAtLeast(0f) }
        }
        return ChildLayout(width = width, height = height, weight = weight, marginTop = top)
    }

    /** Row 子项：默认 width=0/weight=1，i>0 加 marginStart；Styled 可固定宽高或覆盖 weight。 */
    fun rowChild(child: UiNode, index: Int, spacingPx: Int, density: Float): ChildLayout {
        var width = 0
        var height = WRAP_CONTENT
        var weight = 1f
        val start = if (index > 0) spacingPx else 0
        if (isWrapAction(child)) {
            width = WRAP_CONTENT
            weight = 0f
        }
        if (child is UiNode.Styled) {
            child.widthDp?.let {
                width = dp(it, density)
                if (child.weight == null) weight = 0f
            }
            child.heightDp?.let { height = dp(it, density) }
            child.weight?.let {
                width = 0
                weight = it.coerceAtLeast(0f)
            }
        }
        return ChildLayout(width = width, height = height, weight = weight, marginStart = start)
    }

    fun gridColumns(columns: Int): Int = columns.coerceAtLeast(1)

    /** Grid 子项：同行等权；非行首加 marginStart；Styled 规则同 Row。 */
    fun gridChild(child: UiNode, index: Int, columns: Int, spacingPx: Int, density: Float): ChildLayout {
        val cols = gridColumns(columns)
        var width = 0
        var height = WRAP_CONTENT
        var weight = 1f
        val start = if (index % cols != 0) spacingPx else 0
        if (isWrapAction(child)) {
            width = WRAP_CONTENT
            weight = 0f
        }
        if (child is UiNode.Styled) {
            child.widthDp?.let {
                width = dp(it, density)
                if (child.weight == null) weight = 0f
            }
            child.heightDp?.let { height = dp(it, density) }
            child.weight?.let {
                width = 0
                weight = it.coerceAtLeast(0f)
            }
        }
        return ChildLayout(width = width, height = height, weight = weight, marginStart = start)
    }

    /** Stack/Free 子项：默认 match×wrap；Styled 支持宽高/x/y 与 anchorX/anchorY。 */
    fun stackChild(child: UiNode, density: Float): StackChildLayout {
        var width = MATCH_PARENT
        var height = WRAP_CONTENT
        var left = 0
        var top = 0
        var anchorX: Float? = null
        var anchorY: Float? = null
        if (child is UiNode.Styled) {
            if (child.widthDp != null) width = dp(child.widthDp, density)
            else if (child.anchorX != null) width = WRAP_CONTENT
            child.heightDp?.let { height = dp(it, density) }
            child.xDp?.let { left = dp(it, density) }
            child.yDp?.let { top = dp(it, density) }
            if (child.anchorX != null || child.anchorY != null) {
                anchorX = child.anchorX
                anchorY = child.anchorY
            }
        }
        return StackChildLayout(width, height, left, top, anchorX, anchorY)
    }

    /** 锚点定位：anchor 0=左/上、0.5=居中、1=右/下；null 时沿用 fallbackMargin。 */
    fun anchorOffset(parentSize: Int, childSize: Int, anchor: Float?, fallbackMargin: Int): Int {
        if (anchor == null) return fallbackMargin
        return ((parentSize - childSize).coerceAtLeast(0) * anchor.coerceIn(0f, 1f)).toInt()
    }
}

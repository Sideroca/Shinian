package com.sideroca.shinian.ui

/** 非容器 PageSpec 节点的纯 JVM 小规则（滑块/条件/Repeat/Action 文案与状态），不依赖 Android。 */
object UiPageNodeMath {
    fun sliderRange(min: Int, max: Int): Int = (max - min).coerceAtLeast(1)

    fun sliderProgress(value: Int, min: Int, max: Int): Int =
        (value - min).coerceIn(0, sliderRange(min, max))

    fun sliderValueAt(progress: Int, min: Int, max: Int): Int =
        min + progress.coerceIn(0, sliderRange(min, max))

    fun sliderLabel(title: String, value: Int, unit: String): String = "$title：$value$unit"

    fun conditionVisible(selected: Boolean?, whenSelected: Boolean): Boolean =
        (selected ?: false) == whenSelected

    fun repeatCount(override: Int?, count: Int): Int = (override ?: count).coerceAtLeast(1)

    fun actionLabel(nodeLabel: String, actionId: String, stateLabel: String?): String =
        stateLabel?.takeIf { it.isNotBlank() } ?: nodeLabel.ifBlank { actionId }

    fun actionEnabled(nodeEnabled: Boolean, stateEnabled: Boolean?): Boolean =
        nodeEnabled && (stateEnabled ?: true)

    fun actionAlpha(enabled: Boolean): Float = if (enabled) 1f else 0.4f
}

package com.sideroca.shinian.core.flow

/**
 * FlowRegion 与三档手绘纠正的单一真相接入：
 * - sourceStroke：原始手绘点，永不修改；
 * - correctionMode：当前生效档；
 * - rings：由 sourceStroke+mode 派生出的 effectiveRings，布局/命中/渲染/面积全部消费这一份；
 * - area：永远派生计算，不在 FlowRegion 里存死值。
 */
data class FlowRegionCorrectionResult(
    val region: FlowRegion,
    /** 完整纠正结果（含全部 components 供多连通块 UI 预览；region.rings 取主组件）。 */
    val sketch: CorrectedSketch
)

object FlowRegionCorrection {
    /**
     * 用 sourceStroke（缺省时取现有 rings 的主外环）按 mode 重建 effective rings。
     * 切换模式不动 sourceStroke；失败/自交返回 null，调用方保留上一合法状态。
     * 注意：一个 FlowRegion 只能表示单外环+洞；FILL 多连通块时取主组件（最大外环）并保留洞，
     * 完整多组件在正确的 `sketch.components` 里供 UI 预览/后续扩展。
     */
    fun correct(
        region: FlowRegion,
        mode: SketchCorrectionMode = region.correctionMode ?: SketchCorrectionMode.POLYGONIZE,
        options: SketchCorrectionOptions = SketchCorrectionOptions(),
        closed: Boolean = true
    ): FlowRegionCorrectionResult? {
        val source = region.sourceStroke ?: region.outer?.points ?: return null
        val sketch = SketchCorrection.correct(source, mode, options, closed) ?: return null
        if (sketch.selfIntersecting) return null
        val primary = sketch.components.firstOrNull() ?: return null
        val rings = listOf(primary.outer) + primary.holes
        val candidate = region.copy(
            rings = rings,
            sourceStroke = source,
            correctionMode = mode
        )
        val clean = FlowRegionGeometry.sanitize(candidate) ?: return null
        // 模式变化只改 effective rings；anchor/order/start/end 等保留，是否仍合法由布局 validate 报告
        return FlowRegionCorrectionResult(clean, sketch)
    }

    /** 新建区域：从原始手绘 stroke 按指定档生成 rings/source/mode。 */
    fun createFromStroke(
        id: String,
        pageIndex: Int,
        order: Int,
        sourceStroke: List<FlowPoint>,
        mode: SketchCorrectionMode,
        options: SketchCorrectionOptions = SketchCorrectionOptions(),
        regionMode: FlowRegionMode = FlowRegionMode.INDEPENDENT,
        referenceWidth: Float = 300f,
        closed: Boolean = true
    ): FlowRegionCorrectionResult? {
        val base = FlowRegion(
            id = id, pageIndex = pageIndex,
            rings = listOf(FlowRing(sourceStroke)),
            order = order, mode = regionMode, referenceWidth = referenceWidth,
            sourceStroke = sourceStroke, correctionMode = mode
        )
        val sketch = SketchCorrection.correct(sourceStroke, mode, options, closed) ?: return null
        if (sketch.selfIntersecting) return null
        val primary = sketch.components.firstOrNull() ?: return null
        val rings = listOf(primary.outer) + primary.holes
        val clean = FlowRegionGeometry.sanitize(base.copy(rings = rings)) ?: return null
        return FlowRegionCorrectionResult(clean, sketch)
    }

    /** 区域面积（派生计算）：外环减洞，按当前内容宽/referenceWidth 缩放 x。 */
    fun area(region: FlowRegion, scaleX: Float = 1f): Float =
        SketchCorrection.regionArea(region, scaleX)

    fun areaInContentWidth(region: FlowRegion, contentWidth: Float): Float {
        val sx = contentWidth / region.referenceWidth.coerceAtLeast(0.01f)
        return area(region, sx)
    }

    /** 当前区域点是否在 effectiveRings 内（缩放 x；洞排除）。 */
    fun contains(region: FlowRegion, x: Float, y: Float, scaleX: Float = 1f): Boolean =
        FlowRegionGeometry.contains(region, x, y, scaleX)
}

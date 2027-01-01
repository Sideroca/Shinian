package com.sideroca.shinian.core.flow

import com.sideroca.shinian.core.layout.TextMeasurer
import com.sideroca.shinian.core.layout.TextMetrics
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.min

/**
 * FlowRegion 的流向坐标系适配层（默认横排 identity 零变化）：
 * - 把页面几何 rings/anchors 映射到 flow 坐标 (u 主线, v 换行/换列)；
 * - 复用现有水平排版内核在 flow 空间排版，再把字形/行/光标等映射回页面坐标；
 * - 支持 FlowFrame 仿射（横排/竖排/斜向/剪切）与 FlowRibbonPath 圆柱带状 (s,t)。
 */
class FlowFrameSpace private constructor(
    val region: FlowRegion,
    val contentWidth: Float,
    val spec: FlowFrameSpec,
    val isIdentity: Boolean,
    val sx: Float,
    /** layout 专用 flow 空间 region（identity 时为原 region；非 identity 时 rings/anchors 已映射、referenceWidth=contentWidth）。 */
    val layoutRegion: FlowRegion,
    private val frame: FlowFrame?,
    private val ribbon: FlowRibbonPath?
) {
    val pageToFlowRaw: (Float, Float) -> FlowPoint? = { px, py ->
        if (isIdentity) FlowPoint(px, py)
        else if (ribbon != null) ribbon.project(FlowPoint(px, py))?.let { FlowPoint(it.s, it.t) }
        else frame?.toFlow(FlowPoint(px, py))
    }

    fun pageToFlow(pageX: Float, pageY: Float): FlowPoint? = pageToFlowRaw(pageX, pageY)

    fun flowToPage(u: Float, v: Float): FlowPoint {
        if (isIdentity) return FlowPoint(u, v)
        val rb = ribbon
        if (rb != null) {
            val p = rb.sample(u, v)
            if (p != null) return p.page
        }
        return frame?.toPage(u, v) ?: FlowPoint(u, v)
    }

    /** 页面主方向角（度，屏幕坐标正=顺时针）；ribbon 取该弧长切线角。 */
    fun tangentDeg(u: Float, v: Float): Float {
        if (isIdentity) return 0f
        val rb = ribbon
        if (rb != null) {
            val p = rb.sample(u, v)
            if (p != null) return Math.toDegrees(atan2(p.tangent.y.toDouble(), p.tangent.x.toDouble())).toFloat()
        }
        val ax = frame?.uAxis ?: return 0f
        return Math.toDegrees(atan2(ax.y.toDouble(), ax.x.toDouble())).toFloat()
    }

    /** 竖排字形保持直立：交换测量宽高（advance 沿列 = 原字形高度；列厚 = 原字宽），仍由 TextMeasurer 真测量。 */
    fun measurerFor(base: TextMeasurer): TextMeasurer =
        if (spec.isVertical) SwappedAxisMeasurer(base) else base

    /** 按 frame 的换行/换列坐标 v 取主线 u 方向可用区间（统一横排/竖排/斜向/ribbon）。 */
    fun spansAtV(v: Float): List<com.sideroca.shinian.core.layout.XSpan> =
        com.sideroca.shinian.core.flow.FlowRegionGeometry.spansAt(layoutRegion, v, 1f)

    fun containsFlow(u: Float, v: Float): Boolean =
        FlowRegionGeometry.contains(layoutRegion, u, v, 1f)

    fun mapLine(line: FlowLine): FlowLine {
        val mappedGlyphs = line.glyphs.map { mapGlyph(it, line) }
        val mappedRuns = line.runs.map { run ->
            val rg = run.glyphs.map { mapGlyph(it, line) }
            val centerV = line.y + line.height / 2f
            val sp = flowToPage(run.x0, centerV)
            val ep = flowToPage(run.x1, centerV)
            run.copy(
                pageStartX = sp.x, pageStartY = sp.y,
                pageEndX = ep.x, pageEndY = ep.y,
                directionDeg = tangentDeg((run.x0 + run.x1) / 2f, centerV),
                glyphs = rg
            )
        }
        val su = line.runs.firstOrNull()?.x0 ?: line.fallbackX
        val eu = line.runs.lastOrNull()?.x1 ?: line.fallbackRight.coerceAtLeast(line.fallbackX)
        val centerV = line.y + line.height / 2f
        val sp = flowToPage(su, centerV)
        val ep = flowToPage(eu, centerV)
        return line.copy(
            runs = mappedRuns, glyphs = mappedGlyphs,
            pageStartX = sp.x, pageStartY = sp.y,
            pageEndX = ep.x, pageEndY = ep.y,
            directionDeg = tangentDeg((su + eu) / 2f, centerV)
        )
    }

    private fun mapGlyph(g: FlowGlyphBox, line: FlowLine): FlowGlyphBox {
        val minAsc = line.glyphs.minOfOrNull { it.ascent } ?: -line.height
        val maxDesc = line.glyphs.maxOfOrNull { it.descent } ?: 0f
        val baselineV = line.y + (line.height - (maxDesc - minAsc)) / 2f - minAsc
        val u0 = g.x
        val u1 = g.x + g.width
        val v0 = baselineV + g.ascent
        val v1 = baselineV + g.descent
        val c0 = flowToPage(u0, v0)
        val c1 = flowToPage(u1, v0)
        val c2 = flowToPage(u0, v1)
        val c3 = flowToPage(u1, v1)
        val minX = min(min(c0.x, c1.x), min(c2.x, c3.x))
        val maxX = max(max(c0.x, c1.x), max(c2.x, c3.x))
        val minY = min(min(c0.y, c1.y), min(c2.y, c3.y))
        val maxY = max(max(c0.y, c1.y), max(c2.y, c3.y))
        val tangent = if (spec.glyphFollowPath) tangentDeg((u0 + u1) / 2f, (v0 + v1) / 2f) else 0f
        return g.copy(
            pageX = minX, pageY = minY,
            pageWidth = (maxX - minX).coerceAtLeast(0.01f),
            pageHeight = (maxY - minY).coerceAtLeast(0.01f),
            rotationDeg = g.rotationDeg + tangent
        )
    }

    fun mapCaret(c: FlowCaret): FlowCaret {
        if (isIdentity) {
            return c.copy(pageX = c.x, pageY = c.top, pageBottom = c.bottom, pageAngleDeg = 0f)
        }
        val centerV = (c.top + c.bottom) / 2f
        val p = flowToPage(c.x, centerV)
        return c.copy(
            pageX = p.x, pageY = p.y, pageBottom = p.y,
            pageAngleDeg = tangentDeg(c.x, centerV)
        )
    }

    companion object {
        private const val EPS = 1e-4f

        fun of(region: FlowRegion, contentWidth: Float): FlowFrameSpace {
            val rawSpec = region.flowFrame ?: FlowFrameSpec.HORIZONTAL_LTR
            val safeWidth = contentWidth.coerceAtLeast(0.01f)
            val sx = safeWidth / region.referenceWidth.coerceAtLeast(0.01f)
            // 横排默认（无 origin 偏移）完全走旧路径，零行为变化。
            val identity = rawSpec.preset == FlowFramePreset.HORIZONTAL_LTR &&
                abs(rawSpec.originX) < EPS && abs(rawSpec.originY) < EPS
            if (identity) {
                return FlowFrameSpace(
                    region, safeWidth, rawSpec, true, sx, region, null, null
                )
            }
            val origin = FlowPoint(rawSpec.originX * sx, rawSpec.originY)
            val frame: FlowFrame? = when (rawSpec.preset) {
                FlowFramePreset.HORIZONTAL_LTR -> FlowFrame(origin, FlowVec(1f, 0f), FlowVec(0f, 1f))
                FlowFramePreset.VERTICAL_LTR -> FlowFrame(origin, FlowVec(0f, 1f), FlowVec(1f, 0f))
                FlowFramePreset.VERTICAL_RTL -> FlowFrame(origin, FlowVec(0f, 1f), FlowVec(-1f, 0f))
                FlowFramePreset.ANGLED -> FlowFrame.angled(origin, rawSpec.angleDeg, rawSpec.shearDeg)
                FlowFramePreset.RIBBON -> null
            }
            val ribbonPath: FlowRibbonPath? = if (rawSpec.preset == FlowFramePreset.RIBBON &&
                rawSpec.ribbonCenterline.size >= 2
            ) {
                val pts = rawSpec.ribbonCenterline.map { FlowPoint(it.x * sx, it.y) }
                FlowRibbonPath(pts).takeIf { it.segments.isNotEmpty() }
            } else null
            val affineDegenerate = frame == null && ribbonPath == null
            val affineBad = frame != null && abs(frame.determinant) < 1e-4f
            if (affineDegenerate || affineBad) {
                // 非法/空 ribbon 或退化剪切：安全退回横排默认，不崩不丢字。
                return FlowFrameSpace(region, safeWidth, FlowFrameSpec.HORIZONTAL_LTR, true, sx, region, null, null)
            }
            fun rawFlow(px: Float, py: Float): FlowPoint? =
                if (ribbonPath != null) ribbonPath.project(FlowPoint(px, py))?.let { FlowPoint(it.s, it.t) }
                else frame!!.toFlow(FlowPoint(px, py))

            val scaledRings = region.rings.map { ring ->
                FlowRing(ring.points.map { p -> FlowPoint(p.x * sx, p.y) })
            }
            val flowRings = scaledRings.mapNotNull { ring ->
                val mapped = ring.points.mapNotNull { p -> rawFlow(p.x, p.y)?.let { FlowPoint(it.x, it.y) } }
                if (mapped.size >= 3) FlowRing(mapped) else null
            }
            if (flowRings.isEmpty() || flowRings.first().points.size < 3) {
                return FlowFrameSpace(region, safeWidth, FlowFrameSpec.HORIZONTAL_LTR, true, sx, region, null, null)
            }
            val flowAnchors = region.anchors.mapNotNull { a ->
                rawFlow(a.x * sx, a.y)?.let { f -> FlowAnchor(a.id, a.regionId, f.x, f.y, a.order) }
            }
            val layoutRegion = region.copy(
                rings = flowRings,
                order = region.order,
                mode = region.mode,
                start = null,
                end = null,
                nextIds = region.nextIds,
                markers = emptyList(),
                referenceWidth = safeWidth,
                anchors = flowAnchors,
                sourceStroke = null,
                correctionMode = null,
                flowFrame = null
            )
            return FlowFrameSpace(
                region, safeWidth, rawSpec, false, sx, layoutRegion, frame, ribbonPath
            )
        }
    }
}

/** 竖排测量适配：宽=原字形高度（沿列前进），ascent/descent=原字宽（列厚），不降画质仅坐标轴互换。 */
private class SwappedAxisMeasurer(private val base: TextMeasurer) : TextMeasurer {
    override fun base(fontSizePx: Float): TextMetrics {
        val m = base.base(fontSizePx)
        val adv = (m.descent - m.ascent).coerceAtLeast(1f)
        val cross = m.width.takeIf { it > 0.01f } ?: (fontSizePx * 0.5f).coerceAtLeast(1f)
        return TextMetrics(adv, -cross / 2f, cross / 2f)
    }

    override fun measure(codePoint: Int, fontSizePx: Float, style: com.sideroca.shinian.core.model.TextStyle): TextMetrics {
        val m = base.measure(codePoint, fontSizePx, style)
        val adv = (m.descent - m.ascent).coerceAtLeast(0.1f)
        val cross = m.width.coerceAtLeast(0.1f)
        return TextMetrics(adv, -cross / 2f, cross / 2f)
    }
}

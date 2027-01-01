package com.sideroca.shinian.core.model

import kotlin.math.cos
import kotlin.math.sin

/**
 * 手绘/预设媒体形状 → 统一 [MediaPlacement.footprint] 的唯一写入入口（纯 JVM）。
 *
 * 坐标口径（与 [MediaGeometry] 一致，避免第二套真相）：
 * - [MediaFootprint.rings] 始终是 **显示框**（[MediaGeometry.displayBox]）内的归一化 0..1 坐标；
 * - 页面手绘点属于页内坐标，按 [MediaGeometry.pageFootprint] 的视觉变换（显示框 → 绕占位框中心旋转 →
 *   `visualRotationScale` → 裁进占位框）反算回显示框归一化，先裁掉占位框外部分，再裁显示框；
 * - 只写 `MediaPlacement.footprint`，不改 x/y/width/height/占位覆盖/旋转，也不删除旧 `shape` /
 *   `customPolygonPoints` / `customShapePath` 字段（旧字段继续作兼容回退）；
 * - `crop` 参数为 null 时保留原 `placement.footprint?.crop`，显式传 `MediaCropRect()` 才重置；
 * - 洞/自交/退化统一交给 [MediaFootprint.sanitized]，非法返回 null 且不改 placement。
 */
object MediaClipShapeBinder {

    private fun usableBox(pl: MediaPlacement): Boolean {
        val disp = MediaGeometry.displayBox(pl)
        val occ = MediaGeometry.occupancyBox(pl)
        return pl.width.isFinite() && pl.height.isFinite() &&
            pl.occupancyWidth.isFinite() && pl.occupancyHeight.isFinite() &&
            disp.width > 0.01f && disp.height > 0.01f &&
            occ.width > 0.01f && occ.height > 0.01f &&
            pl.x.isFinite() && pl.y.isFinite()
    }

    private fun effectiveCrop(pl: MediaPlacement, crop: MediaCropRect?, fallback: MediaCropRect): MediaCropRect =
        crop ?: pl.footprint?.crop ?: fallback

    /**
     * 用预设替换 footprint（矩形/三角/圆/椭圆；POLYGON 返回 null）。
     * 保留占位框、显示位置/尺寸、旧 shape 字段与 crop（crop=null 时）。
     */
    fun applyPreset(
        placement: MediaPlacement,
        preset: MediaClipPreset,
        crop: MediaCropRect? = null
    ): MediaPlacement? {
        if (!usableBox(placement)) return null
        val fp = MediaClipShapeOps.preset(preset, effectiveCrop(placement, crop, MediaCropRect()))
            ?: return null
        return placement.copy(footprint = fp)
    }

    /** 归一化外轮廓 + 洞（0..1 相对显示框）→ 替换 footprint。 */
    fun applyNormalizedShape(
        placement: MediaPlacement,
        outer: List<MediaPoint>,
        holes: List<MediaRing> = emptyList(),
        crop: MediaCropRect? = null
    ): MediaPlacement? {
        if (!usableBox(placement)) return null
        val fp = MediaClipShapeOps.fromNormalized(
            outer, holes, effectiveCrop(placement, crop, MediaCropRect())
        ) ?: return null
        return placement.copy(footprint = fp)
    }

    /**
     * 多边形点编辑器输出（[MediaPolygonPoint] 归一化 0..1 相对显示框）→ 替换 footprint。
     * 支持凹多边形；至少 3 点且不退化/不自交，否则返回 null。
     */
    fun applyPolygonPoints(
        placement: MediaPlacement,
        points: List<MediaPolygonPoint>,
        holes: List<MediaRing> = emptyList(),
        crop: MediaCropRect? = null
    ): MediaPlacement? {
        if (points.size < 3) return null
        val outer = points.map { MediaPoint(it.x, it.y) }
        return applyNormalizedShape(placement, outer, holes, crop)
    }

    /** 页面坐标手绘外环/洞 → 生成合法归一化 footprint（不修改 placement）。 */
    fun footprintFromPageStroke(
        placement: MediaPlacement,
        outerPage: List<MediaPoint>,
        holesPage: List<List<MediaPoint>> = emptyList(),
        crop: MediaCropRect? = null
    ): MediaFootprint? {
        if (!usableBox(placement)) return null
        val occ = MediaGeometry.occupancyBox(placement)
        val disp = MediaGeometry.displayBox(placement)
        // 1) 先裁进占位框（可见媒体区域），避免画到框外还进 footprint。
        val clippedOuter = MediaClipShapeOps.clipRingToBox(outerPage, occ)
        if (clippedOuter.size < 3) return null
        val clippedHoles = holesPage
            .map { MediaClipShapeOps.clipRingToBox(it, occ) }
            .filter { it.size >= 3 }
        // 2) 逆旋转/逆 visualRotationScale：页面视觉点 → 显示框本地坐标。
        val localOuter = inverseVisualTransform(clippedOuter, placement, occ)
        val localHoles = clippedHoles.map { inverseVisualTransform(it, placement, occ) }
        // 3) 按显示框裁剪并归一化（洞/自交/退化由 sanitize 统一拒绝）。
        val effective = effectiveCrop(placement, crop, MediaCropRect())
        return MediaClipShapeOps.fromPageStroke(localOuter, disp, localHoles, effective)
    }

    /**
     * 页面坐标手绘外环/洞 → 替换 footprint。
     * 画到媒体（占位框）外会自动裁回；保留占位框与旧 shape 字段。
     */
    fun applyPageStroke(
        placement: MediaPlacement,
        outerPage: List<MediaPoint>,
        holesPage: List<List<MediaPoint>> = emptyList(),
        crop: MediaCropRect? = null
    ): MediaPlacement? {
        val fp = footprintFromPageStroke(placement, outerPage, holesPage, crop) ?: return null
        return placement.copy(footprint = fp)
    }

    /** 直接替换为已构造 footprint（sanitize 失败返回 null）；默认保留已有 crop。 */
    fun replaceFootprint(
        placement: MediaPlacement,
        footprint: MediaFootprint,
        crop: MediaCropRect? = null
    ): MediaPlacement? {
        if (!usableBox(placement)) return null
        val effCrop = effectiveCrop(placement, crop, footprint.crop)
        val clean = footprint.copy(crop = effCrop).sanitized() ?: return null
        return placement.copy(footprint = clean)
    }

    /** 清掉显式 footprint，回退旧 shape/customPolygonPoints 兼容读取；不改其他字段。 */
    fun clearFootprint(placement: MediaPlacement): MediaPlacement = placement.copy(footprint = null)

    /** 当前生效轮廓的外环（归一化 0..1），供旧多边形点编辑器读取并继续编辑。 */
    fun outerPolygonPoints(placement: MediaPlacement): List<MediaPolygonPoint> {
        val outer = MediaGeometry.footprintOf(placement).rings.firstOrNull()?.points
            ?: return MediaPolygonGeometry.defaultRect()
        if (outer.size < 3) return MediaPolygonGeometry.defaultRect()
        return outer.map { MediaPolygonPoint(it.x.coerceIn(0f, 1f), it.y.coerceIn(0f, 1f)) }
    }

    /**
     * 页面点逆变换回显示框本地坐标：
     * pagePoint = occCenter + fit * R(rotationDeg) * (displayPoint - occCenter)
     * displayPoint = occCenter + (1/fit) * R(-rotationDeg) * (pagePoint - occCenter)
     */
    private fun inverseVisualTransform(
        points: List<MediaPoint>,
        placement: MediaPlacement,
        occ: MediaBox
    ): List<MediaPoint> {
        val fit = MediaGeometry.visualRotationScale(placement).coerceAtLeast(0.01f)
        val deg = ((placement.rotationDeg % 360f) + 360f) % 360f
        if (kotlin.math.abs(deg) < 0.001f && kotlin.math.abs(fit - 1f) < 0.001f) return points
        val rad = Math.toRadians((-deg).toDouble())
        val c = cos(rad).toFloat()
        val s = sin(rad).toFloat()
        return points.map { p ->
            val vx = (p.x - occ.centerX) / fit
            val vy = (p.y - occ.centerY) / fit
            MediaPoint(
                occ.centerX + vx * c - vy * s,
                occ.centerY + vx * s + vy * c
            )
        }
    }
}

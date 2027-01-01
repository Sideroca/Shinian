package com.sideroca.shinian.core.ui

/**
 * 统一 Surface 解析结果（壁纸/纸张/卡片底/面板底等背景表面共用）。
 * 图像/纯色二选一；crop/focal 仅壁纸来源使用（UiWallpaperSpec）。
 */
data class UiSurfaceSpec(
    val source: String = "none", // override / descriptor / wallpaper / settings / theme / none
    val imagePath: String = "",
    val fillColor: Int? = null,
    val fit: UiImageFit = UiImageFit.FIT_CENTER,
    val alpha: Float = 1f,
    val visible: Boolean = true,
    val crop: List<Float>? = null,
    val focalX: Float = 0.5f,
    val focalY: Float = 0.5f,
    /** true=类似壁纸 COVER：按焦点裁切铺满（不等比留白）。 */
    val cover: Boolean = false
) {
    val hasContent: Boolean get() = visible && (imagePath.isNotBlank() || fillColor != null)

    companion object {
        val NONE = UiSurfaceSpec()
    }
}

/**
 * 统一 Surface 优先级（纯 JVM，多后端可复用）：
 * 1) 显式 surface override（UiPack.overrides[controlId].visual 的图片/填充）
 * 2) descriptor.defaultVisual
 * 3) UiPack.wallpapers[wallpaperKey]（实时读 pack，不等同于只导入时写 Settings 的旧路径）
 * 4) 调用方传入的 settingsWall（当前 Settings 壁纸的适配快照）
 * 5) themeFill（主题纸色/表面色）
 * 6) none
 */
object UiSurfaceResolver {
    fun resolve(
        pack: UiPack,
        controlId: String,
        descriptor: UiControlDescriptor? = null,
        wallpaperKey: String = "",
        settingsWall: UiWallpaperSpec? = null,
        themeFill: Int? = null
    ): UiSurfaceSpec {
        val desc = descriptor ?: pack.overrides[controlId]?.let {
            UiControlDescriptor(controlId = controlId, kind = UiControlKind.SURFACE, defaultHit = UiHitRegion(UiHitKind.NONE))
        }
        val registry = UiControlRegistry(
            descriptors = if (desc != null) mapOf(desc.controlId to desc) else emptyMap(),
            overrides = pack.overrides
        )
        val ov = pack.overrides[controlId]
        if (ov?.removed == true || ov?.hidden == true) {
            return UiSurfaceSpec(source = "override", visible = false)
        }
        val visual = registry.visual(controlId)
        if (visual != null && visual.visible) {
            val img = visual.normalImage
            val fill = visual.fillColor ?: visual.shapeStyle?.fillColor
            if (img.isNotBlank() || fill != null) {
                val patchNames = ov?.visual?.patchFieldNames().orEmpty()
                val fromOverride = patchNames.any {
                    it == "normalImage" || it == "fillColor" || it == "shapeStyle"
                }
                return UiSurfaceSpec(
                    source = if (fromOverride) "override" else "descriptor",
                    imagePath = img,
                    fillColor = fill,
                    fit = visual.fit,
                    alpha = visual.alpha,
                    visible = true
                )
            }
        } else if (visual != null && !visual.visible) {
            return UiSurfaceSpec(source = "override", visible = false)
        }
        val wall = if (wallpaperKey.isNotBlank()) pack.wallpapers[wallpaperKey] else null
        wall?.let { w -> fromWallpaper(w, "wallpaper")?.let { return it } }
        settingsWall?.let { w -> fromWallpaper(w, "settings")?.let { return it } }
        if (themeFill != null) {
            return UiSurfaceSpec(source = "theme", fillColor = themeFill)
        }
        return UiSurfaceSpec.NONE
    }

    private fun fromWallpaper(w: UiWallpaperSpec, source: String): UiSurfaceSpec? {
        if (w.path.isBlank()) return null
        val mode = w.fit.uppercase()
        val fit = when (mode) {
            "STRETCH" -> UiImageFit.STRETCH
            "TILE" -> UiImageFit.TILE
            "CONTAIN", "FIT_CENTER" -> UiImageFit.FIT_CENTER
            else -> UiImageFit.FIT_CENTER // COVER 由 crop/focal 信息交给渲染层裁切
        }
        return UiSurfaceSpec(
            source = source,
            imagePath = w.path,
            fit = fit,
            crop = w.crop,
            focalX = w.focalX,
            focalY = w.focalY,
            cover = mode == "COVER"
        )
    }
}

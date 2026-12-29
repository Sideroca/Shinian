package com.sideroca.shinian.core.ui

import org.json.JSONObject

/** Sprite Sheet 逐帧动画描述：一张图按 cols/rows 切帧，按 fps 播放。 */
data class UiSpriteSheetSpec(
    val image: String = "",
    val columns: Int = 1,
    val rows: Int = 1,
    /** 0 表示 cols*rows */
    val frameCount: Int = 0,
    val fps: Int = 12,
    val loop: Boolean = true,
    val startFrame: Int = 0,
    /** -1 表示 frameCount-1 */
    val endFrame: Int = -1
) {
    fun effectiveFrameCount(): Int = if (frameCount > 0) frameCount else (columns.coerceAtLeast(1) * rows.coerceAtLeast(1))

    fun toJson(): JSONObject = JSONObject().apply {
        put("image", image)
        put("columns", columns)
        put("rows", rows)
        put("frameCount", frameCount)
        put("fps", fps)
        put("loop", loop)
        put("startFrame", startFrame)
        put("endFrame", endFrame)
    }

    companion object {
        fun fromJson(o: JSONObject?): UiSpriteSheetSpec? {
            if (o == null) return null
            val img = o.optString("image", "")
            if (img.isBlank()) return null
            return UiSpriteSheetSpec(
                image = img,
                columns = o.optInt("columns", 1).coerceAtLeast(1),
                rows = o.optInt("rows", 1).coerceAtLeast(1),
                frameCount = o.optInt("frameCount", 0).coerceAtLeast(0),
                fps = o.optInt("fps", 12).coerceIn(1, 60),
                loop = o.optBoolean("loop", true),
                startFrame = o.optInt("startFrame", 0).coerceAtLeast(0),
                endFrame = o.optInt("endFrame", -1)
            )
        }
    }
}

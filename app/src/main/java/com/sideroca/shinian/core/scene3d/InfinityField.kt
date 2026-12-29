package com.sideroca.shinian.core.scene3d

import org.json.JSONObject

/**
 * ∞ 盒子阵列的一个槽位（纯 JVM 数据）。
 * 数据源：RhineLabFilm `assets/film/helix.json` → `/workspace/∞盒子阵列/infinity_slots.json` 的 142 槽。
 *
 * 坐标：film gate 像素量纲（+x 右、+y 上、+z 朝相机）；rotation 直接取原 quat，
 * 不要在渲染器里再转一次。使用时整体乘同一个 unitScale。
 */
data class InfinitySlot3D(
    val index: Int,
    val position: Vec3,
    val rotation: Quat,
    val widthPx: Float,
    val heightPx: Float,
    val phaseDeg: Float,
    val spinDegPerSec: Float
) {
    val aspect: Float get() = if (heightPx > 1e-6f) widthPx / heightPx else 1f
}

object InfinityField {
    /** 底模 archive-cassette 的原生尺寸（glb 单位）。 */
    const val MODEL_WIDTH = 5.01f
    const val MODEL_HEIGHT = 3.70f
    const val MODEL_DEPTH = 0.38f

    /** 解析 infinity_slots.json（`{ "slots": [...] }`；只依赖需要的字段）。 */
    fun parseSlots(json: String): List<InfinitySlot3D> {
        val arr = JSONObject(json).getJSONArray("slots")
        val out = ArrayList<InfinitySlot3D>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val pos = o.getJSONArray("pos")
            val q = o.getJSONArray("quat")
            val sz = o.getJSONArray("size_px")
            val quat = Quat(
                q.getDouble(0).toFloat(), q.getDouble(1).toFloat(),
                q.getDouble(2).toFloat(), q.getDouble(3).toFloat()
            ).normalized()
            out.add(
                InfinitySlot3D(
                    index = o.optInt("j", i),
                    position = Vec3(
                        pos.getDouble(0).toFloat(),
                        pos.getDouble(1).toFloat(),
                        pos.getDouble(2).toFloat()
                    ),
                    rotation = quat,
                    widthPx = sz.getDouble(0).toFloat(),
                    heightPx = sz.getDouble(1).toFloat(),
                    phaseDeg = o.optDouble("phase", 0.0).toFloat(),
                    spinDegPerSec = o.optDouble("spin_deg_per_s", -36.0).toFloat()
                )
            )
        }
        return out
    }

    /**
     * 槽位 → 统一 SceneObject3D。
     * - position 乘 unitScale；
     * - scale = (widthPx/5.01, heightPx/3.70, widthPx/5.01) × unitScale（厚度按宽度同比）；
     * - size = 底模原生 5.01×3.70×0.38（局部单位）。
     */
    fun toSceneObjects(
        slots: List<InfinitySlot3D>,
        unitScale: Float = 1f,
        idPrefix: String = "infinity:"
    ): List<SceneObject3D> = slots.map { s ->
        val sx = s.widthPx / MODEL_WIDTH * unitScale
        val sy = s.heightPx / MODEL_HEIGHT * unitScale
        SceneObject3D(
            id = idPrefix + s.index,
            transform = Transform3D(
                position = s.position * unitScale,
                rotationQuat = s.rotation,
                scale = Vec3(sx, sy, sx)
            ),
            size = Size3D(MODEL_WIDTH, MODEL_HEIGHT, MODEL_DEPTH),
            kind = "infinityBox"
        )
    }

    /** 直接组装 Scene3D（相机默认，调用方按需 copy）。 */
    fun toScene3D(
        slots: List<InfinitySlot3D>,
        unitScale: Float = 1f,
        camera: Camera3D = Camera3D(),
        id: String = "infinity"
    ): Scene3D = Scene3D(
        id = id,
        objects = toSceneObjects(slots, unitScale = unitScale),
        camera = camera
    )
}

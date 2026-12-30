package com.sideroca.shinian.core.scene3d

import kotlin.math.atan

/**
 * ∞ 盒子阵列的纯 JVM 组装层：
 *   InfinitySlot3D（142 槽）+ InfinityMotionSpec（运动规律）+ timeSec
 *   → Scene3D（带每帧四元数朝向）→ SceneFrame3D（SceneFrameBuilder3D 的裁剪/投影/排序）
 * 渲染后端（GLES/Vulkan）只消费 SceneFrame3D，不自己算运动/命中/层级。
 */
object InfinityScene {

    /** 原片 03:36 的 gate 机位：相机在 (0,0,6470) 看向原点；横向半视场 480/6470 ⇒ 按 aspect 换算 fovY。 */
    fun filmCamera(viewport: Viewport3D): Camera3D {
        val aspect = viewport.aspect.coerceAtLeast(1e-4f)
        val fovy = 2.0 * atan((480.0 / 6470.0) / aspect) * 180.0 / Math.PI
        return Camera3D(
            position = Vec3(0f, 0f, 6470f),
            target = Vec3.ZERO,
            fovYDeg = fovy.toFloat().coerceAtLeast(1f),
            near = 100f,
            far = 20000f,
            viewport = viewport
        )
    }

    /**
     * 某时刻的 142 个 SceneObject3D：
     * - position = 槽位原始位置 × unitScale；
     * - rotation = InfinityMotion.rotation(slot, timeSec, spec)（原片 spin + lean + 可选 float）；
     * - scale = (widthPx/5.01, heightPx/3.70, widthPx/5.01) × unitScale；
     * - size = 底模原生 5.01×3.70×0.38。
     */
    fun buildObjects(
        slots: List<InfinitySlot3D>,
        timeSec: Float,
        spec: InfinityMotionSpec = InfinityMotionSpec(),
        idOf: (InfinitySlot3D) -> String = { "infinity:${it.index}" }
    ): List<SceneObject3D> {
        val us = spec.unitScale
        return slots.map { s ->
            val sx = s.widthPx / InfinityField.MODEL_WIDTH * us
            val sy = s.heightPx / InfinityField.MODEL_HEIGHT * us
            SceneObject3D(
                id = idOf(s),
                transform = Transform3D(
                    position = s.position * us,
                    rotationQuat = InfinityMotion.rotation(s, timeSec, spec),
                    scale = Vec3(sx, sy, sx)
                ),
                size = Size3D(InfinityField.MODEL_WIDTH, InfinityField.MODEL_HEIGHT, InfinityField.MODEL_DEPTH),
                kind = "infinityBox"
            )
        }
    }

    fun buildScene(
        slots: List<InfinitySlot3D>,
        timeSec: Float = 0f,
        spec: InfinityMotionSpec = InfinityMotionSpec(),
        camera: Camera3D = filmCamera(Viewport3D(1920f, 1080f)),
        id: String = "infinity",
        idOf: (InfinitySlot3D) -> String = { "infinity:${it.index}" }
    ): Scene3D = Scene3D(
        id = id,
        objects = buildObjects(slots, timeSec, spec, idOf),
        camera = camera
    )

    /** 生成一帧给 SceneRenderer 的帧快照（视锥裁剪 + 投影 + 远→近排序）。 */
    fun buildFrame(
        slots: List<InfinitySlot3D>,
        timeSec: Float,
        spec: InfinityMotionSpec = InfinityMotionSpec(),
        camera: Camera3D = filmCamera(Viewport3D(1920f, 1080f)),
        viewport: Viewport3D = camera.viewport,
        contentKeyProvider: ((SceneObject3D) -> String)? = { "infinityBox" },
        id: String = "infinity"
    ): SceneFrame3D {
        val scene = buildScene(slots, timeSec, spec, camera, id)
        return SceneFrameBuilder3D.build(
            scene = scene,
            camera = camera.copy(viewport = viewport),
            viewport = viewport,
            timeSec = timeSec,
            cull = true,
            contentKeyProvider = contentKeyProvider
        )
    }
}

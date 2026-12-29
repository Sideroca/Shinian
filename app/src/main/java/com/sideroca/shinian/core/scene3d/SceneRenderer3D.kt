package com.sideroca.shinian.core.scene3d

/**
 * 正式 3D 渲染后端契约（纯 JVM，不依赖 Android/GL）。
 * 2D PageSpec 的 Android 后端与 3D/InfinityRenderer 都只消费核心生成的帧数据；
 * 原生实现（GLES/Vulkan）负责把 SceneFrame3D 画出来，不反向决定命中/层级/业务状态。
 */
data class SceneDrawItem3D(
    val objectId: String,
    val kind: String,
    val localToWorld: Mat4,
    val size: Size3D,
    val layer: Int = 0,
    val alpha: Float = 1f,
    /** 投影/排序结果（保留中心、8 角、视线深度，供卡片式渲染器直接绘制）；不可见时为 null。 */
    val projected: ProjectedSceneObject? = null,
    /** 应用层内容/纹理 key（由内容解析器按 objectId/kind 决定；核心不绑定 Android 资源）。 */
    val contentKey: String = ""
)

/** 一帧完整的 3D 场景快照：渲染器只按 items 顺序（远→近）绘制。 */
data class SceneFrame3D(
    val sceneId: String,
    val camera: Camera3D,
    val viewport: Viewport3D,
    val timeSec: Float = 0f,
    val items: List<SceneDrawItem3D> = emptyList()
)

/** 3D 渲染后端接口；Android GLES/Vulkan 或未来其他平台实现它。 */
interface SceneRenderer {
    fun render(frame: SceneFrame3D)

    /** 释放后端资源（纹理/缓冲/FBO 等）；宿主在 onDetachedFromWindow/onDestroy 调用。 */
    fun release()
}

/** 纯 JVM 帧构建：视锥裁剪 + 投影 + 远→近 & layer 排序，生成后端可消费的 SceneFrame3D。 */
object SceneFrameBuilder3D {
    fun build(
        scene: Scene3D,
        camera: Camera3D = scene.camera,
        viewport: Viewport3D = camera.viewport,
        timeSec: Float = 0f,
        cull: Boolean = true,
        contentKeyProvider: ((SceneObject3D) -> String)? = null
    ): SceneFrame3D {
        val visible = if (cull) Scene3DProjector.frustumCull(scene.objects, camera) else scene.objects.filter { it.visible }
        val byId = visible.associateBy { it.id }
        val projected = Scene3DProjector.projectObjects(visible, camera, cull = false)
        val items = projected.mapNotNull { p ->
            val obj = byId[p.objectId] ?: return@mapNotNull null
            SceneDrawItem3D(
                objectId = obj.id,
                kind = obj.kind,
                localToWorld = obj.localToWorld(),
                size = obj.size,
                layer = obj.layer,
                projected = p,
                contentKey = contentKeyProvider?.invoke(obj) ?: ""
            )
        }
        return SceneFrame3D(
            sceneId = scene.id,
            camera = camera.copy(viewport = viewport),
            viewport = viewport,
            timeSec = timeSec,
            items = items
        )
    }
}

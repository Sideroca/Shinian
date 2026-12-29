package com.sideroca.shinian.core.scene3d

/**
 * 纯 JVM 帧驱动：把 Scene3D + 相机 + 视口交给 SceneFrameBuilder3D 生成一帧，再交给 SceneRenderer。
 * 宿主（Android Choreographer/GL 线程）只在合适时机调用 draw；不在这里做 Android/GL 细节。
 */
class SceneRendererDriver3D(
    private val renderer: SceneRenderer
) {
    var frameCount: Long = 0L
        private set

    fun draw(
        scene: Scene3D,
        camera: Camera3D = scene.camera,
        viewport: Viewport3D = camera.viewport,
        timeSec: Float = 0f,
        cull: Boolean = true,
        contentKeyProvider: ((SceneObject3D) -> String)? = null
    ): SceneFrame3D {
        val frame = SceneFrameBuilder3D.build(
            scene = scene,
            camera = camera,
            viewport = viewport,
            timeSec = timeSec,
            cull = cull,
            contentKeyProvider = contentKeyProvider
        )
        renderer.render(frame)
        frameCount++
        return frame
    }

    fun release() {
        renderer.release()
    }
}

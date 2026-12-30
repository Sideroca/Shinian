package com.sideroca.shinian.infinity

import android.content.Context
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import com.sideroca.shinian.core.scene3d.Camera3D
import com.sideroca.shinian.core.scene3d.InfinityField
import com.sideroca.shinian.core.scene3d.InfinityMotion
import com.sideroca.shinian.core.scene3d.InfinityMotionSpec
import com.sideroca.shinian.core.scene3d.InfinityScene
import com.sideroca.shinian.core.scene3d.InfinitySlot3D
import com.sideroca.shinian.core.scene3d.Scene3D
import com.sideroca.shinian.core.scene3d.SceneFrameBuilder3D
import com.sideroca.shinian.core.scene3d.SceneObject3D
import com.sideroca.shinian.core.scene3d.Size3D
import com.sideroca.shinian.core.scene3d.Transform3D
import com.sideroca.shinian.core.scene3d.Vec3
import com.sideroca.shinian.core.scene3d.Viewport3D
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.cos
import kotlin.math.sin

/**
 * ∞ 宿主（GLSurfaceView.Renderer）：只做生命周期 / 触摸相机 / 每帧把 Scene3D → SceneFrame3D。
 * 真正的 GL 绘制在 [InfinitySceneRenderer]（实现 core/scene3d/SceneRenderer）。
 *
 * 分配优化：viewport / filmCamera / InfinityMotionSpec 只在表面或开关变化时重建；
 * 每槽的 position/scale/size 只算一次；SceneObject3D 列表用一个可复用的 ArrayList 填充。
 */
class InfinityRenderer(
    context: Context,
    contentTextures: SceneContentTextureProvider? = null
) : GLSurfaceView.Renderer {

    val slots: List<InfinitySlot3D> = loadSlots(context)
    private val sceneRenderer = InfinitySceneRenderer(context, contentTextures)

    @Volatile var lod: Int = LOD_LOW
    @Volatile var spinning: Boolean = true

    var fps: Double = 0.0
    var frameMs: Double = 0.0

    private var viewport = Viewport3D(1f, 1f)
    private var filmCamera: Camera3D = InfinityScene.filmCamera(viewport)
    private var spec = InfinityMotionSpec()

    private var yaw = 0f
    private var pitch = 0f
    private var dist = 6470f

    private var startNs = 0L
    private var frames = 0
    private var windowNs = 0L

    // 每槽静态数据（只算一次）
    private val slotIds = Array(slots.size) { "infinity:${slots[it].index}" }
    private val slotPos = Array(slots.size) { slots[it].position }
    private val slotScale = Array(slots.size) {
        val s = slots[it]
        val sx = s.widthPx / InfinityField.MODEL_WIDTH
        val sy = s.heightPx / InfinityField.MODEL_HEIGHT
        Vec3(sx, sy, sx)
    }
    private val modelSize = Size3D(InfinityField.MODEL_WIDTH, InfinityField.MODEL_HEIGHT, InfinityField.MODEL_DEPTH)
    private val objectScratch = ArrayList<SceneObject3D>(slots.size)

    val partCount: Int get() = sceneRenderer.partCount
    val activeTris: Int get() = sceneRenderer.trisPerBox * slots.size

    /** 释放 GL 资源（须在 GL 线程调用，宿主经 glView.queueEvent）。 */
    fun release() { sceneRenderer.release() }

    fun toggleLod(): Int {
        lod = if (lod == LOD_LOW) LOD_FULL else LOD_LOW
        return lod
    }

    fun toggleSpin(): Boolean {
        spinning = !spinning
        spec = spec.copy(spinEnabled = spinning)
        return spinning
    }

    fun orbit(dx: Float, dy: Float) {
        yaw -= dx * 0.004f          // 跟手：手指向左滑 → 模型向左转
        pitch = (pitch + dy * 0.004f).coerceIn(-1.2f, 1.2f)
    }

    fun zoom(factor: Float) {
        dist = (dist / factor).coerceIn(900f, 20000f)
    }

    fun resetView() {
        yaw = 0f; pitch = 0f; dist = 6470f
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        startNs = System.nanoTime()
        windowNs = startNs
        frames = 0
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewport = Viewport3D(width.coerceAtLeast(1).toFloat(), height.coerceAtLeast(1).toFloat())
        filmCamera = InfinityScene.filmCamera(viewport)
        GLES30.glViewport(0, 0, width, height)
    }

    override fun onDrawFrame(gl: GL10?) {
        val ns = System.nanoTime()
        if (startNs == 0L) startNs = ns
        val t = ((ns - startNs) / 1_000_000_000.0).toFloat()

        val cp = cos(pitch)
        val camera = filmCamera.copy(
            position = Vec3(dist * sin(yaw) * cp, dist * sin(pitch), dist * cos(yaw) * cp),
            target = Vec3.ZERO
        )

        objectScratch.clear()
        for (i in slots.indices) {
            objectScratch.add(
                SceneObject3D(
                    id = slotIds[i],
                    transform = Transform3D(
                        position = slotPos[i],
                        rotationQuat = InfinityMotion.rotation(slots[i], t, spec),
                        scale = slotScale[i]
                    ),
                    size = modelSize,
                    kind = "infinityBox"
                )
            )
        }
        val scene = Scene3D(id = "infinity", objects = objectScratch, camera = camera)
        val frame = SceneFrameBuilder3D.build(
            scene = scene,
            camera = camera,
            viewport = viewport,
            timeSec = t,
            cull = true,
            contentKeyProvider = { it.id }
        )

        sceneRenderer.lod = lod
        sceneRenderer.render(frame)

        frames++
        val dt = ns - windowNs
        if (dt >= 500_000_000L) {
            fps = frames * 1_000_000_000.0 / dt
            frameMs = dt / 1_000_000.0 / frames
            frames = 0
            windowNs = ns
        }
    }

    private fun loadSlots(context: Context): List<InfinitySlot3D> {
        val txt = context.assets.open("infinity/slots.json").use { it.readBytes().toString(Charsets.UTF_8) }
        return InfinityField.parseSlots(txt)
    }

    companion object {
        const val LOD_LOW = 0
        const val LOD_FULL = 1
    }
}

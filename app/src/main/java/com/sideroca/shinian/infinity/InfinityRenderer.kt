package com.sideroca.shinian.infinity

import android.content.Context
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import com.sideroca.shinian.core.scene3d.InfinityField
import com.sideroca.shinian.core.scene3d.InfinityMotionSpec
import com.sideroca.shinian.core.scene3d.InfinityScene
import com.sideroca.shinian.core.scene3d.InfinitySlot3D
import com.sideroca.shinian.core.scene3d.SceneFrameBuilder3D
import com.sideroca.shinian.core.scene3d.Vec3
import com.sideroca.shinian.core.scene3d.Viewport3D
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.cos
import kotlin.math.sin

/**
 * ∞ 宿主（GLSurfaceView.Renderer）：只做生命周期 / 触摸相机 / 每帧把 Scene3D → SceneFrame3D。
 * 真正的 GL 绘制在 [InfinitySceneRenderer]（实现 core/scene3d/SceneRenderer）。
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

    private var viewportW = 1
    private var viewportH = 1
    private var yaw = 0f
    private var pitch = 0f
    private var dist = 6470f

    private var startNs = 0L
    private var frames = 0
    private var windowNs = 0L

    val partCount: Int get() = sceneRenderer.partCount
    val activeTris: Int get() = sceneRenderer.trisPerBox * slots.size

    fun toggleLod(): Int {
        lod = if (lod == LOD_LOW) LOD_FULL else LOD_LOW
        return lod
    }

    fun toggleSpin(): Boolean {
        spinning = !spinning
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
        viewportW = width.coerceAtLeast(1)
        viewportH = height.coerceAtLeast(1)
        GLES30.glViewport(0, 0, viewportW, viewportH)
    }

    override fun onDrawFrame(gl: GL10?) {
        val ns = System.nanoTime()
        if (startNs == 0L) startNs = ns
        val t = ((ns - startNs) / 1_000_000_000.0).toFloat()

        val vp = Viewport3D(viewportW.toFloat(), viewportH.toFloat())
        val film = InfinityScene.filmCamera(vp)
        val cp = cos(pitch)
        val camPos = Vec3(dist * sin(yaw) * cp, dist * sin(pitch), dist * cos(yaw) * cp)
        val camera = film.copy(position = camPos, target = Vec3.ZERO)

        val spec = InfinityMotionSpec(spinEnabled = spinning)
        val scene = InfinityScene.buildScene(slots, t, spec, camera)
        val frame = SceneFrameBuilder3D.build(
            scene = scene,
            camera = camera,
            viewport = vp,
            timeSec = t,
            cull = true,
            contentKeyProvider = null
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

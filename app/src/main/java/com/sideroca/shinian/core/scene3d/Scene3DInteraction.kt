package com.sideroca.shinian.core.scene3d

enum class DragMode { ORBIT, PAN }

/**
 * 3D 场景交互状态（纯数据）：当前场景/相机、选中对象与最近命中、最近一次 portal 穿透结果。
 * 所有操作都返回新的不可变状态，便于撤销/测试；不依赖 Android View。
 */
data class Scene3DInteractionState(
    val scene: Scene3D,
    val sceneId: String = scene.id,
    val camera: Camera3D = scene.camera,
    val selectedObjectId: String? = null,
    val lastHit: RayHit? = null,
    val lastPortalTraversal: PortalTraversalResult? = null
)

/**
 * 纯 JVM 3D 交互控制器：
 * - 屏幕点击 → 射线 → Scene3DMath.hitTestScreen 选对象；
 * - 拖拽 orbit / pan；
 * - 缩放 dolly；
 * - 双击聚焦对象 target；
 * - 穿过 portal 后场景/相机映射。
 */
object Scene3DInteraction {

    const val DEFAULT_ORBIT_DEG_PER_PX = 0.25f

    fun initial(scene: Scene3D, camera: Camera3D = scene.camera): Scene3DInteractionState =
        Scene3DInteractionState(scene = scene.copy(camera = camera), sceneId = scene.id, camera = camera)

    fun rayAt(state: Scene3DInteractionState, screen: Vec2): Ray3 =
        state.camera.screenRay(screen)

    private fun sceneWithCamera(state: Scene3DInteractionState): Scene3D =
        state.scene.copy(id = state.sceneId, camera = state.camera)

    private fun withCamera(state: Scene3DInteractionState, camera: Camera3D): Scene3DInteractionState =
        state.copy(scene = sceneWithCamera(state).copy(camera = camera), camera = camera)

    /** 点击：命中最近对象则选中，点空白清空选中。 */
    fun tap(state: Scene3DInteractionState, screen: Vec2): Scene3DInteractionState {
        val hit = Scene3DMath.hitTestScreen(sceneWithCamera(state), screen)
        return state.copy(
            selectedObjectId = hit?.objectId,
            lastHit = hit
        )
    }

    /** 拖拽：orbit 以选中对象中心为 pivot（无选中则相机 target）；pan 按屏幕像素平移。 */
    fun drag(
        state: Scene3DInteractionState,
        mode: DragMode,
        dxPx: Float,
        dyPx: Float,
        orbitDegPerPx: Float = DEFAULT_ORBIT_DEG_PER_PX,
        orbitPivot: Vec3? = null
    ): Scene3DInteractionState = when (mode) {
        DragMode.ORBIT -> dragOrbit(state, dxPx, dyPx, orbitDegPerPx, orbitPivot)
        DragMode.PAN -> dragPan(state, dxPx, dyPx)
    }

    fun dragOrbit(
        state: Scene3DInteractionState,
        dxPx: Float,
        dyPx: Float,
        degPerPx: Float = DEFAULT_ORBIT_DEG_PER_PX,
        pivot: Vec3? = null
    ): Scene3DInteractionState {
        val selectedPivot = state.selectedObjectId
            ?.let { id -> state.scene.objects.firstOrNull { it.id == id } }
            ?.worldCenter()
        val p = pivot ?: selectedPivot ?: state.camera.target
        // 横向拖动改 yaw；向上拖动（dy<0）抬高相机（正 pitch）
        val cam = CameraController3D.orbit(
            state.camera,
            deltaYawDeg = dxPx * degPerPx,
            deltaPitchDeg = -dyPx * degPerPx,
            pivot = p
        )
        return withCamera(state, cam)
    }

    fun dragPan(
        state: Scene3DInteractionState,
        dxPx: Float,
        dyPx: Float
    ): Scene3DInteractionState {
        val cam = CameraController3D.panScreen(state.camera, dxPx, dyPx)
        return withCamera(state, cam)
    }

    /** 缩放：factor<1 拉近（dolly in），>1 拉远；底层走 CameraController3D.dollyByFactor。 */
    fun zoom(
        state: Scene3DInteractionState,
        factor: Float,
        minDistance: Float = 0.05f,
        maxDistance: Float = 1_000_000f
    ): Scene3DInteractionState {
        val cam = CameraController3D.dollyByFactor(state.camera, factor, minDistance, maxDistance)
        return withCamera(state, cam)
    }

    /** 滚轮/双指增量缩放：positive delta 拉近（factor = 1/(1+delta)），negative 拉远。 */
    fun zoomByDelta(
        state: Scene3DInteractionState,
        delta: Float,
        minDistance: Float = 0.05f,
        maxDistance: Float = 1_000_000f
    ): Scene3DInteractionState {
        val factor = 1f / (1f + delta).coerceAtLeast(0.05f)
        return zoom(state, factor, minDistance, maxDistance)
    }

    /** 双击：命中对象则把相机 target 聚焦到对象中心（位置不动），并选中该对象。 */
    fun doubleTap(state: Scene3DInteractionState, screen: Vec2): Scene3DInteractionState {
        val hit = Scene3DMath.hitTestScreen(sceneWithCamera(state), screen) ?: return state
        val obj = state.scene.objects.firstOrNull { it.id == hit.objectId } ?: return state
        val target = obj.worldCenter()
        val cam = CameraController3D.lookAt(state.camera, target)
        return withCamera(state, cam).copy(selectedObjectId = obj.id, lastHit = hit)
    }

    /**
     * 让一条射线穿过 portal 链：复用 PortalTraversal.traverse（深度上限/防环/相机映射），
     * 更新当前 sceneId/camera，清空选中与命中；未命中任何 portal 时原样返回。
     */
    fun portalThrough(
        state: Scene3DInteractionState,
        ray: Ray3,
        portalsByScene: Map<String, List<Portal>>,
        maxDepth: Int = 3
    ): Scene3DInteractionState {
        val result = PortalTraversal.traverse(
            PortalTraversalState(
                sceneId = state.sceneId,
                camera = state.camera,
                depth = 0,
                visitedPortalIds = emptyList()
            ),
            ray, portalsByScene, maxDepth
        )
        if (result.steps.isEmpty()) return state
        val cam = result.state.camera
        val moved = state.copy(
            sceneId = result.state.sceneId,
            camera = cam,
            scene = state.scene.copy(id = result.state.sceneId, camera = cam),
            selectedObjectId = null,
            lastHit = null,
            lastPortalTraversal = result
        )
        return moved
    }
}

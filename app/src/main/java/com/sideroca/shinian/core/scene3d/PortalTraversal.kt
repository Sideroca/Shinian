package com.sideroca.shinian.core.scene3d

/** portal 穿透状态：当前场景/相机、已穿透层数与已走过的 portal（防环）。 */
data class PortalTraversalState(
    val sceneId: String,
    val camera: Camera3D,
    val depth: Int = 0,
    val visitedPortalIds: List<String> = emptyList()
)

data class PortalTraversalStep(
    val portalId: String,
    val fromSceneId: String,
    val toSceneId: String,
    val depth: Int,
    val entryPointWorld: Vec3,
    val exitRay: Ray3,
    val camera: Camera3D?
)

data class PortalTraversalResult(
    val state: PortalTraversalState,
    val steps: List<PortalTraversalStep>,
    val stoppedByDepthLimit: Boolean
)

/**
 * portal 穿透状态机纯数据基础：递归深度上限、防环、入口/出口射线与相机映射草稿。
 * 只做数学/状态，不绑定渲染器或场景加载。
 */
object PortalTraversal {

    fun initialState(sceneId: String, camera: Camera3D): PortalTraversalState =
        PortalTraversalState(sceneId = sceneId, camera = camera)

    private fun unitRight(f: PortalFrame): Vec3 = f.right.normalizedOr(Vec3.UNIT_X)
    private fun unitUp(f: PortalFrame): Vec3 = f.up.normalizedOr(Vec3.UNIT_Y)

    /** 点从入口 portal 局部坐标到出口 portal 局部坐标（x/y 保持，法线方向取反）。 */
    fun mapPointThroughPortal(from: PortalFrame, to: PortalFrame, world: Vec3): Vec3 {
        val local = from.worldToLocal(world)
        return to.localToWorld(Vec3(local.x, local.y, -local.z))
    }

    fun mapDirectionThroughPortal(from: PortalFrame, to: PortalFrame, direction: Vec3): Vec3 {
        val lx = direction.dot(unitRight(from))
        val ly = direction.dot(unitUp(from))
        val lz = direction.dot(from.normal)
        return (unitRight(to) * lx + unitUp(to) * ly - to.normal * lz).normalized()
    }

    /** 相机穿过 portal 的草稿映射：位置/目标/up 都按 portal 局部坐标翻转法线方向。 */
    fun mapCameraThroughPortal(camera: Camera3D, from: PortalFrame, to: PortalFrame): Camera3D {
        val newPos = mapPointThroughPortal(from, to, camera.position)
        val newTarget = mapPointThroughPortal(from, to, camera.target)
        val newUp = mapDirectionThroughPortal(from, to, camera.up)
            .let { if (it.isZero()) to.up.normalizedOr(Vec3.UNIT_Y) else it }
        return camera.copy(position = newPos, target = newTarget, up = newUp)
    }

    /**
     * 从 state 用一条射线连续穿透多个 portal，最多 maxDepth 层。
     * 命中 portal 后切换到 targetSceneId，射线用 PortalMath.transition 的 exitRay；
     * 目标相机优先用 portal.targetCamera，否则按 portal frame→exitFrame 映射当前相机。
     */
    fun traverse(
        state: PortalTraversalState,
        ray: Ray3,
        portalsByScene: Map<String, List<Portal>>,
        maxDepth: Int = 3
    ): PortalTraversalResult {
        val limit = maxDepth.coerceAtLeast(0)
        val steps = ArrayList<PortalTraversalStep>()
        var curState = state
        var curRay = ray
        var stoppedByDepth = false
        val visited = state.visitedPortalIds.toMutableList()
        while (true) {
            if (curState.depth >= limit) {
                stoppedByDepth = PortalMath.intersect(
                    portalsByScene[curState.sceneId].orEmpty(), curRay
                ) != null
                break
            }
            val hit = PortalMath.intersect(portalsByScene[curState.sceneId].orEmpty(), curRay) ?: break
            if (hit.portal.id in visited) break
            val transition = PortalMath.transition(hit.portal, curRay) ?: break
            val exitFrame = hit.portal.exitFrame ?: hit.portal.frame
            val nextCamera = transition.targetCamera
                ?: mapCameraThroughPortal(curState.camera, hit.portal.frame, exitFrame)
            val nextDepth = curState.depth + 1
            visited.add(hit.portal.id)
            steps.add(PortalTraversalStep(
                portalId = hit.portal.id,
                fromSceneId = curState.sceneId,
                toSceneId = transition.targetSceneId,
                depth = nextDepth,
                entryPointWorld = transition.entryPointWorld,
                exitRay = transition.exitRay,
                camera = nextCamera
            ))
            curState = PortalTraversalState(
                sceneId = transition.targetSceneId,
                camera = nextCamera,
                depth = nextDepth,
                visitedPortalIds = visited.toList()
            )
            curRay = transition.exitRay
        }
        return PortalTraversalResult(curState, steps, stoppedByDepth)
    }
}

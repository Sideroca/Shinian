package com.sideroca.shinian.core.scene3d

import kotlin.math.abs

/**
 * 传送门矩形框（局部平面 z=0，x 向右、y 向上、normal=right×up）。
 * 宽高以中心对称：x∈[-width/2,width/2], y∈[-height/2,height/2]。
 * 用于未来首页卡片房间/无限画布 3D 的 portal 接口草稿；纯数据/数学。
 */
data class PortalFrame(
    val origin: Vec3 = Vec3.ZERO,
    val right: Vec3 = Vec3.UNIT_X,
    val up: Vec3 = Vec3.UNIT_Y,
    val width: Float = 2f,
    val height: Float = 2f
) {
    private val rightN: Vec3 get() = right.normalizedOr(Vec3.UNIT_X)
    private val upN: Vec3 get() = up.normalizedOr(Vec3.UNIT_Y)
    val normal: Vec3 get() = rightN.cross(upN).normalizedOr(Vec3.UNIT_Z)

    fun localToWorld(local: Vec3): Vec3 =
        origin + rightN * local.x + upN * local.y + normal * local.z

    fun localToWorld(local: Vec2): Vec3 = origin + rightN * local.x + upN * local.y

    /** 世界点 → portal 局部坐标（x右/y上/z沿 normal）。 */
    fun worldToLocal(world: Vec3): Vec3 {
        val d = world - origin
        return Vec3(d.dot(rightN), d.dot(upN), d.dot(normal))
    }

    fun contains(world: Vec3, eps: Float = 1e-3f): Boolean {
        val local = worldToLocal(world)
        return abs(local.z) <= eps &&
            abs(local.x) <= width * 0.5f && abs(local.y) <= height * 0.5f
    }

    /** 射线与 portal 平面求交；返回 t（仅 t>0 且落矩形内）。 */
    fun rayIntersect(ray: Ray3): Float? {
        val n = normal
        val denom = ray.direction.dot(n)
        if (abs(denom) < 1e-7f) return null
        val t = (origin - ray.origin).dot(n) / denom
        if (t <= 1e-5f) return null
        val p = ray.pointAt(t)
        return if (contains(p)) t else null
    }
}

/** 传送门接口草稿：目标场景/到达相机/可选出入口框。 */
interface Portal {
    val id: String
    val frame: PortalFrame
    val targetSceneId: String
    val targetCamera: Camera3D? get() = null
    val exitFrame: PortalFrame? get() = null
}

data class PortalLink(
    override val id: String,
    override val frame: PortalFrame,
    override val targetSceneId: String,
    override val targetCamera: Camera3D? = null,
    override val exitFrame: PortalFrame? = null
) : Portal

data class PortalHit(
    val portal: Portal,
    val distance: Float,
    val worldPoint: Vec3,
    val localPoint: Vec2
)

data class PortalTransition(
    val portalId: String,
    val targetSceneId: String,
    val targetCamera: Camera3D?,
    val entryPointWorld: Vec3,
    val exitRay: Ray3
)

/** Portal 数学工具：最近 portal 命中 + 入口/出口坐标系射线映射草稿。 */
object PortalMath {

    fun intersect(portals: List<Portal>, ray: Ray3): PortalHit? {
        var best: PortalHit? = null
        for (p in portals) {
            val t = p.frame.rayIntersect(ray) ?: continue
            if (best == null || t < best.distance) {
                val world = ray.pointAt(t)
                best = PortalHit(p, t, world, Vec2(p.frame.worldToLocal(world).x, p.frame.worldToLocal(world).y))
            }
        }
        return best
    }

    /**
     * 把一条射线从入口 portal 的局部坐标映射到出口 portal 的局部坐标：
     * 位置按 from.frame 局部 x/y 落到 to.frame 平面，方向保持 x/y、法线分量取反（进→出）。
     * 这是接口草稿，足够让上层先接 portal 传送/相机切场景，不绑定渲染器。
     */
    fun mapRay(from: PortalFrame, to: PortalFrame, ray: Ray3): Ray3 {
        val originLocal = from.worldToLocal(ray.origin)
        val dirLocal = Vec3(
            ray.direction.dot(from.right.normalizedOr(Vec3.UNIT_X)),
            ray.direction.dot(from.up.normalizedOr(Vec3.UNIT_Y)),
            ray.direction.dot(from.normal)
        )
        val newOrigin = to.localToWorld(Vec3(originLocal.x, originLocal.y, 0f))
        val newDir = (to.right.normalizedOr(Vec3.UNIT_X) * dirLocal.x +
            to.up.normalizedOr(Vec3.UNIT_Y) * dirLocal.y -
            to.normal * dirLocal.z).normalized()
        return Ray3(newOrigin, newDir)
    }

    fun transition(portal: Portal, ray: Ray3): PortalTransition? {
        val t = portal.frame.rayIntersect(ray) ?: return null
        val entry = ray.pointAt(t)
        val exitFrame = portal.exitFrame ?: portal.frame
        val exitRay = mapRay(portal.frame, exitFrame, ray)
        return PortalTransition(
            portalId = portal.id,
            targetSceneId = portal.targetSceneId,
            targetCamera = portal.targetCamera,
            entryPointWorld = entry,
            exitRay = exitRay
        )
    }
}

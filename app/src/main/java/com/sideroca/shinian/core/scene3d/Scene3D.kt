package com.sideroca.shinian.core.scene3d

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** 物体三轴尺寸（局部空间，卡片薄盒 depth 很小）。 */
data class Size3D(val width: Float = 1f, val height: Float = 1f, val depth: Float = 0.05f) {
    val halfExtents: Vec3 get() = Vec3(width * 0.5f, height * 0.5f, depth * 0.5f)
}

/**
 * 3D 位姿：位置 + 欧拉角（度，Y→X→Z 顺序）+ 缩放。
 * localToWorld = T * Ry * Rx * Rz * S；不依赖任何 Android 类。
 */
data class Transform3D(
    val position: Vec3 = Vec3.ZERO,
    val rotationDeg: Vec3 = Vec3.ZERO,
    val scale: Vec3 = Vec3(1f, 1f, 1f),
    /**
     * 四元数朝向（可空）。非空时优先于 [rotationDeg]；
     * 数据边界（如 infinity_slots.json）直接写这里，不再让各渲染器重复转换。
     * 约定与 rotationDeg 一致：fromEulerDeg(x,y,z) = Ry(y)*Rx(x)*Rz(z)。
     */
    val rotationQuat: Quat? = null
) {
    /** 有效朝向（四元数优先，否则由欧拉角转）。 */
    fun rotation(): Quat =
        rotationQuat ?: Quat.fromEulerDeg(rotationDeg.x, rotationDeg.y, rotationDeg.z)

    fun localToWorld(): Mat4 =
        Mat4.translation(position) *
            rotation().toMat4() *
            Mat4.scale(scale)

    fun worldToLocal(): Mat4? = localToWorld().inverse()
}

/**
 * 场景里的一个对象（首页 3D 卡片 / 无限画布 3D 文章块 / 档案盒等）。
 * 局部盒以原点为中心，范围 [-w/2,w/2]×[-h/2,h/2]×[-d/2,d/2]。
 * layer 作为 2 楼/层高排序预留（命中同距离时高层优先）。
 */
data class SceneObject3D(
    val id: String,
    val transform: Transform3D = Transform3D(),
    val size: Size3D = Size3D(),
    val layer: Int = 0,
    val visible: Boolean = true,
    val kind: String = "card"
) {
    fun worldCenter(): Vec3 = transform.position
    fun localToWorld(): Mat4 = transform.localToWorld()
    fun worldToLocal(): Mat4? = transform.worldToLocal()
}

data class Scene3D(
    val id: String = "main",
    val objects: List<SceneObject3D> = emptyList(),
    val camera: Camera3D = Camera3D(),
    val portals: List<Portal> = emptyList()
)

data class RayHit(
    val objectId: String,
    val distance: Float,
    val worldPoint: Vec3,
    val localPoint: Vec3,
    val layer: Int = 0
)

/**
 * 纯 JVM 场景数学：射线-有向盒命中、屏幕命中、按相机深度排序。
 * 透视/正交相机共用同一套世界→屏幕/屏幕→射线链；无 Android View 依赖。
 */
object Scene3DMath {

    /** 世界射线 → 对象局部盒 slab 检测；返回沿射线方向的 t（对象在相机后方返回 null）。 */
    fun rayIntersectObject(obj: SceneObject3D, ray: Ray3): RayHit? {
        if (!obj.visible) return null
        val inv = obj.transform.worldToLocal() ?: return null
        val o = inv.mapPoint(ray.origin)
        val d = inv.mapDirection(ray.direction)
        val h = obj.size.halfExtents
        var tMin = 0f
        var tMax = Float.MAX_VALUE

        fun slab(origin: Float, dir: Float, half: Float): Boolean {
            if (abs(dir) < 1e-8f) {
                return origin >= -half && origin <= half
            }
            var t1 = (-half - origin) / dir
            var t2 = (half - origin) / dir
            if (t1 > t2) { val tmp = t1; t1 = t2; t2 = tmp }
            tMin = max(tMin, t1)
            tMax = min(tMax, t2)
            return tMin <= tMax
        }

        if (!slab(o.x, d.x, h.x)) return null
        if (!slab(o.y, d.y, h.y)) return null
        if (!slab(o.z, d.z, h.z)) return null
        if (tMax < 0f) return null
        val t = if (tMin >= 0f) tMin else tMax
        val worldPoint = ray.pointAt(t)
        val localPoint = ray.pointAt(t).let { wp ->
            // 用同一线性变换的局部坐标（避免重复除法）
            o + d * t
        }
        return RayHit(obj.id, t, worldPoint, localPoint, obj.layer)
    }

    /** 所有可见对象中最近命中；距离相同（或近似）时 layer 高者优先，再按列表顺序。 */
    fun hitTest(objects: List<SceneObject3D>, ray: Ray3): RayHit? {
        var best: RayHit? = null
        var bestIndex = Int.MAX_VALUE
        objects.forEachIndexed { index, obj ->
            val hit = rayIntersectObject(obj, ray) ?: return@forEachIndexed
            val cur = best
            if (cur == null ||
                hit.distance < cur.distance - 1e-4f ||
                (abs(hit.distance - cur.distance) <= 1e-4f && (hit.layer > cur.layer ||
                    (hit.layer == cur.layer && index < bestIndex)))
            ) {
                best = hit
                bestIndex = index
            }
        }
        return best
    }

    fun hitTest(scene: Scene3D, ray: Ray3): RayHit? = hitTest(scene.objects, ray)

    /** 屏幕点命中（透视/正交都通过 Camera3D.screenRay 统一）。 */
    fun hitTestScreen(scene: Scene3D, screen: Vec2): RayHit? =
        hitTest(scene, scene.camera.screenRay(screen))

    /** 对象中心在相机里的深度（正数；越小越近）；相机后方可能为负。 */
    fun viewDepth(obj: SceneObject3D, camera: Camera3D): Float {
        val view = camera.viewMatrix().mapPoint(obj.worldCenter())
        return -view.z
    }

    /** 画家算法基础：远→近排序（同深度按 layer 升序、输入顺序稳定）。 */
    fun sortFarToNear(objects: List<SceneObject3D>, camera: Camera3D): List<SceneObject3D> {
        return objects.withIndex().sortedWith(
            compareByDescending<IndexedValue<SceneObject3D>> { viewDepth(it.value, camera) }
                .thenBy { it.value.layer }
                .thenBy { it.index }
        ).map { it.value }
    }

    /** 近→远排序（命中/拾取优先级参考）。 */
    fun sortNearToFar(objects: List<SceneObject3D>, camera: Camera3D): List<SceneObject3D> =
        objects.withIndex().sortedWith(
            compareBy<IndexedValue<SceneObject3D>> { viewDepth(it.value, camera) }
                .thenByDescending { it.value.layer }
                .thenBy { it.index }
        ).map { it.value }
}

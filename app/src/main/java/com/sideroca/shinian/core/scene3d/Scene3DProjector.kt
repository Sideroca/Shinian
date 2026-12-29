package com.sideroca.shinian.core.scene3d

import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.math.tan

/** 单个可绘制对象的投影结果（屏幕中心 + 8 角屏幕点 + 相机深度）。 */
data class ProjectedSceneObject(
    val objectId: String,
    val center: ProjectedPoint,
    val corners: List<Vec2>,
    val viewDepth: Float,
    val layer: Int,
    val kind: String
)

/**
 * 批量投影 + 视锥裁剪辅助：输出远→近可绘制对象列表。
 * 用包围球做保守视锥裁剪（透视按当前深度可见半宽/半高，正交按 orthoHeight），
 * 不修改 SceneObject3D/Camera3D，也不依赖 Android。
 */
object Scene3DProjector {

    /** 对象局部 8 个角的世界坐标（按 ±halfExtents）。 */
    fun worldCorners(obj: SceneObject3D): List<Vec3> {
        val h = obj.size.halfExtents
        val m = obj.localToWorld()
        val out = ArrayList<Vec3>(8)
        for (sx in intArrayOf(-1, 1)) for (sy in intArrayOf(-1, 1)) for (sz in intArrayOf(-1, 1)) {
            out.add(m.mapPoint(Vec3(h.x * sx, h.y * sy, h.z * sz)))
        }
        return out
    }

    /** 包围球半径：局部半对角线 × 最大轴缩放（旋转不影响球）。 */
    fun boundingRadius(obj: SceneObject3D): Float {
        val h = obj.size.halfExtents
        val localRadius = sqrt(h.x * h.x + h.y * h.y + h.z * h.z)
        val s = obj.transform.scale
        val maxScale = maxOf(abs(s.x), abs(s.y), abs(s.z))
        return localRadius * maxScale
    }

    fun isInFrustum(obj: SceneObject3D, camera: Camera3D): Boolean {
        if (!obj.visible) return false
        val view = camera.viewMatrix().mapPoint(obj.worldCenter())
        val depth = -view.z
        val radius = boundingRadius(obj)
        if (depth + radius < camera.near) return false
        if (depth - radius > camera.far) return false
        val z = depth.coerceAtLeast(1e-3f)
        val aspect = camera.viewport.aspect.coerceAtLeast(1e-4f)
        return when (camera.mode) {
            ProjectionMode.PERSPECTIVE -> {
                val fov = camera.fovYDeg.coerceIn(1f, 179f)
                val halfH = z * tan(Math.toRadians(fov * 0.5).toDouble()).toFloat()
                val halfW = halfH * aspect
                if (abs(view.x) - radius > halfW) return false
                if (abs(view.y) - radius > halfH) return false
                true
            }
            ProjectionMode.ORTHOGRAPHIC -> {
                val halfH = camera.orthoHeight.coerceAtLeast(1e-4f) * 0.5f
                val halfW = halfH * aspect
                abs(view.x) - radius <= halfW && abs(view.y) - radius <= halfH
            }
        }
    }

    fun frustumCull(objects: List<SceneObject3D>, camera: Camera3D): List<SceneObject3D> =
        objects.filter { isInFrustum(it, camera) }

    /** 单对象投影：中心必须在相机前方；角点取所有在相机前方的投影点。 */
    fun projectObject(obj: SceneObject3D, camera: Camera3D): ProjectedSceneObject? {
        if (!obj.visible) return null
        val center = camera.project(obj.worldCenter()) ?: return null
        val corners = worldCorners(obj).mapNotNull { camera.project(it)?.screen }
        return ProjectedSceneObject(
            objectId = obj.id,
            center = center,
            corners = corners,
            viewDepth = center.viewDepth,
            layer = obj.layer,
            kind = obj.kind
        )
    }

    /** 批量投影并按相机深度远→近（同深度 layer 升序、id 稳定）。 */
    fun projectObjects(
        objects: List<SceneObject3D>,
        camera: Camera3D,
        cull: Boolean = true
    ): List<ProjectedSceneObject> {
        val source = if (cull) objects.filter { isInFrustum(it, camera) } else objects
        return source.mapNotNull { projectObject(it, camera) }.sortedWith(
            compareByDescending<ProjectedSceneObject> { it.viewDepth }
                .thenBy { it.layer }
                .thenBy { it.objectId }
        )
    }

    fun projectScene(
        scene: Scene3D,
        camera: Camera3D = scene.camera,
        cull: Boolean = true
    ): List<ProjectedSceneObject> = projectObjects(scene.objects, camera, cull)
}

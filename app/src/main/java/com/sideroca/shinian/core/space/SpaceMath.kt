package com.sideroca.shinian.core.space

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** 二维点/向量（文章本地坐标、世界坐标或屏幕坐标，含义由使用位置决定）。 */
data class Vec2(val x: Float, val y: Float)

/**
 * 纯二维仿射变换（旋转/缩放/平移，不含透视）。
 * 约定：compose(other) = 先应用 other，再应用 this（矩阵左乘）。
 * 未来球面/立方体需要曲面/投影层，但文章块与相机的平面变换都走这套。
 */
data class Affine2D(
    val m00: Float, val m01: Float,
    val m10: Float, val m11: Float,
    val tx: Float, val ty: Float
) {
    fun map(p: Vec2): Vec2 = Vec2(
        m00 * p.x + m01 * p.y + tx,
        m10 * p.x + m11 * p.y + ty
    )

    fun map(x: Float, y: Float): Vec2 = map(Vec2(x, y))

    /** 先 apply other，再 apply this。 */
    fun compose(other: Affine2D): Affine2D = Affine2D(
        m00 = m00 * other.m00 + m01 * other.m10,
        m01 = m00 * other.m01 + m01 * other.m11,
        m10 = m10 * other.m00 + m11 * other.m10,
        m11 = m10 * other.m01 + m11 * other.m11,
        tx = m00 * other.tx + m01 * other.ty + tx,
        ty = m10 * other.tx + m11 * other.ty + ty
    )

    fun inverse(): Affine2D? {
        val det = m00 * m11 - m01 * m10
        if (abs(det) < 1e-7f) return null
        val i00 = m11 / det
        val i01 = -m01 / det
        val i10 = -m10 / det
        val i11 = m00 / det
        return Affine2D(
            m00 = i00, m01 = i01, m10 = i10, m11 = i11,
            tx = -(i00 * tx + i01 * ty),
            ty = -(i10 * tx + i11 * ty)
        )
    }

    companion object {
        fun identity(): Affine2D = Affine2D(1f, 0f, 0f, 1f, 0f, 0f)
        fun translation(dx: Float, dy: Float): Affine2D = Affine2D(1f, 0f, 0f, 1f, dx, dy)
        fun scale(sx: Float, sy: Float): Affine2D = Affine2D(sx, 0f, 0f, sy, 0f, 0f)
        fun rotationDeg(deg: Float): Affine2D {
            val r = Math.toRadians(deg.toDouble())
            val c = cos(r).toFloat()
            val s = sin(r).toFloat()
            return Affine2D(c, -s, s, c, 0f, 0f)
        }
    }
}

/** 一篇文章在无限画布上的块级摆放（不改变文章内部排版/媒体本地坐标）。 */
data class ArticleBlockTransform(
    val x: Float = 0f,
    val y: Float = 0f,
    val scaleX: Float = 1f,
    val scaleY: Float = 1f,
    val rotationDeg: Float = 0f
) {
    /** 文章本地坐标 → 世界坐标：平移 ∘ 旋转 ∘ 缩放。 */
    fun localToWorld(): Affine2D =
        Affine2D.translation(x, y)
            .compose(Affine2D.rotationDeg(rotationDeg))
            .compose(Affine2D.scale(scaleX, scaleY))
}

/**
 * 镜头状态：世界坐标中的观察中心、缩放、旋转。
 * pitch/yaw 为未来球面/立方体预留，当前平面变换不使用。
 */
data class CameraState(
    val centerX: Float = 0f,
    val centerY: Float = 0f,
    val zoom: Float = 1f,
    val rotationDeg: Float = 0f,
    val pitchDeg: Float = 0f,
    val yawDeg: Float = 0f
)

data class Viewport(val width: Float, val height: Float)

/**
 * 统一坐标链：
 * 文章本地坐标 → 块变换 → 世界坐标 → 相机视图 → 屏幕；
 * 以及严格逆变换（触摸/点击屏幕 → 文章本地坐标）。
 */
object SpaceChain {

    fun blockLocalToWorld(block: ArticleBlockTransform): Affine2D = block.localToWorld()

    /** 世界坐标 → 屏幕坐标：平移(-相机中心) → 缩放(zoom) → 旋转(-相机旋转) → 平移到视口中心。 */
    fun worldToView(camera: CameraState, viewport: Viewport): Affine2D {
        val zoom = camera.zoom.coerceAtLeast(0.0001f)
        return Affine2D.translation(viewport.width / 2f, viewport.height / 2f)
            .compose(Affine2D.rotationDeg(-camera.rotationDeg))
            .compose(Affine2D.scale(zoom, zoom))
            .compose(Affine2D.translation(-camera.centerX, -camera.centerY))
    }

    fun articleToScreen(
        block: ArticleBlockTransform,
        camera: CameraState,
        viewport: Viewport
    ): Affine2D = worldToView(camera, viewport).compose(block.localToWorld())

    fun screenToArticle(
        block: ArticleBlockTransform,
        camera: CameraState,
        viewport: Viewport
    ): Affine2D? = articleToScreen(block, camera, viewport).inverse()
}

package com.sideroca.shinian

/**
 * 画布变换的纯数学层。
 *
 * 只做四件事：消毒、边界夹取、焦点缩放、屏幕/画布坐标换算。
 * 不依赖 Android View，所以可以在 JVM 上直接测——这是把 MainActivity 里
 * 那堆 scale/tx/ty 公式抽出来的第一步。
 */
object CanvasMath {

    data class Bounds(val left: Float, val top: Float, val right: Float, val bottom: Float) {
        val width: Float get() = (right - left).coerceAtLeast(0f)
        val height: Float get() = (bottom - top).coerceAtLeast(0f)
    }

    data class State(val scale: Float, val tx: Float, val ty: Float)

    fun sanitize(s: State, minScale: Float, maxScale: Float): State {
        val scale = if (s.scale.isFinite()) s.scale.coerceIn(minScale, maxScale) else 1f
        val tx = if (s.tx.isFinite()) s.tx else 0f
        val ty = if (s.ty.isFinite()) s.ty else 0f
        return State(scale, tx, ty)
    }

    /**
     * 边界夹取：
     *  · 纸面至少留 [keep] 在视野内；
     *  · 内容包围盒也至少留 [keep] 在视野内（防止“笔记找不到”）。
     *
     * @param paperW/paperH 纸面在屏幕上的尺寸（已乘 scale）
     * @param content 画布坐标下的内容包围盒；null 表示没有内容
     */
    fun clamp(
        state: State,
        viewW: Float,
        viewH: Float,
        paperW: Float,
        paperH: Float,
        keep: Float,
        minScale: Float,
        maxScale: Float,
        content: Bounds?
    ): State {
        if (viewW <= 0f || viewH <= 0f) return sanitize(state, minScale, maxScale)
        var s = sanitize(state, minScale, maxScale)
        var tx = s.tx
        var ty = s.ty

        val pW = if (paperW.isFinite()) paperW.coerceAtLeast(0f) else 0f
        val pH = if (paperH.isFinite()) paperH.coerceAtLeast(0f) else 0f
        val minX = keep - pW
        val maxX = viewW - keep
        tx = if (minX <= maxX) tx.coerceIn(minX, maxX) else (viewW - pW) / 2f
        val minY = keep - pH
        val maxY = viewH - keep
        ty = if (minY <= maxY) ty.coerceIn(minY, maxY) else (viewH - pH) / 2f

        if (content != null && content.width >= 0f && content.height >= 0f) {
            val left = content.left * s.scale + tx
            val right = content.right * s.scale + tx
            if (right < keep) tx += keep - right
            else if (left > viewW - keep) tx -= left - (viewW - keep)

            val top = content.top * s.scale + ty
            val bottom = content.bottom * s.scale + ty
            if (bottom < keep) ty += keep - bottom
            else if (top > viewH - keep) ty -= top - (viewH - keep)
        }
        s = State(s.scale, tx, ty)
        return sanitize(s, minScale, maxScale)
    }

    /**
     * 焦点缩放。
     *
     * @param focusX/focusY 焦点，**mainContent 坐标**
     * @param boxLeft/boxTop rowsBox 在 mainContent 内的布局左上角
     * @param focusBounds 焦点允许的范围（内容包围盒 ± margin）；null = 不限制
     */
    fun zoomAt(
        state: State,
        focusX: Float,
        focusY: Float,
        boxLeft: Float,
        boxTop: Float,
        factor: Float,
        minScale: Float,
        maxScale: Float,
        focusBounds: Bounds? = null,
        margin: Float = 0f
    ): State {
        val s = sanitize(state, minScale, maxScale)
        if (!factor.isFinite() || factor <= 0f) return s
        val ns = (s.scale * factor).coerceIn(minScale, maxScale)
        if (kotlin.math.abs(ns - s.scale) < 0.0005f) return s

        var fx = focusX
        var fy = focusY
        if (focusBounds != null) {
            val loX = focusBounds.left - margin
            val hiX = focusBounds.right + margin
            val loY = focusBounds.top - margin
            val hiY = focusBounds.bottom + margin
            if (loX <= hiX) fx = fx.coerceIn(loX, hiX)
            if (loY <= hiY) fy = fy.coerceIn(loY, hiY)
        }

        val px = fx - boxLeft
        val py = fy - boxTop
        val flX = (px - s.tx) / s.scale
        val flY = (py - s.ty) / s.scale
        return sanitize(State(ns, px - ns * flX, py - ns * flY), minScale, maxScale)
    }

    /** 屏幕坐标 → 画布坐标 */
    fun screenToCanvas(state: State, x: Float, y: Float, boxLeft: Float, boxTop: Float): Pair<Float, Float> {
        val s = sanitize(state, 0.0001f, 1000f)
        return Pair((x - boxLeft - s.tx) / s.scale, (y - boxTop - s.ty) / s.scale)
    }
}

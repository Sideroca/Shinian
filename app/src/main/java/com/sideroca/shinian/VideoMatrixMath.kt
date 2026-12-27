package com.sideroca.shinian

/**
 * TextureView 视频取景矩阵的纯数学部分（不依赖 Android，可在本地 JUnit 穷举测试）。
 *
 * 前提：TextureView 默认把视频缓冲拉伸铺满整个 View；setTransform 的矩阵是在相对 View
 * 的空间里作用。因此不能拿 viewW/videoW 的绝对像素缩放，而是按宽高比只放大一个轴。
 *
 * 输出：
 *  - sx, sy：以 View 中心为轴心的额外缩放
 *  - tx, ty：setScale 之后要 postTranslate 的屏幕像素平移
 * 语义：focusX/focusY = 0 → 左/上边缘对齐；0.5 → 居中；1 → 右/下边缘对齐。
 * zoom 在 1..3.5 之间，1 表示刚好铺满。
 */
object VideoMatrixMath {

    data class Fit(val sx: Float, val sy: Float, val tx: Float, val ty: Float)

    fun fit(
        viewW: Float, viewH: Float, videoW: Float, videoH: Float,
        zoom: Float, focusX: Float, focusY: Float
    ): Fit {
        if (viewW <= 0f || viewH <= 0f || videoW <= 0f || videoH <= 0f) {
            return Fit(1f, 1f, 0f, 0f)
        }
        val viewAspect = viewW / viewH
        val videoAspect = videoW / videoH
        var sx: Float
        var sy: Float
        if (videoAspect > viewAspect) {
            // 视频比视图更宽：高度铺满，横向放大裁左右
            sx = videoAspect / viewAspect
            sy = 1f
        } else {
            // 视频比视图更高（或等比例）：宽度铺满，纵向放大裁上下
            sx = 1f
            sy = viewAspect / videoAspect
        }
        val z = zoom.coerceIn(1f, 3.5f)
        sx *= z
        sy *= z
        val fx = focusX.coerceIn(0f, 1f)
        val fy = focusY.coerceIn(0f, 1f)
        val extraX = viewW * (sx - 1f)
        val extraY = viewH * (sy - 1f)
        return Fit(sx, sy, extraX * (0.5f - fx), extraY * (0.5f - fy))
    }
    /**
     * 横屏壁纸“展示更多”用：按完整显示原视频（contain）算额外缩放，不裁切；
     * 与 fit() 的同一前提（TextureView 默认拉伸铺满 View），所以需要把多出来的那一轴缩回去。
     */
    fun contain(viewW: Float, viewH: Float, videoW: Float, videoH: Float): Fit {
        if (viewW <= 0f || viewH <= 0f || videoW <= 0f || videoH <= 0f) return Fit(1f, 1f, 0f, 0f)
        val viewAspect = viewW / viewH
        val videoAspect = videoW / videoH
        return if (videoAspect > viewAspect) {
            Fit(1f, viewAspect / videoAspect, 0f, 0f)
        } else {
            Fit(videoAspect / viewAspect, 1f, 0f, 0f)
        }
    }

}

package com.sideroca.shinian

import android.util.DisplayMetrics
import android.util.TypedValue

/**
 * sp → px 统一入口（兼容 Android 14+ 非线性字体缩放）：
 * 不要直接用 scaledDensity 相乘，API 34 起 TypedValue.applyDimension 会走 FontScaleConverter 曲线。
 */
object SpUtil {
    fun spToPx(dm: DisplayMetrics, sp: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, dm)
}

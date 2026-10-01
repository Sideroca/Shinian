package com.sideroca.shinian

import android.graphics.Paint

/** Pager.Measurer 的 Paint 实现。字号在每次测量前同步。 */
class PaintMeasurer(private val paint: Paint) : Pager.Measurer {

    override fun widthOf(text: String, from: Int, to: Int, fontPx: Float): Float {
        if (from < 0 || to > text.length || from >= to) return 0f
        paint.textSize = fontPx
        return paint.measureText(text, from, to)
    }
}

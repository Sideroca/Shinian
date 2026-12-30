package com.sideroca.shinian.paper
import com.sideroca.shinian.*

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.AttributeSet
import androidx.appcompat.widget.AppCompatEditText

/**
 * 笔记标题：继承普通 EditText 行为，只额外支持与正文一致的「自动局部纸底（方案①）」。
 * 手动选区纸底仍作用于正文 RichText；标题跟随整篇自动纸底开关和实验室/长按纸底卡片参数。
 */
class PaperTitleEditText @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : AppCompatEditText(context, attrs) {

    var paperAuto: Boolean = false
    var paperWallpaper: Bitmap? = null
    var paperBaseColor: Int = 0xFFF4F6F9.toInt()
    var paperScrimPct: Int = 0

    override fun onDraw(canvas: Canvas) {
        if (paperAuto && paperWallpaper != null) {
            val lay = layout
            val t = text
            if (lay != null && !t.isNullOrEmpty()) {
                canvas.save()
                canvas.translate(
                    totalPaddingLeft.toFloat() - scrollX,
                    totalPaddingTop.toFloat() - scrollY
                )
                PaperBackdropPainter.drawAuto(
                    canvas, this, lay, t, paperWallpaper, paperBaseColor, paperScrimPct,
                    resources.displayMetrics.density
                )
                canvas.restore()
            }
        }
        super.onDraw(canvas)
    }
}

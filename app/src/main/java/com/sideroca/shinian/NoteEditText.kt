package com.sideroca.shinian

import android.content.Context
import android.graphics.Canvas
import android.text.Editable
import android.util.AttributeSet
import android.view.MotionEvent
import androidx.appcompat.widget.AppCompatEditText

/** 能"点中图片"的编辑框：单击图片回调（手势不冲突）；
 *  并内置「字身燃烧」删除特效（移植自闪译 BurnViews，编辑框内自绘）。 */
class NoteEditText @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : AppCompatEditText(context, attrs) {

    override fun getText(): Editable {
        return super.getText()!!
    }

    var onImageTap: ((RichImageSpan) -> Unit)? = null
    private var pending: RichImageSpan? = null

    /** 点中折叠标记时回调（用来展开它） */
    var onFoldTap: ((FoldSpan) -> Unit)? = null
    private var pendingFold: FoldSpan? = null

    /** 删除引燃时回调（用于音效等） */
    var onBurn: (() -> Unit)? = null

    private val burnFx = BurnFx(this)
    private var prevText: String? = null

    override fun onTextChanged(text: CharSequence?, start: Int, lengthBefore: Int, lengthAfter: Int) {
        super.onTextChanged(text, start, lengthBefore, lengthAfter)
        val p = prevText
        if (p != null && lengthBefore > lengthAfter && lengthBefore <= 60 &&
            start >= 0 && start + lengthBefore <= p.length
        ) {
            burnFx.fire(p.substring(start, start + lengthBefore), start, lengthBefore - lengthAfter)
            onBurn?.invoke()
        }
        prevText = text?.toString()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (burnFx.draw(canvas)) postInvalidateOnAnimation()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val t = text
                if (t != null) {
                    val off = getOffsetForPosition(event.x, event.y)
                    if (off >= 0) {
                        val sp = t.getSpans(off, off, RichImageSpan::class.java)
                        if (sp.isNotEmpty()) {
                            pending = sp[0]
                            return true
                        }
                        // 折叠标记：点它 = 展开
                        val fd = t.getSpans(off, off, FoldSpan::class.java)
                        if (fd.isNotEmpty()) {
                            pendingFold = fd[0]
                            return true
                        }
                    }
                }
            }
            MotionEvent.ACTION_UP -> {
                val sp = pending
                pending = null
                if (sp != null) {
                    onImageTap?.invoke(sp)
                    return true
                }
                val fd = pendingFold
                pendingFold = null
                if (fd != null) {
                    onFoldTap?.invoke(fd)
                    return true
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                pending = null
                pendingFold = null
            }
        }
        return super.onTouchEvent(event)
    }
}

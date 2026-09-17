package com.sideroca.shinian

import android.content.Context
import android.text.Editable
import android.util.AttributeSet
import android.view.MotionEvent
import androidx.appcompat.widget.AppCompatEditText

/** 能"点中图片"的编辑框：单击图片回调（手势不冲突） */
class NoteEditText @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : AppCompatEditText(context, attrs) {

    override fun getText(): Editable {
        return super.getText()!!
    }

    var onImageTap: ((RichImageSpan) -> Unit)? = null
    private var pending: RichImageSpan? = null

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
            }
            MotionEvent.ACTION_CANCEL -> pending = null
        }
        return super.onTouchEvent(event)
    }
}

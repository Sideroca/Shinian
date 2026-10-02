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

    /** 正按着洞在拖（洞优先于图片/折叠标记） */
    private var holdingHole = false

    /** 点中折叠标记时回调（用来展开它） */
    var onFoldTap: ((FoldSpan) -> Unit)? = null
    private var pendingFold: FoldSpan? = null

    /** 删除引燃时回调（用于音效等） */
    var onBurn: (() -> Unit)? = null

    private val burnFx = BurnFx(this)
    private var prevText: String? = null

    /** 黑洞吞噬特效（和燃烧并存，互不干扰） */
    val hole = HoleFx(resources.displayMetrics.density).apply {
        setSkin(loadHoleSkin(context))
        diskOuter = 3.6f          // 皮肤的跨度 = 3.6 × 核半径（clampInto / 抓取范围都用它）
    }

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
        // 燃烧与黑洞各自驱自己的帧：谁还有东西在动，谁就让宿主续一帧
        if (burnFx.draw(canvas)) postInvalidateOnAnimation()
        if (hole.draw(canvas)) postInvalidateOnAnimation()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // ★ **洞优先** —— 它是"召唤出来的"，用户此刻要操作的就是它。
                //   按住它拖：每帧只更新「目标」，由 HoleFx.followStep 慢慢走（慢 20%）。
                val h = hole
                val hdx = event.x - h.cx
                val hdy = event.y - h.cy
                val grab = (h.radius * 2.4f).coerceAtLeast(22f * resources.displayMetrics.density)
                if (hdx * hdx + hdy * hdy <= grab * grab) {
                    holdingHole = true
                    h.setTarget(event.x, event.y)
                    return true
                }
                val t = text
                if (t != null) {
                    val off = getOffsetForPosition(event.x, event.y)
                    if (off >= 0) {
                        val sp = t.getSpans(off, off, RichImageSpan::class.java)
                        if (sp.isNotEmpty() && inside(event.x, off, sp[0].widthPx.toFloat())) {
                            pending = sp[0]
                            return true
                        }
                        // 折叠标记：点它 = 展开
                        val fd = t.getSpans(off, off, FoldSpan::class.java)
                        if (fd.isNotEmpty() && inside(event.x, off, chipWidth(fd[0], off))) {
                            pendingFold = fd[0]
                            return true
                        }
                    }
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (holdingHole) {
                    hole.setTarget(event.x, event.y)     // 只改目标；她每帧走 20%
                    invalidate()
                    return true
                }
            }
            MotionEvent.ACTION_UP -> {
                if (holdingHole) {
                    holdingHole = false
                    hole.setTarget(event.x, event.y)     // ★ 松手：目标**不变** —— 她按原速走完剩下的
                    return true
                }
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
                holdingHole = false
                pending = null
                pendingFold = null
            }
        }
        return super.onTouchEvent(event)
    }

    /** 折叠胶囊在屏幕上的宽度 */
    private fun chipWidth(s: FoldSpan, off: Int): Float =
        s.getSize(paint, text, off, off + 1, null).toFloat()

    /**
     * 手指**真的落在**这个内联元素上了吗？
     *
     * ⚠️ 必须做这一步：`getOffsetForPosition` 取的是"离手指最近的字符"，
     * 所以一族内联元素（图片 / 折叠胶囊）**右边的空白也会被判给它** ——
     * 结果就是"点图片右边的空地，弹出了图片大小对话框"。
     */
    private fun inside(x: Float, off: Int, width: Float): Boolean {
        val lay = layout ?: return false
        if (off < 0) return false
        val left = lay.getPrimaryHorizontal(off)
        val slop = 10f * resources.displayMetrics.density   // 手指粗，给一点宽容
        return x >= left - slop && x <= left + width + slop
    }
}

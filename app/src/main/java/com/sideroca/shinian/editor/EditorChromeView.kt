package com.sideroca.shinian.editor

import android.content.Context
import android.graphics.Canvas
import android.view.MotionEvent
import android.view.View

/** 顶层编辑辅助层（光标/拼音/选区手柄/媒体框），位于视频/GIF 浮层之上；不消费触摸。 */
class EditorChromeView(
    context: Context,
    private val editor: ShinianEditorView
) : View(context) {
    init {
        isClickable = false
        isFocusable = false
        isFocusableInTouchMode = false
        isLongClickable = false
        setWillNotDraw(false)
    }

    override fun onDraw(canvas: Canvas) {
        editor.drawChromeOverlay(canvas)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean = false
}

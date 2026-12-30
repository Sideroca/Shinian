package com.sideroca.shinian.editor

import android.view.KeyEvent
import android.view.inputmethod.BaseInputConnection

/**
 * 编辑器输入法桥（独立模块）：
 * 原生 IME 仍然负责候选/拼音/组合输入，但文本进入 EditorSession 的文档模型，
 * 不再让 Editable 成为整篇文档的核心。
 */
internal class EditorInputConnection(private val view: ShinianEditorView) :
    BaseInputConnection(view, false) {

    override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
        view.imeCommit(text?.toString() ?: "", newCursorPosition)
        return true
    }

    override fun setComposingText(text: CharSequence?, newCursorPosition: Int): Boolean {
        view.imeSetComposing(text?.toString() ?: "", newCursorPosition)
        return true
    }

    override fun finishComposingText(): Boolean {
        view.imeFinishComposing()
        return true
    }

    override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
        // 该接口的长度单位是 UTF-16 码元（emoji 会被算 2）；交给 view 换算成码点再删。
        view.imeDelete(beforeLength, afterLength, codePoints = false)
        return true
    }

    override fun deleteSurroundingTextInCodePoints(beforeLength: Int, afterLength: Int): Boolean {
        view.imeDelete(beforeLength, afterLength, codePoints = true)
        return true
    }

    override fun sendKeyEvent(event: KeyEvent?): Boolean {
        if (event == null) return false
        if (event.action == KeyEvent.ACTION_DOWN) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_DEL -> view.imeDelete(1, 0, codePoints = true)
                KeyEvent.KEYCODE_FORWARD_DEL -> view.imeDelete(0, 1, codePoints = true)
                KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> view.imeNewline()
                else -> return false
            }
        }
        return true
    }

    override fun getTextBeforeCursor(length: Int, flags: Int): CharSequence =
        view.imeTextBefore(length)

    override fun getTextAfterCursor(length: Int, flags: Int): CharSequence =
        view.imeTextAfter(length)

    override fun getSelectedText(flags: Int): CharSequence? = view.imeSelectedText()

    override fun setSelection(start: Int, end: Int): Boolean = view.imeSetSelection(start, end)

    override fun getCursorCapsMode(reqModes: Int): Int = 0

    override fun performEditorAction(actionCode: Int): Boolean = false
}

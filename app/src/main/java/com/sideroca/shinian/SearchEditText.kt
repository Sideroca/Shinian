package com.sideroca.shinian

import android.content.Context
import android.util.AttributeSet
import android.view.KeyEvent
import android.widget.EditText

/**
 * 首页搜索框：键盘弹起时系统返回键会先交给 IME（只收键盘，Activity.onBackPressed 收不到），
 * 在 onKeyPreIme 里拦截返回键并直接退出搜索，避免“第一次返回只收键盘、搜索框掉到屏幕最底端、
 * 搜索层仍盖住首页导致外观等按钮点不到”。
 */
class SearchEditText @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : EditText(context, attrs) {

    /** 返回 true 表示已消费（退出搜索）。 */
    var onBackPressed: (() -> Boolean)? = null
    private var backHandled = false

    override fun onKeyPreIme(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_DOWN) {
                val handled = onBackPressed?.invoke() == true
                backHandled = handled
                if (handled) return true
            } else if (event.action == KeyEvent.ACTION_UP && backHandled) {
                backHandled = false
                return true
            }
        }
        return super.onKeyPreIme(keyCode, event)
    }
}

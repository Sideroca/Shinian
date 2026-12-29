package com.sideroca.shinian.ui

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.sideroca.shinian.core.ui.UiPageSpec
import com.sideroca.shinian.core.ui.UiRenderBackend
import com.sideroca.shinian.core.ui.UiRenderEnvironment
import com.sideroca.shinian.core.ui.UiThemeTokens

internal data class RevealTag(val kind: String, val header: TextView?)

/** 供设置搜索使用：在 PageSpec 渲染的页面里找到目标文字，并自动展开折叠 Section / 切到对应 Tab。 */
object UiPageReveal {
    fun revealText(root: View, keyword: String): TextView? {
        val target = findText(root, keyword) ?: return null
        var cur: View? = target
        while (cur != null && cur !== root) {
            val tag = cur.tag as? RevealTag
            if (cur.visibility != View.VISIBLE && tag != null) {
                if (tag.kind == "section") {
                    cur.visibility = View.VISIBLE
                    tag.header?.let { h ->
                        val title = h.text?.toString().orEmpty().removePrefix("▸ ").removePrefix("▾ ")
                        h.text = "▾ $title"
                    }
                } else if (tag.kind == "tab") {
                    (cur.parent as? ViewGroup)?.let { parent ->
                        for (i in 0 until parent.childCount) {
                            val sibling = parent.getChildAt(i)
                            val st = sibling.tag as? RevealTag
                            if (sibling !== cur && st?.kind == "tab") sibling.visibility = View.GONE
                        }
                    }
                    cur.visibility = View.VISIBLE
                }
            }
            val p = cur.parent
            cur = if (p is View) p else null
        }
        return target
    }

    private fun findText(root: View, keyword: String): TextView? {
        val q = keyword.trim().lowercase()
        if (q.isEmpty()) return null
        if (root is TextView && root.text?.toString()?.lowercase()?.contains(q) == true) return root
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                findText(root.getChildAt(i), q)?.let { return it }
            }
        }
        return null
    }
}

/** Android 2D 后端适配器：把 PageSpec 渲染成 Android View，核心层只依赖 UiRenderBackend 接口。 */
class UiAndroidPageBackend(
    private val ctx: Context,
    private val theme: UiThemeTokens = UiThemeTokens(),
    private val controlTag: ((View, String) -> Unit)? = null,
    private val controlDiscovered: ((String, String) -> Unit)? = null
) : UiRenderBackend<View> {
    override fun render(page: UiPageSpec, env: UiRenderEnvironment): View {
        return UiPageSpecRenderer(
            ctx,
            env.actions,
            slotProvider = { id, kind -> env.slotProvider?.invoke(id, kind) as? View },
            controlProvider = { id -> env.controlProvider?.invoke(id) as? View },
            repeatCountProvider = env.repeatCountProvider,
            theme = theme,
            controlTag = controlTag,
            controlDiscovered = controlDiscovered
        ).render(page)
    }
}

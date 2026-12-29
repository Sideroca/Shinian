package com.sideroca.shinian

import android.app.Activity
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.ScrollView
import android.widget.TextView
import com.sideroca.shinian.ui.UiPageReveal

/** 设置搜索的滚动/高亮工具（纯本地，不依赖模型）。 */
object SettingsSearchUi {

    fun findTextView(root: View, keyword: String): TextView? {
        val q = keyword.trim().lowercase()
        if (q.isEmpty()) return null
        if (root is TextView && root.text?.toString()?.lowercase()?.contains(q) == true) return root
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                findTextView(root.getChildAt(i), q)?.let { return it }
            }
        }
        return null
    }

    private fun flash(v: View, color: Int) {
        val old = v.background
        val d = v.resources.displayMetrics.density
        v.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 8f * d
            setColor((color and 0x00FFFFFF) or (0x44 shl 24))
        }
        v.postDelayed({ v.background = old }, 1400L)
    }

    fun scrollToText(activity: Activity, scroll: ScrollView, content: ViewGroup, keyword: String): Boolean {
        val tv = UiPageReveal.revealText(content, keyword) ?: findTextView(content, keyword) ?: return false
        val r = Rect()
        tv.getDrawingRect(r)
        content.offsetDescendantRectToMyCoords(tv, r)
        val d = activity.resources.displayMetrics.density
        val targetY = (r.top - (90f * d).toInt()).coerceAtLeast(0)
        scroll.smoothScrollTo(0, targetY)
        flash(tv, Themes.color(activity, R.attr.cAccent))
        return true
    }

    /** 子页面打开后的自动滚动高亮：从 Intent extra 取查询词。 */
    fun highlightFromIntent(activity: Activity) {
        val intent = activity.intent ?: return
        val q = intent.getStringExtra("settings_search_query")?.trim().orEmpty()
        if (q.isEmpty()) return
        intent.removeExtra("settings_search_query")
        val root = activity.window?.decorView ?: activity.findViewById<View>(android.R.id.content) ?: return
        root.postDelayed({
            val scroll = findScrollView(root)
            val tv = UiPageReveal.revealText(root, q) ?: findTextView(root, q) ?: return@postDelayed
            if (scroll != null) {
                val loc = IntArray(2); val sloc = IntArray(2)
                tv.getLocationInWindow(loc)
                scroll.getLocationInWindow(sloc)
                val y = scroll.scrollY + (loc[1] - sloc[1]) - (100f * activity.resources.displayMetrics.density).toInt()
                scroll.smoothScrollTo(0, y.coerceAtLeast(0))
            } else {
                tv.requestRectangleOnScreen(Rect(0, 0, tv.width, tv.height), true)
            }
            flash(tv, Themes.color(activity, R.attr.cAccent))
        }, 280L)
    }

    private fun findScrollView(v: View): ScrollView? {
        if (v is ScrollView) return v
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) {
                findScrollView(v.getChildAt(i))?.let { return it }
            }
        }
        return null
    }
}

package com.sideroca.shinian

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import kotlin.math.roundToInt

/**
 * 自定义模式（自由 UI 编辑 / 狙击镜）的通用持久化：
 *  - 任意可见 TextView / 可点击控件 / ImageView 可改文字（清空=隐藏）/ 拖动偏移；
 *  - 输入框 EditText 永不改文字；
 *  - key 优先使用 id，其次动态控件挂的 ui_edit_key tag，最后才退回视图树路径；
 *  - 偏移按设计基准宽 1440 归一化保存，步进 1 设计 px = 屏宽/1440 物理 px。
 */
object UiEdit {
    const val DESIGN_WIDTH = 1440f
    private const val PREFS = "ui_edit_edit"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun beforeTag(v: View): String? {
        val t = try {
            v.getTag(R.id.ui_edit_key) as? String
        } catch (_: Throwable) {
            null
        }
        return if (t.isNullOrEmpty()) null else "key:$t"
    }

    fun keyFor(v: View): String? {
        if (beforeTag(v) != null) return beforeTag(v)
        val parts = ArrayList<String>()
        var cur: View? = v
        var guard = 0
        while (cur != null && guard++ < 24) {
            if (cur !== v) {
                beforeTag(cur)?.let {
                    parts.add(it)
                    parts.reverse()
                    return parts.joinToString("/")
                }
            }
            val id = cur.id
            if (id != View.NO_ID) {
                val name = try {
                    cur.resources.getResourceEntryName(id)
                } catch (_: Throwable) {
                    null
                }
                if (!name.isNullOrEmpty()) {
                    parts.add("id:$name")
                    break
                }
            }
            val p = cur.parent
            if (p is ViewGroup) {
                parts.add("${cur.javaClass.simpleName}:${p.indexOfChild(cur)}")
                cur = p
            } else break
        }
        if (parts.isEmpty()) return null
        parts.reverse()
        return parts.joinToString("/")
    }

    private fun scaleOf(v: View): Float =
        (v.resources.displayMetrics.widthPixels / DESIGN_WIDTH).let {
            if (it.isFinite() && it > 0f) it else 1f
        }

    fun hasText(ctx: Context, key: String): Boolean = prefs(ctx).contains("txt_$key")
    fun text(ctx: Context, key: String): String? =
        if (prefs(ctx).contains("txt_$key")) prefs(ctx).getString("txt_$key", "") else null

    fun dx(ctx: Context, key: String): Int = prefs(ctx).getInt("dx_$key", 0)
    fun dy(ctx: Context, key: String): Int = prefs(ctx).getInt("dy_$key", 0)

    fun setCustomText(ctx: Context, v: TextView, value: String) {
        if (v is EditText) return
        val key = keyFor(v) ?: return
        val p = prefs(ctx)
        val e = p.edit()
        if (!p.contains("def_$key")) e.putString("def_$key", v.text?.toString() ?: "")
        e.putString("txt_$key", value)
        e.apply()
        applyView(ctx, v)
    }

    fun clearCustomText(ctx: Context, v: TextView) {
        if (v is EditText) return
        val key = keyFor(v) ?: return
        val p = prefs(ctx)
        val def = if (p.contains("def_$key")) p.getString("def_$key", "") else null
        p.edit().remove("txt_$key").remove("def_$key").apply()
        v.text = def ?: ""
    }

    fun setOffset(ctx: Context, key: String, dx: Int, dy: Int) {
        val p = prefs(ctx)
        if (p.getInt("dx_$key", 0) == dx && p.getInt("dy_$key", 0) == dy) return
        p.edit().putInt("dx_$key", dx).putInt("dy_$key", dy).apply()
    }

    fun resetOffset(ctx: Context, v: View) {
        val key = keyFor(v) ?: return
        setOffset(ctx, key, 0, 0)
        applyView(ctx, v)
    }

    fun resetView(ctx: Context, v: View) {
        val key = keyFor(v) ?: return
        val p = prefs(ctx)
        val def = if (p.contains("def_$key")) p.getString("def_$key", "") else null
        p.edit().remove("dx_$key").remove("dy_$key").remove("txt_$key").remove("def_$key").apply()
        v.translationX = 0f
        v.translationY = 0f
        if (v is TextView && v !is EditText && def != null) v.text = def
    }

    fun applyView(ctx: Context, v: View) {
        if (v is EditText) return
        val key = keyFor(v) ?: return
        val p = prefs(ctx)
        val s = scaleOf(v)
        v.translationX = p.getInt("dx_$key", 0) * s
        v.translationY = p.getInt("dy_$key", 0) * s
        if (v is TextView && p.contains("txt_$key")) {
            v.text = p.getString("txt_$key", "")
        }
    }

    private fun isOverlay(v: View): Boolean =
        v.tag == "ui_edit_overlay" || v.tag == "ui_edit_ball"

    fun applyAll(root: View) {
        if (isOverlay(root)) return
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) applyAll(root.getChildAt(i))
        }
        if (root is EditText) return
        val ctx = root.context
        val key = keyFor(root) ?: return
        val p = prefs(ctx)
        val s = scaleOf(root)
        val dx = p.getInt("dx_$key", 0)
        val dy = p.getInt("dy_$key", 0)
        if (dx != 0 || dy != 0) {
            root.translationX = dx * s
            root.translationY = dy * s
        }
        if (root is TextView && root !is EditText && p.contains("txt_$key")) {
            root.text = p.getString("txt_$key", "")
        }
    }

    fun offsetDeltaToDesign(view: View, dxPx: Float, dyPx: Float): Pair<Int, Int> {
        val s = scaleOf(view)
        return Pair((dxPx / s).roundToInt(), (dyPx / s).roundToInt())
    }
}

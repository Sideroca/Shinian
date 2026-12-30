package com.sideroca.shinian

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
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

    private fun activityOf(c: Context?): Activity? {
        var x = c
        var guard = 0
        while (x != null && guard++ < 12) {
            if (x is Activity) return x
            x = (x as? ContextWrapper)?.baseContext
        }
        return null
    }

    /**
     * 布局方案隔离：
     *  - 「默认」方案：MainActivity/LookActivity 沿用旧 key（不丢已有自定义），其它页面按 Activity 类名隔离；
     *  - 其它布局方案：在旧 key 前加 layout:<方案名>/，多套布局可同时存在、互不影响。
     */
    private fun keyPrefix(v: View): String {
        val act = activityOf(v.context) ?: return ""
        val base = if (act is MainActivity || act is LookActivity) "" else act.javaClass.simpleName + "/"
        val profile = Settings.uiLayoutProfile()
        return if (profile == "默认") base else "layout:$profile/$base"
    }

    fun keyFor(v: View): String? {
        val prefix = keyPrefix(v)
        beforeTag(v)?.let { return prefix + it }
        val parts = ArrayList<String>()
        var cur: View? = v
        var guard = 0
        while (cur != null && guard++ < 24) {
            if (cur !== v) {
                beforeTag(cur)?.let {
                    parts.add(it)
                    parts.reverse()
                    return prefix + parts.joinToString("/")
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
        return prefix + parts.joinToString("/")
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
        val baseText = v.getTag(R.id.ui_edit_base_text) as? String
        v.text = baseText ?: def ?: ""
        v.setTag(R.id.ui_edit_base_text, null)
    }

    fun setOffset(ctx: Context, key: String, dx: Int, dy: Int) {
        val p = prefs(ctx)
        if (p.getInt("dx_$key", 0) == dx && p.getInt("dy_$key", 0) == dy) return
        p.edit().putInt("dx_$key", dx).putInt("dy_$key", dy).apply()
    }

    // ===== 扩展自由度：透明度 / 隐藏 / 缩放 / 旋转 / 字号 / 字色 =====
    fun alpha(ctx: Context, v: View): Int? {
        val key = keyFor(v) ?: return null
        val p = prefs(ctx)
        return if (p.contains("alpha_$key")) p.getInt("alpha_$key", 100) else null
    }

    fun setAlpha(ctx: Context, v: View, value: Int) {
        val key = keyFor(v) ?: return
        prefs(ctx).edit().putInt("alpha_$key", value.coerceIn(0, 100)).apply()
        applyView(ctx, v)
    }

    fun hidden(ctx: Context, v: View): Boolean {
        val key = keyFor(v) ?: return false
        return prefs(ctx).getBoolean("hidden_$key", false)
    }

    fun setHidden(ctx: Context, v: View, hidden: Boolean) {
        val key = keyFor(v) ?: return
        prefs(ctx).edit().putBoolean("hidden_$key", hidden).apply()
        applyView(ctx, v)
    }

    fun scale(ctx: Context, v: View): Int? {
        val key = keyFor(v) ?: return null
        val p = prefs(ctx)
        return if (p.contains("scale_$key")) p.getInt("scale_$key", 100) else null
    }

    fun setScale(ctx: Context, v: View, percent: Int) {
        val key = keyFor(v) ?: return
        prefs(ctx).edit().putInt("scale_$key", percent.coerceIn(30, 300)).apply()
        applyView(ctx, v)
    }

    fun rotation(ctx: Context, v: View): Int? {
        val key = keyFor(v) ?: return null
        val p = prefs(ctx)
        return if (p.contains("rot_$key")) p.getInt("rot_$key", 0) else null
    }

    fun setRotation(ctx: Context, v: View, deg: Int) {
        val key = keyFor(v) ?: return
        prefs(ctx).edit().putInt("rot_$key", deg.coerceIn(-180, 180)).apply()
        applyView(ctx, v)
    }

    fun textScale(ctx: Context, v: View): Int? {
        val key = keyFor(v) ?: return null
        val p = prefs(ctx)
        return if (p.contains("tss_$key")) p.getInt("tss_$key", 100) else null
    }

    fun setTextScale(ctx: Context, v: View, percent: Int) {
        val key = keyFor(v) ?: return
        prefs(ctx).edit().putInt("tss_$key", percent.coerceIn(50, 200)).apply()
        applyView(ctx, v)
    }

    fun textColor(ctx: Context, v: View): Int? {
        val key = keyFor(v) ?: return null
        val p = prefs(ctx)
        return if (p.contains("col_$key")) p.getInt("col_$key", 0) else null
    }

    fun setTextColor(ctx: Context, v: View, color: Int) {
        val key = keyFor(v) ?: return
        prefs(ctx).edit().putInt("col_$key", color).apply()
        applyView(ctx, v)
    }

    fun clearTextColor(ctx: Context, v: View) {
        val key = keyFor(v) ?: return
        prefs(ctx).edit().remove("col_$key").apply()
        if (v is TextView) {
            val base = v.getTag(R.id.ui_edit_base_textcolor) as? Int
            if (base != null) v.setTextColor(base)
        }
        applyView(ctx, v)
    }

    private fun baseAlpha(v: View): Float {
        val existing = v.getTag(R.id.ui_edit_base_alpha) as? Float
        if (existing != null) return existing
        val a = v.alpha
        v.setTag(R.id.ui_edit_base_alpha, a)
        return a
    }

    private fun baseTextSize(v: TextView): Float {
        val existing = v.getTag(R.id.ui_edit_base_textsize) as? Float
        if (existing != null) return existing
        val s = v.textSize
        v.setTag(R.id.ui_edit_base_textsize, s)
        return s
    }

    private fun baseTextColor(v: TextView): Int {
        val existing = v.getTag(R.id.ui_edit_base_textcolor) as? Int
        if (existing != null) return existing
        val c = v.currentTextColor
        v.setTag(R.id.ui_edit_base_textcolor, c)
        return c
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
        p.edit()
            .remove("dx_$key").remove("dy_$key").remove("txt_$key").remove("def_$key")
            .remove("alpha_$key").remove("hidden_$key").remove("scale_$key")
            .remove("rot_$key").remove("tss_$key").remove("col_$key").apply()
        val baseTx = v.getTag(R.id.ui_edit_base_tx) as? Float
        val baseTy = v.getTag(R.id.ui_edit_base_ty) as? Float
        v.translationX = baseTx ?: 0f
        v.translationY = baseTy ?: 0f
        val baseA = v.getTag(R.id.ui_edit_base_alpha) as? Float
        if (baseA != null) v.alpha = baseA
        val baseSx = v.getTag(R.id.ui_edit_base_sx) as? Float
        val baseSy = v.getTag(R.id.ui_edit_base_sy) as? Float
        v.scaleX = baseSx ?: 1f
        v.scaleY = baseSy ?: 1f
        val baseRot = v.getTag(R.id.ui_edit_base_rot) as? Float
        v.rotation = baseRot ?: 0f
        if (v is TextView && v !is EditText) {
            val baseText = v.getTag(R.id.ui_edit_base_text) as? String
            if (baseText != null) v.text = baseText else if (def != null) v.text = def
            val baseS = v.getTag(R.id.ui_edit_base_textsize) as? Float
            if (baseS != null) v.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, baseS)
            val baseC = v.getTag(R.id.ui_edit_base_textcolor) as? Int
            if (baseC != null) v.setTextColor(baseC)
        }
        v.setTag(R.id.ui_edit_base_alpha, null)
        v.setTag(R.id.ui_edit_base_textsize, null)
        v.setTag(R.id.ui_edit_base_textcolor, null)
        v.setTag(R.id.ui_edit_base_text, null)
        v.setTag(R.id.ui_edit_base_tx, null)
        v.setTag(R.id.ui_edit_base_ty, null)
        v.setTag(R.id.ui_edit_base_sx, null)
        v.setTag(R.id.ui_edit_base_sy, null)
        v.setTag(R.id.ui_edit_base_rot, null)
    }

    fun applyView(ctx: Context, v: View) {
        if (v is EditText) return
        if (isOverlay(v)) return
        val key = keyFor(v) ?: return
        val p = prefs(ctx)
        val s = scaleOf(v)
        if (p.contains("dx_$key") || p.contains("dy_$key")) {
            if (v.getTag(R.id.ui_edit_base_tx) == null) v.setTag(R.id.ui_edit_base_tx, v.translationX)
            if (v.getTag(R.id.ui_edit_base_ty) == null) v.setTag(R.id.ui_edit_base_ty, v.translationY)
            v.translationX = p.getInt("dx_$key", 0) * s
            v.translationY = p.getInt("dy_$key", 0) * s
        } else {
            val btx = v.getTag(R.id.ui_edit_base_tx) as? Float
            val bty = v.getTag(R.id.ui_edit_base_ty) as? Float
            if (btx != null) { v.translationX = btx; v.setTag(R.id.ui_edit_base_tx, null) }
            if (bty != null) { v.translationY = bty; v.setTag(R.id.ui_edit_base_ty, null) }
        }
        if (p.contains("hidden_$key") || p.contains("alpha_$key")) {
            val base = baseAlpha(v)
            v.alpha = if (p.getBoolean("hidden_$key", false)) 0f
            else base * (p.getInt("alpha_$key", 100).coerceIn(0, 100) / 100f)
        } else {
            val baseA = v.getTag(R.id.ui_edit_base_alpha) as? Float
            if (baseA != null) { v.alpha = baseA; v.setTag(R.id.ui_edit_base_alpha, null) }
        }
        if (p.contains("scale_$key")) {
            if (v.getTag(R.id.ui_edit_base_sx) == null) v.setTag(R.id.ui_edit_base_sx, v.scaleX)
            if (v.getTag(R.id.ui_edit_base_sy) == null) v.setTag(R.id.ui_edit_base_sy, v.scaleY)
            val sc = p.getInt("scale_$key", 100).coerceIn(30, 300) / 100f
            v.scaleX = sc
            v.scaleY = sc
        } else {
            val bsx = v.getTag(R.id.ui_edit_base_sx) as? Float
            val bsy = v.getTag(R.id.ui_edit_base_sy) as? Float
            if (bsx != null) { v.scaleX = bsx; v.setTag(R.id.ui_edit_base_sx, null) }
            if (bsy != null) { v.scaleY = bsy; v.setTag(R.id.ui_edit_base_sy, null) }
        }
        if (p.contains("rot_$key")) {
            if (v.getTag(R.id.ui_edit_base_rot) == null) v.setTag(R.id.ui_edit_base_rot, v.rotation)
            v.rotation = p.getInt("rot_$key", 0).toFloat()
        } else {
            val brot = v.getTag(R.id.ui_edit_base_rot) as? Float
            if (brot != null) { v.rotation = brot; v.setTag(R.id.ui_edit_base_rot, null) }
        }
        if (v is TextView) {
            if (p.contains("txt_$key")) {
                if (v.getTag(R.id.ui_edit_base_text) == null) {
                    v.setTag(R.id.ui_edit_base_text, v.text?.toString() ?: "")
                }
                v.text = p.getString("txt_$key", "")
            } else {
                val baseText = v.getTag(R.id.ui_edit_base_text) as? String
                if (baseText != null) { v.text = baseText; v.setTag(R.id.ui_edit_base_text, null) }
            }
            if (p.contains("tss_$key")) {
                val base = baseTextSize(v)
                val f = p.getInt("tss_$key", 100).coerceIn(50, 200) / 100f
                v.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, (base * f).coerceAtLeast(4f))
            } else {
                val baseS = v.getTag(R.id.ui_edit_base_textsize) as? Float
                if (baseS != null) {
                    v.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, baseS)
                    v.setTag(R.id.ui_edit_base_textsize, null)
                }
            }
            if (p.contains("col_$key")) {
                baseTextColor(v)
                v.setTextColor(p.getInt("col_$key", 0))
            } else {
                val baseC = v.getTag(R.id.ui_edit_base_textcolor) as? Int
                if (baseC != null) {
                    v.setTextColor(baseC)
                    v.setTag(R.id.ui_edit_base_textcolor, null)
                }
            }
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
        applyView(root.context, root)
    }

    fun offsetDeltaToDesign(view: View, dxPx: Float, dyPx: Float): Pair<Int, Int> {
        val s = scaleOf(view)
        return Pair((dxPx / s).roundToInt(), (dyPx / s).roundToInt())
    }

    // ===== 导出 / 导入 / 全局清理（让 AI 能直接看到并修正 1~2 像素偏差） =====
    fun exportJson(ctx: Context): String {
        val root = org.json.JSONObject()
        root.put("schema", 1)
        root.put("appVersion", BuildConfig.VERSION_NAME)
        root.put("layoutProfile", Settings.uiLayoutProfile())
        root.put("layoutProfiles", org.json.JSONArray(Settings.uiLayoutProfiles()))
        val dm = ctx.resources.displayMetrics
        val screen = org.json.JSONObject()
        screen.put("widthPx", dm.widthPixels)
        screen.put("heightPx", dm.heightPixels)
        screen.put("density", dm.density.toDouble())
        screen.put("densityDpi", dm.densityDpi)
        screen.put("fontScale", ctx.resources.configuration.fontScale.toDouble())
        screen.put("designWidth", DESIGN_WIDTH.toDouble())
        root.put("screen", screen)
        val entries = org.json.JSONObject()
        val all = prefs(ctx).all
        for ((k, v) in all) entries.put(k, org.json.JSONObject.wrap(v))
        root.put("entries", entries)
        return root.toString(2)
    }

    /** 导入 JSON；返回导入的条目数；失败返回 -1 */
    fun importJson(ctx: Context, json: String): Int {
        return try {
            val root = org.json.JSONObject(json.trim())
            // 合并布局方案列表（不删除现有）。布局主题不能叫空名：导入包若写了空名直接拒绝。
            val profiles = root.optJSONArray("layoutProfiles")
            if (profiles != null) {
                for (i in 0 until profiles.length()) {
                    val nm = profiles.optString(i, "")
                    if (nm.isBlank()) return -1
                    Settings.addUiLayoutProfile(nm)
                }
            }
            if (root.has("layoutProfile")) {
                val oldProfile = root.optString("layoutProfile", "")
                if (oldProfile.isBlank()) return -1
                Settings.addUiLayoutProfile(oldProfile)
                Settings.setUiLayoutProfile(oldProfile)
            }
            val entries = root.optJSONObject("entries")
            if (entries == null) {
                // 兼容只有 key→value 的扁平对象
                val e = prefs(ctx).edit()
                var count = 0
                val keys = root.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    if (k == "schema" || k == "appVersion" || k == "screen" ||
                        k == "layoutProfile" || k == "layoutProfiles") continue
                    val v = root.opt(k) ?: continue
                    if (v is Number) e.putInt(k, v.toInt()) else e.putString(k, v.toString())
                    count++
                }
                e.apply()
                return count
            }
            val e = prefs(ctx).edit().clear()
            var count = 0
            val keys = entries.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = entries.opt(k)
                when (v) {
                    is Int -> e.putInt(k, v)
                    is Long -> e.putLong(k, v)
                    is Float -> e.putFloat(k, v)
                    is Double -> e.putFloat(k, v.toFloat())
                    is Boolean -> e.putBoolean(k, v)
                    else -> e.putString(k, v?.toString() ?: "")
                }
                count++
            }
            e.apply()
            count
        } catch (_: Throwable) {
            -1
        }
    }

    fun clearAll(ctx: Context) {
        prefs(ctx).edit().clear().apply()
    }

    /** 删除某个布局方案下的所有自定义数据（只删该方案前缀，不影响默认/其它方案） */
    fun removeProfile(ctx: Context, name: String) {
        if (name == "默认") return
        val p = prefs(ctx)
        val prefix = "layout:$name/"
        val e = p.edit()
        for (k in p.all.keys) {
            if (k.contains(prefix)) e.remove(k)
        }
        e.apply()
    }
}

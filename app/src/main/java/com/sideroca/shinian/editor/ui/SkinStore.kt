package com.sideroca.shinian.editor.ui

import android.content.Context
import android.graphics.Color
import com.sideroca.shinian.Settings
import com.sideroca.shinian.Themes
import org.json.JSONObject

/**
 * 主题混搭基础：64 套完整语义色槽 + 用户覆盖层 + 组件覆盖（图片/颜色/点击特效）。
 * 解析顺序：用户覆盖 -> 当前 64 主题（Settings 语义色槽）-> fallback。
 * 后续皮肤编辑器/控件登记表都读写这里，不需要改各业务弹窗。
 */
object SkinStore {
    private const val PREFS = "shinian_skin_overrides"
    private const val KEY = "overrides_json"

    data class ComponentSkin(
        val normalImage: String = "",
        val pressedImage: String = "",
        val selectedImage: String = "",
        val tintColor: Int? = null,
        val pressEffect: String = ""
    )

    data class Overrides(
        val colors: Map<String, Int> = emptyMap(),
        val shapes: Map<String, Float> = emptyMap(),
        val effects: Map<String, String> = emptyMap(),
        val components: Map<String, ComponentSkin> = emptyMap()
    )

    private val colorAliases = mapOf(
        "ink" to "text", "sub" to "subText", "line" to "cardStroke", "panel" to "panelBg"
    )

    fun tokenName(token: String): String = colorAliases[token] ?: token

    fun load(ctx: Context): Overrides {
        val raw = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "") ?: ""
        if (raw.isBlank()) return Overrides()
        return try {
            val o = JSONObject(raw)
            val colors = HashMap<String, Int>()
            o.optJSONObject("colors")?.let { c ->
                for (k in c.keys()) parseColor(c.optString(k))?.let { colors[k] = it }
            }
            val shapes = HashMap<String, Float>()
            o.optJSONObject("shapes")?.let { sh ->
                for (k in sh.keys()) shapes[k] = sh.optDouble(k, 0.0).toFloat()
            }
            val effects = HashMap<String, String>()
            o.optJSONObject("effects")?.let { ef ->
                for (k in ef.keys()) effects[k] = ef.optString(k, "")
            }
            val comps = HashMap<String, ComponentSkin>()
            o.optJSONObject("components")?.let { cs ->
                for (k in cs.keys()) {
                    val c = cs.optJSONObject(k) ?: continue
                    comps[k] = ComponentSkin(
                        normalImage = c.optString("normalImage", ""),
                        pressedImage = c.optString("pressedImage", ""),
                        selectedImage = c.optString("selectedImage", ""),
                        tintColor = c.optString("tintColor", "").takeIf { it.isNotEmpty() }?.let { parseColor(it) },
                        pressEffect = c.optString("pressEffect", "")
                    )
                }
            }
            Overrides(colors, shapes, effects, comps)
        } catch (_: Throwable) {
            Overrides()
        }
    }

    fun save(ctx: Context, ov: Overrides) {
        try {
            val o = JSONObject()
            val colors = JSONObject()
            for ((k, v) in ov.colors) colors.put(k, String.format("#%08X", v))
            o.put("colors", colors)
            val shapes = JSONObject()
            for ((k, v) in ov.shapes) shapes.put(k, v.toDouble())
            o.put("shapes", shapes)
            val effects = JSONObject()
            for ((k, v) in ov.effects) effects.put(k, v)
            o.put("effects", effects)
            val comps = JSONObject()
            for ((id, c) in ov.components) {
                comps.put(id, JSONObject()
                    .put("normalImage", c.normalImage)
                    .put("pressedImage", c.pressedImage)
                    .put("selectedImage", c.selectedImage)
                    .put("tintColor", c.tintColor?.let { String.format("#%08X", it) } ?: "")
                    .put("pressEffect", c.pressEffect))
            }
            o.put("components", comps)
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, o.toString()).apply()
        } catch (_: Throwable) {
        }
    }

    /** 解析最终颜色：用户色槽覆盖 -> 当前 64 主题完整 11 色槽 -> fallback。 */
    fun resolveColor(ctx: Context, token: String, fallback: Int): Int {
        val key = tokenName(token)
        load(ctx).colors[key]?.let { return it }
        return try { Settings.themeColor(key, fallback) } catch (_: Throwable) { fallback }
    }

    fun resolveShape(ctx: Context, key: String, fallback: Float): Float {
        load(ctx).shapes[key]?.let { return it }
        val id = try { Settings.themeId() } catch (_: Throwable) { "" }
        if (id.isNotEmpty()) {
            try { Themes.byId(ctx, id)?.shape?.get(key)?.let { return it } } catch (_: Throwable) {}
        }
        return fallback
    }

    fun resolveEffect(ctx: Context, key: String, fallback: Boolean): Boolean {
        load(ctx).effects[key]?.let { v ->
            when (v.lowercase()) {
                "1", "true", "on", "yes" -> return true
                "0", "false", "off", "no" -> return false
            }
        }
        val id = try { Settings.themeId() } catch (_: Throwable) { "" }
        if (id.isNotEmpty()) {
            try { Themes.byId(ctx, id)?.effects?.get(key)?.let { return it } } catch (_: Throwable) {}
        }
        return fallback
    }

    fun component(ctx: Context, id: String): ComponentSkin? = load(ctx).components[id]

    private fun parseColor(raw: String): Int? {
        val t = raw.trim()
        if (t.isEmpty()) return null
        return try { Color.parseColor(t) } catch (_: Throwable) { null }
    }
}

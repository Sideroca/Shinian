package com.sideroca.shinian

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.util.TypedValue
import androidx.core.content.ContextCompat
import org.json.JSONObject

/**
 * 64 套配色主题（唯一数值源：assets/palettes.json，复制自《夕汀前端规范》）。
 * 每套映射到拾念的语义槽：bg/card/accent/text/subText/cardStroke/panelBg。
 */
object Themes {

    data class Palette(
        val id: String,
        val name: String,
        val section: String,
        val sectionLabel: String,
        val isDark: Boolean,
        val colors: Map<String, Int>,
        val group: String = "",
        val shape: Map<String, Float> = emptyMap(),
        val effects: Map<String, Boolean> = emptyMap(),
        val alphaClean: Boolean = false
    ) {
        fun color(key: String, fallback: Int = 0xFF000000.toInt()): Int = colors[key] ?: fallback
        fun shape(key: String, fallback: Float): Float = shape[key] ?: fallback
        fun effect(key: String, fallback: Boolean = false): Boolean = effects[key] ?: fallback
    }

    private var cached: List<Palette>? = null

    /** 选择主题时 +1，已打开的页面在 onResume 里发现变化就 recreate 重刷。 */
    @Volatile
    var version: Int = 0
        private set

    fun palettes(ctx: Context): List<Palette> {
        cached?.let { return it }
        val out = ArrayList<Palette>()
        try {
            val txt = ctx.assets.open("palettes.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
            val root = JSONObject(txt)
            val arr = root.getJSONArray("palettes")
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val co = o.getJSONObject("colors")
                val map = HashMap<String, Int>()
                for (k in co.keys()) {
                    try {
                        map[k] = Color.parseColor(co.getString(k))
                    } catch (t: Throwable) {
                    }
                }
                val shapeMap = HashMap<String, Float>()
                o.optJSONObject("shape")?.let { sh ->
                    for (k in sh.keys()) shapeMap[k] = sh.optDouble(k, 0.0).toFloat()
                }
                val effectMap = HashMap<String, Boolean>()
                o.optJSONObject("effects")?.let { ef ->
                    for (k in ef.keys()) effectMap[k] = ef.optBoolean(k, false)
                }
                out.add(
                    Palette(
                        id = o.optString("id"),
                        name = o.optString("name"),
                        section = o.optString("section"),
                        sectionLabel = o.optString("sectionLabel"),
                        isDark = o.optBoolean("isDark", false),
                        colors = map,
                        group = o.optString("group", ""),
                        shape = shapeMap,
                        effects = effectMap,
                        alphaClean = o.optBoolean("alphaClean", false)
                    )
                )
            }
        } catch (t: Throwable) {
            Logs.e("Themes", t, "读取 palettes.json 失败")
        }
        cached = out
        return out
    }

    fun byId(ctx: Context, id: String): Palette? =
        palettes(ctx).firstOrNull { it.id == id }

    /** 解析当前主题属性（活动必须是已 setTheme 的 Activity）。 */
    fun color(ctx: Context, attr: Int): Int = attrColor(ctx, attr)

    fun attrColor(ctx: Context, attr: Int): Int {
        val tv = TypedValue()
        if (ctx.theme.resolveAttribute(attr, tv, true)) {
            if (tv.type >= TypedValue.TYPE_FIRST_COLOR_INT && tv.type <= TypedValue.TYPE_LAST_COLOR_INT) {
                return tv.data
            }
            if (tv.resourceId != 0) {
                try {
                    return ContextCompat.getColor(ctx, tv.resourceId)
                } catch (t: Throwable) {
                }
            }
        }
        return 0xFF000000.toInt()
    }

    /** 每个 Activity 在 super.onCreate 之前调用：按设置套用 64 套主题之一或默认纸色。 */
    fun applyTheme(activity: Activity) {
        try {
            Settings.init(activity)
            val id = Settings.themeId()
            val style = if (id.isEmpty()) R.style.Theme_Shinian
            else (PaletteStyles.styleRes(id) ?: R.style.Theme_Shinian)
            activity.setTheme(style)
            applyTransparentNav(activity)
        } catch (t: Throwable) {
            Logs.e("Themes", t, "应用主题失败")
        }
    }

    /**
     * 导航栏也和状态栏一样透明，让页面壁纸/窗口背景一直铺到屏幕最底。
     * 图标明暗跟随主题的 windowLightStatusBar，和状态栏保持一致。
     */
    fun applyTransparentNav(activity: Activity) {
        try {
            val w = activity.window
            w.navigationBarColor = Color.TRANSPARENT
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                w.isNavigationBarContrastEnforced = false
            }
            val tv = TypedValue()
            val light = activity.theme.resolveAttribute(
                android.R.attr.windowLightStatusBar, tv, true
            ) && tv.data != 0
            if (android.os.Build.VERSION.SDK_INT >= 26) {
                androidx.core.view.WindowCompat.getInsetsController(w, w.decorView)
                    .isAppearanceLightNavigationBars = light
            }
        } catch (t: Throwable) {
            Logs.e("Themes", t, "透明导航栏设置失败")
        }
    }

    private fun blend(base: Int, tint: Int, ratio: Float): Int {
        fun ch(c: Int, shift: Int) = (c shr shift) and 0xFF
        val r = (ch(base, 16) + (ch(tint, 16) - ch(base, 16)) * ratio).toInt().coerceIn(0, 255)
        val g = (ch(base, 8) + (ch(tint, 8) - ch(base, 8)) * ratio).toInt().coerceIn(0, 255)
        val b = (ch(base, 0) + (ch(tint, 0) - ch(base, 0)) * ratio).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    /** 选中一套主题并写入持久化颜色槽；传空字符串 = 恢复拾念原纸色。 */
    fun select(ctx: Context, id: String) {
        if (id.isEmpty()) {
            Settings.clearTheme()
            version++
            return
        }
        val p = byId(ctx, id) ?: return
        val accent = p.color("accent", 0xFFB08D4F.toInt())
        val ratio = if (p.isDark) 0.10f else 0.07f
        val card = blend(p.color("card", 0xFFFFFDF7.toInt()), accent, ratio)
        val panel = blend(p.color("panelBg", p.color("card", 0xFFFBF8F0.toInt())), accent, ratio)
        val ink = p.color("text", 0xFF23201A.toInt())
        val sub = p.color("subText", 0xFF8D8370.toInt())
        Settings.setThemePalette(
            id = p.id,
            bg = p.color("bg", 0xFFF6F2E8.toInt()),
            card = card,
            accent = accent,
            ink = ink,
            sub = sub,
            line = p.color("cardStroke", 0xFFE6DDC6.toInt()),
            panel = panel
        )
        // 完整 11 语义色槽：面板/底栏色也跟随主题，供新 UI 皮肤解析器使用
        Settings.setThemeExtraColors(
            mapOf(
                "panelText" to p.color("panelText", ink),
                "panelSub" to p.color("panelSub", sub),
                "barBg" to p.color("barBg", panel),
                "barText" to p.color("barText", ink)
            )
        )
        version++
    }
}

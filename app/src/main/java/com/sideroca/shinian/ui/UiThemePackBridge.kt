package com.sideroca.shinian.ui

import android.content.Context
import com.sideroca.shinian.Settings
import com.sideroca.shinian.Themes
import com.sideroca.shinian.core.ui.UiPack
import com.sideroca.shinian.core.ui.UiThemeSpec
import com.sideroca.shinian.editor.ui.SkinStore

/** 拾念现有 Settings(themeId) + SkinStore 色槽 ↔ 统一 ThemePack 的桥。 */
object UiThemePackBridge {
    fun currentTheme(ctx: Context): UiThemeSpec {
        val sk = SkinStore.load(ctx)
        val eff = LinkedHashMap<String, Boolean>()
        for ((k, v) in sk.effects) {
            eff[k] = when (v.lowercase()) {
                "1", "true", "on", "yes" -> true
                "0", "false", "off", "no" -> false
                else -> false
            }
        }
        return UiThemeSpec(
            paletteId = try { Settings.themeId() } catch (_: Throwable) { "" },
            colors = sk.colors,
            shapes = sk.shapes,
            effects = eff
        )
    }

    fun withCurrentTheme(ctx: Context, pack: UiPack): UiPack {
        val theme = currentTheme(ctx)
        return pack.copy(theme = theme, baseThemeId = theme.paletteId.ifBlank { pack.baseThemeId })
    }

    fun exportPackJsonWithTheme(ctx: Context): String =
        withCurrentTheme(ctx, UiControlRuntime.loadPack(ctx)).toJson().toString()

    /** 应用包内 theme 层；paletteId 非空会切 64 套基础主题，色槽/形状/质感覆盖写回 SkinStore。 */
    fun applyTheme(ctx: Context, theme: UiThemeSpec?): Boolean {
        if (theme == null) return false
        var applied = false
        try {
            if (theme.paletteId.isNotBlank()) {
                Themes.select(ctx, theme.paletteId)
                applied = true
            }
            if (theme.colors.isNotEmpty() || theme.shapes.isNotEmpty() || theme.effects.isNotEmpty()) {
                val cur = SkinStore.load(ctx)
                val eff = HashMap(cur.effects)
                for ((k, v) in theme.effects) eff[k] = v.toString()
                SkinStore.save(
                    ctx,
                    cur.copy(colors = theme.colors, shapes = theme.shapes, effects = eff)
                )
                applied = true
            }
        } catch (_: Throwable) {
        }
        return applied
    }
}

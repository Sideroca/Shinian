package com.sideroca.shinian.ui

import android.content.Context
import com.sideroca.shinian.R
import com.sideroca.shinian.Settings
import com.sideroca.shinian.Themes
import com.sideroca.shinian.core.ui.UiPalette
import com.sideroca.shinian.core.ui.UiThemeTokens

/** 拾念自己的主题 → 通用 UiThemeTokens 适配器（唯一把 R.attr/Themes 带进通用渲染器的薄桥）。 */
fun Context.shinianUiThemeTokens(): UiThemeTokens {
    val id = try { Settings.themeId() } catch (_: Throwable) { "" }
    val pal = if (id.isNotBlank()) try { Themes.byId(this, id) } catch (_: Throwable) { null } else null
    if (pal != null) {
        val uiPal = UiPalette(
            id = pal.id, name = pal.name, section = pal.section, sectionLabel = pal.sectionLabel,
            isDark = pal.isDark, group = pal.group, colors = pal.colors, shape = pal.shape,
            effects = pal.effects, derived = pal.derived, alphaClean = pal.alphaClean
        )
        return UiThemeTokens.fromPalette(uiPal)
    }
    return UiThemeTokens(
        ink = Themes.color(this, R.attr.cInk),
        sub = Themes.color(this, R.attr.cSub),
        accent = Themes.color(this, R.attr.cAccent),
        line = Themes.color(this, R.attr.cLine),
        danger = try { Themes.color(this, R.attr.cRed) } catch (_: Throwable) { 0xFFB33A3A.toInt() },
        surface = Themes.color(this, R.attr.cBg),
        card = Themes.color(this, R.attr.cCard),
        cardRadius = 12f,
        btnRadius = 12f,
        elev = 0f,
        solidBtn = true
    )
}

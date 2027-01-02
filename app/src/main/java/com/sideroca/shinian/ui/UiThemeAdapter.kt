package com.sideroca.shinian.ui

import android.content.Context
import com.sideroca.shinian.R
import com.sideroca.shinian.Settings
import com.sideroca.shinian.Themes
import com.sideroca.shinian.core.ui.UiPalette
import com.sideroca.shinian.core.ui.UiThemeTokens
import com.sideroca.shinian.editor.ui.SkinStore

/** 拾念自己的主题 → 通用 UiThemeTokens 适配器（唯一把 R.attr/Themes 带进通用渲染器的薄桥）。 */
fun Context.shinianUiThemeTokens(): UiThemeTokens {
    val id = try { Settings.themeId() } catch (_: Throwable) { "" }
    val pal = if (id.isNotBlank()) try { Themes.byId(this, id) } catch (_: Throwable) { null } else null
    val base = if (pal != null) {
        UiThemeTokens.fromPalette(
            UiPalette(
                id = pal.id, name = pal.name, section = pal.section, sectionLabel = pal.sectionLabel,
                isDark = pal.isDark, group = pal.group, colors = pal.colors, shape = pal.shape,
                effects = pal.effects, derived = pal.derived, alphaClean = pal.alphaClean
            )
        )
    } else {
        val ink = Themes.color(this, R.attr.cInk)
        val sub = Themes.color(this, R.attr.cSub)
        val accent = Themes.color(this, R.attr.cAccent)
        val line = Themes.color(this, R.attr.cLine)
        UiThemeTokens(
            ink = ink,
            sub = sub,
            accent = accent,
            line = line,
            danger = try { Themes.color(this, R.attr.cRed) } catch (_: Throwable) { 0xFFB33A3A.toInt() },
            surface = Themes.color(this, R.attr.cBg),
            card = Themes.color(this, R.attr.cCard),
            panelBg = Themes.color(this, R.attr.cPanel),
            panelText = Themes.color(this, R.attr.cPanelText),
            panelSub = Themes.color(this, R.attr.cPanelSub),
            barBg = Themes.color(this, R.attr.cBarBg),
            barText = Themes.color(this, R.attr.cBarText),
            cardStroke = line,
            cardRadius = 12f, btnRadius = 12f, elev = 0f, solidBtn = true
        )
    }
    // ThemeMix 的 11 色槽/形状/质感覆盖（SkinStore）叠加到 token 上，避免新旧两层各说各话
    try {
        val sk = SkinStore.load(this)
        fun c(token: String, fallback: Int): Int = sk.colors[token] ?: fallback
        fun sh(key: String, fallback: Float): Float = sk.shapes[key] ?: fallback
        fun ef(key: String, fallback: Boolean): Boolean = when (sk.effects[key]?.lowercase()) {
            "1", "true", "on", "yes" -> true
            "0", "false", "off", "no" -> false
            else -> fallback
        }
        return base.copy(
            ink = c("text", base.ink),
            sub = c("subText", base.sub),
            accent = c("accent", base.accent),
            line = c("cardStroke", base.line),
            surface = c("bg", base.surface),
            card = c("card", base.card),
            panelBg = c("panelBg", base.panelBg),
            panelText = c("panelText", base.panelText),
            panelSub = c("panelSub", base.panelSub),
            barBg = c("barBg", base.barBg),
            barText = c("barText", base.barText),
            cardStroke = c("cardStroke", base.cardStroke),
            cardRadius = sh("cardRadius", base.cardRadius),
            btnRadius = sh("btnRadius", base.btnRadius),
            elev = sh("elev", base.elev),
            solidBtn = ef("solidBtn", base.solidBtn)
        )
    } catch (_: Throwable) {
        return base
    }
}

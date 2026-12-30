package com.sideroca.shinian.ui

import android.content.Context
import com.sideroca.shinian.fx.BurnSound
import com.sideroca.shinian.Settings
import com.sideroca.shinian.Themes
import com.sideroca.shinian.core.ui.UiAudioBarSpec
import com.sideroca.shinian.core.ui.UiPack
import com.sideroca.shinian.core.ui.UiThemeSpec
import com.sideroca.shinian.core.ui.UiWallpaperSpec
import com.sideroca.shinian.editor.audio.AmbientAudioStore
import com.sideroca.shinian.editor.ui.SkinStore
import java.io.File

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
            effects = eff,
            fontFamily = try { Settings.editorFont() } catch (_: Throwable) { "" },
            noteFontSizeSp = try { Settings.noteFontSize() } catch (_: Throwable) { null },
            bodyStrokePct = try { Settings.bodyStroke() } catch (_: Throwable) { null },
            audioBar = try { Settings.audioBarSpec() } catch (_: Throwable) { UiAudioBarSpec.DEFAULT }
        )
    }

    fun withCurrentTheme(ctx: Context, pack: UiPack): UiPack {
        val theme = currentTheme(ctx)
        val wallpapers = LinkedHashMap(pack.wallpapers)
        if (wallpapers.isEmpty()) {
            try {
                val home = Settings.customFile(ctx, "page")
                if (home.exists() && home.length() > 0) wallpapers["home"] = UiWallpaperSpec(home.absolutePath, fit = "COVER")
                val settingsWall = Settings.settingsWallFile(ctx)
                if (Settings.settingsWallMode() == "custom" && settingsWall.exists() && settingsWall.length() > 0) {
                    wallpapers["settings"] = UiWallpaperSpec(settingsWall.absolutePath, fit = "COVER")
                }
                val panelWall = Settings.panelWallpaperFile(ctx)
                if (panelWall.exists() && panelWall.length() > 0) wallpapers["panel"] = UiWallpaperSpec(panelWall.absolutePath, fit = "COVER")
            } catch (_: Throwable) {}
        }
        val audio = LinkedHashMap(pack.audio)
        try {
            if (audio.isEmpty()) {
                val burn = BurnSound.customFile(ctx)
                if (burn != null && burn.exists() && burn.length() > 0) audio["delete"] = burn.absolutePath
                val amb = AmbientAudioStore.loadKey(ctx, AmbientAudioStore.homeKey(Settings.currentPage()))
                if (amb.path.isNotBlank() && File(amb.path).exists()) audio["ambient"] = amb.path
            }
            if (!audio.containsKey("click")) {
                val click = UiClickSound.currentFile(ctx)
                if (click != null && click.exists()) audio["click"] = click.absolutePath
            }
            if (!audio.containsKey("click.tap")) {
                val tap = Settings.blankClickSoundPath().takeIf { it.isNotBlank() }
                if (tap != null && File(tap).exists()) audio["click.tap"] = tap
            }
            if (!audio.containsKey("click.cursor")) {
                val cur = Settings.cursorClickSoundPath().takeIf { it.isNotBlank() }
                if (cur != null && File(cur).exists()) audio["click.cursor"] = cur
            }
        } catch (_: Throwable) {}
        return pack.copy(
            theme = theme,
            baseThemeId = theme.paletteId.ifBlank { pack.baseThemeId },
            wallpapers = wallpapers,
            audio = audio
        )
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
            if (theme.fontFamily.isNotBlank()) {
                Settings.setEditorFont(theme.fontFamily)
                applied = true
            }
            theme.noteFontSizeSp?.let {
                Settings.setNoteFontSize(it.coerceIn(12f, 24f))
                applied = true
            }
            theme.bodyStrokePct?.let {
                Settings.setBodyStroke(it.coerceIn(0, 8))
                applied = true
            }
            if (!theme.audioBar.isDefault) {
                Settings.setAudioBarSpec(theme.audioBar)
                applied = true
            }
        } catch (_: Throwable) {
        }
        return applied
    }
}

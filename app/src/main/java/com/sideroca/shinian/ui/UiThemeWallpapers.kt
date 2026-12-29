package com.sideroca.shinian.ui

import android.content.Context
import com.sideroca.shinian.Settings
import com.sideroca.shinian.core.ui.UiPack
import java.io.File

/** 把主题包里的壁纸数据应用到拾念的 Settings 壁纸系统（用户导入时勾选后才调用）。 */
object UiThemeWallpapers {
    fun apply(ctx: Context, pack: UiPack): List<String> {
        val applied = ArrayList<String>()
        for ((rawKey, rawPath) in pack.wallpapers) {
            if (rawPath.isBlank()) continue
            val src = File(rawPath).let { if (it.isAbsolute) it else File(ctx.filesDir, rawPath) }
            if (!src.exists() || src.length() <= 0L) continue
            try {
                when (rawKey.lowercase()) {
                    "home", "page" -> {
                        if (Settings.applyHomeWallpaperFileToAllPages(ctx, src)) applied.add("home")
                    }
                    "settings", "settings_page", "look" -> {
                        src.copyTo(Settings.settingsWallFile(ctx), overwrite = true)
                        Settings.setSettingsWallMode("custom")
                        applied.add("settings")
                    }
                    "panel", "note_panel" -> {
                        src.copyTo(Settings.panelWallpaperFile(ctx), overwrite = true)
                        applied.add("panel")
                    }
                }
            } catch (_: Throwable) {
            }
        }
        return applied
    }
}

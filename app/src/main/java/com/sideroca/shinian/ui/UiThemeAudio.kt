package com.sideroca.shinian.ui

import android.content.Context
import com.sideroca.shinian.Settings
import com.sideroca.shinian.core.ui.UiPack
import com.sideroca.shinian.editor.audio.AmbientAudioStore
import com.sideroca.shinian.editor.audio.AmbientConfig
import java.io.File

/** 应用主题包里的音频：delete=删除燃烧音效，ambient=当前首页氛围音乐。 */
object UiThemeAudio {
    fun apply(ctx: Context, pack: UiPack): List<String> {
        val applied = ArrayList<String>()
        for ((rawKey, rawPath) in pack.audio) {
            if (rawPath.isBlank()) continue
            val src = File(rawPath).let { if (it.isAbsolute) it else File(ctx.filesDir, rawPath) }
            if (!src.exists() || src.length() <= 0L) continue
            try {
                when (rawKey.lowercase()) {
                    "delete", "burn" -> {
                        val ext = src.extension.ifBlank { "mp3" }
                        ctx.filesDir.listFiles()?.forEach { f ->
                            if (f.name.startsWith("burn_custom.")) f.delete()
                        }
                        val out = File(ctx.filesDir, "burn_custom.$ext")
                        src.copyTo(out, overwrite = true)
                        Settings.setBurnSound("custom")
                        applied.add("delete")
                    }
                    "click", "click_sound" -> {
                        val ext = src.extension.ifBlank { "ogg" }
                        ctx.filesDir.listFiles()?.forEach { f ->
                            if (f.name.startsWith("ui_click_sound.")) f.delete()
                        }
                        src.copyTo(File(ctx.filesDir, "ui_click_sound.$ext"), overwrite = true)
                        UiClickSound.reset()
                        applied.add("click")
                    }
                    "ambient", "home_audio" -> {
                        val dir = File(ctx.filesDir, "ambient").apply { mkdirs() }
                        val ext = src.extension.ifBlank { "mp3" }
                        val out = File(dir, "amb_theme_${System.currentTimeMillis()}.$ext")
                        src.copyTo(out, overwrite = true)
                        val key = AmbientAudioStore.homeKey(Settings.currentPage())
                        val old = AmbientAudioStore.loadKey(ctx, key)
                        AmbientAudioStore.saveKey(
                            ctx, key,
                            AmbientConfig(path = out.absolutePath, volumePct = old.volumePct, enabled = true)
                        )
                        try { if (old.path.isNotBlank() && old.path != out.absolutePath) File(old.path).delete() } catch (_: Throwable) {}
                        applied.add("ambient")
                    }
                }
            } catch (_: Throwable) {
            }
        }
        return applied
    }
}

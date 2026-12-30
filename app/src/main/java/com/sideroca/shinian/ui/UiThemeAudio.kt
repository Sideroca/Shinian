package com.sideroca.shinian.ui

import android.content.Context
import com.sideroca.shinian.Settings
import com.sideroca.shinian.core.ui.UiPack
import com.sideroca.shinian.editor.audio.AmbientAudioStore
import com.sideroca.shinian.editor.audio.AmbientConfig
import java.io.File

/** 应用主题包里的音频：delete=删除燃烧音效，ambient=当前首页氛围音乐，click/click.tap/click.cursor=点击音效。 */
object UiThemeAudio {
    private fun copyClickSlot(ctx: Context, slot: String, src: File): File {
        val dir = File(ctx.filesDir, "clicks").apply { mkdirs() }
        val ext = src.extension.ifBlank { "ogg" }
        dir.listFiles()?.forEach { f ->
            if (f.name.startsWith("$slot.")) try { f.delete() } catch (_: Throwable) {}
        }
        val out = File(dir, "$slot.$ext")
        src.copyTo(out, overwrite = true)
        return out
    }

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
                        val out = copyClickSlot(ctx, "global", src)
                        Settings.setClickSoundPath(out.absolutePath)
                        UiClickSound.reset()
                        applied.add("click")
                    }
                    "click.tap", "tap", "click_blank" -> {
                        val out = copyClickSlot(ctx, "tap", src)
                        Settings.setBlankClickSoundPath(out.absolutePath)
                        UiClickSound.reset()
                        applied.add("tap")
                    }
                    "click.cursor", "cursor", "click_cursor" -> {
                        val out = copyClickSlot(ctx, "cursor", src)
                        Settings.setCursorClickSoundPath(out.absolutePath)
                        UiClickSound.reset()
                        applied.add("cursor")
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

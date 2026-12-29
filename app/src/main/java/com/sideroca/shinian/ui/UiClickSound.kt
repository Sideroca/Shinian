package com.sideroca.shinian.ui

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import java.io.File

/** 主题包带来的通用点击音效：ui_click_sound.*，SoundPool 播放，短节流。 */
object UiClickSound {
    private var pool: SoundPool? = null
    private var soundId: Int = 0
    private var loadedPath: String = ""
    private var lastPlay = 0L

    fun currentFile(ctx: Context): File? =
        ctx.filesDir.listFiles()?.firstOrNull { it.name.startsWith("ui_click_sound.") && it.length() > 0 }

    fun reset() {
        try { pool?.release() } catch (_: Throwable) {}
        pool = null
        soundId = 0
        loadedPath = ""
    }

    fun play(ctx: Context) {
        try {
            val now = System.currentTimeMillis()
            if (now - lastPlay < 55L) return
            val f = currentFile(ctx) ?: return
            val p = pool ?: SoundPool.Builder()
                .setMaxStreams(2)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .build().also { pool = it }
            if (loadedPath != f.absolutePath || soundId == 0) {
                soundId = p.load(f.absolutePath, 1)
                loadedPath = f.absolutePath
            }
            if (soundId != 0) {
                lastPlay = now
                p.play(soundId, 0.55f, 0.55f, 1, 0, 1f)
            }
        } catch (_: Throwable) {
        }
    }
}

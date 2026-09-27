package com.sideroca.shinian

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.net.Uri
import java.io.File
import java.io.FileOutputStream

/** 删除文字的「燃烧」音效：内置（篝火噼啪）/ 自定义（导入音频）。
 *  进程级单例；140ms 节流，避免连删时机关枪。 */
object BurnSound {

    private var pool: SoundPool? = null
    private var defSnd = 0
    private var cusSnd = 0
    private var cusPath = ""
    private var last = 0L

    private fun pool(c: Context): SoundPool {
        var sp = pool
        if (sp == null) {
            sp = SoundPool.Builder()
                .setMaxStreams(3)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .build()
            defSnd = sp.load(c.applicationContext, R.raw.burn_crackle, 1)
            pool = sp
        }
        return sp
    }

    fun customFile(c: Context): File? {
        return c.filesDir.listFiles()?.firstOrNull { it.name.startsWith("burn_custom.") && it.length() > 200 }
    }

    fun play(c: Context, force: Boolean = false) {
        try {
            val now = System.currentTimeMillis()
            if (!force && now - last < 140) return
            last = now
            val sp = pool(c)
            if (Settings.burnSound() == "custom") {
                val f = customFile(c)
                if (f != null) {
                    if (cusPath != f.absolutePath || cusSnd == 0) {
                        cusSnd = sp.load(f.absolutePath, 1)
                        cusPath = f.absolutePath
                    }
                    if (cusSnd != 0) {
                        sp.play(cusSnd, 0.28f, 0.28f, 1, 0, 1f)
                        return
                    }
                }
            }
            sp.play(defSnd, 0.24f, 0.24f, 1, 0, 1f)
        } catch (e: Exception) {
        }
    }

    /** 导入音频保存为自定义音效；返回是否成功 */
    fun saveImported(c: Context, uri: Uri): Boolean {
        return try {
            val mime = c.contentResolver.getType(uri) ?: ""
            val ext = when (mime) {
                "audio/mpeg" -> "mp3"
                "audio/ogg" -> "ogg"
                "audio/wav", "audio/x-wav" -> "wav"
                "audio/mp4", "audio/x-m4a", "audio/aac" -> "m4a"
                else -> "dat"
            }
            c.filesDir.listFiles()?.forEach { f -> if (f.name.startsWith("burn_custom.")) f.delete() }
            val out = File(c.filesDir, "burn_custom.$ext")
            c.contentResolver.openInputStream(uri)?.use { ins ->
                FileOutputStream(out).use { outs -> ins.copyTo(outs) }
            } ?: return false
            if (out.length() < 200) return false
            Settings.setBurnSound("custom")
            cusPath = ""
            cusSnd = 0
            true
        } catch (e: Exception) {
            false
        }
    }
}

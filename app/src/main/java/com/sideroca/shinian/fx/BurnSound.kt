package com.sideroca.shinian.fx
import com.sideroca.shinian.*

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.net.Uri
import java.io.File
import java.io.FileOutputStream

/** 删除文字的「燃烧」音效：内置（篝火噼啪）/ 自定义（导入音频）。
 *  进程级单例；140ms 节流，避免连删时机关枪。 */
object BurnSound {

    // 音量：用户要求「适度放大」→ 在原值基础上 +30%（0.34→0.442、0.36→0.468，取整）。
    // 仍然刻意压着 —— 它是"背景质感"，不是"提示音"。想再调就改这两个数。
    private const val VOL_DEFAULT = 0.44f
    private const val VOL_CUSTOM = 0.47f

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
                        .setUsage(AudioAttributes.USAGE_MEDIA)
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

    /** 提前把音频池和默认音效加载好：第一次按回车/删字就不会“没声音”。 */
    fun warmUp(c: Context) {
        try {
            val sp = pool(c)
            if (defSnd == 0) defSnd = sp.load(c.applicationContext, R.raw.burn_crackle, 1)
        } catch (e: Exception) {
        }
    }

    fun play(c: Context, force: Boolean = false) {
        try {
            if (!force && !Settings.burnSoundEnabled()) return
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
                        sp.play(cusSnd, VOL_CUSTOM, VOL_CUSTOM, 1, 0, 1f)
                        return
                    }
                }
            }
            sp.play(defSnd, VOL_DEFAULT, VOL_DEFAULT, 1, 0, 1f)
        } catch (e: Exception) {
        }
    }

    /** 按文件头判真实音频格式（比 MIME 可靠：很多选择器给不出 MIME，或只给 application/octet-stream） */
    private fun sniffExt(f: File): String? {
        return try {
            val h = ByteArray(12)
            java.io.FileInputStream(f).use { ins -> if (ins.read(h) < 12) return null }
            val tag = String(h, 0, 4, Charsets.US_ASCII)
            val b0 = h[0].toInt() and 0xFF
            val b1 = h[1].toInt() and 0xFF
            when {
                tag == "RIFF" && String(h, 8, 4, Charsets.US_ASCII) == "WAVE" -> "wav"
                tag == "OggS" -> "ogg"
                tag.startsWith("ID3") -> "mp3"
                b0 == 0xFF && (b1 and 0xE0) == 0xE0 -> "mp3"           // MPEG 帧同步
                String(h, 4, 4, Charsets.US_ASCII) == "ftyp" -> "m4a"  // AAC in MP4/M4A
                else -> null
            }
        } catch (e: Exception) {
            null
        }
    }

    /** 导入音频保存为自定义音效；返回是否成功。
     *  不认识的格式**直接拒绝**——旧版会存成 `burn_custom.dat`，SoundPool 加载失败且悄无声息，
     *  界面上却显示"已应用自定义音效"，属于最坏的那种 bug。 */
    fun saveImported(c: Context, uri: Uri): Boolean {
        val tmp = File(c.cacheDir, "burn_import.tmp")
        return try {
            c.contentResolver.openInputStream(uri)?.use { ins ->
                FileOutputStream(tmp).use { outs -> ins.copyTo(outs) }
            } ?: return false
            if (tmp.length() < 200) {
                tmp.delete()
                return false
            }
            val ext = sniffExt(tmp)
            if (ext == null) {
                tmp.delete()
                return false
            }
            c.filesDir.listFiles()?.forEach { f -> if (f.name.startsWith("burn_custom.")) f.delete() }
            val out = File(c.filesDir, "burn_custom.$ext")
            tmp.copyTo(out, overwrite = true)
            tmp.delete()
            Settings.setBurnSound("custom")
            cusPath = ""
            cusSnd = 0
            true
        } catch (e: Exception) {
            try {
                tmp.delete()
            } catch (ignored: Exception) {
            }
            false
        }
    }
}

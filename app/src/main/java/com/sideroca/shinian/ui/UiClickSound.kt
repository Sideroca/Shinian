package com.sideroca.shinian.ui

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import android.net.Uri
import android.os.SystemClock
import com.sideroca.shinian.Settings
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * 全局点击音播放器：
 * - 多个音效路径分别缓存 SoundPool SoundId（异步加载、各自节流、多流并发）；
 * - 没有自定义音/文件缺失时播放内置短音（SoundPool 预加载），加载前用
 *   AudioManager.playSoundEffect(FX_KEY_CLICK) 兜底，保证默认有点击声；
 * - 总开关在 Settings.clickSoundEnabled()，音量在 Settings.clickSoundVolumePct()。
 */
object UiClickSound {
    private const val THROTTLE_MS = 45L
    private const val FALLBACK_THROTTLE_MS = 55L
    private const val MAX_STREAMS = 6

    private val lock = Any()
    private var pool: SoundPool? = null
    /** 已加载完成：canonical path -> SoundId */
    private val loadedIds = HashMap<String, Int>()
    /** 正在加载：canonical path */
    private val loadingPaths = HashSet<String>()
    /** 加载中 sampleId -> path */
    private val pendingSamplePaths = HashMap<Int, String>()
    /** 每个路径各自节流：path -> 上次播放时间 */
    private val lastPlayByPath = HashMap<String, Long>()
    private var lastFallbackPlay = 0L
    private var builtinPath: String = ""

    fun currentFile(ctx: Context): File? {
        val configured = try { Settings.clickSoundPath() } catch (_: Throwable) { "" }
        resolveFile(ctx, configured)?.let { return it }
        return try {
            ctx.filesDir.listFiles()?.firstOrNull {
                it.name.startsWith("ui_click_sound.") && it.length() > 0
            }
        } catch (_: Throwable) {
            null
        }
    }

    fun resolveFile(ctx: Context, rawPath: String): File? {
        if (rawPath.isBlank()) return null
        return try {
            val f = File(rawPath).let { if (it.isAbsolute) it else File(ctx.filesDir, rawPath) }
            if (f.exists() && f.length() > 0L) f else null
        } catch (_: Throwable) {
            null
        }
    }

    /** 在 App 启动时调用：建 SoundPool 并预加载内置默认短音 + 设置里已配置的音效。 */
    fun warmUp(ctx: Context) {
        try {
            val builtin = ensureBuiltinFile(ctx)
            synchronized(lock) {
                ensurePoolLocked()
                loadIfNeededLocked(builtin.absolutePath)
            }
            for (p in listOf(
                Settings.clickSoundPath(),
                Settings.blankClickSoundPath(),
                Settings.cursorClickSoundPath()
            )) {
                preload(ctx, p)
            }
        } catch (t: Throwable) {
            throw RuntimeException("WARMUP_DIAG=" + t.stackTraceToString().replace("\n", " | ").take(3000), t)
        }
    }

    fun preload(ctx: Context, rawPath: String?) {
        if (rawPath.isNullOrBlank()) return
        val f = resolveFile(ctx, rawPath) ?: return
        try {
            synchronized(lock) {
                ensurePoolLocked()
                loadIfNeededLocked(f.absolutePath)
            }
        } catch (_: Throwable) {
        }
    }

    /** 播放指定路径；path 为空或文件不存在则播放内置/系统默认短音。 */
    fun play(ctx: Context, path: String? = null) {
        try {
            if (!Settings.clickSoundEnabled()) return
            val volume = (Settings.clickSoundVolumePct() / 100f).coerceIn(0f, 1f)
            val now = SystemClock.uptimeMillis()
            val custom = resolveFile(ctx, path.orEmpty())
            if (custom != null) {
                val key = custom.absolutePath
                val played = synchronized(lock) {
                    if (now - (lastPlayByPath[key] ?: 0L) < THROTTLE_MS) return
                    val id = loadedIds[key]
                    if (id != null) {
                        val stream = safePlayLocked(id, volume)
                        if (stream != 0) {
                            lastPlayByPath[key] = now
                            return
                        }
                    } else {
                        loadIfNeededLocked(key)
                    }
                    false
                }
                if (played) return
            }
            playDefault(ctx, volume, now)
        } catch (_: Throwable) {
        }
    }

    /** 测试用：读取当前 SoundPool（用于 Robolectric ShadowSoundPool 模拟加载完成/校验播放记录）。 */
    internal fun soundPoolForTest(): SoundPool? = synchronized(lock) { pool }

    private fun playDefault(ctx: Context, volume: Float, now: Long) {
        val builtin = try { ensureBuiltinFile(ctx) } catch (_: Throwable) { null }
        if (builtin != null) {
            val key = builtin.absolutePath
            synchronized(lock) {
                ensurePoolLocked()
                val id = loadedIds[key]
                if (id != null) {
                    if (now - (lastPlayByPath[key] ?: 0L) < THROTTLE_MS) return
                    val stream = safePlayLocked(id, volume)
                    if (stream != 0) {
                        lastPlayByPath[key] = now
                        return
                    }
                } else {
                    loadIfNeededLocked(key)
                }
            }
        }
        if (now - lastFallbackPlay < FALLBACK_THROTTLE_MS) return
        lastFallbackPlay = now
        try {
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            am?.playSoundEffect(AudioManager.FX_KEY_CLICK, volume)
        } catch (_: Throwable) {
        }
    }

    private fun ensurePoolLocked(): SoundPool {
        pool?.let { return it }
        val p = SoundPool.Builder()
            .setMaxStreams(MAX_STREAMS)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .build()
        p.setOnLoadCompleteListener { _, sampleId, status ->
            synchronized(lock) {
                val path = pendingSamplePaths.remove(sampleId) ?: return@setOnLoadCompleteListener
                loadingPaths.remove(path)
                if (status == 0 && path.isNotEmpty()) {
                    loadedIds[path] = sampleId
                }
            }
        }
        pool = p
        return p
    }

    private fun loadIfNeededLocked(path: String) {
        if (path.isBlank() || loadedIds.containsKey(path) || loadingPaths.contains(path)) return
        val p = ensurePoolLocked()
        loadingPaths.add(path)
        val sampleId = try {
            p.load(path, 1)
        } catch (_: Throwable) {
            0
        }
        if (sampleId != 0) {
            pendingSamplePaths[sampleId] = path
        } else {
            loadingPaths.remove(path)
        }
    }

    private fun safePlayLocked(soundId: Int, volume: Float): Int {
        return try {
            pool?.play(soundId, volume, volume, 1, 0, 1f) ?: 0
        } catch (_: Throwable) {
            0
        }
    }

    fun reset() {
        synchronized(lock) {
            try { pool?.release() } catch (_: Throwable) {}
            pool = null
            loadedIds.clear()
            loadingPaths.clear()
            pendingSamplePaths.clear()
            lastPlayByPath.clear()
            lastFallbackPlay = 0L
            builtinPath = ""
        }
    }

    /** 复制用户选择的音频到应用私有目录；返回落盘文件（失败 null）。调用后缓存已重置。 */
    fun importFile(ctx: Context, slot: String, uri: Uri): File? {
        return try {
            val dir = File(ctx.filesDir, "clicks").apply { mkdirs() }
            val safeSlot = slot.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "click" }
            val ext = guessAudioExtension(ctx, uri)
            dir.listFiles()?.forEach { f ->
                if (f.name.startsWith("$safeSlot.")) try { f.delete() } catch (_: Throwable) {}
            }
            val out = File(dir, "$safeSlot.$ext")
            ctx.contentResolver.openInputStream(uri)?.use { ins ->
                out.outputStream().use { outs -> ins.copyTo(outs) }
            } ?: return null
            if (out.length() <= 0L) {
                try { out.delete() } catch (_: Throwable) {}
                return null
            }
            reset()
            out
        } catch (_: Throwable) {
            null
        }
    }

    private fun guessAudioExtension(ctx: Context, uri: Uri): String {
        val mime = try { ctx.contentResolver.getType(uri).orEmpty().lowercase() } catch (_: Throwable) { "" }
        when {
            mime.contains("mpeg") || mime.contains("mp3") -> return "mp3"
            mime.contains("ogg") -> return "ogg"
            mime.contains("wav") || mime.contains("wave") -> return "wav"
            mime.contains("mp4") || mime.contains("m4a") || mime.contains("aac") -> return "m4a"
            mime.contains("amr") -> return "amr"
            mime.contains("flac") -> return "flac"
        }
        val name = try { uri.lastPathSegment.orEmpty() } catch (_: Throwable) { "" }
        val ext = name.substringAfterLast('.', "").lowercase()
        return if (ext in setOf("mp3", "ogg", "wav", "m4a", "aac", "amr", "flac")) ext else "ogg"
    }

    /** 内置默认短音：约 35ms 的衰减高频 click，写成 16-bit mono WAV；不依赖系统音效开关。 */
    private fun ensureBuiltinFile(ctx: Context): File {
        synchronized(lock) {
            if (builtinPath.isNotEmpty()) {
                val f = File(builtinPath)
                if (f.exists() && f.length() > 44L) return f
            }
        }
        val dir = ctx.cacheDir ?: ctx.filesDir
        val f = File(dir, "shinian_builtin_click_v1.wav")
        if (!f.exists() || f.length() <= 44L) {
            try {
                f.writeBytes(buildClickWavBytes())
            } catch (_: Throwable) {
            }
        }
        synchronized(lock) { builtinPath = f.absolutePath }
        return f
    }

    private fun buildClickWavBytes(): ByteArray {
        val sampleRate = 22050
        val samples = sampleRate * 35 / 1000
        val pcm = ByteArray(samples * 2)
        for (i in 0 until samples) {
            val t = i.toFloat() / sampleRate
            val env = exp(-t * 110f)
            val tone = sin(2.0 * PI * 1650.0 * t).toFloat() * 0.65f +
                sin(2.0 * PI * 2800.0 * t).toFloat() * 0.22f
            val v = (tone * env * 0.62f * 32767f).toInt().coerceIn(-32768, 32767)
            pcm[i * 2] = (v and 0xFF).toByte()
            pcm[i * 2 + 1] = ((v shr 8) and 0xFF).toByte()
        }
        val out = ByteArrayOutputStream()
        fun le16(v: Int) {
            out.write(v and 0xFF); out.write((v shr 8) and 0xFF)
        }
        fun le32(v: Int) {
            out.write(v and 0xFF); out.write((v shr 8) and 0xFF)
            out.write((v shr 16) and 0xFF); out.write((v shr 24) and 0xFF)
        }
        val dataLen = pcm.size
        out.write("RIFF".toByteArray(Charsets.US_ASCII))
        le32(36 + dataLen)
        out.write("WAVE".toByteArray(Charsets.US_ASCII))
        out.write("fmt ".toByteArray(Charsets.US_ASCII))
        le32(16)
        le16(1) // PCM
        le16(1) // mono
        le32(sampleRate)
        le32(sampleRate * 2)
        le16(2)
        le16(16)
        out.write("data".toByteArray(Charsets.US_ASCII))
        le32(dataLen)
        out.write(pcm)
        return out.toByteArray()
    }
}

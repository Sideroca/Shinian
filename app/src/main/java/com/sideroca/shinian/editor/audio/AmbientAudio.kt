package com.sideroca.shinian.editor.audio

import android.content.Context
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import org.json.JSONObject
import java.io.File

/** 笔记级氛围音乐配置（独立于笔记内容块，不在正文显示媒体块）。 */
data class AmbientConfig(
    val path: String = "",
    val volumePct: Int = 55,
    val enabled: Boolean = true
)

object AmbientAudioStore {
    private fun dir(ctx: Context): File = File(ctx.filesDir, "ambient").apply { mkdirs() }
    private fun cfgFile(ctx: Context, key: String): File = File(dir(ctx), "$key.json")

    fun loadKey(ctx: Context, key: String): AmbientConfig {
        val f = cfgFile(ctx, key)
        if (!f.exists()) return AmbientConfig()
        return try {
            val o = JSONObject(f.readText())
            AmbientConfig(
                path = o.optString("path", ""),
                volumePct = o.optInt("volumePct", 55).coerceIn(0, 100),
                enabled = o.optBoolean("enabled", true)
            )
        } catch (_: Throwable) { AmbientConfig() }
    }

    fun saveKey(ctx: Context, key: String, cfg: AmbientConfig) {
        try {
            cfgFile(ctx, key).writeText(JSONObject()
                .put("path", cfg.path)
                .put("volumePct", cfg.volumePct.coerceIn(0, 100))
                .put("enabled", cfg.enabled).toString())
        } catch (_: Throwable) {}
    }

    fun importAudioKey(ctx: Context, key: String, uri: Uri): AmbientConfig? {
        return try {
            val ext = when (ctx.contentResolver.getType(uri)?.lowercase() ?: "") {
                "audio/mpeg", "audio/mp3" -> "mp3"
                "audio/wav", "audio/x-wav" -> "wav"
                "audio/ogg" -> "ogg"
                "audio/flac" -> "flac"
                else -> "m4a"
            }
            val dest = File(dir(ctx), "amb_${key}_${System.currentTimeMillis()}.$ext")
            val inp = ctx.contentResolver.openInputStream(uri) ?: return null
            inp.use { i -> dest.outputStream().use { o -> i.copyTo(o) } }
            if (dest.length() <= 0L) { dest.delete(); return null }
            val old = loadKey(ctx, key)
            val cfg = AmbientConfig(path = dest.absolutePath, volumePct = old.volumePct, enabled = true)
            saveKey(ctx, key, cfg)
            try { if (old.path.isNotEmpty() && old.path != cfg.path) File(old.path).delete() } catch (_: Throwable) {}
            cfg
        } catch (_: Throwable) { null }
    }

    fun clearKey(ctx: Context, key: String) {
        val old = loadKey(ctx, key)
        try { if (old.path.isNotEmpty()) File(old.path).delete() } catch (_: Throwable) {}
        try { cfgFile(ctx, key).delete() } catch (_: Throwable) {}
    }

    fun noteKey(noteId: Long): String = "note_$noteId"
    fun homeKey(pageId: Long): String = "home_$pageId"
    fun load(ctx: Context, noteId: Long): AmbientConfig = loadKey(ctx, noteKey(noteId))
    fun save(ctx: Context, noteId: Long, cfg: AmbientConfig) = saveKey(ctx, noteKey(noteId), cfg)
    fun importAudio(ctx: Context, noteId: Long, uri: Uri): AmbientConfig? = importAudioKey(ctx, noteKey(noteId), uri)
    fun clear(ctx: Context, noteId: Long) = clearKey(ctx, noteKey(noteId))
}

/** 单独的循环氛围播放器，不与正文内音频对象抢同一播放器。 */
class AmbientAudioPlayer {
    private var mp: MediaPlayer? = null
    private var prepared = false
    private var wantPlaying = true
    private var volumePct = 55
    private var currentPath = ""
    fun currentPath(): String = currentPath
    fun isPlaying(): Boolean = mp?.let { try { it.isPlaying } catch (_: Throwable) { false } } ?: false

    fun play(path: String, volumePct: Int) {
        if (path.isBlank() || !File(path).exists()) return
        if (currentPath == path && mp != null) { setVolume(volumePct); resume(); return }
        stop()
        currentPath = path
        this.volumePct = volumePct.coerceIn(0, 100)
        wantPlaying = true
        try {
            val p = MediaPlayer()
            p.setAudioStreamType(AudioManager.STREAM_MUSIC)
            p.setDataSource(path)
            p.isLooping = true
            val v = this.volumePct / 100f
            p.setVolume(v, v)
            p.setOnPreparedListener {
                prepared = true
                if (wantPlaying) try { it.start() } catch (_: Throwable) {}
            }
            p.setOnErrorListener { _, _, _ -> stop(); true }
            p.prepareAsync()
            mp = p
        } catch (_: Throwable) {
            stop()
        }
    }

    fun setVolume(pct: Int) {
        volumePct = pct.coerceIn(0, 100)
        val v = volumePct / 100f
        try { mp?.setVolume(v, v) } catch (_: Throwable) {}
    }

    fun pause() {
        wantPlaying = false
        try { if (mp?.isPlaying == true) mp?.pause() } catch (_: Throwable) {}
    }

    fun resume() {
        wantPlaying = true
        val p = mp ?: return
        try { if (prepared && !p.isPlaying) p.start() } catch (_: Throwable) {}
    }

    fun stop() {
        wantPlaying = false
        prepared = false
        val p = mp
        mp = null
        currentPath = ""
        try { p?.stop() } catch (_: Throwable) {}
        try { p?.release() } catch (_: Throwable) {}
    }
}

/**
 * App 级唯一氛围音乐播放器（首页/笔记/其他页面共用）：
 * - 只要 App 还在前台，同一首氛围音乐持续播放；切到另一个配置了氛围音乐的页面时切换到新曲；
 * - 没有氛围音乐的页面不打断当前音乐；
 * - App 切后台只 pause 不释放，回到前台从原进度继续；
 * - 同一个 path 再次 play 也是继续进度，不从头开始。
 */
object AmbientAudioController {
    private var mp: MediaPlayer? = null
    private var prepared = false
    private var wantPlaying = true
    private var volumePct = 55
    private var currentPath = ""
    private var appForeground = true
    private var startedActivities = 0

    fun currentPath(): String = currentPath
    fun isPlaying(): Boolean = mp?.let { try { it.isPlaying } catch (_: Throwable) { false } } ?: false
    fun isWanted(): Boolean = wantPlaying

    fun play(path: String, volumePct: Int) {
        if (path.isBlank() || !File(path).exists()) return
        if (currentPath == path && mp != null) {
            setVolume(volumePct)
            wantPlaying = true
            if (appForeground) resumeInternal()
            return
        }
        releaseInternal()
        currentPath = path
        this.volumePct = volumePct.coerceIn(0, 100)
        wantPlaying = true
        try {
            val p = MediaPlayer()
            p.setAudioStreamType(AudioManager.STREAM_MUSIC)
            p.setDataSource(path)
            p.isLooping = true
            val v = this.volumePct / 100f
            p.setVolume(v, v)
            p.setOnPreparedListener {
                prepared = true
                if (wantPlaying && appForeground) try { it.start() } catch (_: Throwable) {}
            }
            p.setOnErrorListener { _, _, _ -> stop(); true }
            p.prepareAsync()
            mp = p
        } catch (_: Throwable) {
            stop()
        }
    }

    fun setVolume(pct: Int) {
        volumePct = pct.coerceIn(0, 100)
        val v = volumePct / 100f
        try { mp?.setVolume(v, v) } catch (_: Throwable) {}
    }

    /** 暂停但保留当前曲目与进度（页面关闭氛围/App 切后台都用它）。 */
    fun pause() {
        wantPlaying = false
        pauseInternal()
    }

    /** 彻底停止并释放（仅移除氛围音乐/切换曲目前清理时用）。 */
    fun stop() {
        wantPlaying = false
        releaseInternal()
    }

    fun stopIfPath(path: String) {
        if (path.isNotEmpty() && currentPath == path) stop()
    }

    private fun pauseInternal() {
        try { if (mp?.isPlaying == true) mp?.pause() } catch (_: Throwable) {}
    }

    private fun resumeInternal() {
        val p = mp ?: return
        try { if (prepared && !p.isPlaying) p.start() } catch (_: Throwable) {}
    }

    private fun releaseInternal() {
        prepared = false
        currentPath = ""
        val p = mp
        mp = null
        try { p?.stop() } catch (_: Throwable) {}
        try { p?.release() } catch (_: Throwable) {}
    }

    fun onActivityStarted() {
        startedActivities += 1
        if (startedActivities == 1) {
            appForeground = true
            if (wantPlaying) resumeInternal()
        }
    }

    fun onActivityStopped() {
        if (startedActivities > 0) startedActivities -= 1
        if (startedActivities == 0) {
            appForeground = false
            pauseInternal()
        }
    }
}

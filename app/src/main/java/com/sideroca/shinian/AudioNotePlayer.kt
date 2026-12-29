package com.sideroca.shinian

import android.media.MediaPlayer

/** 正文音频条的单一播放器：点击同一条暂停/继续，点击另一条切换；播放完成自动清状态。
 *  播放中通过 AudioNoteService 保持前台，锁屏/切后台继续播放，直到用户暂停/停止/播完。 */
object AudioNotePlayer {
    private var mp: MediaPlayer? = null
    private var currentPath: String? = null
    @Volatile private var prepared = false
    @Volatile private var currentTitle: String? = null
    var onStateChanged: (() -> Unit)? = null

    // 拖动进度条时的预览位置：先让画面跟手，松手才真正 seek
    @Volatile private var previewPath: String? = null
    @Volatile private var previewMs: Int = 0

    fun currentTitleOrNull(): String? = currentTitle

    fun isPlaying(path: String): Boolean {
        if (currentPath != path) return false
        return try { mp?.isPlaying == true } catch (_: Throwable) { false }
    }

    private fun syncService() {
        val ctx = App.appContext ?: return
        val playing = try { currentPath != null && mp?.isPlaying == true } catch (_: Throwable) { false }
        if (playing) AudioNoteService.start(ctx) else AudioNoteService.stop(ctx)
    }

    fun toggle(path: String, title: String? = null) {
        try {
            if (currentPath == path) {
                val p = mp
                if (p != null && prepared) {
                    if (p.isPlaying) p.pause() else p.start()
                } else {
                    release()
                    start(path, title)
                }
                if (title != null) currentTitle = title
            } else {
                release()
                start(path, title)
            }
        } catch (t: Throwable) {
            Logs.w("AudioNotePlayer", "播放失败 path=$path: ${t.message}")
            release()
        }
        syncService()
        onStateChanged?.invoke()
    }

    private fun start(path: String, title: String? = null) {
        val p = MediaPlayer()
        mp = p
        currentPath = path
        currentTitle = title
        prepared = false
        p.setDataSource(path)
        p.setOnCompletionListener {
            release()
            onStateChanged?.invoke()
        }
        p.setOnErrorListener { _, _, _ ->
            release()
            onStateChanged?.invoke()
            true
        }
        p.prepare()
        prepared = true
        p.start()
        syncService()
    }

    fun currentPathOrNull(): String? = currentPath

    /** 当前播放位置（毫秒）；非当前路径返回 0。 */
    fun positionMs(path: String): Int {
        if (currentPath != path) return 0
        return try { mp?.currentPosition?.coerceAtLeast(0) ?: 0 } catch (_: Throwable) { 0 }
    }

    /** 绘制用位置：拖动进度条时优先显示手指预览位置。 */
    fun displayPositionMs(path: String): Int {
        if (previewPath == path) return previewMs
        return positionMs(path)
    }

    /** 当前音频总时长（毫秒）；未知时返回 0。 */
    fun durationMs(path: String): Int {
        if (currentPath != path || !prepared) return 0
        return try {
            val d = mp?.duration ?: 0
            if (d > 0) d else 0
        } catch (_: Throwable) { 0 }
    }

    /** 拖动进度条开始：只更新预览，不改变播放状态。 */
    fun beginSeekPreview(path: String, ms: Int) {
        previewPath = path
        val dur = durationMs(path)
        previewMs = if (dur > 0) ms.coerceIn(0, dur) else ms.coerceAtLeast(0)
        onStateChanged?.invoke()
    }

    fun updateSeekPreview(path: String, ms: Int) {
        if (previewPath != path) return
        val dur = durationMs(path)
        previewMs = if (dur > 0) ms.coerceIn(0, dur) else ms.coerceAtLeast(0)
        onStateChanged?.invoke()
    }

    /** 松手：真正 seek；如果这条不是当前播放条则切到它并从 seek 位置开始播。 */
    fun finishSeekPreview(path: String, ms: Int, title: String? = null) {
        previewPath = null
        seekToPath(path, ms, title)
    }

    fun cancelSeekPreview(path: String) {
        if (previewPath == path) {
            previewPath = null
            onStateChanged?.invoke()
        }
    }

    fun seekToPath(path: String, ms: Int, title: String? = null) {
        try {
            if (currentPath != path || mp == null || !prepared) {
                release()
                start(path, title)
            }
            val dur = durationMs(path)
            val target = if (dur > 0) ms.coerceIn(0, dur) else ms.coerceAtLeast(0)
            try { mp?.seekTo(target) } catch (_: Throwable) {}
        } catch (t: Throwable) {
            Logs.w("AudioNotePlayer", "定位失败 path=$path: ${t.message}")
        }
        syncService()
        onStateChanged?.invoke()
    }

    fun isActive(path: String): Boolean = currentPath == path

    fun stop() {
        val had = currentPath != null
        release()
        if (had) onStateChanged?.invoke()
    }

    private fun release() {
        try { mp?.stop() } catch (_: Throwable) {}
        try { mp?.release() } catch (_: Throwable) {}
        mp = null
        currentPath = null
        currentTitle = null
        prepared = false
        previewPath = null
        val ctx = App.appContext
        if (ctx != null) AudioNoteService.stop(ctx)
    }
}

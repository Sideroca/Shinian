package com.sideroca.shinian

import android.media.MediaPlayer

/** 正文音频条的单一播放器：点击同一条暂停/继续，点击另一条切换；播放完成自动清状态。 */
object AudioNotePlayer {
    private var mp: MediaPlayer? = null
    private var currentPath: String? = null
    @Volatile private var prepared = false
    var onStateChanged: (() -> Unit)? = null

    fun isPlaying(path: String): Boolean {
        if (currentPath != path) return false
        return try { mp?.isPlaying == true } catch (_: Throwable) { false }
    }

    fun toggle(path: String) {
        try {
            if (currentPath == path) {
                val p = mp
                if (p != null && prepared) {
                    if (p.isPlaying) p.pause() else p.start()
                } else {
                    release()
                    start(path)
                }
            } else {
                release()
                start(path)
            }
        } catch (t: Throwable) {
            Logs.w("AudioNotePlayer", "播放失败 path=$path: ${t.message}")
            release()
        }
        onStateChanged?.invoke()
    }

    private fun start(path: String) {
        val p = MediaPlayer()
        mp = p
        currentPath = path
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
    }

    fun currentPathOrNull(): String? = currentPath

    /** 当前播放位置（毫秒）；非当前路径返回 0。 */
    fun positionMs(path: String): Int {
        if (currentPath != path) return 0
        return try { mp?.currentPosition?.coerceAtLeast(0) ?: 0 } catch (_: Throwable) { 0 }
    }

    /** 当前音频总时长（毫秒）；未知时返回 0。 */
    fun durationMs(path: String): Int {
        if (currentPath != path || !prepared) return 0
        return try {
            val d = mp?.duration ?: 0
            if (d > 0) d else 0
        } catch (_: Throwable) { 0 }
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
        prepared = false
    }
}

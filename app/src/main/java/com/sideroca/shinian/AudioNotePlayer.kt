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

package com.sideroca.shinian

import android.graphics.SurfaceTexture
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.view.Surface
import java.util.HashMap

/**
 * 视频播放会话池（每路视频一个 Session，不是全 App 单例播放器）。
 *
 * 职责边界：
 *  - Session 持有 MediaPlayer、进度、播放状态、视频宽高；不依赖 Activity 生命周期。
 *  - Surface 通过 bind(owner, surface) 换绑：换页时只换 Surface，不重建播放器、不断音频。
 *  - AudioPolicy：同一时间只有 activeAudioOwner 这一个 session 出声，其余静音。
 *  - 页面的取景矩阵仍由页面用 VideoMatrixMath + Session 的 videoW/videoH 计算。
 *
 * owner 约定：
 *  - 首页卡片视频："card:<noteId>"
 *  - 笔记内部动态视频："note:<noteId>"
 */
object VideoPlayback {

    interface Listener {
        fun onVideoReady(w: Int, h: Int)
        fun onVideoError(what: Int, extra: Int)
    }

    private class Session(var owner: String, val path: String, val sourceKey: String) {
        val player: MediaPlayer = MediaPlayer()
        var surface: Surface? = null
        var listener: Listener? = null
        var videoW = 0
        var videoH = 0
        var prepared = false
        var preparing = false
        var desiredPlaying = false
        var token: Long = -1L
    }

    private val sessions = HashMap<String, Session>()
    private var activeAudioOwner: String? = null
    private var appPaused = false
    private var seq = 0L

    fun isActiveAudio(owner: String): Boolean = activeAudioOwner == owner

    /** 设置唯一出声的会话；null = 全部静音 */
    fun setActiveAudio(owner: String?) {
        if (activeAudioOwner == owner) return
        activeAudioOwner = owner
        applyVolumes()
    }

    private fun applyVolumes() {
        for (s in sessions.values) {
            try {
                val v = if (s.owner == activeAudioOwner) 1f else 0f
                s.player.setVolume(v, v)
            } catch (_: Throwable) {
            }
        }
    }

    private fun createSession(owner: String, path: String, sourceKey: String): Session {
        val s = Session(owner, path, sourceKey)
        try {
            s.player.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                    .build()
            )
            s.player.setDataSource(path)
            s.player.isLooping = true
            s.player.setVolume(0f, 0f)
            s.player.setOnVideoSizeChangedListener { _, w, h ->
                if (w > 0 && h > 0) {
                    s.videoW = w
                    s.videoH = h
                }
            }
            s.player.setOnPreparedListener { p ->
                s.preparing = false
                s.prepared = true
                if (s.videoW <= 0 && p.videoWidth > 0) {
                    s.videoW = p.videoWidth
                    s.videoH = p.videoHeight
                }
                applyVolumes()
                s.listener?.onVideoReady(s.videoW, s.videoH)
                if (s.desiredPlaying && !appPaused) {
                    try {
                        if (!p.isPlaying) p.start()
                    } catch (_: Throwable) {
                    }
                }
            }
            s.player.setOnErrorListener { _, what, extra ->
                s.preparing = false
                s.prepared = false
                s.listener?.onVideoError(what, extra)
                true
            }
        } catch (t: Throwable) {
            Logs.e("VideoPlayback", t, "创建视频会话失败")
        }
        return s
    }

    /**
     * 绑定（或换绑）Surface，并返回本次绑定的 token。
     * 如果该 owner 的会话已经存在且路径相同（例如从首页交接过来的同一个播放器），
     * 不会重建 MediaPlayer，只把画面输出换到新 Surface。
     */
    fun bind(
        owner: String, path: String, surface: Surface, listener: Listener,
        sourceKey: String = path
    ): Long {
        var s = sessions[owner]
        // 同一个路径被换成另一个视频文件（多次更换笔记视频）也必须重建会话，
        // 否则会继续用旧 MediaPlayer 读已经被替换的文件 → 画面消失/失效
        if (s != null && (s.path != path || s.sourceKey != sourceKey)) {
            release(owner, null)
            s = null
        }
        if (s == null) {
            s = createSession(owner, path, sourceKey)
            sessions[owner] = s
        }
        s.listener = listener
        s.token = ++seq
        try {
            s.player.setSurface(surface)
            s.surface = surface
        } catch (t: Throwable) {
            Logs.e("VideoPlayback", t, "设置视频 Surface 失败")
        }
        if (!s.prepared && !s.preparing) {
            s.preparing = true
            try {
                s.player.prepareAsync()
            } catch (t: Throwable) {
                s.preparing = false
                listener.onVideoError(-1, 0)
            }
        } else if (s.prepared) {
            listener.onVideoReady(s.videoW, s.videoH)
            if (s.desiredPlaying && !appPaused) {
                try {
                    if (!s.player.isPlaying) s.player.start()
                } catch (_: Throwable) {
                }
            }
        }
        applyVolumes()
        return s.token
    }

    /** 只解除某次绑定的 Surface（token 不匹配说明已被交接/换绑，忽略） */
    fun detachSurface(owner: String, token: Long) {
        val s = sessions[owner] ?: return
        if (token != -1L && s.token != token) return
        try {
            s.player.setSurface(null)
        } catch (_: Throwable) {
        }
        s.surface = null
    }

    /** 是否希望播放（离屏/切页暂停时仍保留 Session 与进度） */
    fun setPlaying(owner: String, play: Boolean) {
        val s = sessions[owner] ?: return
        s.desiredPlaying = play
        if (!s.prepared) return
        try {
            if (play && !appPaused) {
                if (!s.player.isPlaying) s.player.start()
            } else if (s.player.isPlaying) {
                s.player.pause()
            }
        } catch (_: Throwable) {
        }
    }

    fun setAppPaused(paused: Boolean) {
        appPaused = paused
        for (s in sessions.values) {
            if (!s.prepared) continue
            try {
                if (paused) {
                    if (s.player.isPlaying) s.player.pause()
                } else if (s.desiredPlaying && !s.player.isPlaying) {
                    s.player.start()
                }
            } catch (_: Throwable) {
            }
        }
    }

    fun size(owner: String): Pair<Int, Int>? {
        val s = sessions[owner] ?: return null
        return if (s.videoW > 0 && s.videoH > 0) s.videoW to s.videoH else null
    }

    /** 同一文件的两页之间交接：owner 改名，MediaPlayer / 进度 / 播放状态 / 音频所有权全部保留 */
    fun handoff(
        fromOwner: String, toOwner: String, expectedPath: String,
        expectedSourceKey: String? = null
    ): Boolean {
        if (fromOwner == toOwner) {
            val x = sessions[fromOwner] ?: return false
            return x.path == expectedPath &&
                (expectedSourceKey == null || x.sourceKey == expectedSourceKey)
        }
        val s = sessions[fromOwner] ?: return false
        if (s.path != expectedPath) return false
        if (expectedSourceKey != null && s.sourceKey != expectedSourceKey) return false
        sessions.remove(fromOwner)
        // 目标 key 若残留旧会话先释放
        sessions.remove(toOwner)?.let { old ->
            if (old !== s) {
                old.listener = null
                try {
                    old.player.release()
                } catch (_: Throwable) {
                }
            }
        }
        // key 改到新 owner；旧 token 失效 → 旧页面迟到的回调不会误释放它
        s.owner = toOwner
        s.token = -1L
        sessions[toOwner] = s
        if (activeAudioOwner == fromOwner) activeAudioOwner = toOwner
        return true
    }

    /** 释放某 owner 的会话；token 不匹配（已被交接/换绑）则不释放 */
    fun release(owner: String, token: Long?) {
        val s = sessions[owner] ?: return
        if (token != null && s.token != token) return
        sessions.remove(owner)
        s.listener = null
        try {
            s.player.release()
        } catch (_: Throwable) {
        }
    }

    /** 清理不属于指定笔记集合的首页卡片会话（防止笔记返回后卡片已不在当前页导致隐形播放） */
    fun releaseCardSessionsNotIn(noteIds: Set<Long>) {
        val bad = sessions.keys.filter { k ->
            if (!k.startsWith("card:")) return@filter false
            val id = k.removePrefix("card:").toLongOrNull()
            id == null || id !in noteIds
        }
        for (k in bad) release(k, null)
    }

    fun releaseAll() {
        val keys = sessions.keys.toList()
        for (k in keys) release(k, null)
        activeAudioOwner = null
    }
}

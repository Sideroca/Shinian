package com.sideroca.shinian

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
 *  - AudioPolicy：支持多个 session 同时出声（audibleOwners）；旧页面的 setActiveAudio 仍保持独占语义。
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
        /** 文件 rotation metadata（90/270 时报告尺寸要换成显示方向宽高，避免卡片取景矩阵用错宽高比） */
        var rotationDeg = 0
        var prepared = false
        var preparing = false
        var desiredPlaying = false
        var token: Long = -1L
        /** 致命错误/初始化失败：MediaPlayer 进入 Error 状态后不可复用 */
        var dead = false
    }

    private val sessions = HashMap<String, Session>()
    /** 当前允许出声的 owner 集合：支持多个视频/卡片同时播放声音。 */
    private val audibleOwners = HashSet<String>()
    private var appPaused = false
    private var seq = 0L

    fun isActiveAudio(owner: String): Boolean = owner in audibleOwners

    /** 兼容旧编辑器的独占语义：只让一个 owner 出声；null = 全部静音 */
    fun setActiveAudio(owner: String?) {
        audibleOwners.clear()
        if (owner != null) audibleOwners.add(owner)
        applyVolumes()
    }

    /** 多路同时出声：单独设置某个 owner 是否出声，不影响其他 owner。 */
    fun setOwnerAudible(owner: String, audible: Boolean) {
        val changed = if (audible) audibleOwners.add(owner) else audibleOwners.remove(owner)
        if (changed) applyVolumes()
    }

    /** 多路同时出声：直接给定全部可出声 owner 集合。 */
    fun setAudibleOwners(owners: Collection<String>) {
        val next = owners.toHashSet()
        if (next == audibleOwners) return
        audibleOwners.clear()
        audibleOwners.addAll(next)
        applyVolumes()
    }

    fun audibleOwnerSnapshot(): Set<String> = audibleOwners.toHashSet()

    private fun applyVolumes() {
        for (s in sessions.values) {
            try {
                val v = if (s.owner in audibleOwners) 1f else 0f
                s.player.setVolume(v, v)
            } catch (_: Throwable) {
            }
        }
    }

    private fun applyDisplaySize(s: Session, w: Int, h: Int) {
        if (w <= 0 || h <= 0) return
        if (((s.rotationDeg % 180) + 180) % 180 != 0) {
            s.videoW = h
            s.videoH = w
        } else {
            s.videoW = w
            s.videoH = h
        }
    }

    private fun createSession(owner: String, path: String, sourceKey: String): Session? {
        var s: Session? = null
        try {
            val created = Session(owner, path, sourceKey)
            created.rotationDeg = try { VideoNormalizer.probeRotation(path) } catch (_: Throwable) { 0 }
            s = created
            created.player.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                    .build()
            )
            created.player.setDataSource(path)
            created.player.isLooping = true
            created.player.setVolume(0f, 0f)
            created.player.setOnVideoSizeChangedListener { _, w, h ->
                if (!created.dead) applyDisplaySize(created, w, h)
            }
            created.player.setOnPreparedListener { p ->
                if (!created.dead) {
                    created.preparing = false
                    created.prepared = true
                    if (created.videoW <= 0 && p.videoWidth > 0) {
                        applyDisplaySize(created, p.videoWidth, p.videoHeight)
                    }
                    applyVolumes()
                    created.listener?.onVideoReady(created.videoW, created.videoH)
                    // 没有绑定的 Surface 时不能空转播放（等 bind 接上新 Surface 会自动续上）
                    if (created.desiredPlaying && !appPaused && created.surface != null) {
                        try {
                            if (!p.isPlaying) p.start()
                        } catch (_: Throwable) {
                        }
                    }
                }
            }
            created.player.setOnErrorListener { _, what, extra ->
                val listener = created.listener
                Logs.w(
                    "VideoPlayback",
                    "视频会话致命错误 owner=${created.owner} what=$what extra=$extra，废弃会话等待下次 bind 重建"
                )
                // MediaPlayer 进入 Error 状态后不能再 prepareAsync；立刻废弃并释放，
                // 这样同 owner 下次 bind 会重新创建 MediaPlayer，而不是反复复用坏播放器
                invalidateSession(created)
                listener?.onVideoError(what, extra)
                true
            }
            return created
        } catch (t: Throwable) {
            Logs.e("VideoPlayback", t, "创建视频会话失败")
            s?.let { destroySession(it) }
            return null
        }
    }

    /** 彻底销毁一个 Session：解绑/释放 Surface 与 MediaPlayer，不允许再复用 */
    private fun destroySession(s: Session) {
        s.dead = true
        s.listener = null
        try {
            s.player.setSurface(null)
        } catch (_: Throwable) {
        }
        try {
            s.surface?.release()
        } catch (_: Throwable) {
        }
        s.surface = null
        try {
            s.player.release()
        } catch (_: Throwable) {
        }
    }

    /** 运行时致命错误：从池中移除（只有仍是同一个 Session 实例才移除）并释放播放器 */
    private fun invalidateSession(s: Session) {
        if (s.dead) return
        s.preparing = false
        s.prepared = false
        s.desiredPlaying = false
        val key = sessions.entries.firstOrNull { it.value === s }?.key
        if (key != null) {
            sessions.remove(key)
            audibleOwners.remove(key)
        }
        destroySession(s)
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
        var existing = sessions[owner]
        // 同一个路径被换成另一个视频文件（多次更换笔记视频），或旧会话已进入
        // Error/初始化失败状态（MediaPlayer 不能复用），都必须释放重建
        if (existing != null && (existing.dead || existing.path != path || existing.sourceKey != sourceKey)) {
            release(owner, null)
            existing = null
        }
        val s: Session = if (existing != null) {
            existing
        } else {
            val created = createSession(owner, path, sourceKey)
            if (created == null) {
                listener.onVideoError(-1, 0)
                return -1L
            }
            sessions[owner] = created
            created
        }
        s.listener = listener
        s.token = ++seq
        val oldSurface = s.surface
        try {
            s.player.setSurface(surface)
            s.surface = surface
            if (oldSurface != null && oldSurface !== surface) {
                try {
                    oldSurface.release()
                } catch (_: Throwable) {
                }
            }
        } catch (t: Throwable) {
            Logs.e("VideoPlayback", t, "设置视频 Surface 失败")
            if (surface !== oldSurface) {
                try {
                    surface.release()
                } catch (_: Throwable) {
                }
            }
        }
        if (!s.prepared && !s.preparing) {
            s.preparing = true
            try {
                s.player.prepareAsync()
            } catch (t: Throwable) {
                Logs.e("VideoPlayback", t, "prepareAsync 失败 owner=$owner")
                s.preparing = false
                s.listener = null
                invalidateSession(s)
                listener.onVideoError(-1, 0)
                return -1L
            }
        } else if (s.prepared) {
            listener.onVideoReady(s.videoW, s.videoH)
            if (s.desiredPlaying && !appPaused && s.surface != null) {
                try {
                    if (!s.player.isPlaying) s.player.start()
                } catch (_: Throwable) {
                }
            }
        }
        applyVolumes()
        return s.token
    }

    /**
     * 只解除某次绑定的 Surface（token 不匹配说明已被交接/换绑，忽略）。
     * 解除时暂停播放器但保留 desiredPlaying：避免「没有画面还在后台解码/出声」，
     * 之后同一 Session 重新 bind 到新 Surface 会按 desiredPlaying 自动续播。
     * 注意：handoff 是直接 bind 换 Surface，不经过这里，所以同源交接音频不断。
     */
    fun detachSurface(owner: String, token: Long) {
        val s = sessions[owner] ?: return
        if (token != -1L && s.token != token) return
        try {
            if (s.player.isPlaying) s.player.pause()
        } catch (_: Throwable) {
        }
        val old = s.surface
        try {
            s.player.setSurface(null)
        } catch (_: Throwable) {
        }
        s.surface = null
        if (old != null) {
            try {
                old.release()
            } catch (_: Throwable) {
            }
        }
    }

    /** 是否希望播放（离屏/切页暂停时仍保留 Session 与进度） */
    fun setPlaying(owner: String, play: Boolean) {
        val s = sessions[owner] ?: return
        s.desiredPlaying = play
        if (!s.prepared) return
        try {
            // 没有 Surface 时不启动播放器：desiredPlaying 已记下，bind 接上画面会自动续播
            if (play && !appPaused && s.surface != null) {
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
            if (s.dead || !s.prepared) continue
            try {
                if (paused) {
                    if (s.player.isPlaying) s.player.pause()
                } else if (s.desiredPlaying && s.surface != null && !s.player.isPlaying) {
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

    /** 某次绑定是否仍有效（同一个 Session、token 对得上、且仍接着 Surface） */
    fun isBound(owner: String, token: Long): Boolean {
        val s = sessions[owner] ?: return false
        return !s.dead && s.token == token && s.surface != null
    }

    /** 同一文件的两页之间交接：owner 改名，MediaPlayer / 进度 / 播放状态 / 音频所有权全部保留 */
    fun handoff(
        fromOwner: String, toOwner: String, expectedPath: String,
        expectedSourceKey: String? = null
    ): Boolean {
        if (fromOwner == toOwner) {
            val x = sessions[fromOwner] ?: return false
            if (x.dead) return false
            return x.path == expectedPath &&
                (expectedSourceKey == null || x.sourceKey == expectedSourceKey)
        }
        val s = sessions[fromOwner] ?: return false
        if (s.dead || s.path != expectedPath) return false
        if (expectedSourceKey != null && s.sourceKey != expectedSourceKey) return false
        sessions.remove(fromOwner)
        // 目标 key 若残留旧会话先释放
        val old = sessions.remove(toOwner)
        if (old != null && old !== s) {
            destroySession(old)
        }
        // key 改到新 owner；旧 token 失效 → 旧页面迟到的回调不会误释放它
        s.owner = toOwner
        s.token = -1L
        sessions[toOwner] = s
        if (audibleOwners.remove(fromOwner)) audibleOwners.add(toOwner)
        applyVolumes()
        return true
    }

    /** 释放某 owner 的会话；token 不匹配（已被交接/换绑）则不释放 */
    fun release(owner: String, token: Long?) {
        val s = sessions[owner] ?: return
        if (token != null && s.token != token) return
        sessions.remove(owner)
        audibleOwners.remove(owner)
        destroySession(s)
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
        audibleOwners.clear()
    }
}

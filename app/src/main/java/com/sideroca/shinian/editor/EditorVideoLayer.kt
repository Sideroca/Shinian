package com.sideroca.shinian.editor

import android.graphics.SurfaceTexture
import android.graphics.drawable.GradientDrawable
import android.media.MediaPlayer
import android.view.Gravity
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.widget.FrameLayout
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.MediaKind
import com.sideroca.shinian.core.model.MediaPlacement
import com.sideroca.shinian.core.model.MediaShape
import java.io.File

/**
 * 实时视频覆盖层：和 ShinianEditorView 放在同一个滚动内容容器里，
 * 坐标直接取 ShinianEditorView.mediaOverlaySpecs()（同一份本地坐标 + 同一套 padding），
 * 所以滚动/拖动媒体时视频与文字一起走，不做屏幕坐标补偿。
 * 画布仍绘制代表帧作为兜底；TextureView 只在文件存在时覆盖播放。
 */
class EditorVideoLayer(
    private val host: FrameLayout,
    private val editor: ShinianEditorView
) {
    private inner class Holder(
        val blockId: BlockId,
        val path: String,
        val container: FrameLayout,
        val view: TextureView
    ) {
        var surface: Surface? = null
        var player: MediaPlayer? = null
        var prepared = false
        var wantPlaying = true
        var released = false
        var muteFlag = false
        private var appliedShape: MediaShape? = null
        private var appliedRadius = -1f

        fun apply(spec: MediaOverlaySpec) {
            val pl = spec.placement
            val lp = container.layoutParams as? FrameLayout.LayoutParams
                ?: FrameLayout.LayoutParams(1, 1)
            val w = spec.rect.width().toInt().coerceAtLeast(1)
            val h = spec.rect.height().toInt().coerceAtLeast(1)
            val lm = spec.rect.left.toInt()
            val tm = spec.rect.top.toInt()
            if (lp.width != w || lp.height != h || lp.leftMargin != lm || lp.topMargin != tm || container.layoutParams == null) {
                lp.width = w
                lp.height = h
                lp.leftMargin = lm
                lp.topMargin = tm
                lp.gravity = Gravity.TOP or Gravity.START
                container.layoutParams = lp
            }
            if (container.rotation != pl.rotationDeg) container.rotation = pl.rotationDeg
            if (appliedShape != pl.shape || appliedRadius != pl.cornerRadius) {
                appliedShape = pl.shape
                appliedRadius = pl.cornerRadius
                applyShape(pl)
            }
        }

        private fun applyShape(pl: MediaPlacement) {
            val gd = GradientDrawable()
            when (pl.shape) {
                MediaShape.CIRCLE -> gd.shape = GradientDrawable.OVAL
                MediaShape.ROUND -> {
                    gd.shape = GradientDrawable.RECTANGLE
                    gd.cornerRadius = pl.cornerRadius.coerceAtLeast(0f)
                }
                MediaShape.RECT -> gd.shape = GradientDrawable.RECTANGLE
            }
            gd.setColor(0xFF000000.toInt())
            // TextureView 不支持 setBackgroundDrawable；背景/圆角裁切放在外层普通 FrameLayout 上。
            container.background = gd
            container.clipToOutline = true
        }

        fun attachSurface(st: SurfaceTexture) {
            if (released) return
            try { surface?.release() } catch (_: Throwable) {}
            surface = Surface(st)
            ensurePlayer()
        }

        fun detachSurface() {
            try { player?.setSurface(null) } catch (_: Throwable) {}
            try { surface?.release() } catch (_: Throwable) {}
            surface = null
        }

        private fun ensurePlayer() {
            if (released || player != null || surface == null) return
            val mp = MediaPlayer()
            player = mp
            try {
                mp.setDataSource(path)
                mp.isLooping = true
                mp.setSurface(surface)
                mp.setOnPreparedListener {
                    prepared = true
                    try { it.setVolume(if (muteFlag) 0f else 1f, if (muteFlag) 0f else 1f) } catch (_: Throwable) {}
                    if (wantPlaying && !released) {
                        try { it.start() } catch (_: Throwable) {}
                    }
                }
                mp.setOnErrorListener { _, _, _ ->
                    container.alpha = 0f
                    true
                }
                mp.prepareAsync()
            } catch (_: Throwable) {
                container.alpha = 0f
                releasePlayer()
            }
        }

        fun applyMuted(m: Boolean) {
            muteFlag = m
            val mp = player ?: return
            try {
                val v = if (m) 0f else 1f
                mp.setVolume(v, v)
            } catch (_: Throwable) {}
        }

        fun setPlaying(play: Boolean) {
            wantPlaying = play
            val mp = player ?: return
            try {
                if (play && prepared && !mp.isPlaying) mp.start()
                else if (!play && mp.isPlaying) mp.pause()
            } catch (_: Throwable) {}
        }

        private fun releasePlayer() {
            try { player?.setSurface(null) } catch (_: Throwable) {}
            try { player?.stop() } catch (_: Throwable) {}
            try { player?.release() } catch (_: Throwable) {}
            player = null
            prepared = false
        }

        fun release() {
            if (released) return
            released = true
            releasePlayer()
            try { surface?.release() } catch (_: Throwable) {}
            surface = null
            try { host.removeView(container) } catch (_: Throwable) {}
        }
    }

    private val holders = LinkedHashMap<BlockId, Holder>()
    private val mutedIds = HashSet<BlockId>()
    private var resumed = true

    fun isMuted(id: BlockId): Boolean = id in mutedIds

    fun setMuted(id: BlockId, muted: Boolean) {
        if (muted) mutedIds.add(id) else mutedIds.remove(id)
        holders[id]?.applyMuted(muted)
    }

    fun sync() {
        val specs = editor.mediaOverlaySpecs()
            .filter { it.block.kind == MediaKind.VIDEO && File(it.block.source).exists() }
        val wanted = specs.associateBy { it.blockId }
        val oldIt = holders.keys.toList()
        for (id in oldIt) {
            val h = holders[id] ?: continue
            val spec = wanted[id]
            if (spec == null || spec.block.source != h.path) {
                h.release()
                holders.remove(id)
            }
        }
        for (spec in specs) {
            val existing = holders[spec.blockId]
            if (existing != null) {
                existing.apply(spec)
                continue
            }
            val container = FrameLayout(host.context).apply {
                isClickable = false
                isFocusable = false
                isFocusableInTouchMode = false
                isLongClickable = false
            }
            val tv = TextureView(host.context).apply {
                isClickable = false
                isFocusable = false
                isFocusableInTouchMode = false
                isLongClickable = false
            }
            container.addView(tv, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            val holder = Holder(spec.blockId, spec.block.source, container, tv)
            tv.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
                    holder.attachSurface(surface)
                }
                override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {}
                override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
                    holder.detachSurface()
                    return true
                }
                override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {}
            }
            holder.wantPlaying = resumed
            holder.muteFlag = spec.blockId in mutedIds
            holders[spec.blockId] = holder
            val lp = FrameLayout.LayoutParams(1, 1).apply { gravity = Gravity.TOP or Gravity.START }
            host.addView(container, lp)
            holder.apply(spec)
        }
    }

    fun onPause() {
        resumed = false
        holders.values.forEach { it.setPlaying(false) }
    }

    fun onResume() {
        resumed = true
        holders.values.forEach { it.setPlaying(true) }
        sync()
    }

    fun release() {
        holders.values.toList().forEach { it.release() }
        holders.clear()
    }
}

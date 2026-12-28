package com.sideroca.shinian.editor

import android.graphics.SurfaceTexture
import android.graphics.drawable.GradientDrawable
import android.media.MediaPlayer
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Outline
import android.graphics.drawable.BitmapDrawable
import android.view.Gravity
import android.view.ViewOutlineProvider
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import com.sideroca.shinian.DynamicWall
import com.sideroca.shinian.Settings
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
        val view: TextureView,
        val soundIcon: ImageView,
        val rotationDeg: Int
    ) {
        var surface: Surface? = null
        var player: MediaPlayer? = null
        var prepared = false
        var wantPlaying = true
        var released = false
        var muteFlag = false
        var audibleFlag = true
        private var appliedShape: MediaShape? = null
        private var appliedRadius = -1f
        private var soundIconKey: String? = null
        private var soundIconVisible = false
        private var hideIconRunnable: Runnable? = null
        private var videoW = 0
        private var videoH = 0

        init {
            view.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
                if (r - l != or - ol || b - t != ob - ot) applyVideoTransform()
            }
        }

        /** 页内视频按 centerCrop 等比铺满媒体矩形，不拉伸变形（与静态首帧/首页视频一致）。 */
        private fun applyVideoTransform() {
            val vw = view.width
            val vh = view.height
            if (vw <= 0 || vh <= 0 || videoW <= 0 || videoH <= 0) return
            // 文件已由 VideoNormalizer 归一化为 rot0，按媒体显式 base+offset 旋转并 centerCrop。
            view.setTransform(DynamicWall.videoMatrixRotated(vw, vh, videoW, videoH, rotationDeg, 1f, 0.5f, 0.5f))
        }

        fun apply(spec: MediaOverlaySpec) {
            val pl = spec.placement
            val oldLp = container.layoutParams as? FrameLayout.LayoutParams
            val w = spec.rect.width().toInt().coerceAtLeast(1)
            val h = spec.rect.height().toInt().coerceAtLeast(1)
            val lm = spec.rect.left.toInt()
            val tm = spec.rect.top.toInt()
            if (oldLp == null || oldLp.width != w || oldLp.height != h || oldLp.leftMargin != lm || oldLp.topMargin != tm) {
                val lp = FrameLayout.LayoutParams(w, h).apply {
                    leftMargin = lm
                    topMargin = tm
                    gravity = Gravity.TOP or Gravity.START
                }
                container.layoutParams = lp
                container.requestLayout()
                view.requestLayout()
            }
            if (container.rotation != pl.rotationDeg) container.rotation = pl.rotationDeg
            updateSoundIcon()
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
            // 不铺黑色底：首帧到来前让下面的静态帧可见，避免进入笔记时闪黑块。
            container.background = null
            val shape = pl.shape
            val radius = pl.cornerRadius.coerceAtLeast(0f)
            container.clipToOutline = shape != MediaShape.RECT
            container.outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: android.view.View, outline: Outline) {
                    when (shape) {
                        MediaShape.CIRCLE -> outline.setOval(0, 0, view.width, view.height)
                        MediaShape.ROUND -> outline.setRoundRect(0, 0, view.width, view.height, radius)
                        MediaShape.RECT -> outline.setRect(0, 0, view.width, view.height)
                    }
                }
            }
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
                mp.setOnVideoSizeChangedListener { _, w, h ->
                    videoW = w
                    videoH = h
                    applyVideoTransform()
                }
                mp.setOnPreparedListener {
                    prepared = true
                    if (it.videoWidth > 0 && it.videoHeight > 0) {
                        videoW = it.videoWidth
                        videoH = it.videoHeight
                    }
                    applyVideoTransform()
                    updateVolume(it)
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

        private fun updateVolume(mp: MediaPlayer? = player) {
            val p = mp ?: return
            try {
                val v = if (muteFlag || !audibleFlag) 0f else 1f
                p.setVolume(v, v)
            } catch (_: Throwable) {}
        }

        fun applyMuted(m: Boolean) {
            muteFlag = m
            updateVolume()
            updateSoundIcon()
        }

        fun applyAudible(a: Boolean) {
            audibleFlag = a
            updateVolume()
            updateSoundIcon()
        }

        /** 短暂显示声音图标；默认 1.2 秒后自动隐藏（设置 0=常驻）。 */
        fun flashSoundIcon() {
            if (released) return
            val ms = try { Settings.videoSoundIconShowMs() } catch (_: Throwable) { 1200 }.coerceAtLeast(0)
            hideIconRunnable?.let { host.removeCallbacks(it) }
            hideIconRunnable = null
            if (ms <= 0) {
                soundIconVisible = true
                updateSoundIcon()
                return
            }
            soundIconVisible = true
            updateSoundIcon()
            val r = Runnable {
                if (!released) {
                    soundIconVisible = false
                    updateSoundIcon()
                }
            }
            hideIconRunnable = r
            host.postDelayed(r, ms.toLong().coerceAtLeast(100L))
        }

        fun updateSoundIcon() {
            val alpha = try { Settings.videoSoundButtonAlpha() } catch (_: Throwable) { 85 }.coerceIn(0, 100)
            val muted = muteFlag || !audibleFlag
            val corner = try { Settings.videoSoundCorner() } catch (_: Throwable) { "br" }
            val custom = try { Settings.videoSoundIconPath() } catch (_: Throwable) { "" }
            val customFile = if (custom.isNotBlank()) File(custom) else try { Settings.videoSoundIconFile(host.context) } catch (_: Throwable) { null }
            val customOk = customFile != null && customFile.exists() && customFile.length() > 0
            val fileKey = if (customOk) "${customFile!!.absolutePath}:${customFile.length()}:${customFile.lastModified()}" else ""
            // 每次 sync（包括每帧移动视频）都会调用这里；状态没变绝不能 setImageResource，
            // 否则 ImageView.requestLayout 会触发 onLayout→sync→setImageResource 的无限布局循环（全 App 卡死）。
            val key = "$alpha|$muted|$corner|$fileKey|$soundIconVisible"
            if (key == soundIconKey) return
            soundIconKey = key
            val iv = soundIcon
            iv.visibility = if (alpha <= 0 || !soundIconVisible) View.INVISIBLE else View.VISIBLE
            iv.alpha = alpha / 100f
            var applied = false
            if (customOk) {
                try {
                    val bmp = BitmapFactory.decodeFile(customFile!!.absolutePath)
                    if (bmp != null) {
                        iv.setImageDrawable(BitmapDrawable(host.resources, bmp))
                        iv.setColorFilter(if (muted) Color.argb(150, 170, 170, 170) else Color.WHITE)
                        applied = true
                    }
                } catch (_: Throwable) {}
            }
            if (!applied) {
                iv.setImageResource(if (muted) com.sideroca.shinian.R.drawable.ic_media_sound_off else com.sideroca.shinian.R.drawable.ic_media_sound_on)
                iv.clearColorFilter()
            }
            val g = when (corner) {
                "bl" -> Gravity.BOTTOM or Gravity.START
                "tl" -> Gravity.TOP or Gravity.START
                "tr" -> Gravity.TOP or Gravity.END
                else -> Gravity.BOTTOM or Gravity.END
            }
            val lp = iv.layoutParams as? FrameLayout.LayoutParams
            if (lp != null) {
                if (lp.gravity != g) { lp.gravity = g; iv.layoutParams = lp }
            }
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
            hideIconRunnable?.let { host.removeCallbacks(it) }
            hideIconRunnable = null
            releasePlayer()
            try { surface?.release() } catch (_: Throwable) {}
            surface = null
            try { host.removeView(container) } catch (_: Throwable) {}
        }
    }

    private val holders = LinkedHashMap<BlockId, Holder>()
    private val mutedIds = HashSet<BlockId>()
    private var order: List<BlockId> = emptyList()
    private var preferredSoundId: BlockId? = null
    private var resumed = true

    fun isMuted(id: BlockId): Boolean = id in mutedIds

    fun setMuted(id: BlockId, muted: Boolean) {
        if (muted) {
            mutedIds.add(id)
            if (preferredSoundId == id) preferredSoundId = null
        } else {
            mutedIds.remove(id)
            // 用户手动取消静音：该视频抢占声音名额（排在分配顺序最前），其余超限视频自动静音。
            preferredSoundId = id
        }
        holders[id]?.applyMuted(muted)
        enforceLimits()
        holders[id]?.flashSoundIcon()
    }

    fun isAudible(id: BlockId): Boolean = holders[id]?.audibleFlag == true

    fun isAutoMuted(id: BlockId): Boolean {
        val h = holders[id] ?: return false
        return h.wantPlaying && !h.muteFlag && !h.audibleFlag
    }

    /** 按设置限制同时播放/同时有声的视频数；默认播放上限 8、有声上限 8（允许多路同时有声）。 */
    private fun enforceLimits() {
        if (holders.isEmpty()) return
        val maxPlay = try { Settings.videoPlayLimit() } catch (_: Throwable) { 8 }.coerceAtLeast(1)
        val maxSound = try { Settings.videoSoundLimit() } catch (_: Throwable) { 8 }.coerceAtLeast(0)
        val base = if (order.isNotEmpty()) order.filter { holders.containsKey(it) } + holders.keys.filter { it !in order }
        else holders.keys.toList()
        val pref = preferredSoundId
        val ids = if (pref != null && pref in holders) listOf(pref) + base.filter { it != pref } else base
        var playing = 0
        var sounding = 0
        for (id in ids) {
            val h = holders[id] ?: continue
            val canPlay = resumed && playing < maxPlay
            h.wantPlaying = canPlay
            h.setPlaying(canPlay)
            if (canPlay) playing++
            val canSound = canPlay && !h.muteFlag && maxSound > 0 && sounding < maxSound
            if (canSound) sounding++
            h.applyAudible(canSound)
        }
    }

    fun sync() {
        if (host.isInLayout) { host.post { sync() }; return }
        val specs = editor.mediaOverlaySpecs()
            .filter { it.block.kind == MediaKind.VIDEO && File(it.block.source).exists() }
        val wanted = specs.associateBy { it.blockId }
        order = specs.map { it.blockId }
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
            val soundIv = ImageView(host.context).apply {
                isClickable = false
                isFocusable = false
                isFocusableInTouchMode = false
                scaleType = ImageView.ScaleType.FIT_CENTER
                setPadding(2, 2, 2, 2)
            }
            val iconSize = (26f * host.resources.displayMetrics.density).toInt().coerceAtLeast(16)
            container.addView(soundIv, FrameLayout.LayoutParams(iconSize, iconSize, Gravity.BOTTOM or Gravity.END).apply {
                val m = (4f * host.resources.displayMetrics.density).toInt()
                setMargins(m, m, m, m)
            })
            val holder = Holder(spec.blockId, spec.block.source, container, tv, soundIv, VideoMediaNormalizer.totalRotation(spec.block))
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
            holder.flashSoundIcon()
        }
        enforceLimits()
    }

    fun onPause() {
        resumed = false
        holders.values.forEach { it.setPlaying(false) }
    }

    fun onResume() {
        resumed = true
        sync()
        enforceLimits()
        holders.values.forEach { it.flashSoundIcon() }
    }

    fun release() {
        holders.values.toList().forEach { it.release() }
        holders.clear()
    }
}

package com.sideroca.shinian.magic

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.SurfaceTexture
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.media.MediaPlayer
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLUtils
import android.opengl.Matrix
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Surface
import com.sideroca.shinian.Logs
import java.io.File
import kotlin.math.max
import kotlin.math.min

const val LIVE_KIND_VIDEO = 0
const val LIVE_KIND_GIF = 1

/**
 * live 媒体层描述（视口像素坐标，与截图位图 1:1）：
 *   elL/elT/elR/elB = 元素的完整矩形（UV 归一、中心裁剪按它算）；
 *   clL/clT/clR/clB = 与视口 [0,vw]×[0,vh] 求交后的可见区（几何只用可见区，避免滚出屏幕的部分参与）。
 * 例：FlowEditorView 里 FlowVideoSpan 元素在页内 (pl.x, pl.y, w, h)：
 *   el = (paddingLeft + pl.x, paddingTop + pl.y - scrollY, +w, +h)
 *   cl = el ∩ (0,0,vw,vh)
 */
class LiveMediaSpec(
    val kind: Int,
    val path: String,
    val elL: Float, val elT: Float, val elR: Float, val elB: Float,
    val clL: Float, val clT: Float, val clR: Float, val clB: Float,
    val mediaW: Int, val mediaH: Int,
    val loop: Boolean = true,
    val volume: Float = 0f,
    /** 视频编码方向（顺时针旋转角度 0/90/180/270）；外纹理采样前需按它反向旋转 UV */
    val rotation: Int = 0,
    /** 编码帧原始缓冲宽高（未旋转）；SurfaceTexture 默认缓冲尺寸用这个 */
    val bufferW: Int = mediaW,
    val bufferH: Int = mediaH,
    /** 0=rect, 1=round rect, 2=ellipse/circle */
    val shape: Int = 0,
    val cornerPx: Float = 0f
) {
    val key: String get() = "$kind:$path"

    /** 与 FlowVideoSpan.drawFlow 一致的中心裁剪（cover）：返回 (u0, v0, u1, v1)。 */
    fun crop(): FloatArray {
        val elW = (elR - elL).coerceAtLeast(1f)
        val elH = (elB - elT).coerceAtLeast(1f)
        val va = mediaW.toFloat().coerceAtLeast(1f) / mediaH.toFloat().coerceAtLeast(1f)
        val ea = elW / elH
        return if (va > ea) {
            val c = (1f - ea / va) * 0.5f
            floatArrayOf(c, 0f, 1f - c, 1f)
        } else {
            val c = (1f - va / ea) * 0.5f
            floatArrayOf(0f, c, 1f, 1f - c)
        }
    }
}

/** 一个正文视频的 live 槽：SurfaceTexture(OES 外纹理) + MediaPlayer。 */
class VideoSlot(
    val key: String, val path: String, val mediaW: Int, val mediaH: Int,
    val loop: Boolean, val volume: Float,
    val bufferW: Int = mediaW, val bufferH: Int = mediaH
) {
    var texId: Int = 0
    var surfaceTexture: SurfaceTexture? = null
    var surface: Surface? = null
    @Volatile var worker: Thread? = null
    @Volatile var released: Boolean = false
    @Volatile var paused: Boolean = false
    val texMatrix = FloatArray(16).also { Matrix.setIdentityM(it, 0) }
    @Volatile var frameAvailable: Boolean = false
    @Volatile var prepared: Boolean = false
    @Volatile var failed: Boolean = false
    var hasFrame: Boolean = false
}

/** 一个动态图（GIF/动态 WebP/APNG）的 live 槽：drawable 每帧画进小位图 → glTexSubImage2D。 */
class GifSlot(val key: String, val path: String, val mediaW: Int, val mediaH: Int) {
    var texId: Int = 0
    var bitmap: Bitmap? = null
    var drawable: Drawable? = null
    var uploaded: Boolean = false
    @Volatile var dirty: Boolean = true
    var textureW: Int = 0
    var textureH: Int = 0
}

/**
 * live 媒体底层：GL 线程调用 *OnGl，主线程调用 *OnMain。
 * 视频：MediaPlayer + SurfaceTexture，OnFrameAvailableListener 只置位并 requestRender；
 *       真正的 updateTexImage()/getTransformMatrix() 在 GL 线程 onDrawFrame 里调用。
 * GIF：API 28+ ImageDecoder → AnimatedImageDrawable；回调 invalidateDrawable → 主线程重画到 ≤720px 位图
 *       → 置 dirty → GL 线程 glTexSubImage2D；API 26–27 退化为静态首帧（与 FlowGifSpan 行为一致）。
 */
object LiveMedia {
    private val main = Handler(Looper.getMainLooper())
    private const val GIF_MAX_SIDE = 720
    @Volatile private var globalPaused = false

    /** 整个 App 进后台/回前台时暂停/恢复所有页内视频解码，避免回前台追赶时间导致短暂倍速。 */
    fun setAllVideosPausedOnMain(paused: Boolean) {
        globalPaused = paused
    }

    // ───────────────────────────── GL 线程 ─────────────────────────────

    fun createVideoOnGl(slot: VideoSlot, requestRender: () -> Unit) {
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        slot.texId = ids[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, ids[0])
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        val st = SurfaceTexture(ids[0])
        st.setDefaultBufferSize(slot.bufferW.coerceAtLeast(1), slot.bufferH.coerceAtLeast(1))
        // 必须指定主线程 Looper 的 Handler：GLSurfaceView 的 GLThread 没有 Looper，
        // 不传 handler 会在 GL 线程 new Handler() 抛异常/收不到帧回调，导致 REST 自动播放一直等不到首帧。
        st.setOnFrameAvailableListener({
            slot.frameAvailable = true
            requestRender()
        }, main)
        slot.surfaceTexture = st
        slot.surface = Surface(st)
    }

    /** onDrawFrame 里调用：有新帧才 updateTexImage（必须在 GL 线程 + 纹理已 attach 的上下文）。 */
    fun updateVideoOnGl(slot: VideoSlot) {
        if (!slot.frameAvailable) return
        slot.frameAvailable = false
        val st = slot.surfaceTexture ?: return
        try {
            st.updateTexImage()
            st.getTransformMatrix(slot.texMatrix)
            slot.hasFrame = true
        } catch (e: Throwable) {
            slot.failed = true
            Logs.e("LiveMedia", e, "视频开始失败 path=${slot.path}")
        }
    }

    fun releaseVideoOnGl(slot: VideoSlot) {
        // 只删 GL 纹理并通知解码线程停；Surface/SurfaceTexture 在 main 线程 join 线程后释放，避免解码中释放 Surface 崩溃
        slot.released = true
        try { slot.worker?.interrupt() } catch (_: Throwable) {}
        if (slot.texId != 0) GLES20.glDeleteTextures(1, intArrayOf(slot.texId), 0)
        slot.texId = 0
        slot.hasFrame = false
    }

    fun createGifOnGl(slot: GifSlot) {
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        slot.texId = ids[0]
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ids[0])
        setDefault2D()
    }

    /** onDrawFrame 里调用：首帧 glTexImage2D，之后脏帧 glTexSubImage2D。返回是否可画。 */
    fun uploadGifOnGl(slot: GifSlot): Boolean {
        val bmp = slot.bitmap ?: return false
        if (bmp.isRecycled || slot.texId == 0) return false
        synchronized(slot) {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, slot.texId)
            if (!slot.uploaded) {
                GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
                setDefault2D()
                slot.textureW = bmp.width
                slot.textureH = bmp.height
                slot.uploaded = true
                slot.dirty = false
                return true
            }
            if (!slot.dirty) return true
            GLUtils.texSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, bmp)
            slot.dirty = false
            return true
        }
    }

    fun releaseGifOnGl(slot: GifSlot) {
        if (slot.texId != 0) GLES20.glDeleteTextures(1, intArrayOf(slot.texId), 0)
        slot.texId = 0
        slot.uploaded = false
    }

    private fun setDefault2D() {
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
    }

    // ───────────────────────────── 主线程 ─────────────────────────────

    /**
     * 用 MediaExtractor + MediaCodec 直接解码视频轨道到 SurfaceTexture（只解画面，静音）。
     * 解码器输出的是编码原始帧（不含容器 rotation metadata），因此方向完全由我们在 shader 中
     * 按「metadata + 用户手动旋转偏移」决定，不再依赖 MediaPlayer 是否替我们旋转。
     */
    fun startVideoOnMain(slot: VideoSlot) {
        if (slot.released || slot.worker != null) return
        if (slot.surface == null) return
        val t = Thread({ runVideoDecoder(slot) }, "FlowVideo-${slot.key.hashCode()}")
        t.isDaemon = true
        slot.worker = t
        try { t.start() } catch (e: Throwable) {
            slot.failed = true
            Logs.e("LiveMedia", e, "视频解码线程启动失败 path=${slot.path}")
        }
    }

    private fun runVideoDecoder(slot: VideoSlot) {
        var extractor: MediaExtractor? = null
        var codec: MediaCodec? = null
        try {
            var firstLoop = true
            while (!slot.released) {
                extractor?.release(); extractor = null
                codec?.let { try { it.stop() } catch (_: Throwable) {}; try { it.release() } catch (_: Throwable) {} }; codec = null
                val ex = MediaExtractor()
                extractor = ex
                ex.setDataSource(slot.path)
                var trackIndex = -1
                var mime: String? = null
                for (i in 0 until ex.trackCount) {
                    val fmt = ex.getTrackFormat(i)
                    val m = fmt.getString(MediaFormat.KEY_MIME)
                    if (m != null && m.startsWith("video/")) {
                        trackIndex = i; mime = m; break
                    }
                }
                if (trackIndex < 0 || mime == null) {
                    slot.failed = true
                    Logs.w("LiveMedia", "找不到视频轨道 path=${slot.path}")
                    return
                }
                ex.selectTrack(trackIndex)
                val format = ex.getTrackFormat(trackIndex)
                // 关键：MediaExtractor 会把容器旋转写进 KEY_ROTATION；若原样交给 MediaCodec，
                // 某些解码器会先转一次，我们 shader 再转一次 → 视频上下颠倒。这里清掉，
                // 让解码器只输出编码原始帧，方向完全由 FlowVideoSpan + shader 决定。
                try { format.setInteger(MediaFormat.KEY_ROTATION, 0) } catch (_: Throwable) {}
                val dec = MediaCodec.createDecoderByType(mime)
                codec = dec
                dec.configure(format, slot.surface, null, 0)
                dec.start()
                slot.prepared = true
                if (firstLoop) {
                    firstLoop = false
                    // prepare 完成后再检查暂停状态
                }
                val info = MediaCodec.BufferInfo()
                var inputDone = false
                var outputDone = false
                // 按 PTS 实时节奏播放（之前直接全速 release 导致几倍速）
                var basePtsUs = -1L
                var baseWallNs = 0L
                var accPauseNs = 0L
                var pauseStartNs = -1L
                while (!slot.released && !outputDone) {
                    if (slot.paused || globalPaused) {
                        if (pauseStartNs < 0) pauseStartNs = System.nanoTime()
                        try { Thread.sleep(8) } catch (_: InterruptedException) { return }
                        continue
                    }
                    if (pauseStartNs >= 0) {
                        if (basePtsUs >= 0) accPauseNs += (System.nanoTime() - pauseStartNs)
                        pauseStartNs = -1L
                    }
                    var progressed = false
                    if (!inputDone) {
                        val inIdx = try { dec.dequeueInputBuffer(8_000) } catch (_: Throwable) { -1 }
                        if (inIdx >= 0) {
                            val buf = dec.getInputBuffer(inIdx)
                            val sampleSize = if (buf != null) ex.readSampleData(buf, 0) else -1
                            if (sampleSize < 0) {
                                try { dec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM) } catch (_: Throwable) {}
                                inputDone = true
                            } else {
                                val pts = ex.sampleTime
                                try {
                                    dec.queueInputBuffer(inIdx, 0, sampleSize, pts, 0)
                                    ex.advance()
                                } catch (_: Throwable) { slot.failed = true; return }
                                progressed = true
                            }
                        }
                    }
                    val outIdx = try { dec.dequeueOutputBuffer(info, if (inputDone) 8_000 else 0) } catch (_: Throwable) { -1 }
                    when {
                        outIdx >= 0 -> {
                            val render = info.size > 0 && !slot.released
                            if (render) {
                                if (basePtsUs < 0) {
                                    basePtsUs = info.presentationTimeUs
                                    baseWallNs = System.nanoTime()
                                }
                                val targetNs = (info.presentationTimeUs - basePtsUs).coerceAtLeast(0L) * 1000L
                                // 等到该帧 PTS 再交给 SurfaceTexture；暂停时把暂停时长从播放时钟里扣掉
                                while (!slot.released) {
                                    if (slot.paused || globalPaused) {
                                        if (pauseStartNs < 0) pauseStartNs = System.nanoTime()
                                        try { Thread.sleep(8) } catch (_: InterruptedException) { return }
                                        continue
                                    }
                                    if (pauseStartNs >= 0) {
                                        accPauseNs += (System.nanoTime() - pauseStartNs)
                                        pauseStartNs = -1L
                                    }
                                    val activeNs = System.nanoTime() - baseWallNs - accPauseNs
                                    val remain = targetNs - activeNs
                                    if (remain <= 0) break
                                    val sleepMs = (remain / 1_000_000L).coerceIn(1L, 6L)
                                    try { Thread.sleep(sleepMs) } catch (_: InterruptedException) { return }
                                }
                                if (slot.released) return
                            }
                            try { dec.releaseOutputBuffer(outIdx, render) } catch (_: Throwable) {}
                            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                            progressed = true
                        }
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {}
                        else -> {}
                    }
                    if (!progressed) {
                        try { Thread.sleep(1) } catch (_: InterruptedException) { return }
                    }
                }
                if (slot.released || !slot.loop) break
            }
        } catch (e: InterruptedException) {
            // release
        } catch (e: Throwable) {
            if (!slot.released) {
                slot.failed = true
                Logs.e("LiveMedia", e, "视频解码失败 path=${slot.path}")
            }
        } finally {
            slot.prepared = false
            try { codec?.stop() } catch (_: Throwable) {}
            try { codec?.release() } catch (_: Throwable) {}
            try { extractor?.release() } catch (_: Throwable) {}
        }
    }

    fun setVideoPausedOnMain(slot: VideoSlot, paused: Boolean) {
        slot.paused = paused
    }

    fun releaseVideoOnMain(slot: VideoSlot) {
        slot.released = true
        slot.paused = false
        val t = slot.worker
        slot.worker = null
        try { t?.interrupt() } catch (_: Throwable) {}
        try { t?.join(450) } catch (_: Throwable) {}
        try { slot.surface?.release() } catch (_: Throwable) {}
        slot.surface = null
        try { slot.surfaceTexture?.release() } catch (_: Throwable) {}
        slot.surfaceTexture = null
        slot.prepared = false
    }

    fun loadGifOnMain(slot: GifSlot, onDirty: () -> Unit) {
        val f = File(slot.path)
        if (!f.exists() || f.length() <= 0L) return
        var bmp: Bitmap? = null
        var dr: Drawable? = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                val src = ImageDecoder.createSource(f)
                val d = ImageDecoder.decodeDrawable(src)
                val iw = d.intrinsicWidth.coerceAtLeast(1)
                val ih = d.intrinsicHeight.coerceAtLeast(1)
                val sc = min(1f, GIF_MAX_SIDE.toFloat() / max(iw, ih))
                val bw = max(1, (iw * sc).toInt())
                val bh = max(1, (ih * sc).toInt())
                bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
                d.setBounds(0, 0, bw, bh)
                dr = d
            } catch (_: Throwable) {
                bmp = null
                dr = null
            }
        }
        if (bmp == null) {
            val b = BitmapFactory.decodeFile(slot.path)
            if (b != null) {
                val sc = min(1f, GIF_MAX_SIDE.toFloat() / max(b.width, b.height))
                bmp = if (sc < 1f) Bitmap.createScaledBitmap(b, (b.width * sc).toInt().coerceAtLeast(1), (b.height * sc).toInt().coerceAtLeast(1), true) else b
            }
        }
        val b = bmp ?: return
        synchronized(slot) {
            slot.bitmap = b
            slot.drawable = dr
        }
        val d = dr ?: return
        var queued = false
        d.callback = object : Drawable.Callback {
            override fun invalidateDrawable(who: Drawable) {
                if (queued) return
                queued = true
                main.postDelayed({
                    queued = false
                    val bm = slot.bitmap ?: return@postDelayed
                    if (bm.isRecycled) return@postDelayed
                    synchronized(slot) {
                        if (slot.drawable == null) return@synchronized
                        try {
                            val c = Canvas(bm)
                            c.drawColor(0, android.graphics.PorterDuff.Mode.CLEAR)
                            who.draw(c)
                        } catch (_: Throwable) {}
                    }
                    slot.dirty = true
                    onDirty()
                }, 8L)
            }

            override fun scheduleDrawable(who: Drawable, what: Runnable, whenMs: Long) {}
            override fun unscheduleDrawable(who: Drawable, what: Runnable) {}
        }
        // 立刻画首帧（API28+ 动画 drawable 的当前帧；静态图也是这一帧）
        try {
            val c = Canvas(b)
            c.drawColor(0, android.graphics.PorterDuff.Mode.CLEAR)
            d.draw(c)
        } catch (_: Throwable) {}
        if (d is AnimatedImageDrawable) {
            try {
                d.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
                d.start()
            } catch (_: Throwable) {}
        }
        slot.dirty = true
        onDirty()
    }

    fun releaseGifOnMain(slot: GifSlot) {
        synchronized(slot) {
            val d = slot.drawable
            slot.drawable = null
            if (d is AnimatedImageDrawable) {
                try { d.stop() } catch (_: Throwable) {}
            }
            try { d?.callback = null } catch (_: Throwable) {}
            val b = slot.bitmap
            slot.bitmap = null
            try { b?.recycle() } catch (_: Throwable) {}
        }
    }
}

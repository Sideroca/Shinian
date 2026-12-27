package com.sideroca.shinian

import android.app.Dialog
import android.graphics.Color
import android.graphics.SurfaceTexture
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.Build
import android.view.Gravity
import android.view.Surface
import android.view.TextureView
import android.view.ViewGroup
import android.view.Window
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.min

/**
 * 短按视频后的全屏播放器（独立 Dialog，不透出/不压暗底层笔记）。
 *
 * 视频：MediaExtractor + MediaCodec 解出编码原始帧到 TextureView 的 SurfaceTexture，
 *      方向由 TextureView.rotation = FlowVideoSpan.rotation 统一决定（与页内 shader 一致）。
 * 声音：同一文件的音频轨用 MediaExtractor + MediaCodec + AudioTrack 解码播放（静音文件自动忽略）。
 * 全屏纯黑窗口，dimAmount=0，不再出现旧版 Dialog 把周围笔记压暗的问题。
 */
class VideoFullscreenDialog(
    private val activity: AppCompatActivity,
    private val span: FlowVideoSpan
) {
    private var dialog: Dialog? = null
    private var texture: TextureView? = null
    private var surface: Surface? = null
    @Volatile private var closed = false
    @Volatile private var videoThread: Thread? = null
    @Volatile private var audioThread: Thread? = null
    @Volatile private var audioTrack: AudioTrack? = null

    fun show() {
        val file = java.io.File(span.path)
        if (!file.exists() || file.length() <= 0L) {
            android.widget.Toast.makeText(activity, "视频文件不存在", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        val dm = activity.resources.displayMetrics
        val maxW = dm.widthPixels.coerceAtLeast(1)
        val maxH = dm.heightPixels.coerceAtLeast(1)
        val (dispW, dispH) = span.mediaSize()
        val aspect = dispW.toFloat().coerceAtLeast(1f) / dispH.toFloat().coerceAtLeast(1f)
        var fitW = maxW.toFloat()
        var fitH = fitW / aspect
        if (fitH > maxH) {
            fitH = maxH.toFloat()
            fitW = fitH * aspect
        }
        val rot = span.rotation
        val rotated90 = rot == 90 || rot == 270
        val viewW = (if (rotated90) fitH else fitW).toInt().coerceAtLeast(1)
        val viewH = (if (rotated90) fitW else fitH).toInt().coerceAtLeast(1)

        val container = FrameLayout(activity).apply {
            setBackgroundColor(Color.BLACK)
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        val tv = TextureView(activity).apply {
            rotation = rot.toFloat()
            surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
                    if (closed) return
                    try {
                        val s = Surface(st)
                        surface = s
                        startDecoders(s)
                    } catch (t: Throwable) {
                        Logs.e("VideoFullscreen", t, "创建 Surface 失败")
                    }
                }
                override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {}
                override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                    stopDecoders()
                    return true
                }
                override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
            }
            setOnClickListener { dismiss() }
        }
        container.addView(tv, FrameLayout.LayoutParams(viewW, viewH, Gravity.CENTER))
        container.setOnClickListener { dismiss() }
        texture = tv

        val d = Dialog(activity, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        d.requestWindowFeature(Window.FEATURE_NO_TITLE)
        d.setContentView(container, ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))
        d.setOnDismissListener {
            closed = true
            stopDecoders()
            texture = null
            if (dialog === d) dialog = null
        }
        d.show()
        try {
            d.window?.setDimAmount(0f)
            d.window?.decorView?.setBackgroundColor(Color.BLACK)
        } catch (_: Throwable) {}
        dialog = d
    }

    fun dismiss() {
        closed = true
        val d = dialog
        dialog = null
        try { d?.dismiss() } catch (_: Throwable) {}
        stopDecoders()
    }

    private fun startDecoders(surface: Surface) {
        val vt = Thread({ decodeVideoLoop(surface) }, "FullscreenVideo")
        vt.isDaemon = true
        videoThread = vt
        vt.start()
        val at = Thread({ decodeAudioLoop() }, "FullscreenAudio")
        at.isDaemon = true
        audioThread = at
        at.start()
    }

    private fun stopDecoders() {
        closed = true
        val v = videoThread; videoThread = null
        val a = audioThread; audioThread = null
        try { v?.interrupt() } catch (_: Throwable) {}
        try { a?.interrupt() } catch (_: Throwable) {}
        try { v?.join(350) } catch (_: Throwable) {}
        try { a?.join(350) } catch (_: Throwable) {}
        val song = audioTrack
        audioTrack = null
        try { song?.pause() } catch (_: Throwable) {}
        try { song?.flush() } catch (_: Throwable) {}
        try { song?.release() } catch (_: Throwable) {}
        try { surface?.release() } catch (_: Throwable) {}
        surface = null
    }

    private fun findTrack(ex: MediaExtractor, prefix: String): Int {
        for (i in 0 until ex.trackCount) {
            val m = ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: continue
            if (m.startsWith(prefix)) return i
        }
        return -1
    }

    private fun decodeVideoLoop(surface: Surface) {
        var extractor: MediaExtractor? = null
        var codec: MediaCodec? = null
        try {
            while (!closed) {
                extractor?.release(); extractor = null
                codec?.let { try { it.stop() } catch (_: Throwable) {}; try { it.release() } catch (_: Throwable) {} }; codec = null
                val ex = MediaExtractor(); extractor = ex
                ex.setDataSource(span.path)
                val track = findTrack(ex, "video/")
                if (track < 0) return
                ex.selectTrack(track)
                val mime = ex.getTrackFormat(track).getString(MediaFormat.KEY_MIME) ?: return
                val format = ex.getTrackFormat(track)
                try { format.setInteger(MediaFormat.KEY_ROTATION, 0) } catch (_: Throwable) {}
                val dec = MediaCodec.createDecoderByType(mime); codec = dec
                dec.configure(format, surface, null, 0)
                dec.start()
                val info = MediaCodec.BufferInfo()
                var inputDone = false
                var outputDone = false
                var basePts = -1L
                var baseWall = 0L
                while (!closed && !outputDone) {
                    if (closed) return
                    var progressed = false
                    if (!inputDone) {
                        val inIdx = try { dec.dequeueInputBuffer(8_000) } catch (_: Throwable) { -1 }
                        if (inIdx >= 0) {
                            val buf = dec.getInputBuffer(inIdx)
                            val sz = if (buf != null) ex.readSampleData(buf, 0) else -1
                            if (sz < 0) {
                                try { dec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM) } catch (_: Throwable) {}
                                inputDone = true
                            } else {
                                val pts = ex.sampleTime
                                try {
                                    dec.queueInputBuffer(inIdx, 0, sz, pts, 0)
                                    ex.advance()
                                } catch (_: Throwable) { return }
                                progressed = true
                            }
                        }
                    }
                    val outIdx = try { dec.dequeueOutputBuffer(info, if (inputDone) 8_000 else 0) } catch (_: Throwable) { -1 }
                    when {
                        outIdx >= 0 -> {
                            val render = info.size > 0 && !closed
                            if (render) {
                                if (basePts < 0) {
                                    basePts = info.presentationTimeUs
                                    baseWall = System.nanoTime()
                                }
                                val target = (info.presentationTimeUs - basePts).coerceAtLeast(0L) * 1000L
                                // 最多提前等待当前帧，保持真实倍速
                                val remain = (baseWall + target) - System.nanoTime()
                                if (remain > 0) {
                                    var left = remain
                                    while (left > 0 && !closed) {
                                        val ms = min(8L, max(1L, left / 1_000_000L))
                                        try { Thread.sleep(ms) } catch (_: InterruptedException) { return }
                                        left = (baseWall + target) - System.nanoTime()
                                    }
                                }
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
                if (closed) return
                // 循环播放
            }
        } catch (_: InterruptedException) {
        } catch (t: Throwable) {
            if (!closed) Logs.e("VideoFullscreen", t, "全屏视频解码失败 path=${span.path}")
        } finally {
            try { codec?.stop() } catch (_: Throwable) {}
            try { codec?.release() } catch (_: Throwable) {}
            try { extractor?.release() } catch (_: Throwable) {}
        }
    }

    private fun decodeAudioLoop() {
        var extractor: MediaExtractor? = null
        var codec: MediaCodec? = null
        try {
            while (!closed) {
                extractor?.release(); extractor = null
                codec?.let { try { it.stop() } catch (_: Throwable) {}; try { it.release() } catch (_: Throwable) {} }; codec = null
                val ex = MediaExtractor(); extractor = ex
                ex.setDataSource(span.path)
                val track = findTrack(ex, "audio/")
                if (track < 0) return
                ex.selectTrack(track)
                val format = ex.getTrackFormat(track)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: return
                val dec = MediaCodec.createDecoderByType(mime); codec = dec
                dec.configure(format, null, null, 0)
                dec.start()
                var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8000)
                var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 2)
                var encoding = if (Build.VERSION.SDK_INT >= 31 && format.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                    format.getInteger(MediaFormat.KEY_PCM_ENCODING)
                } else AudioFormat.ENCODING_PCM_16BIT
                var trackOut: AudioTrack? = null
                fun ensureAudioTrack() {
                    if (trackOut != null || closed) return
                    val minBuf = try { AudioTrack.getMinBufferSize(sampleRate, if (channels == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO, encoding) } catch (_: Throwable) { -1 }
                    val bufSize = max(4096, if (minBuf > 0) minBuf * 2 else sampleRate * channels * 2 / 6)
                    val t = AudioTrack.Builder()
                        .setAudioAttributes(AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build())
                        .setAudioFormat(AudioFormat.Builder()
                            .setEncoding(encoding)
                            .setSampleRate(sampleRate)
                            .setChannelMask(if (channels == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO)
                            .build())
                        .setBufferSizeInBytes(bufSize)
                        .setTransferMode(AudioTrack.MODE_STREAM)
                        .build()
                    trackOut = t
                    audioTrack = t
                    try { t.play() } catch (_: Throwable) {}
                }
                val info = MediaCodec.BufferInfo()
                var inputDone = false
                var outputDone = false
                while (!closed && !outputDone) {
                    var progressed = false
                    if (!inputDone) {
                        val inIdx = try { dec.dequeueInputBuffer(8_000) } catch (_: Throwable) { -1 }
                        if (inIdx >= 0) {
                            val buf = dec.getInputBuffer(inIdx)
                            val sz = if (buf != null) ex.readSampleData(buf, 0) else -1
                            if (sz < 0) {
                                try { dec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM) } catch (_: Throwable) {}
                                inputDone = true
                            } else {
                                val pts = ex.sampleTime
                                try {
                                    dec.queueInputBuffer(inIdx, 0, sz, pts, 0)
                                    ex.advance()
                                } catch (_: Throwable) { return }
                                progressed = true
                            }
                        }
                    }
                    val outIdx = try { dec.dequeueOutputBuffer(info, if (inputDone) 8_000 else 0) } catch (_: Throwable) { -1 }
                    when {
                        outIdx >= 0 -> {
                            if (info.size > 0 && !closed) {
                                ensureAudioTrack()
                                val ob = try { dec.getOutputBuffer(outIdx) } catch (_: Throwable) { null }
                                val t = trackOut
                                if (ob != null && t != null) {
                                    ob.position(info.offset)
                                    ob.limit(info.offset + info.size)
                                    if (info.size > 0) {
                                        try { t.write(ob, info.size, AudioTrack.WRITE_BLOCKING) } catch (_: Throwable) {}
                                    }
                                }
                            }
                            try { dec.releaseOutputBuffer(outIdx, false) } catch (_: Throwable) {}
                            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                            progressed = true
                        }
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            try {
                                val of = dec.outputFormat
                                sampleRate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8000)
                                channels = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 2)
                                if (Build.VERSION.SDK_INT >= 31 && of.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                                    encoding = of.getInteger(MediaFormat.KEY_PCM_ENCODING)
                                }
                                // 输出格式变化后重建 AudioTrack
                                try { trackOut?.release() } catch (_: Throwable) {}
                                trackOut = null; audioTrack = null
                            } catch (_: Throwable) {}
                        }
                        else -> {}
                    }
                    if (!progressed) {
                        try { Thread.sleep(1) } catch (_: InterruptedException) { return }
                    }
                }
                try { trackOut?.stop() } catch (_: Throwable) {}
                try { trackOut?.release() } catch (_: Throwable) {}
                trackOut = null; audioTrack = null
                if (closed) return
                // 音频循环重开
            }
        } catch (_: InterruptedException) {
        } catch (t: Throwable) {
            if (!closed) Logs.w("VideoFullscreen", "全屏音频解码失败 path=${span.path}: ${t.message}")
        } finally {
            try { codec?.stop() } catch (_: Throwable) {}
            try { codec?.release() } catch (_: Throwable) {}
            try { extractor?.release() } catch (_: Throwable) {}
        }
    }
}

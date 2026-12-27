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
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.Surface
import android.view.ViewGroup
import android.view.Window
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.max
import kotlin.math.min

/**
 * 短按视频后的全屏播放器（独立 Dialog，纯黑 dim=0，不会压暗底层笔记）。
 *
 * 方向：不再用 TextureView.rotation —— 全屏和页内共用同一套 OES shader 旋转公式
 * (`FlowVideoSpan.rotation` 在 fragment shader 内对 UV 旋转)，解码器都只输出原始帧，
 * 保证「页内正着 = 全屏也正着」。
 *
 * 视频：MediaExtractor + MediaCodec → SurfaceTexture(OES)；音频：MediaCodec + AudioTrack。
 */
class VideoFullscreenDialog(
    private val activity: AppCompatActivity,
    private val span: FlowVideoSpan
) {
    companion object {
        private const val MIN_ZOOM = 0.15f
        private const val MAX_ZOOM = 12f
    }
    private var dialog: Dialog? = null
    private var glView: GLSurfaceView? = null
    private var renderer: FullscreenVideoRenderer? = null
    private var surface: Surface? = null
    @Volatile private var closed = false
    @Volatile private var videoThread: Thread? = null
    @Volatile private var audioThread: Thread? = null
    @Volatile private var audioTrack: AudioTrack? = null
    private var zoom = 1f
    private var panX = 0f
    private var panY = 0f
    private var lastTouchX = 0f
    private var lastTouchY = 0f
    private var downX = 0f
    private var downY = 0f
    private var moved = false
    private var scaling = false
    private var lastFocusNdcX = 0f
    private var lastFocusNdcY = 0f
    private var haveFocus = false
    private var scaleDetector: ScaleGestureDetector? = null
    private var gestureDetector: GestureDetector? = null

    fun show() {
        val file = java.io.File(span.path)
        if (!file.exists() || file.length() <= 0L) {
            android.widget.Toast.makeText(activity, "视频文件不存在", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        val (mediaW, mediaH) = span.mediaSize()
        val (bufW, bufH) = span.bufferSize()
        val rot = span.rotation
        val r = FullscreenVideoRenderer(mediaW.toFloat(), mediaH.toFloat(), bufW, bufH, rot) { s ->
            if (!closed) {
                surface = s
                startDecoders(s)
            }
        }
        renderer = r
        val gv = GLSurfaceView(activity).apply {
            setEGLContextClientVersion(2)
            setEGLConfigChooser(8, 8, 8, 8, 16, 0)
            setRenderer(r)
            renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
        }
        r.attachView(gv)
        glView = gv
        val container = FrameLayout(activity).apply {
            setBackgroundColor(Color.BLACK)
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        container.addView(gv, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ))
        installGestures(gv)

        val d = Dialog(activity, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        d.requestWindowFeature(Window.FEATURE_NO_TITLE)
        d.setContentView(container, ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))
        d.setOnDismissListener {
            closed = true
            stopDecoders()
            try { gv.onPause() } catch (_: Throwable) {}
            glView = null
            renderer = null
            if (dialog === d) dialog = null
        }
        d.show()
        try {
            d.window?.setDimAmount(0f)
            d.window?.decorView?.setBackgroundColor(Color.BLACK)
        } catch (_: Throwable) {}
        dialog = d
        try { gv.onResume() } catch (_: Throwable) {}
    }

    fun dismiss() {
        closed = true
        val d = dialog
        dialog = null
        try { d?.dismiss() } catch (_: Throwable) {}
        stopDecoders()
        try { glView?.onPause() } catch (_: Throwable) {}
    }

    private fun applyTransform() {
        val r = renderer ?: return
        val c = r.clampPan(zoom, panX, panY)
        panX = c[0]; panY = c[1]
        r.setViewTransform(zoom, panX, panY)
    }

    private fun installGestures(gv: GLSurfaceView) {
        val density = activity.resources.displayMetrics.density
        val slop = android.view.ViewConfiguration.get(activity).scaledTouchSlop
        gestureDetector = GestureDetector(activity, object : GestureDetector.SimpleOnGestureListener() {
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                dismiss()
                return true
            }
            override fun onDoubleTap(e: MotionEvent): Boolean {
                val w = gv.width.coerceAtLeast(1).toFloat()
                val h = gv.height.coerceAtLeast(1).toFloat()
                val fx = 2f * e.x / w - 1f
                val fy = 1f - 2f * e.y / h
                if (zoom > 1.01f) {
                    zoom = 1f; panX = 0f; panY = 0f
                } else {
                    val nz = 2.5f
                    val k = nz / zoom
                    panX = fx - (fx - panX) * k
                    panY = fy - (fy - panY) * k
                    zoom = nz
                }
                applyTransform()
                return true
            }
        })
        scaleDetector = ScaleGestureDetector(activity, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                scaling = true
                haveFocus = false
                return true
            }
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val w = gv.width.coerceAtLeast(1).toFloat()
                val h = gv.height.coerceAtLeast(1).toFloat()
                val fx = 2f * detector.focusX / w - 1f
                val fy = 1f - 2f * detector.focusY / h
                var ox = panX
                var oy = panY
                if (haveFocus) {
                    ox += fx - lastFocusNdcX
                    oy += fy - lastFocusNdcY
                }
                val nz = (zoom * detector.scaleFactor).coerceIn(MIN_ZOOM, MAX_ZOOM)
                val k = nz / zoom.coerceAtLeast(0.001f)
                ox = fx - (fx - ox) * k
                oy = fy - (fy - oy) * k
                zoom = nz
                panX = ox; panY = oy
                lastFocusNdcX = fx; lastFocusNdcY = fy; haveFocus = true
                applyTransform()
                return true
            }
            override fun onScaleEnd(detector: ScaleGestureDetector) {
                scaling = false
                haveFocus = false
            }
        })
        gv.setOnTouchListener { v, e ->
            scaleDetector?.onTouchEvent(e)
            gestureDetector?.onTouchEvent(e)
            val w = v.width.coerceAtLeast(1).toFloat()
            val h = v.height.coerceAtLeast(1).toFloat()
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    lastTouchX = e.x; lastTouchY = e.y
                    downX = e.x; downY = e.y
                    moved = false
                    haveFocus = false
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    moved = true
                    haveFocus = false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (e.pointerCount == 1 && !scaling && !(scaleDetector?.isInProgress ?: false)) {
                        val dx = e.x - lastTouchX
                        val dy = e.y - lastTouchY
                        if (Math.hypot((e.x - downX).toDouble(), (e.y - downY).toDouble()) > slop * 1.2) moved = true
                        if (moved && zoom > 1.001f) {
                            panX += dx * 2f / w
                            panY -= dy * 2f / h
                            applyTransform()
                        }
                    }
                    lastTouchX = e.x; lastTouchY = e.y
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    haveFocus = false
                }
            }
            true
        }
    }

    private fun startDecoders(surface: Surface) {
        if (videoThread != null) return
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
        renderer?.active = false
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
        val gv = glView
        val r = renderer
        if (gv != null && r != null) {
            try { gv.queueEvent { r.releaseGl() } } catch (_: Throwable) {}
        }
    }

    private fun findTrack(ex: MediaExtractor, prefix: String): Int {
        for (i in 0 until ex.trackCount) {
            val m = ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: continue
            if (m.startsWith(prefix)) return i
        }
        return -1
    }

    /** 与 LiveMedia 的页内解码同一节奏：只输出编码原始帧，按 PTS 实时播放。 */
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
                                var left = (baseWall + target) - System.nanoTime()
                                while (left > 0 && !closed) {
                                    val ms = min(8L, max(1L, left / 1_000_000L))
                                    try { Thread.sleep(ms) } catch (_: InterruptedException) { return }
                                    left = (baseWall + target) - System.nanoTime()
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
                    val minBuf = try {
                        AudioTrack.getMinBufferSize(sampleRate, if (channels == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO, encoding)
                    } catch (_: Throwable) { -1 }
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

    /**
     * 全屏 OES 渲染器：与 PageTurnRenderer 的 EXT shader 使用完全相同的 UV 旋转公式
     * （0/90/180/270），不再通过 TextureView.rotation 做第二次/不同方向的旋转。
     */
    private class FullscreenVideoRenderer(
        private val mediaW: Float,
        private val mediaH: Float,
        private val bufferW: Int,
        private val bufferH: Int,
        private val rotation: Int,
        private val onSurfaceReady: (Surface) -> Unit
    ) : GLSurfaceView.Renderer {
        @Volatile var active = true
        private var viewW = 1
        private var viewH = 1
        private var texId = 0
        private var surfaceTexture: SurfaceTexture? = null
        private var surface: Surface? = null
        @Volatile private var frameAvailable = false
        private var hasFrame = false
        private val texMatrix = FloatArray(16)
        private var prog = 0
        private var aPos = 0
        private var aUv = 0
        private var uTexMatrix = 0
        private var uRotation = 0
        private var uTex = 0
        private var uViewScaleLoc = 0
        private var uViewOffsetLoc = 0
        @Volatile private var viewScale = 1f
        @Volatile private var viewOffsetX = 0f
        @Volatile private var viewOffsetY = 0f
        @Volatile private var fitSx = 1f
        @Volatile private var fitSy = 1f
        private var vertexBuf: FloatBuffer? = null
        private var glViewRef: GLSurfaceView? = null

        private val vs = """
            attribute vec3 aPos;
            attribute vec2 aUv;
            varying vec2 vUv;
            uniform float uViewScale;
            uniform vec2 uViewOffset;
            void main() {
                vUv = aUv;
                gl_Position = vec4(aPos.xy * uViewScale + uViewOffset, 0.0, 1.0);
            }
        """.trimIndent()

        private val fs = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            varying vec2 vUv;
            uniform samplerExternalOES uTex;
            uniform mat4 uTexMatrix;
            uniform float uRotation;
            void main() {
                vec2 ruv = vUv;
                if (uRotation > 45.0 && uRotation < 135.0) ruv = vec2(vUv.y, 1.0 - vUv.x);
                else if (uRotation > 135.0 && uRotation < 225.0) ruv = vec2(1.0 - vUv.x, 1.0 - vUv.y);
                else if (uRotation > 225.0 && uRotation < 315.0) ruv = vec2(1.0 - vUv.y, vUv.x);
                vec2 suv = (uTexMatrix * vec4(ruv, 0.0, 1.0)).xy;
                gl_FragColor = vec4(texture2D(uTex, suv).rgb, 1.0);
            }
        """.trimIndent()

        override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
            val ids = IntArray(1)
            GLES20.glGenTextures(1, ids, 0)
            texId = ids[0]
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texId)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            val st = SurfaceTexture(texId)
            st.setDefaultBufferSize(bufferW.coerceAtLeast(1), bufferH.coerceAtLeast(1))
            val main = Handler(Looper.getMainLooper())
            st.setOnFrameAvailableListener({
                frameAvailable = true
                try { glViewRef?.requestRender() } catch (_: Throwable) {}
            }, main)
            surfaceTexture = st
            val s = Surface(st)
            surface = s
            prog = buildProgram(vs, fs)
            aPos = GLES20.glGetAttribLocation(prog, "aPos")
            aUv = GLES20.glGetAttribLocation(prog, "aUv")
            uTexMatrix = GLES20.glGetUniformLocation(prog, "uTexMatrix")
            uRotation = GLES20.glGetUniformLocation(prog, "uRotation")
            uTex = GLES20.glGetUniformLocation(prog, "uTex")
            uViewScaleLoc = GLES20.glGetUniformLocation(prog, "uViewScale")
            uViewOffsetLoc = GLES20.glGetUniformLocation(prog, "uViewOffset")
            onSurfaceReady(s)
        }

        fun attachView(v: GLSurfaceView) { glViewRef = v }

        override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
            viewW = width.coerceAtLeast(1)
            viewH = height.coerceAtLeast(1)
            GLES20.glViewport(0, 0, viewW, viewH)
            rebuildQuad()
        }

        private fun rebuildQuad() {
            val viewAspect = viewW.toFloat() / viewH.toFloat()
            val dispAspect = (mediaW / mediaH.coerceAtLeast(1f)).coerceAtLeast(0.01f)
            val sx: Float
            val sy: Float
            if (viewAspect > dispAspect) {
                sx = dispAspect / viewAspect
                sy = 1f
            } else {
                sx = 1f
                sy = viewAspect / dispAspect
            }
            fitSx = sx; fitSy = sy
            // UV 的 v=0 在屏幕上方，与 PageTurnRenderer 的 quad 约定一致
            val data = floatArrayOf(
                -sx,  sy, 0f,  0f, 0f,
                 sx,  sy, 0f,  1f, 0f,
                 sx, -sy, 0f,  1f, 1f,
                -sx,  sy, 0f,  0f, 0f,
                 sx, -sy, 0f,  1f, 1f,
                -sx, -sy, 0f,  0f, 1f
            )
            vertexBuf = ByteBuffer.allocateDirect(data.size * 4)
                .order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
                    put(data); position(0)
                }
        }

        override fun onDrawFrame(gl: GL10?) {
            GLES20.glViewport(0, 0, viewW, viewH)
            GLES20.glClearColor(0f, 0f, 0f, 1f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            if (!active) return
            val st = surfaceTexture ?: return
            if (frameAvailable) {
                frameAvailable = false
                try {
                    st.updateTexImage()
                    st.getTransformMatrix(texMatrix)
                    hasFrame = true
                } catch (_: Throwable) {}
            }
            if (!hasFrame) return
            val vb = vertexBuf ?: return
            GLES20.glUseProgram(prog)
            GLES20.glUniformMatrix4fv(uTexMatrix, 1, false, texMatrix, 0)
            GLES20.glUniform1f(uRotation, ((rotation % 360 + 360) % 360).toFloat())
            GLES20.glUniform1f(uViewScaleLoc, viewScale)
            GLES20.glUniform2f(uViewOffsetLoc, viewOffsetX, viewOffsetY)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texId)
            GLES20.glUniform1i(uTex, 0)
            vb.position(0)
            GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, 20, vb)
            GLES20.glEnableVertexAttribArray(aPos)
            vb.position(3)
            GLES20.glVertexAttribPointer(aUv, 2, GLES20.GL_FLOAT, false, 20, vb)
            GLES20.glEnableVertexAttribArray(aUv)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 6)
            GLES20.glDisableVertexAttribArray(aPos)
            GLES20.glDisableVertexAttribArray(aUv)
        }

        fun setViewTransform(scale: Float, ox: Float, oy: Float) {
            viewScale = scale
            viewOffsetX = ox
            viewOffsetY = oy
        }

        fun clampPan(scale: Float, ox: Float, oy: Float): FloatArray {
            val s = scale.coerceIn(MIN_ZOOM, MAX_ZOOM)
            val maxX = (fitSx * s - 1f).coerceAtLeast(0f)
            val maxY = (fitSy * s - 1f).coerceAtLeast(0f)
            return floatArrayOf(ox.coerceIn(-maxX, maxX), oy.coerceIn(-maxY, maxY))
        }

        fun releaseGl() {
            active = false
            if (texId != 0) {
                try { GLES20.glDeleteTextures(1, intArrayOf(texId), 0) } catch (_: Throwable) {}
                texId = 0
            }
            try { surface?.release() } catch (_: Throwable) {}
            surface = null
            try { surfaceTexture?.release() } catch (_: Throwable) {}
            surfaceTexture = null
            if (prog != 0) {
                try { GLES20.glDeleteProgram(prog) } catch (_: Throwable) {}
                prog = 0
            }
            hasFrame = false
        }

        private fun buildProgram(vsSrc: String, fsSrc: String): Int {
            val v = compile(GLES20.GL_VERTEX_SHADER, vsSrc)
            val f = compile(GLES20.GL_FRAGMENT_SHADER, fsSrc)
            val p = GLES20.glCreateProgram()
            GLES20.glAttachShader(p, v)
            GLES20.glAttachShader(p, f)
            GLES20.glLinkProgram(p)
            val status = IntArray(1)
            GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, status, 0)
            if (status[0] == 0) {
                Logs.w("VideoFullscreen", "GL link 失败: " + GLES20.glGetProgramInfoLog(p))
            }
            GLES20.glDeleteShader(v)
            GLES20.glDeleteShader(f)
            return p
        }

        private fun compile(type: Int, src: String): Int {
            val s = GLES20.glCreateShader(type)
            GLES20.glShaderSource(s, src)
            GLES20.glCompileShader(s)
            val ok = IntArray(1)
            GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0)
            if (ok[0] == 0) Logs.w("VideoFullscreen", "GL shader 编译失败: " + GLES20.glGetShaderInfoLog(s))
            return s
        }
    }
}

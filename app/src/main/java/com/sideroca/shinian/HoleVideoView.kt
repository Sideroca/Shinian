package com.sideroca.shinian

import android.content.Context
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.os.Handler
import android.os.Looper
import android.view.Surface
import android.view.View
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * 黑洞视频皮肤（M14 原型）：
 *  - 原视频循环播放（OES 外纹理），保留原始 1904×1072 / 24fps；
 *  - 动态逐像素亮度抠黑底：alpha = smoothstep(低,高, max(r,g,b))，不是固定圆形裁切；
 *  - 仅中央事件视界黑核强制不透明（视频内部黑核保持黑色）；
 *  - GL 背景透明，可叠加在纸色/首页/组件之上；引力透镜独立在 HoleView，不在这里。
 */
class HoleVideoView @JvmOverloads constructor(
    context: Context,
    attrs: android.util.AttributeSet? = null
) : GLSurfaceView(context, attrs) {

    private val main = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private var surfaceTexture: SurfaceTexture? = null
    private var texId = 0
    private var program = 0
    private var uTexLoc = 0
    private var uMatrixLoc = 0
    private var uScaleLoc = 0
    private var uOffsetLoc = 0
    private var uLumaLowLoc = 0
    private var uLumaHighLoc = 0
    private var uCoreLoc = 0
    private var awaitFrame = false
    private val texMatrix = FloatArray(16).also { Matrix.setIdentityM(it, 0) }
    private var videoAspect = 1904f / 1072f
    private var videoW = 1904
    private var videoH = 1072
    var lumaLow = 0.015f
    var lumaHigh = 0.10f
    var coreKeep = true
    var volume = 1f

    init {
        setEGLContextClientVersion(2)
        setEGLConfigChooser(8, 8, 8, 8, 16, 0)
        holder.setFormat(android.graphics.PixelFormat.TRANSLUCENT)
        setZOrderOnTop(true)
        isClickable = false
        isFocusable = false
        setRenderer(Renderer())
        renderMode = RENDERMODE_WHEN_DIRTY
    }

    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean = false
    override fun onTouchEvent(event: android.view.MotionEvent): Boolean = false

    private inner class Renderer : GLSurfaceView.Renderer {
        private val verts: FloatBuffer = ByteBuffer.allocateDirect(8 * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
                put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
                position(0)
            }
        private val uvs: FloatBuffer = ByteBuffer.allocateDirect(8 * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
                put(floatArrayOf(0f, 1f, 1f, 1f, 0f, 0f, 1f, 0f))
                position(0)
            }

        override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
            GLES20.glClearColor(0f, 0f, 0f, 0f)
            val vs = """
                attribute vec4 aPos;
                attribute vec2 aUv;
                uniform vec2 uScale;
                uniform vec2 uOffset;
                varying vec2 vUv;
                void main() {
                    vUv = aUv;
                    gl_Position = vec4(aPos.x * uScale.x + uOffset.x, aPos.y * uScale.y + uOffset.y, 0.0, 1.0);
                }
            """.trimIndent()
            val fs = """
                #extension GL_OES_EGL_image_external : require
                #ifdef GL_FRAGMENT_PRECISION_HIGH
                precision highp float;
                #else
                precision mediump float;
                #endif
                uniform samplerExternalOES uTex;
                uniform mat4 uTexMatrix;
                varying vec2 vUv;
                uniform float uLumaLow;
                uniform float uLumaHigh;
                uniform float uCore;
                void main() {
                    vec2 uv = (uTexMatrix * vec4(vUv, 0.0, 1.0)).xy;
                    vec3 c = texture2D(uTex, uv).rgb;
                    float lum = max(c.r, max(c.g, c.b));
                    float alpha = smoothstep(uLumaLow, uLumaHigh, lum);
                    // 仅中央事件视界黑核强制不透明（不是裁切整个圆）；黑底由逐像素亮度动态抠掉
                    vec2 pc = (vUv - vec2(0.5, 0.5)) * vec2(${videoAspect}, 1.0);
                    float core = 1.0 - smoothstep(uCore - 0.04, uCore + 0.02, length(pc));
                    if (uCore > 0.01) {
                        alpha = max(alpha, core);
                        c = mix(c, vec3(0.0), core * 0.90);
                    }
                    gl_FragColor = vec4(c, alpha);
                }
            """.trimIndent()
            program = link(vs, fs)
            uTexLoc = GLES20.glGetUniformLocation(program, "uTex")
            uMatrixLoc = GLES20.glGetUniformLocation(program, "uTexMatrix")
            uScaleLoc = GLES20.glGetUniformLocation(program, "uScale")
            uOffsetLoc = GLES20.glGetUniformLocation(program, "uOffset")
            uLumaLowLoc = GLES20.glGetUniformLocation(program, "uLumaLow")
            uLumaHighLoc = GLES20.glGetUniformLocation(program, "uLumaHigh")
            uCoreLoc = GLES20.glGetUniformLocation(program, "uCore")
            val arr = IntArray(1)
            GLES20.glGenTextures(1, arr, 0)
            texId = arr[0]
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texId)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            val st = SurfaceTexture(texId)
            st.setOnFrameAvailableListener {
                awaitFrame = true
                requestRender()
            }
            surfaceTexture = st
            main.post { startPlayer(st) }
        }

        override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
            GLES20.glViewport(0, 0, width, height)
        }

        override fun onDrawFrame(gl: GL10?) {
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            val st = surfaceTexture ?: return
            if (awaitFrame) {
                try {
                    st.updateTexImage()
                    st.getTransformMatrix(texMatrix)
                } catch (_: Throwable) {}
                awaitFrame = false
            }
            val w = width.toFloat().coerceAtLeast(1f)
            val h = height.toFloat().coerceAtLeast(1f)
            // 视频宽度铺满约 1.08 屏宽；高度按 16:9 原比例；居中显示
            val drawW = w * 1.08f
            val drawH = drawW / videoAspect
            val scaleX = drawW / w
            val scaleY = drawH / h
            GLES20.glUseProgram(program)
            GLES20.glEnable(GLES20.GL_BLEND)
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
            val aPos = GLES20.glGetAttribLocation(program, "aPos")
            val aUv = GLES20.glGetAttribLocation(program, "aUv")
            GLES20.glEnableVertexAttribArray(aPos)
            GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 0, verts)
            GLES20.glEnableVertexAttribArray(aUv)
            GLES20.glVertexAttribPointer(aUv, 2, GLES20.GL_FLOAT, false, 0, uvs)
            GLES20.glUniform2f(uScaleLoc, scaleX, scaleY)
            GLES20.glUniform2f(uOffsetLoc, 0f, 0f)
            GLES20.glUniform1f(uLumaLowLoc, lumaLow)
            GLES20.glUniform1f(uLumaHighLoc, lumaHigh)
            GLES20.glUniform1f(uCoreLoc, if (coreKeep) 0.235f else 0f)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texId)
            GLES20.glUniform1i(uTexLoc, 0)
            GLES20.glUniformMatrix4fv(uMatrixLoc, 1, false, texMatrix, 0)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GLES20.glDisableVertexAttribArray(aPos)
            GLES20.glDisableVertexAttribArray(aUv)
        }
    }

    private fun link(vs: String, fs: String): Int {
        fun sh(type: Int, src: String): Int {
            val s = GLES20.glCreateShader(type)
            GLES20.glShaderSource(s, src)
            GLES20.glCompileShader(s)
            return s
        }
        val v = sh(GLES20.GL_VERTEX_SHADER, vs)
        val f = sh(GLES20.GL_FRAGMENT_SHADER, fs)
        val p = GLES20.glCreateProgram()
        GLES20.glAttachShader(p, v); GLES20.glAttachShader(p, f); GLES20.glLinkProgram(p)
        GLES20.glDeleteShader(v); GLES20.glDeleteShader(f)
        return p
    }

    private fun startPlayer(st: SurfaceTexture) {
        try {
            player?.release()
            val p = MediaPlayer()
            val afd = context.assets.openFd("bh/bh_m14.mp4")
            p.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
            afd.close()
            p.setSurface(Surface(st))
            p.isLooping = true
            p.setVolume(volume, volume)
            p.setOnVideoSizeChangedListener { _, w, h ->
                if (w > 0 && h > 0) {
                    videoW = w; videoH = h; videoAspect = w.toFloat() / h.toFloat()
                }
            }
            p.setOnPreparedListener { mp ->
                videoAspect = if (mp.videoWidth > 0 && mp.videoHeight > 0) mp.videoWidth.toFloat() / mp.videoHeight else videoAspect
                try { mp.start() } catch (_: Throwable) {}
                renderMode = RENDERMODE_CONTINUOUSLY
            }
            p.prepareAsync()
            player = p
        } catch (t: Throwable) {
            Logs.e("HoleVideoView", t, "M14 视频初始化失败")
        }
    }

    override fun onPause() {
        super.onPause()
        try { if (player?.isPlaying == true) player?.pause() } catch (_: Throwable) {}
    }

    override fun onResume() {
        super.onResume()
        try { if (player != null && player?.isPlaying == false) player?.start() } catch (_: Throwable) {}
    }

    override fun onDetachedFromWindow() {
        try { player?.release() } catch (_: Throwable) {}
        player = null
        super.onDetachedFromWindow()
    }
}

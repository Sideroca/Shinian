package com.sideroca.shinian.magic

import android.graphics.Bitmap
import android.graphics.Color
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.opengl.Matrix
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.atan
import kotlin.math.max

/** 一次翻页的输入：两张"纸页位图"（视口大小、不透明烘焙）+ 两页各自的 live 媒体层。 */
class TurnSpec(
    val oldPage: Bitmap,
    val newPage: Bitmap,
    val forward: Boolean,
    val oldLive: List<LiveMediaSpec>,
    val newLive: List<LiveMediaSpec>,
    val durationMs: Long = 460L,
    val paperColor: Int = 0xFFF7F4EC.toInt()
)

/**
 * 魔法报纸渲染器（OpenGL ES 2.0，仅用系统 GLES20/GLES11Ext/GLUtils）。
 *
 * 每帧绘制顺序（带深度测试，全部在一个 EGL 上下文里完成，无 SurfaceTexture 迁移）：
 *   1. 桌面底色
 *   2. 底层静态页（z=-1，平面四边形；阴影由片元按 foldX 的右侧渐变实现）
 *   3. 底层 live 层（视频 OES/GIF RGBA，z=-0.5，flat quad；同样吃阴影）
 *   4. 顶层静态页「平面前 + 圆筒前」（同一卷页 mesh 的 region 0/1）
 *   5. 顶层 live 层（同一卷页 mesh 的局部网格，只取 x ≤ foldX+πR 的正面区）
 *   6. 顶层静态页「圆筒背 + 翻折背」（region 2/3，纸背材质：纸色+7.5% 透墨）
 * REST 模式：只清成透明并画 restLive 平面 quad（透明 GLSurfaceView 盖在编辑器上方）。
 *
 * 线程模型：public 方法只在 GL 线程调用（MagicPaperView 通过 queueEvent 代理）。
 */
class PageTurnRenderer(private val cb: Callback) : GLSurfaceView.Renderer {

    interface Callback {
        fun requestRender()
        fun onTurnFinished()          // GL 线程回调；实现方负责 post 到主线程
        fun onTurnCancelled()         // 跟手松手弹回、回到 REST（GL 线程回调）
        fun postToMain(r: Runnable)
        fun onError(msg: String)
    }

    private companion object {
        const val MODE_IDLE = 0
        const val MODE_TURN = 1
        const val MODE_HOLD = 2
        const val MODE_REST = 3

        const val A_POS = 0
        const val A_SHADE = 1
        const val A_UV = 2
        const val A_PAGE = 3
        const val STRIDE_BYTES = PageMesh.STRIDE * 4

        const val VERTEX_SHADER = """
            uniform mat4 uMvp;
            attribute vec3 aPos;
            attribute float aShade;
            attribute vec2 aUv;
            attribute vec2 aPage;
            varying vec2 vUv;
            varying vec2 vPage;
            varying float vShade;
            void main() {
                vUv = aUv;
                vPage = aPage;
                vShade = aShade;
                gl_Position = uMvp * vec4(aPos, 1.0);
                // buildMvp 为了让页面 y 轴向下，使用了 up=(0,-1,0) 的相机，
                // lookAt 会同时把 x 轴镜像；这里只把 NDC x 翻回来，保证整页/视频/卷页位置不镜像。
                gl_Position.x = -gl_Position.x;
            }
        """

        const val PAGE_FRAGMENT = """
            #ifdef GL_FRAGMENT_PRECISION_HIGH
            precision highp float;
            #else
            precision mediump float;
            #endif
            varying vec2 vUv;
            varying vec2 vPage;
            varying float vShade;
            uniform sampler2D uTex;
            uniform sampler2D uGrain;
            uniform vec3 uPaper;
            uniform float uFace;       // +1 正面, -1 纸背
            uniform float uGhost;      // 纸背透墨比例
            uniform float uGrainScale;
            uniform vec4 uShadow;      // x=foldX, y=半宽, z=强度, w=模式(0 无, 1 底层右侧, 2 顶层平面左侧)
            void main() {
                vec4 c = texture2D(uTex, vUv);
                vec3 col = c.rgb;
                if (uFace < 0.0) col = mix(uPaper, col, uGhost);
                col *= vShade;
                float g = texture2D(uGrain, vPage * uGrainScale).r;
                col *= 0.955 + 0.08 * g;
                if (uShadow.z > 0.001) {
                    float k = (uShadow.w > 1.5)
                        ? clamp(1.0 - (uShadow.x - vPage.x) / uShadow.y, 0.0, 1.0)
                        : clamp(1.0 - (vPage.x - uShadow.x) / uShadow.y, 0.0, 1.0);
                    col *= 1.0 - uShadow.z * k * k;
                }
                gl_FragColor = vec4(col, c.a);
            }
        """

        const val EXT_FRAGMENT = """
            #extension GL_OES_EGL_image_external : require
            #ifdef GL_FRAGMENT_PRECISION_HIGH
            precision highp float;
            #else
            precision mediump float;
            #endif
            varying vec2 vUv;
            varying vec2 vPage;
            varying float vShade;
            uniform samplerExternalOES uTex;
            uniform sampler2D uGrain;
            uniform mat4 uTexMatrix;   // SurfaceTexture.getTransformMatrix
            uniform vec4 uCrop;        // 元素矩形中心裁剪后的显示 UV 窗口
            uniform float uRotation;   // 0/90/180/270 视频旋转
            uniform float uShape;      // 0=rect 1=round 2=ellipse
            uniform vec2 uRound;       // 圆角占宽/高比例
            uniform float uGrainScale;
            uniform vec4 uShadow;
            void main() {
                if (uShape > 0.5) {
                    if (uShape > 1.5) {
                        vec2 p2 = (vUv - 0.5) * 2.0;
                        if (dot(p2, p2) > 1.0) discard;
                    } else {
                        vec2 q2 = abs(vUv - 0.5) - (vec2(0.5) - uRound);
                        if (length(max(q2, vec2(0.0))) + min(max(q2.x, q2.y), 0.0) > 0.001) discard;
                    }
                }
                // 先在显示空间裁切，再映射到原始帧方向（90/270 时 uCrop 两根轴才不会套错）
                vec2 cuv = uCrop.xy + vUv * (uCrop.zw - uCrop.xy);
                vec2 ruv = cuv;
                if (uRotation > 45.0 && uRotation < 135.0) ruv = vec2(cuv.y, 1.0 - cuv.x);
                else if (uRotation > 135.0 && uRotation < 225.0) ruv = vec2(1.0 - cuv.x, 1.0 - cuv.y);
                else if (uRotation > 225.0 && uRotation < 315.0) ruv = vec2(1.0 - cuv.y, cuv.x);
                vec2 suv = (uTexMatrix * vec4(ruv, 0.0, 1.0)).xy;
                vec3 col = texture2D(uTex, suv).rgb * vShade;
                float g = texture2D(uGrain, vPage * uGrainScale).r;
                col *= 0.955 + 0.08 * g;
                if (uShadow.z > 0.001) {
                    float k = (uShadow.w > 1.5)
                        ? clamp(1.0 - (uShadow.x - vPage.x) / uShadow.y, 0.0, 1.0)
                        : clamp(1.0 - (vPage.x - uShadow.x) / uShadow.y, 0.0, 1.0);
                    col *= 1.0 - uShadow.z * k * k;
                }
                gl_FragColor = vec4(col, 1.0);
            }
        """
    }

    private class PageProgram {
        val id: Int = GlUtil.program(VERTEX_SHADER, PAGE_FRAGMENT)
        val uMvp = GLES20.glGetUniformLocation(id, "uMvp")
        val uTex = GLES20.glGetUniformLocation(id, "uTex")
        val uGrain = GLES20.glGetUniformLocation(id, "uGrain")
        val uPaper = GLES20.glGetUniformLocation(id, "uPaper")
        val uFace = GLES20.glGetUniformLocation(id, "uFace")
        val uGhost = GLES20.glGetUniformLocation(id, "uGhost")
        val uGrainScale = GLES20.glGetUniformLocation(id, "uGrainScale")
        val uShadow = GLES20.glGetUniformLocation(id, "uShadow")
    }

    private class ExtProgram {
        val id: Int = GlUtil.program(VERTEX_SHADER, EXT_FRAGMENT)
        val uMvp = GLES20.glGetUniformLocation(id, "uMvp")
        val uTex = GLES20.glGetUniformLocation(id, "uTex")
        val uGrain = GLES20.glGetUniformLocation(id, "uGrain")
        val uTexMatrix = GLES20.glGetUniformLocation(id, "uTexMatrix")
        val uCrop = GLES20.glGetUniformLocation(id, "uCrop")
        val uRotation = GLES20.glGetUniformLocation(id, "uRotation")
        val uShape = GLES20.glGetUniformLocation(id, "uShape")
        val uRound = GLES20.glGetUniformLocation(id, "uRound")
        val uGrainScale = GLES20.glGetUniformLocation(id, "uGrainScale")
        val uShadow = GLES20.glGetUniformLocation(id, "uShadow")
    }

    private class GlSink(private val sink: VertexSink) {
        private var buf: FloatBuffer = alloc(max(64, sink.data.size))

        fun copy(): FloatBuffer {
            if (buf.capacity() < sink.floats) buf = alloc(max(sink.floats, sink.data.size * 2))
            buf.clear()
            buf.put(sink.data, 0, sink.floats)
            buf.position(0)
            return buf
        }

        private fun alloc(n: Int): FloatBuffer =
            ByteBuffer.allocateDirect(n * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
    }

    // 尺寸 / 曲面
    private var viewW = 0
    private var viewH = 0
    private var curl = PageCurl(1f, 1f)

    // GL 资源
    private var pageProg: PageProgram? = null
    private var extProg: ExtProgram? = null
    private var grainTex = 0
    private var texOld = 0
    private var texNew = 0
    private var maxTexSize = 4096

    // 状态
    private var mode = MODE_REST
    private var spec: TurnSpec? = null
    private var progress = 0f
    private var animating = false
    private var animFrom = 0f
    private var animTo = 0f
    private var animStartNs = 0L
    private var animDurNs = 1L
    private var completeOnAnimEnd = false
    private var finishedNotified = false
    private var cancelNotified = false
    private var forceFinish = false

    private var paperR = 0.97f
    private var paperG = 0.955f
    private var paperB = 0.925f

    private var topLive: List<LiveMediaSpec> = emptyList()
    private var underLive: List<LiveMediaSpec> = emptyList()
    private var restLive: List<LiveMediaSpec> = emptyList()
    private var restPaused = false

    private val videos = HashMap<String, VideoSlot>()
    private val gifs = HashMap<String, GifSlot>()

    // 网格 & 缓冲（复用，不每帧分配）
    private val sheet = SheetMesh()
    private val layerSink = VertexSink(256)
    private val quadSink = VertexSink(16)
    private val sheetSinks = Array(4) { GlSink(sheet.regions[it]) }
    private val layerGlSink = GlSink(layerSink)
    private val quadGlSink = GlSink(quadSink)

    private val mvp = FloatArray(16)
    private val proj = FloatArray(16)
    private val viewM = FloatArray(16)

    // ─────────────────────────── GLSurfaceView.Renderer ───────────────────────────

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        pageProg = PageProgram()
        extProg = ExtProgram()
        grainTex = createGrainTexture()
        val arr = IntArray(1)
        GLES20.glGetIntegerv(GLES20.GL_MAX_TEXTURE_SIZE, arr, 0)
        maxTexSize = if (arr[0] > 0) arr[0] else 4096
        GLES20.glDisable(GLES20.GL_CULL_FACE)
        GLES20.glDisable(GLES20.GL_DITHER)
        GLES20.glDepthRangef(0f, 1f)
        for (i in 0..3) GLES20.glEnableVertexAttribArray(i)
        // EGL 上下文重建（很少见）：旧槽位的 GL 对象已失效 → 释放并重建
        val oldVideos = videos.values.toList()
        videos.clear()
        for (v in oldVideos) cb.postToMain { LiveMedia.releaseVideoOnMain(v) }
        val oldGifs = gifs.values.toList()
        gifs.clear()
        for (g in oldGifs) cb.postToMain { LiveMedia.releaseGifOnMain(g) }
        texOld = 0
        texNew = 0
        if (mode == MODE_TURN || mode == MODE_HOLD) {
            mode = MODE_REST
            forceFinish = true
        }
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewW = width
        viewH = height
        curl = PageCurl(width.toFloat(), height.toFloat())
        buildMvp(width, height)
        GLES20.glViewport(0, 0, width, height)
    }

    override fun onDrawFrame(gl: GL10?) {
        if (viewW <= 0 || viewH <= 0) return
        if (forceFinish) {
            forceFinish = false
            if (!finishedNotified) {
                finishedNotified = true
                cb.onTurnFinished()
            }
        }
        stepAnim()
        when (mode) {
            MODE_TURN, MODE_HOLD -> drawTurn()
            MODE_REST -> drawRest()
            else -> {
                GLES20.glViewport(0, 0, viewW, viewH)
                GLES20.glClearColor(0f, 0f, 0f, 0f)
                GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
            }
        }
    }

    // ─────────────────────────── GL 线程 API ───────────────────────────

    /** 开始翻页：上传两张页纹理，按 forward 决定顶层/底层与进度方向（下一页 0→1；上一页 1→0）。 */
    fun startTurn(spec: TurnSpec) {
        if (viewW <= 0 || viewH <= 0) {
            cb.onError("startTurn before surface ready")
            return
        }
        this.spec = spec
        texOld = uploadPageTexture(texOld, spec.oldPage)
        texNew = uploadPageTexture(texNew, spec.newPage)
        val pc = spec.paperColor
        paperR = Color.red(pc) / 255f
        paperG = Color.green(pc) / 255f
        paperB = Color.blue(pc) / 255f
        if (spec.forward) {
            topLive = spec.oldLive
            underLive = spec.newLive
            progress = 0f
            animTo = 1f
        } else {
            topLive = spec.newLive
            underLive = spec.oldLive
            progress = 1f
            animTo = 0f
        }
        animFrom = progress
        animating = true
        animStartNs = System.nanoTime()
        animDurNs = spec.durationMs.coerceAtLeast(60L) * 1_000_000L
        completeOnAnimEnd = true
        finishedNotified = false
        cancelNotified = false
        mode = MODE_TURN
        cb.requestRender()
        // 位图已上传到 GL，可回收（所有权归本视图）
        cb.postToMain {
            try { if (!spec.oldPage.isRecycled) spec.oldPage.recycle() } catch (_: Throwable) {}
            try { if (!spec.newPage.isRecycled) spec.newPage.recycle() } catch (_: Throwable) {}
        }
    }

    /** 跟手：直接设进度（0=顶层纸完全盖住，1=顶层纸翻走）。 */
    fun dragTo(t: Float) {
        animating = false
        progress = t.coerceIn(0f, 1f)
        if (mode == MODE_REST) mode = MODE_TURN
        cb.requestRender()
    }

    /** 松手：complete=true 收尾到终态（触发 onTurnFinished），false 弹回原位。 */
    fun releaseDrag(complete: Boolean) {
        val sp = spec ?: return
        val target = when {
            complete && sp.forward -> 1f
            complete && !sp.forward -> 0f
            !complete && sp.forward -> 0f
            else -> 1f
        }
        val remain = kotlin.math.abs(target - progress)
        val dur = (90f + 300f * remain).toLong()
        animateTo(target, dur, complete)
    }

    fun animateTo(target: Float, durationMs: Long, completesTurn: Boolean) {
        animFrom = progress
        animTo = target.coerceIn(0f, 1f)
        animStartNs = System.nanoTime()
        animDurNs = durationMs.coerceAtLeast(30L) * 1_000_000L
        animating = true
        completeOnAnimEnd = completesTurn
        if (completesTurn) {
            finishedNotified = false
        } else {
            cancelNotified = false
        }
        cb.requestRender()
    }

    /** rest 模式（透明覆盖层）要画的 live 列表；翻页间隙也可更新。 */
    fun setRestSpecs(list: List<LiveMediaSpec>) {
        restLive = list
        if (mode == MODE_REST) {
            pruneSlots(list.map { it.key }.toSet())
            cb.requestRender()
        }
    }

    fun setRestPaused(paused: Boolean) {
        restPaused = paused
        val list = videos.values.toList()
        if (list.isNotEmpty()) {
            cb.postToMain {
                for (v in list) LiveMedia.setVideoPausedOnMain(v, paused)
            }
        }
        if (!paused) cb.requestRender()
    }

    /** 主线程已把编辑器切到目标页后调用：退出 HOLD、清页纹理、回到透明 rest 模式。 */
    fun enterRest() {
        mode = MODE_REST
        spec = null
        animating = false
        topLive = emptyList()
        underLive = emptyList()
        pruneSlots(restLive.map { it.key }.toSet())
        cb.requestRender()
    }

    fun shutdown() {
        animating = false
        pruneSlots(emptySet())
        if (texOld != 0) GLES20.glDeleteTextures(1, intArrayOf(texOld), 0)
        if (texNew != 0) GLES20.glDeleteTextures(1, intArrayOf(texNew), 0)
        texOld = 0
        texNew = 0
        if (grainTex != 0) GLES20.glDeleteTextures(1, intArrayOf(grainTex), 0)
        grainTex = 0
    }

    // ─────────────────────────── 动画 ───────────────────────────

    private fun stepAnim() {
        if (!animating) return
        val u = ((System.nanoTime() - animStartNs).toDouble() / animDurNs.toDouble()).toFloat().coerceIn(0f, 1f)
        val e = 1f - (1f - u) * (1f - u)               // easeOutQuad：起手快、收尾稳
        progress = animFrom + (animTo - animFrom) * e
        if (u >= 1f) {
            animating = false
            progress = animTo
            if (completeOnAnimEnd) {
                if (!finishedNotified) {
                    finishedNotified = true
                    mode = MODE_HOLD
                    cb.onTurnFinished()
                }
            } else {
                // 取消（跟手松手弹回）：顶层纸已回到"盖住"或"翻走"的静止态，直接回透明 REST
                mode = MODE_REST
                spec = null
                topLive = emptyList()
                underLive = emptyList()
                pruneSlots(restLive.map { it.key }.toSet())
                if (!cancelNotified) {
                    cancelNotified = true
                    cb.onTurnCancelled()
                }
            }
        }
        cb.requestRender()
    }

    // ─────────────────────────── 绘制：翻页 ───────────────────────────

    private fun drawTurn() {
        val sp = spec ?: return
        val page = pageProg ?: return
        val ext = extProg ?: return
        val topTex = if (sp.forward) texOld else texNew
        val underTex = if (sp.forward) texNew else texOld

        val foldX = curl.foldX(progress)
        val lift = PageCurl.lift(progress)
        val r = curl.radius
        val w = viewW.toFloat()
        val h = viewH.toFloat()

        GLES20.glViewport(0, 0, viewW, viewH)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glDepthFunc(GLES20.GL_LEQUAL)
        GLES20.glDepthMask(true)
        GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glClearColor(0.12f, 0.11f, 0.10f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)

        // 1) 底层静态页（z=-1）
        PageMeshBuilder.buildFlatQuad(0f, 0f, w, h, -1f, 0f, 0f, 1f, 1f, quadSink)
        drawPageMesh(
            page, quadGlSink, quadSink.vertexCount, underTex, face = 1f, ghost = 0f,
            foldX = foldX, shadowW = 3.4f * r, shadowStrength = 0.42f * lift, shadowMode = 1f
        )
        // 2) 底层 live 层（z=-0.5）
        for (m in underLive) drawLiveFlat(ext, page, m, -0.5f, foldX, r, 0.42f * lift)

        // 3) 顶层静态页：平面前 + 圆筒前
        PageMeshBuilder.buildSheet(curl, foldX, progress, sheet)
        drawPageMesh(
            page, sheetSinks[0], sheet.regions[0].vertexCount, topTex, face = 1f, ghost = 0f,
            foldX = foldX, shadowW = 2.6f * r, shadowStrength = 0.26f * lift, shadowMode = 2f
        )
        drawPageMesh(
            page, sheetSinks[1], sheet.regions[1].vertexCount, topTex, face = 1f, ghost = 0f,
            foldX = 0f, shadowW = 1f, shadowStrength = 0f, shadowMode = 0f
        )
        // 4) 顶层 live 层（同一曲面，只取正面区）
        for (m in topLive) drawLiveTop(ext, page, m, foldX, progress)
        // 5) 顶层静态页：圆筒背 + 翻折背（纸背材质）
        drawPageMesh(
            page, sheetSinks[2], sheet.regions[2].vertexCount, topTex, face = -1f, ghost = 0.075f,
            foldX = 0f, shadowW = 1f, shadowStrength = 0f, shadowMode = 0f
        )
        drawPageMesh(
            page, sheetSinks[3], sheet.regions[3].vertexCount, topTex, face = -1f, ghost = 0.075f,
            foldX = 0f, shadowW = 1f, shadowStrength = 0f, shadowMode = 0f
        )
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
    }

    /** 底层（平面）live 层：几何 = clip 矩形，uv = 元素矩形归一后裁到 clip。 */
    private fun drawLiveFlat(
        ext: ExtProgram, page: PageProgram, m: LiveMediaSpec,
        z: Float, foldX: Float, r: Float, shadowStrength: Float
    ) {
        val elW = (m.elR - m.elL).coerceAtLeast(1f)
        val elH = (m.elB - m.elT).coerceAtLeast(1f)
        val u0 = (m.clL - m.elL) / elW
        val u1 = (m.clR - m.elL) / elW
        val v0 = (m.clT - m.elT) / elH
        val v1 = (m.clB - m.elT) / elH
        PageMeshBuilder.buildFlatQuad(m.clL, m.clT, m.clR, m.clB, z, u0, v0, u1, v1, quadSink)
        if (m.kind == LIVE_KIND_VIDEO) {
            val slot = ensureVideo(m) ?: return
            LiveMedia.updateVideoOnGl(slot)
            if (!slot.hasFrame) return
            drawExtMesh(ext, quadGlSink, quadSink.vertexCount, slot, m, foldX, 3.4f * r, shadowStrength, 1f)
        } else {
            val slot = ensureGif(m) ?: return
            if (!LiveMedia.uploadGifOnGl(slot)) return
            GLES20.glEnable(GLES20.GL_BLEND)
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
            drawPageMesh(
                page, quadGlSink, quadSink.vertexCount, slot.texId, face = 1f, ghost = 0f,
                foldX = foldX, shadowW = 3.4f * r, shadowStrength = shadowStrength, shadowMode = 1f
            )
            GLES20.glDisable(GLES20.GL_BLEND)
        }
    }

    /** 顶层 live 层：与静态纸共用同一 PageCurl 变形（网格只覆盖正面区 x ≤ foldX+πR）。 */
    private fun drawLiveTop(ext: ExtProgram, page: PageProgram, m: LiveMediaSpec, foldX: Float, progress: Float) {
        if (m.kind == LIVE_KIND_VIDEO) {
            val slot = ensureVideo(m) ?: return
            LiveMedia.updateVideoOnGl(slot)
            if (!slot.hasFrame) return
            val count = PageMeshBuilder.buildFrontLayer(
                curl, foldX, progress,
                m.clL, m.clT, m.clR, m.clB, m.elL, m.elT, m.elR, m.elB, layerSink
            )
            if (count <= 0) return
            drawExtMesh(ext, layerGlSink, count, slot, m, 0f, 1f, 0f, 0f)
        } else {
            val slot = ensureGif(m) ?: return
            if (!LiveMedia.uploadGifOnGl(slot)) return
            val count = PageMeshBuilder.buildFrontLayer(
                curl, foldX, progress,
                m.clL, m.clT, m.clR, m.clB, m.elL, m.elT, m.elR, m.elB, layerSink
            )
            if (count <= 0) return
            GLES20.glEnable(GLES20.GL_BLEND)
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
            drawPageMesh(
                page, layerGlSink, count, slot.texId, face = 1f, ghost = 0f,
                foldX = 0f, shadowW = 1f, shadowStrength = 0f, shadowMode = 0f
            )
            GLES20.glDisable(GLES20.GL_BLEND)
        }
    }

    // ─────────────────────────── 绘制：rest 透明层 ───────────────────────────

    private fun drawRest() {
        GLES20.glViewport(0, 0, viewW, viewH)
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glClearColor(0f, 0f, 0f, 0f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        if (restLive.isEmpty()) return
        val page = pageProg ?: return
        val ext = extProg ?: return
        for (m in restLive) {
            val elW = (m.elR - m.elL).coerceAtLeast(1f)
            val elH = (m.elB - m.elT).coerceAtLeast(1f)
            val u0 = (m.clL - m.elL) / elW
            val u1 = (m.clR - m.elL) / elW
            val v0 = (m.clT - m.elT) / elH
            val v1 = (m.clB - m.elT) / elH
            PageMeshBuilder.buildFlatQuad(m.clL, m.clT, m.clR, m.clB, 0f, u0, v0, u1, v1, quadSink)
            if (m.kind == LIVE_KIND_VIDEO) {
                val slot = ensureVideo(m) ?: continue
                LiveMedia.updateVideoOnGl(slot)
                if (!slot.hasFrame) continue
                drawExtMesh(ext, quadGlSink, quadSink.vertexCount, slot, m, 0f, 1f, 0f, 0f)
            } else {
                val slot = ensureGif(m) ?: continue
                if (!LiveMedia.uploadGifOnGl(slot)) continue
                GLES20.glEnable(GLES20.GL_BLEND)
                GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
                drawPageMesh(
                    page, quadGlSink, quadSink.vertexCount, slot.texId, face = 1f, ghost = 0f,
                    foldX = 0f, shadowW = 1f, shadowStrength = 0f, shadowMode = 0f
                )
                GLES20.glDisable(GLES20.GL_BLEND)
            }
        }
    }

    // ─────────────────────────── 网格→GL ───────────────────────────

    private fun drawPageMesh(
        prog: PageProgram, gs: GlSink, count: Int, tex: Int, face: Float, ghost: Float,
        foldX: Float, shadowW: Float, shadowStrength: Float, shadowMode: Float
    ) {
        if (count <= 0) return
        GLES20.glUseProgram(prog.id)
        GLES20.glUniformMatrix4fv(prog.uMvp, 1, false, mvp, 0)
        GLES20.glUniform3f(prog.uPaper, paperR, paperG, paperB)
        GLES20.glUniform1f(prog.uFace, face)
        GLES20.glUniform1f(prog.uGhost, ghost)
        GLES20.glUniform1f(prog.uGrainScale, 1f / 220f)
        GLES20.glUniform4f(prog.uShadow, foldX, shadowW, shadowStrength, shadowMode)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
        GLES20.glUniform1i(prog.uTex, 0)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, grainTex)
        GLES20.glUniform1i(prog.uGrain, 1)
        bindAttribs(gs.copy())
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, count)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
    }

    private fun drawExtMesh(
        prog: ExtProgram, gs: GlSink, count: Int, slot: VideoSlot, m: LiveMediaSpec,
        foldX: Float, shadowW: Float, shadowStrength: Float, shadowMode: Float
    ) {
        if (count <= 0) return
        GLES20.glUseProgram(prog.id)
        GLES20.glUniformMatrix4fv(prog.uMvp, 1, false, mvp, 0)
        GLES20.glUniformMatrix4fv(prog.uTexMatrix, 1, false, slot.texMatrix, 0)
        val c = m.crop()
        GLES20.glUniform4f(prog.uCrop, c[0], c[1], c[2], c[3])
        // MediaCodec 解出的是编码原始帧（不含容器 rotation），这里统一按 metadata + 用户偏移旋转
        var deg = ((m.rotation % 360) + 360) % 360
        GLES20.glUniform1f(prog.uRotation, deg.toFloat())
        GLES20.glUniform1f(prog.uShape, m.shape.toFloat())
        val ew = (m.elR - m.elL).coerceAtLeast(1f)
        val eh = (m.elB - m.elT).coerceAtLeast(1f)
        GLES20.glUniform2f(prog.uRound, (m.cornerPx / ew).coerceIn(0f, 0.5f), (m.cornerPx / eh).coerceIn(0f, 0.5f))
        GLES20.glUniform1f(prog.uGrainScale, 1f / 220f)
        GLES20.glUniform4f(prog.uShadow, foldX, shadowW, shadowStrength, shadowMode)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, slot.texId)
        GLES20.glUniform1i(prog.uTex, 0)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, grainTex)
        GLES20.glUniform1i(prog.uGrain, 1)
        bindAttribs(gs.copy())
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, count)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
    }

    private fun bindAttribs(b: FloatBuffer) {
        b.position(PageMesh.OFF_POS)
        GLES20.glVertexAttribPointer(A_POS, 3, GLES20.GL_FLOAT, false, STRIDE_BYTES, b)
        b.position(PageMesh.OFF_SHADE)
        GLES20.glVertexAttribPointer(A_SHADE, 1, GLES20.GL_FLOAT, false, STRIDE_BYTES, b)
        b.position(PageMesh.OFF_UV)
        GLES20.glVertexAttribPointer(A_UV, 2, GLES20.GL_FLOAT, false, STRIDE_BYTES, b)
        b.position(PageMesh.OFF_PAGE)
        GLES20.glVertexAttribPointer(A_PAGE, 2, GLES20.GL_FLOAT, false, STRIDE_BYTES, b)
    }

    // ─────────────────────────── 纹理 / 槽位 ───────────────────────────

    private fun uploadPageTexture(tex: Int, bitmap: Bitmap): Int {
        var t = tex
        if (t == 0) {
            val ids = IntArray(1)
            GLES20.glGenTextures(1, ids, 0)
            t = ids[0]
        }
        var b = bitmap
        if (b.width > maxTexSize || b.height > maxTexSize) {
            val sc = maxTexSize.toFloat() / max(b.width, b.height)
            b = Bitmap.createScaledBitmap(
                bitmap, (bitmap.width * sc).toInt().coerceAtLeast(1),
                (bitmap.height * sc).toInt().coerceAtLeast(1), true
            )
        }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, t)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, b, 0)
        if (b !== bitmap) b.recycle()
        return t
    }

    private fun ensureVideo(m: LiveMediaSpec): VideoSlot? {
        var slot = videos[m.key]
        if (slot == null) {
            slot = VideoSlot(m.key, m.path, m.mediaW, m.mediaH, m.loop, m.volume, m.bufferW, m.bufferH)
            videos[m.key] = slot
            LiveMedia.createVideoOnGl(slot) { cb.requestRender() }
            cb.postToMain {
                LiveMedia.startVideoOnMain(slot)
                if (restPaused) cb.postToMain { LiveMedia.setVideoPausedOnMain(slot, true) }
            }
        }
        return if (slot.failed) null else slot
    }

    private fun ensureGif(m: LiveMediaSpec): GifSlot? {
        var slot = gifs[m.key]
        if (slot == null) {
            slot = GifSlot(m.key, m.path, m.mediaW, m.mediaH)
            gifs[m.key] = slot
            LiveMedia.createGifOnGl(slot)
            cb.postToMain { LiveMedia.loadGifOnMain(slot) { cb.requestRender() } }
        }
        return slot
    }

    private fun pruneSlots(keepKeys: Set<String>) {
        val vi = videos.entries.iterator()
        while (vi.hasNext()) {
            val e = vi.next()
            if (e.key !in keepKeys) {
                vi.remove()
                val slot = e.value
                LiveMedia.releaseVideoOnGl(slot)
                cb.postToMain { LiveMedia.releaseVideoOnMain(slot) }
            }
        }
        val gi = gifs.entries.iterator()
        while (gi.hasNext()) {
            val e = gi.next()
            if (e.key !in keepKeys) {
                gi.remove()
                val slot = e.value
                LiveMedia.releaseGifOnGl(slot)
                cb.postToMain { LiveMedia.releaseGifOnMain(slot) }
            }
        }
    }

    private fun createGrainTexture(): Int {
        val n = 128
        val rnd = java.util.Random(20261227L)
        val a = FloatArray(n * n) { 0.5f + 0.5f * rnd.nextFloat() }
        val b = FloatArray(n * n)
        for (y in 0 until n) for (x in 0 until n) {
            val l = a[y * n + (x + n - 1) % n]
            val c = a[y * n + x]
            val r = a[y * n + (x + 1) % n]
            b[y * n + x] = (l + 2f * c + r) * 0.25f
        }
        for (y in 0 until n) for (x in 0 until n) {
            val t = b[((y + n - 1) % n) * n + x]
            val c = b[y * n + x]
            val bt = b[((y + 1) % n) * n + x]
            a[y * n + x] = (t + 2f * c + bt) * 0.25f
        }
        val px = IntArray(n * n) { i ->
            val v = (a[i].coerceIn(0f, 1f) * 255f).toInt()
            (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        }
        val bmp = Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888)
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ids[0])
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_REPEAT)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_REPEAT)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
        bmp.recycle()
        return ids[0]
    }

    private fun buildMvp(w: Int, h: Int) {
        val d = h * 1.45f
        val fov = Math.toDegrees(2.0 * atan((h / 2.0) / d)).toFloat()
        Matrix.setLookAtM(viewM, 0, w / 2f, h / 2f, d, w / 2f, h / 2f, 0f, 0f, -1f, 0f)
        Matrix.perspectiveM(proj, 0, fov, w.toFloat() / h.toFloat(), d * 0.25f, d * 3f)
        Matrix.multiplyMM(mvp, 0, proj, 0, viewM, 0)
    }
}

/** GL 小工具：编译/链接 + 错误检查。 */
object GlUtil {
    fun program(vs: String, fs: String): Int {
        val v = compile(GLES20.GL_VERTEX_SHADER, vs)
        val f = compile(GLES20.GL_FRAGMENT_SHADER, fs)
        val p = GLES20.glCreateProgram()
        GLES20.glAttachShader(p, v)
        GLES20.glAttachShader(p, f)
        GLES20.glBindAttribLocation(p, 0, "aPos")
        GLES20.glBindAttribLocation(p, 1, "aShade")
        GLES20.glBindAttribLocation(p, 2, "aUv")
        GLES20.glBindAttribLocation(p, 3, "aPage")
        GLES20.glLinkProgram(p)
        val ok = IntArray(1)
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0)
        if (ok[0] == 0) {
            val log = GLES20.glGetProgramInfoLog(p)
            GLES20.glDeleteProgram(p)
            throw RuntimeException("program link failed: $log")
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
        if (ok[0] == 0) {
            val log = GLES20.glGetShaderInfoLog(s)
            GLES20.glDeleteShader(s)
            throw RuntimeException("shader compile failed: $log")
        }
        return s
    }
}

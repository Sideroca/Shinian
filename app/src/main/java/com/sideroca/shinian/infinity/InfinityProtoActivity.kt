package com.sideroca.shinian.infinity

import android.graphics.Color
import android.opengl.GLSurfaceView
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.Surface
import android.view.SurfaceHolder
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.sideroca.shinian.Repo
import com.sideroca.shinian.Settings
import com.sideroca.shinian.ui.TextTextureService

/**
 * P2 隔离原型：不碰 MainActivity。
 * - 142 槽假数据 → archive-cassette 按材质分批 Instanced（GLES3 / GLSurfaceView）
 * - 假数据 = /workspace/∞盒子阵列/infinity_slots.json
 * - 测 FPS、LOD 切换、自转、触摸（单指转视角 / 双指缩放）
 */
class InfinityProtoActivity : AppCompatActivity() {

    private lateinit var glView: GLSurfaceView
    private lateinit var renderer: InfinityRenderer
    private lateinit var hud: TextView

    private lateinit var textService: TextTextureService
    private lateinit var contentProvider: NoteInfinityContentProvider

    private lateinit var scaleDetector: ScaleGestureDetector
    private var lastX = 0f
    private var lastY = 0f

    private val handler = Handler(Looper.getMainLooper())
    private val poll = object : Runnable {
        override fun run() {
            if (isFinishing || isDestroyed) return
            val lod = if (renderer.lod == InfinityRenderer.LOD_FULL) "FULL 17 批" else "LOW 6 批"
            val tris = renderer.activeTris
            val triText = if (tris >= 1_000_000) String.format("%.1fM", tris / 1_000_000f) else String.format("%dk", tris / 1000)
            hud.text = String.format(
                "FPS %.1f · %.2f ms/帧 · %s · %d 批 · %s 面\n槽 %d · %dx%d · 拖动转视角 / 双指缩放",
                renderer.fps, renderer.frameMs, lod, renderer.partCount, triText,
                renderer.slots.size, glView.width, glView.height
            ) + String.format(
                "\n页 %d · 当前页笔记 %d · 槽0「%s」",
                Settings.currentPage(), contentProvider.noteCount,
                contentProvider.textFor(contentProvider.contentKeyFor(0))?.lineSequence()?.firstOrNull()?.take(24) ?: "—"
            )
            handler.postDelayed(this, 500)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = FrameLayout(this)
        glView = GLSurfaceView(this)
        glView.setEGLContextClientVersion(3)
        glView.setEGLConfigChooser(8, 8, 8, 8, 24, 0)
        textService = TextTextureService()
        contentProvider = NoteInfinityContentProvider.fromRepoPage(Settings.currentPage())
        renderer = InfinityRenderer(this, contentProvider.toContentTextureProvider(textService))
        glView.setRenderer(renderer)
        glView.renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
        glView.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {
                try {
                    if (Build.VERSION.SDK_INT >= 30) {
                        holder.surface.setFrameRate(120f, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT)
                    }
                } catch (_: Throwable) {
                }
            }
            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}
            override fun surfaceDestroyed(holder: SurfaceHolder) {}
        })
        root.addView(glView, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        scaleDetector = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                renderer.zoom(detector.scaleFactor)
                return true
            }
        })
        var reanchor = true
        glView.setOnTouchListener { _, ev ->
            scaleDetector.onTouchEvent(ev)
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    lastX = ev.x; lastY = ev.y
                    reanchor = false
                }
                MotionEvent.ACTION_POINTER_DOWN -> reanchor = true
                MotionEvent.ACTION_MOVE -> {
                    if (ev.pointerCount == 1 && !scaleDetector.isInProgress) {
                        if (reanchor) {
                            // 多指结束后：下一次单指移动只重新锚定、不转动（以前用抬指的 ev.x 当锚点 → 松手跳角度）
                            lastX = ev.x; lastY = ev.y
                            reanchor = false
                        } else {
                            val dx = ev.x - lastX
                            val dy = ev.y - lastY
                            if (dx != 0f || dy != 0f) {
                                renderer.orbit(dx, dy)
                                lastX = ev.x; lastY = ev.y
                            }
                        }
                    } else {
                        reanchor = true
                    }
                }
                MotionEvent.ACTION_POINTER_UP -> reanchor = true
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> reanchor = true
            }
            true
        }

        val d = resources.displayMetrics.density
        hud = TextView(this).apply {
            setTextColor(Color.parseColor("#171713"))
            textSize = 12f
            setBackgroundColor(Color.argb(205, 246, 243, 235))
            setPadding((10 * d).toInt(), (7 * d).toInt(), (10 * d).toInt(), (7 * d).toInt())
            text = "加载中…"
        }
        val hudLp = FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.START)
        hudLp.setMargins((10 * d).toInt(), (10 * d).toInt(), (10 * d).toInt(), 0)
        root.addView(hud, hudLp)

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.argb(205, 246, 243, 235))
        }
        val btnLod = Button(this).apply {
            text = "LOD: LOW 6批"
            setOnClickListener {
                val l = renderer.toggleLod()
                text = if (l == InfinityRenderer.LOD_FULL) "LOD: FULL 17批" else "LOD: LOW 6批"
            }
        }
        val btnSpin = Button(this).apply {
            text = "自转: 开"
            setOnClickListener {
                val on = renderer.toggleSpin()
                text = if (on) "自转: 开" else "自转: 关"
            }
        }
        val btnReset = Button(this).apply {
            text = "复位视角"
            setOnClickListener { renderer.resetView() }
        }
        bar.addView(btnLod)
        bar.addView(btnSpin)
        bar.addView(btnReset)
        root.addView(bar, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))

        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        refreshContent()
        glView.onResume()
        handler.removeCallbacks(poll)
        handler.post(poll)
    }

    override fun onPause() {
        handler.removeCallbacks(poll)
        glView.onPause()
        super.onPause()
    }

    /** 当前页笔记快照刷新（只读 Repo；缺数据仍走占位）。 */
    private fun refreshContent() {
        val page = Settings.currentPage()
        contentProvider.updateNotes(Repo.homeNotes().filter { it.pageId == page })
    }

    override fun onDestroy() {
        glView.queueEvent { renderer.release() }
        textService.release()
        super.onDestroy()
    }
}

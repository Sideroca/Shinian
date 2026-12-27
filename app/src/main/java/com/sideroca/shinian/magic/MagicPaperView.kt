package com.sideroca.shinian.magic

import android.content.Context
import android.graphics.PixelFormat
import android.opengl.GLSurfaceView
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.util.Log
import javax.microedition.khronos.egl.EGL10
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.egl.EGLDisplay

/**
 * 魔法报纸视图：一块 GLSurfaceView，盖在页面区域上（zOrderOnTop + TRANSLUCENT）。
 *   - REST（透明）：只画当前页的 live 视频/GIF 小矩形；其余像素 alpha=0，露出下面的编辑器。
 *   - TURN：整屏不透明绘制卷页（桌面底色 + 目标页 + 卷起的当前页 + 两页 live 层）。
 *   - HOLD：动画到达终态后保持最终帧，等主线程把编辑器切到目标页 → enterRest()。
 *
 * 典型接线（FlowEditActivity.turnPage）：
 *   1. 提交输入法/隐藏光标；capturePageViewport(cur, scrollY) / (target, 0) + 烘焙纸底
 *   2. mediaRectsInViewport(...) → LiveMediaSpec 列表（oldLive/newLive）
 *   3. magic.beginTurn(TurnSpec(old, new, forward, oldLive, newLive))
 *   4. listener.onTurnFinished → editor.setVisiblePage(target); scrollTo(0,0); 显示编辑器;
 *      magic.setRestMedia(target 页的 live 列表); magic.enterRest()
 * 所有 GL 操作都 queueEvent 到 GL 线程；SurfaceTexture/MediaPlayer 在翻页前后不换上下文。
 */
class MagicPaperView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : GLSurfaceView(context, attrs) {

    interface Listener {
        /** GL 线程已画到终态帧（画面停在目标页）。主线程切页后调用 enterRest()。 */
        fun onTurnFinished()

        /** 跟手拖动取消、弹回完成（主线程回调）。默认空实现。 */
        fun onTurnCancelled() {}
    }

    var listener: Listener? = null
    private val main = Handler(Looper.getMainLooper())
    private val restLock = Any()
    private var restSpecs: List<LiveMediaSpec> = emptyList()
    private var restQueued = false

    private val renderer = PageTurnRenderer(object : PageTurnRenderer.Callback {
        override fun requestRender() {
            this@MagicPaperView.requestRender()
        }

        override fun onTurnFinished() {
            main.post { listener?.onTurnFinished() }
        }

        override fun onTurnCancelled() {
            main.post {
                renderMode = RENDERMODE_WHEN_DIRTY
                isClickable = false          // 恢复触摸穿透给下面的编辑器
                listener?.onTurnCancelled()
            }
        }

        override fun postToMain(r: Runnable) {
            main.post(r)
        }

        override fun onError(msg: String) {
            Log.w(TAG, msg)
        }
    })

    init {
        setEGLContextClientVersion(2)
        setEGLConfigChooser(PaperConfigChooser())
        setZOrderOnTop(true)
        holder.setFormat(PixelFormat.TRANSLUCENT)
        preserveEGLContextOnPause = true
        setRenderer(renderer)
        renderMode = RENDERMODE_WHEN_DIRTY
    }

    /** 自动翻页（460ms 卷页）。位图所有权交给本视图：上传 GL 后在主线程回收。 */
    fun beginTurn(spec: TurnSpec) {
        isClickable = true                   // 翻页期间吃掉 pageHost 上的触摸（滚动锁定）
        renderMode = RENDERMODE_CONTINUOUSLY
        queueEvent { renderer.startTurn(spec) }
        requestRender()
    }

    /** 跟手：按下并越过阈值后以当前手指位置进入（不自动播放）。 */
    fun beginInteractive(spec: TurnSpec, t: Float) {
        isClickable = true
        renderMode = RENDERMODE_CONTINUOUSLY
        queueEvent {
            renderer.startTurn(spec)
            renderer.dragTo(t)
        }
    }

    fun dragTo(t: Float) {
        queueEvent { renderer.dragTo(t) }
    }

    /** 松手：complete=true 翻到终态（触发 onTurnFinished），否则弹回。 */
    fun releaseDrag(complete: Boolean) {
        queueEvent { renderer.releaseDrag(complete) }
    }

    /** REST 透明层要显示的 live 列表（当前页可见视频/GIF）；滚动或切页后更新。 */
    fun setRestMedia(list: List<LiveMediaSpec>) {
        synchronized(restLock) {
            restSpecs = list
            if (restQueued) return
            restQueued = true
        }
        // 滚动会高频调用：合并 GL 事件队列，只保留最新一份规格，避免旧事件积压导致视频追赶文字
        queueEvent {
            while (true) {
                val snap = synchronized(restLock) { restSpecs }
                renderer.setRestSpecs(snap)
                synchronized(restLock) {
                    if (snap === restSpecs) {
                        restQueued = false
                        return@queueEvent
                    }
                }
            }
        }
    }

    /** 页内 REST 视频暂停/继续（不销毁 MediaPlayer，保持最后一帧）。 */
    fun setRestPaused(paused: Boolean) {
        queueEvent { renderer.setRestPaused(paused) }
    }

    /** 主线程把编辑器切到目标页之后调用：退出 HOLD → 透明 REST。 */
    fun enterRest() {
        isClickable = false                  // 恢复触摸穿透
        queueEvent { renderer.enterRest() }
        renderMode = RENDERMODE_WHEN_DIRTY
        requestRender()
    }

    fun shutdown() {
        queueEvent { renderer.shutdown() }
    }

    /** 8/8/8/8 + 24bit 深度优先，其次 16bit；保证 TRANSLUCENT 与深度测试都能用。 */
    private class PaperConfigChooser : EGLConfigChooser {
        override fun chooseConfig(egl: EGL10, display: EGLDisplay): EGLConfig {
            for (depth in intArrayOf(24, 16)) {
                val spec = intArrayOf(
                    EGL10.EGL_RENDERABLE_TYPE, 4, // EGL_OPENGL_ES2_BIT
                    // GLSurfaceView 建上下文时要用 1x1 pbuffer，所以 WINDOW|PBUFFER 都要
                    EGL10.EGL_SURFACE_TYPE, EGL10.EGL_WINDOW_BIT or EGL10.EGL_PBUFFER_BIT,
                    EGL10.EGL_RED_SIZE, 8,
                    EGL10.EGL_GREEN_SIZE, 8,
                    EGL10.EGL_BLUE_SIZE, 8,
                    EGL10.EGL_ALPHA_SIZE, 8,
                    EGL10.EGL_DEPTH_SIZE, depth,
                    EGL10.EGL_NONE
                )
                val configs = arrayOfNulls<EGLConfig>(1)
                val num = IntArray(1)
                if (egl.eglChooseConfig(display, spec, configs, 1, num) && num[0] > 0 && configs[0] != null) {
                    return configs[0]!!
                }
            }
            val spec = intArrayOf(
                EGL10.EGL_RENDERABLE_TYPE, 4,
                EGL10.EGL_SURFACE_TYPE, EGL10.EGL_WINDOW_BIT or EGL10.EGL_PBUFFER_BIT,
                EGL10.EGL_DEPTH_SIZE, 16,
                EGL10.EGL_NONE
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val num = IntArray(1)
            egl.eglChooseConfig(display, spec, configs, 1, num)
            return configs[0] ?: throw RuntimeException("no EGLConfig")
        }
    }

    override fun onTouchEvent(event: android.view.MotionEvent): Boolean {
        // REST 透明层不拦截触摸，让下面的编辑器正常选字/长按/点击；TURN 时才吃掉触摸锁滚动
        if (!isClickable) return false
        return super.onTouchEvent(event)
    }

    companion object {
        private const val TAG = "MagicPaperView"
    }
}

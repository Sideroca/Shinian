package com.sideroca.shinian

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONObject
import org.json.JSONTokener
import java.util.ArrayDeque
import java.util.Locale
import kotlin.math.min

/**
 * 离线 KaTeX 公式渲染器：隐藏 WebView 加载本地 assets/katex，
 * 渲染 LaTeX 后截成 2x 位图交给 [MathSpan]。不联网、不依赖任何在线服务。
 */
class MathRenderer(private val activity: Activity) {

    private data class Req(
        val latex: String,
        val display: Boolean,
        val color: Int,
        val fontSizePx: Float,
        val callback: (Bitmap?, String?) -> Unit
    )

    private var web: WebView? = null
    private var ready = false
    private var busy = false
    private val queue = ArrayDeque<Req>()
    private val main = Handler(Looper.getMainLooper())
    private val pending = ArrayList<Pair<Req, Runnable>>()

    private val dm = activity.resources.displayMetrics
    private val viewportW = dm.widthPixels.coerceIn(720, 2160)
    private val viewportH = (dm.heightPixels / 3).coerceAtLeast(600)

    @SuppressLint("SetJavaScriptEnabled")
    private fun ensureWeb() {
        if (web != null) return
        val w = WebView(activity)
        w.settings.javaScriptEnabled = true
        w.settings.allowFileAccess = true
        @Suppress("DEPRECATION")
        w.settings.allowFileAccessFromFileURLs = true
        @Suppress("DEPRECATION")
        w.settings.allowUniversalAccessFromFileURLs = true
        w.settings.domStorageEnabled = true
        w.setBackgroundColor(0x00000000)
        w.setLayerType(View.LAYER_TYPE_SOFTWARE, null)
        w.isClickable = false
        w.isFocusable = false
        w.alpha = 0.01f
        w.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                // 等本地 KaTeX 字体加载完再开始量尺寸（字体没到位时高度会算小）
                main.postDelayed({
                    ready = true
                    drain()
                }, 220L)
            }
        }
        try {
            val root = activity.findViewById<ViewGroup>(android.R.id.content)
            root.addView(w, ViewGroup.LayoutParams(1, 1))
        } catch (_: Throwable) {
        }
        web = w
        w.loadUrl("file:///android_asset/katex/render.html")
    }

    fun render(
        latex: String, display: Boolean, color: Int, fontSizePx: Float,
        callback: (Bitmap?, String?) -> Unit
    ) {
        if (latex.isBlank()) {
            callback(null, "公式为空")
            return
        }
        ensureWeb()
        queue.addLast(Req(latex, display, color, fontSizePx, callback))
        drain()
    }

    private fun layoutViewport(h: Int) {
        val w = web ?: return
        val hh = h.coerceAtLeast(1)
        try {
            w.measure(
                View.MeasureSpec.makeMeasureSpec(viewportW, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(hh, View.MeasureSpec.EXACTLY)
            )
            w.layout(0, 0, viewportW, hh)
        } catch (_: Throwable) {
        }
    }

    private fun drain() {
        val w = web ?: return
        if (!ready || busy || queue.isEmpty()) return
        val req = queue.removeFirst()
        busy = true
        layoutViewport(viewportH)
        val hex = String.format(Locale.US, "#%06X", req.color and 0xFFFFFF)
        val fs = req.fontSizePx * MathSpan.RENDER_SCALE
        val js = "renderMath(" + JSONObject.quote(req.latex) + "," +
            (if (req.display) "true" else "false") + "," +
            JSONObject.quote(hex) + "," + fs + ")"
        try {
            w.evaluateJavascript(js) { raw ->
                try {
                    // raw 是 JS 返回字符串的 JSON 编码（外层带引号），先解一层
                    val inner = runCatching {
                        val v = JSONTokener(raw ?: "").nextValue()
                        if (v is String) v else (raw ?: "")
                    }.getOrElse { raw ?: "" }
                    val obj = JSONObject(inner)
                    var bw = obj.optInt("w", 0)
                    var bh = obj.optInt("h", 0)
                    val err = obj.optBoolean("err", false)
                    bw = min(bw, 4096)
                    bh = min(bh, 8192)
                    if (bw <= 0 || bh <= 0) {
                        busy = false
                        req.callback(null, if (err) "公式无法解析" else "公式渲染为空")
                        drain()
                        return@evaluateJavascript
                    }
                    // 保持 viewportW 宽度不变，只把高度撑到实际高度，避免横向重新排版
                    layoutViewport(maxOf(bh, 8))
                    val bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
                    val canvas = Canvas(bmp)
                    w.draw(canvas)
                    busy = false
                    if (err) req.callback(null, "公式有语法问题（已尽量渲染）")
                    else req.callback(bmp, null)
                } catch (t: Throwable) {
                    busy = false
                    req.callback(null, "公式渲染失败：" + (t.message ?: "WebView 错误"))
                }
                drain()
            }
        } catch (t: Throwable) {
            busy = false
            req.callback(null, "公式渲染失败：" + (t.message ?: "WebView 错误"))
            drain()
        }
    }

    fun destroy() {
        try {
            queue.clear()
            pending.forEach { (_, r) -> main.removeCallbacks(r) }
            pending.clear()
            main.removeCallbacksAndMessages(null)
            web?.let { w ->
                try {
                    (w.parent as? ViewGroup)?.removeView(w)
                } catch (_: Throwable) {
                }
                w.destroy()
            }
            web = null
        } catch (_: Throwable) {
        }
    }
}

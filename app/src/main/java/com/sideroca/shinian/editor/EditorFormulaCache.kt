package com.sideroca.shinian.editor

import android.app.Activity
import android.graphics.Bitmap
import android.util.LruCache
import com.sideroca.shinian.MathRenderer
import com.sideroca.shinian.core.model.InlineObject
import kotlin.math.roundToInt

/**
 * 离线 KaTeX 公式缓存（复用旧的本地 MathRenderer / assets/katex）：
 * 渲染回调回来后通知编辑视图重绘；公式图片不进入文档数据，LaTeX 原文仍在对象 payload。
 */
class EditorFormulaCache(private val activity: Activity) {
    private val renderer = MathRenderer(activity)
    private val cache = object : LruCache<String, Bitmap>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private val pending = HashSet<String>()
    private val failedAt = HashMap<String, Long>()

    fun peek(obj: InlineObject, color: Int, fontSizePx: Float): Bitmap? {
        if (obj.kind != "math") return null
        val latex = obj.payload["latex"] ?: return null
        if (latex.isBlank()) return null
        val display = obj.payload["display"] == "1"
        val fs = (fontSizePx * 1.25f).coerceAtLeast(10f)
        return cache.get("$latex|$display|${color}|${fs.roundToInt()}")
    }

    fun bitmapFor(
        obj: InlineObject,
        color: Int,
        fontSizePx: Float,
        onReady: () -> Unit
    ): Bitmap? {
        if (obj.kind != "math") return null
        val latex = obj.payload["latex"] ?: return null
        if (latex.isBlank()) return null
        val display = obj.payload["display"] == "1"
        val fs = (fontSizePx * 1.25f).coerceAtLeast(10f)
        val key = "$latex|$display|${color}|${fs.roundToInt()}"
        cache.get(key)?.let { return it }
        val now = System.currentTimeMillis()
        val f = failedAt[key]
        if (f != null && now - f < 8000L) return null
        if (!pending.add(key)) return null
        try {
            renderer.render(latex, display, color, fs) { bmp, _ ->
                pending.remove(key)
                if (bmp != null) {
                    failedAt.remove(key)
                    cache.put(key, bmp)
                } else {
                    failedAt[key] = System.currentTimeMillis()
                }
                try { activity.runOnUiThread { onReady() } } catch (_: Throwable) { onReady() }
            }
        } catch (_: Throwable) {
            pending.remove(key)
            failedAt[key] = now
        }
        return null
    }

    fun destroy() {
        try { renderer.destroy() } catch (_: Throwable) {}
    }
}

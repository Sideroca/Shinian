package com.sideroca.shinian

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View

/**
 * 版式渲染层（架构总纲 ⑤）—— **可替换的插件**。
 *
 * 本批次只做「只读预览」：把 Pager 切出来的行表画出来，并按当前曲面做映射。
 * 它不改任何内容、不接管输入，所以**不会碰到燃烧特效/输入法/光标那一层**。
 *
 * 曲面映射（Geo.warp）是逐字应用的：平面走快路径（整段一次性画），曲面走慢路径（逐字变换）。
 */
class LayoutView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    /** 要渲染的内容 */
    var note: Doc.Note? = null
        set(v) {
            field = v
            table = null          // ★ 换了内容必须丢掉缓存的行表，否则会套用上一篇的排版
            badPaths.clear()      // ★ 负缓存也要清：文件可能刚被恢复/补上
            invalidate()
        }

    var fontPx: Float = 42f
        set(v) { field = v; invalidate() }

    var lineSpacing: Float = 1.85f
        set(v) { field = v; invalidate() }

    /** 当前曲面（默认平面——"平面只是众多映射里的默认那一种"） */
    var surface: Geo.Surface = Geo.Surface.FLAT
        set(v) { field = v; invalidate() }

    /** 曲率 0..1 */
    var curl: Float = 0.75f
        set(v) { field = v; invalidate() }

    /** 显示行网格（帮助看清"收尾落在行边界上"） */
    var showGuides: Boolean = true
        set(v) { field = v; invalidate() }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF3A352B.toInt()
        isSubpixelText = true
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val guide = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x14000000
        strokeWidth = 1f
    }
    private val measurer = PaintMeasurer(paint)
    private val pager = Pager(measurer)

    /** 图片缓存：onDraw 每帧都会跑，**绝不能每帧解码** */
    private val imgCache = LinkedHashMap<String, Bitmap>()
    /** 负缓存：解码失败过的路径。**没有它，一个坏路径会让每帧都重跑一次解码** */
    private val badPaths = HashSet<String>()
    /** 本帧用到过的图片路径：淘汰时**绕开它们**，否则会一边画一边被挤掉 → 每帧重解码 */
    private val frameUsed = HashSet<String>()
    private val imgPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val srcR = Rect()
    private val dstR = RectF()

    private var table: Pager.Table? = null
    private var builtW = -1f
    private var builtFont = -1f

    /** 供外部（以后的光标/点击）使用 */
    fun tableOrNull(): Pager.Table? = table

    /** 段首缩进的宽度（等于两个正文字宽），由调用方按需设置 */
    var indentChars: Int = 0

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val n = note ?: return
        val pad = dp(6f)
        val availW = width - pad * 2
        if (availW <= 0) return

        if (table == null || builtW != availW || builtFont != fontPx) {
            table = pager.page(n, availW, fontPx, lineSpacing, height.toFloat())
            builtW = availW
            builtFont = fontPx
        }
        val t = table ?: return

        canvas.save()
        canvas.translate(pad, pad)

        // ① 行网格（可选）
        if (showGuides) {
            var y = 0f
            while (y < height) {
                canvas.drawLine(0f, y, availW, y, guide)
                y += t.lineH
            }
        }

        // ② 文字
        paint.typeface = Fonts.typeface(context, Settings.editorFont())
        for (row in t.rows) {
            for (p in row.pieces) {
                if (p.to <= p.from) continue
                if (surface == Geo.Surface.FLAT) {
                    // 快路径：整段一次画完
                    paint.textSize = t.fontPx
                    paint.alpha = 255
                    canvas.drawText(n.text, p.from, p.to, p.x, row.y + baseline(t.fontPx), paint)
                } else {
                    drawWarped(canvas, n.text, p, row.y, t.fontPx, availW, height.toFloat())
                }
            }
        }

        // ③ 媒体：有真图就画真图，没有就画占位方框
        frameUsed.clear()
        for (pl in t.placements) {
            drawMedia(canvas, pl, availW, height.toFloat(), t.fontPx, t.lineH)
        }

        canvas.restore()
    }

    /**
     * 逐字做曲面映射。
     * 位置**累积**推进（屏幕每前进「字宽 × k」），未卷曲位置 u 等距推进 ——
     * 标准的网格变形写法：既得到位移，也得到压缩，而且不会重复计入。
     */
    private fun drawWarped(
        canvas: Canvas, text: String, p: Pager.Piece, rowY: Float,
        fontPx: Float, w: Float, h: Float
    ) {
        paint.textSize = fontPx
        val base = baseline(fontPx)
        var x = p.x          // 屏幕位置（累积）
        var u = p.x          // 未卷曲位置（等距）
        var i = p.from
        while (i < p.to) {
            val ch = text.substring(i, i + 1)
            val cw = paint.measureText(ch)
            val wp = Geo.warp(surface, u + cw / 2f, rowY, w, h, curl)
            val k = (wp.k * wp.scale).coerceAtLeast(0.05f)
            if (wp.alpha > 0.02f) {
                canvas.save()
                canvas.translate(x, rowY + wp.dy + base)
                canvas.scale(k, wp.scale.coerceAtLeast(0.05f))
                paint.alpha = (wp.alpha * 255f).toInt().coerceIn(0, 255)
                canvas.drawText(ch, 0f, 0f, paint)
                canvas.restore()
            }
            x += cw * k      // 屏幕推进（被压缩）
            u += cw          // 未卷曲推进（等距）
            i++
        }
        paint.alpha = 255
    }

    /** 画媒体：有真图就画真图（平面直接画 / 曲面逐条弯），没有就画占位方框 */
    private fun drawMedia(
        canvas: Canvas, pl: Pager.Placement, w: Float, h: Float, fontPx: Float, lh: Float
    ) {
        val r = RectF(pl.x, pl.y, pl.x + pl.w, pl.y + pl.h)
        val bmp = bitmapOf(pl.block.mediaId)

        if (bmp != null && !bmp.isRecycled && r.width() > 2f && r.height() > 2f) {
            if (surface == Geo.Surface.FLAT) {
                canvas.save()
                canvas.clipRect(r)
                canvas.drawBitmap(bmp, cropSrc(bmp, r), r, imgPaint)
                canvas.restore()
            } else {
                drawImageWarped(canvas, bmp, r, w, h)
            }
            return
        }

        // 没图（示例块 / 解码失败 / 未来的视频音频）→ 占位方框
        fill.color = 0x22000000
        canvas.drawRoundRect(r, dp(6f), dp(6f), fill)
        fill.color = 0x55000000
        fill.style = Paint.Style.STROKE
        fill.strokeWidth = dp(1f)
        canvas.drawRoundRect(r, dp(6f), dp(6f), fill)
        fill.style = Paint.Style.FILL
        paint.textSize = fontPx * 0.62f
        paint.alpha = 130
        canvas.drawText("［" + pl.block.kind + "］", r.left + dp(8f), r.top + lh, paint)
        paint.alpha = 255
    }

    /** 中心裁切：算出源图里该取哪一块（写进 srcR 并返回） */
    private fun cropSrc(bmp: Bitmap, r: RectF): Rect {
        val tAspect = r.width() / r.height()
        val sAspect = bmp.width.toFloat() / bmp.height
        if (sAspect > tAspect) {
            val cw = (bmp.height * tAspect).toInt().coerceIn(1, bmp.width)
            val x = (bmp.width - cw) / 2
            srcR.set(x, 0, x + cw, bmp.height)
        } else {
            val ch = (bmp.width / tAspect).toInt().coerceIn(1, bmp.height)
            val y = (bmp.height - ch) / 2
            srcR.set(0, y, bmp.width, y + ch)
        }
        return srcR
    }

    /**
     * 曲面上的图：切成竖条，逐条按映射变换 —— 图就跟着曲面一起弯。
     * 位置是**累积**推进的（不是等距），所以边缘会被透视压窄，而且内部不会露缝。
     */
    private fun drawImageWarped(canvas: Canvas, bmp: Bitmap, r: RectF, w: Float, h: Float) {
        // ★ 先把裁切区**拷一份**：srcR 在循环里会被反复复用
        val crop = Rect(cropSrc(bmp, r))
        // 窄图保护：切片数不能超过可用像素，否则会算出 0 宽的条 → 竖条纹 / 缺块
        val slices = minOf(26, crop.width()).coerceAtLeast(1)
        val srcStep = crop.width().toFloat() / slices
        val cellW = r.width() / slices

        var x = r.left
        for (i in 0 until slices) {
            val ux = r.left + (i + 0.5f) * cellW       // 未卷曲时的位置（用来取映射）
            val wp = Geo.warp(surface, ux, r.top, w, h, curl)
            val k = (wp.k * wp.scale).coerceAtLeast(0.05f)
            val s = wp.scale.coerceAtLeast(0.05f)

            val l = (crop.left + i * srcStep).toInt()
            val rt = (crop.left + (i + 1) * srcStep).toInt().coerceAtMost(crop.right)
            // ★ 无论画不画，x 都必须推进 —— 否则后面所有片会整体错位
            if (rt <= l || wp.alpha < 0.03f) {
                x += cellW * k
                continue
            }
            srcR.set(l, crop.top, rt, crop.bottom)

            canvas.save()
            // 只用累积位置：水平效果全部来自这里（Geo 里已经没有 dx 了，不会重复计入）
            canvas.translate(x, r.top + wp.dy)
            canvas.scale(k, s)
            // ★ dst 宽 = cellW，**不要**预先把 k 除进去：
            //   预除会把 canvas.scale(k) 正好抵消 → 横向透视压缩失效（边缘不缩反重叠）
            dstR.set(0f, 0f, cellW, r.height() / s)
            canvas.drawBitmap(bmp, srcR, dstR, imgPaint)
            canvas.restore()

            x += cellW * k                              // 累积推进 → 相邻两片严丝合缝
        }
    }

    /** 图片解码 + 缓存。**失败也要记下来**，否则坏路径会让 onDraw 每帧重解码 */
    private fun bitmapOf(path: String): Bitmap? {
        if (path.isEmpty() || path.startsWith("(")) return null
        imgCache[path]?.let {
            frameUsed.add(path)      // 本帧用过 → 本轮不许被淘汰
            return it
        }
        if (badPaths.contains(path)) return null
        return try {
            val b = Settings.decode(path, 1600)
            if (b == null) {
                if (badPaths.size > 64) badPaths.clear()
                badPaths.add(path)
                null
            } else {
                frameUsed.add(path)
                imgCache[path] = b
                trimCache()
                b
            }
        } catch (e: Exception) {
            if (badPaths.size > 64) badPaths.clear()
            badPaths.add(path)
            Logs.e("LayoutView", e, "图片解码失败：" + path)
            null
        }
    }

    /**
     * 缓存上限。**受害者选"本帧没用过的最旧一个"** ——
     * 否则同一页可见图一多，就会一边画一边把正在显示的图挤掉，变成每帧重解码。
     */
    private fun trimCache() {
        if (imgCache.size <= 12) return
        val it = imgCache.keys.iterator()
        while (it.hasNext() && imgCache.size > 12) {
            val k = it.next()
            if (!frameUsed.contains(k)) it.remove()
        }
    }

    /** 单行基线（行高 1.85 时，基线大致落在行高的 72% 处） */
    private fun baseline(fontPx: Float): Float {
        val fm = paint.fontMetrics
        return (lineH(fontPx) - (fm.descent - fm.ascent)) / 2f - fm.ascent
    }

    private fun lineH(fontPx: Float) = Geo.lineH(fontPx, lineSpacing)

    private fun dp(v: Float) = (v * resources.displayMetrics.density).toInt().toFloat()
}

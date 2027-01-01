package com.sideroca.shinian.editor

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Camera
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.text.TextPaint
import com.sideroca.shinian.core.edit.ArticleSearchMatch
import com.sideroca.shinian.core.edit.EditorSession
import com.sideroca.shinian.core.edit.SelectionMath
import com.sideroca.shinian.core.edit.SelectionHandle
import com.sideroca.shinian.core.edit.SelectionHandles
import com.sideroca.shinian.core.edit.SelectionHighlight
import com.sideroca.shinian.core.edit.TextStyleOps
import com.sideroca.shinian.core.flow.FlowCaret
import com.sideroca.shinian.core.flow.FlowEditRules
import com.sideroca.shinian.core.flow.FlowGlyphBox
import com.sideroca.shinian.core.flow.FlowPageLayout
import com.sideroca.shinian.core.layout.BlockTextIndex
import com.sideroca.shinian.core.layout.GlyphBox
import com.sideroca.shinian.core.layout.PageLayoutResult
import com.sideroca.shinian.core.layout.StreamLayoutResult
import com.sideroca.shinian.core.layout.LineBox
import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.MediaBlock
import com.sideroca.shinian.core.model.MediaGeometry
import com.sideroca.shinian.core.model.MediaKind
import com.sideroca.shinian.core.model.InlineObject
import com.sideroca.shinian.core.model.MediaPlacement
import com.sideroca.shinian.core.model.MediaShape
import com.sideroca.shinian.core.model.TextBlock
import com.sideroca.shinian.core.model.TextStyle
import com.sideroca.shinian.core.paper.PaperAutoRenderSpec
import com.sideroca.shinian.core.paper.PaperReadability
import com.sideroca.shinian.core.ui.AudioBarColors
import kotlin.math.max

/**
 * 编辑器绘制器：只负责把 PageLayoutResult 画出来。
 * 不处理触摸、输入法、撤销；这样外观/媒体/文字绘制可以独立演进。
 */
class EditorPageRenderer {

    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val decorationPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val caretPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val mediaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val mediaEdgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val selectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val searchPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val selectionEdgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val objectPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val quoteBarPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val glyphCamera = Camera()
    private val glyphMatrix = Matrix()

    fun draw(
        canvas: Canvas,
        article: Article,
        page: PageLayoutResult,
        session: EditorSession,
        theme: EditorRenderTheme,
        composingText: String,
        caretVisible: Boolean,
        isFocused: Boolean,
        mediaBitmapProvider: ((MediaBlock, MediaPlacement) -> Bitmap?)? = null,
        inlineObjectBitmapProvider: ((InlineObject, Int, Float) -> Bitmap?)? = null,
        inlineObjectFillProvider: ((InlineObject) -> Bitmap?)? = null,
        skipMediaIds: Set<BlockId> = emptySet(),
        drawAssist: Boolean = true,
        searchHighlight: ArticleSearchMatch? = null,
        searchHighlightColor: Int = 0
    ) {
        val d = theme.density
        // 一次绘制内按文字块复用样式二分索引（避免逐字/逐行线性扫全部 spans）。
        val styleCache = HashMap<BlockId, BlockTextIndex>()
        // 纸底先画：按自然段/连续行合并成整块 + 旧版三层羽化（不是逐字实色矩形）
        drawPaperBackdrops(canvas, article, page, theme, styleCache)
        // 选区背景先画（在文字下方）
        drawSelection(canvas, article, page, session, theme)
        // 搜索命中高亮（在文字下方；非默认字色的文字不覆盖，尊重用户字色）
        if (searchHighlight != null) drawSearchHighlight(canvas, article, page, searchHighlight, searchHighlightColor, theme, styleCache)
        // 引用竖条与文字（在静态媒体之下：统一媒体在上、文字在下）
        val flowPage = session.flowPageFor(page)
        for (stream in page.streams) {
            drawQuoteBars(canvas, article, stream, theme, styleCache)
            for (line in stream.lines) {
                drawLine(canvas, article, line, theme, inlineObjectBitmapProvider, inlineObjectFillProvider, flowPage, styleCache)
            }
        }
        // 静态媒体：与视频/GIF 统一属于媒体层，压在正文之上
        for (pm in page.media) {
            if (pm.blockId in skipMediaIds) continue
            val mediaBlock = article.blocks[pm.blockId] as? MediaBlock
            val bmp = mediaBlock?.let { m -> mediaBitmapProvider?.invoke(m, pm.placement) }
            drawMedia(canvas, article, pm.blockId, pm.placement, theme, bmp)
        }
        if (drawAssist) drawAssistLayer(canvas, article, page, session, theme, composingText, caretVisible, isFocused)
    }

    /** 编辑辅助层：永远画在所有媒体（静态图/视频/GIF）之上（由顶层 EditorChromeView 调用）。 */
    fun drawAssistLayer(
        canvas: Canvas,
        article: Article,
        page: PageLayoutResult,
        session: EditorSession,
        theme: EditorRenderTheme,
        composingText: String,
        caretVisible: Boolean,
        isFocused: Boolean
    ) {
        val d = theme.density
        session.selectedMedia?.let { id ->
            val pm = page.media.firstOrNull { it.blockId == id }
            if (pm != null) {
                val pl = pm.placement
                // 选择框始终画统一的占位框（排版/命中/选择同一套几何；旋转不撑大框）。
                val occ = MediaGeometry.occupancyBox(pl)
                selectionEdgePaint.color = theme.caretColor
                selectionEdgePaint.strokeWidth = 2f * d
                canvas.drawRect(occ.left - 2f, occ.top - 2f, occ.right + 2f, occ.bottom + 2f, selectionEdgePaint)
            }
        }

        // 光标 / 输入法组合文字
        if (isFocused && !session.hasSelection()) {
            val caretPos = session.caret
            if (caretPos != null) {
                val framedCaret = if (caretPos.blockId != null) resolveFramedFlowCaret(session, page, caretPos) else null
                val geo = page.resolveCaret(caretPos)
                if (framedCaret != null) {
                    if (composingText.isNotEmpty()) {
                        drawFramedComposing(canvas, composingText, framedCaret, theme)
                    } else if (caretVisible) {
                        drawFramedCaret(canvas, framedCaret, theme)
                    }
                } else if (geo != null) {
                    if (composingText.isNotEmpty()) {
                        drawComposing(canvas, composingText, geo.x, geo.top, theme)
                    } else if (caretVisible) {
                        val cd = theme.caretDrawable
                        if (cd != null && cd.intrinsicHeight > 0) {
                            val h = (geo.bottom - geo.top).coerceAtLeast(12f * d)
                            val scale = h / cd.intrinsicHeight
                            val w = (cd.intrinsicWidth * scale).coerceAtLeast(1.2f * d)
                            var left = geo.x - w * theme.caretHotspot.coerceIn(0f, 1f)
                            left = left.coerceIn(0f, (page.config.contentWidth - w).coerceAtLeast(0f))
                            cd.setBounds(
                                left.toInt(),
                                geo.top.toInt(),
                                (left + w).toInt(),
                                geo.bottom.toInt()
                            )
                            cd.alpha = 235
                            cd.draw(canvas)
                        } else {
                            caretPaint.color = theme.caretColor
                            val x = geo.x + 0.5f * d
                            canvas.drawRect(
                                x - 1.1f * d,
                                geo.top + 1f * d,
                                x + 1.1f * d,
                                geo.bottom - 1f * d,
                                caretPaint
                            )
                        }
                    }
                }
            }
        }

        // 选区两端手柄（绘制/触摸共用 SelectionHandles 的同一几何）
        val handles = SelectionHandles.resolve(article, page, session.selectionAnchor, session.caret)
        if (handles != null) {
            for (h in listOfNotNull(handles.first, handles.second)) {
                drawSelectionHandle(canvas, h, theme)
            }
        }
    }

    /** 非默认流向的 flow 光标（页面坐标/角度）；默认横排/旧页返回 null 走原路径。 */
    private fun resolveFramedFlowCaret(session: EditorSession, page: PageLayoutResult, pos: com.sideroca.shinian.core.layout.CaretPosition): FlowCaret? {
        val fp = session.flowPageFor(page) ?: return null
        val blockId = pos.blockId ?: return null
        for (story in fp.stories) {
            if (story.blockIds.none { it == blockId }) continue
            val fc = FlowEditRules.resolveCaret(
                story.flow, blockId, pos.offsetInBlock,
                preferredRunIndex = pos.flowRunIndex.takeIf { it >= 0 },
                affinity = pos.affinity,
                preferredLineIndex = (pos.flowLineIndex.takeIf { it >= 0 } ?: pos.rowHint.takeIf { it >= 0 })
            ) ?: continue
            val space = story.flow.regionFrames[fc.regionId] ?: continue
            if (space.isIdentity) return null
            // resolveCaret 对任意字符间 offset 会新建 flow 空间 caret；统一再走 mapCaret 补齐页面坐标（幂等）。
            return space.mapCaret(fc)
        }
        return null
    }

    /**
     * 非默认流向（竖排/斜向/ribbon）的输入法组字视觉盒：
     * 以同一 FlowCaret 的页面插入点 (pageX,pageY) 与切线角 pageAngleDeg 摆放，
     * 沿流向基线绘制组字文本并在下方画组字下划线；盒子与光标/排版共用 FlowFrame 坐标。
     */
    private fun drawFramedComposing(canvas: Canvas, composingText: String, fc: FlowCaret, theme: EditorRenderTheme) {
        val d = theme.density
        textPaint.typeface = theme.baseTypeface
        textPaint.textSize = theme.baseFontPx
        textPaint.textSkewX = 0f
        textPaint.style = Paint.Style.FILL
        textPaint.strokeWidth = 0f
        textPaint.clearShadowLayer()
        textPaint.color = theme.accentColor
        val fm = textPaint.fontMetrics
        val w = textPaint.measureText(composingText)
        val baselineRel = -(fm.ascent + fm.descent) / 2f
        canvas.save()
        canvas.translate(fc.pageX, fc.pageY)
        if (kotlin.math.abs(fc.pageAngleDeg) >= 0.01f) canvas.rotate(fc.pageAngleDeg)
        // 组字底：轻微浅底让竖排/斜向/ribbon 上的组字也有明确的视觉盒边界（不改正文颜色）。
        objectPaint.color = withAlpha(theme.paperColor, 150)
        canvas.drawRoundRect(
            RectF(-2f * d, baselineRel + fm.ascent - 1.5f * d, w + 4f * d, baselineRel + fm.descent + 3f * d),
            3f * d, 3f * d, objectPaint
        )
        canvas.drawText(composingText, 0f, baselineRel, textPaint)
        caretPaint.color = theme.caretColor
        canvas.drawRect(0f, baselineRel + fm.descent + 0.5f * d, w, baselineRel + fm.descent + 1.8f * d, caretPaint)
        canvas.restore()
    }

    /** 非默认流向光标：沿 pageAngleDeg 方向垂直基线画短柱（竖排为横向短柱/斜向随之倾斜）。 */
    private fun drawFramedCaret(canvas: Canvas, fc: FlowCaret, theme: EditorRenderTheme) {
        val d = theme.density
        val len = (fc.bottom - fc.top).coerceAtLeast(10f * d)
        canvas.save()
        canvas.translate(fc.pageX, fc.pageY)
        canvas.rotate(fc.pageAngleDeg)
        val cd = theme.caretDrawable
        if (cd != null && cd.intrinsicHeight > 0) {
            val scale = len / cd.intrinsicHeight
            val w = (cd.intrinsicWidth * scale).coerceAtLeast(1.2f * d)
            val left = -w * theme.caretHotspot.coerceIn(0f, 1f)
            cd.setBounds(left.toInt(), (-len / 2f).toInt(), (left + w).toInt(), (len / 2f).toInt())
            cd.alpha = 235
            cd.draw(canvas)
        } else {
            caretPaint.color = theme.caretColor
            canvas.drawRect(-1.1f * d, -len / 2f, 1.1f * d, len / 2f, caretPaint)
        }
        canvas.restore()
    }

    private var selectionHandleBitmap: Bitmap? = null
    private var selectionHandleBitmapPath: String = ""

    /** 选区手柄：可自定义形状（简洁竖条/圆点/水滴/导入图片）；默认简洁竖条。 */
    private fun drawSelectionHandle(canvas: Canvas, h: SelectionHandle, theme: EditorRenderTheme) {
        val d = theme.density
        val r = 8.2f * d
        val cx = h.x
        // 手柄整体上移 4dp：靠近选区末尾但不压住下一行文字；触摸命中同步上移 4dp。
        val hy = (h.y - 4f * d).coerceAtLeast(h.bottom + 0.5f * d)
        val tipY = (hy + 0.5f * d).coerceAtLeast(hy - r)
        val cy = (hy + r * 0.62f)
        val style = try { com.sideroca.shinian.Settings.selectionHandleStyle() } catch (_: Throwable) { "bar" }
        when (style) {
            "circle" -> {
                handlePaint.color = theme.accentColor
                canvas.drawCircle(cx, cy, r * 0.80f, handlePaint)
            }
            "teardrop" -> drawTeardropHandle(canvas, cx, tipY, cy, r, theme)
            "image" -> {
                val bmp = loadSelectionHandleBitmap()
                if (bmp != null) {
                    val hgt = r * 3.2f
                    val w = hgt * bmp.width.coerceAtLeast(1) / bmp.height.coerceAtLeast(1)
                    canvas.drawBitmap(
                        bmp, null,
                        RectF(cx - w / 2f, cy - r, cx + w / 2f, cy - r + hgt),
                        bitmapPaint
                    )
                } else drawBarHandle(canvas, cx, tipY, cy, r, theme)
            }
            else -> drawBarHandle(canvas, cx, tipY, cy, r, theme)
        }
    }

    /** 简洁竖条手柄（默认）：比水滴更轻，不遮挡文字。 */
    private fun drawBarHandle(canvas: Canvas, cx: Float, tipY: Float, cy: Float, r: Float, theme: EditorRenderTheme) {
        val d = theme.density
        handlePaint.color = theme.accentColor
        canvas.drawRoundRect(
            RectF(cx - 1.9f * d, tipY, cx + 1.9f * d, cy + r),
            1.9f * d, 1.9f * d, handlePaint
        )
    }

    private fun drawTeardropHandle(canvas: Canvas, cx: Float, tipY: Float, cy: Float, r: Float, theme: EditorRenderTheme) {
        val p = Path()
        p.moveTo(cx, tipY)
        p.cubicTo(cx - r * 0.18f, tipY + r * 0.70f, cx - r, cy - r * 0.55f, cx - r, cy)
        p.cubicTo(cx - r, cy + r * 0.62f, cx - r * 0.56f, cy + r, cx, cy + r)
        p.cubicTo(cx + r * 0.56f, cy + r, cx + r, cy + r * 0.62f, cx + r, cy)
        p.cubicTo(cx + r, cy - r * 0.55f, cx + r * 0.18f, tipY + r * 0.70f, cx, tipY)
        p.close()
        handlePaint.color = theme.accentColor
        canvas.drawPath(p, handlePaint)
    }

    private fun loadSelectionHandleBitmap(): Bitmap? {
        val path = try { com.sideroca.shinian.Settings.selectionHandlePath() } catch (_: Throwable) { "" }
        if (path.isBlank()) return null
        if (path == selectionHandleBitmapPath) return selectionHandleBitmap
        selectionHandleBitmapPath = path
        selectionHandleBitmap = try {
            val f = java.io.File(path)
            if (f.exists() && f.length() > 0) android.graphics.BitmapFactory.decodeFile(f.absolutePath) else null
        } catch (_: Throwable) { null }
        return selectionHandleBitmap
    }

    /**
     * 纸底：把同一流里连续、同色/同高度的纸底字符合并为一块，再用旧版 PaperBackdropPainter 的三层羽化圆角画出来。
     * 这样纸底是“笼罩整行/整段”的柔雾块，而不是压在字下面的逐字实色小方块。
     */
    private fun styleOf(cache: MutableMap<BlockId, BlockTextIndex>, block: TextBlock, offset: Int): TextStyle =
        cache.getOrPut(block.id) { BlockTextIndex(block) }.styleAt(offset)

    private fun drawPaperBackdrops(
        canvas: Canvas,
        article: Article,
        page: PageLayoutResult,
        theme: EditorRenderTheme,
        styleCache: MutableMap<BlockId, BlockTextIndex>
    ) {
        // 自动可读性纸底（可选、缓存；旧笔记默认关）：只画文字下方的羽化底，不改排版。
        val auto = theme.autoPaper
        if (auto != null && auto.profile.enabled) {
            drawAutoPaperBackdrops(canvas, article, page, theme, auto, styleCache)
        }
        data class Run(
            val color: Int, val pct: Int,
            var left: Float, var top: Float, var right: Float, var bottom: Float
        )
        fun flush(r: Run) {
            val alpha = Color.alpha(r.color).let { if (it == 0) 255 else it }
            com.sideroca.shinian.paper.PaperBackdropPainter.drawFeathered(
                canvas, RectF(r.left, r.top, r.right, r.bottom),
                r.color, alpha, r.pct, theme.density
            )
        }
        for (stream in page.streams) {
            val active = HashMap<Pair<Int, Int>, Run>()
            for (line in stream.lines) {
                val block = article.blocks[line.blockId] as? TextBlock ?: continue
                val perKey = LinkedHashMap<Pair<Int, Int>, FloatArray>()
                for (g in line.glyphs) {
                    if (g.inlineObjectId != null) continue
                    val st = styleOf(styleCache, block, g.from)
                    val pc = st.paperColor ?: continue
                    val key = pc to st.paperHeightPct.coerceIn(0, 100)
                    val b = perKey[key]
                    val l = g.x
                    val r = g.x + g.width
                    if (b == null) perKey[key] = floatArrayOf(l, r)
                    else { if (l < b[0]) b[0] = l; if (r > b[1]) b[1] = r }
                }
                // 本行没有出现的 key：上一段纸底结束，立即画掉
                val it = active.entries.iterator()
                while (it.hasNext()) {
                    val e = it.next()
                    if (e.key !in perKey) { flush(e.value); it.remove() }
                }
                for ((key, lr) in perKey) {
                    val prev = active[key]
                    if (prev != null && line.y <= prev.bottom + 1f) {
                        prev.left = minOf(prev.left, lr[0])
                        prev.right = maxOf(prev.right, lr[1])
                        prev.bottom = maxOf(prev.bottom, line.bottom)
                    } else {
                        if (prev != null) flush(prev)
                        active[key] = Run(key.first, key.second, lr[0], line.y, lr[1], line.bottom)
                    }
                }
            }
            for (r in active.values) flush(r)
        }
    }

    /**
     * 自动可读性纸底：按自然段（同块连续视觉行）合成一块羽化纸底，
     * 用缓存的下采样壁纸亮度图按页内位置采样对比度决定透明度。
     * - 手动纸底优先：段内任一字符有 paperColor 或 paperAutoExclude → 整段跳过自动纸底；
     * - 仅使用缓存 luma/profile，不每帧解码/分析壁纸；不改排版/不挡字。
     */
    private fun drawAutoPaperBackdrops(
        canvas: Canvas,
        article: Article,
        page: PageLayoutResult,
        theme: EditorRenderTheme,
        auto: PaperAutoRenderSpec,
        styleCache: MutableMap<BlockId, BlockTextIndex>
    ) {
        val profile = auto.profile
        if (!profile.enabled || profile.strength <= 0f) return
        val d = theme.density
        for (stream in page.streams) {
            val lines = stream.lines
            var i = 0
            while (i < lines.size) {
                val startLine = lines[i]
                val block = article.blocks[startLine.blockId] as? TextBlock
                if (block == null) {
                    i++
                    continue
                }
                var j = i
                while (j + 1 < lines.size) {
                    val cur = lines[j]
                    val next = lines[j + 1]
                    if (next.blockId != startLine.blockId) break
                    // 段落内软换行的下一行 startOffset == 上一行 endOffset；跨过换行符则 > endOffset。
                    if (next.startOffset > cur.endOffset) break
                    j++
                }
                var left = Float.MAX_VALUE
                var right = -Float.MAX_VALUE
                var top = Float.MAX_VALUE
                var bottom = -Float.MAX_VALUE
                var hasText = false
                var skip = false
                val colors = LinkedHashSet<Int>()
                for (k in i..j) {
                    val line = lines[k]
                    for (g in line.glyphs) {
                        if (g.inlineObjectId != null) continue
                        val st = styleOf(styleCache, block, g.from)
                        if (st.paperColor != null || st.paperAutoExclude) {
                            skip = true
                            break
                        }
                        val from = g.from.coerceIn(0, block.text.length)
                        val to = g.to.coerceIn(from, block.text.length)
                        if (from >= to) continue
                        var onlySpace = true
                        for (idx in from until to) {
                            if (!block.text[idx].isWhitespace()) {
                                onlySpace = false
                                break
                            }
                        }
                        if (onlySpace) continue
                        if (g.x < left) left = g.x
                        if (g.x + g.width > right) right = g.x + g.width
                        if (line.y < top) top = line.y
                        if (line.bottom > bottom) bottom = line.bottom
                        hasText = true
                        val base = st.color ?: theme.textColor
                        colors.add(withAlpha(base, ((Color.alpha(base) * st.alpha.coerceIn(0, 255)) / 255f).toInt()))
                    }
                    if (skip) break
                }
                if (!skip && hasText && right > left && bottom > top && colors.isNotEmpty()) {
                    val norm = PaperReadability.viewportRectToNormalized(auto, left, top, right, bottom)
                    if (norm != null) {
                        val samples = PaperReadability.sampleNormalizedRect(
                            auto.luma, norm[0], norm[1], norm[2], norm[3]
                        )
                        val dec = PaperReadability.decideRegion(
                            samples = samples,
                            textColors = colors.toIntArray(),
                            scrimPct = auto.scrimPct,
                            scrimColor = auto.scrimColor,
                            threshold = profile.threshold,
                            strength = profile.strength,
                            color = profile.color,
                            heightPct = profile.heightPct
                        )
                        if (dec.alpha > 0) {
                            com.sideroca.shinian.paper.PaperBackdropPainter.drawFeathered(
                                canvas, RectF(left, top, right, bottom),
                                dec.color, dec.alpha, dec.heightPct, d
                            )
                        }
                    }
                }
                i = j + 1
            }
        }
    }

    private fun drawSelection(
        canvas: Canvas,
        article: Article,
        page: PageLayoutResult,
        session: EditorSession,
        theme: EditorRenderTheme
    ) {
        if (!session.hasSelection()) return
        val a = session.selectionAnchor ?: return
        val f = session.caret ?: return
        val ranges = SelectionMath.textRanges(article, a, f)
        if (ranges.isEmpty()) return
        selectionPaint.color = (theme.selectionColor and 0x00FFFFFF) or (0x55 shl 24)
        for (r in SelectionHighlight.rects(article, page, ranges)) {
            canvas.drawRect(r.left, r.top, r.right, r.bottom, selectionPaint)
        }
    }

    /** 搜索命中高亮：按字形覆盖范围画在文字下方；已有显式字色的文字跳过不覆盖。 */
    private fun drawSearchHighlight(
        canvas: Canvas,
        article: Article,
        page: PageLayoutResult,
        match: ArticleSearchMatch,
        color: Int,
        theme: EditorRenderTheme,
        styleCache: MutableMap<BlockId, BlockTextIndex>
    ) {
        if (match.end <= match.start) return
        searchPaint.color = color
        for (stream in page.streams) {
            for (line in stream.lines) {
                if (line.blockId != match.blockId) continue
                val block = article.blocks[line.blockId] as? TextBlock ?: continue
                for (g in line.glyphs) {
                    if (g.inlineObjectId != null) continue
                    val gs = maxOf(g.from, match.start)
                    val ge = minOf(g.to, match.end)
                    if (ge <= gs) continue
                    val st = styleOf(styleCache, block, g.from)
                    if (st.color != null) continue
                    val denom = (g.to - g.from).coerceAtLeast(1).toFloat()
                    val l = g.x + g.width * (gs - g.from) / denom
                    val r = g.x + g.width * (ge - g.from) / denom
                    if (r <= l) continue
                    val top = (line.baseline + g.ascent + g.baselineShiftY).coerceAtLeast(line.y)
                    val bottom = (line.baseline + g.descent + g.baselineShiftY).coerceAtMost(line.bottom)
                    if (bottom <= top) continue
                    val pad = 1.5f * theme.density
                    canvas.drawRoundRect(
                        RectF(l - pad * 0.5f, top - pad, r + pad * 0.5f, bottom + pad),
                        3f * theme.density, 3f * theme.density, searchPaint
                    )
                }
            }
        }
    }

    private fun drawDividerObject(canvas: Canvas, r: RectF, obj: InlineObject, theme: EditorRenderTheme) {
        val d = theme.density
        val style = obj.payload["style"]?.toIntOrNull() ?: 0
        val color = withAlpha(theme.accentColor, 110)
        quoteBarPaint.color = color
        val cy = r.centerY()
        fun bar(halfHeight: Float) {
            canvas.drawRoundRect(
                RectF(r.left, cy - halfHeight, r.right, cy + halfHeight),
                halfHeight.coerceAtMost(d), halfHeight.coerceAtMost(d), quoteBarPaint
            )
        }
        when (style) {
            1 -> bar(2.5f * d) // 粗线
            2 -> { // 双线
                canvas.drawRect(r.left, cy - 3.5f * d, r.right, cy - 2.0f * d, quoteBarPaint)
                canvas.drawRect(r.left, cy + 2.0f * d, r.right, cy + 3.5f * d, quoteBarPaint)
            }
            3 -> { // 虚线
                var x = r.left
                val on = 8f * d
                val off = 6f * d
                while (x < r.right) {
                    canvas.drawRect(x, cy - 0.8f * d, minOf(x + on, r.right), cy + 0.8f * d, quoteBarPaint)
                    x += on + off
                }
            }
            4 -> { // 点线
                var x = r.left + 1.5f * d
                val step = 6f * d
                while (x <= r.right) {
                    canvas.drawCircle(x, cy, 1.3f * d, quoteBarPaint)
                    x += step
                }
            }
            else -> bar(1f * d) // 细线
        }
    }

    private fun drawQuoteBars(
        canvas: Canvas,
        article: Article,
        stream: StreamLayoutResult,
        theme: EditorRenderTheme,
        styleCache: MutableMap<BlockId, BlockTextIndex>
    ) {
        val d = theme.density
        for (line in stream.lines) {
            val first = line.glyphs.firstOrNull() ?: continue
            val block = article.blocks[line.blockId] as? TextBlock ?: continue
            val st = styleOf(styleCache, block, first.from)
            if (st.quoteIndent <= 0f) continue
            quoteBarPaint.color = if (theme.quoteBarColor == 0) withAlpha(theme.accentColor, 150) else theme.quoteBarColor
            val left = max(0f, line.x0 - theme.quoteGapDp * d)
            val w = theme.quoteBarWidthDp * d
            val r = w / 2f
            canvas.drawRoundRect(
                RectF(left, line.y + 2f * d, left + w, line.bottom - 2f * d),
                r, r, quoteBarPaint
            )
        }
    }

    private fun drawLine(
        canvas: Canvas,
        article: Article,
        line: LineBox,
        theme: EditorRenderTheme,
        inlineObjectBitmapProvider: ((InlineObject, Int, Float) -> Bitmap?)? = null,
        inlineObjectFillProvider: ((InlineObject) -> Bitmap?)? = null,
        flowPage: FlowPageLayout? = null,
        styleCache: MutableMap<BlockId, BlockTextIndex> = HashMap()
    ) {
        val block = article.blocks[line.blockId] as? TextBlock ?: return
        val d = theme.density
        val regionId = line.regionKey?.removePrefix("flow:")
        val framedSpace = if (regionId != null && flowPage != null) flowPage.regionFrames[regionId] else null
        val framed = framedSpace != null && !framedSpace.isIdentity
        val framedRunGlyphs: List<FlowGlyphBox>? = if (framed) {
            val story = flowPage?.stories?.firstOrNull { st -> st.regions.any { it.id == regionId } }
            val fl = story?.flow?.lines?.firstOrNull { it.regionId == regionId && it.lineIndex == line.rowIndex }
            val run = fl?.runs?.firstOrNull { it.runIndex == line.spanIndex } ?: fl?.runs?.firstOrNull()
            run?.glyphs
        } else null
        for ((glyphIndex, g) in line.glyphs.withIndex()) {
            val fg: FlowGlyphBox? = if (framed) framedRunGlyphs?.getOrNull(glyphIndex) else null
            if (g.inlineObjectId != null) {
                val r = if (fg != null) {
                    RectF(fg.pageX, fg.pageY, fg.pageX + fg.pageWidth, fg.pageY + fg.pageHeight)
                } else {
                    RectF(g.x, line.baseline + g.ascent, g.x + g.width, line.baseline + g.descent)
                }
                val obj = block.objects.firstOrNull { it.id == g.inlineObjectId }
                // 音频/公式/分割线/折叠各自画自己的形状/底；通用 6dp 圆角底只在没有专用画法的对象上画，
                // 否则会在音频胶囊四角露出楔形阴影（看起来像长方形）。
                val genericBg = obj == null ||
                    (obj.kind != "audio" && obj.kind != "math" && obj.kind != "divider" && obj.kind != "fold")
                if (genericBg) {
                    objectPaint.color = withAlpha(theme.accentColor, 45)
                    canvas.drawRoundRect(r, 6f * d, 6f * d, objectPaint)
                }
                if (obj != null && obj.kind == "divider") {
                    drawDividerObject(canvas, r, obj, theme)
                    continue
                }
                if (obj != null && obj.kind == "math") {
                    val bmp = inlineObjectBitmapProvider?.invoke(obj, theme.textColor, theme.baseFontPx)
                    if (bmp != null) {
                        drawBitmapCenterFit(canvas, bmp, r)
                        continue
                    }
                }
                if (obj != null && obj.kind == "audio") {
                    drawAudioBar(canvas, obj, r, theme)
                    continue
                }
                if (obj != null && obj.kind == "fold") {
                    val shape = obj.payload["shape"] ?: "pill"
                    val shapeParams = obj.payload["shapeParams"].orEmpty()
                    val path = foldShapePath(r, shape, shapeParams, d)
                    objectPaint.color = withAlpha(theme.accentColor, (34 * theme.foldChipAlphaPct / 100).coerceIn(0, 255))
                    canvas.drawPath(path, objectPaint)
                    val fill = inlineObjectFillProvider?.invoke(obj)
                    if (fill != null) {
                        canvas.save()
                        canvas.clipPath(path)
                        drawBitmapCenterCrop(canvas, fill, r)
                        // 轻遮罩保证标题在任意图片上可读
                        objectPaint.color = withAlpha(theme.paperColor, 110)
                        canvas.drawRect(r, objectPaint)
                        canvas.restore()
                    }
                    // 折叠主按钮不画主题强化色气泡线框（只保留底色胶囊与主题文字）。
                    textPaint.typeface = theme.baseTypeface
                    textPaint.textSize = theme.baseFontPx * 0.82f
                    textPaint.textSkewX = 0f
                    textPaint.style = Paint.Style.FILL
                    textPaint.strokeWidth = 0f
                    textPaint.clearShadowLayer()
                    textPaint.color = theme.textColor
                    val fm = textPaint.fontMetrics
                    val baseline = r.centerY() - (fm.ascent + fm.descent) / 2f
                    val title = obj.payload["title"].orEmpty()
                    canvas.drawText(title, r.left + 10f * d, baseline, textPaint)
                    textPaint.color = withAlpha(theme.textColor, 170)
                    canvas.drawText("▾", r.right - 14f * d, baseline, textPaint)
                    continue
                }
                if (obj != null) {
                    textPaint.typeface = theme.baseTypeface
                    textPaint.textSize = theme.baseFontPx
                    textPaint.textSkewX = 0f
                    textPaint.style = Paint.Style.FILL
                    textPaint.strokeWidth = 0f
                    textPaint.clearShadowLayer()
                    textPaint.color = theme.accentColor
                    val label = obj.payload["title"]?.takeIf { it.isNotEmpty() }
                        ?: obj.payload["label"]?.takeIf { it.isNotEmpty() }
                        ?: when (obj.kind) {
                            "fold" -> "折叠"; "math" -> "公式"; "link" -> "跳转"; "audio" -> "语音"; else -> "对象"
                        }
                    val fm = textPaint.fontMetrics
                    canvas.drawText(label, r.left + 6f * d, r.centerY() - (fm.ascent + fm.descent) / 2f, textPaint)
                }
                continue
            }
            val textStart = g.from.coerceIn(0, block.text.length)
            val textEnd = g.to.coerceIn(textStart, block.text.length)
            if (textEnd <= textStart) continue
            val st = styleOf(styleCache, block, g.from)
            val glyphBase = line.baseline + g.baselineShiftY
            applyTextStyle(st, theme)
            if (st.quoteIndent > 0f && theme.quoteTextAlphaPct < 100) {
                val a = (Color.alpha(textPaint.color) * theme.quoteTextAlphaPct / 100).coerceIn(0, 255)
                textPaint.color = withAlpha(textPaint.color, a)
            }
            if (fg != null) {
                // 非默认流向（竖排/斜向/ribbon）：使用 FlowGlyphBox 页面中心/旋转角逐字定位，保持原字号/样式/画质。
                drawFramedGlyph(canvas, block.text, textStart, textEnd, g, fg, st, theme)
                continue
            }
            val pitch = g.pitchDeg
            val rotation = g.rotationDeg
            if (kotlin.math.abs(pitch) >= 0.01f || kotlin.math.abs(rotation) >= 0.01f) {
                val cx = g.x + g.width / 2f
                val cy = glyphBase + (g.ascent + g.descent) / 2f
                canvas.save()
                canvas.translate(cx, cy)
                if (kotlin.math.abs(rotation) >= 0.01f) canvas.rotate(rotation)
                if (kotlin.math.abs(pitch) >= 0.01f) {
                    glyphCamera.save()
                    // 正=朝用户（屏幕外），负=朝屏幕内；Camera 的透视矩阵围绕原点旋转。
                    glyphCamera.rotateX(pitch)
                    glyphCamera.getMatrix(glyphMatrix)
                    glyphCamera.restore()
                    canvas.concat(glyphMatrix)
                }
                canvas.drawText(block.text, textStart, textEnd, g.x - cx, glyphBase - cy, textPaint)
                canvas.restore()
            } else {
                canvas.drawText(block.text, textStart, textEnd, g.x, glyphBase, textPaint)
            }
            if (st.underline || st.strike) {
                val right = g.x + g.width
                if (st.underline) {
                    decorationPaint.color = st.underlineColor ?: textPaint.color
                    decorationPaint.strokeWidth = st.underlineWidthEm?.let {
                        (textPaint.textSize * it).coerceIn(0.5f * d, textPaint.textSize * 0.5f)
                    } ?: max(1f * d, textPaint.textSize * 0.05f)
                    val gap = st.underlineOffsetEm?.let { textPaint.textSize * it } ?: (2f * d)
                    val y = glyphBase + gap + decorationPaint.strokeWidth / 2f
                    canvas.drawLine(g.x, y, right, y, decorationPaint)
                }
                if (st.strike) {
                    decorationPaint.color = com.sideroca.shinian.core.model.TextDecorationMath.strikeColor(
                        textPaint.color, theme.strikeColor
                    )
                    decorationPaint.strokeWidth = com.sideroca.shinian.core.model.TextDecorationMath.strikeWidthPx(
                        theme.strikeWidthDp, d
                    )
                    val y = com.sideroca.shinian.core.model.TextDecorationMath.strikeY(
                        glyphBase, textPaint.textSize, theme.strikePosPct
                    )
                    canvas.drawLine(g.x, y, right, y, decorationPaint)
                }
            }
        }
    }

    /** 非默认流向逐字绘制：以 FlowGlyphBox 页面中心定位，rotationDeg（含 frame 切线）绕字中心旋转。 */
    private fun drawFramedGlyph(
        canvas: Canvas,
        srcText: String,
        textStart: Int,
        textEnd: Int,
        g: GlyphBox,
        fg: FlowGlyphBox,
        st: TextStyle,
        theme: EditorRenderTheme
    ) {
        val d = theme.density
        val cx = fg.pageCenterX
        val cy = fg.pageCenterY + g.baselineShiftY
        val fm = textPaint.fontMetrics
        val baselineRel = -(fm.ascent + fm.descent) / 2f
        val textW = textPaint.measureText(srcText, textStart, textEnd)
        val rotation = g.rotationDeg
        val pitch = g.pitchDeg
        canvas.save()
        canvas.translate(cx, cy)
        if (kotlin.math.abs(rotation) >= 0.01f) canvas.rotate(rotation)
        if (kotlin.math.abs(pitch) >= 0.01f) {
            glyphCamera.save()
            glyphCamera.rotateX(pitch)
            glyphCamera.getMatrix(glyphMatrix)
            glyphCamera.restore()
            canvas.concat(glyphMatrix)
        }
        canvas.drawText(srcText, textStart, textEnd, -textW / 2f, baselineRel, textPaint)
        if (st.underline || st.strike) {
            if (st.underline) {
                decorationPaint.color = st.underlineColor ?: textPaint.color
                decorationPaint.strokeWidth = st.underlineWidthEm?.let {
                    (textPaint.textSize * it).coerceIn(0.5f * d, textPaint.textSize * 0.5f)
                } ?: max(1f * d, textPaint.textSize * 0.05f)
                val gap = st.underlineOffsetEm?.let { textPaint.textSize * it } ?: (2f * d)
                val y = baselineRel + gap + decorationPaint.strokeWidth / 2f
                canvas.drawLine(-textW / 2f, y, textW / 2f, y, decorationPaint)
            }
            if (st.strike) {
                decorationPaint.color = com.sideroca.shinian.core.model.TextDecorationMath.strikeColor(
                    textPaint.color, theme.strikeColor
                )
                decorationPaint.strokeWidth = com.sideroca.shinian.core.model.TextDecorationMath.strikeWidthPx(
                    theme.strikeWidthDp, d
                )
                val y = com.sideroca.shinian.core.model.TextDecorationMath.strikeY(
                    baselineRel, textPaint.textSize, theme.strikePosPct
                )
                canvas.drawLine(-textW / 2f, y, textW / 2f, y, decorationPaint)
            }
        }
        canvas.restore()
    }

    /**
     * 折叠按钮形状：pill（默认胶囊）/ rect / round(corner dp) / circle / diamond /
     * parallelogram(slant) / custom(points="0,0;1,0;..." 归一化多边形)。
     */
    private fun foldShapePath(r: RectF, shape: String, params: String, d: Float): Path {
        val p = Path()
        val json = try {
            if (params.isNotBlank()) org.json.JSONObject(params) else org.json.JSONObject()
        } catch (_: Throwable) {
            org.json.JSONObject()
        }
        when (shape) {
            "rect" -> p.addRect(r, Path.Direction.CW)
            "round" -> {
                val rad = (json.optDouble("corner", 8.0).toFloat() * d)
                    .coerceIn(0f, minOf(r.width(), r.height()) / 2f)
                p.addRoundRect(r, rad, rad, Path.Direction.CW)
            }
            "circle" -> p.addOval(r, Path.Direction.CW)
            "diamond" -> {
                p.moveTo(r.centerX(), r.top)
                p.lineTo(r.right, r.centerY())
                p.lineTo(r.centerX(), r.bottom)
                p.lineTo(r.left, r.centerY())
                p.close()
            }
            "parallelogram" -> {
                val slant = json.optDouble("slant", 0.22).toFloat().coerceIn(0f, 0.5f) * r.height()
                p.moveTo(r.left + slant, r.top)
                p.lineTo(r.right, r.top)
                p.lineTo(r.right - slant, r.bottom)
                p.lineTo(r.left, r.bottom)
                p.close()
            }
            "custom" -> {
                val pts = json.optString("points", "")
                val tokens = pts.split(';', ' ').filter { it.isNotBlank() }
                var count = 0
                var first = true
                for (t in tokens) {
                    val xy = t.split(',')
                    val nx = xy.getOrNull(0)?.toFloatOrNull() ?: continue
                    val ny = xy.getOrNull(1)?.toFloatOrNull() ?: continue
                    val x = r.left + nx.coerceIn(0f, 1f) * r.width()
                    val y = r.top + ny.coerceIn(0f, 1f) * r.height()
                    if (first) { p.moveTo(x, y); first = false } else p.lineTo(x, y)
                    count++
                }
                if (count >= 3) p.close() else {
                    p.reset()
                    p.addRoundRect(r, r.height() / 2f, r.height() / 2f, Path.Direction.CW)
                }
            }
            else -> p.addRoundRect(r, r.height() / 2f, r.height() / 2f, Path.Direction.CW)
        }
        return p
    }

    private fun drawAudioBar(canvas: Canvas, obj: InlineObject, r: RectF, theme: EditorRenderTheme) {
        val d = theme.density
        val path = obj.payload["path"].orEmpty()
        val playing = path.isNotEmpty() && com.sideroca.shinian.AudioNotePlayer.isPlaying(path)
        val active = path.isNotEmpty() && com.sideroca.shinian.AudioNotePlayer.isActive(path)
        val barColors = theme.audioBarColors
            ?: AudioBarColors.defaultFor(theme.accentColor, theme.paperColor, theme.textColor)
        // 左侧留出安全边距：音频对象与前面的文字/音符不再相切；上下各留 2dp 视觉间距（放在媒体下方不再相切）。
        val padY = 2f * d
        val capsule = if (r.height() > padY * 2f + 6f * d) {
            RectF(r.left + 4f * d, r.top + padY, r.right, r.bottom - padY)
        } else RectF(r.left + 4f * d, r.top, r.right, r.bottom)
        // 胶囊底
        objectPaint.color = if (playing) barColors.bgPlaying else barColors.bgIdle
        canvas.drawRoundRect(capsule, capsule.height() / 2f, capsule.height() / 2f, objectPaint)
        mediaEdgePaint.color = if (playing) barColors.borderPlaying else barColors.borderIdle
        mediaEdgePaint.strokeWidth = d
        canvas.drawRoundRect(capsule, capsule.height() / 2f, capsule.height() / 2f, mediaEdgePaint)
        // 左侧播放/暂停圆钮
        val cy = capsule.centerY()
        val btnR = minOf(capsule.height() * 0.30f, 12f * d).coerceAtLeast(7f * d)
        val bx = capsule.left + btnR + 12f * d
        objectPaint.color = barColors.playButton
        canvas.drawCircle(bx, cy, btnR, objectPaint)
        textPaint.clearShadowLayer()
        textPaint.style = Paint.Style.FILL
        textPaint.color = barColors.playIcon
        if (playing) {
            val bw = btnR * 0.26f
            val bh = btnR * 0.62f
            canvas.drawRect(bx - bw * 1.4f, cy - bh, bx - bw * 0.3f, cy + bh, textPaint)
            canvas.drawRect(bx + bw * 0.3f, cy - bh, bx + bw * 1.4f, cy + bh, textPaint)
        } else {
            val p = android.graphics.Path()
            p.moveTo(bx - btnR * 0.22f, cy - btnR * 0.45f)
            p.lineTo(bx + btnR * 0.48f, cy)
            p.lineTo(bx - btnR * 0.22f, cy + btnR * 0.45f)
            p.close()
            canvas.drawPath(p, textPaint)
        }
        // 标题 + 时间
        val title = obj.payload["title"]?.takeIf { it.isNotBlank() } ?: "语音"
        val durPayload = obj.payload["durationMs"]?.toIntOrNull() ?: 0
        val durMs = maxOf(durPayload, if (active) com.sideroca.shinian.AudioNotePlayer.durationMs(path) else 0)
        val posMs = com.sideroca.shinian.AudioNotePlayer.displayPositionMs(path)
        fun fmt(ms: Int): String {
            val s = (ms.coerceAtLeast(0) / 1000)
            return String.format(java.util.Locale.US, "%d:%02d", s / 60, s % 60)
        }
        val durText = if (durMs > 0) fmt(durMs) else ""
        textPaint.typeface = theme.baseTypeface
        textPaint.textSize = minOf(theme.baseFontPx * 0.82f, capsule.height() * 0.38f).coerceAtLeast(9f)
        textPaint.textSkewX = 0f
        textPaint.strokeWidth = 0f
        textPaint.color = barColors.title
        val textLeft = bx + btnR + 10f * d
        val fm = textPaint.fontMetrics
        // 标题左对齐、时长右对齐同一视觉中线；标题裁剪到时长左侧，二者不再上下重叠。
        val titleBase = cy - (fm.ascent + fm.descent) / 2f
        val durSize = (textPaint.textSize * 0.82f).coerceAtLeast(8f)
        val durPaint = textPaint
        val durW = if (durText.isNotEmpty()) {
            durPaint.textSize = durSize
            durPaint.measureText(durText)
        } else 0f
        val rightPad = 10f * d
        val durLeft = (capsule.right - rightPad - durW).coerceAtLeast(textLeft)
        val titleClipRight = if (durText.isNotEmpty()) (durLeft - 6f * d).coerceAtLeast(textLeft + 4f) else capsule.right - rightPad
        textPaint.textSize = minOf(theme.baseFontPx * 0.82f, capsule.height() * 0.38f).coerceAtLeast(9f)
        canvas.save()
        canvas.clipRect(textLeft, capsule.top, titleClipRight, capsule.bottom)
        canvas.drawText(title, textLeft, titleBase, textPaint)
        canvas.restore()
        if (durText.isNotEmpty()) {
            textPaint.textSize = durSize
            textPaint.color = barColors.time
            textPaint.textAlign = Paint.Align.RIGHT
            canvas.drawText(durText, capsule.right - rightPad, titleBase, textPaint)
            textPaint.textAlign = Paint.Align.LEFT
        }
        // 进度条（底部细线）
        val trackL = textLeft
        val trackR = capsule.right - 10f * d
        val trackY = capsule.bottom - 4.5f * d
        if (trackR > trackL + 8f * d) {
            objectPaint.color = barColors.progressTrack
            canvas.drawRoundRect(RectF(trackL, trackY - 1.2f * d, trackR, trackY + 1.2f * d), d, d, objectPaint)
            val total = if (durMs > 0) durMs.toFloat() else 1f
            val frac = (posMs / total).coerceIn(0f, 1f)
            if (frac > 0f) {
                objectPaint.color = barColors.progressFill
                canvas.drawRoundRect(RectF(trackL, trackY - 1.2f * d, trackL + (trackR - trackL) * frac, trackY + 1.2f * d), d, d, objectPaint)
            }
        }
    }

    private fun applyTextStyle(st: TextStyle, theme: EditorRenderTheme) {
        val size = theme.baseFontPx * st.fontScale.coerceAtLeast(0.01f)
        textPaint.textSize = size
        textPaint.typeface = theme.typefaceProvider?.invoke(st.fontFamily) ?: theme.baseTypeface
        textPaint.textSkewX = -st.italicSkew.coerceIn(0f, 0.8f)
        textPaint.isFakeBoldText = false
        textPaint.style = Paint.Style.FILL
        textPaint.strokeWidth = 0f
        if (st.bold > 0f) {
            textPaint.style = Paint.Style.FILL_AND_STROKE
            textPaint.strokeWidth = (size * (0.045f + 0.030f * st.bold.coerceIn(0f, 1.8f))).coerceAtLeast(0.4f)
        }
        val base = st.color ?: theme.textColor
        textPaint.color = withAlpha(base, ((Color.alpha(base) * st.alpha.coerceIn(0, 255)) / 255f).toInt())
        if (st.shadow) {
            val d = theme.density
            val math = com.sideroca.shinian.core.model.TextDecorationMath
            textPaint.setShadowLayer(
                math.shadowPx(theme.shadowRadiusDp, d),
                math.shadowPx(theme.shadowDxDp, d),
                math.shadowPx(theme.shadowDyDp, d),
                math.shadowLayerColor(theme.shadowColor, theme.shadowAlphaPct)
            )
        } else {
            textPaint.clearShadowLayer()
        }
    }

    private fun drawMedia(
        canvas: Canvas,
        article: Article,
        blockId: BlockId,
        pl: MediaPlacement,
        theme: EditorRenderTheme,
        bitmap: Bitmap?
    ) {
        val d = theme.density
        val block = article.blocks[blockId]
        mediaPaint.color = theme.mediaPlaceholderColor
        mediaEdgePaint.strokeWidth = 1.2f * d
        mediaEdgePaint.color = withAlpha(theme.accentColor, 65)
        val occ = MediaGeometry.occupancyBox(pl)
        val disp = MediaGeometry.displayBox(pl)
        val rect = RectF(disp.left, disp.top, disp.right, disp.bottom)
        // 与编排/命中同一份页内轮廓：包含显示框、旋转、visualRotationScale、裁进占位框。
        val pagePath = MediaShapeRender.footprintPagePath(pl)
        if (bitmap != null) {
            canvas.save()
            canvas.clipPath(pagePath)
            val fit = MediaGeometry.visualRotationScale(pl)
            if (kotlin.math.abs(fit - 1f) > 0.001f || kotlin.math.abs(pl.rotationDeg) > 0.001f) {
                canvas.save()
                canvas.translate(occ.centerX, occ.centerY)
                canvas.scale(fit, fit)
                canvas.rotate(pl.rotationDeg)
                canvas.translate(-occ.centerX, -occ.centerY)
                drawBitmapCenterCrop(canvas, bitmap, rect)
                canvas.restore()
            } else {
                drawBitmapCenterCrop(canvas, bitmap, rect)
            }
            canvas.restore()
        } else {
            canvas.drawPath(pagePath, mediaPaint)
            val kindLabel = when ((block as? MediaBlock)?.kind) {
                MediaKind.VIDEO -> "视频"
                MediaKind.GIF -> "动态图"
                MediaKind.AUDIO -> "音频"
                else -> "图片"
            }
            textPaint.typeface = theme.baseTypeface
            textPaint.textSize = 11f * d
            textPaint.textSkewX = 0f
            textPaint.style = Paint.Style.FILL
            textPaint.strokeWidth = 0f
            textPaint.clearShadowLayer()
            textPaint.color = theme.accentColor
            textPaint.textAlign = Paint.Align.CENTER
            val fm = textPaint.fontMetrics
            canvas.drawText(kindLabel, occ.centerX, occ.centerY - (fm.ascent + fm.descent) / 2f, textPaint)
            textPaint.textAlign = Paint.Align.LEFT
        }
        canvas.drawPath(pagePath, mediaEdgePaint)
    }

    /** 显示形状裁切 + BitmapShader 居中裁剪（cover）绘制，不拉伸画面。 */
    private fun drawBitmapShapeShader(canvas: Canvas, bmp: Bitmap, dst: RectF, pl: MediaPlacement) {
        val bw = bmp.width.toFloat()
        val bh = bmp.height.toFloat()
        if (bw <= 0f || bh <= 0f || dst.width() <= 0f || dst.height() <= 0f) return
        val scale = maxOf(dst.width() / bw, dst.height() / bh)
        val drawW = bw * scale
        val drawH = bh * scale
        val left = dst.left + (dst.width() - drawW) / 2f
        val top = dst.top + (dst.height() - drawH) / 2f
        val shader = BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        val m = Matrix()
        m.setScale(scale, scale)
        m.postTranslate(left, top)
        shader.setLocalMatrix(m)
        bitmapPaint.shader = shader
        val path = MediaShapeRender.pathFor(pl, dst)
        canvas.drawPath(path, bitmapPaint)
        bitmapPaint.shader = null
    }

    private fun drawBitmapCenterFit(canvas: Canvas, bmp: Bitmap, dst: RectF) {
        val bw = bmp.width.toFloat()
        val bh = bmp.height.toFloat()
        if (bw <= 0f || bh <= 0f) return
        val scale = minOf(dst.width() / bw, dst.height() / bh)
        val w = bw * scale
        val h = bh * scale
        val left = dst.left + (dst.width() - w) / 2f
        val top = dst.top + (dst.height() - h) / 2f
        canvas.drawBitmap(bmp, null, RectF(left, top, left + w, top + h), bitmapPaint)
    }

    /** 按形状裁切后等比填满，不拉伸画面。 */
    private fun drawBitmapCenterCrop(canvas: Canvas, bmp: Bitmap, dst: RectF) {
        val bw = bmp.width.toFloat()
        val bh = bmp.height.toFloat()
        if (bw <= 0f || bh <= 0f || dst.width() <= 0f || dst.height() <= 0f) return
        val scale = maxOf(dst.width() / bw, dst.height() / bh)
        val srcW = dst.width() / scale
        val srcH = dst.height() / scale
        val left = (bw - srcW) / 2f
        val top = (bh - srcH) / 2f
        val src = android.graphics.Rect(
            left.toInt(), top.toInt(),
            (left + srcW).toInt().coerceAtMost(bmp.width),
            (top + srcH).toInt().coerceAtMost(bmp.height)
        )
        canvas.drawBitmap(bmp, src, dst, bitmapPaint)
    }

    private fun drawComposing(canvas: Canvas, composingText: String, x: Float, top: Float, theme: EditorRenderTheme) {
        val d = theme.density
        textPaint.typeface = theme.baseTypeface
        textPaint.textSize = theme.baseFontPx
        textPaint.textSkewX = 0f
        textPaint.style = Paint.Style.FILL
        textPaint.strokeWidth = 0f
        textPaint.clearShadowLayer()
        textPaint.color = theme.accentColor
        val fm = textPaint.fontMetrics
        val baseline = top - fm.ascent
        canvas.drawText(composingText, x, baseline, textPaint)
        val w = textPaint.measureText(composingText)
        caretPaint.color = theme.caretColor
        canvas.drawRect(x, baseline + 2f * d, x + w, baseline + 3f * d, caretPaint)
    }

    private fun withAlpha(color: Int, alpha: Int): Int =
        (color and 0x00FFFFFF) or (alpha.coerceIn(0, 255) shl 24)
}

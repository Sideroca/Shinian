package com.sideroca.shinian

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.Selection
import android.text.Spanned
import android.text.TextPaint
import android.text.TextWatcher
import android.util.AttributeSet
import android.util.TypedValue
import android.view.MotionEvent
import android.view.ViewConfiguration
import androidx.appcompat.widget.AppCompatEditText
import kotlin.math.max
import kotlin.math.min

/**
 * B 方案编辑器第一版：继承原生 EditText 保留 Editable + 中文输入法/InputConnection，
 * 但绘制、命中、光标、选区全部改由 FlowLayout 行表驱动（不再让原生单栏 Layout 决定排版）。
 * 目前先支持：普通文字、span 样式、行内/左右/居中浮动图片、混排字号、回车语义、分页符。
 */
class FlowEditorView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : AppCompatEditText(context, attrs) {

    /** 点中图片/GIF 等媒体元素（传回给 Activity 弹大小/排布/删除面板）。 */
    var onElementTap: ((FlowElementSpan) -> Unit)? = null
    var onElementLongPress: ((FlowElementSpan) -> Unit)? = null
    var onElementResized: ((FlowElementSpan) -> Unit)? = null
    var onReplacementTap: ((android.text.style.ReplacementSpan) -> Unit)? = null
    /** 长按选词/拖动选区把手松手后回调（Activity 弹复制/分享/改尺寸菜单）。 */
    var onSelectionSettled: (() -> Unit)? = null
    /** 选区变化回调（用于收起旧菜单/刷新状态）。 */
    var onSelectionChangedCallback: (() -> Unit)? = null
    /** 边缘翻页回调：true=下一页（右边缘向内滑），false=上一页（左边缘向内滑）。 */
    var onPageTurn: ((Boolean) -> Unit)? = null
    /** 自定义光标图案（火把/导入图）与热点；null=细线 */
    var caretDrawable: android.graphics.drawable.Drawable? = null
    var caretHotspot: Float = 0.5f
    var suppressBurnFx = false

    /** 当前显示的页（0-based）；每页独立显示，页内仍可上下滚动。 */
    var visiblePage: Int = 0
        private set

    var baseFontPx: Float = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_SP, 18f, resources.displayMetrics
    )
        set(v) { field = v; rebuildHelpers(); requestLayout(); invalidate() }

    var flowLineSpacing: Float = 1f
        set(v) { field = v; invalidateLayout(); requestLayout(); invalidate() }

    var pageGapPx: Float = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, 18f, resources.displayMetrics
    )

    private val density = resources.displayMetrics.density
    private val basePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        isSubpixelText = true
    }
    private lateinit var measurer: AndroidFlowMeasurer
    private lateinit var flowLayout: FlowLayout
    private lateinit var painter: FlowTextPainter
    private var cached: FlowLayout.Result? = null
    private var cacheText: Spanned? = null
    private var cacheWidth: Int = -1
    private var cacheFontHash: Int = 0
    private var measureWidthPx: Int = 0

    private val cursorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF2B6FD6.toInt()
        strokeWidth = dp(1.6f)
        strokeCap = Paint.Cap.ROUND
    }
    private val selectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x334A90E2
        style = Paint.Style.FILL
    }
    private val burnFx = BurnFx(this)
    private var pendingBurn: Pair<String, List<BurnFx.GlyphPos>>? = null
    private val pageLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x22000000
        strokeWidth = dp(1f)
    }

    private var caretShown = true
    private val caretHandler = Handler(Looper.getMainLooper())
    private val blinkRunnable = object : Runnable {
        override fun run() {
            caretShown = !caretShown
            invalidate()
            if (isFocused && Selection.getSelectionStart(text) == Selection.getSelectionEnd(text)) {
                caretHandler.postDelayed(this, 520L)
            } else {
                caretShown = true
            }
        }
    }

    private var downX = 0f
    private var downY = 0f
    private var draggingSelection = false
    private var draggingHandle = 0 // 0=无 1=选区起点把手 2=选区终点把手
    private var fixedSelectionOffset = -1
    private var longPressSelecting = false
    private var selectionAnchor = -1
    private var pressedElement: FlowElementSpan? = null
    private var pressedReplacement: android.text.style.ReplacementSpan? = null
    private var elementPressOffset = -1
    private var pageSwipeNext: Boolean? = null
    private var pageSwipeFired = false
    private var selectedElement: FlowElementSpan? = null
    private var pinching = false
    private var pinchElement: FlowElementSpan? = null
    private var pinchBaseWidth = 0f
    private var pinchStartDist = 0f
    private var consumeUpAfterPinch = false
    private val elementBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF2B6FD6.toInt()
        style = Paint.Style.STROKE
        strokeWidth = dp(1.6f)
    }
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val longPressHandler = Handler(Looper.getMainLooper())
    private var longPressRunnable: Runnable? = null

    init {
        setWillNotDraw(false)
        isFocusable = true
        isFocusableInTouchMode = true
        isSingleLine = false
        inputType = android.text.InputType.TYPE_CLASS_TEXT or
            android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or
            android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        gravity = android.view.Gravity.TOP or android.view.Gravity.START
        // 默认字体跟随设置；由调用方也可覆盖 typeface
        basePaint.typeface = try { Fonts.typeface(context, Settings.editorFont()) } catch (_: Throwable) { Typeface.DEFAULT }
        typeface = basePaint.typeface
        basePaint.color = try { Themes.color(context, R.attr.cInk) } catch (_: Throwable) { Color.BLACK }
        rebuildHelpers()
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {
                if (suppressBurnFx || s == null) return
                if (count > after && count <= 60 && start >= 0 && start + count <= s.length) {
                    try {
                        val res = buildLayout()
                        if (res != null) {
                            val items = ArrayList<BurnFx.GlyphPos>()
                            val end = minOf(start + count, start + 12)
                            for (off in start until end) {
                                val c = res.caretAt(off) ?: continue
                                if (c.pageIndex != visiblePage) continue
                                var scale = 1f
                                if (s is Spanned) {
                                    val spans = s.getSpans(off, (off + 1).coerceAtMost(s.length), android.text.style.RelativeSizeSpan::class.java)
                                    for (sp in spans) scale *= sp.sizeChange
                                }
                                val size = baseFontPx * scale.coerceIn(0.3f, 4f)
                                val cx = paddingLeft + c.x
                                val cy = paddingTop + c.top + (c.bottom - c.top) / 2f
                                items.add(BurnFx.GlyphPos(cx, cy, size))
                            }
                            if (items.isNotEmpty()) {
                                pendingBurn = s.subSequence(start, (start + items.size).coerceAtMost(s.length)).toString() to items
                            }
                        }
                    } catch (_: Throwable) {
                    }
                }
            }
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                invalidateLayout()
                val pb = pendingBurn
                pendingBurn = null
                if (pb != null && !suppressBurnFx) {
                    burnFx.fireAt(pb.first, pb.second)
                }
            }
            override fun afterTextChanged(s: Editable?) {
                invalidateLayout()
                applyParagraphGaps()
                requestLayout()
                invalidate()
            }
        })
    }

    private fun rebuildHelpers() {
        basePaint.textSize = baseFontPx
        measurer = AndroidFlowMeasurer(basePaint, baseFontPx)
        flowLayout = FlowLayout(measurer)
        painter = FlowTextPainter(basePaint, baseFontPx)
        cacheFontHash = basePaint.typeface?.hashCode() ?: 0
        invalidateLayout()
    }

    private fun invalidateLayout() {
        cached = null
        cacheText = null
        cacheWidth = -1
    }

    private fun contentWidthPx(): Int {
        val hostW = if (width > 0) width else measureWidthPx
        return (hostW - compoundPaddingLeft - compoundPaddingRight).coerceAtLeast(1)
    }

    private fun buildLayout(): FlowLayout.Result? {
        val t = text ?: return null
        val w = contentWidthPx()
        if (w <= 1) return null
        val cur = cached
        if (cur != null && cacheText === t && cacheWidth == w && cacheFontHash == (basePaint.typeface?.hashCode() ?: 0)) {
            return cur
        }
        val cfg = FlowLayout.Config(
            contentWidth = w.toFloat(),
            baseFontPx = baseFontPx,
            lineSpacingMultiplier = flowLineSpacing
        )
        val res = flowLayout.layout(t, cfg)
        cached = res
        cacheText = t
        cacheWidth = w
        cacheFontHash = basePaint.typeface?.hashCode() ?: 0
        return res
    }

    private fun currentPageIndex(res: FlowLayout.Result): Int =
        visiblePage.coerceIn(0, (res.pages.size - 1).coerceAtLeast(0))

    fun pageCount(): Int {
        val res = buildLayout() ?: return 1
        return res.pages.size.coerceAtLeast(1)
    }

    fun setVisiblePage(index: Int) {
        val count = pageCount()
        val v = index.coerceIn(0, count - 1)
        if (v != visiblePage) {
            visiblePage = v
            invalidateLayout()
            requestLayout()
            invalidate()
        }
    }

    /** 把当前选区/光标所在的页显示出来（打开笔记、撤销、插入分页后调用）。 */
    fun revealSelection() {
        val res = buildLayout() ?: return
        val t = text ?: return
        val a = Selection.getSelectionStart(t)
        if (a < 0) return
        val caret = res.caretAt(a) ?: return
        if (caret.pageIndex != visiblePage) {
            visiblePage = caret.pageIndex.coerceIn(0, res.pages.lastIndex.coerceAtLeast(0))
            requestLayout()
            invalidate()
        }
    }

    private fun desiredContentHeight(): Float {
        val res = buildLayout() ?: return baseFontPx * 2f
        val page = res.pages.getOrNull(currentPageIndex(res)) ?: return baseFontPx * 2f
        return paddingTop + page.height + paddingBottom
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        if (measureWidthPx != w) {
            measureWidthPx = w
            invalidateLayout()
        }
        val desiredH = desiredContentHeight()
        val hMode = MeasureSpec.getMode(heightMeasureSpec)
        val h = when (hMode) {
            MeasureSpec.EXACTLY -> MeasureSpec.getSize(heightMeasureSpec)
            MeasureSpec.AT_MOST -> min(desiredH.toInt(), MeasureSpec.getSize(heightMeasureSpec))
            else -> desiredH.toInt()
        }
        setMeasuredDimension(w, max(h, paddingTop + paddingBottom + (baseFontPx * 2f).toInt()))
    }

    override fun onDraw(canvas: Canvas) {
        val res = buildLayout()
        if (res == null) {
            super.onDraw(canvas)
            return
        }
        val t = text ?: return
        val idx = currentPageIndex(res)
        val page = res.pages[idx]
        canvas.save()
        canvas.translate(paddingLeft.toFloat(), paddingTop.toFloat())
        canvas.clipRect(0f, 0f, contentWidthPx().toFloat(), page.height + 1f)
        drawPaperBackdrops(canvas, page, t)
        drawSelection(canvas, res, page, idx, t)
        painter.drawPage(canvas, res, page)
        drawElementSelection(canvas, res, page)
        drawSelectionHandles(canvas, res, page, idx, t)
        drawCaret(canvas, res, page, idx, t)
        canvas.restore()
        if (burnFx.draw(canvas)) postInvalidateOnAnimation()
    }



    fun selectElement(e: FlowElementSpan?) {
        selectedElement = e
        invalidate()
    }

    fun clearElementSelection() {
        selectedElement = null
        invalidate()
    }

    private fun elementRect(res: FlowLayout.Result, page: FlowLayout.Page, e: FlowElementSpan): android.graphics.RectF? {
        for (pl in page.placements) {
            if (pl.element === e) {
                return android.graphics.RectF(pl.x, pl.y, pl.x + pl.width, pl.y + pl.height)
            }
        }
        for (row in page.rows) {
            for (g in row.glyphs) {
                if (g.element === e) {
                    return android.graphics.RectF(
                        g.x, row.baseline + g.ascent,
                        g.x + g.width, row.baseline + g.descent
                    )
                }
            }
        }
        return null
    }

    private fun drawElementSelection(canvas: Canvas, res: FlowLayout.Result, page: FlowLayout.Page) {
        val e = selectedElement ?: return
        val r = elementRect(res, page, e) ?: return
        r.inset(-dp(4f), -dp(4f))
        val rad = dp(6f)
        canvas.drawRoundRect(r, rad, rad, elementBorderPaint)
    }

    private fun pointerDistance(event: MotionEvent): Float {
        if (event.pointerCount < 2) return 0f
        val dx = event.getX(0) - event.getX(1)
        val dy = event.getY(0) - event.getY(1)
        return kotlin.math.hypot(dx.toDouble(), dy.toDouble()).toFloat()
    }
    private fun drawPaperBackdrops(canvas: Canvas, page: FlowLayout.Page, t: Spanned) {
        val d = density
        val from = page.startOffset.coerceIn(0, t.length)
        val to = page.endOffset.coerceIn(0, t.length)
        if (to <= from) return
        val spans = t.getSpans(from, to, PaperBackdropSpan::class.java)
        if (spans.isEmpty()) return
        for (sp in spans) {
            val s = t.getSpanStart(sp); val e = t.getSpanEnd(sp)
            if (e <= from || s >= to) continue
            var left = Float.MAX_VALUE; var top = Float.MAX_VALUE
            var right = -Float.MAX_VALUE; var bottom = -Float.MAX_VALUE
            for (row in page.rows) {
                for (g in row.glyphs) {
                    if (g.to <= s || g.from >= e) continue
                    val gl = g.x
                    val gr = g.x + max(g.width, 1f)
                    val gt = row.y
                    val gb = row.y + row.height
                    if (gl < left) left = gl
                    if (gr > right) right = gr
                    if (gt < top) top = gt
                    if (gb > bottom) bottom = gb
                }
            }
            if (right > left && bottom > top) {
                PaperBackdropPainter.drawFeathered(
                    canvas, android.graphics.RectF(left, top, right, bottom),
                    sp.color, 220, sp.heightPct, d
                )
            }
        }
    }

    /** 给选区所在自然段加/去掉引用（竖线+留白+引用灰）。 */
    fun toggleQuote() {
        val t = text ?: return
        val (a0, b0) = selectedRange()
        if (a0 >= b0) return
        var a = a0
        while (a > 0 && t[a - 1] != '\n') a--
        var b = b0
        while (b < t.length && t[b] != '\n') b++
        if (b < t.length && t[b] == '\n') b++
        val existing = t.getSpans(a, b, QuoteBarSpan::class.java)
        if (existing.isNotEmpty()) {
            existing.forEach { t.removeSpan(it) }
            t.getSpans(a, b, QuoteTextSpan::class.java).forEach { t.removeSpan(it) }
            t.getSpans(a, b, android.text.style.ForegroundColorSpan::class.java)
                .filter { it.foregroundColor == RichText.QUOTE_TEXT }
                .forEach { t.removeSpan(it) }
        } else {
            t.setSpan(QuoteBarSpan(dp(4f).toInt(), RichText.QUOTE_BAR), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            t.setSpan(
                QuoteTextSpan(), a, b,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE or (0x10 shl 16)
            )
        }
        refreshFlowLayout()
    }

    /** 按设置页的段落间距，给每个换行符挂 ParagraphGapSpan（只影响回车换行处）。 */
    fun applyParagraphGaps() {
        val t = text ?: return
        t.getSpans(0, t.length, ParagraphGapSpan::class.java).forEach { t.removeSpan(it) }
        val v = try { Settings.paraGap() } catch (_: Throwable) { 50 }
        val unit = baseFontPx * flowLineSpacing
        val extra = (((v - 50) / 50f) * unit * 0.50f).toInt()
        if (extra == 0) return
        for (i in 0 until t.length) {
            if (t[i] == '\n') {
                t.setSpan(ParagraphGapSpan(extra), i, i + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
    }

    private fun glyphRectsForSelection(
        res: FlowLayout.Result, page: FlowLayout.Page, selStart: Int, selEnd: Int,
        emit: (Float, Float, Float, Float) -> Unit
    ) {
        for (row in page.rows) {
            for (g in row.glyphs) {
                if (g.to <= selStart || g.from >= selEnd) continue
                val left = g.x
                val right = g.x + max(g.width, baseFontPx * 0.25f)
                emit(left, row.y + dp(1f), right, row.y + row.height - dp(1f))
            }
        }
    }

    private fun drawSelection(
        canvas: Canvas, res: FlowLayout.Result, page: FlowLayout.Page,
        pageIndex: Int, t: Spanned
    ) {
        val a = Selection.getSelectionStart(t)
        val b = Selection.getSelectionEnd(t)
        if (a < 0 || b < 0 || a == b) return
        val s = min(a, b); val e = max(a, b)
        glyphRectsForSelection(res, page, s, e) { l, tp, r, bt ->
            canvas.drawRect(l, tp, r, bt, selectionPaint)
        }
        // 浮动/块级媒体占位符在选区里也一起高亮
        for (pl in page.placements) {
            if (pl.offset in s until e) {
                val rr = android.graphics.RectF(pl.x, pl.y, pl.x + pl.width, pl.y + pl.height)
                canvas.drawRoundRect(rr, dp(4f), dp(4f), selectionPaint)
            }
        }
        // 选区只包含一个媒体占位符：再画一圈选中边框，提示它现在是“被选中的视频/图片”
        val only = selectedMediaOnly(s, e, t)
        if (only != null) {
            val rr = elementRect(res, page, only)
            if (rr != null) {
                rr.inset(-dp(4f), -dp(4f))
                canvas.drawRoundRect(rr, dp(6f), dp(6f), elementBorderPaint)
            }
        }
    }

    /** 当前选区是否只包含一个媒体占位符（允许两端/中间夹空白或换行；有可见文字就返回 null）。 */
    fun selectedMediaOnly(): FlowElementSpan? {
        val t = text ?: return null
        val (a, b) = selectedRange()
        return selectedMediaOnly(a, b, t)
    }

    private fun selectedMediaOnly(a: Int, b: Int, t: Spanned): FlowElementSpan? {
        if (b <= a) return null
        var found: FlowElementSpan? = null
        var i = a
        while (i < b) {
            val ch = t[i]
            if (ch == Doc.PH) {
                val spans = t.getSpans(i, (i + 1).coerceAtMost(t.length), FlowElementSpan::class.java)
                val e = spans.firstOrNull { t.getSpanStart(it) <= i && i < t.getSpanEnd(it) } ?: return null
                if (found != null && found !== e) return null
                found = e
                i = t.getSpanEnd(e).coerceAtLeast(i + 1)
            } else if (ch == '\n' || ch == ' ' || ch == '\t' || ch == '\u200B') {
                i++
            } else {
                return null
            }
        }
        val e = found ?: return null
        val ss = t.getSpanStart(e)
        val se = t.getSpanEnd(e)
        return if (ss >= a && se <= b) e else null
    }

    private data class HandlePoint(val x: Float, val y: Float, val offset: Int)

    private fun selectionHandlePoints(
        res: FlowLayout.Result, pageIndex: Int, t: Spanned
    ): Pair<HandlePoint, HandlePoint>? {
        val a = Selection.getSelectionStart(t)
        val b = Selection.getSelectionEnd(t)
        if (a < 0 || b < 0 || a == b) return null
        val s = min(a, b); val e = max(a, b)
        val cs = res.caretAt(s) ?: return null
        val ce = res.caretAt(e) ?: return null
        if (cs.pageIndex != pageIndex || ce.pageIndex != pageIndex) return null
        // 起点把手在行顶、终点把手在行底，方便区分
        return HandlePoint(
            paddingLeft + cs.x, paddingTop + cs.top - dp(1f), s
        ) to HandlePoint(
            paddingLeft + ce.x, paddingTop + ce.bottom + dp(1f), e
        )
    }

    private fun drawSelectionHandles(
        canvas: Canvas, res: FlowLayout.Result, page: FlowLayout.Page,
        pageIndex: Int, t: Spanned
    ) {
        val a = Selection.getSelectionStart(t)
        val b = Selection.getSelectionEnd(t)
        if (a < 0 || b < 0 || a == b) return
        val s = min(a, b); val e = max(a, b)
        val cs = res.caretAt(s) ?: return
        val ce = res.caretAt(e) ?: return
        if (cs.pageIndex != pageIndex || ce.pageIndex != pageIndex) return
        val r = dp(5f)
        // 起点：行顶圆点
        cursorPaint.strokeWidth = dp(1.6f)
        canvas.drawLine(cs.x, cs.top, cs.x, cs.top + dp(8f), cursorPaint)
        canvas.drawCircle(cs.x, cs.top - dp(1f), r, cursorPaint)
        // 终点：行底圆点
        canvas.drawLine(ce.x, ce.bottom - dp(8f), ce.x, ce.bottom, cursorPaint)
        canvas.drawCircle(ce.x, ce.bottom + dp(1f), r, cursorPaint)
    }

    private fun hitSelectionHandle(x: Float, y: Float): Int {
        val res = buildLayout() ?: return 0
        val t = text ?: return 0
        val idx = currentPageIndex(res)
        val (p1, p2) = selectionHandlePoints(res, idx, t) ?: return 0
        val r = dp(18f)
        val d1 = kotlin.math.hypot((x - p1.x).toDouble(), (y - p1.y).toDouble()).toFloat()
        val d2 = kotlin.math.hypot((x - p2.x).toDouble(), (y - p2.y).toDouble()).toFloat()
        return when {
            d1 <= r && d1 <= d2 -> 1
            d2 <= r -> 2
            else -> 0
        }
    }

    private fun offsetAtForSelection(x: Float, y: Float): Int? {
        val res = buildLayout() ?: return null
        val idx = currentPageIndex(res)
        val page = res.pages.getOrNull(idx) ?: return null
        val px = x - paddingLeft
        val py = y - paddingTop
        // 拖把手经过浮动媒体时吸附到占位符前/后边界
        val pl = page.placements.firstOrNull {
            px >= it.x - dp(8f) && px <= it.x + it.width + dp(8f) &&
                py >= it.y - dp(8f) && py <= it.y + it.height + dp(8f)
        }
        if (pl != null) return if (px < pl.x + pl.width / 2f) pl.offset else pl.offset + 1
        return res.offsetAt(idx, px, py)
    }

    private fun drawCaret(
        canvas: Canvas, res: FlowLayout.Result, page: FlowLayout.Page,
        pageIndex: Int, t: Spanned
    ) {
        if (!isFocused) return
        val a = Selection.getSelectionStart(t)
        val b = Selection.getSelectionEnd(t)
        if (a < 0 || a != b || !caretShown) return
        val caret = res.caretAt(a) ?: return
        if (caret.pageIndex != pageIndex) return
        val x = caret.x
        var top = caret.top + dp(2f)
        var bottom = caret.bottom - dp(2f)
        // 兜底：光标高度永远不超过基准文字行高（即使行内媒体撑高了行/行表返回异常）
        val fm = basePaint.fontMetrics
        val maxCaretH = ((fm.descent - fm.ascent) * flowLineSpacing.coerceAtLeast(1f) + dp(2f))
            .coerceAtLeast(baseFontPx * 1.1f)
        if (bottom - top > maxCaretH || bottom <= top) {
            val baseline = caret.row.baseline
            top = (baseline + fm.ascent + dp(1f))
            bottom = (baseline + fm.descent - dp(1f))
            if (bottom <= top) bottom = top + baseFontPx
        }
        val cd = caretDrawable
        if (cd != null && cd.intrinsicHeight > 0) {
            val h = (bottom - top).coerceAtLeast(dp(12f))
            val scale = h / cd.intrinsicHeight
            val w = (cd.intrinsicWidth * scale).coerceAtLeast(dp(1.2f))
            var left = x - w * caretHotspot.coerceIn(0f, 1f)
            val minLeft = 0f
            val maxLeft = (contentWidthPx() - w).coerceAtLeast(minLeft)
            left = left.coerceIn(minLeft, maxLeft)
            cd.setBounds(
                (left + 0f).toInt(), top.toInt(),
                (left + w).toInt(), (top + h).toInt()
            )
            cd.alpha = 235
            cd.draw(canvas)
        } else {
            canvas.drawLine(x, top, x, max(bottom, top + 1f), cursorPaint)
        }
    }

    /**
     * 点在最后一个浮动媒体的下方空白区（而没有走到媒体矩形上）：
     * 相当于用户想直接从视频下方另起一块地方写；补足换行直到末尾光标落到视频下沿之外，
     * 然后把光标放到末尾。这样点击视频下方就能把光标移到视频下方，而不是永远停在视频旁边第一行。
     */
    private fun clickBelowTrailingFloat(viewY: Float): Boolean {
        val res = buildLayout() ?: return false
        val idx = currentPageIndex(res)
        val page = res.pages.getOrNull(idx) ?: return false
        if (page.placements.isEmpty()) return false
        val localY = viewY - paddingTop
        val lastRowBottom = page.rows.lastOrNull()?.let { it.y + it.height } ?: 0f
        val maxPlBottom = page.placements.maxOfOrNull { it.y + it.height } ?: 0f
        // 仅当浮动媒体比末尾文字行更靠下，且点确实在媒体下沿之外才处理
        if (lastRowBottom >= maxPlBottom - dp(1f)) return false
        if (localY < maxPlBottom - dp(2f)) return false
        val t = text ?: return false
        var guard = 0
        while (guard++ < 80) {
            val rr = buildLayout() ?: break
            val pg = rr.pages.getOrNull(currentPageIndex(rr)) ?: break
            val lb = pg.rows.lastOrNull()?.let { it.y + it.height } ?: 0f
            if (lb >= maxPlBottom - 0.5f) break
            t.insert(t.length, "\n")
        }
        if (t.isEmpty()) return false
        Selection.setSelection(t, t.length)
        refreshFlowLayout()
        invalidate()
        showKeyboard()
        post { bringCursorIntoView() }
        return true
    }

    private fun offsetAtView(x: Float, y: Float): Int? {
        val res = buildLayout() ?: return null
        val idx = currentPageIndex(res)
        val page = res.pages[idx]
        val localY = (y - paddingTop).coerceIn(0f, page.height)
        return res.offsetAt(idx, x - paddingLeft, localY)
    }

    private fun elementAtView(x: Float, y: Float): FlowElementSpan? {
        val res = buildLayout() ?: return null
        val idx = currentPageIndex(res)
        val page = res.pages[idx]
        val px = x - paddingLeft
        val py = y - paddingTop
        if (px < -dp(12f) || py < -dp(12f) || px > contentWidthPx() + dp(12f) || py > page.height + dp(12f)) return null
        val pad = dp(6f)
        for (pl in page.placements) {
            if (px >= pl.x - pad && px <= pl.x + pl.width + pad &&
                py >= pl.y - pad && py <= pl.y + pl.height + pad) {
                return pl.element
            }
        }
        for (row in page.rows) {
            for (g in row.glyphs) {
                val e = g.element ?: continue
                val top = row.baseline + g.ascent
                val bottom = row.baseline + g.descent
                if (px >= g.x - pad && px <= g.x + g.width + pad &&
                    py >= top - pad && py <= bottom + pad) return e
            }
        }
        return null
    }

    private fun replacementAtView(x: Float, y: Float): android.text.style.ReplacementSpan? {
        val res = buildLayout() ?: return null
        val idx = currentPageIndex(res)
        val page = res.pages[idx]
        val px = x - paddingLeft
        val py = y - paddingTop
        if (px < -dp(8f) || py < -dp(8f) || px > contentWidthPx() + dp(8f) || py > page.height + dp(8f)) return null
        val pad = dp(4f)
        for (row in page.rows) {
            for (g in row.glyphs) {
                val rep = g.replacement ?: continue
                val top = row.baseline + g.ascent
                val bottom = row.baseline + g.descent
                if (px >= g.x - pad && px <= g.x + g.width + pad &&
                    py >= top - pad && py <= bottom + pad) return rep
            }
        }
        return null
    }

    private fun cancelFlowLongPress() {
        longPressRunnable?.let { longPressHandler.removeCallbacks(it) }
        longPressRunnable = null
    }

    private fun wordRangeAt(t: android.text.Editable, offset: Int): Pair<Int, Int> {
        if (t.isEmpty()) return 0 to 0
        val o = offset.coerceIn(0, t.length)
        return try {
            val bi = android.icu.text.BreakIterator.getWordInstance(java.util.Locale.getDefault())
            bi.setText(t.toString())
            var start = if (o >= t.length) bi.preceding(t.length) else if (bi.isBoundary(o)) o else bi.preceding(o)
            var end = bi.following(start)
            if (start < 0) start = 0
            if (end <= start) end = (start + 1).coerceAtMost(t.length)
            start to end
        } catch (_: Throwable) {
            val i = o.coerceAtMost((t.length - 1).coerceAtLeast(0))
            i to (i + 1).coerceAtMost(t.length)
        }
    }

    private fun showKeyboard() {
        try {
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
            imm.showSoftInput(this, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
        } catch (_: Throwable) {
        }
    }

    private fun bringCursorIntoView() {
        if (!isAttachedToWindow) return
        val res = buildLayout() ?: return
        val t = text ?: return
        val a = Selection.getSelectionStart(t)
        if (a < 0) return
        val caret = res.caretAt(a) ?: return
        if (caret.pageIndex !in res.pages.indices) return
        if (caret.pageIndex != visiblePage) {
            visiblePage = caret.pageIndex
            requestLayout()
        }
        val yTop = paddingTop + caret.top - baseFontPx
        val yBottom = paddingTop + caret.bottom + baseFontPx
        val left = paddingLeft + caret.x - baseFontPx * 2
        val rect = android.graphics.Rect(
            left.toInt(), yTop.toInt(), (left + baseFontPx * 4).toInt(), yBottom.toInt()
        )
        requestRectangleOnScreen(rect, true)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x; downY = event.y
                draggingSelection = false
                longPressSelecting = false
                selectionAnchor = -1
                pageSwipeNext = null
                pageSwipeFired = false
                pinching = false
                pinchElement = null
                consumeUpAfterPinch = false
                draggingHandle = 0
                fixedSelectionOffset = -1
                val handleHit = hitSelectionHandle(event.x, event.y)
                if (handleHit != 0) {
                    val t = text
                    val (sa, sb) = selectedRange()
                    if (t != null && sb > sa) {
                        fixedSelectionOffset = if (handleHit == 1) sb else sa
                        draggingHandle = handleHit
                        draggingSelection = true
                        requestFocus()
                        cancelFlowLongPress()
                        parent?.requestDisallowInterceptTouchEvent(true)
                        return true
                    }
                }
                val edge = dp(28f)
                if (event.x >= width - edge) pageSwipeNext = true
                else if (event.x <= edge) pageSwipeNext = false
                if (pageSwipeNext != null) {
                    requestFocus()
                    cancelFlowLongPress()
                    return true
                }
                requestFocus()
                cancelFlowLongPress()
                val pressed = elementAtView(event.x, event.y)
                pressedElement = pressed
                if (pressed != null) {
                    selectedElement = pressed
                    invalidate()
                    // 点媒体：由 Activity 打开大小/排布/删除面板；长按也打开
                    val r = Runnable {
                        if (pressedElement === pressed) {
                            selectedElement = pressed
                            invalidate()
                            onElementLongPress?.invoke(pressed)
                        }
                    }
                    longPressRunnable = r
                    longPressHandler.postDelayed(r, 420L)
                    return true
                }
                val rep = replacementAtView(event.x, event.y)
                pressedReplacement = rep
                if (rep != null) return true
                selectedElement = null
                val startOffset = offsetAtView(event.x, event.y)
                val r = Runnable {
                    if (longPressSelecting || draggingSelection) return@Runnable
                    val t = text ?: return@Runnable
                    val off = startOffset ?: return@Runnable
                    val (a, b) = wordRangeAt(t, off)
                    selectionAnchor = a
                    longPressSelecting = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                    Selection.setSelection(t, a, b)
                    invalidate()
                }
                longPressRunnable = r
                longPressHandler.postDelayed(r, 420L)
                return true
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                val pe = pressedElement
                if (pe != null && event.pointerCount >= 2) {
                    pinching = true
                    pinchElement = pe
                    pinchBaseWidth = pe.flowWidthPx()
                    pinchStartDist = pointerDistance(event)
                    cancelFlowLongPress()
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (pinching) {
                    if (event.pointerCount >= 2 && pinchStartDist > 0.5f) {
                        val w = pinchBaseWidth * (pointerDistance(event) / pinchStartDist)
                        val maxW = contentWidthPx().toFloat().coerceAtLeast(dp(40f))
                        val pw = pinchElement
                        pw?.flowSetWidthPx(w.coerceIn(dp(20f), maxW))
                        refreshFlowLayout()
                    }
                    return true
                }
                val dir = pageSwipeNext
                if (dir != null) {
                    val dx = event.x - downX
                    val dy = event.y - downY
                    if (!pageSwipeFired) {
                        val trigger = dp(34f)
                        if (dir && dx <= -trigger && kotlin.math.abs(dx) > kotlin.math.abs(dy) * 1.15f) {
                            pageSwipeFired = true
                            parent?.requestDisallowInterceptTouchEvent(true)
                            onPageTurn?.invoke(true)
                            invalidate()
                        } else if (!dir && dx >= trigger && kotlin.math.abs(dx) > kotlin.math.abs(dy) * 1.15f) {
                            pageSwipeFired = true
                            parent?.requestDisallowInterceptTouchEvent(true)
                            onPageTurn?.invoke(false)
                            invalidate()
                        } else if (kotlin.math.abs(dy) > touchSlop * 2 && kotlin.math.abs(dy) > kotlin.math.abs(dx) * 1.2f) {
                            // 竖滑优先给 ScrollView 滚动，放弃本次边缘翻页
                            pageSwipeNext = null
                            parent?.requestDisallowInterceptTouchEvent(false)
                        }
                    }
                    return true
                }
                if (draggingHandle != 0) {
                    val t = text
                    val off = offsetAtForSelection(event.x, event.y)
                    if (t != null && off != null && fixedSelectionOffset >= 0) {
                        Selection.setSelection(t, fixedSelectionOffset, off.coerceIn(0, t.length))
                        invalidate()
                    }
                    return true
                }
                if (longPressSelecting) {
                    val t = text
                    val off = offsetAtForSelection(event.x, event.y)
                    if (t != null && off != null && selectionAnchor >= 0) {
                        Selection.setSelection(t, selectionAnchor, off)
                        invalidate()
                    }
                    return true
                }
                if (kotlin.math.abs(event.x - downX) > touchSlop ||
                    kotlin.math.abs(event.y - downY) > touchSlop) {
                    cancelFlowLongPress()
                    parent?.requestDisallowInterceptTouchEvent(false)
                }
                return true
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (pinching) {
                    pinching = false
                    consumeUpAfterPinch = true
                    pinchElement?.let { onElementResized?.invoke(it) }
                    pinchElement = null
                    pressedElement = null
                    parent?.requestDisallowInterceptTouchEvent(false)
                    return true
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                cancelFlowLongPress()
                if (consumeUpAfterPinch) {
                    consumeUpAfterPinch = false
                    pinching = false
                    return true
                }
                if (pageSwipeNext != null || pageSwipeFired) {
                    pageSwipeNext = null
                    pageSwipeFired = false
                    parent?.requestDisallowInterceptTouchEvent(false)
                    return true
                }
                if (draggingHandle != 0) {
                    draggingHandle = 0
                    fixedSelectionOffset = -1
                    draggingSelection = false
                    parent?.requestDisallowInterceptTouchEvent(false)
                    post { onSelectionSettled?.invoke() }
                    return true
                }
                val rep = pressedReplacement
                pressedReplacement = null
                if (rep != null) {
                    if (kotlin.math.abs(event.x - downX) <= touchSlop &&
                        kotlin.math.abs(event.y - downY) <= touchSlop) {
                        onReplacementTap?.invoke(rep)
                    }
                    return true
                }
                val elem = pressedElement
                pressedElement = null
                if (elem != null) {
                    if (kotlin.math.abs(event.x - downX) <= touchSlop &&
                        kotlin.math.abs(event.y - downY) <= touchSlop) {
                        selectedElement = elem
                        invalidate()
                        onElementTap?.invoke(elem)
                    }
                    return true
                }
                if (longPressSelecting) {
                    longPressSelecting = false
                    draggingSelection = false
                    parent?.requestDisallowInterceptTouchEvent(false)
                    invalidate()
                    post { onSelectionSettled?.invoke() }
                    return true
                }
                val t = text
                val isTap = kotlin.math.abs(event.x - downX) <= touchSlop &&
                    kotlin.math.abs(event.y - downY) <= touchSlop
                if (t != null && isTap && clickBelowTrailingFloat(event.y)) return true
                val off = offsetAtView(event.x, event.y)
                if (t != null && off != null && isTap) {
                    Selection.setSelection(t, off.coerceIn(0, t.length))
                    invalidate()
                    showKeyboard()
                    post { bringCursorIntoView() }
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                cancelFlowLongPress()
                pageSwipeNext = null
                pageSwipeFired = false
                longPressSelecting = false
                draggingSelection = false
                draggingHandle = 0
                fixedSelectionOffset = -1
                pressedElement = null
                pressedReplacement = null
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        bindMediaHosts()
    }

    override fun onFocusChanged(focused: Boolean, direction: Int, previouslyFocusedRect: android.graphics.Rect?) {
        super.onFocusChanged(focused, direction, previouslyFocusedRect)
        caretHandler.removeCallbacks(blinkRunnable)
        caretShown = true
        if (focused) caretHandler.postDelayed(blinkRunnable, 520L)
        invalidate()
    }

    override fun onSelectionChanged(selStart: Int, selEnd: Int) {
        super.onSelectionChanged(selStart, selEnd)
        caretShown = true
        invalidate()
        try { onSelectionChangedCallback?.invoke() } catch (_: Throwable) {}
        post { bringCursorIntoView() }
    }




    data class FlowMediaRect(
        val element: FlowElementSpan,
        val kind: String,
        val path: String,
        val rect: android.graphics.RectF,
        val clip: android.graphics.RectF,
        val mediaW: Int,
        val mediaH: Int,
        val bufferW: Int,
        val bufferH: Int,
        val rotation: Int
    )

    /** 当前页视口内可见的 live 媒体（视频/GIF）矩形，供 GL 魔法报纸 live 层使用。 */
    fun mediaRectsInViewport(pageIndex: Int, scrollY: Int, vw: Int, vh: Int): List<FlowMediaRect> {
        val res = buildLayout() ?: return emptyList()
        val page = res.pages.getOrNull(pageIndex) ?: return emptyList()
        val out = ArrayList<FlowMediaRect>()
        fun add(e: FlowElementSpan?, x: Float, y: Float, w: Float, h: Float) {
            e ?: return
            val kind = when (e.flowKind()) {
                "video" -> "video"
                "gif" -> "gif"
                else -> return
            }
            val path = when (e) {
                is FlowVideoSpan -> e.path
                is FlowGifSpan -> e.path
                else -> return
            }
            val (mw, mh) = when (e) {
                is FlowVideoSpan -> e.mediaSize()
                is FlowGifSpan -> e.mediaSize()
                else -> 1 to 1
            }
            val (bw, bh) = when (e) {
                is FlowVideoSpan -> e.bufferSize()
                else -> mw to mh
            }
            val rot = when (e) {
                is FlowVideoSpan -> e.rotation
                else -> 0
            }
            val r = android.graphics.RectF(
                paddingLeft + x,
                paddingTop + y - scrollY,
                paddingLeft + x + w,
                paddingTop + y - scrollY + h
            )
            val c = android.graphics.RectF(r)
            if (!c.intersect(0f, 0f, vw.toFloat(), vh.toFloat())) return
            out.add(FlowMediaRect(e, kind, path, r, c, mw, mh, bw, bh, rot))
        }
        for (pl in page.placements) add(pl.element, pl.x, pl.y, pl.width, pl.height)
        for (row in page.rows) {
            for (g in row.glyphs) {
                g.element?.let { add(it, g.x, row.baseline + g.ascent, g.width, g.descent - g.ascent) }
            }
        }
        return out
    }

    data class SelectionCapture(
        val bitmap: android.graphics.Bitmap,
        val left: Float,
        val top: Float,
        val width: Float,
        val height: Float
    )

    /**
     * 把当前页选区内容（文字/图片/GIF/视频帧/折叠/公式混合）烘成一张透明位图，
     * 供黑洞吞噬动画做碎片旋转螺旋；返回矩形是页内坐标。
     */
    fun captureSelection(a0: Int, b0: Int): SelectionCapture? {
        val res = buildLayout() ?: return null
        val idx = currentPageIndex(res)
        val page = res.pages[idx]
        val a = maxOf(a0, page.startOffset)
        val b = minOf(b0, page.endOffset)
        if (b <= a) return null
        var left = Float.MAX_VALUE; var top = Float.MAX_VALUE
        var right = -Float.MAX_VALUE; var bottom = -Float.MAX_VALUE
        for (row in page.rows) {
            for (g in row.glyphs) {
                if (g.to <= a || g.from >= b) continue
                val gl = g.x
                val gr = g.x + max(g.width, 1f)
                val gt = row.y
                val gb = row.y + row.height
                if (gl < left) left = gl
                if (gr > right) right = gr
                if (gt < top) top = gt
                if (gb > bottom) bottom = gb
            }
        }
        for (pl in page.placements) {
            if (pl.offset < a || pl.offset >= b) continue
            if (pl.x < left) left = pl.x
            if (pl.x + pl.width > right) right = pl.x + pl.width
            if (pl.y < top) top = pl.y
            if (pl.y + pl.height > bottom) bottom = pl.y + pl.height
        }
        if (right <= left || bottom <= top) return null
        val w = right - left
        val h = bottom - top
        val scale = min(1f, 1600f / max(w, h).coerceAtLeast(1f))
        val bw = (w * scale).toInt().coerceAtLeast(1)
        val bh = (h * scale).toInt().coerceAtLeast(1)
        val bmp = android.graphics.Bitmap.createBitmap(bw, bh, android.graphics.Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.scale(bw / w, bh / h)
        c.translate(-left, -top)
        painter.drawPage(c, res, page)
        return SelectionCapture(bmp, left, top, w, h)
    }


    /**
     * 把某一页在滚动位置 [scrollY] 处的当前视口（[vw] x [vh]）渲染成透明背景位图，
     * 供翻页动画使用（不含选区/光标）。页面内容坐标沿用 FlowEditorView 的 padding/scroll。
     */
    fun capturePageViewport(pageIndex: Int, scrollY: Int, vw: Int, vh: Int): android.graphics.Bitmap? {
        val res = buildLayout() ?: return null
        val page = res.pages.getOrNull(pageIndex) ?: return null
        if (vw <= 0 || vh <= 0) return null
        val bmp = android.graphics.Bitmap.createBitmap(vw, vh, android.graphics.Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.translate(0f, -scrollY.toFloat())
        c.translate(paddingLeft.toFloat(), paddingTop.toFloat())
        val t = text as? Spanned
        if (t != null) {
            try { drawPaperBackdrops(c, page, t) } catch (_: Throwable) {}
        }
        painter.drawPage(c, res, page)
        return bmp
    }

    /** 当前光标在屏幕上的坐标（黑洞预览召唤点用）。 */
    fun caretScreenPoint(): FloatArray? {
        val res = buildLayout() ?: return null
        val t = text ?: return null
        val a = Selection.getSelectionStart(t)
        if (a < 0) return null
        val caret = res.caretAt(a) ?: return null
        val loc = IntArray(2)
        getLocationOnScreen(loc)
        return floatArrayOf(
            loc[0] + paddingLeft + caret.x,
            loc[1] + paddingTop + caret.top + caret.row.height / 2f
        )
    }

    /** 外部改了 span（粗体/图片尺寸/模式）后，强制重排行表。 */

    /** 当前选区在屏幕上的外接矩形（给选择操作菜单定位）。 */
    fun selectionScreenRect(): android.graphics.RectF? {
        val res = buildLayout() ?: return null
        val t = text ?: return null
        val (s, e) = selectedRange()
        if (e <= s) return null
        val idx = currentPageIndex(res)
        val page = res.pages.getOrNull(idx) ?: return null
        var left = Float.MAX_VALUE; var top = Float.MAX_VALUE
        var right = -Float.MAX_VALUE; var bottom = -Float.MAX_VALUE
        for (row in page.rows) for (g in row.glyphs) {
            if (g.to <= s || g.from >= e) continue
            val gl = g.x; val gr = g.x + max(g.width, 1f)
            val gt = row.baseline + g.ascent; val gb = row.baseline + g.descent
            if (gl < left) left = gl
            if (gr > right) right = gr
            if (gt < top) top = gt
            if (gb > bottom) bottom = gb
        }
        for (pl in page.placements) {
            if (pl.offset !in s until e) continue
            if (pl.x < left) left = pl.x
            if (pl.x + pl.width > right) right = pl.x + pl.width
            if (pl.y < top) top = pl.y
            if (pl.y + pl.height > bottom) bottom = pl.y + pl.height
        }
        if (right <= left || bottom <= top) return null
        val loc = IntArray(2)
        getLocationOnScreen(loc)
        return android.graphics.RectF(
            loc[0] + paddingLeft + left, loc[1] + paddingTop + top,
            loc[0] + paddingLeft + right, loc[1] + paddingTop + bottom
        )
    }

    /** 扫描正文里的 GIF/动态图并绑定宿主回调（让 AnimatedImageDrawable 能驱动 invalidate）。 */
    fun bindMediaHosts() {
        val t = text ?: return
        try {
            for (g in t.getSpans(0, t.length, FlowGifSpan::class.java)) {
                g.bindHost(this)
            }
        } catch (_: Throwable) {
        }
    }


    /** 修改正文字体（从外观设置选字体时同步）。 */
    fun setEditorTypeface(tf: android.graphics.Typeface?) {
        basePaint.typeface = tf
        typeface = tf
        rebuildHelpers()
        requestLayout()
        invalidate()
    }

    fun refreshFlowLayout() {
        invalidateLayout()
        requestLayout()
        invalidate()
    }

    fun selectedRange(): Pair<Int, Int> {
        val t = text ?: return 0 to 0
        val a = Selection.getSelectionStart(t)
        val b = Selection.getSelectionEnd(t)
        if (a < 0 || b < 0) return 0 to 0
        return min(a, b) to max(a, b)
    }

    private fun <T : Any> toggleCharacterSpan(cls: Class<T>, factory: () -> T) {
        val t = text ?: return
        val (a, b) = selectedRange()
        if (a >= b) return
        val existing = t.getSpans(a, b, cls)
        if (existing.isNotEmpty()) {
            existing.forEach { t.removeSpan(it) }
        } else {
            t.setSpan(factory(), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        refreshFlowLayout()
    }

    fun toggleBold() = toggleCharacterSpan(BoldSpan::class.java) { BoldSpan(0.45f) }
    fun toggleItalic() = toggleCharacterSpan(ItalicSpan::class.java) { ItalicSpan(0.16f) }
    fun toggleUnderline() = toggleCharacterSpan(UnderlineGapSpan::class.java) { UnderlineGapSpan() }
    fun toggleStrike() = toggleCharacterSpan(StrikeStyleSpan::class.java) { StrikeStyleSpan() }



    /** 给选区设文字透明度（0..255；255=不透明=清除该 span）。 */
    fun applySelectionAlpha(alpha: Int) {
        val t = text ?: return
        val (a, b) = selectedRange()
        if (a >= b) return
        t.getSpans(a, b, TextAlphaSpan::class.java).forEach { t.removeSpan(it) }
        val al = alpha.coerceIn(0, 255)
        if (al < 255) {
            t.setSpan(TextAlphaSpan(al), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        refreshFlowLayout()
    }

    /** 给选区设字色；color=0 清除字色（恢复默认）。 */
    fun applySelectionColor(color: Int) {
        val t = text ?: return
        val (a, b) = selectedRange()
        if (a >= b) return
        val old = t.getSpans(a, b, TextColorSpan::class.java)
        old.forEach { t.removeSpan(it) }
        if (color != 0) {
            t.setSpan(
                TextColorSpan(color), a, b,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE or (0x20 shl 16)
            )
        }
        refreshFlowLayout()
    }

    fun scaleSelectionSize(factor: Float) {
        val t = text ?: return
        val (a, b) = selectedRange()
        if (a >= b) return
        // 简化版：如果整段只有一个同范围 RelativeSizeSpan 就乘上，否则新增一层
        val spans = t.getSpans(a, b, android.text.style.RelativeSizeSpan::class.java)
        val exact = spans.firstOrNull { t.getSpanStart(it) == a && t.getSpanEnd(it) == b && spans.size == 1 }
        if (exact != null) {
            val old = exact.sizeChange
            t.removeSpan(exact)
            t.setSpan(
                android.text.style.RelativeSizeSpan((old * factor).coerceIn(0.4f, 4f)),
                a, b, Spanned.SPAN_EXCLUSIVE_INCLUSIVE
            )
        } else {
            t.setSpan(
                android.text.style.RelativeSizeSpan(factor.coerceIn(0.4f, 4f)),
                a, b, Spanned.SPAN_EXCLUSIVE_INCLUSIVE
            )
        }
        refreshFlowLayout()
    }

    override fun onDetachedFromWindow() {
        caretHandler.removeCallbacks(blinkRunnable)
        cancelFlowLongPress()
        super.onDetachedFromWindow()
    }

    private fun dp(v: Float): Float = v * density
}

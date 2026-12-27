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
    var onReplacementTap: ((android.text.style.ReplacementSpan) -> Unit)? = null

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
    private var longPressSelecting = false
    private var selectionAnchor = -1
    private var pressedElement: FlowElementSpan? = null
    private var pressedReplacement: android.text.style.ReplacementSpan? = null
    private var elementPressOffset = -1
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
        basePaint.color = try { Themes.color(context, R.attr.cInk) } catch (_: Throwable) { Color.BLACK }
        rebuildHelpers()
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                invalidateLayout()
            }
            override fun afterTextChanged(s: Editable?) {
                invalidateLayout()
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

    private fun pageTops(res: FlowLayout.Result): FloatArray {
        val tops = FloatArray(res.pages.size)
        var y = paddingTop.toFloat()
        for (i in res.pages.indices) {
            tops[i] = y
            y += res.pages[i].height + pageGapPx
        }
        return tops
    }

    private fun desiredContentHeight(): Float {
        val res = buildLayout() ?: return baseFontPx * 2f
        val tops = pageTops(res)
        val last = res.pages.lastOrNull() ?: return baseFontPx * 2f
        return tops.last() + last.height + paddingBottom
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
        val tops = pageTops(res)
        val t = text ?: return

        // 页面背景不画：纸底/主题背景由 Activity/父容器负责；这里只画页面分隔线与内容
        for (i in res.pages.indices) {
            val page = res.pages[i]
            canvas.save()
            canvas.translate(paddingLeft.toFloat(), tops[i])
            canvas.clipRect(0f, 0f, contentWidthPx().toFloat(), page.height + 1f)

            drawSelection(canvas, res, page, i, t)
            painter.drawPage(canvas, res, page)
            drawCaret(canvas, res, page, i, t)
            canvas.restore()

            if (i < res.pages.size - 1) {
                val y = tops[i] + page.height + pageGapPx / 2f
                canvas.drawLine(dp(12f), y, width - dp(12f), y, pageLinePaint)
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
        // 选区跨到只有占位符/空行时至少给出可见反馈：交由光标处处理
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
        val top = caret.top + dp(2f)
        val bottom = caret.bottom - dp(2f)
        canvas.drawLine(x, top, x, max(bottom, top + 1f), cursorPaint)
    }

    private fun offsetAtView(x: Float, y: Float): Int? {
        val res = buildLayout() ?: return null
        val tops = pageTops(res)
        var pageIndex = -1
        for (i in res.pages.indices) {
            val top = tops[i]
            val bottom = top + res.pages[i].height
            if (y >= top - pageGapPx / 2f && y <= bottom + pageGapPx / 2f) {
                pageIndex = i
                break
            }
        }
        if (pageIndex < 0) {
            pageIndex = if (y < (tops.firstOrNull() ?: 0f)) 0 else res.pages.lastIndex
        }
        val localY = (y - tops[pageIndex]).coerceIn(0f, res.pages[pageIndex].height)
        return res.offsetAt(pageIndex, x - paddingLeft, localY)
    }


    private fun elementAtView(x: Float, y: Float): FlowElementSpan? {
        val res = buildLayout() ?: return null
        val tops = pageTops(res)
        var pageIndex = -1
        for (i in res.pages.indices) {
            val top = tops[i]
            val bottom = top + res.pages[i].height
            if (y >= top && y <= bottom) { pageIndex = i; break }
        }
        if (pageIndex < 0) return null
        val px = x - paddingLeft
        val py = y - tops[pageIndex]
        val pad = dp(6f)
        val page = res.pages[pageIndex]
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
        val tops = pageTops(res)
        var pageIndex = -1
        for (i in res.pages.indices) {
            val top = tops[i]
            val bottom = top + res.pages[i].height
            if (y >= top && y <= bottom) { pageIndex = i; break }
        }
        if (pageIndex < 0) return null
        val px = x - paddingLeft
        val py = y - tops[pageIndex]
        val pad = dp(4f)
        val page = res.pages[pageIndex]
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
        val tops = pageTops(res)
        val yTop = tops[caret.pageIndex] + caret.top - baseFontPx
        val yBottom = tops[caret.pageIndex] + caret.bottom + baseFontPx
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
                requestFocus()
                cancelFlowLongPress()
                val pressed = elementAtView(event.x, event.y)
                pressedElement = pressed
                if (pressed != null) {
                    // 点媒体：由 Activity 打开大小/排布/删除面板；长按也打开
                    val r = Runnable {
                        if (pressedElement === pressed) onElementLongPress?.invoke(pressed)
                    }
                    longPressRunnable = r
                    longPressHandler.postDelayed(r, 420L)
                    return true
                }
                val rep = replacementAtView(event.x, event.y)
                pressedReplacement = rep
                if (rep != null) return true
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
            MotionEvent.ACTION_MOVE -> {
                if (longPressSelecting) {
                    val t = text
                    val off = offsetAtView(event.x, event.y)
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
            MotionEvent.ACTION_UP -> {
                cancelFlowLongPress()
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
                        onElementTap?.invoke(elem)
                    }
                    return true
                }
                if (longPressSelecting) {
                    longPressSelecting = false
                    parent?.requestDisallowInterceptTouchEvent(false)
                    invalidate()
                    return true
                }
                val t = text
                val off = offsetAtView(event.x, event.y)
                if (t != null && off != null &&
                    kotlin.math.abs(event.x - downX) <= touchSlop &&
                    kotlin.math.abs(event.y - downY) <= touchSlop) {
                    Selection.setSelection(t, off.coerceIn(0, t.length))
                    invalidate()
                    showKeyboard()
                    post { bringCursorIntoView() }
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                cancelFlowLongPress()
                longPressSelecting = false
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
        post { bringCursorIntoView() }
    }


    /** 外部改了 span（粗体/图片尺寸/模式）后，强制重排行表。 */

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

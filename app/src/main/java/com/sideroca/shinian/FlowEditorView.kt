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
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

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
        val xy = res.xyAt(a)
        val pos: Triple<Int, Float, Float>? = xy
        if (pos != null && pos.first == pageIndex) {
            val x = pos.second
            // 找该行行高
            val row = page.rows.firstOrNull { pos.third >= it.y - 0.5f && pos.third < it.y + it.height + 0.5f }
            val top = pos.third + dp(2f)
            val bottom = pos.third + (row?.height ?: baseFontPx * 1.4f) - dp(2f)
            canvas.drawLine(x, top, x, bottom, cursorPaint)
            return
        }
        // 空段落末尾：用最后一个 row/glyph 的末尾
        val row = page.rows.lastOrNull() ?: return
        val endX = row.glyphs.lastOrNull()?.let { it.x + it.width } ?: 0f
        canvas.drawLine(endX, row.y + dp(2f), endX, row.y + row.height - dp(2f), cursorPaint)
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

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x; downY = event.y
                draggingSelection = false
                requestFocus()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (kotlin.math.abs(event.y - downY) > touchSlop || kotlin.math.abs(event.x - downX) > touchSlop) {
                    draggingSelection = true
                    val anchor = Selection.getSelectionStart(text)
                    val off = offsetAtView(event.x, event.y) ?: return true
                    if (anchor >= 0) Selection.setSelection(text, anchor, off)
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (!draggingSelection) {
                    val t = text
                    val off = offsetAtView(event.x, event.y)
                    if (t != null && off != null) {
                        Selection.setSelection(t, off.coerceIn(0, t.length))
                        invalidate()
                        try {
                            val imm = context.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
                            imm.showSoftInput(this, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
                        } catch (_: Throwable) {
                        }
                    }
                } else {
                    // 若拖动只是滚动意图：交回父容器（这里暂不滚动）
                }
                return true
            }
        }
        return super.onTouchEvent(event)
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
    }

    override fun onDetachedFromWindow() {
        caretHandler.removeCallbacks(blinkRunnable)
        super.onDetachedFromWindow()
    }

    private fun dp(v: Float): Float = v * density
}

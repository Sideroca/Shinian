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
    var onElementMoved: ((FlowElementSpan) -> Unit)? = null
    var onElementInteractionStart: (() -> Unit)? = null
    var onMediaMoveModeChanged: ((Boolean) -> Unit)? = null

    /** 媒体卡片点「移动」后进入：长按/按住图片/视频可自由拖动位置（x/y），点空白/文字结束。 */
    var mediaMoveMode: Boolean = false
        private set

    fun setMediaMoveMode(on: Boolean, target: FlowElementSpan? = null) {
        mediaMoveMode = on
        if (on) {
            selectedElement = target ?: selectedElement
        } else {
            selectedElement = null
        }
        invalidate()
        onMediaMoveModeChanged?.invoke(on)
    }
    var onReplacementTap: ((android.text.style.ReplacementSpan) -> Unit)? = null
    /** 点折叠胶囊右侧箭头：直接展开折叠（专属 44dp 热区）。 */
    var onReplacementArrowTap: ((android.text.style.ReplacementSpan) -> Unit)? = null
    /** 长按选词/拖动选区把手松手后回调（Activity 弹复制/分享/改尺寸菜单）。 */
    var onSelectionSettled: (() -> Unit)? = null
    /** 选区变化回调（用于收起旧菜单/刷新状态）。 */
    var onSelectionChangedCallback: (() -> Unit)? = null
    /**
     * 单击正文（短按，不是长按选字/拖动）：返回 true 表示宿主已消费（例如关闭底部格式抽屉），
     * FlowEditorView 将不再移动光标/召唤键盘。
     */
    var onContentTap: (() -> Boolean)? = null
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

    var flowLineSpacingExtra: Float = 0f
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
    private data class PendingRectBurn(
        val bmp: android.graphics.Bitmap?,
        val left: Float, val top: Float, val right: Float, val bottom: Float
    )
    private var pendingRectBurns: List<PendingRectBurn> = emptyList()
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
    private var elementLongPressed = false
    private var caretBiasX: Float? = null
    private var caretBiasOffset: Int = -1
    private var pressedReplacement: android.text.style.ReplacementSpan? = null
    private var pressedReplacementArrow = false
    private var elementPressOffset = -1
    private var pageSwipeNext: Boolean? = null
    private var pageSwipeFired = false
    private var selectedElement: FlowElementSpan? = null
    private var draggingElement: FlowElementSpan? = null
    private var dragStartElX = 0f
    private var dragStartElY = 0f
    private val liveOverlayPaths = HashSet<String>()
    /** 无选区时选的“后续输入字色”：新输入的字自动挂这个字色。 */
    var pendingTextColor: Int? = null

    var autoPaperEnabled: Boolean = false
        set(v) { field = v; invalidate() }
    var paperWallBmp: android.graphics.Bitmap? = null
        set(v) { field = v; invalidate() }
    var paperBaseColor: Int = 0xFFFBF8F0.toInt()
        set(v) { field = v; invalidate() }
    var paperScrimPct: Int = 0
        set(v) { field = v; invalidate() }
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
        filters = filters + AutoSpaceFilter { !suppressBurnFx }
        rebuildHelpers()
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {
                pendingRectBurns = emptyList()
                if (suppressBurnFx || s == null) return
                if (count <= after || count > 60 || start < 0 || start + count > s.length) return
                try {
                    val res = buildLayout() ?: return
                    val page = res.pages.getOrNull(visiblePage) ?: res.pages.firstOrNull() ?: return
                    val deletedEnd = start + count
                    val handled = BooleanArray(count)
                    val rectBurns = ArrayList<PendingRectBurn>()
                    val items = ArrayList<BurnFx.GlyphPos>()
                    val chars = StringBuilder()
                    // 1) 流内媒体（图片/GIF/视频）：先烘一张位图，删除后做从下往上燃烧
                    if (s is Spanned) {
                        val elems = s.getSpans(start, deletedEnd, FlowElementSpan::class.java)
                        for (e in elems) {
                            val ss = s.getSpanStart(e); val ee = s.getSpanEnd(e)
                            if (ss < 0 || ee <= ss || ee <= start || ss >= deletedEnd) continue
                            var rect: android.graphics.RectF? = null
                            for (pl in page.placements) {
                                if (pl.offset >= ss && pl.offset < ee) {
                                    rect = android.graphics.RectF(pl.x, pl.y, pl.x + pl.width, pl.y + pl.height)
                                    break
                                }
                            }
                            if (rect == null) {
                                outer@ for (row in page.rows) for (g in row.glyphs) {
                                    if (g.element === e) {
                                        rect = android.graphics.RectF(g.x, row.baseline + g.ascent, g.x + g.width, row.baseline + g.descent)
                                        break@outer
                                    }
                                }
                            }
                            if (rect != null) {
                                val a = maxOf(start, ss); val b = minOf(deletedEnd, ee)
                                val cap = try { captureSelection(a, b) } catch (_: Throwable) { null }
                                val left = paddingLeft + (cap?.left ?: rect.left)
                                val top = paddingTop + (cap?.top ?: rect.top)
                                val right = left + (cap?.width ?: rect.width())
                                val bottom = top + (cap?.height ?: rect.height())
                                rectBurns.add(PendingRectBurn(cap?.bitmap, left, top, right, bottom))
                                for (k in ss until ee) {
                                    if (k >= start && k < deletedEnd) handled[k - start] = true
                                }
                            }
                        }
                        // 2) 折叠/公式等 ReplacementSpan（不含已按媒体处理的）
                        val reps = s.getSpans(start, deletedEnd, android.text.style.ReplacementSpan::class.java)
                        for (r in reps) {
                            if (r is FlowElementSpan) continue
                            val ss = s.getSpanStart(r); val ee = s.getSpanEnd(r)
                            if (ss < 0 || ee <= ss || ee <= start || ss >= deletedEnd) continue
                            var rect: android.graphics.RectF? = null
                            outer2@ for (row in page.rows) for (g in row.glyphs) {
                                if (g.replacement === r) {
                                    rect = android.graphics.RectF(g.x, row.y, g.x + max(g.width, 1f), row.y + row.height)
                                    break@outer2
                                }
                            }
                            if (rect != null) {
                                val a = maxOf(start, ss); val b = minOf(deletedEnd, ee)
                                val cap = try { captureSelection(a, b) } catch (_: Throwable) { null }
                                val left = paddingLeft + (cap?.left ?: rect.left)
                                val top = paddingTop + (cap?.top ?: rect.top)
                                val right = left + (cap?.width ?: rect.width())
                                val bottom = top + (cap?.height ?: rect.height())
                                rectBurns.add(PendingRectBurn(cap?.bitmap, left, top, right, bottom))
                                for (k in ss until ee) {
                                    if (k >= start && k < deletedEnd) handled[k - start] = true
                                }
                            }
                        }
                    }
                    // 3) 普通文字：逐字采样（最多 12 个）
                    for (off in start until deletedEnd) {
                        if (handled[off - start]) continue
                        if (s is Spanned) {
                            val coverElem = s.getSpans(off, (off + 1).coerceAtMost(s.length), FlowElementSpan::class.java)
                                .any { s.getSpanStart(it) <= off && s.getSpanEnd(it) > off }
                            val coverRep = s.getSpans(off, (off + 1).coerceAtMost(s.length), android.text.style.ReplacementSpan::class.java)
                                .any { s.getSpanStart(it) <= off && s.getSpanEnd(it) > off }
                            if (coverElem || coverRep) continue
                        }
                        if (items.size >= 12) break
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
                        chars.append(s[off])
                        items.add(BurnFx.GlyphPos(cx, cy, size))
                    }
                    if (items.isNotEmpty()) pendingBurn = chars.toString() to items
                    if (rectBurns.isNotEmpty()) pendingRectBurns = rectBurns
                } catch (_: Throwable) {
                }
            }
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val pend = pendingTextColor
                if (pend != null && count > 0 && s is android.text.Spannable) {
                    try {
                        s.setSpan(
                            TextColorSpan(pend), start, (start + count).coerceAtMost(s.length),
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE or (0x20 shl 16)
                        )
                    } catch (_: Throwable) {}
                }
                invalidateLayout()
                val pb = pendingBurn
                pendingBurn = null
                val pr = pendingRectBurns
                pendingRectBurns = emptyList()
                if (!suppressBurnFx) {
                    if (pb != null) burnFx.fireAt(pb.first, pb.second)
                    for (r in pr) burnFx.fireRect(r.bmp, r.left, r.top, r.right, r.bottom)
                } else {
                    for (r in pr) { try { r.bmp?.recycle() } catch (_: Throwable) {} }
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
        val textGapNow = try {
            Settings.mediaTextGapDp().toFloat() * resources.displayMetrics.density
        } catch (_: Throwable) {
            baseFontPx * 0.25f
        }
        val fontHashNow = (basePaint.typeface?.hashCode() ?: 0) * 31 + textGapNow.toInt()
        if (cur != null && cacheText === t && cacheWidth == w && cacheFontHash == fontHashNow) {
            return cur
        }
        val textGapPx = try {
            Settings.mediaTextGapDp().toFloat() * resources.displayMetrics.density
        } catch (_: Throwable) {
            baseFontPx * 0.25f
        }
        val cfg = FlowLayout.Config(
            contentWidth = w.toFloat(),
            baseFontPx = baseFontPx,
            lineSpacingMultiplier = flowLineSpacing,
            lineSpacingExtra = flowLineSpacingExtra,
            textMediaGapPx = textGapPx
        )
        val res = flowLayout.layout(t, cfg)
        cached = res
        cacheText = t
        cacheWidth = w
        cacheFontHash = fontHashNow
        return res
    }

    private fun currentPageIndex(res: FlowLayout.Result): Int =
        visiblePage.coerceIn(0, (res.pages.size - 1).coerceAtLeast(0))

    fun pageCount(): Int {
        val res = buildLayout() ?: return 1
        return res.pages.size.coerceAtLeast(1)
    }

    fun layoutSnapshot(): FlowLayout.Result? = buildLayout()

    fun contentWidthForMedia(): Float = contentWidthPx().toFloat()

    /**
     * 光标 offset 所属的排版行。
     * 关键：offset 落在行边界时（例如在行尾按了回车，光标位于下一行开头，上一行 endOffset 也等于该 offset），
     * 必须取靠后的那一行（新行/ghost 行），不能取上一行——否则新插入的媒体会放到上一行 y，
     * 占掉上一行文字的位置并把文字挤开（用户反馈的恶性 bug）。
     */
    private fun insertionRowAt(pg: FlowLayout.Page, o: Int): FlowLayout.Row? {
        return pg.rows.lastOrNull { o >= it.startOffset && o <= it.endOffset }
    }

    /** 光标所在文字行 top（用于把新插入的媒体放到同一横向区域）。 */
    fun insertionRowY(offset: Int): Float {
        val res = buildLayout() ?: return 0f
        val pg = res.pages.getOrNull(currentPageIndex(res)) ?: return 0f
        val o = offset.coerceIn(0, (text?.length ?: 0))
        insertionRowAt(pg, o)?.let { return it.y }
        return pg.rows.lastOrNull()?.y ?: 0f
    }

    /** 当前光标所在文字行的下沿（右侧实在没空间时，新媒体换到下一行而不是回到行首压字）。 */
    fun insertionRowBottom(offset: Int): Float {
        val res = buildLayout() ?: return baseFontPx * 1.4f
        val pg = res.pages.getOrNull(currentPageIndex(res)) ?: return baseFontPx * 1.4f
        val o = offset.coerceIn(0, (text?.length ?: 0))
        insertionRowAt(pg, o)?.let { return it.y + it.height }
        return (pg.rows.lastOrNull()?.let { it.y + it.height } ?: 0f)
    }

    /** 光标所在横向位置（用于新媒体插在已输入文字右侧，而不是跳到最左把文字挤到右边）。 */
    /** 当前排版行（按 offset 找含该字/占位符的行）。 */
    private fun rowAtOffset(offset: Int): FlowLayout.Row? {
        val res = buildLayout() ?: return null
        val pg = res.pages.getOrNull(currentPageIndex(res)) ?: res.pages.firstOrNull() ?: return null
        return pg.rows.firstOrNull { r -> r.glyphs.any { offset >= it.from && offset < it.to } }
            ?: pg.rows.firstOrNull { offset >= it.startOffset && offset <= it.endOffset }
    }

    /** 给 offset 计算它所在的文字区域（来自当前媒体几何，供中间区折叠限高/插入判断用）。 */
    fun regionAtOffset(offset: Int): FlowRegions.Region? {
        val res = buildLayout() ?: return null
        val pg = res.pages.getOrNull(currentPageIndex(res)) ?: res.pages.firstOrNull() ?: return null
        val row = rowAtOffset(offset) ?: return null
        val rects = pg.placements.map { FlowRegions.Rect(it.x, it.y, it.x + it.width, it.y + it.height) }
        val gapPx = try { Settings.mediaTextGapDp() * resources.displayMetrics.density } catch (_: Throwable) { baseFontPx * 0.25f }
        val regions = FlowRegions.compute(rects, contentWidthPx().toFloat(), (baseFontPx * 0.7f).coerceAtLeast(1f), gapPx, flowLineSpacingExtra)
        val iv = row.intervals.firstOrNull() ?: return null
        return FlowRegions.regionsAt(regions, row.y + 1f).minByOrNull { r ->
            when {
                iv.x1 <= r.x0 -> r.x0 - iv.x1
                iv.x0 >= r.x1 -> iv.x0 - r.x1
                else -> 0f
            }
        }
    }

    /** 量一段独立内容在给定宽度下的排版高度（折叠展开前检查中间窄区放不放得下）。 */
    fun measureContentHeight(content: CharSequence, maxWidth: Float): Float {
        try {
            val sp = if (content is Spanned) content else android.text.SpannableStringBuilder(content)
            val cfgW = maxWidth.coerceAtLeast(1f)
            val gapPx = try { Settings.mediaTextGapDp() * resources.displayMetrics.density } catch (_: Throwable) { baseFontPx * 0.25f }
            val cfg = FlowLayout.Config(
                contentWidth = cfgW,
                baseFontPx = baseFontPx,
                lineSpacingMultiplier = flowLineSpacing,
                lineSpacingExtra = flowLineSpacingExtra,
                textMediaGapPx = gapPx
            )
            val res = FlowLayout(AndroidFlowMeasurer(basePaint, baseFontPx)).layout(sp, cfg)
            return res.pages.maxOfOrNull { it.height } ?: 0f
        } catch (_: Throwable) { return 0f }
    }

    fun insertionAnchorX(offset: Int): Float {
        val res = buildLayout() ?: return 0f
        val o = offset.coerceIn(0, (text?.length ?: 0))
        val slots = res.caretSlots(o)
        val pgIdx = currentPageIndex(res)
        val best = slots.minByOrNull { s ->
            val pi = res.pages.indexOfFirst { p -> p.rows.any { it === s.row } }
            (if (pi == pgIdx) 0 else 1) * 100000f + s.x
        }
        return best?.x ?: 0f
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
        // REST live 视频由上方 GL 层画；隐藏下面的静态首帧/播放三角，避免两层错位时看到“视频下方又一张封面”
        painter.drawPage(canvas, res, page) { e ->
            e is FlowVideoSpan && e.path in liveOverlayPaths
        }
        drawElementSelection(canvas, res, page)
        drawSelectionHandles(canvas, res, page, idx, t)
        drawCaret(canvas, res, page, idx, t)
        canvas.restore()
        if (burnFx.draw(canvas)) postInvalidateOnAnimation()
    }



    /** 当前由 GL REST 层实时播放的视频路径；这些视频不再画静态首帧（只影响正常绘制，捕图/黑洞仍用静态帧）。 */
    fun setLiveVideoPaths(paths: Set<String>) {
        if (liveOverlayPaths == paths) return
        liveOverlayPaths.clear()
        liveOverlayPaths.addAll(paths)
        invalidate()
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
        if (autoPaperEnabled) drawAutoPaperBackdrops(canvas, page, t)
    }

    /** 可读性自动纸底方案①：按 Flow 行/自然段分组，采样当前壁纸判断对比度。 */
    private fun drawAutoPaperBackdrops(canvas: Canvas, page: FlowLayout.Page, t: Spanned) {
        val bmp = paperWallBmp ?: return
        if (bmp.isRecycled || bmp.width <= 0 || bmp.height <= 0) return
        val root = rootView
        val rw = if (root != null && root.width > 0) root.width else width
        val rh = if (root != null && root.height > 0) root.height else height
        if (rw <= 0 || rh <= 0) return
        val threshold = (try { Settings.paperVeilThresholdX10() } catch (_: Throwable) { 45 }) / 10f
        val strength = (try { Settings.paperVeilStrength() } catch (_: Throwable) { 70 }) / 100f
        val colorPref = try { Settings.paperVeilColor() } catch (_: Throwable) { 0 }
        val color = if (colorPref == 0) paperBaseColor else colorPref
        val heightPct = try { Settings.paperVeilHeight() } catch (_: Throwable) { 35 }
        val respect = try { Settings.paperRespectCustomColor() } catch (_: Throwable) { true }
        val scrimA = paperScrimPct.coerceIn(0, 100) / 100f
        val paperLum = PaperBackdropPainter.lumOf(paperBaseColor)
        val sc = maxOf(rw.toFloat() / bmp.width, rh.toFloat() / bmp.height)
        val offX = (rw - bmp.width * sc) / 2f
        val offY = (rh - bmp.height * sc) / 2f
        val loc = IntArray(2)
        getLocationInWindow(loc)
        var i = 0
        while (i < page.rows.size) {
            val startRow = i
            var endRow = i
            var pStart = page.rows[i].startOffset
            var pEnd = page.rows[i].endOffset
            while (endRow + 1 < page.rows.size) {
                val ended = pEnd > 0 && pEnd <= t.length && t[pEnd - 1] == '\n'
                if (ended) break
                endRow++
                pEnd = page.rows[endRow].endOffset
            }
            val a = pStart.coerceIn(0, t.length)
            val b = pEnd.coerceIn(a, t.length)
            i = endRow + 1
            if (b <= a) continue
            if (t.getSpans(a, b, PaperBackdropSpan::class.java).isNotEmpty() ||
                t.getSpans(a, b, PaperAutoExcludeSpan::class.java).isNotEmpty()) continue
            var left = Float.MAX_VALUE; var right = -Float.MAX_VALUE
            var top = Float.MAX_VALUE; var bottom = -Float.MAX_VALUE
            var hasText = false
            for (ri in startRow..endRow) {
                val row = page.rows[ri]
                for (g in row.glyphs) {
                    if (g.element != null) continue
                    if (g.to <= a || g.from >= b) continue
                    var onlySpace = true
                    for (k in g.from until g.to.coerceAtMost(t.length)) {
                        if (!t[k].isWhitespace() && t[k] != '\n') { onlySpace = false; break }
                    }
                    if (onlySpace) continue
                    hasText = true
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
            if (!hasText || right <= left || bottom <= top) continue
            // 本段实际字色集合（TextColor/引用/Foreground/default）
            val colors = LinkedHashSet<Int>()
            val covered = BooleanArray((b - a).coerceAtLeast(0))
            fun addColor(c: Int, s: Int, e: Int) {
                val ca = maxOf(a, s); val cb = minOf(b, e)
                if (cb <= ca) return
                colors.add(c)
                for (x in ca until cb) covered[x - a] = true
            }
            if (respect) {
                t.getSpans(a, b, TextColorSpan::class.java).forEach { addColor(it.color, t.getSpanStart(it), t.getSpanEnd(it)) }
                t.getSpans(a, b, QuoteTextSpan::class.java).forEach { addColor(RichText.QUOTE_TEXT, t.getSpanStart(it), t.getSpanEnd(it)) }
                t.getSpans(a, b, android.text.style.ForegroundColorSpan::class.java).forEach {
                    addColor(it.foregroundColor, t.getSpanStart(it), t.getSpanEnd(it))
                }
            }
            if (!respect || colors.isEmpty()) colors.add(basePaint.color)
            // 5×3 采样壁纸亮度
            val lums = FloatArray(15)
            var idx = 0
            for (gy in 0..2) for (gx in 0..4) {
                val lx = left + (gx + 0.5f) * (right - left) / 5f
                val ly = top + (gy + 0.5f) * (bottom - top) / 3f
                val wx = loc[0] + paddingLeft + lx
                val wy = loc[1] + paddingTop + ly
                val bx = ((wx - offX) / sc).toInt().coerceIn(0, bmp.width - 1)
                val by = ((wy - offY) / sc).toInt().coerceIn(0, bmp.height - 1)
                var lum = PaperBackdropPainter.lumOf(bmp.getPixel(bx, by))
                lum = lum * (1f - scrimA) + paperLum * scrimA
                lums[idx++] = lum
            }
            lums.sort()
            val lo = lums[(idx * 0.15f).toInt().coerceIn(0, idx - 1)]
            val hi = lums[(idx * 0.85f).toInt().coerceIn(0, idx - 1)]
            val avg = lums[idx / 2]
            var maxEffect = 0f
            for (tc in colors) {
                val textLum = PaperBackdropPainter.lumOf(tc)
                val worst = if (textLum <= avg) lo else hi
                val cont = PaperBackdropPainter.contrastLum(textLum, worst)
                val need = if (cont < threshold) ((threshold - cont) / threshold).coerceIn(0f, 1f) else 0f
                val effect = (need * strength).coerceIn(0f, 1f)
                if (effect > maxEffect) maxEffect = effect
            }
            if (maxEffect > 0.01f) {
                PaperBackdropPainter.drawFeathered(
                    canvas, android.graphics.RectF(left, top, right, bottom),
                    color, (255 * maxEffect * 0.8f).toInt().coerceIn(0, 255), heightPct, density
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
        try {
            if (android.view.inputmethod.BaseInputConnection.getComposingSpanStart(t) >= 0) return
        } catch (_: Throwable) {}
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

    private fun hitAtView(x: Float, y: Float): FlowLayout.Result.Hit? {
        val res = buildLayout() ?: return null
        val idx = currentPageIndex(res)
        return res.hitAt(idx, x - paddingLeft, y - paddingTop)
    }

    private fun offsetAtForSelection(x: Float, y: Float): Int? {
        return when (val h = hitAtView(x, y)) {
            is FlowLayout.Result.Hit.Text -> h.offset
            is FlowLayout.Result.Hit.Media -> if (h.before) h.offset else h.offset + 1
            is FlowLayout.Result.Hit.BelowFloat -> h.offset
            null -> null
        }
    }

    private fun pickCaretSlot(res: FlowLayout.Result, offset: Int): FlowLayout.Result.CaretSlot? {
        val slots = res.caretSlots(offset)
        if (slots.isEmpty()) return null
        val bx = caretBiasX
        if (caretBiasOffset == offset && bx != null && slots.size > 1) {
            return slots.minByOrNull { kotlin.math.abs(it.x - bx) }
        }
        return slots.first()
    }

    private fun drawCaret(
        canvas: Canvas, res: FlowLayout.Result, page: FlowLayout.Page,
        pageIndex: Int, t: Spanned
    ) {
        if (!isFocused) return
        val a = Selection.getSelectionStart(t)
        val b = Selection.getSelectionEnd(t)
        if (a < 0 || a != b || !caretShown) return
        val slot = pickCaretSlot(res, a) ?: return
        val caretPage = res.pages.indexOfFirst { p -> p.rows.any { it === slot.row } }
        if (caretPage != pageIndex) return
        val x = slot.x
        var top = slot.top + dp(2f)
        var bottom = slot.bottom - dp(2f)
        // 兜底：光标高度永远不超过基准文字行高（即使行内媒体撑高了行/行表返回异常）
        val fm = basePaint.fontMetrics
        val maxCaretH = ((fm.descent - fm.ascent) * flowLineSpacing.coerceAtLeast(1f) + dp(2f))
            .coerceAtLeast(baseFontPx * 1.1f)
        if (bottom - top > maxCaretH || bottom <= top) {
            val baseline = slot.row.baseline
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
     * 点击浮动媒体旁边/下方“还没有文字行”的空白区：
     * FlowLayout.Hit 给出 preferY / BelowFloat 后，作为一次可撤销的流命令在末尾补必要换行，
     * 让光标行真正落到点击高度（左浮媒体右侧列 / 媒体下方整宽），不再停在视频上方。
     */
    private fun prepareEmptyAreaTap(viewX: Float, viewY: Float): Boolean {
        val res = buildLayout() ?: return false
        val idx = currentPageIndex(res)
        val page = res.pages.getOrNull(idx) ?: return false
        val localX = viewX - paddingLeft
        val localY = viewY - paddingTop
        if (page.placements.isEmpty()) return false
        val hit = res.hitAt(idx, localX, localY) ?: return false
        val targetY: Float
        when (hit) {
            is FlowLayout.Result.Hit.BelowFloat -> targetY = hit.exitY
            is FlowLayout.Result.Hit.Text -> {
                // 只有点在“浮动媒体覆盖的垂直区域”且没有文字行时才补行；
                // 普通笔记空白处点一下只放末尾光标，不能平白补一堆空行。
                val rowAtY = page.rows.any { localY >= it.y && localY < it.y + it.height }
                val inFloatBand = page.placements.any { localY >= it.y && localY <= it.y + it.height }
                if (rowAtY || !inFloatBand || hit.preferY == null) return false
                targetY = localY
            }
            else -> return false
        }
        val t = text ?: return false
        var guard = 0
        while (guard++ < 120) {
            val rr = buildLayout() ?: break
            val pg = rr.pages.getOrNull(currentPageIndex(rr)) ?: break
            val lb = pg.rows.lastOrNull()?.let { it.y + it.height } ?: 0f
            if (lb >= targetY - 0.5f) break
            t.insert(t.length, "\n")
        }
        if (t.isEmpty()) return false
        Selection.setSelection(t, t.length)
        caretBiasX = viewX - paddingLeft
        caretBiasOffset = t.length
        refreshFlowLayout()
        invalidate()
        showKeyboard()
        post { bringCursorIntoView() }
        return true
    }

    private fun offsetAtView(x: Float, y: Float): Int? {
        return when (val h = hitAtView(x, y)) {
            is FlowLayout.Result.Hit.Text -> h.offset
            is FlowLayout.Result.Hit.Media -> if (h.before) h.offset else h.offset + 1
            is FlowLayout.Result.Hit.BelowFloat -> h.offset
            null -> null
        }
    }

    private fun elementAtView(x: Float, y: Float): FlowElementSpan? {
        return (hitAtView(x, y) as? FlowLayout.Result.Hit.Media)?.element
    }

    private fun replacementAtView(x: Float, y: Float): Pair<android.text.style.ReplacementSpan, Boolean>? {
        val res = buildLayout() ?: return null
        val idx = currentPageIndex(res)
        val page = res.pages.getOrNull(idx) ?: return null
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
                    py >= top - pad && py <= bottom + pad) {
                    // 折叠胶囊右侧 44dp 为箭头专属热区（直接展开）；胶囊其他位置仍打开折叠卡片
                    val arrowZone = g.x + g.width - dp(44f)
                    val isArrow = rep is FoldSpan && px >= arrowZone
                    return rep to isArrow
                }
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
        val caretTop = paddingTop + caret.top
        val caretBottom = paddingTop + caret.bottom
        // 只处理“光标真的超出当前可视区”的情况，不再用带大边距的矩形
        // requestRectangleOnScreen：否则点一下唤键盘也会让整页莫名下滑一点。
        val scroll = parent as? android.widget.ScrollView
        if (scroll != null) {
            val visTop = scroll.scrollY.toFloat()
            val visBottom = visTop + scroll.height.toFloat()
            if (caretBottom > visBottom) {
                scroll.scrollTo(0, (caretBottom - scroll.height + 1f).toInt().coerceAtLeast(0))
            } else if (caretTop < visTop) {
                scroll.scrollTo(0, caretTop.toInt().coerceAtLeast(0))
            }
            return
        }
        val rect = android.graphics.Rect(
            (paddingLeft + caret.x).toInt(), caretTop.toInt(),
            (paddingLeft + caret.x + 2f).toInt(), caretBottom.toInt()
        )
        requestRectangleOnScreen(rect, false)
    }

    /** 屏蔽原生 TextView 的 bringPointIntoView：它会把光标/焦点按原生 Layout 请求滚动，导致唤键盘时页面轻微跳动。 */
    override fun bringPointIntoView(offset: Int): Boolean {
        return false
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
                draggingElement = null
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
                elementLongPressed = false
                val pressed = elementAtView(event.x, event.y)
                pressedElement = pressed
                if (pressed != null) {
                    selectedElement = pressed
                    dragStartElX = pressed.flowX()
                    dragStartElY = pressed.flowY()
                    invalidate()
                    // 点媒体：由 Activity 打开大小/排布/删除面板；长按也打开
                    val r = Runnable {
                        if (pressedElement === pressed) {
                            elementLongPressed = true
                            selectedElement = pressed
                            invalidate()
                            if (mediaMoveMode) {
                                performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                            } else {
                                onElementLongPress?.invoke(pressed)
                            }
                        }
                    }
                    longPressRunnable = r
                    longPressHandler.postDelayed(r, 420L)
                    return true
                }
                val repHit = replacementAtView(event.x, event.y)
                pressedReplacement = repHit?.first
                pressedReplacementArrow = repHit?.second == true
                if (repHit != null) return true
                selectedElement = null
                val startOffset = offsetAtView(event.x, event.y)
                val r = Runnable {
                    if (longPressSelecting || draggingSelection) return@Runnable
                    val t = text ?: return@Runnable
                    val off = startOffset ?: return@Runnable
                    val (a, b) = wordRangeAt(t, off)
                    selectionAnchor = a
                    longPressSelecting = true
                    performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                    parent?.requestDisallowInterceptTouchEvent(true)
                    Selection.setSelection(t, a, b)
                    invalidate()
                }
                longPressRunnable = r
                // 选词比媒体长按更快：约 300ms 就选定并弹出选区操作条
                longPressHandler.postDelayed(r, 300L)
                return true
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                val pe = pressedElement
                if (pe != null && event.pointerCount >= 2) {
                    pinching = true
                    pinchElement = pe
                    onElementInteractionStart?.invoke()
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
                        val tt = text
                        if (pw != null && tt != null) {
                            MediaLayout.squeezeRightNeighbors(tt, pw, contentWidthPx().toFloat(), dp(10f), dp(44f))
                        }
                        refreshFlowLayout()
                    }
                    return true
                }
                val de = draggingElement
                if (de != null) {
                    val maxX = (contentWidthPx() - de.flowWidthPx()).coerceAtLeast(0f)
                    val nx = (dragStartElX + (event.x - downX)).coerceIn(0f, maxX)
                    val ny = if (mediaMoveMode) (dragStartElY + (event.y - downY)).coerceAtLeast(0f) else dragStartElY
                    de.flowSetPlacement(nx, ny)
                    refreshFlowLayout()
                    invalidate()
                    return true
                }
                val pe0 = pressedElement
                if (pe0 != null && (mediaMoveMode || !elementLongPressed) &&
                    (kotlin.math.abs(event.x - downX) > touchSlop || kotlin.math.abs(event.y - downY) > touchSlop)) {
                    cancelFlowLongPress()
                    draggingElement = pe0
                    onElementInteractionStart?.invoke()
                    selectedElement = pe0
                    parent?.requestDisallowInterceptTouchEvent(true)
                    val maxX = (contentWidthPx() - pe0.flowWidthPx()).coerceAtLeast(0f)
                    val nx = (dragStartElX + (event.x - downX)).coerceIn(0f, maxX)
                    val ny = if (mediaMoveMode) (dragStartElY + (event.y - downY)).coerceAtLeast(0f) else dragStartElY
                    pe0.flowSetPlacement(nx, ny)
                    refreshFlowLayout()
                    invalidate()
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
                val deUp = draggingElement
                if (deUp != null) {
                    draggingElement = null
                    pressedElement = null
                    parent?.requestDisallowInterceptTouchEvent(false)
                    invalidate()
                    onElementMoved?.invoke(deUp)
                    return true
                }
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
                val repArrow = pressedReplacementArrow
                pressedReplacement = null
                pressedReplacementArrow = false
                if (rep != null) {
                    if (kotlin.math.abs(event.x - downX) <= touchSlop &&
                        kotlin.math.abs(event.y - downY) <= touchSlop) {
                        if (repArrow && onReplacementArrowTap != null) onReplacementArrowTap?.invoke(rep)
                        else onReplacementTap?.invoke(rep)
                    }
                    return true
                }
                val elem = pressedElement
                pressedElement = null
                if (elem != null) {
                    val wasLong = elementLongPressed
                    elementLongPressed = false
                    if (!wasLong &&
                        kotlin.math.abs(event.x - downX) <= touchSlop &&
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
                if (isTap && mediaMoveMode) {
                    // 点空白/文字结束移动模式；仍继续执行正常点击（放光标等）
                    setMediaMoveMode(false)
                }
                if (isTap && onContentTap?.invoke() == true) return true
                if (t != null && isTap && prepareEmptyAreaTap(event.x, event.y)) return true
                val hit = hitAtView(event.x, event.y)
                val off = when (hit) {
                    is FlowLayout.Result.Hit.Text -> hit.offset
                    is FlowLayout.Result.Hit.Media -> if (hit.before) hit.offset else hit.offset + 1
                    is FlowLayout.Result.Hit.BelowFloat -> hit.offset
                    null -> null
                }
                if (t != null && off != null && isTap) {
                    val o = off.coerceIn(0, t.length)
                    caretBiasX = event.x - paddingLeft
                    caretBiasOffset = o
                    Selection.setSelection(t, o)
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
                elementLongPressed = false
                pressedReplacement = null
                pressedReplacementArrow = false
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    /**
     * 原生 TextView/IME 可能尝试改自己的 scrollY；FlowEditorView 的排版/绘制完全不读它，
     * 一旦内部滚动非 0 就会和父 ScrollView、GL overlay 的坐标错位。这里强制自身滚动恒为 0，
     * 页面滚动只由外层 ScrollView 负责。
     */
    override fun scrollTo(x: Int, y: Int) {
        if (scrollX != 0 || scrollY != 0) {
            super.scrollTo(0, 0)
        }
    }

    override fun scrollBy(x: Int, y: Int) {
        if (scrollX != 0 || scrollY != 0) {
            super.scrollTo(0, 0)
        }
    }

    override fun onTextContextMenuItem(id: Int): Boolean {
        if (id == android.R.id.paste) {
            try {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                val raw = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)
                    ?.coerceToText(context)?.toString()
                if (raw != null) {
                    val t = text ?: return true
                    val a = Selection.getSelectionStart(t).coerceIn(0, t.length)
                    val b = Selection.getSelectionEnd(t).coerceIn(0, t.length)
                    val s = minOf(a, b); val e = maxOf(a, b)
                    val old = suppressBurnFx
                    suppressBurnFx = true
                    try { t.replace(s, e, raw) } finally { suppressBurnFx = old }
                    Selection.setSelection(t, (s + raw.length).coerceIn(0, t.length))
                    invalidate()
                    return true
                }
            } catch (_: Throwable) {}
        }
        return super.onTextContextMenuItem(id)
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
        val rotation: Int,
        val shape: String = MediaShape.RECT,
        val shapeRadius: Float = 0f
    )

    /**
     * 当前页所有媒体元素的矩形（**FlowEditorView 局部坐标**，含 padding，不含任何滚动偏移）。
     * 统一的坐标出口：Activity 用 editor/magic 的实际窗口位置换算到 GL overlay，
     * 绘制/命中/光标/黑洞不走另一套 scrollY 猜测。
     */
    fun mediaRectsInLocal(pageIndex: Int): List<FlowMediaRect> {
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
                paddingTop + y,
                paddingLeft + x + w,
                paddingTop + y + h
            )
            out.add(FlowMediaRect(e, kind, path, r, android.graphics.RectF(), mw, mh, bw, bh, rot, e.flowShape(), e.flowShapeRadius()))
        }
        for (pl in page.placements) add(pl.element, pl.x, pl.y, pl.width, pl.height)
        for (row in page.rows) {
            for (g in row.glyphs) {
                g.element?.let { add(it, g.x, row.baseline + g.ascent, g.width, g.descent - g.ascent) }
            }
        }
        return out
    }

    /** 兼容旧接口：以指定 scrollY 裁出当前视口内可见区（新代码应使用 mediaRectsInLocal + 统一窗口坐标）。 */
    fun mediaRectsInViewport(pageIndex: Int, scrollY: Int, vw: Int, vh: Int): List<FlowMediaRect> {
        val out = ArrayList<FlowMediaRect>()
        for (mr in mediaRectsInLocal(pageIndex)) {
            val r = android.graphics.RectF(mr.rect)
            r.offset(0f, -scrollY.toFloat())
            val c = android.graphics.RectF(r)
            if (!c.intersect(0f, 0f, vw.toFloat(), vh.toFloat())) continue
            out.add(mr.copy(rect = r, clip = c))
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

    /** 程序化换文（打开笔记/撤销/恢复快照）：不触发自动空格/输入法格式化。 */
    fun setTextProgrammatic(text: CharSequence?) {
        val old = suppressBurnFx
        suppressBurnFx = true
        try { setText(text) } finally { suppressBurnFx = old }
    }

    override fun selectAll() {
        val t = text ?: return
        Selection.setSelection(t, 0, t.length)
        invalidate()
    }

    /** 某个字符 offset 所在**视觉行**的行尾（FlowLayout 行表，不是找 \n）。 */
    fun visualLineEndAt(offset: Int): Int {
        val res = buildLayout() ?: return offset
        val t = text ?: return offset
        val o = offset.coerceIn(0, t.length)
        for (p in res.pages) for (row in p.rows) {
            if (o >= row.startOffset && o <= row.endOffset) return row.endOffset.coerceAtMost(t.length)
        }
        return offset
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

    fun toggleBold() {
        val t = text ?: return
        val (a, b) = selectedRange()
        if (a >= b) return
        val custom = t.getSpans(a, b, BoldSpan::class.java)
        val legacy = t.getSpans(a, b, android.text.style.StyleSpan::class.java)
            .filter { it.style == Typeface.BOLD }
        if (custom.isNotEmpty() || legacy.isNotEmpty()) {
            custom.forEach { t.removeSpan(it) }
            legacy.forEach { t.removeSpan(it) }
        } else {
            val w = try { Settings.boldWeight() } catch (_: Throwable) { 0.45f }
            t.setSpan(BoldSpan(w), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        refreshFlowLayout()
    }

    fun toggleItalic() {
        val t = text ?: return
        val (a, b) = selectedRange()
        if (a >= b) return
        val custom = t.getSpans(a, b, ItalicSpan::class.java)
        val legacy = t.getSpans(a, b, android.text.style.StyleSpan::class.java)
            .filter { it.style == Typeface.ITALIC }
        if (custom.isNotEmpty() || legacy.isNotEmpty()) {
            custom.forEach { t.removeSpan(it) }
            legacy.forEach { t.removeSpan(it) }
        } else {
            val skew = try { Settings.italicSkew() } catch (_: Throwable) { 0.16f }
            t.setSpan(ItalicSpan(skew), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        refreshFlowLayout()
    }
    fun toggleUnderline() = toggleCharacterSpan(UnderlineGapSpan::class.java) { UnderlineGapSpan() }
    fun toggleStrike() = toggleCharacterSpan(StrikeStyleSpan::class.java) { StrikeStyleSpan() }
    fun toggleShadow() = toggleCharacterSpan(ShadowSpan::class.java) { ShadowSpan() }

    /** 更新选区里已有 BoldSpan 的力度；没有选区/没有 span 时只作为后续默认设置。 */
    fun updateBoldWeight(w: Float) {
        val t = text ?: return
        val (a, b) = selectedRange()
        if (a < b) {
            val spans = t.getSpans(a, b, BoldSpan::class.java)
            if (spans.isNotEmpty()) {
                spans.forEach { it.weight = w }
                refreshFlowLayout()
            }
        }
    }

    fun updateItalicSkew(skew: Float) {
        val t = text ?: return
        val (a, b) = selectedRange()
        if (a < b) {
            val spans = t.getSpans(a, b, ItalicSpan::class.java)
            if (spans.isNotEmpty()) {
                spans.forEach { it.skew = skew }
                refreshFlowLayout()
            }
        }
    }

    /** 给选区加/换手动纸底（PB span）。返回是否应用到选区。 */
    fun applyManualPaperBackdrop(color: Int, heightPct: Int): Boolean {
        val t = text ?: return false
        val (a, b) = selectedRange()
        if (b <= a) return false
        t.getSpans(a, b, PaperBackdropSpan::class.java).forEach { t.removeSpan(it) }
        t.setSpan(
            PaperBackdropSpan(color, heightPct.coerceIn(10, 100)),
            a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        refreshFlowLayout()
        return true
    }

    fun clearPaperBackdropSelection(): Boolean {
        val t = text ?: return false
        val (a, b) = selectedRange()
        if (b <= a) return false
        val spans = t.getSpans(a, b, PaperBackdropSpan::class.java)
        if (spans.isEmpty()) return false
        spans.forEach { t.removeSpan(it) }
        refreshFlowLayout()
        return true
    }

    fun hasPaperBackdropSelection(): Boolean {
        val t = text ?: return false
        val (a, b) = selectedRange()
        if (b <= a) return false
        return t.getSpans(a, b, PaperBackdropSpan::class.java).isNotEmpty()
    }

    /** 段落缩进（全角/半角空格按设置），与旧编辑器行为一致。 */
    fun indentParagraphs(): Boolean {
        val t = text ?: return false
        val len = t.length
        val (sa, sb) = selectedRange()
        val hasSel = sb > sa
        val a = if (hasSel) sa else 0
        val b = if (hasSel) sb else len
        val paras = ArrayList<IntArray>()
        var ps = 0
        while (ps <= len) {
            var pe = ps
            while (pe < len && t[pe] != '\n') pe++
            paras.add(intArrayOf(ps, pe))
            if (pe >= len) break
            ps = pe + 1
        }
        val targets = ArrayList<Int>()
        for (p in paras) {
            val s = p[0]; val e = p[1]
            val hit = if (hasSel) {
                if (e > s) maxOf(s, a) < minOf(e, b) else a <= s && s < b
            } else true
            if (!hit || e <= s) continue
            var hasText = false
            for (i in s until e) {
                val c = t[i]
                if (!c.isWhitespace() && c != Doc.PH && c != '─') { hasText = true; break }
            }
            if (!hasText) continue
            if (t[s] == '\u3000' || t[s] == ' ') continue
            targets.add(s)
        }
        if (targets.isEmpty()) return false
        val half = try { Settings.indentHalfWidth() } catch (_: Throwable) { false }
        val cols = try { Settings.indentCount() } catch (_: Throwable) { 2 }
        val ins = (if (half) " " else "\u3000").repeat(cols)
        for (p in targets.sortedDescending()) {
            t.insert(p, ins)
            // 同时把光标/选区往后挪，避免插到选区前把选区挤歪（简化：保持原 offset 不崩溃即可）
        }
        refreshFlowLayout()
        return true
    }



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

package com.sideroca.shinian.editor

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.text.InputType
import android.text.TextPaint
import android.util.AttributeSet
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.widget.ScrollView
import com.sideroca.shinian.core.edit.EditorSession
import com.sideroca.shinian.core.layout.PageHit
import com.sideroca.shinian.core.layout.PageLayoutResult
import com.sideroca.shinian.core.layout.StreamLayoutConfig
import com.sideroca.shinian.core.layout.StreamLayoutResult
import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.InlineObject
import com.sideroca.shinian.core.model.MediaKind
import com.sideroca.shinian.core.model.MediaPlacement
import com.sideroca.shinian.core.model.MediaShape
import com.sideroca.shinian.core.model.StreamId
import com.sideroca.shinian.core.model.TextBlock
import kotlin.math.max

/**
 * 终局编辑器视图（纵向切片）：
 * - 只绘制 ArticleLayout 的 PageLayoutResult，不再用 Editable/TextView 排版；
 * - 光标是完整 CaretPosition；
 * - 通过自定义 InputConnection 接原生输入法，Editable 不再是文档核心；
 * - 媒体先占位，后续接真实图片/视频层。
 */
class ShinianEditorView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var baseFontPx: Float = 15f * resources.displayMetrics.scaledDensity
    var lineSpacingMultiplier: Float = 1f
    var lineSpacingExtraPx: Float = 6f * resources.displayMetrics.density
    var textColor: Int = 0xFF26231F.toInt()
    var paperColor: Int = 0xFFFBF8F0.toInt()
    var caretColor: Int = 0xFFD65A31.toInt()
    var accentColor: Int = 0xFF9C7A54.toInt()
    var mediaPlaceholderColor: Int = 0xFFE7E1D7.toInt()

    /** 文章变化（输入/撤销/重做）回调；由页面层负责自动保存。 */
    var onArticleChanged: ((Article) -> Unit)? = null
    var onCaretChanged: ((com.sideroca.shinian.core.layout.CaretPosition?) -> Unit)? = null
    var onMediaTap: ((BlockId, MediaPlacement) -> Unit)? = null

    private val density = resources.displayMetrics.density
    private val sessionHolder = SessionHolder()
    private val basePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.DEFAULT
        this@ShinianEditorView.baseFontPx.let { textSize = it }
    }
    private val drawPaint = TextPaint(basePaint)
    private val caretPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = caretColor
    }
    private val mediaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = mediaPlaceholderColor
    }
    private val mediaEdgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.2f * density
        color = 0x339C7A54
    }
    private val selectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f * density
        color = caretColor
    }
    private val objectPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0x229C7A54
    }

    private var measurer: AndroidTextMeasurer? = null
    private var page: PageLayoutResult? = null
    private var layoutWidth = -1
    private var layoutArticle: Article? = null
    private var composingText: String = ""
    private var caretVisible = true
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var lastDownId = 0
    private var inputConnection: EditorInputConnection? = null

    private val blinkRunnable = object : Runnable {
        override fun run() {
            if (!isFocused) return
            caretVisible = !caretVisible
            invalidate()
            postDelayed(this, 520L)
        }
    }

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        setWillNotDraw(false)
        val h = (20f * density).toInt()
        val top = (14f * density).toInt()
        val bottom = (120f * density).toInt()
        setPadding(h, top, h, bottom)
        rebuildMeasurer()
    }

    private class SessionHolder {
        var session: EditorSession? = null
    }

    val session: EditorSession? get() = sessionHolder.session

    fun setArticle(article: Article) {
        sessionHolder.session = EditorSession(article)
        composingText = ""
        page = null
        layoutWidth = -1
        layoutArticle = null
        invalidate()
        requestLayout()
        onCaretChanged?.invoke(null)
    }

    fun currentArticle(): Article? = sessionHolder.session?.article

    fun undo(): Boolean {
        val ok = sessionHolder.session?.undo() ?: false
        if (ok) afterDocumentChanged()
        return ok
    }

    fun redo(): Boolean {
        val ok = sessionHolder.session?.redo() ?: false
        if (ok) afterDocumentChanged()
        return ok
    }

    private fun rebuildMeasurer() {
        basePaint.textSize = baseFontPx
        measurer = AndroidTextMeasurer(basePaint, baseFontPx)
        page = null
        layoutWidth = -1
        layoutArticle = null
    }

    /** 供外部改字号/行距后重建排版。 */
    fun refreshStyle() {
        rebuildMeasurer()
        invalidate()
        requestLayout()
    }

    private fun configFor(width: Float): StreamLayoutConfig {
        val mediaGap = 3f * density
        return StreamLayoutConfig(
            contentWidth = width.coerceAtLeast(1f),
            baseFontPx = baseFontPx,
            lineSpacingMultiplier = lineSpacingMultiplier,
            lineSpacingExtra = lineSpacingExtraPx,
            textMediaGapPx = mediaGap,
            minTextWidth = baseFontPx * 0.7f,
            mediaVerticalPad = lineSpacingExtraPx
        )
    }

    private fun contentWidthPx(): Float =
        (width - paddingLeft - paddingRight).coerceAtLeast(1).toFloat()

    private fun buildPageIfNeeded(): PageLayoutResult? {
        val s = sessionHolder.session ?: return null
        val m = measurer ?: return null
        val w = contentWidthPx()
        if (w <= 1f) return null
        val cur = page
        if (cur != null && layoutWidth == w.toInt() && layoutArticle === s.article) return cur
        val p = s.layout(configFor(w), m)
        page = p
        layoutWidth = w.toInt()
        layoutArticle = s.article
        return p
    }

    private fun pageContentHeight(p: PageLayoutResult): Float {
        var bottom = 0f
        for (s in p.streams) {
            for (l in s.lines) if (l.bottom > bottom) bottom = l.bottom
            if (s.pendingMinY != null) bottom = max(bottom, s.pendingMinY!!)
        }
        for (m in p.media) {
            val b = m.placement.y + m.placement.height
            if (b > bottom) bottom = b
        }
        return max(bottom, p.baseLineHeight)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val wMode = MeasureSpec.getMode(widthMeasureSpec)
        val finalW = when (wMode) {
            MeasureSpec.UNSPECIFIED -> (resources.displayMetrics.widthPixels)
            else -> w
        }
        val p = buildPageIfNeeded()
        val contentH = if (p != null) pageContentHeight(p) else p?.baseLineHeight ?: baseFontPx * 1.4f
        val desiredH = (paddingTop + paddingBottom + contentH + 0.5f).toInt().coerceAtLeast(1)
        val finalH = resolveSizeAndState(desiredH, heightMeasureSpec, 0)
        setMeasuredDimension(finalW, finalH and 0x00FFFFFF)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(paperColor)
        val p = buildPageIfNeeded() ?: return
        val s = sessionHolder.session ?: return
        val article = s.article
        canvas.save()
        canvas.translate(paddingLeft.toFloat(), paddingTop.toFloat())

        // 媒体先画（文字区域由媒体切开，本身不重叠；媒体是固定空间对象）。
        for (pm in p.media) drawMediaPlaceholder(canvas, article, pm.blockId, pm.placement)
        if (s.selectedMedia != null) {
            val pm = p.media.firstOrNull { it.blockId == s.selectedMedia }
            if (pm != null) {
                val pl = pm.placement
                canvas.save()
                canvas.rotate(pl.rotationDeg, pl.x + pl.width / 2f, pl.y + pl.height / 2f)
                canvas.drawRect(pl.x - 2f, pl.y - 2f, pl.x + pl.width + 2f, pl.y + pl.height + 2f, selectionPaint)
                canvas.restore()
            }
        }

        drawPaint.typeface = basePaint.typeface
        drawPaint.color = textColor
        for (stream in p.streams) {
            for (line in stream.lines) {
                drawLine(canvas, article, line)
            }
        }

        // 光标：完整位置解析；空区域虚拟行也在这里显示。
        val caretPos = s.caret
        if (isFocused && caretPos != null) {
            val geo = p.resolveCaret(caretPos)
            if (geo != null) {
                if (composingText.isNotEmpty()) {
                    drawComposing(canvas, geo.x, geo.top, p)
                } else if (caretVisible) {
                    val x = geo.x + 0.5f * density
                    canvas.drawRect(
                        x - 1.1f * density,
                        geo.top + 1f * density,
                        x + 1.1f * density,
                        geo.bottom - 1f * density,
                        caretPaint
                    )
                }
            }
        }
        canvas.restore()
    }

    private fun drawLine(canvas: Canvas, article: Article, line: com.sideroca.shinian.core.layout.LineBox) {
        val block = article.blocks[line.blockId] as? TextBlock ?: return
        for (g in line.glyphs) {
            if (g.inlineObjectId != null) {
                val r = RectF(g.x, line.baseline + g.ascent, g.x + g.width, line.baseline + g.descent)
                canvas.drawRoundRect(r, 6f * density, 6f * density, objectPaint)
                val obj = block.objects.firstOrNull { it.id == g.inlineObjectId }
                if (obj != null) {
                    drawPaint.color = accentColor
                    drawPaint.textSize = baseFontPx
                    val label = when (obj.kind) { "fold" -> "折叠"; "math" -> "公式"; else -> "对象" }
                    val fm = drawPaint.fontMetrics
                    val cy = r.centerY() - (fm.ascent + fm.descent) / 2f
                    canvas.drawText(label, r.left + 6f * density, cy, drawPaint)
                    drawPaint.color = textColor
                }
                continue
            }
            val text = block.text.substring(g.from.coerceIn(0, block.text.length), g.to.coerceIn(g.from, block.text.length))
            if (text.isEmpty()) continue
            val st = styleAt(block, g.from)
            drawPaint.textSize = baseFontPx * st.fontScale.coerceAtLeast(0.01f)
            canvas.drawText(text, g.x, line.baseline, drawPaint)
        }
    }

    private fun styleAt(block: TextBlock, off: Int): com.sideroca.shinian.core.model.TextStyle {
        var st = com.sideroca.shinian.core.model.TextStyle()
        for (sp in block.spans) if (off >= sp.start && off < sp.end) st = sp.style
        return st
    }

    private fun drawMediaPlaceholder(canvas: Canvas, article: Article, blockId: BlockId, pl: MediaPlacement) {
        val block = article.blocks[blockId]
        canvas.save()
        val cx = pl.x + pl.width / 2f
        val cy = pl.y + pl.height / 2f
        canvas.rotate(pl.rotationDeg, cx, cy)
        when (pl.shape) {
            MediaShape.CIRCLE -> {
                val r = minOf(pl.width, pl.height) / 2f
                canvas.drawCircle(cx, cy, r, mediaPaint)
                canvas.drawCircle(cx, cy, r, mediaEdgePaint)
            }
            MediaShape.ROUND -> {
                val r = RectF(pl.x, pl.y, pl.x + pl.width, pl.y + pl.height)
                val rad = pl.cornerRadius.coerceAtLeast(0f)
                canvas.drawRoundRect(r, rad, rad, mediaPaint)
                canvas.drawRoundRect(r, rad, rad, mediaEdgePaint)
            }
            MediaShape.RECT -> {
                val r = RectF(pl.x, pl.y, pl.x + pl.width, pl.y + pl.height)
                canvas.drawRect(r, mediaPaint)
                canvas.drawRect(r, mediaEdgePaint)
            }
        }
        val kindLabel = when ((block as? com.sideroca.shinian.core.model.MediaBlock)?.kind) {
            MediaKind.VIDEO -> "视频"
            MediaKind.GIF -> "动态图"
            MediaKind.AUDIO -> "音频"
            else -> "图片"
        }
        drawPaint.color = accentColor
        drawPaint.textSize = 11f * density
        drawPaint.textAlign = Paint.Align.CENTER
        val fm = drawPaint.fontMetrics
        canvas.drawText(kindLabel, cx, cy - (fm.ascent + fm.descent) / 2f, drawPaint)
        drawPaint.textAlign = Paint.Align.LEFT
        drawPaint.color = textColor
        canvas.restore()
    }

    private fun drawComposing(canvas: Canvas, x: Float, top: Float, p: PageLayoutResult) {
        drawPaint.textSize = baseFontPx
        drawPaint.color = accentColor
        val fm = drawPaint.fontMetrics
        val baseline = top - fm.ascent
        canvas.drawText(composingText, x, baseline, drawPaint)
        val w = drawPaint.measureText(composingText)
        canvas.drawLine(x, baseline + 2f * density, x + w, baseline + 2f * density, caretPaint)
        drawPaint.color = textColor
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x; downY = event.y
                lastDownId = event.getPointerId(0)
                return true
            }
            MotionEvent.ACTION_UP -> {
                val dx = event.x - downX
                val dy = event.y - downY
                if (dx * dx + dy * dy <= touchSlop * touchSlop) {
                    val p = buildPageIfNeeded() ?: return true
                    val s = sessionHolder.session ?: return true
                    val lx = event.x - paddingLeft
                    val ly = event.y - paddingTop
                    val hit = s.placeCaretAt(p, lx, ly)
                    when (hit) {
                        is PageHit.Caret -> {
                            clearComposition()
                            requestFocus()
                            showKeyboard()
                            resetBlink()
                            page = p
                            invalidate()
                            onCaretChanged?.invoke(s.caret)
                            post { bringCaretIntoView() }
                        }
                        is PageHit.Media -> {
                            requestFocus()
                            invalidate()
                            onMediaTap?.invoke(hit.blockId, hit.placement)
                        }
                        PageHit.None -> Unit
                    }
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> return true
        }
        return super.onTouchEvent(event)
    }

    private fun bringCaretIntoView() {
        val p = page ?: return
        val s = sessionHolder.session ?: return
        val geo = s.caret?.let { p.resolveCaret(it) } ?: return
        val scroll = parent as? ScrollView ?: return
        val top = paddingTop + geo.top
        val bottom = paddingTop + geo.bottom
        val visTop = scroll.scrollY.toFloat()
        val visBottom = visTop + scroll.height.toFloat()
        if (bottom > visBottom) scroll.smoothScrollTo(0, (bottom - scroll.height + (24f * density).toInt()).toInt().coerceAtLeast(0))
        else if (top < visTop) scroll.smoothScrollTo(0, (top - (12f * density).toInt()).toInt().coerceAtLeast(0))
    }

    private fun showKeyboard() {
        try {
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.showSoftInput(this, InputMethodManager.SHOW_IMPLICIT)
        } catch (_: Throwable) {
        }
    }

    override fun onFocusChanged(gainedFocus: Boolean, direction: Int, previouslyFocusedRect: android.graphics.Rect?) {
        super.onFocusChanged(gainedFocus, direction, previouslyFocusedRect)
        removeCallbacks(blinkRunnable)
        if (gainedFocus && sessionHolder.session?.caret != null) {
            resetBlink()
            inputConnection?.let { restartInput() }
        } else {
            inputConnection?.let { restartInput() }
        }
        invalidate()
    }

    private fun restartInput() {
        try {
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.restartInput(this)
        } catch (_: Throwable) {
        }
    }

    private fun resetBlink() {
        caretVisible = true
        removeCallbacks(blinkRunnable)
        postDelayed(blinkRunnable, 520L)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        removeCallbacks(blinkRunnable)
    }

    override fun onCheckIsTextEditor(): Boolean = true

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? {
        outAttrs.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        outAttrs.imeOptions = EditorInfo.IME_ACTION_NONE or EditorInfo.IME_FLAG_NO_ENTER_ACTION
        outAttrs.initialSelStart = 0
        outAttrs.initialSelEnd = 0
        val ic = EditorInputConnection(this)
        inputConnection = ic
        return ic
    }

    // ─────────────── 输入法桥（视图内部） ───────────────

    internal fun imeCommit(text: String) {
        clearComposition()
        val s = sessionHolder.session ?: return
        val p = buildPageIfNeeded()
        if (s.insertText(text, p)) afterDocumentChanged()
    }

    internal fun imeSetComposing(text: String) {
        composingText = text
        resetBlink()
        invalidate()
    }

    internal fun imeFinishComposing() {
        if (composingText.isNotEmpty()) {
            val text = composingText
            composingText = ""
            val s = sessionHolder.session ?: return
            val p = buildPageIfNeeded()
            if (s.insertText(text, p)) afterDocumentChanged()
        } else {
            invalidate()
        }
    }

    internal fun imeDelete(before: Int, after: Int) {
        val s = sessionHolder.session ?: return
        if (composingText.isNotEmpty() && before > 0) {
            composingText = if (before >= composingText.length) "" else composingText.dropLast(before)
            invalidate()
            return
        }
        var changed = false
        if (before > 0) changed = s.deleteBackward(before) || changed
        if (after > 0) changed = s.deleteForward(after) || changed
        if (changed) afterDocumentChanged()
    }

    internal fun imeNewline() {
        clearComposition()
        val s = sessionHolder.session ?: return
        val p = buildPageIfNeeded()
        if (s.insertNewline(p)) afterDocumentChanged()
        page = p // invalidated inside
    }

    internal fun imeTextBefore(max: Int): CharSequence =
        sessionHolder.session?.textBeforeCursor(max) ?: ""

    internal fun imeTextAfter(max: Int): CharSequence =
        sessionHolder.session?.textAfterCursor(max) ?: ""

    private fun clearComposition() {
        if (composingText.isNotEmpty()) composingText = ""
    }

    private fun afterDocumentChanged() {
        val s = sessionHolder.session ?: return
        page = null
        layoutArticle = null
        layoutWidth = -1
        resetBlink()
        requestLayout()
        invalidate()
        onArticleChanged?.invoke(s.article)
        onCaretChanged?.invoke(s.caret)
        post { bringCaretIntoView() }
    }

    private class EditorInputConnection(private val view: ShinianEditorView) :
        BaseInputConnection(view, false) {

        override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
            view.imeCommit(text?.toString() ?: "")
            return true
        }

        override fun setComposingText(text: CharSequence?, newCursorPosition: Int): Boolean {
            view.imeSetComposing(text?.toString() ?: "")
            return true
        }

        override fun finishComposingText(): Boolean {
            view.imeFinishComposing()
            return true
        }

        override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
            view.imeDelete(beforeLength, afterLength)
            return true
        }

        override fun deleteSurroundingTextInCodePoints(beforeLength: Int, afterLength: Int): Boolean {
            view.imeDelete(beforeLength, afterLength)
            return true
        }

        override fun sendKeyEvent(event: KeyEvent?): Boolean {
            if (event == null) return false
            if (event.action == KeyEvent.ACTION_DOWN) {
                when (event.keyCode) {
                    KeyEvent.KEYCODE_DEL -> view.imeDelete(1, 0)
                    KeyEvent.KEYCODE_FORWARD_DEL -> view.imeDelete(0, 1)
                    KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> view.imeNewline()
                    else -> return false
                }
            }
            return true
        }

        override fun getTextBeforeCursor(length: Int, flags: Int): CharSequence =
            view.imeTextBefore(length)

        override fun getTextAfterCursor(length: Int, flags: Int): CharSequence =
            view.imeTextAfter(length)

        override fun getSelectedText(flags: Int): CharSequence? = null

        override fun setSelection(start: Int, end: Int): Boolean = true

        override fun getCursorCapsMode(reqModes: Int): Int = 0

        override fun performEditorAction(actionCode: Int): Boolean = false
    }
}

package com.sideroca.shinian

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.text.Editable
import android.text.Spanned
import android.text.style.RelativeSizeSpan
import android.util.AttributeSet
import android.view.MotionEvent
import androidx.appcompat.widget.AppCompatEditText
import kotlin.math.max
import kotlin.math.min

/** 能"点中图片"的编辑框：单击图片回调（手势不冲突）；
 *  并内置「字身燃烧」删除特效（移植自闪译 BurnViews，编辑框内自绘）。 */
class NoteEditText @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : AppCompatEditText(context, attrs) {

    override fun getText(): Editable {
        return super.getText()!!
    }

    var onImageTap: ((RichImageSpan) -> Unit)? = null
    /** 长按图片 = 调整大小 / 删除（单击是查看全图） */
    var onImageLongPress: ((RichImageSpan) -> Unit)? = null
    private var pending: RichImageSpan? = null
    private val imagePressHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var imageLongPress: Runnable? = null
    private var imageLongPressed = false
    private var imageDownX = 0f
    private var imageDownY = 0f

    /** 正按着洞在拖（洞优先于图片/折叠标记） */
    private var holdingHole = false

    /** 点中折叠标记时回调（用来展开它） */
    var onFoldTap: ((FoldSpan) -> Unit)? = null
    /** 长按折叠胶囊时回调（用来修改气泡里的标题） */
    var onFoldLongPress: ((FoldSpan) -> Unit)? = null
    /** 单击折叠胶囊主体（非右侧箭头）时回调：给气泡输入/修改标题 */
    var onFoldTitleTap: ((FoldSpan) -> Unit)? = null
    private var foldTapExpand = false
    /** 点击公式时回调（用来重新编辑 LaTeX） */
    var onMathTap: ((MathSpan) -> Unit)? = null
    private var pendingMath: MathSpan? = null
    private var pendingFold: FoldSpan? = null
    private var foldLongPress: Runnable? = null
    private var foldLongPressed = false
    private var foldDownX = 0f
    private var foldDownY = 0f

    /** 删除引燃时回调（用于音效等） */
    var onBurn: (() -> Unit)? = null

    /** 回车/换行时也响一下（复用删除音效，用户点名要的） */
    var onNewline: (() -> Unit)? = null

    /** 按纯文本粘贴后回调（用来提示“检测到 Gemini 行首 >”等） */
    var onPlainPaste: ((String) -> Unit)? = null

    /** 最近一次真实选区（用户选中文字后，点顶部按钮时 EditText 可能收掉选区） */
    private var lastSelA = -1
    private var lastSelB = -1

    override fun onSelectionChanged(selStart: Int, selEnd: Int) {
        super.onSelectionChanged(selStart, selEnd)
        if (selStart >= 0 && selEnd > selStart) {
            lastSelA = selStart
            lastSelB = selEnd
        }
    }

    /** 取“刚才真正选中的范围”；没有就返回 null */
    fun lastRealSelection(): Pair<Int, Int>? {
        val t = text ?: return null
        if (lastSelA >= 0 && lastSelB > lastSelA && lastSelB <= t.length) return lastSelA to lastSelB
        return null
    }

    /** 自定义光标图案；null = 细线光标 */
    var caretDrawable: Drawable? = null

    /**
     * 光标图案的「热点」：0 = 图案左边缘对准插入点，1 = 右边缘，0.5 = 图案中心。
     *
     * 系统光标是**左边缘**对准插入点；火把的杆在图案中心，所以要 0.5。
     * 这个值由 [Cursors] 按样式设置，避免“火把看起来跑到字中间”。
     */
    var caretHotspot = 0.5f

    /** 是否由本控件自己画光标（API 29+ 才接管；旧系统仍用系统光标） */
    var drawCaretHere = false

    private val burnFx = BurnFx(this)
    private var prevText: String? = null

    /** 黑洞吞噬特效（和燃烧并存，互不干扰） */
    val hole = HoleFx(resources.displayMetrics.density).apply {
        val style = Settings.bhStyle()
        this.style = style
        setSkin(loadHoleSkin(context, style), 3.4f)
        ringSpin = style == "cosmic"
        diskOuter = 3.6f          // 皮肤的跨度 = 3.4 × 核半径（clampInto / 抓取范围都用它）
    }

    /** 吞噬动画期间：正文滚动时，洞和飞行中的字要一起跟着滚，不能留在旧视口位置 */
    private var holeTrackScroll = false

    fun startHoleScrollTrack() {
        holeTrackScroll = true
    }

    fun stopHoleScrollTrack() {
        holeTrackScroll = false
    }

    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
        super.onScrollChanged(l, t, oldl, oldt)
        if (holeTrackScroll && oldt != t) {
            // scrollY 变大 = 内容往上走 = 洞在视图里要往下挪
            hole.shiftBy(0f, (oldt - t).toFloat())
        }
    }

    private val d = resources.displayMetrics.density

    // ===== 可读性「局部纸底」=====
    /** 自动模式（方案①：只给对比度不足的行垫局部纸色） */
    var paperAuto: Boolean = false
    var paperWallpaper: Bitmap? = null
    var paperBaseColor: Int = 0xFFF4F6F9.toInt()
    var paperScrimPct: Int = 0

    /** 载入整篇笔记 / 撤销快照时临时关掉自动加空格，免得“打开就把旧内容改了” */
    private var autoSpaceEnabled = true
    /** 程序化换文时也不要放燃烧/回车音效 */
    private var suppressFx = false
    private val autoSpaceFilter = AutoSpaceFilter { autoSpaceEnabled }

    init {
        // 输入排版小习惯：数字两侧空格、感叹号前空格
        filters = filters + autoSpaceFilter
    }

    /** 程序化换文（打开笔记、撤销）用：不触发自动空格/感叹号格式化，也不放音效 */
    fun setTextProgrammatic(text: CharSequence?) {
        val oldSpace = autoSpaceEnabled
        val oldFx = suppressFx
        autoSpaceEnabled = false
        suppressFx = true
        try {
            setText(text)
        } finally {
            autoSpaceEnabled = oldSpace
            suppressFx = oldFx
        }
    }

    /** 程序化插入（插图/分割线/切换行内）用：只改文本，不放燃烧或回车音效 */
    fun runWithoutFx(block: () -> Unit) {
        val old = suppressFx
        suppressFx = true
        try {
            block()
        } finally {
            suppressFx = old
        }
    }

    override fun onTextChanged(text: CharSequence?, start: Int, lengthBefore: Int, lengthAfter: Int) {
        super.onTextChanged(text, start, lengthBefore, lengthAfter)
        val p = prevText
        if (!suppressFx && p != null) {
            if (lengthBefore > lengthAfter && lengthBefore <= 60 &&
                start >= 0 && start + lengthBefore <= p.length
            ) {
                burnFx.fire(p.substring(start, start + lengthBefore), start, lengthBefore - lengthAfter)
                onBurn?.invoke()
            } else if (lengthAfter > lengthBefore && text != null &&
                start >= 0 && start + lengthAfter <= text.length
            ) {
                // 回车没有删除音效 → 单独补一个；粘贴多行也只响一次
                val inserted = text.subSequence(start, start + lengthAfter)
                if (inserted.indexOf('\n') >= 0) onNewline?.invoke()
            }
        }
        prevText = text?.toString()
    }

    /**
     * 粘贴统一按**纯文本**进入笔记。
     *
     * 为什么不用系统默认粘贴：
     *  · 网页/聊天客户端会把 HTML 的加粗、颜色、字号、链接一起塞进剪贴板，
     *    这些 span 拾念并不认识，粘进来会“看起来一个样、保存后又一个样”；
     *  · 系统粘贴还会经过 [AutoSpaceFilter]，把 AI 文本里的数字/感叹号全加空格。
     *
     * 这里直接取 `coerceToText().toString()`，并在替换期间关掉自动空格/音效。
     * 需要保留格式时，仍然可以在拾念内部复制富文本（那是另一条路径）。
     */
    override fun onTextContextMenuItem(id: Int): Boolean {
        if (id == android.R.id.paste || id == android.R.id.pasteAsPlainText) {
            try {
                val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                    as? android.content.ClipboardManager
                val clip = cm?.primaryClip
                if (clip != null && clip.itemCount > 0) {
                    val txt = clip.getItemAt(0).coerceToText(context)?.toString() ?: ""
                    if (txt.isNotEmpty()) {
                        val a = min(selectionStart, selectionEnd).coerceIn(0, text.length)
                        val b = max(selectionStart, selectionEnd).coerceIn(a, text.length)
                        val oldAuto = autoSpaceEnabled
                        val oldFx = suppressFx
                        autoSpaceEnabled = false
                        suppressFx = true
                        try {
                            text.replace(a, b, txt)
                        } finally {
                            autoSpaceEnabled = oldAuto
                            suppressFx = oldFx
                        }
                        setSelection((a + txt.length).coerceIn(0, text.length))
                        onPlainPaste?.invoke(txt)
                        return true
                    }
                }
            } catch (t: Throwable) {
                // 剪贴板服务异常时退回系统默认粘贴，不吞掉用户操作
            }
        }
        return super.onTextContextMenuItem(id)
    }

    override fun onDraw(canvas: Canvas) {
        drawPaperBackdrops(canvas)
        super.onDraw(canvas)
        // 燃烧与黑洞各自驱自己的帧：谁还有东西在动，谁就让宿主续一帧
        if (burnFx.draw(canvas)) postInvalidateOnAnimation()
        if (hole.draw(canvas)) postInvalidateOnAnimation()

        drawGapUnderlines(canvas)
        drawStrikeLines(canvas)
        drawCaret(canvas)
    }

    // ───────────────────────── 可读性局部纸底（手动气泡 + 自动方案①） ─────────────────────────

    /**
     * 求某一行内 [st,en) 的绘制区间。不能用 getPrimaryHorizontal(lineEnd)：
     * 自动换行时 lineEnd 正是下一行的起点，返回 x≈0，会把整行缩成 0 宽（旧版多行下划线只画出几根线的根因）。
     */
    private fun lineRangeX(
        lay: android.text.Layout, t: Spanned, line: Int, st: Int, en: Int
    ): Pair<Float, Float>? {
        val lineStart = lay.getLineStart(line)
        val rawEnd = lay.getLineEnd(line)
        var lineEnd = rawEnd
        while (lineEnd > lineStart && (t[lineEnd - 1] == '\n' || t[lineEnd - 1] == '\r')) lineEnd--
        if (lineEnd <= lineStart) return null
        val a = maxOf(st, lineStart).coerceAtMost(lineEnd)
        val b = minOf(en, lineEnd).coerceAtMost(lineEnd)
        if (b <= a) return null
        val xa = if (a <= lineStart) lay.getLineLeft(line).toFloat()
        else lay.getPrimaryHorizontal(a)
        val xb = if (b >= lineEnd) lay.getLineRight(line).toFloat()
        else lay.getPrimaryHorizontal(b)
        return Pair(minOf(xa, xb), maxOf(xa, xb))
    }

    private fun drawPaperRange(
        canvas: Canvas, t: Spanned, lay: android.text.Layout,
        st: Int, en: Int, color: Int, heightPct: Int, alpha: Int
    ) {
        if (st < 0 || en <= st || lay.lineCount <= 0) return
        val first = lay.getLineForOffset(st.coerceIn(0, t.length))
        val last = lay.getLineForOffset((en - 1).coerceIn(0, t.length))
        var groupOn = false
        var gLeft = 0f
        var gRight = 0f
        var gTop = 0f
        var gBottom = 0f
        fun flush() {
            if (groupOn) {
                PaperBackdropPainter.drawFeathered(
                    canvas, RectF(gLeft, gTop, gRight, gBottom), color, alpha, heightPct, d
                )
            }
            groupOn = false
        }
        for (line in first..last) {
            val range = lineRangeX(lay, t, line, st, en)
            if (range != null) {
                val top = lay.getLineTop(line).toFloat()
                val bottom = lay.getLineBottom(line, false).toFloat()
                if (!groupOn) {
                    groupOn = true
                    gLeft = range.first; gRight = range.second; gTop = top; gBottom = bottom
                } else {
                    if (range.first < gLeft) gLeft = range.first
                    if (range.second > gRight) gRight = range.second
                    gBottom = bottom
                }
            }
            // 自然段末（有换行）或中间碰到空行：结束当前整段纸底，下一段另起一块
            val rawEnd = lay.getLineEnd(line)
            val endsPara = line == last || (rawEnd > 0 && rawEnd <= t.length &&
                (t[rawEnd - 1] == '\n' || t[rawEnd - 1] == '\r'))
            if (endsPara || range == null) flush()
        }
        flush()
    }

    private fun drawPaperBackdrops(canvas: Canvas) {
        val lay = layout ?: return
        val t = text as? Spanned ?: return
        val hasManual = t.getSpans(0, t.length, PaperBackdropSpan::class.java).isNotEmpty()
        if (!hasManual && !paperAuto) return
        canvas.save()
        canvas.translate(
            totalPaddingLeft.toFloat() - scrollX,
            totalPaddingTop.toFloat() - scrollY
        )
        if (paperAuto) {
            PaperBackdropPainter.drawAuto(
                canvas, this, lay, t, paperWallpaper, paperBaseColor, paperScrimPct, d
            )
        }
        val spans = t.getSpans(0, t.length, PaperBackdropSpan::class.java)
        for (s in spans) {
            val st = t.getSpanStart(s)
            val en = t.getSpanEnd(s)
            drawPaperRange(canvas, t, lay, st, en, s.color, s.heightPct, 220)
        }
        canvas.restore()
    }

    // ───────────────────────── 下划线（留 2~3dp 间距） ─────────────────────────

    private val underlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.05f * resources.displayMetrics.density
        strokeCap = Paint.Cap.ROUND
    }

    private fun drawGapUnderlines(canvas: Canvas) {
        val t = text as? Spanned ?: return
        val lay = layout ?: return
        val spans = t.getSpans(0, t.length, UnderlineGapSpan::class.java)
        if (spans.isEmpty()) return
        val pref = Settings.underlineColor()
        underlinePaint.color = if (pref == 0) currentTextColor
        else (0xFF000000.toInt() or (pref and 0x00FFFFFF))
        underlinePaint.strokeWidth = Settings.underlineWidthDp() * d
        val dashed = Settings.underlineStyle() == 1
        if (dashed) {
            // 知乎风短横虚线：4.2dp 实段 + 3.2dp 间隔
            underlinePaint.pathEffect = android.graphics.DashPathEffect(
                floatArrayOf(4.2f * d, 3.2f * d), 0f
            )
            underlinePaint.strokeCap = Paint.Cap.BUTT
        } else {
            underlinePaint.pathEffect = null
            underlinePaint.strokeCap = Paint.Cap.ROUND
        }
        val gap = Settings.underlineGapDp()
        canvas.save()
        canvas.translate(
            totalPaddingLeft.toFloat() - scrollX,
            totalPaddingTop.toFloat() - scrollY
        )
        for (s in spans) {
            val st = t.getSpanStart(s)
            val en = t.getSpanEnd(s)
            if (st < 0 || en <= st) continue
            val firstLine = lay.getLineForOffset(st)
            val lastLine = lay.getLineForOffset((en - 1).coerceIn(0, t.length - 1))
            for (line in firstLine..lastLine) {
                val range = lineRangeX(lay, t, line, st, en) ?: continue
                val y = lay.getLineBaseline(line).toFloat() + gap * d
                canvas.drawLine(range.first, y, range.second, y, underlinePaint)
            }
        }
        canvas.restore()
    }

    private val strikePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    private fun drawStrikeLines(canvas: Canvas) {
        val t = text as? Spanned ?: return
        val lay = layout ?: return
        val spans = t.getSpans(0, t.length, StrikeStyleSpan::class.java)
        if (spans.isEmpty()) return
        val pref = Settings.strikeColor()
        strikePaint.color = if (pref == 0) currentTextColor
        else (0xFF000000.toInt() or (pref and 0x00FFFFFF))
        strikePaint.strokeWidth = Settings.strikeWidthDp() * d
        val shift = Settings.strikePosPct() / 100f * textSize
        canvas.save()
        canvas.translate(
            totalPaddingLeft.toFloat() - scrollX,
            totalPaddingTop.toFloat() - scrollY
        )
        for (s in spans) {
            val st = t.getSpanStart(s)
            val en = t.getSpanEnd(s)
            if (st < 0 || en <= st) continue
            val firstLine = lay.getLineForOffset(st)
            val lastLine = lay.getLineForOffset((en - 1).coerceIn(0, t.length - 1))
            for (line in firstLine..lastLine) {
                val range = lineRangeX(lay, t, line, st, en) ?: continue
                val y = lay.getLineBaseline(line) - textSize * 0.32f + shift
                canvas.drawLine(range.first, y, range.second, y, strikePaint)
            }
        }
        canvas.restore()
    }

    // ───────────────────────── 光标（自己画，位置才准） ─────────────────────────

    private val caretPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private fun drawCaret(canvas: Canvas) {
        if (!drawCaretHere) return
        if (!hasFocus() || !isCursorVisible) return
        if (selectionStart < 0 || selectionStart != selectionEnd) return
        val lay = layout ?: return
        if (lay.lineCount <= 0) return
        val off = selectionStart.coerceIn(0, text?.length ?: 0)
        val line = lay.getLineForOffset(off).coerceIn(0, lay.lineCount - 1)
        // ★ 行尾/最后一行：系统 Editor 会把水平位置夹在行内（shouldClampCursor），
        //   否则 getPrimaryHorizontal 可能算到行尾空白甚至布局宽度之外，看起来
        //   像“光标飘到字中间/屏幕外”。这里用公开 API 做同样的事。
        val rawX = lay.getPrimaryHorizontal(off)
        val lineL = lay.getLineLeft(line)
        val lineR = lay.getLineRight(line)
        val x = rawX.coerceIn(min(lineL, lineR), max(lineL, lineR)) +
            totalPaddingLeft - scrollX
        // ★ 用 includeLineSpacing=false：光标/火把高度贴着这一行字，
        //   不会把 6dp 的行间距也拉进来，看起来像“光标比字高一截”。
        val top = lay.getLineTop(line) + totalPaddingTop - scrollY
        val bottom = lay.getLineBottom(line, false) + totalPaddingTop - scrollY
        if (x < -dp(24f) || x > width + dp(24f)) return
        // 闪烁：500ms 一亮一灭；只安排到下一个半周期，避免无意义的 120ms 连刷
        val phase = android.os.SystemClock.uptimeMillis() % 500L
        val on = phase < 250L
        if (on) {
            val cd = caretDrawable
            if (cd != null && cd.intrinsicHeight > 0) {
                val h = (bottom - top).coerceAtLeast(dp(12f)).toFloat()
                val scale = h / cd.intrinsicHeight
                val w = (cd.intrinsicWidth * scale).coerceAtLeast(dp(1.2f).toFloat())
                // 图案按热点对准插入点，再把整体夹回正文区域：
                // 行首/行尾不会画到 padding 里，看上去永远在字的交界处。
                var left = x - w * caretHotspot.coerceIn(0f, 1f)
                val minLeft = totalPaddingLeft.toFloat()
                val maxLeft = (width - totalPaddingRight - w).coerceAtLeast(minLeft)
                left = left.coerceIn(minLeft, maxLeft)
                cd.setBounds(
                    left.toInt(),
                    top.toInt(),
                    (left + w).toInt(),
                    bottom.toInt()
                )
                cd.alpha = 235
                cd.draw(canvas)
            } else {
                caretPaint.color = currentTextColor
                val half = 0.9f * d
                val cx = x.coerceIn(
                    totalPaddingLeft + half,
                    (width - totalPaddingRight - half).coerceAtLeast(totalPaddingLeft + half)
                )
                canvas.drawRoundRect(
                    cx - half, top + dp(2f).toFloat(),
                    cx + half, bottom - dp(1f).toFloat(),
                    half, half, caretPaint
                )
            }
        }
        postInvalidateDelayed(500L - phase + 8L)
    }

    private fun dp(v: Float): Int = (v * d).toInt()

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // ★ **洞优先** —— 它是"召唤出来的"，用户此刻要操作的就是它。
                //   按住它拖：每帧只更新「目标」，由 HoleFx.followStep 慢慢走（慢 20%）。
                val h = hole
                // 只有洞真的显示着才让它抢触摸；吞噬结束后洞已隐藏，
                // 不能再让一个看不见的洞把光标/选字触摸吃掉。
                if (h.alwaysVisible) {
                    val hdx = event.x - h.cx
                    val hdy = event.y - h.cy
                    val grab = (h.radius * 2.4f).coerceAtLeast(22f * resources.displayMetrics.density)
                    if (hdx * hdx + hdy * hdy <= grab * grab) {
                        holdingHole = true
                        h.setTarget(event.x, event.y)
                        return true
                    }
                }
                val t = text
                if (t != null) {
                    // 手指落到正文上：旧选区作废；接下来如果长按选字，onSelectionChanged 会重新记录
                    lastSelA = -1
                    lastSelB = -1
                    // 先看有没有点到「旁排图」——它被收成了零宽字符，getOffsetForPosition 找不到它
                    val fl = floatImageAt(event.x, event.y, t)
                    if (fl != null) {
                        beginImagePress(fl, event.x, event.y)
                        return true
                    }
                    val off = getOffsetForPosition(event.x, event.y)
                    if (off >= 0) {
                        val sp = t.getSpans(off, off, RichImageSpan::class.java)
                        if (sp.isNotEmpty() && inside(event.x, off, sp[0].widthPx.toFloat())) {
                            beginImagePress(sp[0], event.x, event.y)
                            return true
                        }
                        // 折叠标记：点它 = 展开；长按 = 改气泡标题
                        val fd = t.getSpans(off, off, FoldSpan::class.java)
                        if (fd.isNotEmpty() && inside(event.x, off, chipWidth(fd[0], off))) {
                            val cw = chipWidth(fd[0], off)
                            val left = layout.getPrimaryHorizontal(off) + totalPaddingLeft - scrollX
                            // 右侧箭头区域 = 展开；气泡主体 = 输入/修改标题
                            val arrowTap = event.x >= left + cw - dp(30f)
                            beginFoldPress(fd[0], event.x, event.y, arrowTap)
                            return true
                        }
                        // 公式：点它 = 重新编辑 LaTeX
                        val ms = t.getSpans(off, off, MathSpan::class.java)
                        if (ms.isNotEmpty()) {
                            pendingMath = ms[0]
                            return true
                        }
                    }
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (holdingHole) {
                    hole.setTarget(event.x, event.y)     // 只改目标；她每帧走 20%
                    invalidate()
                    return true
                }
                if (imageLongPressed) return true
                if (pendingMath != null) {
                    pendingMath = null
                    return true
                }
                if (pendingFold != null) {
                    val dx = event.x - foldDownX
                    val dy = event.y - foldDownY
                    val slop = 9f * resources.displayMetrics.density
                    if (!foldLongPressed && dx * dx + dy * dy > slop * slop) cancelFoldPress()
                    return true
                }
                if (pending != null) {
                    val dx = event.x - imageDownX
                    val dy = event.y - imageDownY
                    val slop = 9f * resources.displayMetrics.density
                    if (dx * dx + dy * dy > slop * slop) {
                        // 手指移开了：不算单击，也不再等长按
                        cancelImagePress()
                    }
                    return true
                }
            }
            MotionEvent.ACTION_UP -> {
                if (holdingHole) {
                    holdingHole = false
                    hole.setTarget(event.x, event.y)     // ★ 松手：目标**不变** —— 她按原速走完剩下的
                    return true
                }
                if (imageLongPressed) {
                    cancelImagePress()
                    return true
                }
                val sp = pending
                cancelImagePress()
                if (sp != null) {
                    onImageTap?.invoke(sp)
                    return true
                }
                val ms = pendingMath
                pendingMath = null
                if (ms != null) {
                    onMathTap?.invoke(ms)
                    return true
                }
                val fd = pendingFold
                val wasLong = foldLongPressed
                val expandTap = foldTapExpand
                cancelFoldPress()
                if (fd != null) {
                    if (!wasLong) {
                        if (expandTap) onFoldTap?.invoke(fd)
                        else (onFoldTitleTap ?: onFoldTap)?.invoke(fd)
                    }
                    return true
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                holdingHole = false
                cancelImagePress()
                pendingMath = null
                cancelFoldPress()
            }
        }
        return super.onTouchEvent(event)
    }

    private fun beginImagePress(img: RichImageSpan, x: Float, y: Float) {
        cancelImagePress()
        pending = img
        imageLongPressed = false
        imageDownX = x
        imageDownY = y
        val r = Runnable {
            val p = pending
            if (p != null && isAttachedToWindow) {
                imageLongPressed = true
                pending = null
                onImageLongPress?.invoke(p)
                performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            }
        }
        imageLongPress = r
        imagePressHandler.postDelayed(r, 460)
    }

    private fun cancelImagePress() {
        imageLongPress?.let { imagePressHandler.removeCallbacks(it) }
        imageLongPress = null
        imageLongPressed = false
        pending = null
    }

    private fun beginFoldPress(span: FoldSpan, x: Float, y: Float, arrowTap: Boolean) {
        cancelFoldPress()
        pendingFold = span
        foldLongPressed = false
        foldTapExpand = arrowTap
        foldDownX = x
        foldDownY = y
        val r = Runnable {
            if (pendingFold === span && isAttachedToWindow) {
                foldLongPressed = true
                performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                onFoldLongPress?.invoke(span)
            }
        }
        foldLongPress = r
        imagePressHandler.postDelayed(r, 460)
    }

    private fun cancelFoldPress() {
        foldLongPress?.let { imagePressHandler.removeCallbacks(it) }
        foldLongPress = null
        foldLongPressed = false
        pendingFold = null
    }

    override fun onDetachedFromWindow() {
        cancelImagePress()
        cancelFoldPress()
        super.onDetachedFromWindow()
    }

    /** 点到旁排图了吗？（图片画在左边距里，不在字符命中区） */
    private fun floatImageAt(x: Float, y: Float, t: CharSequence): RichImageSpan? {
        val lay = layout ?: return null
        val floats = (t as? Spanned)?.getSpans(0, t.length, FloatImageSpan::class.java)
            ?: return null
        for (f in floats) {
            val p = (t as Spanned).getSpanStart(f)
            val q = (t as Spanned).getSpanEnd(f)
            if (p < 0 || q <= p) continue
            var i = p + 1
            while (i < q && i < t.length && (t[i] == '\n' || t[i] == '\r')) i++
            val line = lay.getLineForOffset(if (i < q && i < t.length) i else p)
            val left = lay.getLineLeft(line) + totalPaddingLeft - scrollX
            val top = lay.getLineTop(line) + totalPaddingTop - scrollY
            val right = left + f.widthPx
            val bottom = top + f.targetHeight()
            if (x >= left - dp(6f) && x <= right + dp(6f) &&
                y >= top - dp(4f) && y <= bottom + dp(4f)
            ) {
                return (t as Spanned).getSpans(p, p + 1, RichImageSpan::class.java).firstOrNull()
            }
        }
        return null
    }

    /** 折叠胶囊在屏幕上的宽度 */
    private fun chipWidth(s: FoldSpan, off: Int): Float =
        s.getSize(paint, text, off, off + 1, null).toFloat()

    /**
     * 手指**真的落在**这个内联元素上了吗？
     *
     * ⚠️ 必须做这一步：`getOffsetForPosition` 取的是"离手指最近的字符"，
     * 所以一族内联元素（图片 / 折叠胶囊）**右边的空白也会被判给它** ——
     * 结果就是"点图片右边的空地，弹出了图片大小对话框"。
     */
    private fun inside(x: Float, off: Int, width: Float): Boolean {
        val lay = layout ?: return false
        if (off < 0) return false
        val left = lay.getPrimaryHorizontal(off)
        val slop = 10f * resources.displayMetrics.density   // 手指粗，给一点宽容
        return x >= left - slop && x <= left + width + slop
    }

    /**
     * 那个字**真正**的字号 = 基准 × 它身上所有 [RelativeSizeSpan] 的倍数。
     * （黑洞/燃烧共用；公开出来给 Activity 做「回车继承字号」时用。）
     */
    fun sizeAt(off: Int): Float {
        val base = textSize
        val t = text as? Spanned ?: return base
        if (off < 0 || off >= t.length) return base
        val spans = t.getSpans(off, off + 1, RelativeSizeSpan::class.java)
        if (spans.isEmpty()) return base
        var k = 1f
        for (s in spans) k *= s.sizeChange
        return (base * k).coerceIn(4f, 400f)
    }
}

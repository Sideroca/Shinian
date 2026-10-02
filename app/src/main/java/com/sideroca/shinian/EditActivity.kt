package com.sideroca.shinian

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.text.Editable
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextPaint
import android.text.TextWatcher
import android.text.style.CharacterStyle
import android.text.style.ForegroundColorSpan
import android.text.style.LeadingMarginSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.UnderlineSpan
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import java.io.File
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale

class EditActivity : AppCompatActivity() {

    private var noteId = -1L
    private var noteWall = ""
    /** 透传用：原文里「本类读不懂的键」，保存时原样带回去 */
    private var extraJson: org.json.JSONObject? = null
    private lateinit var etTitle: EditText
    /** ★ 黑洞是否被召唤着（「黑洞·预览」是个开关） */
    private var holeSummoned = false

    private lateinit var etContent: NoteEditText
    private lateinit var tvMeta: TextView

    private data class Snap(val title: String, val content: SpannableStringBuilder)

    private val undoStack = ArrayDeque<Snap>()
    private val redoStack = ArrayDeque<Snap>()
    private var prevSnap: Snap? = null
    private var lastChangeAt = 0L

    // ★ 跨进出也能撤销：记住"打开这篇笔记时的样子"，离开时若变了就留一份给下次
    private var openedId = -1L
    private var openedTitle: String? = null
    private var openedContent: String? = null
    private var suppress = false

    private lateinit var lookBar: LookBar
    private lateinit var lookInner: LinearLayout
    private lateinit var fmtScroll: HorizontalScrollView
    private var showingLook = false

    private val pickWall = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) startCropFor(uri)
    }
    /** 长按「插图」时置位：下一次插图按「行内」插（图 = 一个超大的字，嵌在句子中间） */
    private var pendingInline = false

    private val imageResult = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) insertImage(uri, pendingInline)
        pendingInline = false
    }
    private val cropResult = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == RESULT_OK) {
            noteWall = "custom"
            autoSave()
            lookBar.rebuild()
            applyLook()
        }
    }

    private val d by lazy { resources.displayMetrics.density }
    private fun dp(v: Float) = (v * d).toInt()

    private companion object {
        /** 【想再小一点就改这里】笔记内图片可缩到的最小宽度（dp）—— 绝对值下限 */
        const val IMG_MIN_W_DP = 28f
        /** Slider 下限 = 最大宽度 × 此比例，与上面的绝对值取较大者（窄屏时保护可点性） */
        const val IMG_MIN_RATIO = 0.08f
        /** 行内图的默认宽度 = 正文宽度 × 此比例（要留出两侧文字的位置） */
        const val INLINE_W_RATIO = 0.38f
    }

    /** 图片可用最大宽度（正文宽度减去左右留白） */
    private fun imgMaxW(): Int = (etContent.width - dp(44f)).coerceAtLeast(dp(120f))

    /** 图片可用最小宽度 */
    private fun imgMinW(maxW: Int): Int =
        maxOf((maxW * IMG_MIN_RATIO).toInt(), dp(IMG_MIN_W_DP)).coerceAtMost(maxW - 1)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_edit)
        Settings.init(this)
        Repo.init(this)
        noteId = intent.getLongExtra("id", -1L)
        val note = Repo.byId(noteId)
        if (note == null) {
            finish()
            return
        }
        noteWall = note.wall
        // 透传：先把正文里「本类读不懂的键」取出来（只解析一次，不拖慢自动保存）
        extraJson = RichText.extractExtra(note.content)

        etTitle = findViewById(R.id.etTitle)
        etContent = findViewById(R.id.etContent)
        tvMeta = findViewById(R.id.tvMeta)

        findViewById<TextView>(R.id.tvChip3).text = note.folder
        etTitle.setText(note.title)
        etContent.setText(RichText.fromJson(this, note.content, d))
        etContent.setSelection(etContent.text.length)
        // ★ 打开笔记就**立刻登记**折叠标记：否则"打开后第一下就删掉标记"时，
        //   guardFolds 手里还是空的，发现不了 —— 原文就永久丢了（正是要防的那件事）
        rebuildFolds()
        updateMeta()
        // 键盘不自动弹：不主动聚焦；双击正文/标题才唤出键盘
        etTitle.showSoftInputOnFocus = false
        etContent.showSoftInputOnFocus = false
        etTitle.clearFocus()
        etContent.clearFocus()
        etContent.onImageTap = { span -> showImageSizeDialog(span) }
        etContent.onFoldTap = { span -> expandFold(span) }
        // 触摸策略：单击 = 浏览/放光标（不弹键盘）；双击 = 唤出键盘；外观栏打开时点一下 = 收起
        installTouch(etTitle)
        installTouch(etContent)

        // 正文字体（全局设置：宋体 / 黑体 / 文楷 / 行书 / 小薇宋 / 等宽）
        val tfBody = Fonts.typeface(this, Settings.editorFont())
        etTitle.typeface = tfBody
        etContent.typeface = tfBody

        // 燃烧特效（闪译同款，编辑框内自绘）＋ 轻微噼啪声
        etContent.onBurn = { BurnSound.play(this) }
        // 光标样式（系统默认 / 火把 / 自定义导入）——「外观 → 自定义外观」里可换
        Cursors.apply(this, etContent)

        findViewById<TextView>(R.id.tvBack3).setOnClickListener { if (showingLook) toggleLook() else finish() }
        findViewById<TextView>(R.id.tvDone).setOnClickListener {
            if (showingLook) {
                toggleLook()
            } else {
                Toast.makeText(this, "已保存", Toast.LENGTH_SHORT).show()
                finish()
            }
        }

        findViewById<TextView>(R.id.tvLook).setOnClickListener { toggleLook() }
        // 长按「外观」→ 这篇笔记的版式预览（带 id；在预览页里可把曲面/曲率存回来）
        findViewById<TextView>(R.id.tvLook).setOnLongClickListener {
            startActivity(
                Intent(this, LayoutPreviewActivity::class.java).putExtra("id", noteId)
            )
            Toast.makeText(this, "版式预览", Toast.LENGTH_SHORT).show()
            true
        }
        findViewById<TextView>(R.id.tvShare).setOnClickListener { shareDialog() }

        lookInner = findViewById(R.id.lookInner)
        fmtScroll = findViewById(R.id.fmtScroll)
        lookBar = LookBar(this, { noteWall }, { v -> noteWall = v; autoSave() }, "note", { File(filesDir, "wallnote_" + noteId + ".jpg") }, { applyLook() }, { pickWall.launch("image/*") })
        lookBar.attach(lookInner)
        findViewById<ImageView>(R.id.tvUndo).setOnClickListener { undo() }
        findViewById<ImageView>(R.id.tvRedo).setOnClickListener { redo() }

        prevSnap = snapshot()

        // ★★ **让撤销能跨进出**：撤销栈是本页的内存，退出页面就没了 ✗
        //   所以"离页前做的改动"本来撤不回来（用户实测：退出再进，返回键就失效了）。
        //   这里把「上次离开这篇笔记之前的样子」塞进撤销栈的**栈底** ——
        //   于是"按返回键"能一路撤回上次离开前的状态。**只补一步，不是整个历史**（那是另一回事）。
        openedId = note.id
        openedTitle = note.title
        openedContent = note.content
        Settings.prevNoteContent(note.id)?.let { pc ->
            undoStack.addLast(Snap(Settings.prevNoteTitle(note.id) ?: note.title, SpannableStringBuilder(RichText.fromJson(this, pc, d))))
            Settings.setPrevNote(note.id, null, null)   // 用掉就清，免得重复塞
            updateButtons()
        }
        etTitle.addTextChangedListener(watcher)
        etContent.addTextChangedListener(watcher)
        updateButtons()

        fmtButton("B", Fmt.BOLD) { toggleBold() }
        fmtButton("I", Fmt.ITALIC) { toggleStyle(Typeface.ITALIC) }
        fmtButton("U", Fmt.UNDER) { toggleSimple(UnderlineSpan::class.java) { UnderlineSpan() } }
        fmtButton("S", Fmt.STRIKE) { toggleSimple(StrikethroughSpan::class.java) { StrikethroughSpan() } }
        fmtButton("阴影", Fmt.SHADOW) { toggleSimple(ShadowSpan::class.java) { ShadowSpan() } }
        fmtButton("A-", Fmt.PLAIN, 1.1f) { changeSize(false) }
        fmtButton("A+", Fmt.PLAIN, 1.1f) { changeSize(true) }
        fmtButton("❝") { toggleQuote() }
        fmtButton("—") { insertDivider() }
        fmtButton("插图") { imageResult.launch("image/*") }
        // 长按「插图」= 行内插图：图会嵌在句子中间，而不是独占一行
        findViewById<LinearLayout>(R.id.fmtRow).let { row ->
            if (row.childCount > 0) {
                row.getChildAt(row.childCount - 1).setOnLongClickListener {
                    pendingInline = true
                    Toast.makeText(this, "行内插图：图会嵌在句子中间", Toast.LENGTH_SHORT).show()
                    imageResult.launch("image/*")
                    true
                }
            }
        }
        fmtButton("折叠") { foldSelection() }
        fmtButton("黑洞·预览") { holeSuck(true) }      // 只演，不删
        fmtButton("黑洞·吞噬") { holeSuck(false) }     // 真的删（undo 可救）
    }

    /** 键盘唤出：连续两次「轻点」就出（不限速度、不限位置）；单击只放光标/浏览 */
    private var tapCount = 0
    private var lastTapAt = 0L
    private var tapDownX = 0f
    private var tapDownY = 0f

    /** 当前输入字号（A+ / A- 的档位；之后继续输入的文字会延续它） */
    private var curSize = 1f

    private fun installTouch(et: EditText) {
        et.showSoftInputOnFocus = false
        et.setOnTouchListener { _, e ->
            if (showingLook) {
                if (e.actionMasked == MotionEvent.ACTION_DOWN) toggleLook()
                true
            } else {
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        tapDownX = e.rawX
                        tapDownY = e.rawY
                        false
                    }
                    MotionEvent.ACTION_UP -> {
                        val dx = e.rawX - tapDownX
                        val dy = e.rawY - tapDownY
                        val slop = dp(10f)
                        if (dx * dx + dy * dy < (slop * slop).toFloat()) countTap(et)
                        false
                    }
                    else -> false
                }
            }
        }
    }

    private fun countTap(et: EditText) {
        val now = android.os.SystemClock.uptimeMillis()
        if (now - lastTapAt > 4000) tapCount = 0   // 距上次点太久，重新数
        lastTapAt = now
        tapCount++
        if (tapCount >= 2) {
            tapCount = 0
            showKeyboard(et)
        }
    }

    private fun showKeyboard(et: EditText) {
        et.requestFocus()
        et.post {
            val imm = getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
            val shown = imm.showSoftInput(et, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
            if (!shown) {
                imm.toggleSoftInput(android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT, 0)
            }
        }
    }

    /**
     * 格式按钮的「**符号自带含义**」（照小米笔记的做法）：
     * B 是**粗**的、I 是**斜**的、U 带**下划线**、S 带**删除线**、阴影**真的有阴影**。
     * —— 这样不用记，看一眼就知道它是干什么的。
     */
    private enum class Fmt { PLAIN, BOLD, ITALIC, UNDER, STRIKE, SHADOW }

    private fun fmtButton(label: String, fmt: Fmt = Fmt.PLAIN, scale: Float = 1f, action: () -> Unit) {
        val row = findViewById<LinearLayout>(R.id.fmtRow)
        val single = label.length == 1
        // 「S」用一个自绘的标签：系统那条删除线太细太短（下面有 StrikeLabel 的说明）
        val b: TextView = if (fmt == Fmt.STRIKE) StrikeLabel(this) else TextView(this)
        b.apply {
            text = label
            textSize = (if (single) 17f else 13f) * scale
            maxLines = 1
            gravity = android.view.Gravity.CENTER
            setTextColor(ContextCompat.getColor(this@EditActivity, R.color.ink))
            // 无衬线：这些是"图标"不是"正文"，衬线会显得像文字
            typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
            if (single) setPadding(0, 0, 0, dp(2f))      // 给下划线留一点下方空间
            else setPadding(dp(14f), 0, dp(14f), 0)
            background = ContextCompat.getDrawable(this@EditActivity, R.drawable.bg_btn_line)
            isClickable = true
            setOnClickListener { action(); autoSave() }
        }
        when (fmt) {
            Fmt.BOLD -> b.setTypeface(b.typeface, android.graphics.Typeface.BOLD)
            Fmt.ITALIC -> b.setTypeface(b.typeface, android.graphics.Typeface.ITALIC)
            Fmt.UNDER -> b.paintFlags = b.paintFlags or android.graphics.Paint.UNDERLINE_TEXT_FLAG
            Fmt.SHADOW -> b.setShadowLayer(dp(2.5f).toFloat(), 0f, dp(1.5f).toFloat(), 0x77000000)
            // STRIKE 不用系统标志：StrikeLabel 自己画（更粗、更长）
            Fmt.STRIKE, Fmt.PLAIN -> {}
        }
        // 高度统一 + 单字符做正方形：一排看过去才齐（小米那种）
        val h = dp(38f)
        val lp = LinearLayout.LayoutParams(
            if (single) h else LinearLayout.LayoutParams.WRAP_CONTENT, h
        )
        lp.marginEnd = dp(8f)
        row.addView(b, lp)
        Touch.press(b, 0.95f)
    }

    /** 选中了就作用于选中段；没选中就只作用于「光标所在段落」（不再改全篇） */
    private fun selRange(): Pair<Int, Int> {
        val s = etContent.selectionStart
        val e = etContent.selectionEnd
        if (s < 0 || e < 0 || s == e) return paraRange()
        return minOf(s, e) to maxOf(s, e)
    }

    private fun paraRange(): Pair<Int, Int> {
        val t = etContent.text ?: return 0 to 0
        val pos = etContent.selectionStart.coerceIn(0, t.length)
        var a = pos
        while (a > 0 && t[a - 1] != '\n') a--
        var b = pos
        while (b < t.length && t[b] != '\n') b++
        return a to b
    }

    private fun toggleStyle(styleConst: Int) {
        commit()
        val t = etContent.text
        val (a, b) = selRange()
        val spans = t.getSpans(a, b, StyleSpan::class.java).filter { it.style == styleConst }
        if (spans.isNotEmpty()) spans.forEach { t.removeSpan(it) }
        else t.setSpan(StyleSpan(styleConst), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    private fun <T : Any> toggleSimple(clazz: Class<T>, factory: () -> T) {
        commit()
        val t = etContent.text
        val (a, b) = selRange()
        val spans = t.getSpans(a, b, clazz)
        if (spans.isNotEmpty()) spans.forEach { t.removeSpan(it) }
        else t.setSpan(factory(), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    private fun toggleBold() {
        commit()
        val t = etContent.text
        val (a, b) = selRange()
        val custom = t.getSpans(a, b, BoldSpan::class.java)
        val legacy = t.getSpans(a, b, StyleSpan::class.java).filter { it.style == Typeface.BOLD }
        if (custom.isNotEmpty() || legacy.isNotEmpty()) {
            custom.forEach { t.removeSpan(it) }
            legacy.forEach { t.removeSpan(it) }
        } else {
            t.setSpan(BoldSpan(), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    private fun changeSize(up: Boolean) {
        commit()
        val t = etContent.text
        val (a, b) = selRange()
        if (a >= b) return
        // ★ 基准字号 = **选区起点那个字实际用的字号**（原实现取"最早开始的 span" ✗ 多段时会取错）
        val atA = t.getSpans(a, (a + 1).coerceAtMost(t.length), RelativeSizeSpan::class.java)
        val base = atA.minByOrNull { t.getSpanStart(it) }?.sizeChange ?: curSize

        // ★★ **切开**，不**扩张**。
        //   原实现会把 lo/hi 扩到覆盖已有 span —— 而段里往往有一条"覆盖整段"的旧标记，
        //   于是"只选 2 行改字号"会把整段 5 行全改掉 ✗（用户实测的"重大 Bug"）。
        //   正确做法：把与选区相交的旧标记切成 **左残段 + 选区 + 右残段**，只动中间那段。
        val hit = t.getSpans(a, b, RelativeSizeSpan::class.java)
        val keep = hit.map { Triple(t.getSpanStart(it), t.getSpanEnd(it), it.sizeChange) }
        hit.forEach { t.removeSpan(it) }
        for ((s, e, k) in keep) {
            if (s < a) putSize(t, s, a, k)
            if (e > b) putSize(t, b, e, k)
        }

        val next = if (up) (base * 1.12f).coerceAtMost(2.4f) else (base * 0.89f).coerceAtLeast(0.6f)
        putSize(t, a, b, next)
        curSize = if (next <= 0.99f || next >= 1.01f) next else 1f
        autoSave()
    }

    /** 挂一档字号；等于 1.0（默认）就不挂 —— 免得 span 越积越多 */
    private fun putSize(t: Editable, s: Int, e: Int, k: Float) {
        if (e - s <= 0 || k <= 0f) return
        if (k > 0.99f && k < 1.01f) return
        // INCLUSIVE：接着输入的字会"长进"这段 —— A+ 之后继续打字，字号得以延续
        t.setSpan(RelativeSizeSpan(k), s, e, Spanned.SPAN_INCLUSIVE_INCLUSIVE)
    }

    private fun toggleQuote() {
        commit()
        val t = etContent.text
        var (a, b) = selRange()
        val layout: Layout? = etContent.layout
        if (layout != null) {
            val l1 = layout.getLineForOffset(a)
            val l2 = layout.getLineForOffset(b)
            a = layout.getLineStart(l1)
            b = layout.getLineEnd(l2)
        }
        val spans = t.getSpans(a, b, QuoteBarSpan::class.java)
        if (spans.isNotEmpty()) {
            spans.forEach { t.removeSpan(it) }
            t.getSpans(a, b, ForegroundColorSpan::class.java).forEach { t.removeSpan(it) }
        } else {
            t.setSpan(QuoteBarSpan(dp(4f), 0xFFD8CDB4.toInt()), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            t.setSpan(ForegroundColorSpan(0xFF8D8370.toInt()), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    private fun insertDivider() {
        commit()
        val t = etContent.text
        val pos = etContent.selectionStart.coerceIn(0, t.length)
        var a = pos
        while (a > 0 && t[a - 1] != '\n') a--
        var b = pos
        while (b < t.length && t[b] != '\n') b++
        val line = t.subSequence(a, b).toString().trim()
        if (line.isNotEmpty() && line.all { it == '─' }) {
            // 光标已经站在一条分割线上：往它右边延长（最多铺满一屏）
            if (line.length < 26) {
                val add = "─".repeat(minOf(8, 26 - line.length))
                t.insert(b, add)
                etContent.setSelection((b + add.length).coerceAtMost(t.length))
            }
            return
        }
        // 否则新起一条分割线（半屏起步，继续点它会向右延长）
        val seg = "\n" + "─".repeat(12) + "\n"
        t.insert(pos, seg)
        etContent.setSelection((pos + seg.length).coerceAtMost(t.length))
    }

    private fun insertImage(uri: Uri, inline: Boolean = false) {
        try {
            val bmp = contentResolver.openInputStream(uri)?.use { input ->
                val tmp = File(cacheDir, "note_img_src.jpg")
                tmp.outputStream().use { out -> input.copyTo(out) }
                Settings.decodeUpright(tmp.absolutePath, 1600)
            }
            if (bmp == null) {
                Toast.makeText(this, "图片读取失败", Toast.LENGTH_SHORT).show()
                return
            }
            val file = File(filesDir, "image_" + System.currentTimeMillis() + ".jpg")
            file.outputStream().use { out -> bmp.compress(Bitmap.CompressFormat.JPEG, 88, out) }
            commit()
            val pos = etContent.selectionStart.coerceIn(0, etContent.text.length)
            // 行内：不加换行 → 图就留在句子中间（"这是一股 [图] 暗潮汹涌的局势。"）
            val seg = if (inline) Doc.PH.toString() else "\n" + Doc.PH + "\n"
            etContent.text.insert(pos, seg)
            val imgPos = pos + if (inline) 0 else 1
            val maxW = imgMaxW()
            // 行内图：默认只占约 38% —— 否则一句话里塞不下它，"这是一股[图]暗潮…"会变成
            // "这是一股" 单独一行、图再单独一行，行内的意思就没了
            val w = if (inline) {
                (maxW * INLINE_W_RATIO).toInt()
                    .coerceAtMost(bmp.width)
                    .coerceAtLeast(imgMinW(maxW))
            } else {
                maxW.coerceAtMost(bmp.width).coerceAtLeast(imgMinW(maxW))
            }
            // 高度按「行」记下来（总纲 四·保险①）：字号一变，图跟着行高缩放，版面不崩
            val lh = etContent.textSize * 1.85f
            val hPx = w.toFloat() * bmp.height / bmp.width
            val lines = if (lh > 0f) hPx / lh else 0f
            val span = RichImageSpan(this, bmp, file.absolutePath, w, Doc.FloatMode.INLINE, lines)
            etContent.text.setSpan(span, imgPos, imgPos + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            val afterImg = imgPos + 1 + (if (inline) 0 else 1)
            etContent.setSelection(afterImg)
            etContent.invalidate()
        } catch (e: Exception) {
            Logs.e("EditActivity", e, "插图失败")
            Toast.makeText(this, "图片插入失败", Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * 图是否「独占一行」（前后都是换行或首尾）。
     *
     * ⚠️ 这个判定**必须**同时被两处使用：
     *   ① 旁排层（`ensureFloatImages`：独占一行的图才交给"图旁排文"）
     *   ② 图片对话框里的「行内 / 独立一行」开关
     * 一旦两处各写一套，就会出现"点了没反应"——因为旁排层的结论没变。
     */
    private fun imageAloneOnLine(t: CharSequence, p: Int): Boolean {
        if (p < 0 || p >= t.length) return false
        val before = p == 0 || t[p - 1] == '\n'
        val after = p + 1 >= t.length || t[p + 1] == '\n'
        return before && after
    }

    // ===== 图旁排文：图片在左、文字成列（回车继续在列内，空行结束分栏） =====
    private var floatPosted = false

    private fun scheduleFloatRefresh() {
        if (floatPosted) return
        floatPosted = true
        etContent.post {
            floatPosted = false
            ensureFloatImages()
            applyFloatPads()
        }
    }

    private fun ensureFloatImages() {
        val t = etContent.text ?: return
        if (t.isEmpty()) return
        val imgs = t.getSpans(0, t.length, RichImageSpan::class.java)
        if (imgs.isEmpty()) return
        val want = HashMap<RichImageSpan, Int>()
        for (s in imgs) {
            val p = t.getSpanStart(s)
            if (p < 0 || t.getSpanEnd(s) <= p) continue

            // 行内图（"这是一股 [图] 暗潮汹涌的局势。"）：图后面紧跟正文，不是换行
            // → 它就是"一个超大的字"，**不参与旁排**。
            // 没有这一条，行内图会被收起来变成左侧浮动图（图从句子里消失）。
            val onOwnLine = imageAloneOnLine(t, p)
            // 编辑器只会「左浮」：显式要求右浮/居中的交给版式层，这里不插手
            val editorCanFloat =
                s.mode != Doc.FloatMode.RIGHT && s.mode != Doc.FloatMode.CENTER
            if (!onOwnLine || !editorCanFloat) {
                want[s] = -1
                continue
            }

            var end = t.length
            val idx = t.indexOf("\n\n", p + 1)
            if (idx >= 0) end = idx
            val seg = t.subSequence(p + 1, end).trim()
            want[s] = if (seg.isNotEmpty()) end else -1
        }
        // 清理不再需要的旁排
        for (f in t.getSpans(0, t.length, FloatImageSpan::class.java)) {
            val ok = imgs.any { s -> t.getSpanStart(s) == f.anchor && (want[s] ?: -1) >= 0 }
            if (!ok) t.removeSpan(f)
        }
        // 更新 / 添加
        for (s in imgs) {
            val p = t.getSpanStart(s)
            if (p < 0 || p >= t.length) continue
            val q = want[s] ?: -1
            val old = t.getSpans(p, p + 1, FloatImageSpan::class.java).firstOrNull()
            if (q <= p) {
                s.collapsed = false
                if (old != null) t.removeSpan(old)
            } else {
                s.collapsed = true
                if (old == null) {
                    val f = FloatImageSpan(p, s.bmp, s.path, s.widthPx, dp(10f))
                    t.setSpan(f, p, q, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                } else {
                    old.anchor = p
                    old.widthPx = s.widthPx
                    if (t.getSpanStart(old) != p || t.getSpanEnd(old) != q) {
                        t.setSpan(old, p, q, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                }
            }
        }
    }

    /** 按需给旁排区域补足高度（迭代收敛，步长阈值 6px） */
    private fun applyFloatPads() {
        val t = etContent.text ?: return
        val lay = etContent.layout ?: return
        for (f in t.getSpans(0, t.length, FloatImageSpan::class.java)) {
            val p = t.getSpanStart(f)
            val q = t.getSpanEnd(f)
            if (p < 0 || q <= p) continue
            val firstLine = lay.getLineForOffset(p)
            val lastLine = lay.getLineForOffset((q - 1).coerceAtLeast(0))
            val regionH = lay.getLineBottom(lastLine) - lay.getLineTop(firstLine)
            val imgH = f.targetHeight()
            val need = imgH - regionH
            val padFrom = (q - 1).coerceIn(0, t.length - 1)
            val pad = t.getSpans(padFrom, q, FloatPadSpan::class.java).firstOrNull()
            val cur = pad?.extra ?: 0
            val target = (cur + need).coerceAtLeast(0)
            if (target > 6) {
                if (pad == null) {
                    t.setSpan(FloatPadSpan(target), padFrom, q, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                } else if (Math.abs(target - cur) > 6) {
                    pad.extra = target
                    t.setSpan(pad, padFrom, q, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            } else if (pad != null) {
                t.removeSpan(pad)
            }
        }
    }

    /**
     * 把一张图在「行内」和「独立一行」之间切换。
     *
     * 只改**文本形状**（前后各加/删一个换行），图片本身、宽度、排布方式都不动。
     * 因为改的是普通文本，span 的偏移会由 Spannable 自动跟着走，不需要手工搬。
     * 用完 [ensureFloatImages] 会重新判定它该不该旁排 —— 判定用的是同一个 [imageAloneOnLine]。
     *
     * ⚠️ 已知边界：这个切换**不是严格可逆**的。
     *   `图\n\n正文`（图后面本来就有空行）→ 切行内会吃掉一个换行 → 切回独立不会补回来，
     *   净效果是「少一个空行」。要让它可逆就得把原始空行数存进元数据里，
     *   为这点观感差异增加一个字段不划算 —— **所以选择明确记下来，而不是假装没有**。
     */
    private fun setImageInline(span: RichImageSpan, inline: Boolean) {
        val t = etContent.text
        var p = t.getSpanStart(span)
        if (p < 0) return
        if (inline) {
            if (p > 0 && t[p - 1] == '\n') t.delete(p - 1, p)
            p = t.getSpanStart(span)
            if (p >= 0 && p + 1 < t.length && t[p + 1] == '\n') t.delete(p + 1, p + 2)
        } else {
            if (p == 0 || t[p - 1] != '\n') t.insert(p, "\n")
            p = t.getSpanStart(span)
            if (p >= 0 && (p + 1 >= t.length || t[p + 1] != '\n')) t.insert(p + 1, "\n")
        }
        p = t.getSpanStart(span)
        etContent.setSelection((if (p < 0) t.length else p + 1).coerceIn(0, t.length))
        etContent.invalidate()
    }

    private fun showImageSizeDialog(span: RichImageSpan) {
        val maxW = imgMaxW()
        val minW = imgMinW(maxW)
        val range = (maxW - minW).coerceAtLeast(1)
        val slider = android.widget.SeekBar(this)
        slider.max = 100
        slider.progress = (((span.widthPx - minW).toFloat() / range) * 100).toInt().coerceIn(0, 100)
        val wrap = LinearLayout(this)
        wrap.setPadding(dp(20f), dp(16f), dp(20f), 0)
        wrap.addView(slider, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        slider.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: android.widget.SeekBar?, p: Int, fromUser: Boolean) {
                span.widthPx = minW + (range * p / 100f).toInt()
                val t = etContent.text
                val st = t.getSpanStart(span)
                if (st >= 0) {
                    t.setSpan(span, st, st + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                etContent.invalidate()
                scheduleFloatRefresh()
            }

            override fun onStartTrackingTouch(sb: android.widget.SeekBar?) {}
            override fun onStopTrackingTouch(sb: android.widget.SeekBar?) {
                // 拖完才落库（拖动中每一像素都写库太浪费）。
                // 顺带修掉一个旧 bug：以前改完图片宽度不保存，退出笔记尺寸就回退。
                autoSave()
            }
        })

        // ── 排布方式 ──
        // 这几个值是「意图」，写在 span 上随笔记一起存下来。
        // 「随文」= 现有行为；左浮 / 右浮 / 居中由版式层消费（现在的编辑器不认识，不会冲突）。
        val modes = arrayOf(
            Doc.FloatMode.INLINE to "随文",
            Doc.FloatMode.LEFT to "左浮",
            Doc.FloatMode.RIGHT to "右浮",
            Doc.FloatMode.CENTER to "居中"
        )
        val modeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(16f), dp(6f), dp(16f), 0)
        }
        val chips = ArrayList<TextView>()
        for ((value, label) in modes) {
            val tv = TextView(this).apply {
                text = label
                textSize = 13f
                gravity = android.view.Gravity.CENTER
                setPadding(dp(14f), dp(8f), dp(14f), dp(8f))
                setTextColor(ContextCompat.getColor(this@EditActivity, R.color.ink))
                background = ContextCompat.getDrawable(
                    this@EditActivity,
                    if (span.mode == value) R.drawable.bg_chip_on else R.drawable.bg_btn_line
                )
                isClickable = true
            }
            val mlp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            mlp.marginEnd = dp(8f)
            modeRow.addView(tv, mlp)
            chips.add(tv)
        }
        wrap.addView(modeRow)

        // ── 行内 / 独立一行（改的是**文本形状**，不是元数据）──
        val t0 = etContent.text
        val p0 = t0.getSpanStart(span)
        val isInlineNow = !imageAloneOnLine(t0, p0)
        val shapeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(16f), dp(6f), dp(16f), 0)
        }
        val shapeChip = TextView(this).apply {
            text = if (isInlineNow) "改成「独立一行」" else "改成「行内」"
            textSize = 13f
            gravity = android.view.Gravity.CENTER
            setPadding(dp(14f), dp(8f), dp(14f), dp(8f))
            setTextColor(ContextCompat.getColor(this@EditActivity, R.color.ink))
            background = ContextCompat.getDrawable(this@EditActivity, R.drawable.bg_btn_line)
            isClickable = true
        }
        shapeRow.addView(
            shapeChip,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )
        wrap.addView(shapeRow)

        val foot = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(14f), dp(2f), dp(14f), 0)
        }
        val delBtn = TextView(this).apply {
            text = "删除图片"
            textSize = 14f
            setTextColor(ContextCompat.getColor(this@EditActivity, R.color.red))
            setPadding(dp(10f), dp(10f), dp(10f), dp(10f))
            isClickable = true
        }
        val viewBtn = TextView(this).apply {
            text = "查看全图"
            textSize = 14f
            setTextColor(ContextCompat.getColor(this@EditActivity, R.color.accent))
            setPadding(dp(10f), dp(10f), dp(10f), dp(10f))
            isClickable = true
        }
        foot.addView(delBtn)
        foot.addView(viewBtn)
        wrap.addView(foot)
        val dlg = AlertDialog.Builder(this)
            .setTitle("图片大小")
            .setView(wrap)
            .setPositiveButton("完成") { _, _ -> commit() }
            .setNegativeButton("取消", null)
            .show()

        // 排布方式的点击（放在 dlg 创建之后，避免前向引用）
        chips.forEachIndexed { i, tv ->
            tv.setOnClickListener {
                span.mode = modes[i].first
                commit()
                autoSave()          // ★ 必须落库：改 span 不会触发 TextWatcher
                etContent.invalidate()
                Toast.makeText(
                    this,
                    "排布：" + modes[i].second + "（版式层里生效）",
                    Toast.LENGTH_SHORT
                ).show()
                dlg.dismiss()
            }
        }

        shapeChip.setOnClickListener {
            commit()
            setImageInline(span, !isInlineNow)
            autoSave()
            dlg.dismiss()
        }

        delBtn.setOnClickListener {
            commit()
            val t = etContent.text
            val st = t.getSpanStart(span)
            val en = t.getSpanEnd(span)
            if (st >= 0 && en > st) t.delete(st, en)
            dlg.dismiss()
        }
        viewBtn.setOnClickListener { showImageViewer(span.bmp) }
    }

    /** 全屏看大图：双指缩放 + 拖动；轻点关闭 */
    private fun showImageViewer(bmp: android.graphics.Bitmap) {
        val dlg = android.app.Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val vw = resources.displayMetrics.widthPixels
        val vh = resources.displayMetrics.heightPixels
        val img = android.widget.ImageView(this).apply {
            setImageBitmap(bmp)
            scaleType = android.widget.ImageView.ScaleType.MATRIX
        }
        val mat = android.graphics.Matrix()
        val fit = minOf(vw.toFloat() / bmp.width, vh.toFloat() / bmp.height)
        mat.postScale(fit, fit)
        mat.postTranslate((vw - bmp.width * fit) / 2f, (vh - bmp.height * fit) / 2f)
        img.imageMatrix = mat
        val scaleDet = android.view.ScaleGestureDetector(this, object : android.view.ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(d: android.view.ScaleGestureDetector): Boolean {
                val vals = FloatArray(9)
                mat.getValues(vals)
                val cur = vals[android.graphics.Matrix.MSCALE_X]
                if (cur <= 0f) return true
                val target = (cur * d.scaleFactor).coerceIn(fit * 0.6f, fit * 10f)
                val real = target / cur
                mat.postScale(real, real, d.focusX, d.focusY)
                img.imageMatrix = mat
                return true
            }
        })
        var lx = 0f
        var ly = 0f
        var moved = false
        img.setOnTouchListener { _, e ->
            scaleDet.onTouchEvent(e)
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    lx = e.x
                    ly = e.y
                    moved = false
                }
                android.view.MotionEvent.ACTION_MOVE -> {
                    if (!scaleDet.isInProgress) {
                        val dx = e.x - lx
                        val dy = e.y - ly
                        if (kotlin.math.abs(dx) + kotlin.math.abs(dy) > dp(6f)) moved = true
                        mat.postTranslate(dx, dy)
                        img.imageMatrix = mat
                    }
                    lx = e.x
                    ly = e.y
                }
                android.view.MotionEvent.ACTION_UP -> {
                    if (!moved && !scaleDet.isInProgress) dlg.dismiss()
                }
            }
            true
        }
        val hint = TextView(this).apply {
            text = "双指缩放 · 轻点关闭"
            setTextColor(0xCCFFFFFF.toInt())
            textSize = 12f
            setPadding(dp(16f), dp(10f), dp(16f), dp(10f))
        }
        val root = FrameLayout(this)
        root.setBackgroundColor(0xF2000000.toInt())
        root.addView(
            img,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        )
        val clp = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            android.view.Gravity.BOTTOM or android.view.Gravity.CENTER_HORIZONTAL
        )
        clp.bottomMargin = dp(30f)
        root.addView(hint, clp)
        dlg.setContentView(root)
        dlg.show()
    }

    private fun shareDialog() {
        AlertDialog.Builder(this)
            .setTitle("分享这篇笔记")
            .setItems(arrayOf("分享为文本", "生成长图并分享")) { _, w ->
                if (w == 0) shareText() else shareImage()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun shareText() {
        try {
            val body = StringBuilder()
            val title = etTitle.text.toString().trim()
            if (title.isNotEmpty()) body.append(title).append("\n\n")
            // \uFFFC 是图片占位符：纯文本分享时要换成人能看懂的字，否则导出成一串方块
            body.append(etContent.text.toString().replace("\uFFFC", "［图片］"))
            val i = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, body.toString())
            }
            startActivity(Intent.createChooser(i, "分享"))
        } catch (e: Exception) {
            Toast.makeText(this, "分享失败", Toast.LENGTH_SHORT).show()
        }
    }

    private fun shareImage() {
        try {
            val W = 1080
            val pad = dp(56f)
            val innerW = W - pad * 2
            val tfBody = Fonts.typeface(this, Settings.editorFont())
            val tfTitle = android.graphics.Typeface.create(tfBody, android.graphics.Typeface.BOLD)
            val titleTv = TextView(this).apply {
                text = etTitle.text.toString().ifBlank { "无标题" }
                setTextColor(0xFF23201A.toInt())
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, dp(30f).toFloat())
                setTypeface(tfTitle)
                maxLines = 3
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
            val bodyTv = TextView(this).apply {
                setText(android.text.SpannableStringBuilder(etContent.text), TextView.BufferType.SPANNABLE)
                setTextColor(0xFF3A352B.toInt())
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, dp(17f).toFloat())
                setTypeface(tfBody)
                setLineSpacing(dp(5f).toFloat(), 1.02f)
            }
            val specW = View.MeasureSpec.makeMeasureSpec(innerW, View.MeasureSpec.EXACTLY)
            val specH = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            titleTv.measure(specW, specH)
            bodyTv.measure(specW, specH)
            val headH = titleTv.measuredHeight
            val bodyH = bodyTv.measuredHeight
            val footH = dp(46f)
            var H = pad + headH + dp(20f) + bodyH + dp(18f) + footH + pad
            val truncated = H > 16000
            if (truncated) H = 16000
            val bmp = android.graphics.Bitmap.createBitmap(W, H, android.graphics.Bitmap.Config.ARGB_8888)
            val c = android.graphics.Canvas(bmp)
            c.drawColor(Settings.paperColor("note"))
            c.save()
            c.translate(pad.toFloat(), pad.toFloat())
            titleTv.layout(0, 0, innerW, headH)
            titleTv.draw(c)
            c.translate(0f, (headH + dp(20f)).toFloat())
            bodyTv.layout(0, 0, innerW, bodyH)
            bodyTv.draw(c)
            c.restore()
            val fp = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFF8D8370.toInt()
                textSize = dp(13f).toFloat()
                typeface = tfBody
            }
            val df = java.text.SimpleDateFormat("M月d日", java.util.Locale.CHINA)
            c.drawText(
                "拾念 · " + df.format(java.util.Date()),
                pad.toFloat(),
                (H - pad - footH + dp(30f)).toFloat(),
                fp
            )
            val f = File(cacheDir, "share_note_" + noteId + ".png")
            java.io.FileOutputStream(f).use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            val uri = androidx.core.content.FileProvider.getUriForFile(this, "com.sideroca.shinian.files", f)
            val i = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(i, "分享长图"))
            if (truncated) Toast.makeText(this, "内容较长，长图已截断（可分段分享）", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Toast.makeText(this, "长图生成失败：" + e.message, Toast.LENGTH_SHORT).show()
        }
    }

    private fun snapshot(): Snap =
        Snap(etTitle.text.toString(), SpannableStringBuilder(etContent.text))

    private fun commit() {
        prevSnap?.let { undoStack.addLast(it) }
        if (undoStack.size > 80) undoStack.removeFirst()
        redoStack.clear()
        prevSnap = snapshot()
        lastChangeAt = System.currentTimeMillis()
        updateButtons()
    }

    private fun undo() {
        val s = undoStack.pollLast() ?: return
        redoStack.addLast(snapshot())
        applySnap(s)
    }

    private fun redo() {
        val s = redoStack.pollLast() ?: return
        undoStack.addLast(snapshot())
        applySnap(s)
    }

    private fun applySnap(s: Snap) {
        suppress = true
        etTitle.setText(s.title)
        etContent.setText(s.content)
        etContent.setSelection(etContent.text.length)
        suppress = false
        rebuildFolds()          // undo/redo 会整体换文本，登记表要跟着重建
        prevSnap = snapshot()
        lastChangeAt = System.currentTimeMillis()
        autoSave()
        updateButtons()
    }

    // ───────────────────────── 黑洞吞噬 ─────────────────────────

    /**
     * 黑洞吞噬。
     *
     * @param preview `true` = **只演效果、不动正文**；`false` = 真的删（走 `commit()`，undo 可救）
     *
     * ⚠️ 两个必须做对的地方：
     *  1. **位置必须在删除之前采样** —— 删掉之后 Layout 里就没有那段字了（和燃烧同一个套路）
     *  2. **程序化的 `delete()` 会被 TextWatcher 看见** → `guardFolds` 可能回填、undo 会抖
     *     → 必须用 `suppress` 包住（这就是第 6 批那个"重复回填"的坑，子代理提前提醒了）
     */
    private fun holeSuck(preview: Boolean) {
        val h0 = etContent.hole

        // ★ 召唤 / 收回 —— 是个开关。**这一步在"选范围"之前**：收的时候不需要选区。
        if (preview && holeSummoned) {
            h0.resetAll()
            h0.alwaysVisible = false
            holeSummoned = false
            etContent.invalidate()
            Toast.makeText(this, "已收回黑洞", Toast.LENGTH_SHORT).show()
            return
        }

        val t = etContent.text
        val range = selRange()
        val a = range.first
        val b = range.second
        if (b <= a) {
            Toast.makeText(this, "先选中要吞的内容（或把光标放进某一段）", Toast.LENGTH_SHORT).show()
            return
        }
        val lay = etContent.layout ?: return

        val l1 = lay.getLineForOffset(a)
        val l2 = lay.getLineForOffset((b - 1).coerceIn(0, t.length - 1))
        val top = lay.getLineTop(l1).toFloat()
        val bot = lay.getLineBottom(l2).toFloat()
        val padX = etContent.totalPaddingLeft.toFloat()
        val padY = etContent.totalPaddingTop.toFloat()

        // 洞：放在这段文字的右侧、垂直居中 —— 字往右飞进去
        val h = etContent.hole
        h.cVoid = Settings.bhColor(Palette.Slot.VOID)
        h.cRing = Settings.bhColor(Palette.Slot.RING)
        h.cIn = Settings.bhColor(Palette.Slot.DISK_IN)
        h.cOut = Settings.bhColor(Palette.Slot.DISK_OUT)
        h.cGlow = Settings.bhColor(Palette.Slot.GLOW)
        // ★ 视界大小按**宿主高**算。实测规格：**直径** = 宿主高 × 2.5%~12.3%（参考图的 seed→full）。
        //   → 半径 = 直径的一半 ⇒ 初始 **1.5%**（直径 3%）、上限 **3.1%**（直径 6.2%）… 但现在上限按 6.2% 留，
        //     因为我们要"吃得越多越大"能长到参考图的 full 档。
        //   ⚠️ 这里踩过一次 2 倍错：我把初始写成 0.030（= 直径 6%）——那已经是**声明区间的上限**，
        //     难怪用户一直说"一开始就太大"。**"按宿主高算"这句话对，但那个数一直是错的。**
        val hostH = if (etContent.height > 0) etContent.height else resources.displayMetrics.heightPixels
        // ★ radius 的含义已改：现在指「**核半径 Rc**」（皮肤位图的跨度 = 3.6 × Rc）
        //   用户定案：核直径 = 画面高 × 8% ⇒ Rc = 高 × 4%
        h.setRadius((hostH * 0.040f).coerceAtLeast(dp(9f).toFloat()))
        h.radiusMax = (hostH * 0.0625f).coerceAtLeast(dp(14f).toFloat())
        h.diskOuter = 2.4f                       // 盘的外缘倍数（别太大，否则贴边就被切）
        val minY = dp(50f).toFloat()
        val maxY = (etContent.height - dp(50f)).coerceAtLeast(dp(50f)).toFloat()
        // ★ 召唤在**光标位置**（用户要的新交互）
        val cur = etContent.selectionStart.coerceIn(0, (t.length - 1).coerceAtLeast(0))
        val curLine = lay.getLineForOffset(cur)
        val cxx = lay.getPrimaryHorizontal(cur) + padX
        val cyy = ((lay.getLineTop(curLine) + lay.getLineBottom(curLine)) / 2f + padY)
            .coerceIn(minY, maxY)
        h.moveTo(cxx, cyy)
        // ★ 保证整颗（含吸积盘）都在正文区里
        h.clampInto(etContent.width, etContent.height, dp(6f).toFloat())

        // ★ 先采样位置，再删
        h.alwaysVisible = true          // 让它留在屏幕上，把字一颗颗扫掉
        holeSummoned = false
        h.suck(
            t.subSequence(a, b).toString(), lay, a, b,
            etContent.textSize, etContent.typeface, padX, padY
        )

        if (preview) {
            // ★ 召唤：洞留在屏幕上，**字一个都不动** —— 你可以按住它拖到别处
            h0.alwaysVisible = true
            holeSummoned = true
            etContent.invalidate()
            Toast.makeText(this, "黑洞已召唤 · 按住它拖动（再点一次收回）", Toast.LENGTH_SHORT).show()
            return
        }

        commit()
        suppress = true
        try {
            t.delete(a, b)
        } catch (e: Exception) {
            Logs.e("EditActivity", e, "黑洞删除失败")
        } finally {
            suppress = false
        }
        rebuildFolds()
        autoSave()
        etContent.invalidate()
        Toast.makeText(this, "已吞噬（撤销可救）", Toast.LENGTH_SHORT).show()
    }

    // ───────────────────────── 折叠 ─────────────────────────

    /** 上次见过的折叠标记（span → 当时的位置），用来做「标记被删掉」的对账 */
    private val lastFolds = HashMap<FoldSpan, Int>()
    private var foldFixing = false

    /**
     * 把选中的那段文字折成一行（没选中就折光标所在的整段）。
     * 做法：把原文从正文里**取出来**（挂在 [FoldSpan] 上），原地留一个占位字符。
     */
    private fun foldSelection() {
        val t = etContent.text
        val range = selRange()
        val a0 = range.first
        val b = range.second
        if (b - a0 < 2) {
            Toast.makeText(this, "先选中要折叠的内容（或把光标放进某一段）", Toast.LENGTH_SHORT).show()
            return
        }

        // ★ 保留第一行：折叠从「第一行的**显示行**行尾」开始。
        //   ⚠️ 原来找的是 `\n`（**硬回车**）✗ —— 而笔记是**自动换行**的：
        //   屏幕上看着 3 行，文字里一个回车都没有 → 一路找到选区末尾都没找到 →
        //   判成"只有一行，没什么可折的" ✗（用户实测；且"不是 100% 触发"= 选中里恰好含回车时就好用）
        //   **"行"是视觉概念，不是字符概念。**
        val a: Int = etContent.layout?.let { lay ->
            lay.getLineEnd(lay.getLineForOffset(a0)).coerceAtMost(b)
        } ?: run {
            var nl = a0
            while (nl < b && t[nl] != '\n') nl++
            nl
        }
        if (b - a < 2) {
            Toast.makeText(this, "这段只有一行，没什么可折的", Toast.LENGTH_SHORT).show()
            return
        }

        // ★ 连 span 一起藏（里面可能有图片 / 加粗 / 引用）。
        //   只存文字的话，展开后图片会退化成 U+FFFC —— 也就是那个写着「OBJ」的框。
        val hidden = SpannableStringBuilder(t.subSequence(a, b))
        if (hidden.isBlank()) return
        if (hidden.toString().indexOf(RichText.FOLD_MARK) >= 0) {
            Toast.makeText(this, "选中的内容里已经有折叠标记了", Toast.LENGTH_SHORT).show()
            return
        }

        commit()
        t.delete(a, b)
        t.insert(a, RichText.FOLD_MARK.toString())
        val span = FoldSpan(hidden, d)
        t.setSpan(span, a, a + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        etContent.setSelection((a + 1).coerceAtMost(t.length))
        autoSave()
        Toast.makeText(
            this,
            "已折叠 " + span.lines() + " 行（首行保留）· 点它展开",
            Toast.LENGTH_SHORT
        ).show()
    }

    /** 展开：把藏起来的原文放回去，并删掉占位字符 */
    private fun expandFold(span: FoldSpan) {
        val t = etContent.text
        val st = t.getSpanStart(span)
        if (st < 0) return
        commit()
        val hidden = span.hidden
        // ★ 先"销账"：否则下面 replace 触发的 afterTextChanged 会以为"标记被删了"，又把原文插一遍
        //   —— 结果就是原文重复两遍。这是子代理抓到的坑。
        lastFolds.remove(span)
        foldFixing = true
        try {
            t.removeSpan(span)
            t.replace(st, (st + 1).coerceAtMost(t.length), hidden)
            etContent.setSelection((st + hidden.length).coerceAtMost(t.length))
        } catch (e: Exception) {
            Logs.e("EditActivity", e, "展开折叠失败")
        } finally {
            foldFixing = false
        }
        autoSave()
    }

    /** 重新登记所有折叠标记（打开笔记后、undo/redo 之后都要调用） */
    private fun rebuildFolds() {
        try {
            val t = etContent.text
            lastFolds.clear()
            t.getSpans(0, t.length, FoldSpan::class.java).forEach { lastFolds[it] = t.getSpanStart(it) }
        } catch (e: Exception) {
            Logs.e("EditActivity", e, "登记折叠标记失败")
        }
    }

    /**
     * 对账：如果某个折叠标记**消失了**（用户把它删了），就把藏起来的原文放回去。
     *
     * 为什么必须这样：删掉一个占位字符只按一下退格，却会连累 5、6 行文字一起消失 ——
     * 那是「**一下退格毁掉一段话**」，绝对不能接受。
     * 所以规矩是：**删掉折叠标记 = 展开它，而不是丢掉内容。**
     */
    private fun guardFolds() {
        if (foldFixing || suppress) return
        val t = etContent.text
        if (lastFolds.isEmpty()) {
            // 兜底：正常路径下 onCreate / applySnap 已经登记过了
            rebuildFolds()
            return
        }
        val gone = ArrayList<Pair<FoldSpan, Int>>()
        for ((sp, at) in lastFolds) if (t.getSpanStart(sp) < 0) gone.add(sp to at)
        if (gone.isNotEmpty()) {
            foldFixing = true
            try {
                // 从后往前插，避免前面的插入让后面的位置失效
                gone.sortedByDescending { it.second }.forEach { pair ->
                    t.insert(pair.second.coerceIn(0, t.length), pair.first.hidden)
                }
                Logs.w("EditActivity", "折叠标记被删 → 已自动展开并放回 " + gone.size + " 处原文")
            } catch (e: Exception) {
                Logs.e("EditActivity", e, "折叠回填失败")
            } finally {
                foldFixing = false
            }
        }
        lastFolds.clear()
        rebuildFolds()
    }

    private val watcher = object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        override fun afterTextChanged(s: Editable?) {
            guardFolds()
            scheduleFloatRefresh()
            if (suppress) return
            autoSave()
            val now = System.currentTimeMillis()
            if (now - lastChangeAt > 1000) {
                prevSnap?.let { undoStack.addLast(it) }
                if (undoStack.size > 80) undoStack.removeFirst()
                redoStack.clear()
            }
            lastChangeAt = now
            prevSnap = snapshot()
            updateButtons()
        }
    }

    private fun autoSave() {
        val n = Repo.byId(noteId) ?: return
        Repo.update(
            n.copy(
                title = etTitle.text.toString(),
                content = RichText.toJsonKeeping(etContent.text, d, extraJson),
                wall = noteWall,
                updatedAt = System.currentTimeMillis()
            )
        )
        updateMeta()
    }

    private fun updateMeta() {
        val df = SimpleDateFormat("M月d日", Locale.CHINA)
        val ts = Repo.byId(noteId)?.updatedAt ?: System.currentTimeMillis()
        tvMeta.text = df.format(Date(ts)) + " · " + etContent.text.length + " 字"
    }

    private fun updateButtons() {
        findViewById<ImageView>(R.id.tvUndo).alpha = if (undoStack.isEmpty()) 0.3f else 1f
        findViewById<ImageView>(R.id.tvRedo).alpha = if (redoStack.isEmpty()) 0.3f else 1f
    }

    override fun onPause() {
        super.onPause()
        // ★ 内容变了 → 把"打开时的样子"留下，下次进来就能撤回去
        try {
            if (openedId > 0 && openedContent != null) {
                val now = RichText.toJson(etContent.text, d)
                if (now != openedContent) {
                    Settings.setPrevNote(openedId, openedTitle ?: etTitle.text.toString(), openedContent!!)
                } else {
                    Settings.setPrevNote(openedId, null, null)
                }
            }
        } catch (e: Exception) {
            Logs.e("EditActivity", e, "离页留快照失败")
        }
    }

    override fun onResume() {
        super.onResume()
        applyLook()
    }

    override fun onBackPressed() {
        if (showingLook) toggleLook() else super.onBackPressed()
    }

    private fun applyLook() {
        // 这条笔记自己的壁纸，挂到「窗口背景」：键盘弹出时窗口不缩放，壁纸不跟着动
        val custom = File(filesDir, "wallnote_" + noteId + ".jpg")
        val base = Settings.drawableFor(this, noteWall, custom, "note")
        val scrimLayer = android.graphics.drawable.ColorDrawable(Settings.paperColor("note"))
        scrimLayer.alpha = Settings.scrim("note") * 255 / 100
        window.setBackgroundDrawable(android.graphics.drawable.LayerDrawable(arrayOf(base, scrimLayer)))
        findViewById<View>(R.id.bgBase).visibility = View.GONE
        findViewById<View>(R.id.bgImage).visibility = View.GONE
        findViewById<View>(R.id.bgScrim).visibility = View.GONE
    }

    private fun toggleLook() {
        showingLook = !showingLook
        lookInner.visibility = if (showingLook) View.VISIBLE else View.GONE
        fmtScroll.visibility = if (showingLook) View.GONE else View.VISIBLE
        if (showingLook) {
            val imm = getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
            imm.hideSoftInputFromWindow(etContent.windowToken, 0)
        }
    }

    private fun startCropFor(uri: Uri) {
        try {
            val src = File(cacheDir, "crop_src_note.jpg")
            contentResolver.openInputStream(uri)?.use { input ->
                src.outputStream().use { out -> input.copyTo(out) }
            }
            cropResult.launch(
                Intent(this, CropActivity::class.java)
                    .putExtra("src", src.absolutePath)
                    .putExtra("target", "note")
                    .putExtra("outPath", File(filesDir, "wallnote_" + noteId + ".jpg").absolutePath)
            )
        } catch (e: Exception) {
            Toast.makeText(this, "图片读取失败", Toast.LENGTH_SHORT).show()
        }
    }
}

class ShadowSpan : CharacterStyle() {
    override fun updateDrawState(tp: TextPaint) {
        tp.setShadowLayer(4f, 0f, 2f, 0x66000000)
    }
}

/** 加强版加粗：真·粗体字面 + 仿粗体叠加，笔笔更厚、"加深"明显 */
class BoldSpan : CharacterStyle() {
    override fun updateDrawState(tp: TextPaint) {
        tp.typeface = Typeface.create(tp.typeface ?: Typeface.DEFAULT, Typeface.BOLD)
        tp.isFakeBoldText = true
    }
}

class QuoteBarSpan(private val widthPx: Int, private val color: Int) : LeadingMarginSpan {    override fun getLeadingMargin(first: Boolean): Int = widthPx * 3
    override fun drawLeadingMargin(
        c: Canvas?, p: Paint?, x: Int, dir: Int, top: Int, baseline: Int,
        bottom: Int, text: CharSequence?, start: Int, end: Int, first: Boolean, layout: Layout?
    ) {
        if (first && c != null && p != null) {
            val oldStyle = p.style
            val oldColor = p.color
            p.style = Paint.Style.FILL
            p.color = color
            c.drawRect(x.toFloat(), top.toFloat(), (x + widthPx).toFloat(), bottom.toFloat(), p)
            p.style = oldStyle
            p.color = oldColor
        }
    }
}

/**
 * 格式按钮上的「S」：**自己画那条删除线**。
 *
 * 为什么不用 `Paint.STRIKE_THRU_TEXT_FLAG` —— 系统画的那条线**又细又短**
 * （粗细由字体度量决定，长度只跟字形一样宽），在这一排方按钮里几乎看不出来。
 * 自己画就能同时做到：**更粗**（0.09 字高，下限 1.6dp）+ **两边各伸出去 0.24 字宽**。
 */
class StrikeLabel @JvmOverloads constructor(
    context: android.content.Context,
    attrs: android.util.AttributeSet? = null
) : androidx.appcompat.widget.AppCompatTextView(context, attrs) {

    private val deco = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val s = text?.toString() ?: return
        if (s.isEmpty()) return
        val fs = textSize
        deco.color = currentTextColor
        deco.strokeWidth = (fs * 0.09f)
            .coerceAtLeast(resources.displayMetrics.density * 1.6f)

        // 按钮是方的、文字用 gravity=CENTER 居中 → 直接按视图中心算，不依赖 Layout 的对齐
        val tw = paint.measureText(s)
        val cx = width / 2f
        val extra = fs * 0.24f                     // 两边各伸出去一点
        val fm = paint.fontMetrics
        val y = baseline + (fm.ascent + fm.descent) / 2f   // 字的视觉中线
        canvas.drawLine(cx - tw / 2f - extra, y, cx + tw / 2f + extra, y, deco)
    }
}

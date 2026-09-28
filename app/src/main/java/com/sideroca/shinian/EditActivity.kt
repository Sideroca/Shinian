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
    private lateinit var etTitle: EditText
    private lateinit var etContent: NoteEditText
    private lateinit var tvMeta: TextView

    private data class Snap(val title: String, val content: SpannableStringBuilder)

    private val undoStack = ArrayDeque<Snap>()
    private val redoStack = ArrayDeque<Snap>()
    private var prevSnap: Snap? = null
    private var lastChangeAt = 0L
    private var suppress = false

    private lateinit var lookBar: LookBar
    private lateinit var lookInner: LinearLayout
    private lateinit var fmtScroll: HorizontalScrollView
    private var showingLook = false

    private val pickWall = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) startCropFor(uri)
    }
    private val imageResult = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) insertImage(uri)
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

        etTitle = findViewById(R.id.etTitle)
        etContent = findViewById(R.id.etContent)
        tvMeta = findViewById(R.id.tvMeta)

        findViewById<TextView>(R.id.tvChip3).text = note.folder
        etTitle.setText(note.title)
        etContent.setText(RichText.fromJson(this, note.content, d))
        etContent.setSelection(etContent.text.length)
        updateMeta()
        // 键盘不自动弹：不主动聚焦；双击正文/标题才唤出键盘
        etTitle.showSoftInputOnFocus = false
        etContent.showSoftInputOnFocus = false
        etTitle.clearFocus()
        etContent.clearFocus()
        etContent.onImageTap = { span -> showImageSizeDialog(span) }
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
        findViewById<TextView>(R.id.tvShare).setOnClickListener { shareDialog() }

        lookInner = findViewById(R.id.lookInner)
        fmtScroll = findViewById(R.id.fmtScroll)
        lookBar = LookBar(this, { noteWall }, { v -> noteWall = v; autoSave() }, "note", { File(filesDir, "wallnote_" + noteId + ".jpg") }, { applyLook() }, { pickWall.launch("image/*") })
        lookBar.attach(lookInner)
        findViewById<ImageView>(R.id.tvUndo).setOnClickListener { undo() }
        findViewById<ImageView>(R.id.tvRedo).setOnClickListener { redo() }

        prevSnap = snapshot()
        etTitle.addTextChangedListener(watcher)
        etContent.addTextChangedListener(watcher)
        updateButtons()

        fmtButton("B") { toggleBold() }
        fmtButton("I") { toggleStyle(Typeface.ITALIC) }
        fmtButton("U") { toggleSimple(UnderlineSpan::class.java) { UnderlineSpan() } }
        fmtButton("S") { toggleSimple(StrikethroughSpan::class.java) { StrikethroughSpan() } }
        fmtButton("阴影") { toggleSimple(ShadowSpan::class.java) { ShadowSpan() } }
        fmtButton("A-") { changeSize(false) }
        fmtButton("A+") { changeSize(true) }
        fmtButton("❝") { toggleQuote() }
        fmtButton("—") { insertDivider() }
        fmtButton("插图") { imageResult.launch("image/*") }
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

    private fun fmtButton(label: String, action: () -> Unit) {
        val row = findViewById<LinearLayout>(R.id.fmtRow)
        val b = TextView(this).apply {
            text = label
            textSize = 13f
            maxLines = 1
            setTextColor(ContextCompat.getColor(this@EditActivity, R.color.ink))
            setPadding(dp(12f), dp(7f), dp(12f), dp(7f))
            background = ContextCompat.getDrawable(this@EditActivity, R.drawable.bg_btn_line)
            isClickable = true
            setOnClickListener { action(); autoSave() }
        }
        val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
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
        val spans = t.getSpans(a, b, RelativeSizeSpan::class.java)
        // 选区字号混排时：以「选区起点处」的字号为基准 —— 先统一，再整体加减一档
        val base = spans.filter { t.getSpanStart(it) >= 0 }
            .minByOrNull { t.getSpanStart(it) }?.sizeChange ?: curSize
        var lo = a
        var hi = b
        for (s in spans) {
            val st = t.getSpanStart(s)
            val en = t.getSpanEnd(s)
            if (st >= 0 && st < lo) lo = st
            if (en > hi) hi = en
        }
        spans.forEach { t.removeSpan(it) }
        var next = if (up) (base * 1.12f).coerceAtMost(2.4f) else (base * 0.89f).coerceAtLeast(0.6f)
        if (next <= 0.99f || next >= 1.01f) {
            // INCLUSIVE：继续输入的文字会"长进"这个范围 —— A+ 之后接着打字，字号得以延续
            t.setSpan(RelativeSizeSpan(next), lo, hi, Spanned.SPAN_INCLUSIVE_INCLUSIVE)
        } else {
            next = 1f
        }
        curSize = next
        autoSave()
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

    private fun insertImage(uri: Uri) {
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
            val seg = "\n\uFFFC\n"
            etContent.text.insert(pos, seg)
            val imgPos = pos + 1
            val maxW = (etContent.width - dp(44f)).coerceAtLeast(dp(120f))
            val w = maxW.coerceAtMost(bmp.width).coerceAtLeast(dp(96f))
            etContent.text.setSpan(RichImageSpan(this, bmp, file.absolutePath, w), imgPos, imgPos + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            etContent.setSelection(imgPos + 2)
            etContent.invalidate()
        } catch (e: Exception) {
            Toast.makeText(this, "图片插入失败", Toast.LENGTH_SHORT).show()
        }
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

    private fun showImageSizeDialog(span: RichImageSpan) {
        val maxW = (etContent.width - dp(44f)).coerceAtLeast(dp(120f))
        val minW = (maxW * 0.25f).toInt()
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
            override fun onStopTrackingTouch(sb: android.widget.SeekBar?) {}
        })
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
            body.append(etContent.text.toString())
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
            if (H > 16000) H = 16000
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
        prevSnap = snapshot()
        lastChangeAt = System.currentTimeMillis()
        autoSave()
        updateButtons()
    }

    private val watcher = object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        override fun afterTextChanged(s: Editable?) {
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
                content = RichText.toJson(etContent.text, d),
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

class QuoteBarSpan(private val widthPx: Int, private val color: Int) : LeadingMarginSpan {
    override fun getLeadingMargin(first: Boolean): Int = widthPx * 3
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

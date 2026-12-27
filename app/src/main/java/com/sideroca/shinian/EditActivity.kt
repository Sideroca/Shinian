package com.sideroca.shinian

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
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
import android.widget.PopupWindow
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
    /** 当前这篇笔记实际采用的正文基准字号（sp）；改过字号的笔记会被冻结，不跟随全局默认 */
    private var noteBaseSizeSp = 15f
    /** 透传用：原文里「本类读不懂的键」，保存时原样带回去 */
    private var extraJson: org.json.JSONObject? = null
    private lateinit var etTitle: PaperTitleEditText
    /** ★ 黑洞是否被召唤着（「黑洞·预览」是个开关） */
    private var holeSummoned = false
    /** 吞噬后延迟删除：字先被洞吃掉，正文布局等动画结束再回流 */
    private var pendingHoleDelete: Runnable? = null
    private var pendingHoleSpan: HoleHideSpan? = null
    private var pendingHoleA = -1
    private var pendingHoleB = -1
    /** 吞噬启动也有令牌：键盘收起/页面离开时取消尚未开始的动画 */
    private var holeEatToken = 0

    /** 只在绘制时把字变透明；不会被 RichText.toJson 序列化，动画中途自动保存也不会把正文存成隐身 */
    private class HoleHideSpan : android.text.style.CharacterStyle() {
        override fun updateDrawState(tp: android.text.TextPaint) {
            tp.alpha = 0
        }
    }

    private lateinit var etContent: NoteEditText
    private lateinit var tvMeta: TextView
    private lateinit var holePreview: HolePreviewView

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
    private var fmtDrawerOpen = false
    private var fmtDrawerAnimator: android.animation.ValueAnimator? = null
    private var fmtBarHeight = 0
    private val paperBackdropButtons = ArrayList<TextView>()
    private lateinit var mathRenderer: MathRenderer
    private var animatedWall: android.graphics.drawable.AnimatedImageDrawable? = null
    private var wallVideoPath: String? = null
    private var wallVideoW = 0
    private var wallVideoH = 0
    private var noteVideoToken = -1L
    private var handedOffToHome = false

    /** 系统相册页（图片+视频合一）：图片裁剪，GIF/动态图/视频作为本笔记动态壁纸 */
    private val pickWall = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) handlePickedWall(uri)
    }

    /** 独立封面视频选择（只改卡片封面，不动笔记内部壁纸/正文） */
    private val pickCoverVideo = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) setCoverVideo(uri)
    }

    private val noteVideoCropResult = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == RESULT_OK) {
            val i = res.data
            Settings.setNoteDynCrop(
                noteId,
                i?.getFloatExtra("focusX", 0.5f) ?: 0.5f,
                i?.getFloatExtra("focusY", 0.5f) ?: 0.5f,
                i?.getFloatExtra("zoom", 1f) ?: 1f
            )
            applyLook()
            Toast.makeText(this, "已更新笔记视频取景", Toast.LENGTH_SHORT).show()
        }
    }

    private val coverVideoCropResult = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == RESULT_OK) {
            val i = res.data
            Settings.setNoteCoverCrop(
                noteId,
                i?.getFloatExtra("focusX", 0.5f) ?: 0.5f,
                i?.getFloatExtra("focusY", 0.5f) ?: 0.5f,
                i?.getFloatExtra("zoom", 1f) ?: 1f
            )
            Settings.setNoteCoverWall(noteId, DynamicWall.PAGE_VIDEO)
            if (::lookBar.isInitialized) lookBar.rebuild()
            Toast.makeText(this, "已设置独立封面视频（含取景）", Toast.LENGTH_SHORT).show()
        }
    }

    private fun setCoverVideo(uri: Uri) {
        val dest = DynamicWall.coverFile(filesDir, DynamicWall.PAGE_VIDEO, noteId)
        VideoPlayback.release("card:$noteId", null)
        if (!DynamicWall.copyUri(this, uri, dest)) {
            Toast.makeText(this, "封面视频读取失败", Toast.LENGTH_SHORT).show()
            return
        }
        coverVideoCropResult.launch(
            Intent(this, VideoCropActivity::class.java)
                .putExtra("video", dest.absolutePath)
                .putExtra("aspect", 150f / 138f)
                .putExtra("focusX", Settings.noteCoverCropX(noteId))
                .putExtra("focusY", Settings.noteCoverCropY(noteId))
                .putExtra("zoom", Settings.noteCoverCropZ(noteId))
        )
    }

    private fun coverSummaryText(): String {
        val c = Settings.noteCoverWall(noteId)
        val f = DynamicWall.coverFile(filesDir, c, noteId)
        return when {
            DynamicWall.kind(c).isNotEmpty() && f.exists() && f.length() > 0 ->
                "独立封面视频（点击更改）"
            DynamicWall.kind(noteWall).isNotEmpty() ->
                "跟随笔记内部视频（点击可另选封面）"
            else -> "未设置（点击选择封面视频）"
        }
    }

    private fun showCoverDialog() {
        val items = arrayOf("跟随笔记内部视频（默认）", "选择独立封面视频", "清除独立封面，恢复跟随")
        AlertDialog.Builder(this)
            .setTitle("笔记封面视频 · 首页卡片缩略图")
            .setItems(items) { _, which ->
                when (which) {
                    0, 2 -> {
                        Settings.setNoteCoverWall(noteId, "")
                        // 旧卡片独立封面会话可能还在，主动释放，确保回首页后一定按内部视频重建封面
                        VideoPlayback.release("card:$noteId", null)
                        if (::lookBar.isInitialized) lookBar.rebuild()
                        Toast.makeText(this, "封面已恢复跟随笔记内部视频/壁纸", Toast.LENGTH_SHORT).show()
                    }
                    1 -> pickCoverVideo.launch("video/*")
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun looksAnimatedWall(uri: Uri): Boolean {
        val mime = contentResolver.getType(uri) ?: ""
        if (mime.contains("gif", ignoreCase = true)) return true
        return try {
            contentResolver.openInputStream(uri)?.use { ins ->
                val buf = ByteArray(64 * 1024)
                val n = ins.read(buf)
                if (n <= 0) return@use false
                val head = String(buf, 0, minOf(n, 12), Charsets.ISO_8859_1)
                if (head.startsWith("GIF8")) return@use true
                val body = String(buf, 0, n, Charsets.ISO_8859_1)
                if (body.contains("WEBP") && (body.contains("ANIM") || body.contains("ANMF"))) return@use true
                if (body.contains("PNG") && body.contains("acTL")) return@use true
                false
            } ?: false
        } catch (_: Throwable) {
            false
        }
    }

    private fun handlePickedWall(uri: Uri) {
        val mime = contentResolver.getType(uri) ?: ""
        when {
            mime.startsWith("video/") -> setNoteDynamicWall(uri, "video")
            looksAnimatedWall(uri) -> setNoteDynamicWall(uri, "gif")
            else -> startCropFor(uri)
        }
    }

    private fun setNoteDynamicWall(uri: Uri, kind: String) {
        val w = DynamicWall.wallValue(kind)
        val dest = DynamicWall.noteFile(filesDir, w, noteId)
        // 换视频前先释放本笔记旧视频会话（以及首页该卡片旧会话），避免旧 MediaPlayer 占着同名文件
        VideoPlayback.release("note:$noteId", null)
        VideoPlayback.release("card:$noteId", null)
        noteVideoToken = -1L
        wallVideoPath = null
        wallVideoW = 0
        wallVideoH = 0
        if (!DynamicWall.copyUri(this, uri, dest)) {
            Toast.makeText(this, "壁纸读取失败", Toast.LENGTH_SHORT).show()
            return
        }
        noteWall = w
        autoSave()
        if (::lookBar.isInitialized) lookBar.rebuild()
        applyLook()
        Toast.makeText(
            this,
            if (kind == "video") "已设置本笔记视频壁纸（静音循环）" else "已设置本笔记动态图壁纸",
            Toast.LENGTH_SHORT
        ).show()
        if (kind == "video") {
            noteVideoCropResult.launch(
                Intent(this, VideoCropActivity::class.java)
                    .putExtra("video", dest.absolutePath)
                    .putExtra("aspect", DynamicWall.windowAspect(this))
                    .putExtra("focusX", Settings.noteDynCropX(noteId))
                    .putExtra("focusY", Settings.noteDynCropY(noteId))
                    .putExtra("zoom", Settings.noteDynCropZ(noteId))
            )
        }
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
        const val IMG_MIN_W_DP = 10f
        /** 行内图的默认宽度 = 正文宽度 × 此比例（要留出两侧文字的位置） */
        const val INLINE_W_RATIO = 0.38f
    }

    /** 图片可用最大宽度（正文宽度减去左右留白） */
    private fun imgMaxW(): Int = (etContent.width - dp(44f)).coerceAtLeast(dp(120f))

    /**
     * 图片可用最小宽度。
     *
     * 用户要的「最小 = 单行文字的高度」：按图片宽高比反推宽度，
     * 让 targetHeight ≈ 一行正文的高度。再加一个 10dp 的触摸下限。
     */
    private fun imgMinW(maxW: Int, bmp: Bitmap): Int {
        // 用「当前真实的一行高度」反推宽度；ceil 一点点，保证缩到最小时
        // 图高至少有一行字，旁排时第一行不会被挤到图片下沿之外。
        val layoutH = etContent.layout?.let { l ->
            if (l.lineCount > 0) (l.getLineBottom(0) - l.getLineTop(0)).toFloat() else 0f
        } ?: 0f
        val lineH = maxOf(layoutH, etContent.lineHeight.toFloat()).coerceAtLeast(1f) + 1f
        val byLine = kotlin.math.ceil(lineH * bmp.width / bmp.height).toInt()
        return maxOf(byLine, dp(IMG_MIN_W_DP)).coerceIn(1, (maxW - 1).coerceAtLeast(1))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        Themes.applyTheme(this)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_edit)
        applyEditEdgeInsets()
        mathRenderer = MathRenderer(this)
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
        holePreview = findViewById(R.id.holePreview)
        // 预览把整页都拍成快照后，工具栏是点不到的；右上角这个 ✕ 是唯一出口
        holePreview.onCloseRequest = { holeSuck(true) }

        findViewById<TextView>(R.id.tvChip3).text = note.folder
        etTitle.setText(note.title)
        // ★ 只有 JSON 本身解析失败才算格式错误；
        //   合法空正文 {"t":"","s":[]} 也会解析成空 Spannable，不能误报“格式有问题”
        val parsed = RichText.fromJsonOrNull(this, note.content, d)
        val loaded: CharSequence
        if (parsed == null) {
            // 最后一道保险：把正文原文捞回来，绝不能让编辑框空着
            // （空着 → 自动保存会把整篇覆盖成空 → 用户的笔记就真的没了）
            loaded = android.text.SpannableStringBuilder(RichText.rawText(note.content))
            if (note.content.isNotBlank()) {
                Toast.makeText(this, "这篇笔记的格式有点问题，已按纯文本打开（正文未丢）", Toast.LENGTH_LONG).show()
                Logs.w("EditActivity", "正文 JSON 解析失败 → 已回退纯文本，id=" + noteId)
            }
        } else {
            loaded = parsed
        }
        etContent.setTextProgrammatic(loaded)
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
        etContent.onImageTap = { span -> showImageViewer(span) }
        etContent.onImageLongPress = { span -> showImageSizeDialog(span) }
        etContent.onFoldTap = { span -> expandFold(span) }
        etContent.onFoldLongPress = { span -> showFoldTitleDialog(span) }
        etContent.onFoldTitleTap = { span -> showFoldTitleDialog(span) }
        etContent.onMathTap = { span -> showFormulaDialog(span) }
        etContent.postDelayed({ scheduleMathRenders() }, 80)
        etContent.onPlainPaste = { txt ->
            // Gemini 诗歌复制后每行带 >；提示用户「清理」里有一键去掉
            if (Cleanup.geminiQuote().regex.containsMatchIn(txt)) {
                Toast.makeText(
                    this,
                    "已按纯文本粘贴 · 检测到行首 >，可用格式栏「清理」一键去掉",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
        // 触摸策略：单击 = 浏览/放光标（不弹键盘）；双击 = 唤出键盘；外观栏打开时点一下 = 收起
        installTouch(etTitle)
        installTouch(etContent)

        // 正文字体（全局设置：宋体 / 黑体 / 文楷 / 行书 / 小薇宋 / 等宽）
        val tfBody = Fonts.typeface(this, Settings.editorFont())
        etTitle.typeface = tfBody
        etContent.typeface = tfBody
        // 笔记正文基准字号：没改过字号的笔记跟随设置页默认；内部改过字号的笔记用冻结值，不受全局默认变化影响
        noteBaseSizeSp = resolveNoteBaseSize(etContent.text)
        etContent.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, noteBaseSizeSp)
        applyEditorTextColors()
        applyBodyStroke()

        // 燃烧特效（闪译同款，编辑框内自绘）＋ 轻微噼啪声
        BurnSound.warmUp(this)
        etContent.onBurn = { BurnSound.play(this) }
        // 回车也响一下：用户点名要「删除文字的那种声音」。
        // force=true 绕过 140ms 节流 —— 连续回车时每一行都该有回执。
        etContent.onNewline = { BurnSound.play(this, force = true) }
        // 光标样式（系统默认 / 火把 / 自定义导入）——「外观 → 自定义外观」里可换
        Cursors.apply(this, etContent)
        // 段落间距（挂在换行符上；不影响段内行距）
        applyParagraphGaps()

        findViewById<TextView>(R.id.tvBack3).setOnClickListener { if (showingLook) toggleLook() else finish() }
        findViewById<TextView>(R.id.tvDone).setOnClickListener {
            if (showingLook) {
                toggleLook()
            } else {
                Toast.makeText(this, "已保存", Toast.LENGTH_SHORT).show()
                finish()
            }
        }

        findViewById<TextView>(R.id.tvLook).setOnClickListener {
            // 面板从底部展开有 ~150ms 动画；手指连点时第二次会被当成“收起”，
            // 看起来就像“点好几下才弹出来”。这里做一个很短的防抖。
            val now = android.os.SystemClock.uptimeMillis()
            if (now - lastLookTap < 420L) return@setOnClickListener
            lastLookTap = now
            toggleLook()
        }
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
        // 格式栏最外层抢存选区：比每个按钮自己的 ACTION_DOWN 更早，
        // 系统来不及在触摸分发给子 View 之前把选区收掉。
        findViewById<FormatRow>(R.id.fmtRow)?.onAnyDown = { captureToolbarSelection() }
        lookBar = LookBar(
            this, { noteWall }, { v -> noteWall = v; autoSave() }, "note",
            { File(filesDir, "wallnote_" + noteId + ".jpg") }, { applyLook() },
            {
                pickWall.launch(
                    androidx.activity.result.PickVisualMediaRequest(
                        ActivityResultContracts.PickVisualMedia.ImageAndVideo
                    )
                )
            },
            showPreview = false,
            scrimGet = { Settings.noteScrim(noteId) },
            scrimSet = { Settings.setNoteScrim(noteId, it) },
            textAlphaGet = { Settings.noteTextAlpha(noteId) },
            textAlphaSet = { Settings.setNoteTextAlpha(noteId, it) },
            cropXGet = { Settings.noteCardCropX(noteId) },
            cropXSet = { Settings.setNoteCardCropX(noteId, it) },
            cropYGet = { Settings.noteCardCropY(noteId) },
            cropYSet = { Settings.setNoteCardCropY(noteId, it) },
            thumbScrimGet = { Settings.noteCardScrim(noteId) },
            thumbScrimSet = { Settings.setNoteCardScrim(noteId, it) },
            coverSummary = { coverSummaryText() },
            onCoverClick = { showCoverDialog() }
        )
        lookBar.attach(lookInner)
        setupDynamicWallVideo()
        findViewById<ImageView>(R.id.tvUndo).setOnClickListener { undo() }
        findViewById<ImageView>(R.id.tvRedo).setOnClickListener { redo() }
        val editIconTint = Themes.color(this, R.attr.cInk)
        findViewById<ImageView>(R.id.tvUndo).setColorFilter(editIconTint)
        findViewById<ImageView>(R.id.tvRedo).setColorFilter(editIconTint)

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
        // 打开笔记先跑一遍图旁排：否则图片会以“原来的大图”状态躺在正文里，
        // 直到用户碰一下文字才重排（用户看到的就是“图中/图下”）。
        scheduleFloatRefresh()
        etContent.postDelayed({ scheduleFloatRefresh() }, 220)

        val fmtRow1 = findViewById<FormatRow>(R.id.fmtRow)
        val dRow1 = findViewById<FormatRow>(R.id.fmtDrawerRow1)
        val dRow2 = findViewById<FormatRow>(R.id.fmtDrawerRow2)
        val dRow3 = findViewById<FormatRow>(R.id.fmtDrawerRow3)
        val dRow4 = findViewById<FormatRow>(R.id.fmtDrawerRow4)
        fmtRow1.onAnyDown = { captureToolbarSelection() }
        fmtRow1.onPullUp = { openFmtDrawer() }
        fmtRow1.onPullDown = { closeFmtDrawer() }
        for (row in listOf(dRow1, dRow2, dRow3, dRow4)) {
            row.onAnyDown = { captureToolbarSelection() }
            row.onPullDown = { closeFmtDrawer() }
        }

        // 抽屉面板像键盘一样从底部升起：圆角顶边 + 顶部细把手
        val drawer = findViewById<View>(R.id.fmtDrawer)
        val drawerColor = Themes.color(this, R.attr.cCard)
        val topR = dp(20f).toFloat()
        drawer.background = android.graphics.drawable.GradientDrawable().apply {
            shape = android.graphics.drawable.GradientDrawable.RECTANGLE
            setColor(drawerColor)
            cornerRadii = floatArrayOf(topR, topR, topR, topR, 0f, 0f, 0f, 0f)
        }
        drawer.elevation = dp(8f).toFloat()
        val handle = findViewById<View>(R.id.fmtDrawerHandle)
        handle.background = android.graphics.drawable.GradientDrawable().apply {
            shape = android.graphics.drawable.GradientDrawable.RECTANGLE
            cornerRadius = dp(2f).toFloat()
            setColor(PaperBackdropPainter.withAlpha(Themes.color(this@EditActivity, R.attr.cSub), 110))
        }
        // 顶部灰色把手区域：按住往下滑也能收起抽屉（之前只有按钮行支持下滑，把手没反应）
        val grip = findViewById<View>(R.id.fmtDrawerGrip)
        var gripDownX = 0f
        var gripDownY = 0f
        var gripStartH = 0
        grip.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    gripDownX = e.rawX
                    gripDownY = e.rawY
                    v.alpha = 0.7f
                    fmtDrawerAnimator?.cancel()
                    fmtDrawerAnimator = null
                    val measured = measureFmtDrawerHeight(drawer)
                    gripStartH = if (measured > 0) measured else drawer.height.coerceAtLeast(dp(80f))
                    val lp = drawer.layoutParams
                    lp.height = gripStartH
                    drawer.layoutParams = lp
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    // 跟手下降：手指不松开，抽屉只降低不消失
                    val dy = e.rawY - gripDownY
                    val lp = drawer.layoutParams
                    val nh = if (dy > 0f) (gripStartH - dy).toInt().coerceAtLeast(dp(8f)) else gripStartH
                    if (lp.height != nh) {
                        lp.height = nh
                        drawer.layoutParams = lp
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.alpha = 1f
                    val curH = drawer.height.coerceAtLeast(dp(8f))
                    val moved = gripStartH - curH
                    val dismissAt = maxOf((gripStartH * 0.28f).toInt(), dp(56f))
                    if (e.actionMasked == MotionEvent.ACTION_UP && moved >= dismissAt) {
                        // 松手时才完成收起（高度继续降到单行格式栏，再换回格式栏）
                        closeFmtDrawer()
                    } else {
                        // 没滑够/松手前点击：弹回完整面板
                        val anim = android.animation.ValueAnimator.ofInt(curH, gripStartH).setDuration(150L)
                        anim.interpolator = android.view.animation.DecelerateInterpolator()
                        anim.addUpdateListener { a ->
                            val lp = drawer.layoutParams
                            lp.height = (a.animatedValue as Int).coerceAtLeast(dp(8f))
                            drawer.layoutParams = lp
                        }
                        anim.addListener(object : android.animation.AnimatorListenerAdapter() {
                            override fun onAnimationEnd(animation: android.animation.Animator) {
                                if (fmtDrawerAnimator === animation) fmtDrawerAnimator = null
                                if (fmtDrawerOpen) {
                                    val lp = drawer.layoutParams
                                    lp.height = android.view.ViewGroup.LayoutParams.WRAP_CONTENT
                                    drawer.layoutParams = lp
                                }
                            }
                        })
                        fmtDrawerAnimator = anim
                        anim.start()
                    }
                    true
                }
                else -> false
            }
        }

        // 完整操作面板（3 行键盘式，收起时仍保留底部单行格式栏）：
        // 行1(7): B I U S 阴影 字色 透明
        // 行2(6): A- A+ ❝ — 段距 清理
        // 行3(6): 插图 折叠 黑洞·预览 黑洞·吞噬 缩进 纸底
        fun addTool(row: LinearLayout, idx: Int, grid: Boolean, last: Boolean): TextView = when (idx) {
            0 -> fmtButton("B", Fmt.BOLD, holdMs = 500L, onHold = { b -> showBoldPanel(b) },
                targetRow = row, gridCell = grid, gridLast = last) { toggleBold() }
            1 -> fmtButton("I", Fmt.ITALIC, holdMs = 480L, onHold = { b -> showItalicPanel(b) },
                targetRow = row, gridCell = grid, gridLast = last) { toggleItalic() }
            2 -> fmtButton("U", Fmt.UNDER, holdMs = 480L, onHold = { b -> showUnderlineCard(b) },
                targetRow = row, gridCell = grid, gridLast = last) {
                toggleSimple(UnderlineGapSpan::class.java) { UnderlineGapSpan() }
            }
            3 -> fmtButton("S", Fmt.STRIKE, holdMs = 480L, onHold = { b -> showStrikeCard(b) },
                targetRow = row, gridCell = grid, gridLast = last) {
                toggleSimple(StrikeStyleSpan::class.java) { StrikeStyleSpan() }
            }
            4 -> fmtButton("阴影", Fmt.SHADOW, holdMs = 480L, onHold = { b -> showShadowCard(b) },
                targetRow = row, gridCell = grid, gridLast = last) {
                toggleSimple(ShadowSpan::class.java) { ShadowSpan() }
            }
            5 -> fmtButton("字色", holdMs = 480L, onHold = { b -> showTextColorCard(b) },
                targetRow = row, gridCell = grid, gridLast = last) { showTextColorDialog() }
            6 -> fmtButton("透明", holdMs = 480L, onHold = { b -> showTextOpacityCard(b) },
                targetRow = row, gridCell = grid, gridLast = last) { showTextOpacityDialog() }
            7 -> fmtButton("A-", Fmt.PLAIN, 1.1f, holdMs = 500L,
                onHold = { b -> showSizeStrokePanel(b) }, targetRow = row,
                gridCell = grid, gridLast = last) { changeSize(false) }
            8 -> fmtButton("A+", Fmt.PLAIN, 1.1f, holdMs = 500L,
                onHold = { b -> showSizeStrokePanel(b) }, targetRow = row,
                gridCell = grid, gridLast = last) { changeSize(true) }
            9 -> fmtButton("❝", holdMs = 480L, onHold = { b -> showQuoteCard(b) },
                targetRow = row, gridCell = grid, gridLast = last) { toggleQuote() }
            10 -> fmtButton("—", holdMs = 480L, onHold = { b -> showDividerCard(b) },
                targetRow = row, gridCell = grid, gridLast = last) { insertDivider() }
            11 -> fmtButton("段距", holdMs = 480L, onHold = { b -> showParaGapCard(b) },
                targetRow = row, gridCell = grid, gridLast = last) { showParaGapDialog() }
            12 -> fmtButton("清理", holdMs = 480L, onHold = { b -> showCleanupCard(b) },
                targetRow = row, gridCell = grid, gridLast = last) { showCleanupDialog() }
            13 -> fmtButton("插图", holdMs = 480L, onHold = { b -> showImageCard(b) },
                targetRow = row, gridCell = grid, gridLast = last) {
                pendingInline = Settings.insertImageInlineDefault()
                imageResult.launch("image/*")
            }
            14 -> fmtButton("折叠", holdMs = 480L, onHold = { b -> showFoldCard(b) },
                targetRow = row, gridCell = grid, gridLast = last) { foldSelection() }
            15 -> fmtButton("黑洞·预览", targetRow = row, gridCell = grid, gridLast = last,
                scale = if (grid) 0.9f else 1f) { holeSuck(true) }
            16 -> fmtButton("黑洞·吞噬", targetRow = row, gridCell = grid, gridLast = last,
                scale = if (grid) 0.9f else 1f) { holeSuck(false) }
            17 -> fmtButton("缩进", holdMs = 480L, onHold = { b -> showIndentCard(b) },
                targetRow = row, gridCell = grid, gridLast = last) { indentParagraphs() }
            18 -> {
                // 长按「纸底」弹出纸底调参卡片（高度/强度/阈值/颜色，实时预览）
                val pb = fmtButton("纸底", targetRow = row, gridCell = grid, gridLast = last,
                    holdMs = 480L, onHold = { b -> showPaperBackdropPanel(b) }) {
                    onPaperBackdropClick()
                }
                paperBackdropButtons.add(pb)
                pb
            }
            19 -> fmtButton("公式", targetRow = row, gridCell = grid, gridLast = last) {
                showFormulaDialog(null)
            }
            else -> error("unknown toolbar tool $idx")
        }
        fun addTools(row: LinearLayout, indexes: IntRange, grid: Boolean) {
            val list = indexes.toList()
            for ((pos, idx) in list.withIndex()) {
                addTool(row, idx, grid, grid && pos == list.lastIndex)
            }
        }
        fun addToolList(row: LinearLayout, indexes: List<Int>) {
            for ((pos, idx) in indexes.withIndex()) {
                addTool(row, idx, true, pos == indexes.lastIndex)
            }
        }

        // 底部单行格式栏：7 个主按钮 + 其余工具仍可横向滑出兜底
        btnBold = addTool(fmtRow1, 0, grid = false, last = false)
        btnItalic = addTool(fmtRow1, 1, grid = false, last = false)
        addTools(fmtRow1, 2..6, grid = false)
        btnTextColor = fmtRow1.getChildAt(5) as TextView
        updateTextColorButton()
        addTools(fmtRow1, 7..19, grid = false)

        // 4 行完整操作面板（每行 5 键，按功能分组）：
        // B I U S 阴影 | 字色 透明 A- A+ 缩进 | ❝ — 段距 纸底 清理 | 插图 折叠 黑洞·预览 黑洞·吞噬 公式
        addToolList(dRow1, listOf(0, 1, 2, 3, 4))
        addToolList(dRow2, listOf(5, 6, 7, 8, 17))
        addToolList(dRow3, listOf(9, 10, 11, 18, 12))
        addToolList(dRow4, listOf(13, 14, 15, 16, 19))
        updatePaperBackdropButtons()
    }

    /** 量出抽屉在 WRAP_CONTENT 下的目标高度（不改变当前布局参数） */
    private fun measureFmtDrawerHeight(drawer: View): Int {
        val lp = drawer.layoutParams
        val oldH = lp.height
        lp.height = android.view.ViewGroup.LayoutParams.WRAP_CONTENT
        drawer.layoutParams = lp
        val w = if (drawer.width > 0) drawer.width else resources.displayMetrics.widthPixels
        drawer.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val h = drawer.measuredHeight
        lp.height = oldH
        drawer.layoutParams = lp
        return h
    }

    /**
     * 拉起完整操作面板：像输入法键盘一样从底部升起（高度动画把正文往上顶），
     * 同时用 3 行完整工具面板替换底部单行格式栏（避免叠成 4 行）。
     */
    private fun openFmtDrawer() {
        if (fmtDrawerOpen) return
        if (showingLook) return
        fmtDrawerOpen = true
        val drawer = findViewById<View>(R.id.fmtDrawer)
        fmtDrawerAnimator?.cancel()
        val lp = drawer.layoutParams
        val target = measureFmtDrawerHeight(drawer).coerceAtLeast(dp(120f))
        if (fmtScroll.height > 0) fmtBarHeight = fmtScroll.height
        val barH = if (fmtBarHeight > 0) fmtBarHeight else dp(58f)
        val start = if (drawer.visibility == View.VISIBLE) drawer.height.coerceIn(barH, target) else barH
        fmtScroll.visibility = View.GONE
        lp.height = start
        drawer.layoutParams = lp
        drawer.visibility = View.VISIBLE
        drawer.alpha = 1f
        val anim = android.animation.ValueAnimator.ofInt(start, target).setDuration(230L)
        anim.interpolator = android.view.animation.DecelerateInterpolator(1.6f)
        anim.addUpdateListener { a ->
            lp.height = (a.animatedValue as Int).coerceAtLeast(0)
            drawer.layoutParams = lp
        }
        anim.addListener(object : android.animation.AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: android.animation.Animator) {
                if (fmtDrawerAnimator === animation) fmtDrawerAnimator = null
                if (fmtDrawerOpen) {
                    lp.height = android.view.ViewGroup.LayoutParams.WRAP_CONTENT
                    drawer.layoutParams = lp
                }
            }
        })
        fmtDrawerAnimator = anim
        anim.start()
    }

    /** 收起完整操作面板：缩回单行格式栏的高度，再换回格式栏（正文区域平滑落回） */
    private fun closeFmtDrawer(immediate: Boolean = false) {
        if (!fmtDrawerOpen && !immediate && fmtDrawerAnimator == null) return
        fmtDrawerOpen = false
        val drawer = findViewById<View>(R.id.fmtDrawer)
        fmtDrawerAnimator?.cancel()
        fmtDrawerAnimator = null
        val lp = drawer.layoutParams
        fun restoreBar() {
            lp.height = android.view.ViewGroup.LayoutParams.WRAP_CONTENT
            drawer.layoutParams = lp
            drawer.visibility = View.GONE
            if (!showingLook) fmtScroll.visibility = View.VISIBLE
        }
        if (immediate || drawer.visibility != View.VISIBLE) {
            restoreBar()
            return
        }
        val barH = if (fmtBarHeight > 0) fmtBarHeight
        else if (fmtScroll.height > 0) fmtScroll.height else dp(58f)
        val start = drawer.height.coerceAtLeast(1)
        val anim = android.animation.ValueAnimator.ofInt(start, barH.coerceAtMost(start)).setDuration(180L)
        anim.interpolator = android.view.animation.DecelerateInterpolator(1.3f)
        anim.addUpdateListener { a ->
            lp.height = (a.animatedValue as Int).coerceAtLeast(0)
            drawer.layoutParams = lp
        }
        anim.addListener(object : android.animation.AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: android.animation.Animator) {
                if (fmtDrawerAnimator === animation) fmtDrawerAnimator = null
                if (!fmtDrawerOpen) restoreBar()
            }
        })
        fmtDrawerAnimator = anim
        anim.start()
    }

    private fun updatePaperBackdropButtons() {
        val on = Settings.notePaperBackdrop(noteId)
        val ink = Themes.color(this, R.attr.cInk)
        val accent = Themes.color(this, R.attr.cAccent)
        for (b in paperBackdropButtons) {
            b.text = if (on) "纸底✓" else "纸底"
            b.setTextColor(if (on) accent else ink)
        }
    }

    /** 纸底按钮：有选区 → 给选中文字加/去手动纸底；无选区 → 开关整篇自动方案① */
    private fun onPaperBackdropClick() {
        val sel = paperSelection()
        if (sel != null && sel.second > sel.first) {
            applyManualPaperBackdrop(sel)
            return
        }
        val on = !Settings.notePaperBackdrop(noteId)
        Settings.setNotePaperBackdrop(noteId, on)
        refreshPaperBackdropState()
        updatePaperBackdropButtons()
        Toast.makeText(
            this,
            if (on) "已开启自动局部纸底（方案①）" else "已关闭自动局部纸底",
            Toast.LENGTH_SHORT
        ).show()
        autoSave()
    }

    private fun applyManualPaperBackdrop(range: Pair<Int, Int>) {
        val t = etContent.text ?: return
        val a = range.first.coerceIn(0, t.length)
        val b = range.second.coerceIn(a, t.length)
        if (b <= a) return
        commit()
        val hit = t.getSpans(a, b, PaperBackdropSpan::class.java)
        if (hit.isNotEmpty()) {
            val keep = hit.map { Triple(t.getSpanStart(it), t.getSpanEnd(it), it) }
            hit.forEach { t.removeSpan(it) }
            for ((s, e, sp) in keep) {
                if (s < a) t.setSpan(PaperBackdropSpan(sp.color, sp.heightPct), s, a, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                if (e > b) t.setSpan(PaperBackdropSpan(sp.color, sp.heightPct), b, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            Toast.makeText(this, "已取消选中文字纸底", Toast.LENGTH_SHORT).show()
        } else {
            val pref = Settings.paperVeilColor()
            val color = if (pref == 0) Settings.paperColor("note") else pref
            t.setSpan(
                PaperBackdropSpan(color, Settings.paperVeilHeight()), a, b,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            Toast.makeText(this, "已给选中文字加纸底", Toast.LENGTH_SHORT).show()
        }
        etContent.invalidate()
        autoSave()
    }

    /** 纸底当前生效颜色：实验室/长按卡片里「跟随纸色」时就是笔记纸色 */
    private fun resolvedPaperVeilColor(): Int {
        val pref = Settings.paperVeilColor()
        return if (pref == 0) Settings.paperColor("note") else pref
    }

    /** 只改选中范围内的手动 PaperBackdropSpan，保留颜色/高度另一边参数；不碰自动纸底 */
    private fun updateSelectedPaperSpans(
        range: Pair<Int, Int>?, color: Int? = null, height: Int? = null
    ) {
        if (range == null || (color == null && height == null)) return
        val t = etContent.text ?: return
        val a = range.first.coerceIn(0, t.length)
        val b = range.second.coerceIn(a, t.length)
        if (b <= a) return
        val hit = t.getSpans(a, b, PaperBackdropSpan::class.java)
        if (hit.isEmpty()) return
        val keep = hit.map { Triple(t.getSpanStart(it), t.getSpanEnd(it), it) }
        hit.forEach { t.removeSpan(it) }
        for ((s, e, sp) in keep) {
            val c = color ?: sp.color
            val h = (height ?: sp.heightPct).coerceIn(0, 100)
            if (s < a) {
                val leftEnd = minOf(a, e)
                if (leftEnd > s) t.setSpan(PaperBackdropSpan(c, h), s, leftEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            val ms = maxOf(s, a)
            val me = minOf(e, b)
            if (me > ms) t.setSpan(PaperBackdropSpan(c, h), ms, me, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (e > b) {
                val rightStart = maxOf(b, s)
                if (e > rightStart) t.setSpan(PaperBackdropSpan(c, h), rightStart, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        etContent.invalidate()
        autoSave()
    }

    /**
     * 长按「纸底」弹出的调参卡片：高度 / 强度 / 触发阈值 / 颜色，改动即时预览。
     * 若当前有选区且选区里有手动纸底，高度/颜色同时作用到选中的那一段；
     * 其余参数（强度/阈值）及后续新纸底共用 Settings，与可读性实验室保持一致。
     */
    private fun showPaperBackdropPanel(anchor: TextView?) {
        val a = anchor ?: return
        val sel0 = paperSelection()?.takeIf { it.second > it.first }
        val t0 = etContent.text
        val selSpan = if (sel0 != null && t0 != null)
            t0.getSpans(sel0.first, sel0.second, PaperBackdropSpan::class.java).firstOrNull()
        else null
        val ownManual = selSpan != null
        val initHeight = selSpan?.heightPct ?: Settings.paperVeilHeight()
        var chosenPref: Int = if (selSpan != null) selSpan.color else Settings.paperVeilColor()

        val cInk = Themes.color(this, R.attr.cInk)
        val cSub = Themes.color(this, R.attr.cSub)
        val cAccent = Themes.color(this, R.attr.cAccent)
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ContextCompat.getDrawable(this@EditActivity, R.drawable.bg_card)
            setPadding(dp(14f), dp(11f), dp(14f), dp(12f))
            elevation = dp(12f).toFloat()
        }

        // ── 标题行 ──
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(TextView(this).apply {
            text = "纸底"
            textSize = 14f
            setTextColor(cInk)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        })
        head.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        head.addView(TextView(this).apply {
            text = when {
                ownManual -> "选中文字"
                Settings.notePaperBackdrop(noteId) -> "自动 · 方案①"
                else -> "自动已关闭"
            }
            textSize = 11f
            setTextColor(if (Settings.notePaperBackdrop(noteId) || ownManual) cAccent else cSub)
        })
        wrap.addView(head)
        wrap.addView(TextView(this).apply {
            text = "改动即时预览；长按纸底可随时调"
            textSize = 10.5f
            setTextColor(cSub)
            setPadding(0, dp(1f), 0, dp(2f))
        })

        // ── 纸底高度 ──
        val heightLabel = TextView(this).apply {
            text = "纸底高度 · $initHeight%"
            textSize = 12f
            setTextColor(cInk)
            setPadding(0, dp(5f), 0, 0)
        }
        wrap.addView(heightLabel)
        val heightSeek = android.widget.SeekBar(this).apply {
            max = 100
            progress = initHeight.coerceIn(0, 100)
            setPadding(dp(4f), dp(3f), dp(4f), dp(3f))
        }
        Ratchet.attach(heightSeek, 5, {
            val v = heightSeek.progress.coerceIn(0, 100)
            heightLabel.text = "纸底高度 · $v%"
            Settings.setPaperVeilHeight(v)
            updateSelectedPaperSpans(sel0, height = v)
            refreshPaperBackdropState()
        })
        wrap.addView(heightSeek)

        // ── 效果强度 ──
        val strength0 = Settings.paperVeilStrength()
        val strengthLabel = TextView(this).apply {
            text = "效果强度 · $strength0%"
            textSize = 12f
            setTextColor(cInk)
            setPadding(0, dp(2f), 0, 0)
        }
        wrap.addView(strengthLabel)
        val strengthSeek = android.widget.SeekBar(this).apply {
            max = 100
            progress = strength0
            setPadding(dp(4f), dp(3f), dp(4f), dp(3f))
        }
        Ratchet.attach(strengthSeek, 5, {
            val v = strengthSeek.progress.coerceIn(0, 100)
            strengthLabel.text = "效果强度 · $v%"
            Settings.setPaperVeilStrength(v)
            refreshPaperBackdropState()
        })
        wrap.addView(strengthSeek)

        // ── 触发阈值（2.5–7.5） ──
        val thresholdLabel = TextView(this).apply {
            text = "触发阈值 · " + String.format(Locale.US, "%.1f", Settings.paperVeilThresholdX10() / 10f) + ":1"
            textSize = 12f
            setTextColor(cInk)
            setPadding(0, dp(2f), 0, 0)
        }
        wrap.addView(thresholdLabel)
        val thresholdSeek = android.widget.SeekBar(this).apply {
            max = 50
            progress = (Settings.paperVeilThresholdX10() - 25).coerceIn(0, 50)
            setPadding(dp(4f), dp(3f), dp(4f), dp(3f))
        }
        Ratchet.attach(thresholdSeek, 2, {
            val v = 2.5f + thresholdSeek.progress * 0.1f
            thresholdLabel.text = "触发阈值 · " + String.format(Locale.US, "%.1f", v) + ":1"
            Settings.setPaperVeilThresholdX10((v * 10f + 0.5f).toInt())
            refreshPaperBackdropState()
        })
        wrap.addView(thresholdSeek)

        // ── 颜色 ──
        val colorHead = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(5f), 0, dp(3f))
        }
        colorHead.addView(TextView(this).apply {
            text = "纸底颜色"
            textSize = 12f
            setTextColor(cInk)
        })
        colorHead.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        val hexLabel = TextView(this).apply {
            textSize = 10.5f
            setTextColor(cSub)
        }
        colorHead.addView(hexLabel)
        wrap.addView(colorHead)

        val notePaper = Settings.paperColor("note")
        val presetPrefs = intArrayOf(
            0, // 0 = 跟随笔记纸色
            0xFFFFFFFF.toInt(),
            0xFFFBF8F0.toInt(),
            0xFFE8EEF5.toInt(),
            0xFFDCEBFA.toInt(),
            0xFFE3F0DC.toInt(),
            0xFFF7E8B8.toInt(),
            0xFF1E1E1E.toInt()
        )
        class Swatch(val pref: Int, val view: View, val shown: Int)
        val swatches = ArrayList<Swatch>()
        fun paintSwatches() {
            for (s in swatches) {
                val selected = s.pref == chosenPref
                s.view.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(s.shown)
                    setStroke(dp(if (selected) 2.5f else 1f), if (selected) cAccent else 0x55000000)
                }
            }
            val resolved = if (chosenPref == 0) notePaper else chosenPref
            hexLabel.text = String.format("#%06X", resolved and 0xFFFFFF) + if (chosenPref == 0) " 跟随纸色" else ""
        }
        val colorScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val colorRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        for (pref in presetPrefs) {
            val shown = if (pref == 0) notePaper else pref
            val chip = View(this).apply {
                isClickable = true
                contentDescription = if (pref == 0) "跟随纸色" else String.format("#%06X", pref and 0xFFFFFF)
                setOnClickListener {
                    chosenPref = pref
                    Settings.setPaperVeilColor(pref)
                    if (ownManual) updateSelectedPaperSpans(sel0, color = resolvedPaperVeilColor())
                    refreshPaperBackdropState()
                    paintSwatches()
                }
            }
            swatches.add(Swatch(pref, chip, shown))
            colorRow.addView(chip, LinearLayout.LayoutParams(dp(30f), dp(30f)).apply {
                leftMargin = dp(3f); rightMargin = dp(3f)
            })
        }
        val custom = TextView(this).apply {
            text = "自选"
            textSize = 11.5f
            gravity = Gravity.CENTER
            minHeight = dp(30f)
            setPadding(dp(10f), 0, dp(10f), 0)
            setTextColor(cInk)
            background = ContextCompat.getDrawable(this@EditActivity, R.drawable.bg_btn_line)
            isClickable = true
            setOnClickListener {
                val input = EditText(this@EditActivity).apply {
                    hint = "#RRGGBB（如 #F4F6F9）"
                    val cur = if (chosenPref == 0) notePaper else chosenPref
                    setText(String.format("#%06X", cur and 0xFFFFFF))
                    setSelection(text.length)
                    isSingleLine = true
                    textSize = 14f
                    setTextColor(cInk)
                    setHintTextColor(cSub)
                }
                val box = LinearLayout(this@EditActivity).apply {
                    setPadding(dp(20f), dp(8f), dp(20f), 0)
                    addView(input, LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ))
                }
                AlertDialog.Builder(this@EditActivity)
                    .setTitle("纸底颜色")
                    .setView(box)
                    .setPositiveButton("应用") { _, _ ->
                        val c = parseColorHex(input.text.toString())
                        if (c == null) {
                            Toast.makeText(this@EditActivity, "请输入 #RRGGBB", Toast.LENGTH_SHORT).show()
                        } else {
                            chosenPref = c
                            Settings.setPaperVeilColor(c)
                            if (ownManual) updateSelectedPaperSpans(sel0, color = c)
                            refreshPaperBackdropState()
                            paintSwatches()
                        }
                    }
                    .setNegativeButton("取消", null)
                    .show()
            }
        }
        colorRow.addView(custom, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { leftMargin = dp(5f) })
        colorScroll.addView(colorRow)
        wrap.addView(colorScroll)
        paintSwatches()

        // 自动纸底按实际字色判断（改了自定义字色后，若该颜色本身够清楚就不再垫纸底）
        val respectCb = android.widget.CheckBox(this).apply {
            text = "自动纸底按实际字色判断对比度"
            textSize = 12f
            isChecked = Settings.paperRespectCustomColor()
            setTextColor(cInk)
            setPadding(0, dp(5f), 0, 0)
            setOnCheckedChangeListener { _, on ->
                Settings.setPaperRespectCustomColor(on)
                refreshPaperBackdropState()
                etTitle.invalidate()
            }
        }
        wrap.addView(respectCb)

        // 选区级开关：显式排除/恢复自动纸底（手动纸底优先，自动纸底不会重复覆盖）
        fun selExcluded(): Boolean {
            val sel = paperSelection() ?: return false
            val t = etContent.text ?: return false
            return t.getSpans(sel.first, sel.second, PaperAutoExcludeSpan::class.java).isNotEmpty()
        }
        val exclBtn = TextView(this).apply {
            text = if (selExcluded()) "选中部分：恢复自动纸底" else "选中部分：关闭自动纸底"
            textSize = 12.5f
            gravity = Gravity.CENTER
            setPadding(dp(10f), dp(9f), dp(10f), dp(9f))
            setTextColor(cAccent)
            background = ContextCompat.getDrawable(this@EditActivity, R.drawable.bg_btn_line)
            isClickable = true
            setOnClickListener {
                val sel = paperSelection()
                if (sel == null) {
                    Toast.makeText(this@EditActivity, "先选中要排除/恢复的文字或段落", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                commit()
                val t = etContent.text ?: return@setOnClickListener
                val a = sel.first.coerceIn(0, t.length)
                val b = sel.second.coerceIn(a, t.length)
                if (b <= a) return@setOnClickListener
                val hit = t.getSpans(a, b, PaperAutoExcludeSpan::class.java)
                if (hit.isNotEmpty()) {
                    val keep = hit.map { Triple(t.getSpanStart(it), t.getSpanEnd(it), it) }
                    hit.forEach { t.removeSpan(it) }
                    for ((s, e, _) in keep) {
                        if (s < a) t.setSpan(PaperAutoExcludeSpan(), s, a, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        if (e > b) t.setSpan(PaperAutoExcludeSpan(), b, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                    Toast.makeText(this@EditActivity, "选中部分已恢复自动纸底", Toast.LENGTH_SHORT).show()
                } else {
                    // 同一段里已有手动纸底也清掉交集的排除？不需要，排除优先于自动，手动纸底优先于自动
                    t.setSpan(PaperAutoExcludeSpan(), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    Toast.makeText(this@EditActivity, "选中部分已关闭自动纸底", Toast.LENGTH_SHORT).show()
                }
                refreshPaperBackdropState()
                etTitle.invalidate()
                autoSave()
            }
        }
        wrap.addView(exclBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(6f) })

        val w = dp(312f)
        val popup = PopupWindow(wrap, w, LinearLayout.LayoutParams.WRAP_CONTENT, true).apply {
            isOutsideTouchable = true
            isClippingEnabled = false
            elevation = dp(12f).toFloat()
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
        }
        a.post {
            wrap.measure(
                View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            val loc = IntArray(2)
            a.getLocationOnScreen(loc)
            val sx = resources.displayMetrics.widthPixels
            val margin = dp(8f)
            val x = (loc[0] + a.width / 2 - w / 2).coerceIn(margin, (sx - w - margin).coerceAtLeast(margin))
            val y = (loc[1] - wrap.measuredHeight - margin).coerceAtLeast(dp(28f))
            popup.showAtLocation(a, Gravity.NO_GRAVITY, x, y)
        }
    }

    /** 键盘唤出：连续两次「轻点」就出（不限速度、不限位置）；单击只放光标/浏览 */
    private var tapCount = 0
    private var lastTapAt = 0L
    private var tapDownX = 0f
    private var tapDownY = 0f
    private var tapDownAt = 0L

    /** 当前输入字号（A+ / A- 的档位；之后继续输入的文字会延续它） */
    private var curSize = 1f
    /** 最近一次改字号所在的段落：之后在这一段末尾继续输入时，新字沿用新字号 */
    private var typingSizeParaStart = -1
    private var typingSizePos = -1
    private var typingSizeValue = 1f

    /** 当前输入字色；0 = 跟随主题默认。选完颜色后，接着打的字也用它。 */
    private var curTextColor = 0

    /**
     * 点顶部格式按钮前**抢存**的选区。
     *
     * HyperOS 3 / Android 16 上，手指按到格式栏时系统会先把 EditText 的选区收掉，
     * 有时连 `lastRealSelection` 都来不及记录。按钮 ACTION_DOWN 比 onClick 早，
     * 在这里把选区抄下来，后续 U / B / I / 字色 / 引用都还能作用到用户真正选中的字。
     */
    private var toolbarSelA = -1
    private var toolbarSelB = -1
    /** 这次抢存的选区是不是按钮按下时真实存在的选区（false = 只是旧 lastRealSelection 兜底） */
    private var toolbarSelReal = false
    /** 最近一次手指落点是不是标题；格式栏按下时据此判断字色/清色作用在标题还是正文 */
    private var lastTouchedTitle = false
    private var toolbarTitleTarget = false

    private fun captureToolbarSelection() {
        toolbarTitleTarget = (::etTitle.isInitialized && etTitle.hasFocus()) || lastTouchedTitle
        val s = etContent.selectionStart
        val e = etContent.selectionEnd
        if (s >= 0 && e > s) {
            toolbarSelA = s
            toolbarSelB = e
            toolbarSelReal = true
            Logs.i("EditActivity", "格式栏抢存选区 " + s + ".." + e)
        } else {
            toolbarSelReal = false
            etContent.lastRealSelection()?.let {
                toolbarSelA = it.first
                toolbarSelB = it.second
                Logs.i("EditActivity", "格式栏退回最近选区 " + it.first + ".." + it.second)
            }
        }
    }

    private fun clearToolbarSelection() {
        toolbarSelA = -1
        toolbarSelB = -1
        toolbarSelReal = false
    }

    /** 「纸底」专用：只认当前真实选区或按钮按下瞬间抢到的真实选区，绝不拿过期选区误加手动纸底 */
    private fun paperSelection(): Pair<Int, Int>? {
        val s = etContent.selectionStart
        val e = etContent.selectionEnd
        if (s >= 0 && e > s) return minOf(s, e) to maxOf(s, e)
        val len = etContent.text?.length ?: 0
        if (toolbarSelReal && toolbarSelA >= 0 && toolbarSelB > toolbarSelA && toolbarSelB <= len) {
            return toolbarSelA to toolbarSelB
        }
        return null
    }

    /** 当前真正要作用的选区：系统选区 → 按钮按下前抢存 → 最近一次真实选区 */
    private fun effectiveSelection(): Pair<Int, Int>? {
        val s = etContent.selectionStart
        val e = etContent.selectionEnd
        if (s >= 0 && e > s) return minOf(s, e) to maxOf(s, e)
        val len = etContent.text?.length ?: 0
        if (toolbarSelA >= 0 && toolbarSelB > toolbarSelA && toolbarSelB <= len) {
            return toolbarSelA to toolbarSelB
        }
        return etContent.lastRealSelection()
    }
    private var btnTextColor: TextView? = null
    private var btnBold: TextView? = null
    private var btnItalic: TextView? = null

    private fun installTouch(et: EditText) {
        et.showSoftInputOnFocus = false
        et.setOnTouchListener { _, e ->
            if (showingLook) {
                if (e.actionMasked == MotionEvent.ACTION_DOWN) toggleLook()
                true
            } else {
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        // 手指回到正文/标题：记录作用对象，之前给格式栏抢存的旧选区作废
                        if (et === etContent) {
                            lastTouchedTitle = false
                            toolbarTitleTarget = false
                            clearToolbarSelection()
                        } else if (et === etTitle) {
                            lastTouchedTitle = true
                        }
                        tapDownX = e.rawX
                        tapDownY = e.rawY
                        tapDownAt = android.os.SystemClock.uptimeMillis()
                        false
                    }
                    MotionEvent.ACTION_UP -> {
                        val dx = e.rawX - tapDownX
                        val dy = e.rawY - tapDownY
                        val slop = dp(10f)
                        val held = android.os.SystemClock.uptimeMillis() - tapDownAt
                        val isShortTap = dx * dx + dy * dy < (slop * slop).toFloat() &&
                            held < android.view.ViewConfiguration.getLongPressTimeout()
                        if (isShortTap && fmtDrawerOpen) {
                            // 抽屉打开时轻点文字区域 = 关闭抽屉；不召唤键盘、不计入双击
                            tapCount = 0
                            lastTapAt = 0L
                            closeFmtDrawer()
                        } else if (isShortTap) {
                            countTap(et)
                        } else if (held >= android.view.ViewConfiguration.getLongPressTimeout()) {
                            // 长按选字/拖动不是轻点：不关抽屉，也不参与双击召唤键盘
                            tapCount = 0
                            lastTapAt = 0L
                        }
                        // 长按选字后手指抬起：系统可能不会回调 onSelectionChanged
                        // （HyperOS 3 的 SPAN_INTERMEDIATE 路径），这里主动补记一次。
                        if (et === etContent) {
                            etContent.postDelayed({ captureToolbarSelection() }, 60)
                        }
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

    private fun fmtButton(
        label: String,
        fmt: Fmt = Fmt.PLAIN,
        scale: Float = 1f,
        holdMs: Long = 0L,
        onHold: ((TextView) -> Unit)? = null,
        targetRow: LinearLayout? = null,
        gridCell: Boolean = false,
        gridLast: Boolean = false,
        action: () -> Unit
    ): TextView {
        val row = targetRow ?: findViewById<LinearLayout>(R.id.fmtRow)
        val single = label.length == 1
        // 「S」用一个自绘的标签：系统那条删除线太细太短（下面有 StrikeLabel 的说明）
        // 单字符 B/I/U 用墨迹居中标签，修「斜杠 I 看起来偏左/偏右」
        val b: TextView = when {
            fmt == Fmt.STRIKE -> StrikeLabel(this)
            single -> CenteredGlyphLabel(this)
            else -> TextView(this)
        }
        b.apply {
            text = label
            textSize = (if (single) 17f else 13f) * scale
            maxLines = 1
            gravity = android.view.Gravity.CENTER
            setTextColor(Themes.color(this@EditActivity, R.attr.cInk))
            // 无衬线：这些是"图标"不是"正文"，衬线会显得像文字
            typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
            if (single) setPadding(0, 0, 0, dp(2f))      // 给下划线留一点下方空间
            else if (gridCell) setPadding(dp(2f), 0, dp(2f), 0)
            else setPadding(dp(14f), 0, dp(14f), 0)
            background = ContextCompat.getDrawable(this@EditActivity, R.drawable.bg_btn_line)
            isClickable = true
            // 格式栏不该抢焦点：抢焦点会让 EditText 收掉选区（HyperOS 3 更明显）
            isFocusable = false
            isFocusableInTouchMode = false
            setOnClickListener { action(); autoSave() }
        }
        when (fmt) {
            Fmt.BOLD -> {
                // 只加笔画粗细，不把字母面积放大
                b.setTypeface(b.typeface, android.graphics.Typeface.NORMAL)
                b.paint.style = android.graphics.Paint.Style.FILL_AND_STROKE
                b.paint.strokeJoin = android.graphics.Paint.Join.ROUND
                b.paint.strokeWidth = 0.9f * resources.displayMetrics.density
            }
            Fmt.ITALIC -> {
                b.setTypeface(b.typeface, android.graphics.Typeface.ITALIC)
                // 图标再斜 5%（不是正文的倾斜参数）
                b.paint.textSkewX = -0.05f
            }
            Fmt.UNDER -> b.paintFlags = b.paintFlags or android.graphics.Paint.UNDERLINE_TEXT_FLAG
            Fmt.SHADOW -> b.setShadowLayer(dp(2.5f).toFloat(), 0f, dp(1.5f).toFloat(), 0x77000000)
            // STRIKE 不用系统标志：StrikeLabel 自己画（更粗、更长）
            Fmt.STRIKE, Fmt.PLAIN -> {}
        }
        // 高度统一 + 单字符做正方形；面板里做成等宽 5 列（末行 4 列）的键盘按键，间距放松一些
        val h = if (gridCell) dp(44f) else dp(38f)
        val lp = if (gridCell) {
            LinearLayout.LayoutParams(0, h, 1f).apply {
                marginEnd = if (gridLast) 0 else dp(8f)
            }
        } else {
            LinearLayout.LayoutParams(
                if (single) h else LinearLayout.LayoutParams.WRAP_CONTENT, h
            ).apply { marginEnd = dp(8f) }
        }
        row.addView(b, lp)
        // ACTION_DOWN 时抢先记住选区；onClick 时系统可能已经把选区收掉了。
        // B 长按（与其他按钮统一约 0.5 秒）开力度小滑条。
        if (fmt == Fmt.BOLD) {
            Touch.press(
                b, 0.95f,
                onDown = { captureToolbarSelection() },
                holdMs = 500L,
                onHold = { showBoldPanel(b) }
            )
        } else if (onHold != null && holdMs > 0L) {
            Touch.press(
                b, 0.95f,
                onDown = { captureToolbarSelection() },
                holdMs = holdMs,
                onHold = { onHold(b) }
            )
        } else {
            Touch.press(b, 0.95f) { captureToolbarSelection() }
        }
        return b
    }

    /** 选中了就作用于选中段；没选中就只作用于「光标所在段落」（不再改全篇） */
    private fun selRange(): Pair<Int, Int> {
        // 点顶部格式按钮时，有些 ROM（尤其 HyperOS 3）会把正文选区收掉；
        // 先用按钮按下前抢存的范围，再退回「最近一次真实选区」。
        effectiveSelection()?.let { return it }
        return paraRange()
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
        if (b <= a) {
            Toast.makeText(this, "先选中要修改的文字", Toast.LENGTH_SHORT).show()
            return
        }
        val spans = t.getSpans(a, b, clazz)
        if (spans.isNotEmpty()) spans.forEach { t.removeSpan(it) }
        else t.setSpan(factory(), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        etContent.invalidate()
    }

    private fun toggleBold() {
        commit()
        val t = etContent.text
        val (a, b) = selRange()
        if (b <= a) {
            Toast.makeText(this, "先选中要修改的文字", Toast.LENGTH_SHORT).show()
            return
        }
        val custom = t.getSpans(a, b, BoldSpan::class.java)
        val legacy = t.getSpans(a, b, StyleSpan::class.java).filter { it.style == Typeface.BOLD }
        if (custom.isNotEmpty() || legacy.isNotEmpty()) {
            custom.forEach { t.removeSpan(it) }
            legacy.forEach { t.removeSpan(it) }
        } else {
            t.setSpan(BoldSpan(Settings.boldWeight()), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    private fun toggleItalic() {
        commit()
        val t = etContent.text
        val (a, b) = selRange()
        if (b <= a) {
            Toast.makeText(this, "先选中要修改的文字", Toast.LENGTH_SHORT).show()
            return
        }
        val custom = t.getSpans(a, b, ItalicSpan::class.java)
        val legacy = t.getSpans(a, b, StyleSpan::class.java).filter { it.style == Typeface.ITALIC }
        if (custom.isNotEmpty() || legacy.isNotEmpty()) {
            custom.forEach { t.removeSpan(it) }
            legacy.forEach { t.removeSpan(it) }
        } else {
            t.setSpan(ItalicSpan(Settings.italicSkew()), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    // ───────────────────────── 加粗 / 倾斜的底部小面板 ─────────────────────────

    /**
     * 从格式按钮上方弹出的小面板。底部留一个“▾”指向按钮，
     * 滑条调的是当前选区（没选区时按段落）的加粗程度或倾斜程度。
     */
    private fun showFmtPanel(
        anchor: TextView?,
        title: String,
        start: Int,
        max: Int,
        value: Int,
        onValue: (Int) -> Unit
    ) {
        val a = anchor ?: return
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ContextCompat.getDrawable(this@EditActivity, R.drawable.bg_card)
            setPadding(dp(10f), dp(7f), dp(10f), dp(3f))
            elevation = dp(10f).toFloat()
        }
        val label = TextView(this).apply {
            text = title + "：" + value
            textSize = 11.5f
            setTextColor(Themes.color(this@EditActivity, R.attr.cInk))
        }
        val seek = android.widget.SeekBar(this).apply {
            this.max = max
            progress = value.coerceIn(0, max)
        }
        val arrow = TextView(this).apply {
            text = "▾"
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(Themes.color(this@EditActivity, R.attr.cSub))
        }
        wrap.addView(label)
        wrap.addView(seek)
        wrap.addView(
            arrow,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )
        Ratchet.attach(seek, 5, {
            val v = seek.progress.coerceIn(start, max)
            label.text = title + "：" + v
            onValue(v)
        }) {
            autoSave()
        }
        val popup = PopupWindow(
            wrap,
            dp(188f),
            LinearLayout.LayoutParams.WRAP_CONTENT,
            true
        ).apply {
            isOutsideTouchable = true
            isClippingEnabled = false
            elevation = dp(10f).toFloat()
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
        }
        a.post {
            wrap.measure(
                View.MeasureSpec.makeMeasureSpec(dp(188f), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            val dy = -wrap.measuredHeight - dp(6f)
            popup.showAsDropDown(a, (a.width - dp(188f)) / 2, dy)
        }
    }

    /** 长按 A+/A-：一张卡片里放「笔记默认字号」和「正文笔画粗细」两条滑杆 */
    private fun showSizeStrokePanel(anchor: TextView?) {
        val a = anchor ?: return
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ContextCompat.getDrawable(this@EditActivity, R.drawable.bg_card)
            setPadding(dp(14f), dp(10f), dp(14f), dp(9f))
            elevation = dp(10f).toFloat()
        }
        // ── 笔记默认字号 ──
        val minSp = 12
        val maxSp = 24
        val sizeLabel = TextView(this).apply {
            text = "笔记默认字号 · " + Settings.noteFontSize().toInt() + "sp"
            textSize = 12f
            setTextColor(Themes.color(this@EditActivity, R.attr.cInk))
        }
        val sizeSeek = android.widget.SeekBar(this).apply {
            max = maxSp - minSp
            progress = (Settings.noteFontSize().toInt() - minSp).coerceIn(0, maxSp - minSp)
        }
        wrap.addView(sizeLabel)
        wrap.addView(sizeSeek)
        // ── 正文笔画粗细 ──
        val strokeLabel = TextView(this).apply {
            text = "正文笔画粗细 · " + Settings.bodyStroke() + "%"
            textSize = 12f
            setTextColor(Themes.color(this@EditActivity, R.attr.cInk))
            setPadding(0, dp(8f), 0, 0)
        }
        val strokeSeek = android.widget.SeekBar(this).apply {
            max = 8
            progress = Settings.bodyStroke().coerceIn(0, 8)
        }
        wrap.addView(strokeLabel)
        wrap.addView(strokeSeek)
        Ratchet.attach(sizeSeek, 1, {
            val sp = minSp + sizeSeek.progress.coerceIn(0, maxSp - minSp)
            Settings.setNoteFontSize(sp.toFloat())
            sizeLabel.text = "笔记默认字号 · " + sp + "sp"
            // 没有手动改过字号的笔记实时跟随新默认；已有局部字号 span 的笔记保持冻结
            if (!hasManualFontSize(etContent.text)) {
                noteBaseSizeSp = sp.toFloat()
                etContent.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, noteBaseSizeSp)
                applyBodyStroke()
                scheduleFloatRefresh(true)
            }
        })
        Ratchet.attach(strokeSeek, 1, {
            val p = strokeSeek.progress.coerceIn(0, 8)
            Settings.setBodyStroke(p)
            strokeLabel.text = "正文笔画粗细 · " + p + "%"
            applyBodyStroke()
        })
        val w = dp(252f)
        val popup = PopupWindow(
            wrap, w, LinearLayout.LayoutParams.WRAP_CONTENT, true
        ).apply {
            isOutsideTouchable = true
            isClippingEnabled = false
            elevation = dp(10f).toFloat()
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
        }
        a.post {
            wrap.measure(
                View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            val dy = -wrap.measuredHeight - dp(6f)
            popup.showAsDropDown(a, (a.width - w) / 2, dy)
        }
    }

    // ───────────────────────── 按钮详情卡片通用组件 ─────────────────────────

    private fun contrastOn(color: Int): Int {
        val r = (color shr 16) and 0xFF
        val g = (color shr 8) and 0xFF
        val b = color and 0xFF
        val lum = (r * 299 + g * 587 + b * 114) / 1000
        return if (lum > 150) 0xFF1A1A1A.toInt() else 0xFFFFFFFF.toInt()
    }

    /** 锚在按钮上方的圆角卡片（自动避开屏幕左右边缘）；所有长按详情卡共用。build 第二个参数=关闭卡片 */
    private fun showToolCard(anchor: TextView?, build: (LinearLayout, () -> Unit) -> Unit) {
        val a = anchor ?: return
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ContextCompat.getDrawable(this@EditActivity, R.drawable.bg_card)
            setPadding(dp(14f), dp(10f), dp(14f), dp(12f))
            elevation = dp(12f).toFloat()
        }
        var popup: PopupWindow? = null
        val dismiss: () -> Unit = { popup?.dismiss() }
        build(wrap, dismiss)
        val w = dp(316f)
        popup = PopupWindow(wrap, w, LinearLayout.LayoutParams.WRAP_CONTENT, true).apply {
            isOutsideTouchable = true
            isClippingEnabled = false
            elevation = dp(12f).toFloat()
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
        }
        a.post {
            wrap.measure(
                View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            val loc = IntArray(2)
            a.getLocationOnScreen(loc)
            val sx = resources.displayMetrics.widthPixels
            val margin = dp(8f)
            val x = (loc[0] + a.width / 2 - w / 2).coerceIn(margin, (sx - w - margin).coerceAtLeast(margin))
            val y = (loc[1] - wrap.measuredHeight - margin).coerceAtLeast(dp(26f))
            popup.showAtLocation(a, Gravity.NO_GRAVITY, x, y)
        }
    }

    private fun toolCardHeader(parent: LinearLayout, title: String, subtitle: String? = null) {
        val cInk = Themes.color(this, R.attr.cInk)
        val cSub = Themes.color(this, R.attr.cSub)
        parent.addView(TextView(this).apply {
            text = title
            textSize = 14f
            setTextColor(cInk)
            typeface = Typeface.DEFAULT_BOLD
        })
        if (!subtitle.isNullOrBlank()) {
            parent.addView(TextView(this).apply {
                text = subtitle
                textSize = 10.5f
                setTextColor(cSub)
                setPadding(0, dp(1f), 0, dp(1f))
            })
        }
    }

    private fun cardSlider(
        parent: LinearLayout,
        title: String,
        value: Int,
        minValue: Int,
        maxValue: Int,
        step: Int,
        fmt: (Int) -> String = { it.toString() },
        topDp: Float = 4f,
        onChange: (Int) -> Unit
    ) {
        val cInk = Themes.color(this, R.attr.cInk)
        val label = TextView(this).apply {
            text = title + " · " + fmt(value)
            textSize = 12f
            setTextColor(cInk)
            setPadding(0, dp(topDp), 0, 0)
        }
        val seek = android.widget.SeekBar(this).apply {
            max = (maxValue - minValue).coerceAtLeast(1)
            progress = (value - minValue).coerceIn(0, maxValue - minValue)
            setPadding(dp(4f), dp(2f), dp(4f), dp(2f))
        }
        Ratchet.attach(seek, step.coerceAtLeast(1), {
            val v = (minValue + seek.progress).coerceIn(minValue, maxValue)
            label.text = title + " · " + fmt(v)
            onChange(v)
        })
        parent.addView(label)
        parent.addView(seek)
    }

    private fun cardChoices(
        parent: LinearLayout,
        title: String,
        options: List<String>,
        selected: Int,
        onPick: (Int) -> Unit
    ) {
        val cInk = Themes.color(this, R.attr.cInk)
        val cCard = Themes.color(this, R.attr.cCard)
        val cLine = Themes.color(this, R.attr.cLine)
        val accent = Themes.color(this, R.attr.cAccent)
        parent.addView(TextView(this).apply {
            text = title
            textSize = 12f
            setTextColor(cInk)
            setPadding(0, dp(4f), 0, dp(2f))
        })
        val scroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val chips = ArrayList<TextView>()
        fun paint(sel: Int) {
            chips.forEachIndexed { i, b ->
                val on = i == sel
                b.background = GradientDrawable().apply {
                    cornerRadius = dp(9f).toFloat()
                    setColor(if (on) accent else cCard)
                    setStroke(dp(1f), if (on) accent else cLine)
                }
                b.setTextColor(if (on) contrastOn(accent) else cInk)
            }
        }
        options.forEachIndexed { i, s ->
            val b = TextView(this).apply {
                text = s
                textSize = 12f
                gravity = Gravity.CENTER
                setPadding(dp(10f), dp(6f), dp(10f), dp(6f))
                isClickable = true
                setOnClickListener {
                    paint(i)
                    onPick(i)
                }
            }
            chips.add(b)
            row.addView(b, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { rightMargin = dp(6f) })
        }
        paint(selected.coerceIn(0, (options.size - 1).coerceAtLeast(0)))
        scroll.addView(row)
        parent.addView(scroll)
    }

    /** entries: label -> color；color=0 表示「跟随/默认」，显示成药丸文字而不是色点 */
    private fun cardSwatches(
        parent: LinearLayout,
        title: String,
        entries: List<Pair<String, Int>>,
        selectedColor: Int,
        onPick: (Int) -> Unit
    ) {
        val cInk = Themes.color(this, R.attr.cInk)
        val cSub = Themes.color(this, R.attr.cSub)
        val cCard = Themes.color(this, R.attr.cCard)
        val cLine = Themes.color(this, R.attr.cLine)
        val accent = Themes.color(this, R.attr.cAccent)
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4f), 0, dp(2f))
        }
        head.addView(TextView(this).apply {
            text = title
            textSize = 12f
            setTextColor(cInk)
        })
        head.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        val hex = TextView(this).apply {
            textSize = 10.5f
            setTextColor(cSub)
        }
        head.addView(hex)
        parent.addView(head)
        val scroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(2f), 0, dp(2f))
        }
        class Ref(val color: Int, val view: TextView)
        val refs = ArrayList<Ref>()
        fun paint(sel: Int) {
            refs.forEach { r ->
                if (r.color == 0) {
                    val on = sel == 0
                    r.view.background = GradientDrawable().apply {
                        cornerRadius = dp(9f).toFloat()
                        setColor(if (on) accent else cCard)
                        setStroke(dp(1f), if (on) accent else cLine)
                    }
                    r.view.setTextColor(if (on) contrastOn(accent) else cInk)
                } else {
                    val on = sel == r.color
                    r.view.background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(r.color)
                        setStroke(dp(if (on) 2.5f else 1f), if (on) accent else 0x55000000)
                    }
                }
            }
            hex.text = if (sel == 0) "默认" else String.format("#%06X", sel and 0xFFFFFF)
        }
        entries.forEach { (label, color) ->
            val v = TextView(this).apply {
                if (color == 0) {
                    text = label
                    textSize = 11.5f
                    gravity = Gravity.CENTER
                    setPadding(dp(10f), dp(6f), dp(10f), dp(6f))
                } else {
                    contentDescription = label
                }
                isClickable = true
                setOnClickListener {
                    paint(color)
                    onPick(color)
                }
            }
            refs.add(Ref(color, v))
            if (color == 0) row.addView(v, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { rightMargin = dp(6f) })
            else row.addView(v, LinearLayout.LayoutParams(dp(30f), dp(30f)).apply {
                leftMargin = dp(3f); rightMargin = dp(3f)
            })
        }
        paint(selectedColor)
        scroll.addView(row)
        parent.addView(scroll)
    }

    private fun cardActionButton(parent: LinearLayout, label: String, accent: Boolean = false, onClick: () -> Unit) {
        val cInk = Themes.color(this, R.attr.cInk)
        val cAccent = Themes.color(this, R.attr.cAccent)
        parent.addView(TextView(this).apply {
            text = label
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding(dp(12f), dp(9f), dp(12f), dp(9f))
            setTextColor(if (accent) cAccent else cInk)
            background = ContextCompat.getDrawable(this@EditActivity, R.drawable.bg_btn_line)
            isClickable = true
            setOnClickListener { onClick() }
        }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(7f) })
    }

    private fun showBoldPanel(anchor: TextView?) {
        val t = etContent.text ?: return
        val (a, b) = selRange()
        val custom = t.getSpans(a, b, BoldSpan::class.java)
        val legacy = t.getSpans(a, b, StyleSpan::class.java).any { it.style == Typeface.BOLD }
        val weight = when {
            custom.isNotEmpty() -> custom.maxOf { it.weight }
            legacy -> 1f
            else -> Settings.boldWeight()
        }
        val value = ((weight.coerceIn(0f, 1.6f) / 1.6f) * 100f).toInt()
        showFmtPanel(anchor, "加粗程度", 0, 100, value) { p ->
            val w = (p / 100f) * 1.6f
            applyBoldRange(t, a, b, w)
            if (w > 0.02f) Settings.setBoldWeight(w)
        }
    }

    private fun showItalicPanel(anchor: TextView?) {
        val t = etContent.text ?: return
        val (a, b) = selRange()
        val custom = t.getSpans(a, b, ItalicSpan::class.java)
        val legacy = t.getSpans(a, b, StyleSpan::class.java).any { it.style == Typeface.ITALIC }
        val skew = when {
            custom.isNotEmpty() -> custom.maxOf { it.skew }
            legacy -> 0.28f
            else -> Settings.italicSkew()
        }
        val value = ((skew.coerceIn(0f, 0.8f) / 0.8f) * 100f).toInt()
        showFmtPanel(anchor, "倾斜程度", 0, 100, value) { p ->
            val sk = (p / 100f) * 0.8f
            applyItalicRange(t, a, b, sk)
            if (sk > 0.01f) Settings.setItalicSkew(sk)
        }
    }

    // ───────────────────────── 各按钮的长按详情卡片（每个按钮内容不同） ─────────────────────────

    private fun showUnderlineCard(anchor: TextView?) {
        val accent = Themes.color(this, R.attr.cAccent)
        showToolCard(anchor) { parent, _ ->
            toolCardHeader(parent, "下划线", "粗细 / 离字距离 / 颜色 · 实时预览")
            cardSlider(parent, "线条粗细", (Settings.underlineWidthDp() * 10f).toInt(), 5, 35, 1,
                fmt = { String.format(Locale.US, "%.1f dp", it / 10f) }
            ) { Settings.setUnderlineWidthDp(it / 10f); etContent.invalidate() }
            cardSlider(parent, "离字距离", (Settings.underlineGapDp() * 10f).toInt(), 5, 90, 1,
                fmt = { String.format(Locale.US, "%.1f dp", it / 10f) }
            ) { Settings.setUnderlineGapDp(it / 10f); etContent.invalidate() }
            cardChoices(parent, "线条样式", listOf("实线", "虚线（知乎风）"), Settings.underlineStyle()) {
                Settings.setUnderlineStyle(it); etContent.invalidate(); autoSave()
            }
            cardSwatches(parent, "颜色", listOf(
                "跟随字色" to 0,
                "强调色" to (accent and 0xFFFFFF),
                "朱砂" to 0x942C00,
                "赤金" to 0x946700,
                "竹青" to 0x4E8A45,
                "石青" to 0x1C5FD9,
                "白" to 0xFFFFFF,
                "墨" to 0x23201A
            ), Settings.underlineColor()) { c ->
                Settings.setUnderlineColor(c); etContent.invalidate()
            }
        }
    }

    private fun showStrikeCard(anchor: TextView?) {
        val accent = Themes.color(this, R.attr.cAccent)
        showToolCard(anchor) { parent, _ ->
            toolCardHeader(parent, "删除线", "粗细 / 上下位置 / 颜色 · 实时预览")
            cardSlider(parent, "线条粗细", (Settings.strikeWidthDp() * 10f).toInt(), 5, 40, 1,
                fmt = { String.format(Locale.US, "%.1f dp", it / 10f) }
            ) { Settings.setStrikeWidthDp(it / 10f); etContent.invalidate() }
            cardSlider(parent, "上下位置", Settings.strikePosPct(), -30, 30, 5,
                fmt = { if (it == 0) "居中" else (if (it > 0) "下移 " else "上移 ") + kotlin.math.abs(it) + "%" }
            ) { Settings.setStrikePosPct(it); etContent.invalidate() }
            cardSwatches(parent, "颜色", listOf(
                "跟随字色" to 0,
                "强调色" to (accent and 0xFFFFFF),
                "朱砂" to 0x942C00,
                "赤金" to 0x946700,
                "竹青" to 0x4E8A45,
                "石青" to 0x1C5FD9,
                "白" to 0xFFFFFF,
                "墨" to 0x23201A
            ), Settings.strikeColor()) { c ->
                Settings.setStrikeColor(c); etContent.invalidate()
            }
        }
    }

    private fun showShadowCard(anchor: TextView?) {
        val accent = Themes.color(this, R.attr.cAccent)
        showToolCard(anchor) { parent, _ ->
            toolCardHeader(parent, "文字阴影", "模糊 / 偏移 / 透明度 / 颜色 · 实时预览")
            cardSlider(parent, "模糊半径", (Settings.shadowRadiusDp() * 10f).toInt(), 0, 160, 5,
                fmt = { String.format(Locale.US, "%.1f dp", it / 10f) }
            ) { Settings.setShadowRadiusDp(it / 10f); etContent.invalidate() }
            cardSlider(parent, "横向偏移", (Settings.shadowDxDp() * 10f).toInt(), -100, 100, 5,
                fmt = { String.format(Locale.US, "%+.1f dp", it / 10f) }
            ) { Settings.setShadowDxDp(it / 10f); etContent.invalidate() }
            cardSlider(parent, "纵向偏移", (Settings.shadowDyDp() * 10f).toInt(), -100, 100, 5,
                fmt = { String.format(Locale.US, "%+.1f dp", it / 10f) }
            ) { Settings.setShadowDyDp(it / 10f); etContent.invalidate() }
            cardSlider(parent, "不透明度", Settings.shadowAlpha(), 0, 100, 5,
                fmt = { "$it%" }
            ) { Settings.setShadowAlpha(it); etContent.invalidate() }
            cardSwatches(parent, "阴影颜色", listOf(
                "黑" to 0xFF000000.toInt(),
                "白" to 0xFFFFFFFF.toInt(),
                "强调色" to (0xFF000000.toInt() or (accent and 0xFFFFFF)),
                "朱砂" to 0xFF942C00.toInt(),
                "深蓝" to 0xFF1C5FD9.toInt(),
                "深绿" to 0xFF1F8A70.toInt()
            ), Settings.shadowColor()) { c ->
                Settings.setShadowColor(c); etContent.invalidate()
            }
        }
    }

    private fun showTextColorCard(anchor: TextView?) {
        showToolCard(anchor) { parent, dismiss ->
            toolCardHeader(parent, "字色", "最近使用 / 自定义 #RRGGBB · 无选区则作用于接下来输入的字")
            val recents = Settings.customTextColors()
            if (recents.isEmpty()) {
                parent.addView(TextView(this).apply {
                    text = "还没有最近使用的自定义字色"
                    textSize = 11.5f
                    setTextColor(Themes.color(this@EditActivity, R.attr.cSub))
                    setPadding(0, dp(7f), 0, dp(2f))
                })
            } else {
                parent.addView(TextView(this).apply {
                    text = "最近使用"
                    textSize = 12f
                    setTextColor(Themes.color(this@EditActivity, R.attr.cInk))
                    setPadding(0, dp(6f), 0, dp(3f))
                })
                val scroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
                val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                for (c in recents) {
                    val chip = View(this).apply {
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.OVAL
                            setColor(c)
                            setStroke(dp(1f), 0x55000000)
                        }
                        contentDescription = String.format("#%06X", c and 0xFFFFFF)
                        isClickable = true
                        setOnClickListener {
                            applyTextColor(c, String.format("#%06X", c and 0xFFFFFF))
                            Settings.addCustomTextColor(c)
                            dismiss()
                        }
                    }
                    row.addView(chip, LinearLayout.LayoutParams(dp(30f), dp(30f)).apply {
                        leftMargin = dp(2f); rightMargin = dp(4f)
                    })
                }
                scroll.addView(row)
                parent.addView(scroll)
            }
            parent.addView(TextView(this).apply {
                text = "自定义颜色"
                textSize = 12f
                setTextColor(Themes.color(this@EditActivity, R.attr.cInk))
                setPadding(0, dp(7f), 0, dp(2f))
            })
            val hex = EditText(this).apply {
                hint = "#RRGGBB（如 #F4F6F9）"
                isSingleLine = true
                textSize = 13.5f
                setPadding(dp(8f), dp(7f), dp(8f), dp(7f))
                setTextColor(Themes.color(this@EditActivity, R.attr.cInk))
                setHintTextColor(Themes.color(this@EditActivity, R.attr.cSub))
                background = ContextCompat.getDrawable(this@EditActivity, R.drawable.bg_btn_line)
            }
            parent.addView(hex, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(2f) })
            val row2 = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(6f), 0, 0)
            }
            val apply = TextView(this).apply {
                text = "应用自定义字色"
                textSize = 12.5f
                gravity = Gravity.CENTER
                setPadding(dp(10f), dp(8f), dp(10f), dp(8f))
                setTextColor(Themes.color(this@EditActivity, R.attr.cAccent))
                background = ContextCompat.getDrawable(this@EditActivity, R.drawable.bg_btn_line)
                isClickable = true
                setOnClickListener {
                    val c = parseColorHex(hex.text.toString())
                    if (c == null) {
                        Toast.makeText(this@EditActivity, "请输入 #RRGGBB", Toast.LENGTH_SHORT).show()
                    } else {
                        applyTextColor(c, String.format("#%06X", c and 0xFFFFFF))
                        Settings.addCustomTextColor(c)
                        dismiss()
                    }
                }
            }
            val reset = TextView(this).apply {
                text = "默认字色"
                textSize = 12.5f
                gravity = Gravity.CENTER
                setPadding(dp(10f), dp(8f), dp(10f), dp(8f))
                setTextColor(Themes.color(this@EditActivity, R.attr.cInk))
                background = ContextCompat.getDrawable(this@EditActivity, R.drawable.bg_btn_line)
                isClickable = true
                setOnClickListener {
                    clearTextColorSelection()
                    dismiss()
                }
            }
            row2.addView(apply, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            row2.addView(reset, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { leftMargin = dp(6f) })
            parent.addView(row2)
        }
    }

    private fun showTextOpacityCard(anchor: TextView?) {
        val sel = effectiveSelection()?.takeIf { it.second > it.first }
        if (sel != null) commit()
        showToolCard(anchor) { parent, _ ->
            toolCardHeader(parent, "文字透明", "选中文字局部透明 + 整篇文字透明 · 实时预览")
            if (sel != null) {
                val t = etContent.text
                val hit = t.getSpans(sel.first, sel.second, TextAlphaSpan::class.java)
                val init = ((hit.firstOrNull()?.alpha ?: 255) * 100 + 127) / 255
                cardSlider(parent, "选中文字", init.coerceIn(0, 100), 0, 100, 5, fmt = { "$it%" }) { p ->
                    applyTextAlpha(sel, (p * 255 / 100).coerceIn(0, 255),
                        commitFirst = false, showToast = false)
                }
            } else {
                parent.addView(TextView(this).apply {
                    text = "未选中文字：下面只调整整篇文字透明"
                    textSize = 11.5f
                    setTextColor(Themes.color(this@EditActivity, R.attr.cSub))
                    setPadding(0, dp(6f), 0, 0)
                })
            }
            cardSlider(parent, "整篇文字", Settings.noteTextAlpha(noteId), 20, 100, 5, fmt = { "$it%" }) { p ->
                Settings.setNoteTextAlpha(noteId, p)
                applyEditorTextColors()
            }
            cardActionButton(parent, "全部重置为 100%") {
                if (sel != null) applyTextAlpha(sel, 255, commitFirst = false, showToast = false)
                Settings.setNoteTextAlpha(noteId, 100)
                applyEditorTextColors()
                autoSave()
            }
        }
    }

    private fun showQuoteCard(anchor: TextView?) {
        val accent = Themes.color(this, R.attr.cAccent)
        showToolCard(anchor) { parent, _ ->
            toolCardHeader(parent, "引用样式", "竖线 / 留白 / 淡化 / 颜色 · 已有引用实时更新")
            cardSlider(parent, "竖线粗细", (Settings.quoteBarWidthDp() * 10f).toInt(), 10, 100, 5,
                fmt = { String.format(Locale.US, "%.1f dp", it / 10f) }
            ) { Settings.setQuoteBarWidthDp(it / 10f); etContent.invalidate() }
            cardSlider(parent, "左侧留白", (Settings.quoteGapDp() * 10f).toInt(), 40, 400, 10,
                fmt = { String.format(Locale.US, "%.0f dp", it / 10f) }
            ) { Settings.setQuoteGapDp(it / 10f); etContent.invalidate(); scheduleFloatRefresh(true) }
            cardSlider(parent, "引用文字淡化", Settings.quoteTextAlphaPct(), 20, 100, 5, fmt = { "$it%" }) {
                Settings.setQuoteTextAlphaPct(it); etContent.invalidate()
            }
            cardSwatches(parent, "竖线颜色", listOf(
                "默认灰" to 0,
                "强调色" to (accent and 0xFFFFFF),
                "朱砂" to 0x942C00,
                "赤金" to 0x946700,
                "竹青" to 0x4E8A45,
                "石青" to 0x1C5FD9,
                "墨" to 0x23201A
            ), Settings.quoteBarColor()) { c ->
                Settings.setQuoteBarColor(c); etContent.invalidate()
            }
        }
    }

    private fun dividerChars(): String = "─━═┈┄"

    private fun showDividerCard(anchor: TextView?) {
        showToolCard(anchor) { parent, dismiss ->
            toolCardHeader(parent, "分割线", "每次点击续接；到一定长度自动补满整行")
            cardChoices(parent, "线条样式",
                listOf("细线 ─", "粗线 ━", "双线 ═", "虚线 ┈", "点线 ┄"),
                Settings.dividerStyle()) { Settings.setDividerStyle(it) }
            cardSlider(parent, "单次长度", Settings.dividerStepPct(), 20, 100, 5, fmt = { "$it% 行宽" }) {
                Settings.setDividerStepPct(it)
            }
            cardActionButton(parent, "把光标所在的分割线换成此样式") {
                restyleCurrentDivider()
                dismiss()
            }
        }
    }

    private fun restyleCurrentDivider() {
        val t = etContent.text ?: return
        val pos = etContent.selectionStart.coerceIn(0, t.length)
        var a = pos
        while (a > 0 && t[a - 1] != '\n') a--
        var b = pos
        while (b < t.length && t[b] != '\n') b++
        val line = t.subSequence(a, b).toString()
        if (line.isEmpty() || !line.all { dividerChars().contains(it) }) {
            Toast.makeText(this, "光标不在分割线所在行", Toast.LENGTH_SHORT).show()
            return
        }
        commit()
        val ch = Settings.dividerChar()
        etContent.runWithoutFx { t.replace(a, b, ch.repeat(line.length)) }
        etContent.setSelection((a + line.length).coerceIn(0, t.length))
        scheduleFloatRefresh()
        autoSave()
    }

    private fun showParaGapCard(anchor: TextView?) {
        showToolCard(anchor) { parent, _ ->
            toolCardHeader(parent, "段落间距", "只改回车/空行处，段内行距不变 · 默认 50")
            cardSlider(parent, "段落间距", Settings.paraGap(), 10, 100, 5) { v ->
                Settings.setParaGap(v)
                applyParagraphGaps()
                scheduleFloatRefresh(true)
                etContent.invalidate()
                autoSave()
            }
            cardActionButton(parent, "恢复默认 50") {
                Settings.setParaGap(50)
                applyParagraphGaps()
                scheduleFloatRefresh(true)
                etContent.invalidate()
                autoSave()
            }
        }
    }

    private fun cleanupRulesFor(idx: Int): List<CleanTextRule> = when (idx) {
        1 -> listOf(Cleanup.geminiQuote())
        2 -> Cleanup.spacesOnly()
        3 -> Cleanup.markdown()
        4 -> listOf(Cleanup.listBullets())
        else -> Cleanup.aiPaste()
    }

    private val cleanupActionNames = listOf("AI 粘贴清理", "去行首 >", "清特殊空格", "去 Markdown", "去列表符号")

    private fun showCleanupCard(anchor: TextView?) {
        showToolCard(anchor) { parent, dismiss ->
            toolCardHeader(parent, "清理偏好", "默认快捷动作 + 执行前确认 · 也可点「清理」打开完整面板")
            cardChoices(parent, "默认快捷动作", cleanupActionNames, Settings.cleanupDefaultAction()) {
                Settings.setCleanupDefaultAction(it)
            }
            val cb = android.widget.CheckBox(this).apply {
                text = "执行清理前先弹确认（显示将修改几处）"
                textSize = 12f
                setTextColor(Themes.color(this@EditActivity, R.attr.cInk))
                isChecked = Settings.cleanupConfirm()
                setPadding(0, dp(5f), 0, 0)
                setOnCheckedChangeListener { _, on -> Settings.setCleanupConfirm(on) }
            }
            parent.addView(cb)
            cardActionButton(parent, "立即执行所选清理", accent = true) {
                val idx = Settings.cleanupDefaultAction()
                confirmCleanup(cleanupActionNames[idx], cleanupRulesFor(idx))
                dismiss()
            }
        }
    }

    private fun showImageCard(anchor: TextView?) {
        val dims = listOf(1600, 2560, 4096, 8192)
        val curDim = Settings.insertImageMaxDim()
        val curIdx = dims.indexOfFirst { it >= curDim }.let { if (it < 0) 3 else it }
        showToolCard(anchor) { parent, dismiss ->
            toolCardHeader(parent, "插图设置", "保留分辨率优先；点击「插图」按默认方式插入")
            cardChoices(parent, "默认方式", listOf("独立一行", "行内嵌字"),
                if (Settings.insertImageInlineDefault()) 1 else 0) {
                Settings.setInsertImageInlineDefault(it == 1)
            }
            cardChoices(parent, "保留分辨率（长边）", listOf("1600", "2560", "4096", "原图"),
                curIdx) { Settings.setInsertImageMaxDim(dims[it.coerceIn(0, 3)]) }
            cardActionButton(parent, "插入独立图") {
                pendingInline = false
                imageResult.launch("image/*")
                dismiss()
            }
            cardActionButton(parent, "插入行内图") {
                pendingInline = true
                imageResult.launch("image/*")
                dismiss()
            }
        }
    }

    private fun showFoldCard(anchor: TextView?) {
        showToolCard(anchor) { parent, dismiss ->
            toolCardHeader(parent, "折叠样式", "点气泡展开；长按气泡可输入/修改标题")
            val cb = android.widget.CheckBox(this).apply {
                text = "折叠完成后弹出标题输入（不填则显示内容首行）"
                textSize = 12f
                setTextColor(Themes.color(this@EditActivity, R.attr.cInk))
                isChecked = Settings.foldAskTitle()
                setPadding(0, dp(4f), 0, 0)
                setOnCheckedChangeListener { _, on -> Settings.setFoldAskTitle(on) }
            }
            parent.addView(cb)
            cardSlider(parent, "胶囊不透明度", Settings.foldChipAlphaPct(), 30, 100, 5, fmt = { "$it%" }) {
                Settings.setFoldChipAlphaPct(it); etContent.invalidate()
            }
            cardActionButton(parent, "展开当前笔记的所有折叠") {
                val t = etContent.text
                val spans = t.getSpans(0, t.length, FoldSpan::class.java)
                if (spans.isEmpty()) {
                    Toast.makeText(this@EditActivity, "当前笔记没有折叠内容", Toast.LENGTH_SHORT).show()
                } else {
                    spans.sortedByDescending { t.getSpanStart(it) }.forEach { expandFold(it) }
                    Toast.makeText(this@EditActivity, "已展开全部折叠", Toast.LENGTH_SHORT).show()
                }
                dismiss()
            }
        }
    }

    // ───────────────────────── 离线 KaTeX 公式 ─────────────────────────

    private fun scheduleMathRenders() {
        if (!::mathRenderer.isInitialized || !::etContent.isInitialized) return
        val t = etContent.text ?: return
        if (t.isEmpty()) return
        val color = etContent.currentTextColor.takeIf { it != 0 }
            ?: Themes.color(this, R.attr.cNoteInk)
        val fs = etContent.textSize.takeIf { it > 0f } ?: (15f * d)
        for (s in t.getSpans(0, t.length, MathSpan::class.java)) {
            if (s.queued) continue
            if (s.bitmap != null && s.renderedColor == color) continue
            s.queued = true
            mathRenderer.render(s.latex, s.display, color, fs) { bmp, err ->
                s.queued = false
                s.bitmap = bmp
                s.error = err
                s.renderedColor = color
                if (::etContent.isInitialized) {
                    etContent.requestLayout()
                    etContent.invalidate()
                    // 如果渲染期间主题/字色变了，再补一次
                    etContent.post { scheduleMathRenders() }
                }
            }
        }
    }

    private fun showFormulaDialog(editSpan: MathSpan?) {
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18f), dp(8f), dp(18f), dp(4f))
        }
        val input = EditText(this).apply {
            hint = "输入 LaTeX，例如 \\frac{a}{b}、E=mc^2、\\ce{H2O}"
            setText(editSpan?.latex ?: "")
            setSelection(text.length)
            textSize = 14f
            minLines = 3
            gravity = Gravity.TOP or Gravity.START
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setPadding(dp(10f), dp(9f), dp(10f), dp(9f))
            setTextColor(Themes.color(this@EditActivity, R.attr.cInk))
            setHintTextColor(Themes.color(this@EditActivity, R.attr.cSub))
            background = ContextCompat.getDrawable(this@EditActivity, R.drawable.bg_btn_line)
            typeface = android.graphics.Typeface.MONOSPACE
        }
        val displayCb = android.widget.CheckBox(this).apply {
            text = "独立公式（居中独占一行）"
            textSize = 12.5f
            isChecked = editSpan?.display ?: false
            setTextColor(Themes.color(this@EditActivity, R.attr.cInk))
            setPadding(0, dp(6f), 0, dp(2f))
        }
        val preview = ImageView(this).apply {
            adjustViewBounds = true
            scaleType = ImageView.ScaleType.FIT_CENTER
            maxHeight = dp(170f)
            minimumHeight = dp(44f)
            setPadding(0, dp(2f), 0, dp(2f))
        }
        val status = TextView(this).apply {
            text = "预览会在输入停止约 0.3 秒后刷新 · 点正文里的公式可再次编辑"
            textSize = 11f
            setTextColor(Themes.color(this@EditActivity, R.attr.cSub))
            setPadding(0, dp(2f), 0, 0)
        }
        wrap.addView(input, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))
        wrap.addView(displayCb)
        wrap.addView(preview, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))
        wrap.addView(status)

        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        var previewRunnable: Runnable? = null
        var dlgRef: AlertDialog? = null
        fun requestPreview() {
            previewRunnable?.let { handler.removeCallbacks(it) }
            val r = Runnable {
                val tex = input.text.toString()
                if (tex.isBlank()) {
                    preview.setImageDrawable(null)
                    status.text = "输入 LaTeX 后显示预览"
                    return@Runnable
                }
                val color = Themes.color(this@EditActivity, R.attr.cNoteInk)
                val fs = android.util.TypedValue.applyDimension(
                    android.util.TypedValue.COMPLEX_UNIT_SP, 15f, resources.displayMetrics
                )
                mathRenderer.render(tex, displayCb.isChecked, color, fs) { bmp, err ->
                    if (dlgRef?.isShowing != true) return@render
                    preview.setImageBitmap(bmp)
                    status.text = when {
                        err != null -> "⚠ " + err + "（仍可插入，会尽量显示）"
                        else -> "预览 · 离线 KaTeX"
                    }
                }
            }
            previewRunnable = r
            handler.postDelayed(r, 320L)
        }
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = requestPreview()
        })
        displayCb.setOnCheckedChangeListener { _, _ -> requestPreview() }

        val builder = AlertDialog.Builder(this)
            .setTitle(if (editSpan == null) "插入公式" else "编辑公式")
            .setView(android.widget.ScrollView(this).apply { addView(wrap) })
            .setPositiveButton(if (editSpan == null) "插入" else "保存") { _, _ ->
                val tex = input.text.toString().trim()
                if (tex.isEmpty()) {
                    Toast.makeText(this, "请先输入 LaTeX 公式", Toast.LENGTH_SHORT).show()
                } else {
                    applyFormula(editSpan, tex, displayCb.isChecked)
                }
            }
            .setNegativeButton("取消", null)
        if (editSpan != null) {
            builder.setNeutralButton("删除") { _, _ -> deleteFormula(editSpan) }
        }
        val dlg = builder.create()
        dlgRef = dlg
        dlg.setOnDismissListener {
            handler.removeCallbacksAndMessages(null)
        }
        dlg.setOnShowListener {
            input.requestFocus()
            dlg.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
            if (input.text.isNotEmpty()) requestPreview()
        }
        dlg.show()
    }

    private fun applyFormula(editSpan: MathSpan?, latex: String, display: Boolean) {
        val t = etContent.text ?: return
        commit()
        if (editSpan != null) {
            val st = t.getSpanStart(editSpan)
            val en = t.getSpanEnd(editSpan)
            if (st >= 0 && en > st) {
                t.removeSpan(editSpan)
                t.replace(st, en, RichText.MATH_MARK.toString())
                val ns = MathSpan(latex, display, d)
                t.setSpan(ns, st, st + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                etContent.setSelection((st + 1).coerceAtMost(t.length))
            }
        } else {
            val sel = effectiveSelection()
            val a = (sel?.first ?: etContent.selectionStart).coerceIn(0, t.length)
            val b = (sel?.second ?: etContent.selectionStart).coerceIn(a, t.length)
            val mark = RichText.MATH_MARK.toString()
            val ins = when {
                !display -> mark
                a > 0 && t[a - 1] != '\n' -> "\n$mark\n"
                else -> "$mark\n"
            }
            t.replace(a, b, ins)
            val pos = a + ins.indexOf(RichText.MATH_MARK)
            val ns = MathSpan(latex, display, d)
            t.setSpan(ns, pos, pos + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            etContent.setSelection((pos + 1).coerceAtMost(t.length))
        }
        etContent.requestLayout()
        etContent.invalidate()
        scheduleMathRenders()
        autoSave()
    }

    private fun deleteFormula(span: MathSpan) {
        val t = etContent.text ?: return
        val st = t.getSpanStart(span)
        val en = t.getSpanEnd(span)
        if (st < 0 || en <= st) return
        commit()
        t.removeSpan(span)
        t.replace(st, en, "")
        etContent.requestLayout()
        etContent.invalidate()
        autoSave()
    }

    private fun showIndentCard(anchor: TextView?) {
        showToolCard(anchor) { parent, dismiss ->
            toolCardHeader(parent, "首行缩进", "有选区处理选中段落；无选区处理全文 · 可撤销")
            cardSlider(parent, "缩进宽度", Settings.indentCount(), 1, 6, 1, fmt = { "$it 格" }) {
                Settings.setIndentCount(it)
            }
            cardChoices(parent, "空格类型", listOf("全角（作文格）", "半角"), if (Settings.indentHalfWidth()) 1 else 0) {
                Settings.setIndentHalfWidth(it == 1)
            }
            cardActionButton(parent, "立即缩进", accent = true) {
                indentParagraphs()
                dismiss()
            }
        }
    }

    private fun applyBoldRange(t: Editable, a: Int, b: Int, weight: Float) {
        if (b <= a) return
        val custom = t.getSpans(a, b, BoldSpan::class.java)
        val keep = custom.map { Triple(t.getSpanStart(it), t.getSpanEnd(it), it.weight) }
        custom.forEach { t.removeSpan(it) }
        val legacy = t.getSpans(a, b, StyleSpan::class.java).filter { it.style == Typeface.BOLD }
        val legacyKeep = legacy.map { Triple(t.getSpanStart(it), t.getSpanEnd(it), 1f) }
        legacy.forEach { t.removeSpan(it) }
        for ((s, e, w) in keep) {
            if (s < a) t.setSpan(BoldSpan(w), s, a, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (e > b) t.setSpan(BoldSpan(w), b, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        for ((s, e, _) in legacyKeep) {
            if (s < a) t.setSpan(StyleSpan(Typeface.BOLD), s, a, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (e > b) t.setSpan(StyleSpan(Typeface.BOLD), b, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        if (weight > 0.02f) {
            t.setSpan(BoldSpan(weight.coerceAtMost(1.6f)), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    private fun applyItalicRange(t: Editable, a: Int, b: Int, skew: Float) {
        if (b <= a) return
        val custom = t.getSpans(a, b, ItalicSpan::class.java)
        val keep = custom.map { Triple(t.getSpanStart(it), t.getSpanEnd(it), it.skew) }
        custom.forEach { t.removeSpan(it) }
        val legacy = t.getSpans(a, b, StyleSpan::class.java).filter { it.style == Typeface.ITALIC }
        val legacyKeep = legacy.map { Triple(t.getSpanStart(it), t.getSpanEnd(it), 0.28f) }
        legacy.forEach { t.removeSpan(it) }
        for ((s, e, k) in keep) {
            if (s < a) t.setSpan(ItalicSpan(k), s, a, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (e > b) t.setSpan(ItalicSpan(k), b, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        for ((s, e, _) in legacyKeep) {
            if (s < a) t.setSpan(StyleSpan(Typeface.ITALIC), s, a, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (e > b) t.setSpan(StyleSpan(Typeface.ITALIC), b, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        if (skew > 0.01f) {
            t.setSpan(ItalicSpan(skew.coerceAtMost(0.8f)), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    /** 这篇笔记的正文是否已经有过相对字号 span（= 内部字号被手动改过） */
    private fun hasManualFontSize(t: CharSequence?): Boolean {
        if (t !is Spanned || t.isEmpty()) return false
        return t.getSpans(0, t.length, RelativeSizeSpan::class.java).isNotEmpty() ||
            t.getSpans(0, t.length, ParagraphSizeHintSpan::class.java).isNotEmpty()
    }

    /**
     * 没改过字号 → 跟随设置页的全局默认；
     * 改过字号 → 用第一次改动时冻结的基准（旧笔记没有冻结记录时按当时固定的 15sp 处理）。
     */
    private fun resolveNoteBaseSize(t: CharSequence?): Float {
        if (!hasManualFontSize(t)) return Settings.noteFontSize()
        val stored = Settings.noteFontBase(noteId)
        if (stored > 0f) return stored
        Settings.setNoteFontBase(noteId, 15f)
        return 15f
    }

    /** 第一次在这篇笔记里改字号时把当前基准冻结，之后全局默认再变也不影响它 */
    private fun freezeNoteBaseIfNeeded() {
        if (Settings.noteFontBase(noteId) <= 0f) {
            Settings.setNoteFontBase(noteId, noteBaseSizeSp)
        }
    }

    private fun changeSize(up: Boolean) {
        commit()
        val t = etContent.text
        val (a, b) = selRange()
        if (a >= b) return
        freezeNoteBaseIfNeeded()
        // ★ 基准字号 = **选区起点那个字实际用的字号**（多个 span 同时覆盖时按渲染规则相乘）。
        //   空段落（a==b）没有字可读，才用 curSize 连续加减档。
        val atA = t.getSpans(a, (a + 1).coerceAtMost(t.length), RelativeSizeSpan::class.java)
        val base = if (atA.isEmpty()) {
            if (a == b) curSize else 1f
        } else {
            atA.fold(1f) { acc, s -> acc * s.sizeChange }
        }

        // ★★ **切开**，不**扩张**。
        //   原实现会把 lo/hi 扩到覆盖已有 span —— 而段里往往有一条"覆盖整段"的旧标记，
        //   于是"只选 2 行改字号"会把整段 5 行全改掉 ✗（用户实测的"重大 Bug"）。
        //   正确做法：把与选区相交的旧标记切成 **左残段 + 选区 + 右残段**，只动中间那段。
        val hit = t.getSpans(a, b, RelativeSizeSpan::class.java)
        val keep = hit.map { Triple(t.getSpanStart(it), t.getSpanEnd(it), it.sizeChange) }
        hit.forEach { t.removeSpan(it) }
        for ((s, e, k) in keep) {
            // ★ 残段一律 EXCLUSIVE：否则在切点上继续打字会**同时落进新旧两条 span**
            //   → 字号相乘，看起来就像"没有缩小"（用户报的边界情况）。
            if (s < a) putSize(t, s, a, k, endInclusive = false)
            if (e > b) putSize(t, b, e, k, startInclusive = false, endInclusive = false)
        }

        val next = if (up) (base * 1.12f).coerceAtMost(2.4f) else (base * 0.89f).coerceAtLeast(0.6f)
        // 选区末尾用 INCLUSIVE：改完字号后接着写，新字沿用新字号
        putSize(t, a, b, next, startInclusive = false, endInclusive = true)
        curSize = if (next <= 0.99f || next >= 1.01f) next else 1f
        rememberTypingSize(t, a, next)
        scheduleFloatRefresh(true)
        autoSave()
    }

    /**
     * 记住「这一段最后一次改成的字号」。
     *
     * 注意：**不把整段剩余文字改掉** —— 用户可能只选了半行调字号。
     * 这里只在段尾的换行符上放一条不参与绘制的 [ParagraphSizeHintSpan]，
     * 之后在段尾继续输入时，由 [applyTypingSize] 只给新插入的字挂字号。
     */
    private fun rememberTypingSize(t: Editable, at: Int, size: Float) {
        val pos = at.coerceIn(0, t.length)
        var pStart = pos
        while (pStart > 0 && t[pStart - 1] != '\n') pStart--
        var pEnd = pos
        while (pEnd < t.length && t[pEnd] != '\n') pEnd++
        typingSizeParaStart = pStart
        typingSizePos = pEnd
        typingSizeValue = size
        // 清掉这段旧的提示；跨段的旧提示也一并清（它只对一段有效）
        t.getSpans(pStart, (pEnd + 1).coerceAtMost(t.length), ParagraphSizeHintSpan::class.java)
            .forEach { t.removeSpan(it) }
        if (pEnd < t.length) {
            t.setSpan(
                ParagraphSizeHintSpan(size), pEnd, pEnd + 1,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
    }

    /**
     * 用户改完字号后，在同一段**段尾**继续写字：新字用刚改的字号。
     *
     * 这是用户点名的边界情况：前半行缩小、后半行还是旧字号，
     * 在行末接着写时不能又回到旧字号。只作用于「新插入的范围」，
     * 不回头改已经存在的后半行。
     */
    private fun applyTypingSize() {
        if (editStart < 0 || editCount <= 0) return
        val t = etContent.text ?: return
        val a = editStart.coerceIn(0, t.length)
        val b = (editStart + editCount).coerceIn(a, t.length)
        if (b <= a) return
        // 回车/粘贴多行交给 inheritParagraphSize
        if (t.subSequence(a, b).indexOf('\n') >= 0) return

        var pStart = a
        while (pStart > 0 && t[pStart - 1] != '\n') pStart--
        var pEnd = a
        while (pEnd < t.length && t[pEnd] != '\n') pEnd++

        // 只有「在段尾继续写」才继承新字号；在段首/段中插字不强行改
        val nearEnd = a >= pEnd - editCount.coerceAtLeast(1)
        val hint = if (pEnd < t.length && nearEnd) {
            t.getSpans(pEnd, pEnd + 1, ParagraphSizeHintSpan::class.java).firstOrNull()
        } else {
            // 文末没有换行符：用本次会话里记住的位置
            null
        }
        val size = hint?.size ?: run {
            if (pStart == typingSizeParaStart && typingSizePos >= 0 && nearEnd && a >= typingSizePos - 1) {
                typingSizeValue
            } else {
                return
            }
        }
        if (size <= 0.99f || size >= 1.01f) {
            putSize(t, a, b, size, startInclusive = true, endInclusive = true)
        }
    }

    /** 挂一档字号；等于 1.0（默认）就不挂 —— 免得 span 越积越多 */
    private fun putSize(
        t: Editable, s: Int, e: Int, k: Float,
        startInclusive: Boolean = true, endInclusive: Boolean = true
    ) {
        if (e - s <= 0 || k <= 0f) return
        if (k > 0.99f && k < 1.01f) return
        var flags = when {
            startInclusive && endInclusive -> Spanned.SPAN_INCLUSIVE_INCLUSIVE
            startInclusive && !endInclusive -> Spanned.SPAN_INCLUSIVE_EXCLUSIVE
            !startInclusive && endInclusive -> Spanned.SPAN_EXCLUSIVE_INCLUSIVE
            else -> Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        }
        t.setSpan(RelativeSizeSpan(k), s, e, flags)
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
            // 去掉引用灰；正文原来的自定义字色（TextColorSpan）没动，会自己回来
            t.getSpans(a, b, QuoteTextSpan::class.java).forEach { t.removeSpan(it) }
            t.getSpans(a, b, ForegroundColorSpan::class.java)
                .filter { it.foregroundColor == RichText.QUOTE_TEXT }
                .forEach { t.removeSpan(it) }
        } else {
            t.setSpan(QuoteBarSpan(dp(4f), RichText.QUOTE_BAR), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            // Android 按优先级从高到低应用 CharacterStyle：字色(0x20) → 引用(0x10) → 透明(0)
            // 这样引用灰能盖过自定义字色，最后再乘透明 alpha（旧版优先级反了 → 彩色/引用文字怎么调都是 100%）
            val priority = 0x10 shl 16
            t.setSpan(
                QuoteTextSpan(), a, b,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE or priority
            )
        }
    }

    // ───────────────────────── 正文自定义字色（中国传统色）─────────────────────────

    /** 只认真正的选区；没有选区就提示，不把整段偷偷染色。 */
    private fun selectedForColor(): Pair<Int, Int>? = effectiveSelection()

    private fun showTextColorDialog() {
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10f), dp(2f), dp(10f), dp(2f))
        }
        val dlg = AlertDialog.Builder(this)
            .setTitle("文字颜色 · 中国传统色")
            .setView(android.widget.ScrollView(this).apply { addView(wrap) })
            .setNegativeButton("取消", null)
            .create()

        val clear = TextView(this).apply {
            text = "默认（去掉字色）"
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
            setTextColor(Themes.color(this@EditActivity, R.attr.cInk))
            background = ContextCompat.getDrawable(this@EditActivity, R.drawable.bg_btn_line)
            isClickable = true
            setOnClickListener {
                clearTextColorSelection()
                dlg.dismiss()
            }
        }
        wrap.addView(
            clear,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(2f); bottomMargin = dp(6f) }
        )

        // 「常用」：只放 8 个真正分得开的色相，先解决“看不出区别”
        wrap.addView(TextView(this).apply {
            text = "常用"
            textSize = 11f
            setTextColor(Themes.color(this@EditActivity, R.attr.cSub))
            setPadding(0, dp(6f), 0, 0)
        })
        // 常用色固定宽度、横向可滑动，不再把 9 个色块挤在一行里
        val quickRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(2f), 0, dp(6f))
        }
        TextPalette.DISTINCT.forEach { name ->
            val color = TextPalette.colorOf(name) ?: return@forEach
            val cell = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                isClickable = true
                setPadding(dp(1f), dp(3f), dp(1f), dp(3f))
                setOnClickListener {
                    applyTextColor(color, name)
                    dlg.dismiss()
                }
                addView(colorSwatch(color, 30f))
                addView(TextView(this@EditActivity).apply {
                    text = name
                    textSize = 9.5f
                    maxLines = 1
                    gravity = Gravity.CENTER
                    setTextColor(Themes.color(this@EditActivity, R.attr.cSub))
                })
            }
            quickRow.addView(cell, LinearLayout.LayoutParams(dp(52f), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = dp(2f)
            })
        }
        val quickScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(quickRow)
        }
        wrap.addView(quickScroll)

        wrap.addView(TextView(this).apply {
            text = "更多传统色"
            textSize = 11f
            setTextColor(Themes.color(this@EditActivity, R.attr.cSub))
            setPadding(0, dp(2f), 0, 0)
        })
        val perRow = 5
        var row: LinearLayout? = null
        TextPalette.COLORS.forEachIndexed { i, item ->
            val (name, color) = item
            if (i % perRow == 0) {
                row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, dp(3f), 0, dp(3f))
                }
                wrap.addView(row)
            }
            val cell = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                isClickable = true
                setPadding(dp(2f), dp(4f), dp(2f), dp(4f))
                setOnClickListener {
                    applyTextColor(color, name)
                    dlg.dismiss()
                }
                addView(colorSwatch(color, 32f))
                addView(TextView(this@EditActivity).apply {
                    text = name
                    textSize = 8.5f
                    maxLines = 1
                    gravity = Gravity.CENTER
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    setTextColor(Themes.color(this@EditActivity, R.attr.cSub))
                })
            }
            row!!.addView(
                cell,
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            )
        }

        // 内置色再多也不可能覆盖所有喜好 → 给一个真正的 RGB / Hex 入口
        val custom = TextView(this).apply {
            text = "自定义颜色"
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding(dp(12f), dp(11f), dp(12f), dp(11f))
            setTextColor(Themes.color(this@EditActivity, R.attr.cAccent))
            background = ContextCompat.getDrawable(this@EditActivity, R.drawable.bg_btn_line)
            isClickable = true
            setOnClickListener {
                showCustomColorDialog(dlg)
            }
        }
        wrap.addView(
            custom,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8f) }
        )
        dlg.show()
    }

    /** 把 #RGB / #RRGGBB / #AARRGGBB 解析成 ARGB；失败返回 null */
    private fun parseColorHex(s: String): Int? {
        var h = s.trim().removePrefix("#").removePrefix("＃")
        if (h.length == 3) h = h.map { "$it$it" }.joinToString("")
        if (h.length == 6) h = "FF" + h
        if (h.length != 8) return null
        return h.toLongOrNull(16)?.toInt()
    }

    private fun hexOf(color: Int): String =
        String.format("#%08X", color)

    /**
     * 自定义字色：RGB 滑条 + Hex 输入 + 实时预览 + 最近使用。
     * 真正的颜色仍然写进 [TextColorSpan]，所以不需要改笔记格式。
     */
    private fun showCustomColorDialog(parent: AlertDialog?) {
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18f), dp(8f), dp(18f), dp(4f))
        }
        val preview = TextView(this).apply {
            text = "拾念 · 示例文字"
            textSize = 19f
            gravity = Gravity.CENTER
            setPadding(dp(12f), dp(14f), dp(12f), dp(14f))
            background = ContextCompat.getDrawable(this@EditActivity, R.drawable.bg_btn_line)
        }
        wrap.addView(preview)

        val hex = EditText(this).apply {
            hint = "#RRGGBB 或 #AARRGGBB"
            textSize = 14f
            setSingleLine(true)
            setPadding(dp(8f), dp(4f), dp(8f), dp(4f))
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        }
        wrap.addView(
            hex,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8f) }
        )

        // RGB 滑条
        val sr = android.widget.SeekBar(this).apply { max = 255 }
        val sg = android.widget.SeekBar(this).apply { max = 255 }
        val sb = android.widget.SeekBar(this).apply { max = 255 }
        fun rgbRow(name: String, bar: android.widget.SeekBar): LinearLayout {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            row.addView(TextView(this).apply {
                text = name
                textSize = 12f
                setTextColor(Themes.color(this@EditActivity, R.attr.cSub))
                gravity = Gravity.CENTER
            }, LinearLayout.LayoutParams(dp(20f), LinearLayout.LayoutParams.WRAP_CONTENT))
            row.addView(bar, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(TextView(this).apply {
                text = "0"
                textSize = 11f
                gravity = Gravity.END
                setTextColor(Themes.color(this@EditActivity, R.attr.cSub))
                tag = name + "_value"
            }, LinearLayout.LayoutParams(dp(36f), LinearLayout.LayoutParams.WRAP_CONTENT))
            return row
        }
        val rr = rgbRow("R", sr)
        val rg = rgbRow("G", sg)
        val rb = rgbRow("B", sb)
        wrap.addView(rr)
        wrap.addView(rg)
        wrap.addView(rb)

        var color = Themes.color(this@EditActivity, R.attr.cInk)
        var syncing = false

        fun valueText(row: LinearLayout, v: Int) {
            (row.getChildAt(2) as? TextView)?.text = v.toString()
        }

        fun setColor(c: Int, updateHex: Boolean = true, updateBars: Boolean = true) {
            color = c
            preview.setTextColor(c)
            if (updateBars) {
                syncing = true
                sr.progress = (c shr 16) and 0xFF
                sg.progress = (c shr 8) and 0xFF
                sb.progress = c and 0xFF
                valueText(rr, sr.progress)
                valueText(rg, sg.progress)
                valueText(rb, sb.progress)
                syncing = false
            }
            if (updateHex) {
                syncing = true
                hex.setText(hexOf(c))
                hex.setSelection(hex.text.length)
                syncing = false
            }
        }

        val listener = object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: android.widget.SeekBar?, progress: Int, fromUser: Boolean) {
                if (syncing) return
                color = (0xFF shl 24) or
                    (sr.progress shl 16) or (sg.progress shl 8) or sb.progress
                setColor(color, updateHex = true, updateBars = false)
                valueText(rr, sr.progress)
                valueText(rg, sg.progress)
                valueText(rb, sb.progress)
            }

            override fun onStartTrackingTouch(bar: android.widget.SeekBar?) {}
            override fun onStopTrackingTouch(bar: android.widget.SeekBar?) {}
        }
        sr.setOnSeekBarChangeListener(listener)
        sg.setOnSeekBarChangeListener(listener)
        sb.setOnSeekBarChangeListener(listener)

        hex.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (syncing) return
                val c = parseColorHex(s?.toString() ?: "") ?: return
                setColor(c, updateHex = false, updateBars = true)
            }
        })

        // 最近使用的自定义色
        val recents = Settings.customTextColors()
        if (recents.isNotEmpty()) {
            wrap.addView(TextView(this).apply {
                text = "最近使用"
                textSize = 11.5f
                setTextColor(Themes.color(this@EditActivity, R.attr.cSub))
                setPadding(0, dp(8f), 0, dp(2f))
            })
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            recents.forEach { c ->
                val chip = View(this).apply {
                    background = GradientDrawable().apply {
                        cornerRadius = dp(7f).toFloat()
                        setColor(c)
                        setStroke(dp(1f), 0x33000000)
                    }
                    isClickable = true
                    setOnClickListener { setColor(c, updateHex = true, updateBars = true) }
                }
                row.addView(
                    chip,
                    LinearLayout.LayoutParams(dp(30f), dp(30f)).apply { marginEnd = dp(7f) }
                )
            }
            wrap.addView(row)
        }

        setColor(if (selectedForColor() != null) {
            etContent.text.getSpans(
                selectedForColor()!!.first, selectedForColor()!!.second,
                TextColorSpan::class.java
            ).firstOrNull()?.color ?: Themes.color(this@EditActivity, R.attr.cNoteInk)
        } else {
            if (curTextColor != 0) curTextColor else Themes.color(this@EditActivity, R.attr.cNoteInk)
        })

        val dlg = AlertDialog.Builder(this)
            .setTitle("自定义字色")
            .setView(android.widget.ScrollView(this).apply { addView(wrap) })
            .setPositiveButton("应用") { _, _ ->
                applyTextColor(color, String.format("#%08X", color))
                Settings.addCustomTextColor(color)
                parent?.dismiss()
            }
            .setNegativeButton("取消", null)
            .create()
        dlg.show()
    }

    private fun applyTextColor(color: Int, name: String) {
        if (toolbarTitleTarget) {
            // 标题是独立 EditText（不是正文 RichText），改的是整篇笔记的标题字色
            Settings.setNoteTitleColor(noteId, color)
            lastTouchedTitle = true
            applyEditorTextColors()
            updateTextColorButton()
            Toast.makeText(this, "标题字色：$name", Toast.LENGTH_SHORT).show()
            return
        }
        val range = selectedForColor()
        curTextColor = color
        updateTextColorButton()
        if (range != null) {
            commit()
            val t = etContent.text ?: return
            putTextColor(t, range.first, range.second, color)
            autoSave()
            Toast.makeText(this, "字色：$name", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(this, "已选字色：$name，接着输入的字会用它", Toast.LENGTH_SHORT).show()
        }
    }

    private fun clearTextColorSelection() {
        if (toolbarTitleTarget) {
            Settings.setNoteTitleColor(noteId, 0)
            applyEditorTextColors()
            updateTextColorButton()
            Toast.makeText(this, "已恢复标题默认字色", Toast.LENGTH_SHORT).show()
            return
        }
        val range = selectedForColor()
        curTextColor = 0
        updateTextColorButton()
        if (range != null) {
            commit()
            val t = etContent.text ?: return
            clearTextColor(t, range.first, range.second)
            autoSave()
            Toast.makeText(this, "已恢复默认字色", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(this, "已恢复默认字色，接着输入的字不再染色", Toast.LENGTH_SHORT).show()
        }
    }

    private fun updateTextColorButton() {
        val titleCol = if (::etTitle.isInitialized) Settings.noteTitleColor(noteId) else 0
        if (toolbarTitleTarget && titleCol != 0) {
            btnTextColor?.setTextColor(titleCol)
            return
        }
        btnTextColor?.setTextColor(
            if (curTextColor == 0) Themes.color(this, R.attr.cNoteInk)
            else curTextColor
        )
    }

    /** 选中一部分文字 → 调这一部分的透明度（0..100%，100% 即清除局部透明） */
    private fun showTextOpacityDialog() {
        val sel = selectedForColor()
        if (sel == null) {
            Toast.makeText(this, "先选中要调整透明度的文字", Toast.LENGTH_SHORT).show()
            return
        }
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18f), dp(8f), dp(18f), dp(4f))
        }
        val preview = TextView(this).apply {
            text = "选中文字透明度预览"
            textSize = 17f
            gravity = Gravity.CENTER
            setPadding(dp(12f), dp(14f), dp(12f), dp(14f))
            setTextColor(Themes.color(this@EditActivity, R.attr.cNoteInk))
            background = ContextCompat.getDrawable(this@EditActivity, R.drawable.bg_btn_line)
        }
        wrap.addView(preview)
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(14f), 0, 0)
        }
        val bar = android.widget.SeekBar(this).apply {
            setPadding(dp(4f), dp(8f), dp(4f), dp(8f))
            max = 100
        }
        val t = etContent.text
        val hit = t.getSpans(sel.first, sel.second, TextAlphaSpan::class.java)
        val initAlpha = hit.firstOrNull()?.alpha ?: 255
        val initPct = ((initAlpha * 100 + 127) / 255).coerceIn(0, 100)
        bar.progress = initPct
        val valTv = TextView(this).apply {
            text = initPct.toString() + "%"
            textSize = 13f
            minWidth = dp(44f)
            gravity = Gravity.CENTER
            setTextColor(Themes.color(this@EditActivity, R.attr.cInk))
        }
        row.addView(bar, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(valTv)
        wrap.addView(row)
        preview.alpha = initPct / 100f
        Ratchet.attach(bar, 5, {
            val p = bar.progress
            valTv.text = p.toString() + "%"
            preview.alpha = p / 100f
        })
        AlertDialog.Builder(this)
            .setTitle("选中文字透明度")
            .setView(wrap)
            .setPositiveButton("应用") { _, _ ->
                val alpha = (bar.progress * 255 / 100).coerceIn(0, 255)
                applyTextAlpha(sel, alpha)
            }
            .setNeutralButton("恢复 100%") { _, _ ->
                applyTextAlpha(sel, 255)
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun applyTextAlpha(
        range: Pair<Int, Int>, alpha: Int, commitFirst: Boolean = true, showToast: Boolean = true
    ) {
        val a = alpha.coerceIn(0, 255)
        val t = etContent.text ?: return
        val s0 = range.first.coerceIn(0, t.length)
        val e0 = range.second.coerceIn(s0, t.length)
        if (e0 <= s0) return
        if (commitFirst) commit()
        val hit = t.getSpans(s0, e0, TextAlphaSpan::class.java)
        val keep = hit.map { Triple(t.getSpanStart(it), t.getSpanEnd(it), it.alpha) }
        hit.forEach { t.removeSpan(it) }
        for ((s, e, al) in keep) {
            if (s < s0 && s >= 0) putTextAlpha(t, s, s0, al)
            if (e > e0) putTextAlpha(t, e0, e, al)
        }
        if (a < 255) putTextAlpha(t, s0, e0, a)
        etContent.invalidate()
        autoSave()
        if (showToast) {
            Toast.makeText(
                this,
                if (a >= 255) "已恢复选中文字 100% 不透明" else "选中文字透明度：" + (a * 100 / 255) + "%",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun putTextAlpha(t: Editable, a: Int, b: Int, alpha: Int) {
        if (b <= a || alpha >= 255) return
        // 最低优先级(0)：最后应用，叠在 TextColorSpan(0x20) / QuoteTextSpan(0x10) 之后乘 alpha
        t.setSpan(
            TextAlphaSpan(alpha), a, b,
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )
    }

    /** 把 [a,b) 区间换色；相交的旧色只切掉交集，保留选区外的部分。 */
    private fun putTextColor(t: Editable, a: Int, b: Int, color: Int) {
        if (b <= a) return
        val hit = t.getSpans(a, b, TextColorSpan::class.java)
        val keep = hit.map { Triple(t.getSpanStart(it), t.getSpanEnd(it), it.color) }
        hit.forEach { t.removeSpan(it) }
        val flags = Spanned.SPAN_EXCLUSIVE_EXCLUSIVE or (0x20 shl 16)
        for ((s, e, c) in keep) {
            if (s < a) t.setSpan(TextColorSpan(c), s, a, flags)
            if (e > b) t.setSpan(TextColorSpan(c), b, e, flags)
        }
        t.setSpan(TextColorSpan(color), a, b, flags)
    }

    private fun clearTextColor(t: Editable, a: Int, b: Int) {
        if (b <= a) return
        val hit = t.getSpans(a, b, TextColorSpan::class.java)
        val keep = hit.map { Triple(t.getSpanStart(it), t.getSpanEnd(it), it.color) }
        hit.forEach { t.removeSpan(it) }
        val flags = Spanned.SPAN_EXCLUSIVE_EXCLUSIVE or (0x20 shl 16)
        for ((s, e, c) in keep) {
            if (s < a) t.setSpan(TextColorSpan(c), s, a, flags)
            if (e > b) t.setSpan(TextColorSpan(c), b, e, flags)
        }
    }

    /** 选好颜色后再打字：新插入的那一段自动带上当前字色。 */
    private fun inheritTextColor() {
        if (curTextColor == 0) return
        if (editStart < 0 || editCount <= 0) return
        val t = etContent.text ?: return
        if (android.view.inputmethod.BaseInputConnection.getComposingSpanStart(t) >= 0) return
        val a = editStart.coerceIn(0, t.length)
        val b = (editStart + editCount).coerceIn(a, t.length)
        if (b > a) putTextColor(t, a, b, curTextColor)
    }

    /**
     * 键盘输入/替换后，把光标前一个字符的**局部字体样式**继承给新插入的字：
     * 粗体、斜体、下划线、删除线、阴影、局部字色、局部透明、相对字号。
     * 以前这些 span 都是 EXCLUSIVE，接着在样式末尾打字时会突然变回默认字体，看起来就像“字体消失”。
     */
    private fun inheritTypingStyles() {
        if (editStart < 0 || editCount <= 0) return
        val t = etContent.text ?: return
        val a = editStart.coerceIn(0, t.length)
        val b = (editStart + editCount).coerceIn(a, t.length)
        if (b <= a || editCount > 24) return
        val inserted = t.subSequence(a, b)
        if (inserted.indexOf('\n') >= 0) return
        val prev = a - 1
        if (prev < 0 || prev >= t.length) return

        fun <T : Any> inherit(
            clazz: Class<T>,
            flags: Int = Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
            apply: (T) -> Any?
        ) {
            if (t.getSpans(a, b, clazz).isNotEmpty()) return
            val src = t.getSpans(prev, prev + 1, clazz).firstOrNull() ?: return
            val copy = apply(src) ?: return
            try {
                t.setSpan(copy, a, b, flags)
            } catch (_: Throwable) {
            }
        }
        inherit(BoldSpan::class.java) { BoldSpan(it.weight) }
        inherit(ItalicSpan::class.java) { ItalicSpan(it.skew) }
        inherit(UnderlineGapSpan::class.java) { UnderlineGapSpan() }
        inherit(StrikeStyleSpan::class.java) { StrikeStyleSpan() }
        inherit(ShadowSpan::class.java) { ShadowSpan() }
        // 用户显式选了“接下来输入的字色”时，inheritTextColor 已经处理；否则继承前一个字的局部字色
        if (curTextColor == 0) inherit(TextColorSpan::class.java,
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE or (0x20 shl 16)) { TextColorSpan(it.color) }
        inherit(TextAlphaSpan::class.java, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) { TextAlphaSpan(it.alpha) }
        // 相对字号：applyTypingSize 没覆盖到的段中插入也沿用前一个字的大小（避免重复乘算）
        if (t.getSpans(a, b, RelativeSizeSpan::class.java).isEmpty()) {
            val prevSizes = t.getSpans(prev, prev + 1, RelativeSizeSpan::class.java)
            if (prevSizes.isNotEmpty()) {
                var k = 1f
                for (s in prevSizes) k *= s.sizeChange
                if (k > 0.99f && k < 1.01f) return
                if (k > 0.02f) {
                    try {
                        t.setSpan(
                            RelativeSizeSpan(k), a, b,
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                        )
                    } catch (_: Throwable) {
                    }
                }
            }
        }
    }

    private fun colorSwatch(color: Int, sizeDp: Float): View = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
        background = GradientDrawable().apply {
            cornerRadius = dp(8f).toFloat()
            setColor(color)
            setStroke(dp(1f), 0x55000000)
        }
    }

    // ───────────────────────── 清理与查找替换（只作用于当前笔记） ─────────────────────────

    /** 把一条规则应用到当前 Editable；返回改了多少处 */
    private fun applyCleanRule(t: Editable, rule: CleanTextRule): Int {
        val matches = rule.regex.findAll(t.toString()).toList()
        if (matches.isEmpty()) return 0
        var n = 0
        for (m in matches.asReversed()) {
            val s = m.range.first
            val e = m.range.last + 1
            if (s < 0 || e <= s || e > t.length) continue
            t.replace(s, e, rule.replacement)
            n++
        }
        return n
    }

    /** 一次执行多条规则；整体只记一次撤销、只落一次库 */
    private fun applyCleanRules(rules: List<CleanTextRule>): Int {
        val t = etContent.text ?: return 0
        if (rules.isEmpty()) return 0
        commit()
        var total = 0
        suppress = true
        try {
            for (r in rules) total += applyCleanRule(t, r)
        } catch (e: Exception) {
            Logs.e("EditActivity", e, "批量清理失败")
        } finally {
            suppress = false
        }
        // 清理可能删到折叠占位符：先让 guardFolds 用**清理前**的登记表对账，
        // 把藏起来的原文放回去，再重建登记表。顺序反了就会静默丢折叠内容。
        guardFolds()
        rebuildFolds()
        applyParagraphGaps()
        scheduleFloatRefresh(true)
        etContent.invalidate()
        if (total > 0) autoSave()
        return total
    }

    private fun confirmCleanup(label: String, rules: List<CleanTextRule>) {
        val t = etContent.text ?: return
        val n = Cleanup.count(t.toString(), rules)
        if (n <= 0) {
            Toast.makeText(this, "没有找到需要清理的内容", Toast.LENGTH_SHORT).show()
            return
        }
        if (!Settings.cleanupConfirm()) {
            val done = applyCleanRules(rules)
            Toast.makeText(this, "已清理 " + done + " 处（可在长按「清理」卡片里重新开启确认）", Toast.LENGTH_SHORT).show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle(label)
            .setMessage("将修改约 " + n + " 处。\n只作用于当前笔记，执行后可撤销。")
            .setPositiveButton("执行") { _, _ ->
                val done = applyCleanRules(rules)
                Toast.makeText(this, "已清理 " + done + " 处", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    /**
     * 「清理」面板：
     *  · AI 粘贴清理（Gemini 行首 >、特殊空格、零宽、连续空格）；
     *  · 单独去 > / 去 Markdown / 去列表符号；
     *  · 自定义查找替换（替换为空 = 删除）。
     *
     * 所有操作只作用于当前笔记，执行前 commit()，随时可撤销。
     */
    private fun showCleanupDialog() {
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18f), dp(6f), dp(18f), dp(4f))
        }
        fun hint(s: String) {
            wrap.addView(TextView(this).apply {
                text = s
                textSize = 11.5f
                setTextColor(Themes.color(this@EditActivity, R.attr.cSub))
                setPadding(0, dp(2f), 0, dp(6f))
            })
        }
        fun action(label: String, run: () -> Unit) {
            wrap.addView(TextView(this).apply {
                text = label
                textSize = 13.5f
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12f), dp(11f), dp(12f), dp(11f))
                setTextColor(Themes.color(this@EditActivity, R.attr.cInk))
                background = ContextCompat.getDrawable(this@EditActivity, R.drawable.bg_btn_line)
                isClickable = true
                setOnClickListener { run() }
            }, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(6f) })
        }

        hint("全部只作用于当前笔记；执行前会自动留撤销点。")
        action("AI 粘贴清理 · 去 Gemini 行首 > / 特殊空格 / 多余空格") {
            confirmCleanup("AI 粘贴清理", Cleanup.aiPaste())
        }
        action("只去掉每行开头的 >（Gemini 诗歌）") {
            confirmCleanup("去掉行首 >", listOf(Cleanup.geminiQuote()))
        }
        action("只清特殊空格 / 零宽字符") {
            confirmCleanup("清理特殊空格", Cleanup.spacesOnly())
        }
        action("去掉 Markdown 标记（** / __ / # / `）") {
            confirmCleanup("去 Markdown 标记", Cleanup.markdown())
        }
        action("去掉行首列表符号（- / * / +）") {
            confirmCleanup("去行首列表符号", listOf(Cleanup.listBullets()))
        }

        // 自定义查找替换
        wrap.addView(TextView(this).apply {
            text = "自定义查找替换"
            textSize = 12.5f
            setTextColor(Themes.color(this@EditActivity, R.attr.cSub))
            setPadding(0, dp(10f), 0, dp(4f))
        })
        val find = EditText(this).apply {
            hint = "查找文字或符号"
            textSize = 14f
            setSingleLine(true)
            setPadding(dp(8f), dp(2f), dp(8f), dp(2f))
        }
        val replace = EditText(this).apply {
            hint = "替换为（留空 = 删除）"
            textSize = 14f
            setSingleLine(true)
            setPadding(dp(8f), dp(2f), dp(8f), dp(2f))
        }
        val regex = android.widget.CheckBox(this).apply {
            text = "按正则表达式查找"
            textSize = 12f
            setTextColor(Themes.color(this@EditActivity, R.attr.cSub))
        }
        val countLabel = TextView(this).apply {
            text = "找到 0 处"
            textSize = 11.5f
            setTextColor(Themes.color(this@EditActivity, R.attr.cSub))
            setPadding(0, dp(2f), 0, dp(4f))
        }
        fun updateCount() {
            val rule = Cleanup.custom(find.text.toString(), replace.text.toString(), regex.isChecked)
            val n = if (rule == null) 0 else rule.regex.findAll(etContent.text.toString()).count()
            countLabel.text = "找到 " + n + " 处"
        }
        val watcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = updateCount()
        }
        find.addTextChangedListener(watcher)
        regex.setOnCheckedChangeListener { _, _ -> updateCount() }
        wrap.addView(find, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))
        wrap.addView(replace, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))
        wrap.addView(regex)
        wrap.addView(countLabel)
        val runCustom = TextView(this).apply {
            text = "全部替换 / 删除"
            textSize = 13.5f
            gravity = Gravity.CENTER
            setPadding(dp(12f), dp(11f), dp(12f), dp(11f))
            setTextColor(Themes.color(this@EditActivity, R.attr.cAccent))
            background = ContextCompat.getDrawable(this@EditActivity, R.drawable.bg_btn_line)
            isClickable = true
            setOnClickListener {
                val rule = Cleanup.custom(find.text.toString(), replace.text.toString(), regex.isChecked)
                if (rule == null) {
                    Toast.makeText(this@EditActivity, "请先输入要查找的文字；正则需要有效", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val n = rule.regex.findAll(etContent.text.toString()).count()
                if (n <= 0) {
                    Toast.makeText(this@EditActivity, "没有找到", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                AlertDialog.Builder(this@EditActivity)
                    .setTitle("查找替换")
                    .setMessage(
                        "将修改 " + n + " 处。\n" +
                            (if (replace.text.isEmpty()) "替换内容为空：这些文字会被删除。" else "替换为：" + replace.text)
                    )
                    .setPositiveButton("执行") { _, _ ->
                        val done = applyCleanRules(listOf(rule))
                        Toast.makeText(this@EditActivity, "已修改 " + done + " 处", Toast.LENGTH_SHORT).show()
                        updateCount()
                    }
                    .setNegativeButton("取消", null)
                    .show()
            }
        }
        wrap.addView(runCustom, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(2f) })

        AlertDialog.Builder(this)
            .setTitle("清理 · 当前笔记")
            .setView(android.widget.ScrollView(this).apply { addView(wrap) })
            .setNegativeButton("关闭", null)
            .show()
    }

    /**
     * 长横线（分割线）。
     *
     * 用户要的节奏：
     *   · 第一下 = 约 1/3 屏宽；
     *   · 第二下**紧接在第一段后面**（同一行），不是掉到下一段；
     *   · 第三下把剩下的右边补完，三下正好一屏宽；
     *   · 已经铺满就不再增长。
     *
     * 做法：把光标留在虚线**末尾、换行符之前**；下一次点击检测到「这一行全是 ─」
     * 就在行尾续接，于是永远不会另起一段。
     */
    /**
     * 格式栏最右「缩进」：给自然段首行加两个全角空格（作文两格）。
     * 有选区时只处理与选区相交的段落；没选区时处理全文段落。
     * 空行、纯图片行、分割线行和已经以两个全角空格开头的段落跳过。
     */
    private fun indentParagraphs() {
        commit()
        val t = etContent.text
        val len = t.length
        val sel = effectiveSelection()
        val a = sel?.first?.coerceIn(0, len) ?: 0
        val b = sel?.second?.coerceIn(0, len) ?: len
        val cursor = etContent.selectionStart.coerceIn(0, len)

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
            val s = p[0]
            val e = p[1]
            val hit = if (sel != null) {
                if (e > s) maxOf(s, a) < minOf(e, b) else a <= s && s < b
            } else {
                true
            }
            if (!hit || e <= s) continue
            // 空行 / 纯图片 / 分割线不是要缩进的文字段落
            var hasText = false
            for (i in s until e) {
                val c = t[i]
                if (!c.isWhitespace() && c != '\uFFFC' && c != '─') {
                    hasText = true
                    break
                }
            }
            if (!hasText) continue
            // 已缩进过（以全角/半角空格开头）的段落跳过
            if (e > s && (t[s] == '\u3000' || t[s] == ' ')) continue
            targets.add(s)
        }
        if (targets.isEmpty()) {
            Toast.makeText(
                this,
                if (sel != null) "选中的段落没有可缩进的正文（或已经缩进）" else "没有需要缩进的段落",
                Toast.LENGTH_SHORT
            ).show()
            return
        }

        val half = Settings.indentHalfWidth()
        val cols = Settings.indentCount()
        val ins = (if (half) " " else "\u3000").repeat(cols)
        etContent.runWithoutFx {
            for (p in targets.sortedDescending()) t.insert(p, ins)
        }
        fun mapPos(x: Int): Int = x + ins.length * targets.count { it <= x }
        if (sel != null) {
            val na = mapPos(a).coerceIn(0, t.length)
            val nb = mapPos(b).coerceIn(0, t.length)
            etContent.setSelection(na, nb)
        } else {
            etContent.setSelection(mapPos(cursor).coerceIn(0, t.length))
        }
        scheduleFloatRefresh(true)
        Toast.makeText(
            this,
            "已为首行缩进 " + targets.size + " 段（" + cols + " 个" + (if (half) "半角空格" else "全角空格") + "）",
            Toast.LENGTH_SHORT
        ).show()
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

        val dashW = etContent.paint.measureText("─").coerceAtLeast(1f)
        val contentW = (etContent.width - etContent.totalPaddingLeft - etContent.totalPaddingRight)
            .coerceAtLeast(dp(80f))
        val fullCols = DividerMath.fullCols(contentW.toFloat(), dashW)
        val pct = Settings.dividerStepPct()
        val unit = ((fullCols * pct + 50) / 100).coerceIn(3, fullCols)
        val ch = Settings.dividerChar()

        if (line.isNotEmpty() && line.all { dividerChars().contains(it) }) {
            // 光标站在一条分割线上：往右续接，最多铺满一行
            val have = line.length
            val remain = fullCols - have
            if (remain <= 0) {
                Toast.makeText(this, "这一行已经铺满了", Toast.LENGTH_SHORT).show()
                etContent.setSelection((a + have).coerceIn(0, t.length))
                return
            }
            val addN = if (pct >= 100 || remain <= unit + 2) remain else minOf(unit, remain)
            val add = ch.repeat(addN)
            // 插在行尾（不在光标处，避免用户点在中间时把线截断）
            etContent.runWithoutFx { t.insert(a + have, add) }
            etContent.setSelection((a + have + addN).coerceIn(0, t.length))
            scheduleFloatRefresh()
            return
        }

        // 新起一条分割线：前导换行 + 一段横线 + 尾部换行；光标停在横线末尾
        val lead = if (pos == 0 || t[pos - 1] == '\n') "" else "\n"
        val seg = lead + ch.repeat(unit) + "\n"
        etContent.runWithoutFx { t.insert(pos, seg) }
        etContent.setSelection((pos + lead.length + unit).coerceIn(0, t.length))
        scheduleFloatRefresh()
    }

    private fun insertImage(uri: Uri, inline: Boolean = false) {
        try {
            val bmp = contentResolver.openInputStream(uri)?.use { input ->
                val tmp = File(cacheDir, "note_img_src.jpg")
                tmp.outputStream().use { out -> input.copyTo(out) }
                // 保留原图分辨率（上限可在长按「插图」卡片里调：1600/2560/4096/原图）
                Settings.decodeUpright(tmp.absolutePath, Settings.insertImageMaxDim())
            }
            if (bmp == null) {
                Toast.makeText(this, "图片读取失败", Toast.LENGTH_SHORT).show()
                return
            }
            // 无损 PNG 保存正文插图（不再 JPEG 88 二压）
            val file = File(filesDir, "image_" + System.currentTimeMillis() + ".png")
            file.outputStream().use { out -> bmp.compress(Bitmap.CompressFormat.PNG, 100, out) }
            commit()
            val pos = etContent.selectionStart.coerceIn(0, etContent.text.length)
            // 行内：不加换行 → 图就留在句子中间（"这是一股 [图] 暗潮汹涌的局势。"）
            // 独立图：**只在图前面换行，后面不换行** —— 这样光标就在图右侧，
            // 打出来的第一行文字与图片顶端对齐，而不是从图片中间开始。
            val atLineStart = pos == 0 || etContent.text[pos - 1] == '\n'
            val seg = if (inline || atLineStart) {
                Doc.PH.toString()
            } else {
                "\n" + Doc.PH
            }
            etContent.runWithoutFx { etContent.text.insert(pos, seg) }
            val imgPos = if (inline || atLineStart) pos else pos + 1
            val maxW = imgMaxW()
            // 行内图：默认只占约 38% —— 否则一句话里塞不下它，"这是一股[图]暗潮…"会变成
            // "这是一股" 单独一行、图再单独一行，行内的意思就没了
            val w = if (inline) {
                (maxW * INLINE_W_RATIO).toInt()
                    .coerceAtMost(bmp.width)
                    .coerceAtLeast(imgMinW(maxW, bmp))
            } else {
                maxW.coerceAtMost(bmp.width).coerceAtLeast(imgMinW(maxW, bmp))
            }
            // 高度按「行」记下来（总纲 四·保险①）：字号一变，图跟着行高缩放，版面不崩
            val lh = etContent.textSize * 1.85f
            val hPx = w.toFloat() * bmp.height / bmp.width
            val lines = if (lh > 0f) hPx / lh else 0f
            val span = RichImageSpan(
                this, bmp, file.absolutePath, w,
                if (inline) Doc.FloatMode.INLINE else Doc.FloatMode.LEFT,
                lines
            )
            etContent.text.setSpan(span, imgPos, imgPos + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            val afterImg = imgPos + 1
            etContent.setSelection(afterImg)
            scheduleFloatRefresh(true)
            etContent.invalidate()
        } catch (e: Exception) {
            Logs.e("EditActivity", e, "插图失败")
            Toast.makeText(this, "图片插入失败", Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * 图是不是「从行首开始」的独立图（前面是换行或正文开头）。
     *
     * ⚠️ 这个判定**必须**同时被两处使用：
     *   ① 旁排层（`ensureFloatImages`：行首图交给"图旁排文"）
     *   ② 图片对话框里的「行内 / 独立一行」开关
     * 一旦两处各写一套，就会出现"点了没反应"——因为旁排层的结论没变。
     *
     * 注意：**不要求图片后面是换行**。独立图后面紧跟正文，正是"文字排在图右侧"的形态；
     * 旧判定要求前后都是换行，导致刚插完图后的第一行永远掉到图片下方（用户报的"从图片中间开始"）。
     */
    private fun imageStartsParagraph(t: CharSequence, p: Int): Boolean {
        if (p < 0 || p >= t.length) return false
        return p == 0 || t[p - 1] == '\n'
    }

    // ===== 图旁排文：图片在左、文字成列（回车继续在列内，空行结束分栏） =====
    private var floatPosted = false
    private var floatForceFull = false

    private fun scheduleFloatRefresh(forceFull: Boolean = false) {
        if (forceFull) floatForceFull = true
        if (floatPosted) return
        floatPosted = true
        etContent.post {
            floatPosted = false
            ensureFloatImages()
            // 等这一轮 span 变更完成布局后，再按真实行高收口
            etContent.post {
                applyFloatPads()
                etContent.invalidate()
            }
        }
    }

    private fun ensureFloatImages() {
        val t = etContent.text ?: return
        if (t.isEmpty()) return
        val imgs = t.getSpans(0, t.length, RichImageSpan::class.java)
        if (imgs.isEmpty()) return
        val forceFull = floatForceFull
        floatForceFull = false
        val want = HashMap<RichImageSpan, Int>()
        for (s in imgs) {
            val p = t.getSpanStart(s)
            if (p < 0 || t.getSpanEnd(s) <= p) continue

            // 行内图（"这是一股 [图] 暗潮汹涌的局势。"）：图前面不是换行
            // → 它就是"一个超大的字"，**不参与旁排**。
            val startsParagraph = imageStartsParagraph(t, p)
            // 只要图和句首对齐，就允许旁排：
            //  · LEFT = 正常「插图」；
            //  · INLINE 但位于段首（用户长按插成了“行内”，或旧数据 \n图\n）——
            //    它在段首时不可能真的是“句子中间的超大字符”，浮动才是对的。
            // 句中的 INLINE 仍保持行内，不会被拆成两列。
            val canFloat = s.mode == Doc.FloatMode.LEFT || s.mode == Doc.FloatMode.RIGHT ||
                s.mode == Doc.FloatMode.INLINE
            // 图片哪怕比一行字略矮，也应该参与旁排：它至少能和第一行文字并排，
            // 后续文字再从图片下沿回到整行。旧实现要求 ≥0.75 行，把「缩到最小」
            // 的竖图直接踢回行内模式 —— 那正是文字第一行落在图片中间的根因。
            val tallEnough =
                s.widthPx.toFloat() * s.bmp.height / s.bmp.width >= etContent.lineHeight * 0.30f
            // 编辑器支持左浮/右浮；居中仍交给版式层
            val editorCanFloat = s.mode != Doc.FloatMode.CENTER
            if (!startsParagraph || !canFloat || !tallEnough || !editorCanFloat) {
                want[s] = -1
                continue
            }

            var end = paragraphEnd(t, p)
            // 别把后面另一张图也圈进来
            for (other in imgs) {
                if (other === s) continue
                val op = t.getSpanStart(other)
                if (op > p && op < end) end = op
            }
            val seg = t.subSequence(p + 1, end)
            val hasText = seg.any { it != '\n' && it != '\r' }
            var qWant = if (hasText) end else -1
            // 如果用户是在「图片下方那段（已经恢复整行宽度的文字）」里继续写，
            // 不要把新文字又吸回窄列 —— 保持上一轮已经收好的边界。
            val oldFloat = t.getSpans(p, p + 1, FloatImageSpan::class.java).firstOrNull()
            if (oldFloat != null && qWant > p && editCount > 0 && !forceFull) {
                val qOld = t.getSpanEnd(oldFloat)
                // 只有在旁排边界之后继续写（图片下方已恢复整行的文字）才锁住旧边界；
                // editStart == qOld 是在窄列最后一行的行尾接着打字，必须允许旁排区域继续延伸。
                if (qOld in (p + 1) until qWant && editStart > qOld) qWant = qOld
            }
            want[s] = qWant
        }
        // 清理不再需要的旁排
        for (f in t.getSpans(0, t.length, FloatImageSpan::class.java)) {
            val ok = imgs.any { s -> t.getSpanStart(s) == f.anchor && (want[s] ?: -1) >= 0 }
            if (!ok) t.removeSpan(f)
        }
        // 更新 / 添加。end 先放到整段末尾，具体“装得下几行”由 applyFloatPads 收口。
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
                val side = if (s.mode == Doc.FloatMode.RIGHT) Doc.FloatMode.RIGHT else Doc.FloatMode.LEFT
                val gap = dp(10f)
                val rightScale = if (side == Doc.FloatMode.RIGHT) floatRightScale(s.widthPx, gap) else 1f
                if (old == null) {
                    val f = FloatImageSpan(p, s.bmp, s.path, s.widthPx, gap, side, rightScale)
                    t.setSpan(f, p, q, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                } else {
                    val changed = old.anchor != p || old.widthPx != s.widthPx ||
                        old.side != side || kotlin.math.abs(old.rightScale - rightScale) > 0.002f
                    old.anchor = p
                    old.widthPx = s.widthPx
                    old.side = side
                    old.rightScale = rightScale
                    if (changed || t.getSpanStart(old) != p || t.getSpanEnd(old) != q) {
                        t.setSpan(old, p, q, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                }
            }
        }
    }

    /**
     * 右浮用：正文可用宽度 W、图片宽+留给文字的列宽。
     * 通过把文字测量宽度放大 W/col 倍，让行在右侧提前换行；绘制仍按原字宽。
     */
    private fun floatRightScale(widthPx: Int, gapPx: Int): Float {
        val contentW = (etContent.layout?.width
            ?: (etContent.width - etContent.compoundPaddingLeft - etContent.compoundPaddingRight))
            .toFloat()
        if (contentW <= 1f) return 1f
        val col = (contentW - widthPx - gapPx).coerceAtLeast(dp(12f).toFloat())
        return (contentW / col).coerceIn(1f, 40f)
    }

    /** 图片所在段落的末尾：空行（\n\n）或全文末尾；图片后可先留空行再开始正文 */
    private fun paragraphEnd(t: CharSequence, p: Int): Int {
        var from = p + 1
        while (from < t.length && (t[from] == '\n' || t[from] == '\r')) from++
        val idx = t.indexOf("\n\n", from)
        return if (idx >= 0) idx else t.length
    }

    /** 跳过图片后的换行，找到第一行真正正文的起点 */
    private fun firstTextOffset(t: CharSequence, from: Int, to: Int): Int {
        var i = from.coerceAtLeast(0)
        while (i < to && i < t.length && (t[i] == '\n' || t[i] == '\r')) i++
        return i
    }

    /** 某一行已经吃掉的 FloatPad 高度（用来还原“自然行高”） */
    private fun padExtraOnLine(t: CharSequence, lay: Layout, line: Int): Int {
        val a = lay.getLineStart(line).coerceIn(0, t.length)
        val b = lay.getLineEnd(line).coerceIn(a, t.length)
        if (b <= a) return 0
        val sp = t as? Spanned ?: return 0
        return sp.getSpans(a, b, FloatPadSpan::class.java).sumOf { it.extra }
    }

    private fun naturalLineBottom(t: CharSequence, lay: Layout, line: Int): Int =
        lay.getLineBottom(line) - padExtraOnLine(t, lay, line)

    /**
     * 图旁排文的“收口”：
     *   · 只保留**装得进图片高度**的那些行（最后一行之后恢复整行宽度）；
     *   · 在最后一行补足到图片下沿，保证后续正文不会压到图片上。
     *
     * 关键顺序：先把整段都按旁排量一遍，找到最后一条 bottom ≤ 图片 bottom 的行，
     * 再把 span 的 end 收到那条行的行尾。因为前面的行不受 end 影响，所以不会来回抖。
     */
    private fun applyFloatPads() {
        val t = etContent.text ?: return
        val lay = etContent.layout ?: return
        if (lay.lineCount <= 0) return
        // 先把旧的补高全部摘掉：否则上一轮的 pad 还挂在旧的“最后一行”上，
        // 会多出一段空白，甚至把这一轮的行高算歪。摘完等一帧重排再算。
        val oldPads = t.getSpans(0, t.length, FloatPadSpan::class.java)
        if (oldPads.isNotEmpty()) {
            oldPads.forEach { t.removeSpan(it) }
            etContent.post { applyFloatPads() }
            return
        }
        for (f in t.getSpans(0, t.length, FloatImageSpan::class.java).toList()) {
            val p = t.getSpanStart(f)
            val q = t.getSpanEnd(f)
            if (p < 0 || q <= p + 1) continue
            val textStart = firstTextOffset(t, p + 1, q)
            if (textStart >= q) continue

            val firstLine = lay.getLineForOffset(textStart)
            // 图片顶端锚在图片占位符自己所在的那一行（段落首行），不再强行对齐第一行正文：
            // 图片后先按空行再写字 → 文字就能从图片中部/任意高度开始。
            val anchorLine = lay.getLineForOffset(p.coerceIn(0, (t.length - 1).coerceAtLeast(0)))
            val imgTop = lay.getLineTop(anchorLine)
            val imgH = f.targetHeight()
            val imgBottom = imgTop + imgH
            if (lay.getLineTop(firstLine) >= imgBottom - 1) {
                // 文字已经从图片下沿之外开始：不要再把文字缩成窄列，图片按普通独立图即可
                val img = t.getSpans(p, p + 1, RichImageSpan::class.java).firstOrNull()
                img?.collapsed = false
                t.removeSpan(f)
                continue
            }

            // 第一行比图片高（字被放大）：仍然保持旁排！
            // 此时图片顶端锚在锚点行顶部，第一行文字可能从图片中部或更下方开始；
            // 下一行到图片下沿之外才回到整行宽度。
            val qLine = lay.getLineForOffset((q - 1).coerceIn(0, (t.length - 1).coerceAtLeast(0)))
            val lastFit = FloatFit.lastFitLine(
                firstLine, qLine + 1, imgTop.toFloat(), imgH.toFloat()
            ) { ln -> naturalLineBottom(t, lay, ln).toFloat() }

            var qNew = lay.getLineEnd(lastFit).coerceAtMost(q)
            while (qNew > p + 1 && (t[qNew - 1] == '\n' || t[qNew - 1] == '\r')) qNew--

            if (qNew <= p + 1) {
                // 连一行都放不下：这张图不适合旁排 → 恢复成普通独立图
                val img = t.getSpans(p, p + 1, RichImageSpan::class.java).firstOrNull()
                img?.collapsed = false
                t.removeSpan(f)
                continue
            }

            if (t.getSpanStart(f) != p || t.getSpanEnd(f) != qNew) {
                t.setSpan(f, p, qNew, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }

            val natural = naturalLineBottom(t, lay, lastFit)
            val target = (imgBottom - natural).coerceAtLeast(0)
            val padFrom = (qNew - 1).coerceIn(p, t.length - 1)
            val pad = t.getSpans(padFrom, qNew, FloatPadSpan::class.java).firstOrNull()
            val cur = pad?.extra ?: 0
            if (target > 2) {
                if (pad == null) {
                    t.setSpan(
                        FloatPadSpan(target, padFrom), padFrom, qNew,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                    )
                } else if (Math.abs(target - cur) > 2 || pad.targetPos != padFrom) {
                    pad.extra = target
                    pad.targetPos = padFrom
                    t.setSpan(pad, padFrom, qNew, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            } else if (pad != null) {
                t.removeSpan(pad)
            }
        }
    }

    /**
     * 把一张图在「行内」和「独立一行（图旁排文）」之间切换。
     *
     * 只改**文本形状**（图前加/删一个换行），图片本身、宽度、排布方式都不动。
     * 独立图**不在图后加换行**：光标就停在图右侧，第一行文字与图片顶端对齐。
     */
    private fun setImageInline(span: RichImageSpan, inline: Boolean) {
        val t = etContent.text
        var p = t.getSpanStart(span)
        if (p < 0) return
        etContent.runWithoutFx {
            if (inline) {
                span.mode = Doc.FloatMode.INLINE
                if (p > 0 && t[p - 1] == '\n') t.delete(p - 1, p)
                p = t.getSpanStart(span)
                if (p >= 0 && p + 1 < t.length && t[p + 1] == '\n') t.delete(p + 1, p + 2)
            } else {
                // 独立图：只需要保证「图从行首开始」；图后的文字留在同一行，才会排到右侧
                span.mode = Doc.FloatMode.LEFT
                if (p > 0 && t[p - 1] != '\n') t.insert(p, "\n")
            }
        }
        p = t.getSpanStart(span)
        etContent.setSelection((if (p < 0) t.length else p + 1).coerceIn(0, t.length))
        scheduleFloatRefresh(true)
        etContent.invalidate()
    }

    private fun showImageSizeDialog(span: RichImageSpan) {
        val maxW = imgMaxW()
        val minW = imgMinW(maxW, span.bmp)
        val range = (maxW - minW).coerceAtLeast(1)
        val slider = android.widget.SeekBar(this)
        slider.max = 100
        slider.progress = (((span.widthPx - minW).toFloat() / range) * 100).toInt().coerceIn(0, 100)
        val wrap = LinearLayout(this).apply {
            // ★ 原实现漏了 orientation：LinearLayout 默认横向，
            //   于是滑块、排布、行内切换、底部按钮全被排成一行挤到右侧；
            //   对话框里只剩一根滑块，下面一大片空白。这里必须竖排。
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20f), dp(22f), dp(20f), dp(4f))
        }
        val widthLabel = TextView(this).apply {
            text = "宽度"
            textSize = 12f
            setTextColor(Themes.color(this@EditActivity, R.attr.cSub))
            setPadding(0, 0, 0, dp(2f))
        }
        wrap.addView(
            widthLabel,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )
        wrap.addView(
            slider,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(42f)
            )
        )
        Ratchet.attach(slider, 5, {
            span.widthPx = minW + (range * slider.progress / 100f).toInt()
            val t = etContent.text
            val st = t.getSpanStart(span)
            if (st >= 0) {
                t.setSpan(span, st, st + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            etContent.invalidate()
            scheduleFloatRefresh(true)
        }) {
            // 拖完才落库（拖动中每一像素都写库太浪费）。
            autoSave()
        }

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
            setPadding(0, dp(12f), 0, 0)
        }
        val chips = ArrayList<TextView>()
        for ((value, label) in modes) {
            val tv = TextView(this).apply {
                text = label
                textSize = 13f
                gravity = android.view.Gravity.CENTER
                setPadding(dp(14f), dp(8f), dp(14f), dp(8f))
                setTextColor(Themes.color(this@EditActivity, R.attr.cInk))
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
        val isInlineNow = !imageStartsParagraph(t0, p0)
        val shapeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(10f), 0, 0)
        }
        val shapeChip = TextView(this).apply {
            text = if (isInlineNow) "改成「独立一行」" else "改成「行内」"
            textSize = 13f
            gravity = android.view.Gravity.CENTER
            setPadding(dp(14f), dp(8f), dp(14f), dp(8f))
            setTextColor(Themes.color(this@EditActivity, R.attr.cInk))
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
            setPadding(0, dp(10f), 0, 0)
        }
        val delBtn = TextView(this).apply {
            text = "删除图片"
            textSize = 14f
            setTextColor(Themes.color(this@EditActivity, R.attr.cRed))
            setPadding(dp(10f), dp(10f), dp(10f), dp(10f))
            isClickable = true
        }
        val viewBtn = TextView(this).apply {
            text = "查看全图"
            textSize = 14f
            setTextColor(Themes.color(this@EditActivity, R.attr.cAccent))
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
        // 有些 ROM 的 AlertDialog 默认把内容区撑到接近全屏；显式收成 WRAP_CONTENT，
        // 否则会出现“标题—滑块—按钮”之间一大片空白。
        try {
            val w = (resources.displayMetrics.widthPixels - dp(48f)).coerceAtLeast(dp(240f))
            dlg.window?.setLayout(w, android.view.WindowManager.LayoutParams.WRAP_CONTENT)
        } catch (t: Throwable) {
        }

        // 排布方式的点击（放在 dlg 创建之后，避免前向引用）
        chips.forEachIndexed { i, tv ->
            tv.setOnClickListener {
                val mode = modes[i].first
                val tt = etContent.text
                if ((mode == Doc.FloatMode.LEFT || mode == Doc.FloatMode.RIGHT) && tt != null) {
                    // 独立图/AI 旧数据可能不在段首：选左浮/右浮时保证图片从行首开始，否则无法旁排
                    val pp = tt.getSpanStart(span)
                    if (pp > 0 && tt[pp - 1] != '\n') {
                        commit()
                        etContent.runWithoutFx { tt.insert(pp, "\n") }
                    }
                }
                span.mode = mode
                commit()
                autoSave()          // ★ 必须落库：改 span 不会触发 TextWatcher
                scheduleFloatRefresh(true)
                etContent.invalidate()
                val hint = if (mode == Doc.FloatMode.CENTER) "（居中由版式预览消费）" else "（编辑器已生效）"
                Toast.makeText(
                    this,
                    "排布：" + modes[i].second + hint,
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
        viewBtn.setOnClickListener { showImageViewer(span) }
    }

    /** 全屏看大图：双指缩放 + 拖动；轻点关闭；右上角可进入「调整大小」 */
    private fun showImageViewer(span: RichImageSpan) {
        val bmp = span.bmp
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
            text = "双指缩放 · 轻点关闭 · 右上角可调整大小"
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

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
        }
        val adjust = TextView(this).apply {
            text = "调整大小"
            textSize = 13f
            setTextColor(0xFFFFFFFF.toInt())
            setPadding(dp(14f), dp(9f), dp(14f), dp(9f))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(0x66000000)
                cornerRadius = dp(18f).toFloat()
            }
            isClickable = true
            setOnClickListener {
                dlg.dismiss()
                showImageSizeDialog(span)
            }
        }
        topBar.addView(adjust)
        val tlp = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            android.view.Gravity.TOP or android.view.Gravity.END
        )
        tlp.topMargin = dp(24f)
        tlp.marginEnd = dp(14f)
        root.addView(topBar, tlp)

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
                setTextColor(Themes.color(this@EditActivity, R.attr.cInk))
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, dp(30f).toFloat())
                setTypeface(tfTitle)
                maxLines = 3
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
            val bodyTv = TextView(this).apply {
                // UnderlineGapSpan 由编辑框自己画（TextView 不认），分享长图时换成系统下划线
                val shareBody = android.text.SpannableStringBuilder(etContent.text)
                shareBody.getSpans(0, shareBody.length, UnderlineGapSpan::class.java).forEach { s ->
                    val a = shareBody.getSpanStart(s)
                    val b = shareBody.getSpanEnd(s)
                    shareBody.removeSpan(s)
                    if (a >= 0 && b > a) {
                        shareBody.setSpan(
                            UnderlineSpan(), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                        )
                    }
                }
                shareBody.getSpans(0, shareBody.length, StrikeStyleSpan::class.java).forEach { s ->
                    val a = shareBody.getSpanStart(s)
                    val b = shareBody.getSpanEnd(s)
                    shareBody.removeSpan(s)
                    if (a >= 0 && b > a) {
                        shareBody.setSpan(
                            StrikethroughSpan(), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                        )
                    }
                }
                setText(shareBody, TextView.BufferType.SPANNABLE)
                setTextColor(Themes.color(this@EditActivity, R.attr.cInk))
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
                color = Themes.color(this@EditActivity, R.attr.cSub)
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
        flushPendingHoleDelete()
        val s = undoStack.pollLast() ?: return
        redoStack.addLast(snapshot())
        applySnap(s)
    }

    private fun redo() {
        flushPendingHoleDelete()
        val s = redoStack.pollLast() ?: return
        undoStack.addLast(snapshot())
        applySnap(s)
    }

    private fun applySnap(s: Snap) {
        suppress = true
        etTitle.setText(s.title)
        etContent.setTextProgrammatic(s.content)
        etContent.setSelection(etContent.text.length)
        suppress = false
        rebuildFolds()          // undo/redo 会整体换文本，登记表要跟着重建
        applyParagraphGaps()
        scheduleMathRenders()
        scheduleFloatRefresh(true)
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
        // 上一次吞噬还在等待回流：先把它落库，避免新动画和旧区间打架
        flushPendingHoleDelete()
        etContent.stopHoleScrollTrack()
        holeEatToken++
        val h0 = etContent.hole

        // ★ 召唤 / 收回 —— 是个开关。**这一步在"选范围"之前**：收的时候不需要选区。
        if (preview && holeSummoned) {
            if (holePreview.visibility == View.VISIBLE) {
                holePreview.hideHole()
                h0.resetAll()
                h0.alwaysVisible = false
                holeSummoned = false
                etContent.invalidate()
                Toast.makeText(this, "已收回黑洞", Toast.LENGTH_SHORT).show()
                return
            }
            // 上一次预览没有真正显示出来（状态残留）→ 这次当“打开”处理，别再吞掉点击
            holeSummoned = false
        }

        val t = etContent.text
        val lay = etContent.layout ?: return
        val padX0 = etContent.totalPaddingLeft.toFloat()
        val padY0 = etContent.totalPaddingTop.toFloat()
        val host0 = if (etContent.height > 0) etContent.height else resources.displayMetrics.heightPixels
        val small0 = maxOf(host0 * 0.050f, dp(18f).toFloat())

        // ★ 预览改成「光标处召唤」：不必先选中文字；有选区时也放在当前光标处。
        if (preview) {
            h0.alwaysVisible = false
            h0.resetAll()
            val pos = etContent.selectionStart.coerceIn(0, (t.length - 1).coerceAtLeast(0))
            val line = lay.getLineForOffset(pos)
            // ★ 先取内容坐标，再减滚动、最后夹到屏幕范围。
            //   原顺序是先按“视口高度”夹内容坐标再减 scroll —— 选区靠下时会被夹到
            //   视口底部，减掉 scroll 后跑到屏幕上方，预览洞就“消失”了。
            val px = lay.getPrimaryHorizontal(pos) + padX0
            val py = (lay.getLineTop(line) + lay.getLineBottom(line)) / 2f + padY0
            val loc = IntArray(2)
            etContent.getLocationOnScreen(loc)
            val left = (loc[0] + dp(34f)).toFloat()
            val right = (loc[0] + (etContent.width - dp(34f)).coerceAtLeast(dp(34f))).toFloat()
            val top = (loc[1] + dp(34f)).toFloat()
            val bottom = (loc[1] + (etContent.height - dp(34f)).coerceAtLeast(dp(34f))).toFloat()
            val sx = (loc[0] + px - etContent.scrollX).coerceIn(left, right)
            val sy = (loc[1] + py - etContent.scrollY).coerceIn(top, bottom)
            holePreview.showAt(sx, sy, small0, etContent)
            holeSummoned = true
            etContent.invalidate()
            Toast.makeText(this, "黑洞预览 · 再点收回", Toast.LENGTH_SHORT).show()
            return
        }

        val range = selRange()
        val a = range.first
        val b = range.second
        if (b <= a) {
            Toast.makeText(this, "先选中要吞的内容", Toast.LENGTH_SHORT).show()
            return
        }

        // ★ 先收键盘：否则 etContent.height 是键盘压缩后的高度，maxScroll 会算大；
        //   等键盘收起、编辑器变高，scrollY 就越界，洞看起来跑到页面顶端。
        etContent.clearFocus()
        try {
            val imm = getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
            imm.hideSoftInputFromWindow(etContent.windowToken, 0)
        } catch (t2: Throwable) {
        }
        val token = ++holeEatToken
        Toast.makeText(this, "正在吞噬…", Toast.LENGTH_SHORT).show()
        // 等键盘收起 + adjustResize 稳定后再定位；260ms 是一次键盘动画的量级
        etContent.postDelayed({ startHoleEat(a, b, token) }, 260L)
    }

    /** 键盘收起、布局稳定后，按当前 height/scroll 定位并开始吞噬 */
    private data class PreviewHole(val x: Float, val y: Float, val radius: Float)

    /** 预览洞在正文 View 里的坐标；没有预览就返回 null。 */
    private fun previewHoleInContent(): PreviewHole? {
        if (!holeSummoned || holePreview.visibility != View.VISIBLE) return null
        val pl = IntArray(2)
        holePreview.getLocationOnScreen(pl)
        val el = IntArray(2)
        etContent.getLocationOnScreen(el)
        return PreviewHole(
            pl[0] + holePreview.hole.visualCx() - el[0],
            pl[1] + holePreview.hole.visualCy() - el[1],
            holePreview.hole.radius
        )
    }

    private fun startHoleEat(a0: Int, b0: Int, token: Int) {
        if (token != holeEatToken || isFinishing) return
        val t = etContent.text ?: return
        val a = a0.coerceIn(0, t.length)
        val b = b0.coerceIn(a, t.length)
        if (b <= a) return
        // ★ 如果是从预览进入吞噬，保留预览洞的位置和大小，不再把它搬到选区中心。
        val previewAnchor = previewHoleInContent()
        val lay = etContent.layout ?: return
        etContent.isCursorVisible = false
        val l1 = lay.getLineForOffset(a)
        val l2 = lay.getLineForOffset((b - 1).coerceIn(0, t.length - 1))
        val padX = etContent.totalPaddingLeft.toFloat()
        val padY = etContent.totalPaddingTop.toFloat()
        val lineTopPx = (lay.getLineTop(l1) + padY).toFloat()
        val lineBottomPx = (lay.getLineBottom(l2) + padY).toFloat()
        // 选区在正文里的中心（内容坐标，不含滚动）
        val midY = (lay.getLineTop(l1) + lay.getLineBottom(l2)) / 2f + padY

        // ★ 把选区放进「安全观看带」，而不是只在完全不可见时才滚。
        //   键盘收起后高度会变，选区常常正好贴着底边；洞虽然放在选区中心，
        //   但一半在屏幕外，看起来就像“字瞬间没了、要滑一下才找到洞”。
        //   目标固定夹在 0..maxScroll，避免滚到内容底部之外的空白区。
        if (previewAnchor == null && etContent.height > 0) {
            val viewH = etContent.height.toFloat()
            val safeTop = viewH * 0.18f
            val safeBottom = viewH * 0.78f
            val midOnScreen = midY - etContent.scrollY
            if (midOnScreen < safeTop || midOnScreen > safeBottom) {
                val contentBottom = lay.height + padY + etContent.totalPaddingBottom
                val maxScroll = (contentBottom - etContent.height).toInt().coerceAtLeast(0)
                val target = (midY - viewH * 0.42f).toInt().coerceIn(0, maxScroll)
                etContent.scrollTo(etContent.scrollX, target)
            }
        }

        // 洞：放在这段文字的右侧、垂直居中 —— 字往右飞进去
        val h = etContent.hole
        val style = Settings.bhStyle()
        if (h.style != style) {
            h.style = style
            h.setSkin(loadHoleSkin(this, style), 3.4f)
        }
        h.ringSpin = style == "cosmic"
        h.cVoid = Settings.bhColor(Palette.Slot.VOID)
        h.cRing = Settings.bhColor(Palette.Slot.RING)
        h.cIn = Settings.bhColor(Palette.Slot.DISK_IN)
        h.cOut = Settings.bhColor(Palette.Slot.DISK_OUT)
        h.cGlow = Settings.bhColor(Palette.Slot.GLOW)
        h.glyphColor = etContent.currentTextColor
        val hostH = if (etContent.height > 0) etContent.height else resources.displayMetrics.heightPixels
        val smallR = maxOf(hostH * 0.030f, dp(14f).toFloat())
        h.setRadius(smallR)
        // 最大黑洞面积比旧版大 25%（面积 ×1.25 ⇒ 半径 ×√1.25≈1.118）
        h.radiusMax = maxOf(hostH * 0.105f, smallR * 2f) * 1.118f
        h.diskOuter = 2.4f

        // ★ 洞放在**选区包围盒的中心**，不是 selectionStart 那个光标点。
        //   多行选区取正文横向中线；单行取起止字符的中点。
        val midX = if (l1 == l2) {
            val x1 = lay.getPrimaryHorizontal(a)
            val x2 = lay.getPrimaryHorizontal(b.coerceAtMost(t.length))
            (x1 + x2) / 2f + padX
        } else {
            (padX + (etContent.width - etContent.totalPaddingRight)) / 2f
        }

        // 真正吞噬：先收起预览层，再用编辑器内那颗会吃字的洞
        holePreview.hideHole()
        // ★ 先算“可视坐标”再夹一次；不要在减 scroll 之前先夹，否则会在顶端/底端跳错
        val vx = (midX - etContent.scrollX)
            .coerceIn(dp(30f).toFloat(), (etContent.width - dp(30f)).coerceAtLeast(dp(30f)).toFloat())
        val vy = (midY - etContent.scrollY)
            .coerceIn(dp(30f).toFloat(), (etContent.height - dp(30f)).coerceAtLeast(dp(30f)).toFloat())
        Logs.i(
            "HoleEat",
            "a=" + a + " b=" + b + " h=" + etContent.height +
                " scrollY=" + etContent.scrollY + " layoutH=" + lay.height +
                " lineTop=" + lineTopPx.toInt() + " vy=" + vy.toInt()
        )
        h.moveTo(vx, vy)
        h.clampInto(etContent.width, etContent.height, dp(6f).toFloat())
        h.alwaysVisible = true
        h.hideAfterSuck = true
        holeSummoned = false
        h.suck(
            t.subSequence(a, b).toString(), lay, a, b,
            etContent.textSize, etContent.typeface,
            padX - etContent.scrollX, padY - etContent.scrollY
        )
        // 动画期间正文若因键盘/布局变化滚动，洞和飞行的字跟着一起滚
        etContent.startHoleScrollTrack()

        // ★ 延迟删除：先给选区套一层透明字色，字号/布局都还在，后面的行不会立刻上移；
        //   等洞把字吃完再 delete()，这时才回流。
        commit()
        val span = HoleHideSpan()
        try {
            t.setSpan(span, a, b, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        } catch (e: Exception) {
            Logs.e("EditActivity", e, "黑洞透明标记失败")
        }
        pendingHoleSpan = span
        pendingHoleA = a
        pendingHoleB = b
        val delay = h.lastSuckMs.coerceAtLeast(1200L) + 120L
        val job = Runnable { finishPendingHoleDelete() }
        pendingHoleDelete = job
        etContent.postDelayed(job, delay)
        etContent.invalidate()

        // 键盘收起/布局稳定有时比 260ms 更晚；等这一帧结束再看一眼，
        // 如果选区又被挤到屏幕外，就再滚回安全观看带（洞和字会随滚动一起挪）。
        etContent.post {
            if (pendingHoleDelete == null || etContent.height <= 0) return@post
            val viewH = etContent.height.toFloat()
            val yNow = midY - etContent.scrollY
            if (yNow < viewH * 0.12f || yNow > viewH * 0.88f) {
                val contentBottom = lay.height + padY + etContent.totalPaddingBottom
                val maxScroll = (contentBottom - etContent.height).toInt().coerceAtLeast(0)
                val target = (midY - viewH * 0.42f).toInt().coerceIn(0, maxScroll)
                etContent.scrollTo(etContent.scrollX, target)
            }
        }
    }

    /** 动画结束（或页面要离开）时真正删除；透明标记先摘掉 */
    private fun finishPendingHoleDelete() {
        val job = pendingHoleDelete ?: return
        pendingHoleDelete = null
        etContent.stopHoleScrollTrack()
        try {
            etContent.removeCallbacks(job)
        } catch (t: Throwable) {
        }
        val t = etContent.text ?: return
        val span = pendingHoleSpan
        pendingHoleSpan = null
        if (span != null) {
            try {
                t.removeSpan(span)
            } catch (t2: Throwable) {
            }
        }
        val a = pendingHoleA.coerceIn(0, t.length)
        val b = pendingHoleB.coerceIn(a, t.length)
        pendingHoleA = -1
        pendingHoleB = -1
        etContent.isCursorVisible = true
        if (b > a) {
            suppress = true
            try {
                t.delete(a, b)
            } catch (e: Exception) {
                Logs.e("EditActivity", e, "黑洞延迟删除失败")
            } finally {
                suppress = false
            }
        }
        rebuildFolds()
        autoSave()
        etContent.invalidate()
        // 动画结束：洞收起，避免隐形洞继续占着触摸/光标
        etContent.hole.alwaysVisible = false
        etContent.hole.hideAfterSuck = false
        Toast.makeText(this, "已吞噬", Toast.LENGTH_SHORT).show()
    }

    /** 离开页面/开始新的吞噬前，先把待删的文本落库，绝不让透明字留在正文里 */
    private fun flushPendingHoleDelete() {
        holeEatToken++
        etContent.stopHoleScrollTrack()
        val job = pendingHoleDelete ?: return
        try {
            etContent.removeCallbacks(job)
        } catch (t: Throwable) {
        }
        finishPendingHoleDelete()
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
            "已折叠 " + span.lines() + " 行（首行保留）· 点气泡展开，长按改标题",
            Toast.LENGTH_SHORT
        ).show()
        if (Settings.foldAskTitle()) showFoldTitleDialog(span, isNew = true)
    }

    /** 修改折叠气泡里的标题（留空则自动显示被折叠内容的第一行） */
    private fun showFoldTitleDialog(span: FoldSpan, isNew: Boolean = false) {
        val input = EditText(this).apply {
            setText(span.title)
            hint = "折叠标题（留空则显示内容首行）"
            isSingleLine = true
            textSize = 15f
            setPadding(dp(10f), dp(9f), dp(10f), dp(9f))
            setTextColor(Themes.color(this@EditActivity, R.attr.cInk))
            setHintTextColor(Themes.color(this@EditActivity, R.attr.cSub))
            background = ContextCompat.getDrawable(this@EditActivity, R.drawable.bg_btn_line)
            setSelection(text.length)
        }
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18f), dp(10f), dp(18f), dp(2f))
            addView(input, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ))
            addView(TextView(this@EditActivity).apply {
                text = "气泡内显示这段标题；不填则显示被折叠内容的第一行"
                textSize = 11f
                setTextColor(Themes.color(this@EditActivity, R.attr.cSub))
                setPadding(0, dp(6f), 0, 0)
            })
        }
        val builder = AlertDialog.Builder(this)
            .setTitle(if (isNew) "给折叠加个标题" else "修改折叠标题")
            .setView(wrap)
            .setPositiveButton("保存") { _, _ ->
                span.title = input.text.toString().replace('\n', ' ').trim()
                etContent.requestLayout()
                etContent.invalidate()
                autoSave()
            }
            .setNegativeButton("取消", null)
        if (!isNew) {
            builder.setNeutralButton("展开内容") { _, _ -> expandFold(span) }
        }
        val dlg = builder.create()
        dlg.setOnShowListener {
            input.requestFocus()
            dlg.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
        }
        dlg.show()
        // 卡片外不要压得太暗（默认约 0.6 → 0.15）
        dlg.window?.setDimAmount(0.15f)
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
        scheduleMathRenders()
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

    // 最近一次文本改动（用来做「回车继承字号」「删除引用标记」这类局部判断）
    private var editStart = -1
    private var editBefore = 0
    private var editCount = 0
    private var deletedStart = -1
    private var deletedCount = 0
    /** 这次删除碰到的引用样式（在文字变化前抓住对象，变化后再摘掉） */
    private val quotesToDrop = ArrayList<Any>()

    private val watcher = object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {
            if (s !== etContent.text) return
            deletedStart = start
            deletedCount = (count - after).coerceAtLeast(0)
            quotesToDrop.clear()
            if (deletedCount > 0 && s is Spanned) {
                val delB = start + deletedCount
                for (q in s.getSpans(0, s.length, QuoteBarSpan::class.java)) {
                    val st = s.getSpanStart(q)
                    val en = s.getSpanEnd(q)
                    if (st < 0 || en <= st) continue
                    // 段首退格 / 删到段尾 / 把整段选中删掉 → 取消引用
                    if ((delB >= st && start <= st) || (start <= en && delB >= en)) {
                        quotesToDrop.add(q)
                        s.getSpans(st, en, QuoteTextSpan::class.java)
                            .forEach { quotesToDrop.add(it) }
                        s.getSpans(st, en, ForegroundColorSpan::class.java)
                            .filter { it.foregroundColor == RichText.QUOTE_TEXT }
                            .forEach { quotesToDrop.add(it) }
                    }
                }
            }
        }

        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
            if (s !== etContent.text) return
            editStart = start
            editBefore = before
            editCount = count
        }

        override fun afterTextChanged(s: Editable?) {
            // 真正改了字 → 之前给格式栏抢存的选区已经失效
            if (editCount > 0) clearToolbarSelection()
            // 吞噬动画还在等回流时用户又改了字：先把待删区间落库，避免索引错位
            if (pendingHoleDelete != null) {
                flushPendingHoleDelete()
                return
            }
            val isContent = s === etContent.text
            if (isContent) {
                // 先把“删除碰到引用边界”处理掉：guardFolds 可能再改文本，
                // 那会触发新的 beforeTextChanged 清空 quotesToDrop。
                if (!suppress) dropQuoteOnBoundaryDelete()
                if (!suppress) inheritTextColor()
                guardFolds()
                if (!suppress) inheritParagraphSize()
                if (!suppress) applyTypingSize()
                if (!suppress) inheritTypingStyles()
                // 输入法正在拼写（composing）时不要重挂段落间距 span：部分输入法会因此重启输入，
                // 导致正在拼的字/相邻格式闪一下甚至看起来“字体消失”；等提交后再统一排版。
                val composing = android.view.inputmethod.BaseInputConnection.getComposingSpanStart(s) >= 0
                if (!composing) applyParagraphGaps()
                scheduleFloatRefresh()
            }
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

    /**
     * 删除到引用的「边界」时，撤掉整段引用样式。
     *
     * 用户原话：引用标记不能只能靠再点一次按钮取消，应该**用退格能删掉**。
     * 引用本身是一个段落样式（不是字符），所以这里把「在段首退格 / 删到段尾」解释为
     * “把这条引用删掉”——符合直觉，也不会误删正文。
     */
    private fun dropQuoteOnBoundaryDelete() {
        if (quotesToDrop.isEmpty()) return
        val t = etContent.text ?: return
        for (span in quotesToDrop) {
            when (span) {
                is QuoteBarSpan, is QuoteTextSpan, is ForegroundColorSpan -> t.removeSpan(span)
            }
        }
        Logs.i("EditActivity", "引用标记被退格删除 → 已取消 " + quotesToDrop.count { it is QuoteBarSpan } + " 段引用")
        quotesToDrop.clear()
    }

    /**
     * 回车后新段落继承上一段字号。
     *
     * 为什么不能只靠 `RelativeSizeSpan` 的 INCLUSIVE 标志：旧数据/旧 span 是 EXCLUSIVE，
     * 换行符恰好落在 span 外时，新段落就回到默认字号。这里在换行真正插入后，
     * 给换行符补一条同字号 span（只补在 `\n` 上，不会影响已有文字）。
     */
    private fun inheritParagraphSize() {
        if (editStart < 0 || editCount <= 0) return
        val t = etContent.text ?: return
        val end = (editStart + editCount).coerceAtMost(t.length)
        if (end <= editStart) return
        val inserted = t.subSequence(editStart, end)
        val nl = inserted.indexOf('\n')
        if (nl < 0) return
        val nlPos = editStart + nl
        val prev = nlPos - 1
        if (prev < 0) return
        val size = sizeChangeAt(t, prev)
        if (size <= 0.99f || size >= 1.01f) {
            // 已经有同字号的 span 覆盖换行 → 把它的末尾改成 INCLUSIVE（继续输入沿用），
            // 绝不重复添加一条 —— 两条 RelativeSizeSpan 会相乘，字号会突然变大。
            val same = t.getSpans(nlPos, nlPos + 1, RelativeSizeSpan::class.java)
                .filter { kotlin.math.abs(it.sizeChange - size) < 0.001f }
            if (same.isEmpty()) {
                t.setSpan(
                    RelativeSizeSpan(size), nlPos, nlPos + 1,
                    Spanned.SPAN_EXCLUSIVE_INCLUSIVE
                )
            } else {
                val s = same.maxByOrNull { t.getSpanEnd(it) }!!
                val st = t.getSpanStart(s)
                val en = t.getSpanEnd(s).coerceAtLeast(nlPos + 1)
                t.setSpan(s, st, en, Spanned.SPAN_EXCLUSIVE_INCLUSIVE)
            }
            curSize = size
        } else {
            curSize = 1f
        }
    }

    /** 某个位置实际生效的字号倍数（多个 RelativeSizeSpan 相乘，和渲染一致） */
    private fun sizeChangeAt(t: CharSequence, pos: Int): Float {
        if (pos < 0 || pos >= t.length) return 1f
        val spans = (t as? Spanned)?.getSpans(pos, pos + 1, RelativeSizeSpan::class.java)
            ?: return 1f
        var k = 1f
        for (s in spans) k *= s.sizeChange
        return k
    }

    /** 段落间距：只挂在换行符上，不改变段内行距 */
    private fun applyParagraphGaps() {
        val t = etContent.text ?: return
        t.getSpans(0, t.length, ParagraphGapSpan::class.java).forEach { t.removeSpan(it) }
        val v = Settings.paraGap()
        // 以「当前正文一行的高度」为尺度：10 = 压掉约 0.50 行，100 = 多出约 0.50 行。
        // 旧实现固定 ±8dp 太轻，滑条从 10 到 100 几乎看不出区别。
        val unit = etContent.lineHeight.toFloat().coerceAtLeast(etContent.textSize * 1.4f)
        val extra = (((v - 50) / 50f) * unit * 0.50f).toInt()
        if (extra == 0) return
        for (i in 0 until t.length) {
            if (t[i] == '\n') {
                t.setSpan(ParagraphGapSpan(extra), i, i + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
    }

    /** 「段距」按钮：10~100，默认 50；只影响回车后的空行高度 */
    private fun showParaGapDialog() {
        val startValue = Settings.paraGap()
        val wrap = LinearLayout(this)
        wrap.orientation = LinearLayout.VERTICAL
        wrap.setPadding(dp(22f), dp(12f), dp(22f), 0)
        val label = TextView(this).apply {
            text = "段落间距：" + Settings.paraGap()
            textSize = 14f
            setTextColor(Themes.color(this@EditActivity, R.attr.cInk))
        }
        val slider = android.widget.SeekBar(this).apply {
            max = 90
            progress = Settings.paraGap() - 10
        }
        wrap.addView(label)
        wrap.addView(slider)
        val hint = TextView(this).apply {
            text = "只改回车/空行处，段内行距不变 · 默认 50"
            textSize = 11.5f
            setTextColor(Themes.color(this@EditActivity, R.attr.cSub))
            setPadding(0, dp(2f), 0, 0)
        }
        wrap.addView(hint)
        Ratchet.attach(slider, 5, {
            val v = (slider.progress + 10).coerceIn(10, 100)
            Settings.setParaGap(v)
            label.text = "段落间距：" + v
            applyParagraphGaps()
            scheduleFloatRefresh(true)
            etContent.invalidate()
        }) {
            autoSave()
        }
        val dlg = AlertDialog.Builder(this)
            .setTitle("回车空行的高度")
            .setView(wrap)
            .setPositiveButton("完成") { _, _ -> autoSave() }
            .setNeutralButton("恢复 50") { _, _ ->
                Settings.setParaGap(50)
                applyParagraphGaps()
                scheduleFloatRefresh(true)
                autoSave()
            }
            .setNegativeButton("取消") { _, _ ->
                Settings.setParaGap(startValue)
                applyParagraphGaps()
                scheduleFloatRefresh(true)
            }
            .create()
        dlg.setOnCancelListener {
            Settings.setParaGap(startValue)
            applyParagraphGaps()
            scheduleFloatRefresh(true)
        }
        dlg.show()
    }

    private fun autoSave() {
        try {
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
        } catch (t: Throwable) {
            // 保存失败不能把编辑页带崩；日志里留证据，用户仍可继续输入/手动备份
            Logs.e("EditActivity", t, "自动保存失败（正文仍在编辑框中）")
        }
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
        DynamicWall.stopAnimated(animatedWall)
        // 视频会话：按返回键离开时把同一个播放器交还给首页对应卡片（音乐/进度不断）；
        // 只是切后台/去选图时暂停，不交接。
        val pth = wallVideoPath
        if (pth != null) {
            val owner = "note:$noteId"
            if (isFinishing && VideoPlayback.handoff(
                    owner, "card:$noteId", pth, DynamicWall.sourceKey(File(pth))
                )
            ) {
                noteVideoToken = -1L
                handedOffToHome = true
            } else {
                VideoPlayback.setPlaying(owner, false)
            }
        }
        flushPendingHoleDelete()
        holeEatToken++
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
        handedOffToHome = false
        Diagnostics.attach(this)
        applyLook()
        if (::etContent.isInitialized) applyBodyStroke()
    }

    /**
     * 全局正文笔画粗细：0 = 字体原样；2~4% 会有明显的“重墨”感。
     * 这是画在 TextView 的基础 TextPaint 上，不写进笔记格式；
     * 局部的 B 仍然由 BoldSpan 在这之上再加粗。
     */
    private fun applyBodyStroke() {
        val ratio = Settings.bodyStroke() / 100f
        val p = etContent.paint
        if (ratio <= 0.0001f) {
            p.style = Paint.Style.FILL
            p.strokeWidth = 0f
        } else {
            p.style = Paint.Style.FILL_AND_STROKE
            p.strokeJoin = Paint.Join.ROUND
            p.strokeWidth = (etContent.textSize * ratio).coerceIn(0.2f, 12f)
        }
        etContent.invalidate()
    }

    override fun onDestroy() {
        DynamicWall.stopAnimated(animatedWall)
        animatedWall = null
        if (wallVideoPath != null && !handedOffToHome) {
            VideoPlayback.release("note:$noteId", noteVideoToken.takeIf { it >= 0 })
        }
        noteVideoToken = -1L
        if (::mathRenderer.isInitialized) mathRenderer.destroy()
        fmtDrawerAnimator?.cancel()
        fmtDrawerAnimator = null
        flushPendingHoleDelete()
        holeEatToken++
        try {
            if (::holePreview.isInitialized) holePreview.hideHole()
        } catch (t: Throwable) {
        }
        super.onDestroy()
    }

    override fun onBackPressed() {
        // 预览打开时，返回键先收回黑洞，而不是直接退出笔记
        if (::holePreview.isInitialized && holePreview.visibility == View.VISIBLE) {
            holeSuck(true)
            return
        }
        if (fmtDrawerOpen) {
            closeFmtDrawer()
            return
        }
        if (showingLook) toggleLook() else super.onBackPressed()
    }

    private fun applyLook() {
        val paper = Settings.paperColor("note")
        val scrimPct = Settings.noteScrim(noteId)
        val bgImage = findViewById<ImageView>(R.id.bgImage)
        val bgVideo = findViewById<android.view.TextureView>(R.id.bgVideo)
        val bgScrim = findViewById<View>(R.id.bgScrim)
        val bgBase = findViewById<View>(R.id.bgBase)
        val dyn = DynamicWall.kind(noteWall)
        val dynFile = DynamicWall.noteFile(filesDir, noteWall, noteId)
        val base: android.graphics.drawable.Drawable
        if (dyn.isNotEmpty() && dynFile.exists() && dynFile.length() > 0) {
            // 本笔记动态壁纸（GIF/动态图/视频）：用根布局里的图层铺满正文区
            base = Settings.presetDrawable(0, "note")
            window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(paper))
            window.statusBarColor = android.graphics.Color.TRANSPARENT
            Themes.applyTransparentNav(this)
            bgBase.visibility = View.GONE
            bgScrim.setBackgroundColor(paper)
            bgScrim.alpha = scrimPct / 100f
            bgScrim.visibility = View.VISIBLE
            if (dyn == "gif") {
                stopEditVideo(bgVideo, hide = true)
                val d = DynamicWall.decodeDrawable(dynFile)
                animatedWall = d as? android.graphics.drawable.AnimatedImageDrawable
                animatedWall?.let {
                    it.repeatCount = android.graphics.drawable.AnimatedImageDrawable.REPEAT_INFINITE
                    it.start()
                }
                bgImage.scaleType = ImageView.ScaleType.CENTER_CROP
                bgImage.visibility = View.VISIBLE
                bgImage.setImageDrawable(d)
            } else {
                DynamicWall.stopAnimated(animatedWall)
                animatedWall = null
                bgImage.visibility = View.GONE
                bgImage.setImageDrawable(null)
                bindEditVideo(bgVideo, dynFile)
            }
            applyEditorTextColors()
            if (::etContent.isInitialized) {
                // 动态壁纸也取一帧做采样底图，让自动局部纸底继续工作、也能正常开关
                val sample = DynamicWall.firstFrame(dynFile, dyn)
                etContent.paperWallpaper = sample
                etContent.paperBaseColor = paper
                etContent.paperScrimPct = scrimPct
                etContent.paperAuto = Settings.notePaperBackdrop(noteId) && sample != null
                etContent.invalidate()
                if (::etTitle.isInitialized) {
                    etTitle.paperWallpaper = sample
                    etTitle.paperBaseColor = paper
                    etTitle.paperScrimPct = scrimPct
                    etTitle.paperAuto = Settings.notePaperBackdrop(noteId) && sample != null
                    etTitle.invalidate()
                }
            }
            return
        }
        // 静态壁纸：这条笔记自己的壁纸挂到「窗口背景」：键盘弹出时窗口不缩放，壁纸不跟着动
        DynamicWall.stopAnimated(animatedWall)
        animatedWall = null
        stopEditVideo(bgVideo, hide = true)
        bgImage.setImageDrawable(null)
        bgVideo.visibility = View.GONE
        val custom = File(filesDir, "wallnote_" + noteId + ".jpg")
        base = Settings.drawableFor(this, noteWall, custom, "note")
        val scrimLayer = android.graphics.drawable.ColorDrawable(paper)
        scrimLayer.alpha = scrimPct * 255 / 100
        window.setBackgroundDrawable(android.graphics.drawable.LayerDrawable(arrayOf(base, scrimLayer)))
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        Themes.applyTransparentNav(this)
        bgBase.visibility = View.GONE
        bgImage.visibility = View.GONE
        bgVideo.visibility = View.GONE
        bgScrim.visibility = View.GONE
        applyEditorTextColors()
        if (::etContent.isInitialized) {
            val bmp = (base as? WallDrawable)?.bmp
            etContent.paperWallpaper = bmp
            etContent.paperBaseColor = paper
            etContent.paperScrimPct = scrimPct
            etContent.paperAuto = Settings.notePaperBackdrop(noteId) && bmp != null
            etContent.invalidate()
            if (::etTitle.isInitialized) {
                etTitle.paperWallpaper = bmp
                etTitle.paperBaseColor = paper
                etTitle.paperScrimPct = scrimPct
                etTitle.paperAuto = Settings.notePaperBackdrop(noteId) && bmp != null
                etTitle.invalidate()
            }
        }
    }

    // ───────────────────────── 笔记动态壁纸（TextureView 视频）─────────────────────────

    private fun setupDynamicWallVideo() {
        val video = findViewById<android.view.TextureView>(R.id.bgVideo)
        video.surfaceTextureListener = object : android.view.TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: android.graphics.SurfaceTexture, w: Int, h: Int) {
                if (wallVideoPath != null) bindEditVideoSurface()
            }
            override fun onSurfaceTextureSizeChanged(st: android.graphics.SurfaceTexture, w: Int, h: Int) {
                applyEditVideoMatrix()
            }
            override fun onSurfaceTextureDestroyed(st: android.graphics.SurfaceTexture): Boolean {
                // 只解绑输出 Surface，不释放播放器（可能在交接给首页卡片的路上）
                VideoPlayback.detachSurface("note:$noteId", noteVideoToken)
                noteVideoToken = -1L
                return true
            }
            override fun onSurfaceTextureUpdated(st: android.graphics.SurfaceTexture) {}
        }
        video.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> applyEditVideoMatrix() }
    }

    private fun bindEditVideo(video: android.view.TextureView, file: File) {
        wallVideoPath = file.absolutePath
        video.visibility = View.VISIBLE
        if (video.isAvailable) bindEditVideoSurface()
    }

    /** 绑定/复用 "note:<id>" 的视频会话；从首页卡片交接来时同一个 MediaPlayer 直接换 Surface，不重建 */
    private fun bindEditVideoSurface() {
        val video = findViewById<android.view.TextureView>(R.id.bgVideo)
        val st = video.surfaceTexture ?: return
        val path = wallVideoPath ?: return
        if (!File(path).exists()) return
        val owner = "note:$noteId"
        val token = VideoPlayback.bind(owner, path, android.view.Surface(st), object : VideoPlayback.Listener {
            override fun onVideoReady(w: Int, h: Int) {
                wallVideoW = w
                wallVideoH = h
                applyEditVideoMatrix()
            }
            override fun onVideoError(what: Int, extra: Int) {
                Logs.w("EditActivity", "笔记视频会话错误 what=$what extra=$extra")
                wallVideoW = 0
                wallVideoH = 0
                // 旧会话已被 VideoPlayback 废弃；清 token 让下次 bind 重建播放器
                noteVideoToken = -1L
            }
        }, DynamicWall.sourceKey(File(path)))
        noteVideoToken = token
        // 笔记内部视频默认出声，且作为当前唯一 active 音频会话
        VideoPlayback.setActiveAudio(owner)
        VideoPlayback.setPlaying(owner, true)
    }

    private fun applyEditVideoMatrix() {
        val video = findViewById<android.view.TextureView>(R.id.bgVideo)
        val vw = video.width
        val vh = video.height
        if (vw <= 0 || vh <= 0 || wallVideoW <= 0 || wallVideoH <= 0) return
        video.setTransform(
            DynamicWall.videoMatrix(
                vw, vh, wallVideoW, wallVideoH,
                Settings.noteDynCropZ(noteId), Settings.noteDynCropX(noteId), Settings.noteDynCropY(noteId)
            )
        )
    }

    private fun stopEditVideo(video: android.view.TextureView, hide: Boolean) {
        if (wallVideoPath != null) {
            VideoPlayback.release("note:$noteId", noteVideoToken.takeIf { it >= 0 })
        }
        noteVideoToken = -1L
        wallVideoPath = null
        wallVideoW = 0
        wallVideoH = 0
        if (hide) video.visibility = View.GONE
    }

    /**
     * 编辑页也改成 edge-to-edge：壁纸/视频铺满到状态栏和导航栏后面；
     * 主内容通过 insets 自己让开状态栏、导航栏与输入法（键盘高度 -> bottom padding）。
     */
    private fun applyEditEdgeInsets() {
        try {
            androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
            val main = findViewById<View>(R.id.editMain)
            val baseL = main.paddingLeft
            val baseT = main.paddingTop
            val baseR = main.paddingRight
            val baseB = main.paddingBottom
            androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(main) { v, insets ->
                val bars = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars())
                val ime = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.ime())
                v.setPadding(
                    baseL + bars.left,
                    baseT + bars.top,
                    baseR + bars.right,
                    baseB + maxOf(bars.bottom, ime.bottom)
                )
                insets
            }
            main.requestApplyInsets()
        } catch (t: Throwable) {
            Logs.e("EditActivity", t, "编辑页 edge-to-edge 设置失败")
        }
    }

    /** 纸底参数/开关变化后，让标题和正文一起即时重绘（不改壁纸与颜色，开销很小） */
    private fun refreshPaperBackdropState() {
        val on = Settings.notePaperBackdrop(noteId)
        if (::etContent.isInitialized) {
            etContent.paperAuto = on && etContent.paperWallpaper != null
            etContent.invalidate()
        }
        if (::etTitle.isInitialized) {
            etTitle.paperAuto = on && etTitle.paperWallpaper != null
            etTitle.invalidate()
        }
    }

    /** 浅色预设纸（米白/暖黄…）固定配深色字；跟随主题的默认纸（无/主题底）用主题字色 */
    private fun applyEditorTextColors() {
        if (!::etContent.isInitialized || !::etTitle.isInitialized) return
        val w = noteWall.toIntOrNull()
        val lightFixed = w != null && w != 0
        val ink = if (lightFixed) 0xFF23201A.toInt() else Themes.color(this, R.attr.cNoteInk)
        val sub = if (lightFixed) 0xFF8D8370.toInt() else Themes.color(this, R.attr.cSub)
        val titleColor = Settings.noteTitleColor(noteId)
        etTitle.setTextColor(if (titleColor != 0) titleColor else ink)
        etContent.setTextColor(ink)
        etTitle.setHintTextColor(sub)
        etContent.setHintTextColor(sub)
        val alpha = Settings.noteTextAlpha(noteId).coerceIn(0, 100) / 100f
        etTitle.alpha = alpha
        etContent.alpha = alpha
        if (::mathRenderer.isInitialized) etContent.post { scheduleMathRenders() }
    }

    private var lastLookTap = 0L

    private fun toggleLook() {
        showingLook = !showingLook
        lookInner.visibility = if (showingLook) View.VISIBLE else View.GONE
        fmtScroll.visibility = if (showingLook) View.GONE else View.VISIBLE
        if (showingLook) {
            closeFmtDrawer(immediate = true)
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

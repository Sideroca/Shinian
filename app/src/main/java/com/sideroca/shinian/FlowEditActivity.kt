package com.sideroca.shinian

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.net.Uri
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.sideroca.shinian.magic.LiveMediaSpec
import com.sideroca.shinian.magic.LIVE_KIND_GIF
import com.sideroca.shinian.magic.LIVE_KIND_VIDEO
import com.sideroca.shinian.magic.MagicPaperView
import com.sideroca.shinian.magic.TurnSpec
import kotlin.math.roundToInt

/**
 * B 方案新编辑页第一版：加载真实笔记 + FlowEditorView 编辑 + 自动保存。
 * 目前先用简单顶栏与基础编辑；格式栏/外观/纸底/公式/折叠/插入媒体等逐步接回。
 */
class FlowEditActivity : AppCompatActivity() {

    private lateinit var editor: FlowEditorView
    private lateinit var titleView: android.widget.EditText
    private var noteId = -1L
    private var extraJson: org.json.JSONObject? = null
    private lateinit var note: Note
    private val d by lazy { resources.displayMetrics.density }
    private fun dp(v: Float) = (v * d).toInt()
    private val saveHandler = Handler(Looper.getMainLooper())
    private var pendingSave: Runnable? = null
    private var toolbarButtons = ArrayList<TextView>()
    private lateinit var mathRenderer: MathRenderer
    private data class MediaState(
        val span: FlowElementSpan,
        val widthPx: Float,
        val mode: String
    )
    private data class Snapshot(
        val text: android.text.SpannableStringBuilder,
        val selStart: Int,
        val selEnd: Int,
        val mediaStates: List<MediaState> = emptyList()
    )
    private val undoStack = ArrayDeque<Snapshot>()
    private val redoStack = ArrayDeque<Snapshot>()
    private var restoring = false
    private var pendingBeforeSnapshot: Snapshot? = null
    private var noteWall = ""
    private var baseSizeSp = 15f
    private lateinit var bgImage: ImageView
    private lateinit var bgVideo: android.view.TextureView
    private lateinit var bgScrim: View
    private var wallVideoPath: String? = null
    private var wallVideoToken = -1L
    private var wallVideoW = 0
    private var wallVideoH = 0
    private lateinit var rootOuter: FrameLayout
    private lateinit var holePreview: HolePreviewView
    private var holeSummoned = false
    private lateinit var pageHost: FrameLayout
    private lateinit var scrollView: ScrollView
    private var pageTurning = false
    private lateinit var magic: MagicPaperView
    private var pendingTargetPage = -1
    private var selectionMenuPopup: android.widget.PopupWindow? = null
    private val wallPicker = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) setWallpaperFromUri(uri)
    }
    private val imagePicker = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) insertImage(uri)
    }
    private val videoPicker = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) insertVideo(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        Themes.applyTheme(this)
        super.onCreate(savedInstanceState)
        Settings.init(this)
        Repo.init(this)
        mathRenderer = MathRenderer(this)

        noteId = intent.getLongExtra("id", -1L)
        val n = Repo.byId(noteId)
        if (n == null) {
            finish()
            return
        }
        note = n
        noteWall = n.wall
        extraJson = RichText.extractExtra(n.content)

        val ink = Themes.color(this, R.attr.cInk)
        val sub = Themes.color(this, R.attr.cSub)
        val bg = try { Settings.paperColor("note") } catch (_: Throwable) { 0xFFFBF8F0.toInt() }

        rootOuter = FrameLayout(this).apply { setBackgroundColor(bg) }
        bgImage = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        rootOuter.addView(bgImage, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ))
        bgVideo = android.view.TextureView(this).apply {
            visibility = View.GONE
            surfaceTextureListener = object : android.view.TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(st: android.graphics.SurfaceTexture, w: Int, h: Int) {
                    if (wallVideoPath != null) bindBackgroundVideoSurface()
                }
                override fun onSurfaceTextureSizeChanged(st: android.graphics.SurfaceTexture, w: Int, h: Int) {
                    applyBackgroundVideoMatrix()
                }
                override fun onSurfaceTextureDestroyed(st: android.graphics.SurfaceTexture): Boolean {
                    VideoPlayback.detachSurface(backgroundOwner(), wallVideoToken)
                    wallVideoToken = -1L
                    return true
                }
                override fun onSurfaceTextureUpdated(st: android.graphics.SurfaceTexture) {}
            }
            addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> applyBackgroundVideoMatrix() }
        }
        rootOuter.addView(bgVideo, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ))
        bgScrim = View(this)
        rootOuter.addView(bgScrim, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ))
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
        }
        rootOuter.addView(root, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ))

        // 顶栏
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16f), dp(12f), dp(16f), dp(8f))
        }
        val back = TextView(this).apply {
            text = "‹"
            textSize = 26f
            setTextColor(ink)
            setPadding(dp(4f), 0, dp(16f), dp(4f))
            setOnClickListener { saveNow(); finish() }
        }
        bar.addView(back)
        titleView = android.widget.EditText(this).apply {
            setText(n.title)
            textSize = 17f
            setTextColor(ink)
            setHintTextColor(sub)
            hint = "标题"
            isSingleLine = true
            inputType = android.text.InputType.TYPE_CLASS_TEXT
            background = null
            gravity = Gravity.CENTER
            setPadding(dp(4f), dp(2f), dp(4f), dp(2f))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) { scheduleSave() }
            })
        }
        bar.addView(titleView, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val appear = TextView(this).apply {
            text = "外观"
            textSize = 14f
            setTextColor(ink)
            setPadding(dp(10f), dp(4f), dp(8f), dp(4f))
            setOnClickListener { showAppearanceDialog() }
        }
        bar.addView(appear)
        val done = TextView(this).apply {
            text = "完成"
            textSize = 15f
            setTextColor(Themes.color(this@FlowEditActivity, R.attr.cAccent))
            setPadding(dp(12f), dp(4f), dp(4f), dp(4f))
            setOnClickListener { saveNow(); finish() }
        }
        bar.addView(done)
        root.addView(bar)

        // 基础格式栏（B 方案第一版：B/I/U/S / 字号 / 插图）
        val barScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
        }
        val tools = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(12f), 0, dp(12f), dp(8f))
        }
        fun tool(label: String, action: () -> Unit): TextView = TextView(this).apply {
            text = label
            textSize = 15f
            setTextColor(ink)
            setPadding(dp(12f), dp(8f), dp(12f), dp(8f))
            setOnClickListener { action() }
            setBackgroundResource(R.drawable.bg_btn_line)
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(8f) }
            layoutParams = lp
        }
        tools.addView(tool("↶") { undo() })
        tools.addView(tool("↷") { redo() })
        tools.addView(tool("新页") { insertPageBreak() })
        val bB = tool("B") { withUndo { editor.toggleBold() }; scheduleSave() }
        bB.typeface = android.graphics.Typeface.DEFAULT_BOLD
        tools.addView(bB)
        val bI = tool("I") { withUndo { editor.toggleItalic() }; scheduleSave() }
        bI.typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.ITALIC)
        tools.addView(bI)
        tools.addView(tool("U") { withUndo { editor.toggleUnderline() }; scheduleSave() })
        tools.addView(tool("S") { withUndo { editor.toggleStrike() }; scheduleSave() })
        tools.addView(tool("A-") { withUndo { editor.scaleSelectionSize(0.9f) }; scheduleSave() })
        tools.addView(tool("A+") { withUndo { editor.scaleSelectionSize(1.12f) }; scheduleSave() })
        tools.addView(tool("字色") { showColorDialog() })
        tools.addView(tool("引用") { withUndo { editor.toggleQuote() }; scheduleSave() })
        tools.addView(tool("透明") { showAlphaDialog() })
        tools.addView(tool("—") { insertDivider() })
        tools.addView(tool("段距") { showParaGapDialog() })
        tools.addView(tool("黑洞") { toggleHolePreview() })
        tools.addView(tool("吞噬") { eatSelectionWithHole() })
        tools.addView(tool("插图") { imagePicker.launch("image/*") })
        tools.addView(tool("视频") { videoPicker.launch("video/*") })
        tools.addView(tool("公式") { showFormulaDialog(null) })
        tools.addView(tool("折叠") { foldSelection() })
        barScroll.addView(tools)
        root.addView(barScroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            overScrollMode = android.view.View.OVER_SCROLL_IF_CONTENT_SCROLLS
        }
        scrollView = scroll
        editor = FlowEditorView(this).apply {
            setPadding(dp(18f), dp(14f), dp(18f), dp(80f))
            baseSizeSp = resolveBaseSize(n.content)
            baseFontPx = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_SP, baseSizeSp, resources.displayMetrics
            )
            setTextColor(ink)
            // 旧正文解析；解析失败回退原文，绝不打开成空
            val parsed = RichText.fromJsonOrNull(this@FlowEditActivity, n.content, d)
            val loaded: CharSequence = parsed ?: run {
                if (n.content.isNotBlank()) {
                    Toast.makeText(
                        this@FlowEditActivity,
                        "正文格式解析失败，已按纯文本打开（正文未丢）",
                        Toast.LENGTH_LONG
                    ).show()
                }
                SpannableStringBuilder(RichText.rawText(n.content))
            }
            if (loaded is Spanned) {
                try {
                    loaded.getSpans(0, loaded.length, FlowVideoSpan::class.java).forEach {
                        if (it.flowMode() == Doc.FloatMode.INLINE) it.flowSetMode(Doc.FloatMode.LEFT)
                    }
                } catch (_: Throwable) {}
            }
            setText(loaded)
            setSelection(0)
            onElementTap = { showElementDialog(it) }
            onElementLongPress = { showElementDialog(it) }
            onElementResized = { scheduleSave() }
            onReplacementTap = { handleReplacementTap(it) }
            onPageTurn = { next -> turnPage(next) }
            onSelectionSettled = { showSelectionMenuForSelection() }
            onSelectionChangedCallback = {
                val (sa, sb) = editor.selectedRange()
                if (sa == sb) dismissSelectionMenu()
            }
            try {
                val style = Settings.cursorStyle()
                if (style != "default" && style != "line") {
                    caretDrawable = Cursors.previewDrawable(this@FlowEditActivity)
                    caretHotspot = if (style == "torch") 0.5f else 0f
                }
            } catch (_: Throwable) {}
            bindMediaHosts()
            post { scheduleMathRenders(); revealSelection() }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {
                    if (!restoring) pendingBeforeSnapshot = takeSnapshot()
                }
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    if (!restoring) {
                        pendingBeforeSnapshot?.let { pushUndo(it) }
                    }
                    pendingBeforeSnapshot = null
                    scheduleSave()
                    pageHost.post { if (!pageTurning) updateRestMedia() }
                }
            })
        }
        scroll.addView(editor, android.widget.FrameLayout.LayoutParams(
            android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
            android.widget.FrameLayout.LayoutParams.WRAP_CONTENT
        ))
        pageHost = FrameLayout(this)
        pageHost.addView(scroll, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ))
        root.addView(pageHost, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        ))
        magic = MagicPaperView(this).apply {
            isClickable = false
            listener = object : MagicPaperView.Listener {
                override fun onTurnFinished() {
                    val target = pendingTargetPage
                    pendingTargetPage = -1
                    if (target >= 0) {
                        editor.setVisiblePage(target)
                        scrollView.scrollTo(0, 0)
                        editor.visibility = View.VISIBLE
                    }
                    pageTurning = false
                    pageHost.post {
                        updateRestMedia()
                        magic.enterRest()
                    }
                }
                override fun onTurnCancelled() {
                    pageTurning = false
                    editor.visibility = View.VISIBLE
                }
            }
        }
        pageHost.addView(magic, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ))
        scrollView.setOnScrollChangeListener { _, _, _, _, _ ->
            if (!pageTurning) pageHost.post { updateRestMedia() }
        }
        pageHost.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            if (!pageTurning) pageHost.post { updateRestMedia() }
        }
        holePreview = HolePreviewView(this).apply {
            visibility = View.GONE
            onCloseRequest = { hideHolePreview() }
        }
        rootOuter.addView(holePreview, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ))
        setContentView(rootOuter)
        applyBackground()
        pageHost.postDelayed({ updateRestMedia(); try { if (::magic.isInitialized) magic.enterRest() } catch (_: Throwable) {} }, 220L)
    }

    private fun eatSelectionWithHole() {
        val t = editor.text ?: return
        val (a, b) = editor.selectedRange()
        if (b <= a) {
            Toast.makeText(this, "先选中要吞噬的文字/图片/折叠/视频", Toast.LENGTH_SHORT).show()
            return
        }
        val cap = editor.captureSelection(a, b)
        if (cap == null) {
            Toast.makeText(this, "当前选区没有可吞噬内容", Toast.LENGTH_SHORT).show()
            return
        }
        hideHolePreview()
        val el = IntArray(2); val rl = IntArray(2)
        editor.getLocationOnScreen(el)
        rootOuter.getLocationOnScreen(rl)
        val left = (el[0] - rl[0]) + editor.paddingLeft + cap.left
        val top = (el[1] - rl[1]) + editor.paddingTop + cap.top
        val rect = android.graphics.RectF(left, top, left + cap.width, top + cap.height)
        val holeX = left + cap.width / 2f
        val holeY = top + cap.height / 2f
        val radius = maxOf(dp(22f).toFloat(), minOf(cap.width, cap.height) * 0.30f)
        // 停止选区内的 GIF 动画
        try {
            t.getSpans(a, b, FlowGifSpan::class.java).forEach { it.stop() }
        } catch (_: Throwable) {}
        try {
            t.delete(a.coerceIn(0, t.length), b.coerceIn(0, t.length))
        } catch (_: Throwable) {}
        editor.clearElementSelection()
        editor.refreshFlowLayout()
        scheduleSave()

        val overlay = HoleEatView(this)
        overlay.onFinished = {
            try { rootOuter.removeView(overlay) } catch (_: Throwable) {}
        }
        rootOuter.addView(overlay, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ))
        overlay.bringToFront()
        overlay.start(cap.bitmap, rect, holeX, holeY, radius)
    }

    private fun toggleHolePreview() {
        if (holePreview.visibility == View.VISIBLE) {
            hideHolePreview()
            return
        }
        val pt = editor.caretScreenPoint()
        val sx: Float
        val sy: Float
        if (pt != null) {
            sx = pt[0]; sy = pt[1]
        } else {
            val loc = IntArray(2)
            rootOuter.getLocationOnScreen(loc)
            sx = loc[0] + rootOuter.width / 2f
            sy = loc[1] + rootOuter.height / 2f
        }
        val host = if (rootOuter.height > 0) rootOuter.height else resources.displayMetrics.heightPixels
        val small = maxOf(host * 0.050f, dp(18f).toFloat())
        holePreview.showAt(sx, sy, small, editor)
        holeSummoned = true
    }

    private fun hideHolePreview() {
        if (::holePreview.isInitialized) {
            holePreview.hideHole()
        }
        holeSummoned = false
    }

    private fun backgroundOwner(): String = "flowbg:$noteId"

    private fun applyBackground() {
        val bg = try { Settings.paperColor("note") } catch (_: Throwable) { 0xFFFBF8F0.toInt() }
        rootOuter.setBackgroundColor(bg)
        val kind = DynamicWall.kind(noteWall)
        if (kind.isNotEmpty()) {
            val f = DynamicWall.noteFile(filesDir, noteWall, noteId)
            if (f.exists() && f.length() > 0L) {
                if (kind == "gif") {
                    stopBackgroundVideo()
                    val d = DynamicWall.decodeDrawable(f)
                    bgImage.visibility = View.VISIBLE
                    bgImage.setImageDrawable(d)
                    if (d is android.graphics.drawable.AnimatedImageDrawable) {
                        try { d.repeatCount = android.graphics.drawable.AnimatedImageDrawable.REPEAT_INFINITE; d.start() } catch (_: Throwable) {}
                    }
                } else {
                    bgImage.visibility = View.GONE
                    bgImage.setImageDrawable(null)
                    bindBackgroundVideo(f)
                }
            } else {
                stopBackgroundVideo()
                bgImage.setImageDrawable(null)
            }
        } else {
            stopBackgroundVideo()
            bgImage.visibility = View.VISIBLE
            val custom = java.io.File(filesDir, "wallnote_$noteId.jpg")
            bgImage.setImageDrawable(Settings.drawableFor(this, noteWall, custom, "note"))
        }
        val scrimPct = try { Settings.noteScrim(noteId) } catch (_: Throwable) { 0 }
        bgScrim.setBackgroundColor(PaperBackdropPainter.withAlpha(bg, (scrimPct.coerceIn(0, 100) * 255 / 100)))
    }

    private fun bindBackgroundVideo(file: java.io.File) {
        wallVideoPath = file.absolutePath
        bgVideo.visibility = View.VISIBLE
        if (bgVideo.isAvailable) bindBackgroundVideoSurface()
    }

    private fun bindBackgroundVideoSurface() {
        val st = bgVideo.surfaceTexture ?: return
        val path = wallVideoPath ?: return
        if (!java.io.File(path).exists()) return
        val owner = backgroundOwner()
        val token = VideoPlayback.bind(owner, path, android.view.Surface(st), object : VideoPlayback.Listener {
            override fun onVideoReady(w: Int, h: Int) {
                wallVideoW = w
                wallVideoH = h
                applyBackgroundVideoMatrix()
            }
            override fun onVideoError(what: Int, extra: Int) {
                Logs.w("FlowEditActivity", "背景视频错误 what=$what extra=$extra")
                wallVideoW = 0
                wallVideoH = 0
                wallVideoToken = -1L
            }
        }, DynamicWall.sourceKey(java.io.File(path)))
        wallVideoToken = token
        VideoPlayback.setActiveAudio(owner)
        VideoPlayback.setPlaying(owner, true)
    }

    private fun applyBackgroundVideoMatrix() {
        if (!::bgVideo.isInitialized) return
        val vw = bgVideo.width
        val vh = bgVideo.height
        if (vw <= 0 || vh <= 0 || wallVideoW <= 0 || wallVideoH <= 0) return
        bgVideo.setTransform(
            DynamicWall.videoMatrix(
                vw, vh, wallVideoW, wallVideoH,
                Settings.noteDynCropZ(noteId), Settings.noteDynCropX(noteId), Settings.noteDynCropY(noteId)
            )
        )
    }

    private fun stopBackgroundVideo() {
        if (wallVideoPath != null) {
            VideoPlayback.release(backgroundOwner(), wallVideoToken.takeIf { it >= 0 })
        }
        wallVideoToken = -1L
        wallVideoPath = null
        wallVideoW = 0
        wallVideoH = 0
        if (::bgVideo.isInitialized) bgVideo.visibility = View.GONE
    }

    private fun setWallpaperFromUri(uri: Uri) {
        try {
            val bmp = contentResolver.openInputStream(uri)?.use { input ->
                val tmp = java.io.File(cacheDir, "flow_wall_src.jpg")
                tmp.outputStream().use { out -> input.copyTo(out) }
                Settings.decodeUpright(tmp.absolutePath, 2560)
            }
            if (bmp == null) {
                Toast.makeText(this, "壁纸读取失败", Toast.LENGTH_SHORT).show()
                return
            }
            val file = java.io.File(filesDir, "wallnote_$noteId.jpg")
            file.outputStream().use { out -> bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 95, out) }
            noteWall = "custom"
            applyBackground()
            saveNow()
        } catch (e: Throwable) {
            Logs.e("FlowEditActivity", e, "设置笔记壁纸失败")
            Toast.makeText(this, "壁纸读取失败", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showAppearanceDialog() {
        if (!this::rootOuter.isInitialized) return
        fun dp(v: Float) = (v * d).toInt()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20f), dp(10f), dp(20f), dp(4f))
        }
        fun action(label: String, run: () -> Unit): TextView = TextView(this).apply {
            text = label
            textSize = 14f
            setTextColor(Themes.color(this@FlowEditActivity, R.attr.cInk))
            setPadding(dp(8f), dp(10f), dp(8f), dp(10f))
            setBackgroundResource(R.drawable.bg_btn_line)
            setOnClickListener { run() }
        }
        val dlgHolder = arrayOfNulls<android.app.AlertDialog>(1)
        box.addView(action("选择壁纸图片") {
            wallPicker.launch("image/*")
            dlgHolder[0]?.dismiss()
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8f) })
        box.addView(action("清除壁纸") {
            noteWall = ""
            applyBackground()
            saveNow()
            dlgHolder[0]?.dismiss()
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8f) })
        box.addView(action("字体：${Fonts.label(try { Settings.editorFont() } catch (_: Throwable) { "serif" })}") {
            val keys = arrayOf("serif", "sans", "mono", "wenkai", "xingshu", "xiaowei", "smiley")
            val labels = keys.map { Fonts.label(it) }.toTypedArray()
            android.app.AlertDialog.Builder(this)
                .setTitle("正文字体")
                .setItems(labels) { _, which ->
                    Settings.setEditorFont(keys[which])
                    editor.setEditorTypeface(Fonts.typeface(this, keys[which]))
                    scheduleSave()
                }
                .show()
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8f) })
        val sizeLabel = TextView(this).apply {
            text = "基准字号：${baseSizeSp.toInt()} sp"
            setTextColor(Themes.color(this@FlowEditActivity, R.attr.cSub))
        }
        val sizeSeek = android.widget.SeekBar(this).apply {
            max = 12 // 12..24
            progress = (baseSizeSp.roundToInt() - 12).coerceIn(0, 12)
        }
        var chosenSp = baseSizeSp
        sizeSeek.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: android.widget.SeekBar?, progress: Int, fromUser: Boolean) {
                chosenSp = (progress + 12).toFloat()
                sizeLabel.text = "基准字号：${chosenSp.toInt()} sp"
                editor.baseFontPx = TypedValue.applyDimension(
                    TypedValue.COMPLEX_UNIT_SP, chosenSp, resources.displayMetrics
                )
            }
            override fun onStartTrackingTouch(sb: android.widget.SeekBar?) {}
            override fun onStopTrackingTouch(sb: android.widget.SeekBar?) {}
        })
        box.addView(sizeLabel)
        box.addView(sizeSeek)
        val dlg = android.app.AlertDialog.Builder(this)
            .setTitle("笔记外观")
            .setView(android.widget.ScrollView(this).apply { addView(box) })
            .setPositiveButton("确定") { _, _ ->
                baseSizeSp = chosenSp
                Settings.setNoteFontBase(noteId, chosenSp)
                editor.baseFontPx = TypedValue.applyDimension(
                    TypedValue.COMPLEX_UNIT_SP, chosenSp, resources.displayMetrics
                )
                scheduleSave()
            }
            .setNegativeButton("取消", null)
            .create()
        dlgHolder[0] = dlg
        dlg.show()
    }

    private fun isAnimatedUri(uri: Uri): Boolean {
        val mime = contentResolver.getType(uri) ?: ""
        if (mime.contains("gif", true) || mime.contains("webp", true) || mime.contains("png", true)) {
            // gif/webp 可能是动态；png 需看 acTL，交给下面嗅探
        }
        if (mime.contains("gif", true)) return true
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

    private fun insertImage(uri: Uri) {
        try {
            fun dp(v: Float) = (v * d).toInt()
            val maxW = (editor.width - editor.compoundPaddingLeft - editor.compoundPaddingRight - dp(8f))
                .coerceAtLeast(dp(120f))
            val minW = dp(28f)
            val t = editor.text ?: return
            val pos = editor.selectionStart.coerceIn(0, t.length)
            val atLineStart = pos == 0 || t[pos - 1] == '\n'
            val mode = if (atLineStart) Doc.FloatMode.LEFT else Doc.FloatMode.INLINE

            if (isAnimatedUri(uri)) {
                // 动态图片：保留原始文件（GIF/动态 WebP/APNG），交给 FlowGifSpan 按帧播放
                val mime = contentResolver.getType(uri) ?: ""
                val ext = when {
                    mime.contains("gif", true) -> ".gif"
                    mime.contains("webp", true) -> ".webp"
                    mime.contains("png", true) -> ".png"
                    else -> ".gif"
                }
                val file = java.io.File(filesDir, "image_" + System.currentTimeMillis() + ext)
                contentResolver.openInputStream(uri)?.use { ins ->
                    file.outputStream().use { out -> ins.copyTo(out) }
                } ?: run {
                    Toast.makeText(this, "动态图读取失败", Toast.LENGTH_SHORT).show()
                    return
                }
                val temp = FlowGifSpan(file.absolutePath, 1, mode, 0f)
                val ratio = temp.aspectRatio().coerceAtLeast(0.05f)
                val baseW = if (mode == Doc.FloatMode.INLINE) (maxW * 0.42f).toInt() else (maxW * 0.55f).toInt()
                val w = baseW.coerceAtLeast(minW.coerceAtMost(maxW - 1))
                val hPx = w * ratio
                val lines = if (editor.baseFontPx > 0f) hPx / (editor.baseFontPx * 1.85f) else 0f
                val span = FlowGifSpan(file.absolutePath, w, mode, lines, editor)
                t.insert(pos, Doc.PH.toString())
                t.setSpan(span, pos, pos + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                editor.setSelection(pos + 1)
                editor.bindMediaHosts()
                editor.refreshFlowLayout()
                scheduleSave()
                return
            }

            val bmp = contentResolver.openInputStream(uri)?.use { input ->
                val tmp = java.io.File(cacheDir, "flow_img_src.jpg")
                tmp.outputStream().use { out -> input.copyTo(out) }
                Settings.decodeUpright(tmp.absolutePath, Settings.insertImageMaxDim())
            }
            if (bmp == null) {
                Toast.makeText(this, "图片读取失败", Toast.LENGTH_SHORT).show()
                return
            }
            val file = java.io.File(filesDir, "image_" + System.currentTimeMillis() + ".png")
            file.outputStream().use { out -> bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out) }
            // 任意光标位置直接插入，不强加换行；排布（随文/左/右/居中）可在点图片后的面板里改
            val w = when (mode) {
                Doc.FloatMode.INLINE -> (maxW * 0.38f).toInt()
                else -> (maxW * 0.55f).toInt()
            }.coerceAtMost(bmp.width).coerceAtLeast(minW.coerceAtMost(maxW - 1))
            val hPx = w.toFloat() * bmp.height / bmp.width
            val lines = if (editor.baseFontPx > 0f) hPx / (editor.baseFontPx * 1.85f) else 0f
            val span = RichImageSpan(this, bmp, file.absolutePath, w, mode, lines)
            t.insert(pos, Doc.PH.toString())
            t.setSpan(span, pos, pos + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            editor.setSelection(pos + 1)
            editor.refreshFlowLayout()
            scheduleSave()
        } catch (e: Throwable) {
            Logs.e("FlowEditActivity", e, "插图失败")
            Toast.makeText(this, "图片插入失败", Toast.LENGTH_SHORT).show()
        }
    }

    private fun insertVideo(uri: Uri) {
        try {
            fun dp(v: Float) = (v * d).toInt()
            val maxW = (editor.width - editor.compoundPaddingLeft - editor.compoundPaddingRight - dp(8f))
                .coerceAtLeast(dp(120f))
            val minW = dp(32f)
            val mime = contentResolver.getType(uri) ?: "video/mp4"
            val ext = when {
                mime.contains("webm", true) -> ".webm"
                mime.contains("mkv", true) -> ".mkv"
                mime.contains("3gpp", true) -> ".3gp"
                else -> ".mp4"
            }
            val file = java.io.File(filesDir, "video_" + System.currentTimeMillis() + ext)
            contentResolver.openInputStream(uri)?.use { ins ->
                file.outputStream().use { out -> ins.copyTo(out) }
            } ?: run {
                Toast.makeText(this, "视频读取失败", Toast.LENGTH_SHORT).show()
                return
            }
            val t = editor.text ?: return
            val pos = editor.selectionStart.coerceIn(0, t.length)
            val atLineStart = pos == 0 || t[pos - 1] == '\n'
            // 正文视频默认左浮：右侧文字从第一行开始排、回车仍在视频右侧列内，光标高度=正常文字行高
            val mode = Doc.FloatMode.LEFT
            val temp = FlowVideoSpan(file.absolutePath, 1, mode, 0f)
            val ratio = temp.aspectRatio().coerceIn(0.1f, 3f)
            temp.release()
            val baseW = if (mode == Doc.FloatMode.INLINE) (maxW * 0.55f).toInt() else (maxW * 0.62f).toInt()
            val w = baseW.coerceAtLeast(minW.coerceAtMost(maxW - 1))
            val hPx = w * ratio
            val lines = if (editor.baseFontPx > 0f) hPx / (editor.baseFontPx * 1.85f) else 0f
            val span = FlowVideoSpan(file.absolutePath, w, mode, lines)
            t.insert(pos, Doc.PH.toString())
            t.setSpan(span, pos, pos + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            editor.setSelection(pos + 1)
            editor.refreshFlowLayout()
            scheduleSave()
        } catch (e: Throwable) {
            Logs.e("FlowEditActivity", e, "插入视频失败")
            Toast.makeText(this, "视频插入失败", Toast.LENGTH_SHORT).show()
        }
    }

    private fun playVideo(span: FlowVideoSpan) {
        try {
            fun dp(v: Float) = (v * d).toInt()
            val file = java.io.File(span.path)
            if (!file.exists() || file.length() <= 0L) {
                Toast.makeText(this, "视频文件不存在", Toast.LENGTH_SHORT).show()
                return
            }
            val (dispW, dispH) = span.mediaSize()
            val maxW = resources.displayMetrics.widthPixels - dp(24f)
            val maxH = (resources.displayMetrics.heightPixels * 0.72f).toInt()
            var dw = maxW.toFloat()
            var dh = dw * dispH / dispW.coerceAtLeast(1)
            if (dh > maxH) {
                dh = maxH.toFloat()
                dw = dh * dispW / dispH.coerceAtLeast(1)
            }
            val rot = span.rotation
            val rotated90 = rot == 90 || rot == 270
            val viewW = (if (rotated90) dh else dw).toInt().coerceAtLeast(1)
            val viewH = (if (rotated90) dw else dh).toInt().coerceAtLeast(1)
            val tv = android.view.TextureView(this)
            tv.rotation = rot.toFloat()
            val container = FrameLayout(this).apply {
                setBackgroundColor(android.graphics.Color.BLACK)
            }
            container.addView(tv, FrameLayout.LayoutParams(viewW, viewH, Gravity.CENTER))
            val dialog = android.app.Dialog(this)
            dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
            dialog.setContentView(container, android.view.ViewGroup.LayoutParams(dw.toInt(), dh.toInt()))
            var player: android.media.MediaPlayer? = null
            var mediaSurface: android.view.Surface? = null
            fun releasePlayer() {
                try { player?.reset() } catch (_: Throwable) {}
                try { player?.release() } catch (_: Throwable) {}
                player = null
                try { mediaSurface?.release() } catch (_: Throwable) {}
                mediaSurface = null
            }
            tv.surfaceTextureListener = object : android.view.TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(st: android.graphics.SurfaceTexture, width: Int, height: Int) {
                    try {
                        val mp = android.media.MediaPlayer()
                        player = mp
                        mp.setDataSource(file.absolutePath)
                        val surf = android.view.Surface(st)
                        mediaSurface = surf
                        mp.setSurface(surf)
                        mp.isLooping = true
                        mp.setVolume(1f, 1f)
                        mp.setOnPreparedListener { p -> try { p.start() } catch (_: Throwable) {} }
                        mp.setOnErrorListener { _, what, extra ->
                            Logs.w("FlowEditActivity", "视频播放错误 what=$what extra=$extra path=${span.path}")
                            Toast.makeText(this@FlowEditActivity, "视频播放失败（$what/$extra）", Toast.LENGTH_SHORT).show()
                            true
                        }
                        mp.prepareAsync()
                    } catch (e: Throwable) {
                        Logs.e("FlowEditActivity", e, "视频播放启动失败")
                        Toast.makeText(this@FlowEditActivity, "视频播放失败：${e.message ?: e.javaClass.simpleName}", Toast.LENGTH_SHORT).show()
                    }
                }
                override fun onSurfaceTextureSizeChanged(st: android.graphics.SurfaceTexture, width: Int, height: Int) {}
                override fun onSurfaceTextureDestroyed(st: android.graphics.SurfaceTexture): Boolean {
                    releasePlayer()
                    return true
                }
                override fun onSurfaceTextureUpdated(st: android.graphics.SurfaceTexture) {}
            }
            dialog.setOnDismissListener {
                releasePlayer()
                try { (tv.parent as? android.view.ViewGroup)?.removeView(tv) } catch (_: Throwable) {}
            }
            dialog.show()
            // 点击视频区域关闭
            tv.setOnClickListener { dialog.dismiss() }
        } catch (e: Throwable) {
            Logs.e("FlowEditActivity", e, "播放视频失败")
            Toast.makeText(this, "视频播放失败：${e.message ?: e.javaClass.simpleName}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showImageViewer(span: RichImageSpan) {
        val bmp = span.bmp ?: return
        if (bmp.isRecycled) return
        val dlg = android.app.Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val vw = resources.displayMetrics.widthPixels
        val vh = resources.displayMetrics.heightPixels
        val img = ImageView(this).apply {
            setImageBitmap(bmp)
            scaleType = ImageView.ScaleType.MATRIX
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
        var lx = 0f; var ly = 0f; var moved = false
        img.setOnTouchListener { _, e ->
            scaleDet.onTouchEvent(e)
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> { lx = e.x; ly = e.y; moved = false }
                android.view.MotionEvent.ACTION_MOVE -> {
                    if (!scaleDet.isInProgress) {
                        val dx = e.x - lx; val dy = e.y - ly
                        if (kotlin.math.abs(dx) + kotlin.math.abs(dy) > dp(6f)) moved = true
                        mat.postTranslate(dx, dy)
                        img.imageMatrix = mat
                    }
                    lx = e.x; ly = e.y
                }
                android.view.MotionEvent.ACTION_UP -> { if (!moved && !scaleDet.isInProgress) dlg.dismiss() }
            }
            true
        }
        val root = FrameLayout(this).apply { setBackgroundColor(0xF2000000.toInt()) }
        root.addView(img, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ))
        val hint = TextView(this).apply {
            text = "双指缩放 · 拖动 · 轻点关闭"
            setTextColor(0xCCFFFFFF.toInt())
            textSize = 12f
            setPadding(dp(16f), dp(10f), dp(16f), dp(10f))
        }
        root.addView(hint, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.CENTER_HORIZONTAL
        ))
        dlg.setContentView(root)
        dlg.show()
    }

    private fun showElementDialog(element: FlowElementSpan) {
        val t = editor.text ?: return
        val start = t.getSpanStart(element as Any)
        val end = t.getSpanEnd(element as Any)
        if (start < 0 || end <= start) return
        fun dp(v: Float) = (v * d).toInt()
        val maxW = (editor.width - editor.compoundPaddingLeft - editor.compoundPaddingRight - dp(4f))
            .coerceAtLeast(dp(80f))
        val minW = dp(24f)
        val origW = element.flowWidthPx()
        val origMode = element.flowMode()
        val beforeSnap = takeSnapshot()
        var changed = false

        var dlgRefForElement: android.app.AlertDialog? = null
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20f), dp(8f), dp(20f), dp(4f))
        }
        if (element is RichImageSpan) {
            val view = TextView(this).apply {
                text = "查看图片"
                textSize = 14f
                gravity = Gravity.CENTER
                setPadding(dp(8f), dp(10f), dp(8f), dp(10f))
                setTextColor(Themes.color(this@FlowEditActivity, R.attr.cAccent))
                setBackgroundResource(R.drawable.bg_btn_line)
                setOnClickListener {
                    showImageViewer(element)
                    dlgRefForElement?.dismiss()
                }
            }
            box.addView(view, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8f) })
        }
        if (element is FlowVideoSpan) {
            val play = TextView(this).apply {
                text = "▶ 播放视频"
                textSize = 14f
                gravity = Gravity.CENTER
                setPadding(dp(8f), dp(10f), dp(8f), dp(10f))
                setTextColor(Themes.color(this@FlowEditActivity, R.attr.cAccent))
                setBackgroundResource(R.drawable.bg_btn_line)
                setOnClickListener { playVideo(element) }
            }
            box.addView(play, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8f) })
        }
        val label = TextView(this).apply {
            text = "宽度 ${origW.toInt()} px"
            setTextColor(Themes.color(this@FlowEditActivity, R.attr.cSub))
        }
        box.addView(label)
        val seek = android.widget.SeekBar(this).apply {
            max = 1000
            progress = (((origW - minW) / (maxW - minW).toFloat().coerceAtLeast(1f)) * 1000).toInt().coerceIn(0, 1000)
        }
        box.addView(seek)
        val modes = if (element is FlowVideoSpan)
            arrayOf(Doc.FloatMode.LEFT, Doc.FloatMode.RIGHT, Doc.FloatMode.CENTER)
        else
            arrayOf(Doc.FloatMode.INLINE, Doc.FloatMode.LEFT, Doc.FloatMode.RIGHT, Doc.FloatMode.CENTER)
        val names = if (element is FlowVideoSpan)
            arrayOf("左浮", "右浮", "居中")
        else
            arrayOf("随文", "左浮", "右浮", "居中")
        val modeRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val modeBtns = ArrayList<TextView>()
        for (i in modes.indices) {
            val btn = TextView(this).apply {
                text = names[i]
                textSize = 13f
                gravity = Gravity.CENTER
                setPadding(dp(4f), dp(8f), dp(4f), dp(8f))
                setTextColor(Themes.color(this@FlowEditActivity, R.attr.cInk))
                setBackgroundResource(R.drawable.bg_btn_line)
                setOnClickListener {
                    changed = true
                    element.flowSetMode(modes[i])
                    editor.refreshFlowLayout()
                    scheduleSave()
                    updateModeButtons(modeBtns, names, modes, modes[i])
                }
            }
            modeRow.addView(btn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = if (i < modes.size - 1) dp(4f) else 0
            })
            modeBtns.add(btn)
        }
        box.addView(modeRow, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(8f) })
        val activeOrigin = if (element is FlowVideoSpan && origMode == Doc.FloatMode.INLINE)
            Doc.FloatMode.LEFT else origMode
        updateModeButtons(modeBtns, names, modes, activeOrigin)

        seek.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: android.widget.SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                changed = true
                val w = minW + (maxW - minW) * progress / 1000f
                element.flowSetWidthPx(w)
                label.text = "宽度 ${w.toInt()} px"
                editor.refreshFlowLayout()
            }
            override fun onStartTrackingTouch(sb: android.widget.SeekBar?) {}
            override fun onStopTrackingTouch(sb: android.widget.SeekBar?) { scheduleSave() }
        })

        fun restore() {
            element.flowSetWidthPx(origW)
            element.flowSetMode(origMode)
            editor.refreshFlowLayout()
        }

        val dlgTitle = when (element) {
            is FlowVideoSpan -> "视频"
            is FlowGifSpan -> "动态图"
            else -> "图片"
        }
        val dlg = android.app.AlertDialog.Builder(this)
            .setTitle(dlgTitle)
            .setView(box)
            .setPositiveButton("完成") { _, _ ->
                if (changed) beforeSnap?.let { pushUndo(it) }
                scheduleSave()
            }
            .setNegativeButton("取消") { _, _ -> restore() }
            .setNeutralButton("删除", null)
            .create()
        dlgRefForElement = dlg
        dlg.setOnShowListener {
            dlg.getButton(android.app.AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                restore()
                try { (element as? FlowGifSpan)?.stop() } catch (_: Throwable) {}
                t.removeSpan(element)
                t.delete(start.coerceIn(0, t.length), end.coerceIn(0, t.length))
                editor.clearElementSelection()
                editor.refreshFlowLayout()
                scheduleSave()
                dlg.dismiss()
            }
        }
        dlg.setOnCancelListener { restore() }
        dlg.show()
    }

    private fun updateModeButtons(
        btns: List<TextView>, names: Array<String>, modes: Array<String>, active: String
    ) {
        for (i in btns.indices) {
            val on = modes[i] == active
            btns[i].text = if (on) "● " + names[i] else names[i]
            btns[i].alpha = if (on) 1f else 0.72f
        }
    }

    // ───────────────────────── 选区菜单 / 复制 / 分享 / 删除 ─────────────────────────

    private fun dismissSelectionMenu() {
        try { selectionMenuPopup?.dismiss() } catch (_: Throwable) {}
        selectionMenuPopup = null
    }

    private fun showSelectionMenuForSelection() {
        val (a, b) = editor.selectedRange()
        if (b <= a) return
        val mediaOnly = editor.selectedMediaOnly()
        // 纯文字选区先不弹操作条（避免挡住格式栏）；选区覆盖到媒体才弹复制/分享/改尺寸
        val hasMedia = mediaOnly != null || try {
            editor.text?.getSpans(a, b, FlowElementSpan::class.java)?.any {
                val ss = editor.text?.getSpanStart(it) ?: -1
                val se = editor.text?.getSpanEnd(it) ?: -1
                ss < b && se > a
            } == true
        } catch (_: Throwable) { false }
        if (!hasMedia) return
        val items = ArrayList<Pair<String, () -> Unit>>()
        items.add("复制" to {
            dismissSelectionMenu()
            copyFlowSelection(a, b, mediaOnly)
        })
        items.add("分享" to {
            dismissSelectionMenu()
            shareFlowSelection(a, b, mediaOnly)
        })
        if (mediaOnly != null) {
            items.add("改尺寸" to {
                dismissSelectionMenu()
                editor.selectElement(mediaOnly)
                showElementDialog(mediaOnly)
            })
        }
        items.add("删除" to {
            dismissSelectionMenu()
            deleteFlowSelection(a, b)
        })
        showSelectionActionBar(items, editor.selectionScreenRect())
    }

    private fun showSelectionActionBar(
        items: List<Pair<String, () -> Unit>>,
        anchor: android.graphics.RectF?
    ) {
        dismissSelectionMenu()
        val ink = try { Themes.color(this, R.attr.cInk) } catch (_: Throwable) { android.graphics.Color.BLACK }
        val root = FrameLayout(this)
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = androidx.core.content.ContextCompat.getDrawable(this@FlowEditActivity, R.drawable.bg_card)
            setPadding(dp(5f), dp(3f), dp(5f), dp(3f))
            elevation = dp(8f).toFloat()
            isClickable = true
            setOnClickListener { }
        }
        for ((label, action) in items) {
            val btn = TextView(this).apply {
                text = label
                textSize = 13f
                gravity = Gravity.CENTER
                setTextColor(ink)
                setPadding(dp(11f), dp(8f), dp(11f), dp(8f))
                setOnClickListener { action() }
            }
            card.addView(btn, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ))
        }
        val cardLp = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT
        )
        root.addView(card, cardLp)
        var popup: android.widget.PopupWindow? = null
        root.isClickable = true
        root.setOnClickListener { popup?.dismiss() }
        popup = android.widget.PopupWindow(
            root,
            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
            false
        ).apply {
            isOutsideTouchable = false
            isClippingEnabled = false
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
        }
        selectionMenuPopup = popup
        popup.setOnDismissListener { if (selectionMenuPopup === popup) selectionMenuPopup = null }
        editor.post {
            val sw = resources.displayMetrics.widthPixels
            val sh = resources.displayMetrics.heightPixels
            val margin = dp(8f)
            card.measure(
                View.MeasureSpec.makeMeasureSpec((sw - margin * 2).coerceAtLeast(1), View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            val cw = card.measuredWidth
            val ch = card.measuredHeight
            val ax = anchor?.centerX() ?: (sw / 2f)
            val x = (ax - cw / 2f).toInt().coerceIn(margin, (sw - cw - margin).coerceAtLeast(margin))
            val yBelow = ((anchor?.bottom ?: (sh / 2f)) + dp(8f)).toInt()
            val yAbove = ((anchor?.top ?: (sh / 2f)) - ch - dp(8f)).toInt()
            var y = if (yBelow + ch <= sh - margin) yBelow else yAbove
            y = y.coerceIn(dp(26f), (sh - ch - margin).coerceAtLeast(dp(26f)))
            cardLp.leftMargin = x
            cardLp.topMargin = y
            card.layoutParams = cardLp
            try { popup.showAtLocation(editor, Gravity.NO_GRAVITY, 0, 0) } catch (_: Throwable) {}
        }
    }

    private fun mediaPathOf(e: FlowElementSpan): String? = when (e) {
        is RichImageSpan -> e.path
        is FlowVideoSpan -> e.path
        is FlowGifSpan -> e.path
        else -> null
    }

    private fun mediaMimeOf(e: FlowElementSpan, path: String): String {
        val ext = path.substringAfterLast('.', "").lowercase()
        return when {
            e is FlowVideoSpan -> when (ext) {
                "webm" -> "video/webm"
                "mkv" -> "video/x-matroska"
                "3gp" -> "video/3gpp"
                else -> "video/mp4"
            }
            e is FlowGifSpan -> when (ext) {
                "webp" -> "image/webp"
                "png" -> "image/apng"
                else -> "image/gif"
            }
            else -> "image/png"
        }
    }

    private fun copyMediaToShareCache(e: FlowElementSpan, path: String): java.io.File? {
        val src = java.io.File(path)
        if (!src.exists() || src.length() <= 0L) return null
        val ext = src.extension.ifBlank { "bin" }
        val out = java.io.File(cacheDir, "share_media_" + System.currentTimeMillis() + "." + ext)
        try {
            src.inputStream().use { ins -> out.outputStream().use { os -> ins.copyTo(os) } }
            return out
        } catch (_: Throwable) {
            return null
        }
    }

    private fun flowSelectionPlainText(a: Int, b: Int): String {
        val t = editor.text ?: return ""
        val s = a.coerceIn(0, t.length)
        val e = b.coerceIn(s, t.length)
        val sb = StringBuilder()
        var i = s
        while (i < e) {
            val ch = t[i]
            if (ch == Doc.PH) {
                val spans = t.getSpans(i, (i + 1).coerceAtMost(t.length), FlowElementSpan::class.java)
                val el = spans.firstOrNull { t.getSpanStart(it) <= i && i < t.getSpanEnd(it) }
                sb.append(when (el) {
                    is FlowVideoSpan -> "［视频］"
                    is FlowGifSpan -> "［动图］"
                    is RichImageSpan -> "［图片］"
                    else -> "［媒体］"
                })
                i = if (el != null) t.getSpanEnd(el).coerceAtLeast(i + 1) else i + 1
                continue
            }
            if (ch == RichText.FOLD_MARK) {
                sb.append("［折叠］")
            } else if (ch == RichText.MATH_MARK) {
                val m = t.getSpans(i, i + 1, MathSpan::class.java).firstOrNull()
                sb.append(if (m != null) "$" + m.latex + "$" else "［公式］")
            } else if (ch == FlowLayout.PAGE_BREAK) {
                sb.append("\n\n")
            } else if (ch != Doc.PH) {
                sb.append(ch)
            }
            i++
        }
        return sb.toString()
    }

    private fun copyFlowSelection(a: Int, b: Int, mediaOnly: FlowElementSpan?) {
        try {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            if (mediaOnly != null) {
                val path = mediaPathOf(mediaOnly) ?: run {
                    Toast.makeText(this, "没有可复制的媒体文件", Toast.LENGTH_SHORT).show()
                    return
                }
                val cacheFile = copyMediaToShareCache(mediaOnly, path) ?: run {
                    Toast.makeText(this, "媒体文件不存在", Toast.LENGTH_SHORT).show()
                    return
                }
                val uri = androidx.core.content.FileProvider.getUriForFile(
                    this, "com.sideroca.shinian.files", cacheFile
                )
                val clip = android.content.ClipData.newUri(contentResolver, "拾念媒体", uri)
                clip.addItem(android.content.ClipData.Item(path))
                cm.setPrimaryClip(clip)
                Toast.makeText(this, "已复制媒体", Toast.LENGTH_SHORT).show()
            } else {
                val text = flowSelectionPlainText(a, b)
                if (text.isEmpty()) {
                    Toast.makeText(this, "选区没有可复制文字", Toast.LENGTH_SHORT).show()
                    return
                }
                cm.setPrimaryClip(android.content.ClipData.newPlainText("拾念", text))
                Toast.makeText(this, "已复制", Toast.LENGTH_SHORT).show()
            }
        } catch (e: Throwable) {
            Logs.e("FlowEditActivity", e, "复制失败")
            Toast.makeText(this, "复制失败", Toast.LENGTH_SHORT).show()
        }
    }

    private fun shareFlowSelection(a: Int, b: Int, mediaOnly: FlowElementSpan?) {
        try {
            if (mediaOnly != null) {
                val path = mediaPathOf(mediaOnly)
                if (path == null) {
                    Toast.makeText(this, "没有可分享的媒体文件", Toast.LENGTH_SHORT).show()
                    return
                }
                val cacheFile = copyMediaToShareCache(mediaOnly, path) ?: run {
                    Toast.makeText(this, "媒体文件不存在", Toast.LENGTH_SHORT).show()
                    return
                }
                val uri = androidx.core.content.FileProvider.getUriForFile(
                    this, "com.sideroca.shinian.files", cacheFile
                )
                val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                    type = mediaMimeOf(mediaOnly, path)
                    putExtra(android.content.Intent.EXTRA_STREAM, uri)
                    clipData = android.content.ClipData.newUri(contentResolver, "拾念媒体", uri)
                    addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                startActivity(android.content.Intent.createChooser(intent, "分享媒体"))
            } else {
                val text = flowSelectionPlainText(a, b)
                if (text.isEmpty()) {
                    Toast.makeText(this, "选区没有可分享内容", Toast.LENGTH_SHORT).show()
                    return
                }
                val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(android.content.Intent.EXTRA_TEXT, text)
                }
                startActivity(android.content.Intent.createChooser(intent, "分享"))
            }
        } catch (e: Throwable) {
            Logs.e("FlowEditActivity", e, "分享失败")
            Toast.makeText(this, "分享失败", Toast.LENGTH_SHORT).show()
        }
    }

    private fun deleteFlowSelection(a: Int, b: Int) {
        val t = editor.text ?: return
        val s = a.coerceIn(0, t.length)
        val e = b.coerceIn(s, t.length)
        if (e <= s) return
        try {
            t.getSpans(s, e, FlowGifSpan::class.java).forEach { it.stop() }
        } catch (_: Throwable) {}
        try { t.delete(s, e) } catch (_: Throwable) {}
        editor.clearElementSelection()
        editor.refreshFlowLayout()
        scheduleSave()
    }

    private fun takeSnapshot(): Snapshot? {
        val t = editor.text ?: return null
        val s = editor.selectionStart.coerceIn(0, t.length)
        val e = editor.selectionEnd.coerceIn(0, t.length)
        val states = ArrayList<MediaState>()
        try {
            for (m in t.getSpans(0, t.length, FlowElementSpan::class.java)) {
                states.add(MediaState(m, m.flowWidthPx(), m.flowMode()))
            }
        } catch (_: Throwable) {}
        return Snapshot(android.text.SpannableStringBuilder(t), minOf(s, e), maxOf(s, e), states)
    }

    private fun pushUndo(snap: Snapshot) {
        undoStack.addLast(snap)
        while (undoStack.size > 80) undoStack.removeFirst()
        redoStack.clear()
    }

    private fun withUndo(block: () -> Unit) {
        if (!restoring) takeSnapshot()?.let { pushUndo(it) }
        block()
    }

    private fun restoreSnapshot(snap: Snapshot) {
        restoring = true
        try {
            val t = android.text.SpannableStringBuilder(snap.text)
            editor.suppressBurnFx = true
            editor.setText(t)
            editor.suppressBurnFx = false
            val a = snap.selStart.coerceIn(0, t.length)
            val b = snap.selEnd.coerceIn(0, t.length)
            for (ms in snap.mediaStates) {
                try {
                    ms.span.flowSetWidthPx(ms.widthPx)
                    ms.span.flowSetMode(ms.mode)
                } catch (_: Throwable) {}
            }
            editor.setSelection(a, b)
            editor.refreshFlowLayout()
            editor.bindMediaHosts()
            editor.post { editor.revealSelection() }
        } finally {
            restoring = false
        }
        scheduleSave()
    }

    private fun undo() {
        val snap = undoStack.removeLastOrNull() ?: return
        takeSnapshot()?.let { redoStack.addLast(it) }
        restoreSnapshot(snap)
    }

    private fun redo() {
        val snap = redoStack.removeLastOrNull() ?: return
        takeSnapshot()?.let { undoStack.addLast(it) }
        restoreSnapshot(snap)
    }

    private fun mediaSpecs(pageIdx: Int, scrollY: Int, vw: Int, vh: Int, onlyVideo: Boolean): List<LiveMediaSpec> {
        val out = ArrayList<LiveMediaSpec>()
        for (mr in editor.mediaRectsInViewport(pageIdx, scrollY, vw, vh)) {
            if (onlyVideo && mr.kind != "video") continue
            val kind = if (mr.kind == "video") LIVE_KIND_VIDEO else LIVE_KIND_GIF
            out.add(
                LiveMediaSpec(
                    kind = kind,
                    path = mr.path,
                    elL = mr.rect.left, elT = mr.rect.top, elR = mr.rect.right, elB = mr.rect.bottom,
                    clL = mr.clip.left, clT = mr.clip.top, clR = mr.clip.right, clB = mr.clip.bottom,
                    mediaW = mr.mediaW, mediaH = mr.mediaH,
                    loop = true, volume = 0f, rotation = mr.rotation,
                    bufferW = mr.bufferW, bufferH = mr.bufferH
                )
            )
        }
        return out
    }

    private fun updateRestMedia() {
        if (!::magic.isInitialized || !::editor.isInitialized || pageTurning) return
        val vw = scrollView.width
        val vh = scrollView.height
        if (vw <= 0 || vh <= 0) return
        try {
            magic.setRestMedia(mediaSpecs(editor.visiblePage, scrollView.scrollY, vw, vh, onlyVideo = true))
        } catch (_: Throwable) {}
    }

    private fun turnPage(next: Boolean) {
        if (pageTurning) return
        val count = editor.pageCount()
        val cur = editor.visiblePage.coerceIn(0, count - 1)
        val target = if (next) (cur + 1).coerceAtMost(count - 1) else (cur - 1).coerceAtLeast(0)
        if (target == cur) return
        val vw = scrollView.width
        val vh = scrollView.height
        val oldScroll = scrollView.scrollY
        val oldContent = if (vw > 0 && vh > 0) editor.capturePageViewport(cur, oldScroll, vw, vh) else null
        val newContent = if (vw > 0 && vh > 0) editor.capturePageViewport(target, 0, vw, vh) else null
        if (oldContent == null || newContent == null) {
            editor.setVisiblePage(target)
            editor.post { scrollView.scrollTo(0, 0) }
            return
        }
        try {
            val paper = try { Settings.paperColor("note") } catch (_: Throwable) { 0xFFFBF8F0.toInt() }
            val scrimPct = try { Settings.noteScrim(noteId) } catch (_: Throwable) { 0 }
            val scrimColor = PagePaperBaker.scrimArgb(paper, scrimPct)
            val bgDrawable = if (::bgImage.isInitialized && bgImage.visibility == View.VISIBLE) bgImage.drawable else null
            var bgFrame: android.graphics.Bitmap? = null
            if (::bgVideo.isInitialized && bgVideo.visibility == View.VISIBLE) {
                try { bgFrame = bgVideo.getBitmap(vw, vh) } catch (_: Throwable) {}
            }
            val oldPage = PagePaperBaker.bake(oldContent, vw, vh, paper, scrimColor, bgDrawable, bgFrame)
            val newPage = PagePaperBaker.bake(newContent, vw, vh, paper, scrimColor, bgDrawable, bgFrame)
            val oldLive = mediaSpecs(cur, oldScroll, vw, vh, onlyVideo = false)
            val newLive = mediaSpecs(target, 0, vw, vh, onlyVideo = false)
            try { oldContent.recycle() } catch (_: Throwable) {}
            try { newContent.recycle() } catch (_: Throwable) {}
            pendingTargetPage = target
            pageTurning = true
            editor.visibility = View.INVISIBLE
            magic.beginTurn(TurnSpec(oldPage, newPage, next, oldLive, newLive, 460L, paper))
        } catch (e: Throwable) {
            Logs.e("FlowEditActivity", e, "GL 翻页启动失败，回退直接切页")
            pendingTargetPage = -1
            pageTurning = false
            editor.visibility = View.VISIBLE
            editor.setVisiblePage(target)
            editor.post { scrollView.scrollTo(0, 0) }
        }
    }

    private fun insertPageBreak() {
        val t = editor.text ?: return
        val pos = editor.selectionStart.coerceIn(0, t.length)
        t.insert(pos, FlowLayout.PAGE_BREAK.toString())
        editor.setSelection((pos + 1).coerceAtMost(t.length))
        editor.refreshFlowLayout()
        editor.post { editor.revealSelection() }
        scheduleSave()
    }

    private fun showAlphaDialog() {
        val (a, b) = editor.selectedRange()
        if (a >= b) {
            Toast.makeText(this, "先选中要调透明度的文字", Toast.LENGTH_SHORT).show()
            return
        }
        fun dp(v: Float) = (v * d).toInt()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20f), dp(10f), dp(20f), dp(4f))
        }
        val label = TextView(this).apply {
            text = "不透明度：100%"
            setTextColor(Themes.color(this@FlowEditActivity, R.attr.cSub))
        }
        val seek = android.widget.SeekBar(this).apply { max = 255; progress = 255 }
        seek.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: android.widget.SeekBar?, progress: Int, fromUser: Boolean) {
                label.text = "不透明度：${(progress * 100 / 255)}%"
            }
            override fun onStartTrackingTouch(sb: android.widget.SeekBar?) {}
            override fun onStopTrackingTouch(sb: android.widget.SeekBar?) {}
        })
        box.addView(label)
        box.addView(seek)
        android.app.AlertDialog.Builder(this)
            .setTitle("文字透明度")
            .setView(box)
            .setPositiveButton("确定") { _, _ ->
                withUndo { editor.applySelectionAlpha(seek.progress) }
                scheduleSave()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun insertDivider() {
        val t = editor.text ?: return
        val pos = editor.selectionStart.coerceIn(0, t.length)
        var lineStart = pos
        while (lineStart > 0 && t[lineStart - 1] != '\n') lineStart--
        var lineEnd = pos
        while (lineEnd < t.length && t[lineEnd] != '\n') lineEnd++
        val line = t.subSequence(lineStart, lineEnd).toString()
        val ch = try { Settings.dividerChar() } catch (_: Throwable) { "─" }
        val contentW = (editor.width - editor.compoundPaddingLeft - editor.compoundPaddingRight)
            .coerceAtLeast(1).toFloat()
        val cols = DividerMath.fullCols(contentW, editor.baseFontPx * 0.95f).coerceIn(6, 80)
        val divider = ch.repeat(cols)
        if (line.isBlank()) {
            t.replace(lineStart, lineEnd, divider)
            editor.setSelection((lineStart + divider.length).coerceAtMost(t.length))
        } else {
            val ins = "\n" + divider + "\n"
            t.insert(pos, ins)
            editor.setSelection((pos + ins.length).coerceAtMost(t.length))
        }
        editor.refreshFlowLayout()
        scheduleSave()
    }

    private fun showParaGapDialog() {
        fun dp(v: Float) = (v * d).toInt()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20f), dp(10f), dp(20f), dp(4f))
        }
        val label = TextView(this).apply {
            text = "段落间距：${Settings.paraGap()}"
            setTextColor(Themes.color(this@FlowEditActivity, R.attr.cSub))
        }
        val seek = android.widget.SeekBar(this).apply {
            max = 90
            progress = (Settings.paraGap() - 10).coerceIn(0, 90)
        }
        var value = Settings.paraGap()
        seek.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: android.widget.SeekBar?, progress: Int, fromUser: Boolean) {
                value = progress + 10
                label.text = "段落间距：$value"
            }
            override fun onStartTrackingTouch(sb: android.widget.SeekBar?) {}
            override fun onStopTrackingTouch(sb: android.widget.SeekBar?) {}
        })
        box.addView(label)
        box.addView(seek)
        android.app.AlertDialog.Builder(this)
            .setTitle("段落间距（只影响回车/空行处）")
            .setView(box)
            .setPositiveButton("确定") { _, _ ->
                Settings.setParaGap(value)
                editor.applyParagraphGaps()
                editor.refreshFlowLayout()
                scheduleSave()
            }
            .setNeutralButton("恢复默认 50") { _, _ ->
                Settings.setParaGap(50)
                editor.applyParagraphGaps()
                editor.refreshFlowLayout()
                scheduleSave()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun showColorDialog() {
        val (a, b) = editor.selectedRange()
        if (a >= b) {
            Toast.makeText(this, "先选中要改字色的文字", Toast.LENGTH_SHORT).show()
            return
        }
        fun dp(v: Float) = (v * d).toInt()
        val grid = android.widget.GridLayout(this).apply {
            columnCount = 5
            setPadding(dp(16f), dp(12f), dp(16f), dp(8f))
        }
        val cLine = try { Themes.color(this, R.attr.cLine) } catch (_: Throwable) { 0xFFCCCCCC.toInt() }
        var dialogRef: android.app.AlertDialog? = null
        fun swatch(name: String, color: Int) {
            val v = TextView(this).apply {
                text = ""
                contentDescription = name
                val gd = android.graphics.drawable.GradientDrawable().apply {
                    shape = android.graphics.drawable.GradientDrawable.OVAL
                    setColor(color)
                    setStroke(dp(1f), cLine)
                }
                background = gd
                setOnClickListener {
                    withUndo { editor.applySelectionColor(color) }
                    scheduleSave()
                    Toast.makeText(this@FlowEditActivity, "字色：$name", Toast.LENGTH_SHORT).show()
                    dialogRef?.dismiss()
                }
            }
            val lp = android.widget.GridLayout.LayoutParams().apply {
                width = dp(40f); height = dp(40f)
                marginEnd = dp(10f); bottomMargin = dp(10f)
            }
            grid.addView(v, lp)
        }
        TextPalette.DISTINCT.forEach { name ->
            val c = TextPalette.colorOf(name) ?: return@forEach
            swatch(name, c)
        }
        TextPalette.COLORS.forEach { (name, c) -> swatch(name, c) }
        val scroll = android.widget.ScrollView(this).apply { addView(grid) }
        val builder = android.app.AlertDialog.Builder(this)
            .setTitle("选择字色")
            .setView(scroll)
            .setNegativeButton("取消", null)
            .setNeutralButton("恢复默认", null)
        val dlg = builder.create()
        dialogRef = dlg
        dlg.setOnShowListener {
            dlg.getButton(android.app.AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                withUndo { editor.applySelectionColor(0) }
                scheduleSave()
                dlg.dismiss()
            }
        }
        dlg.show()
    }

    private fun scheduleMathRenders() {
        val t = editor.text ?: return
        if (t.isEmpty()) return
        val color = try { Themes.color(this, R.attr.cInk) } catch (_: Throwable) { android.graphics.Color.BLACK }
        val fs = editor.baseFontPx
        for (s in t.getSpans(0, t.length, MathSpan::class.java)) {
            if (s.queued) continue
            if (s.bitmap != null && s.renderedColor == color) continue
            s.queued = true
            mathRenderer.render(s.latex, s.display, color, fs) { bmp, err ->
                s.queued = false
                s.bitmap = bmp
                s.error = err
                s.renderedColor = color
                if (::editor.isInitialized) {
                    editor.refreshFlowLayout()
                    scheduleSave()
                    editor.post { scheduleMathRenders() }
                }
            }
        }
    }

    private fun handleReplacementTap(span: android.text.style.ReplacementSpan) {
        when (span) {
            is FoldSpan -> showFoldDialog(span)
            is MathSpan -> showFormulaDialog(span)
        }
    }

    private fun showFoldDialog(fold: FoldSpan) {
        val input = android.widget.EditText(this).apply {
            hint = "折叠标题（可留空）"
            setText(fold.title)
            setTextColor(Themes.color(this@FlowEditActivity, R.attr.cInk))
            setHintTextColor(Themes.color(this@FlowEditActivity, R.attr.cSub))
            setPadding(dp(8f), dp(8f), dp(8f), dp(8f))
        }
        val dlg = android.app.AlertDialog.Builder(this)
            .setTitle("折叠内容")
            .setView(input)
            .setPositiveButton("保存标题") { _, _ ->
                fold.title = input.text.toString()
                editor.refreshFlowLayout()
                scheduleSave()
            }
            .setNeutralButton("展开", null)
            .setNegativeButton("取消", null)
            .create()
        dlg.setOnShowListener {
            dlg.getButton(android.app.AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                val t = editor.text ?: return@setOnClickListener
                val start = t.getSpanStart(fold)
                val end = t.getSpanEnd(fold)
                if (start >= 0 && end > start) {
                    val hidden = android.text.SpannableStringBuilder(fold.hidden)
                    t.removeSpan(fold)
                    t.replace(start, end, hidden)
                    editor.refreshFlowLayout()
                    scheduleSave()
                }
                dlg.dismiss()
            }
        }
        dlg.show()
    }

    private fun foldSelection() {
        val t = editor.text ?: return
        val (a, b) = editor.selectedRange()
        if (b <= a) {
            Toast.makeText(this, "先选中要折叠的内容", Toast.LENGTH_SHORT).show()
            return
        }
        if (b - a < 2) {
            Toast.makeText(this, "选中内容太短", Toast.LENGTH_SHORT).show()
            return
        }
        val hidden = android.text.SpannableStringBuilder(t.subSequence(a, b))
        t.replace(a, b, RichText.FOLD_MARK.toString())
        val fold = FoldSpan(hidden, d, "")
        t.setSpan(fold, a, a + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        editor.setSelection((a + 1).coerceAtMost(t.length))
        editor.refreshFlowLayout()
        scheduleSave()
    }

    private fun showFormulaDialog(editSpan: MathSpan?) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16f), dp(8f), dp(16f), dp(4f))
        }
        val input = android.widget.EditText(this).apply {
            hint = "输入 LaTeX，例如 \\frac{a}{b}、E=mc^2"
            setText(editSpan?.latex ?: "")
            setSelection(text.length)
            textSize = 14f
            minLines = 3
            gravity = Gravity.TOP or Gravity.START
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setTextColor(Themes.color(this@FlowEditActivity, R.attr.cInk))
            setHintTextColor(Themes.color(this@FlowEditActivity, R.attr.cSub))
            setBackgroundResource(R.drawable.bg_btn_line)
            typeface = android.graphics.Typeface.MONOSPACE
        }
        val displayCb = android.widget.CheckBox(this).apply {
            text = "独立公式（居中独占一行）"
            textSize = 12.5f
            isChecked = editSpan?.display ?: false
            setTextColor(Themes.color(this@FlowEditActivity, R.attr.cInk))
        }
        val status = TextView(this).apply {
            text = "离线 KaTeX；输入停止约 0.3 秒后预览"
            textSize = 11f
            setTextColor(Themes.color(this@FlowEditActivity, R.attr.cSub))
        }
        box.addView(input)
        box.addView(displayCb)
        box.addView(status)

        val handler = Handler(Looper.getMainLooper())
        var runnable: Runnable? = null
        var dlgRef: android.app.AlertDialog? = null
        fun requestPreview() {
            runnable?.let { handler.removeCallbacks(it) }
            val r = Runnable {
                val tex = input.text.toString().trim()
                if (tex.isEmpty()) { status.text = "输入 LaTeX 后显示预览"; return@Runnable }
                val color = try { Themes.color(this, R.attr.cInk) } catch (_: Throwable) { android.graphics.Color.BLACK }
                mathRenderer.render(tex, displayCb.isChecked, color, editor.baseFontPx) { _, err ->
                    if (dlgRef?.isShowing != true) return@render
                    status.text = if (err != null) "⚠ " + err else "预览渲染完成"
                }
            }
            runnable = r
            handler.postDelayed(r, 320L)
        }
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) { requestPreview() }
        })
        displayCb.setOnCheckedChangeListener { _, _ -> requestPreview() }

        val b = android.app.AlertDialog.Builder(this)
            .setTitle(if (editSpan == null) "插入公式" else "编辑公式")
            .setView(android.widget.ScrollView(this).apply { addView(box) })
            .setPositiveButton(if (editSpan == null) "插入" else "保存") { _, _ ->
                val tex = input.text.toString().trim()
                if (tex.isEmpty()) {
                    Toast.makeText(this, "请先输入 LaTeX 公式", Toast.LENGTH_SHORT).show()
                } else {
                    applyFormula(editSpan, tex, displayCb.isChecked)
                }
            }
            .setNegativeButton("取消", null)
        if (editSpan != null) b.setNeutralButton("删除") { _, _ -> deleteFormula(editSpan) }
        val dlg = b.create()
        dlgRef = dlg
        dlg.setOnDismissListener { handler.removeCallbacksAndMessages(null) }
        dlg.show()
    }

    private fun applyFormula(editSpan: MathSpan?, latex: String, display: Boolean) {
        val t = editor.text ?: return
        if (editSpan != null) {
            editSpan.latex = latex
            editSpan.display = display
            editSpan.bitmap = null
            editSpan.error = null
            editSpan.renderedColor = 0
            editSpan.queued = false
        } else {
            val pos = editor.selectionStart.coerceIn(0, t.length)
            t.insert(pos, RichText.MATH_MARK.toString())
            val ns = MathSpan(latex, display, d)
            t.setSpan(ns, pos, pos + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            editor.setSelection(pos + 1)
        }
        editor.refreshFlowLayout()
        scheduleMathRenders()
        scheduleSave()
    }

    private fun deleteFormula(span: MathSpan) {
        val t = editor.text ?: return
        val start = t.getSpanStart(span)
        val end = t.getSpanEnd(span)
        if (start >= 0 && end > start) {
            t.removeSpan(span)
            t.delete(start, end.coerceAtMost(t.length))
        }
        editor.refreshFlowLayout()
        scheduleSave()
    }

    private fun hasManualFontSize(t: CharSequence?): Boolean {
        if (t !is Spanned || t.isEmpty()) return false
        return t.getSpans(0, t.length, android.text.style.RelativeSizeSpan::class.java).isNotEmpty() ||
            t.getSpans(0, t.length, ParagraphSizeHintSpan::class.java).isNotEmpty()
    }

    private fun resolveBaseSize(contentJson: String): Float {
        val stored = Settings.noteFontBase(noteId)
        if (stored > 0f) return stored
        val parsed = RichText.fromJsonOrNull(this, contentJson, d)
        return if (!hasManualFontSize(parsed)) {
            Settings.noteFontSize()
        } else {
            15f
        }
    }

    private fun scheduleSave() {
        pendingSave?.let { saveHandler.removeCallbacks(it) }
        val r = Runnable { saveNow() }
        pendingSave = r
        saveHandler.postDelayed(r, 600L)
    }

    private fun saveNow() {
        pendingSave?.let { saveHandler.removeCallbacks(it) }
        pendingSave = null
        if (!::editor.isInitialized) return
        try {
            val cur = Repo.byId(noteId) ?: return
            val content = RichText.toJsonKeeping(editor.text ?: "", d, extraJson)
            val newTitle = if (::titleView.isInitialized) titleView.text.toString() else cur.title
            Repo.update(cur.copy(title = newTitle, content = content, wall = noteWall, updatedAt = System.currentTimeMillis()))
        } catch (t: Throwable) {
            Logs.e("FlowEditActivity", t, "自动保存失败")
        }
    }

    override fun onPause() {
        dismissSelectionMenu()
        try { if (::magic.isInitialized) magic.onPause() } catch (_: Throwable) {}
        hideHolePreview()
        if (wallVideoPath != null) VideoPlayback.setPlaying(backgroundOwner(), false)
        saveNow()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        try { if (::magic.isInitialized) magic.onResume() } catch (_: Throwable) {}
        if (::pageHost.isInitialized) pageHost.postDelayed({ updateRestMedia() }, 160L)
        if (wallVideoPath != null && java.io.File(wallVideoPath!!).exists()) {
            if (bgVideo.isAvailable) bindBackgroundVideoSurface()
            else bindBackgroundVideo(java.io.File(wallVideoPath!!))
        }
    }

    override fun onDestroy() {
        saveHandler.removeCallbacksAndMessages(null)
        try { if (::magic.isInitialized) { magic.listener = null; magic.shutdown() } } catch (_: Throwable) {}
        try { stopBackgroundVideo() } catch (_: Throwable) {}
        try { if (::mathRenderer.isInitialized) mathRenderer.destroy() } catch (_: Throwable) {}
        super.onDestroy()
    }
}

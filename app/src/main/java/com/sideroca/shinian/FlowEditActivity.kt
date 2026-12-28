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
import android.view.ViewConfiguration
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.net.Uri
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
class FlowEditActivity : AppCompatActivity(), AiEditorHost {

    private lateinit var editor: FlowEditorView
    private lateinit var titleView: android.widget.EditText
    private var metaView: TextView? = null
    private var noteId = -1L
    private var extraJson: org.json.JSONObject? = null
    private lateinit var note: Note
    private val d by lazy { resources.displayMetrics.density }
    private fun dp(v: Float) = (v * d).toInt()
    private val saveHandler = Handler(Looper.getMainLooper())
    private var pendingSave: Runnable? = null
    private var formatPanel: FlowFormatPanel? = null
    private var formatTools: List<FlowFormatPanel.Tool> = emptyList()
    private lateinit var mathRenderer: MathRenderer
    private data class MediaState(
        val span: FlowElementSpan,
        val widthPx: Float,
        val mode: String,
        val hasPos: Boolean,
        val x: Float,
        val y: Float,
        val shape: String,
        val shapeRadius: Float
    )
    private data class EditState(
        val noteId: Long,
        val undo: List<Snapshot>,
        val redo: List<Snapshot>,
        val selStart: Int,
        val selEnd: Int,
        val scrollY: Int,
        val visiblePage: Int,
        val restPaused: Boolean
    )
    private data class Snapshot(
        val text: android.text.SpannableStringBuilder,
        val selStart: Int,
        val selEnd: Int,
        val mediaStates: List<MediaState> = emptyList(),
        val title: String = ""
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
    private var bgStableWidth = 0
    private var bgStableHeight = 0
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
    private lateinit var soundOverlay: VideoSoundOverlayView
    private val soundEnabledPaths = HashSet<String>()
    private var pendingTargetPage = -1
    private var selectionMenuPopup: android.widget.PopupWindow? = null
    private var selectionActionBar: LinearLayout? = null
    private var restVideoPaused = false
    private var restoredState: EditState? = null
    private var fullscreenVideo: VideoFullscreenDialog? = null
    private var lookBar: LookBar? = null
    private val lastFolds = HashMap<FoldSpan, Int>()
    private var foldFixing = false
    private var openedId = -1L
    private var openedTitle: String? = null
    private var openedContent: String? = null
    private var pendingTitleSnapshot: Snapshot? = null
    private var autoPaperBmp: android.graphics.Bitmap? = null
    private var autoPaperKey: String = ""
    private val wallVisualPicker = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? -> if (uri != null) handlePickedWall(uri) }
    private val noteVideoCropResult = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) { res ->
        if (res.resultCode == RESULT_OK) {
            val i = res.data
            Settings.setNoteDynCrop(
                noteId,
                i?.getFloatExtra("focusX", 0.5f) ?: 0.5f,
                i?.getFloatExtra("focusY", 0.5f) ?: 0.5f,
                i?.getFloatExtra("zoom", 1f) ?: 1f
            )
            applyBackground()
        }
    }
    private val wallPicker = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) setWallpaperFromUri(uri)
    }
    private val noteWallCropResult = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) { res ->
        if (res.resultCode == RESULT_OK) {
            noteWall = "custom"
            applyBackground()
            saveNow()
            lookBar?.rebuild()
            Toast.makeText(this, "本笔记壁纸已取景设置", Toast.LENGTH_SHORT).show()
        }
    }
    private val imagePicker = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) insertImage(uri)
    }
    private val audioPicker = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) insertAudio(uri)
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
        (lastCustomNonConfigurationInstance as? EditState)?.let {
            if (it.noteId == noteId) restoredState = it
        }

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
        // 键盘 adjustResize 会压扁 rootOuter：背景三件套固定为初始满屏尺寸（仅宽度变化/旋转时重置），
        // 这样呼出键盘时静态壁纸/视频不会被重新 CENTER_CROP 导致“往上动”。
        rootOuter.addOnLayoutChangeListener { _, l, t, r, b, _, _, _, _ ->
            val w = r - l; val h = b - t
            if (w > 0 && h > 0) {
                var changed = false
                if (w != bgStableWidth) {
                    bgStableWidth = w
                    bgStableHeight = h
                    changed = true
                } else if (h > bgStableHeight) {
                    bgStableHeight = h
                    changed = true
                }
                if (changed && bgStableHeight > 0) {
                    fun fix(v: View) {
                        val lp = v.layoutParams ?: return
                        if (lp.height != bgStableHeight) {
                            lp.height = bgStableHeight
                            v.layoutParams = lp
                        }
                    }
                    try { if (::bgImage.isInitialized) fix(bgImage) } catch (_: Throwable) {}
                    try { if (::bgVideo.isInitialized) fix(bgVideo) } catch (_: Throwable) {}
                    try { if (::bgScrim.isInitialized) fix(bgScrim) } catch (_: Throwable) {}
                }
            }
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
        }
        rootOuter.addView(root, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ))

        // 顶栏按旧编辑器布局：返回 / 撤销 / 重做 … 外观 / 分享 / ✓（标题移到下方固定标题区）
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6f), dp(6f), dp(6f), dp(6f))
        }
        val back = TextView(this).apply {
            text = "‹ 返回"
            textSize = 14f
            setTextColor(ink)
            setPadding(dp(8f), dp(8f), dp(8f), dp(8f))
            setOnClickListener { saveNow(); finish() }
        }
        bar.addView(back)
        val topUndo = android.widget.ImageView(this).apply {
            setImageResource(R.drawable.ic_undo)
            setColorFilter(ink)
            setPadding(dp(8f), dp(8f), dp(8f), dp(8f))
            contentDescription = "撤销"
            setOnClickListener { undo(); formatPanel?.refreshStates() }
        }
        bar.addView(topUndo, LinearLayout.LayoutParams(dp(40f), dp(40f)))
        val topRedo = android.widget.ImageView(this).apply {
            setImageResource(R.drawable.ic_redo)
            setColorFilter(ink)
            setPadding(dp(8f), dp(8f), dp(8f), dp(8f))
            contentDescription = "重做"
            setOnClickListener { redo(); formatPanel?.refreshStates() }
        }
        bar.addView(topRedo, LinearLayout.LayoutParams(dp(40f), dp(40f)))
        bar.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        val appear = TextView(this).apply {
            text = "外观"
            textSize = 14f
            setTextColor(ink)
            setPadding(dp(10f), dp(6f), dp(10f), dp(6f))
            setOnClickListener { showAppearanceDialog() }
        }
        bar.addView(appear)
        val shareBtn = TextView(this).apply {
            text = "分享"
            textSize = 14f
            setTextColor(ink)
            setPadding(dp(10f), dp(6f), dp(10f), dp(6f))
            setOnClickListener { showShareDialog() }
        }
        bar.addView(shareBtn)
        // 顶栏不再放「完成」按钮：返回会自动保存并退出
        root.addView(bar)

        // 旧编辑器标题区：文件夹胶囊 + 大号衬线标题 + 日期字数
        val folderChip = TextView(this).apply {
            text = n.folder.ifBlank { "未分类" }
            textSize = 12f
            setTextColor(ink)
            background = androidx.core.content.ContextCompat.getDrawable(this@FlowEditActivity, R.drawable.bg_badge)
            setPadding(dp(10f), dp(4f), dp(10f), dp(4f))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { leftMargin = dp(20f); topMargin = dp(4f) }
        }
        root.addView(folderChip)
        titleView = android.widget.EditText(this).apply {
            setText(n.title)
            textSize = 23f
            typeface = android.graphics.Typeface.create("serif", android.graphics.Typeface.BOLD)
            letterSpacing = 0.02f
            setTextColor(ink)
            setHintTextColor(sub)
            hint = "标题"
            maxLines = 2
            inputType = android.text.InputType.TYPE_CLASS_TEXT
            background = null
            gravity = Gravity.TOP or Gravity.START
            setPadding(0, 0, 0, 0)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {
                    if (!restoring) pendingTitleSnapshot = takeSnapshot()
                }
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    if (!restoring) pendingTitleSnapshot?.let { pushUndo(it) }
                    pendingTitleSnapshot = null
                    scheduleSave()
                    formatPanel?.refreshStates()
                }
            })
        }
        root.addView(titleView, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { leftMargin = dp(20f); rightMargin = dp(20f); topMargin = dp(12f) })
        metaView = TextView(this).apply {
            textSize = 11f
            setTextColor(sub)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { leftMargin = dp(20f); topMargin = dp(2f) }
        }
        root.addView(metaView)

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            overScrollMode = android.view.View.OVER_SCROLL_IF_CONTENT_SCROLLS
        }
        scrollView = scroll
        editor = FlowEditorView(this).apply {
            setPadding(dp(20f), dp(10f), dp(20f), dp(24f))
            flowLineSpacingExtra = dp(Settings.flowLineSpacingExtraDp().toFloat()).toFloat()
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
            setTextProgrammatic(loaded)
            setSelection(0)
            rebuildFolds()
            onElementTap = { el ->
                if (el is FlowVideoSpan) playVideoFullscreen(el) else showElementDialog(el)
            }
            onElementLongPress = { showElementDialog(it) }
            onElementResized = { el ->
                val tt = editor.text
                if (tt != null) MediaLayout.squeezeRightNeighbors(tt, el, editor.contentWidthForMedia(), dp(10f).toFloat(), dp(44f).toFloat())
                editor.refreshFlowLayout()
                scheduleSave()
            }
            onElementMoved = { _ ->
                editor.refreshFlowLayout()
                scheduleSave()
                pageHost.post { if (!pageTurning) updateRestMedia() }
            }
            onElementInteractionStart = {
                if (!restoring) takeSnapshot()?.let { pushUndo(it) }
            }
            onReplacementTap = { handleReplacementTap(it) }
            onReplacementArrowTap = { sp -> if (sp is FoldSpan) expandFold(sp) }
            onPageTurn = { next -> turnPage(next) }
            AudioNotePlayer.onStateChanged = {
                runOnUiThread { try { if (::editor.isInitialized) editor.invalidate() } catch (_: Throwable) {} }
            }
            onSelectionSettled = { showSelectionMenuForSelection() }
            onSelectionChangedCallback = {
                val (sa, sb) = editor.selectedRange()
                if (sa == sb) dismissSelectionMenu()
                else if (selectionActionBar?.visibility != View.VISIBLE) showSelectionMenuForSelection()
                formatPanel?.refreshStates()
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
                    if (!restoring && !foldFixing) pendingBeforeSnapshot = takeSnapshot()
                }
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    if (!restoring && !foldFixing) {
                        pendingBeforeSnapshot?.let { pushUndo(it) }
                    }
                    pendingBeforeSnapshot = null
                    guardFolds()
                    updateMetaText()
                    scheduleSave()
                    formatPanel?.refreshStates()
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
        // 底部旧式操作面板（单行格式栏 + 4×5 上滑抽屉；第二页放新工具）
        val panel = FlowFormatPanel(this)
        val toolListForApi = buildFlowFormatTools()
        formatTools = toolListForApi
        panel.onAnyDown = {
            // FlowEditorView 自己持有 Editable 选区，面板按钮不抢焦点；这里只保留接口给后续 ROM 兜底
        }
        // 打开/收起抽屉时保持键盘不关闭（用户要求）；让正文按可用高度让位即可
        panel.onRequestHideKeyboard = { }
        panel.setTools(toolListForApi)
        root.addView(panel, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(Settings.flowPanelBottomMarginDp().toFloat()) })
        formatPanel = panel
        // 固定大号选区操作条：有选区时替代底部格式栏，贴在底部（键盘弹出时自动顶在键盘上方）
        val selBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6f), dp(6f), dp(6f), dp(6f))
            elevation = dp(8f).toFloat()
            background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.RECTANGLE
                cornerRadius = dp(20f).toFloat()
                val baseCard = Themes.color(this@FlowEditActivity, R.attr.cCard)
                val op = try { Settings.cardOpacity(Settings.pageTarget(Settings.currentPage())).coerceIn(0, 100) } catch (_: Throwable) { 100 }
                setColor((baseCard and 0x00FFFFFF) or (((op * 255 / 100).coerceIn(0, 255)) shl 24))
            }
            visibility = View.GONE
        }
        root.addView(selBar, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            leftMargin = dp(8f); rightMargin = dp(8f)
            bottomMargin = dp(Settings.flowPanelBottomMarginDp().toFloat())
        })
        selectionActionBar = selBar
        editor.onContentTap = {
            val p = formatPanel
            if (p?.isDrawerOpen == true) {
                p.closeDrawer()
                true
            } else false
        }
        installTitlePanelTapClose(titleView)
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
                        if (restVideoPaused) magic.setRestPaused(true)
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
        soundOverlay = VideoSoundOverlayView(this).apply {
            onLongPressSound = { path ->
                try {
                    val tx = editor.text
                    val span = tx?.getSpans(0, tx.length, FlowVideoSpan::class.java)
                        ?.firstOrNull { it.path == path }
                    if (span != null) showElementDialog(span)
                } catch (_: Throwable) {}
            }
            onToggleSound = { path ->
                val on = !soundEnabledPaths.contains(path)
                if (on) soundEnabledPaths.add(path) else soundEnabledPaths.remove(path)
                InlineVideoSound.setEnabled(path, on)
                Logs.w("VideoSound", "正文视频声音: ${if (on) "开" else "关"} path=$path")
                updateRestMedia()
            }
        }
        pageHost.addView(soundOverlay, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ))
        // 滚动时同步更新 GL 视频层位置：不能再 pageHost.post 延后一帧，否则视频会落后文字再追上（上下滑动时“摇摆”）。
        scrollView.setOnScrollChangeListener { _, _, _, _, _ ->
            if (!pageTurning) updateRestMedia()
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
        // 壁纸/背景 edge-to-edge 铺满状态栏与导航栏；内容层用系统栏/IME insets 避让
        try {
            androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
            androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
                val bars = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars())
                val ime = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.ime())
                v.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom))
                insets
            }
            root.requestApplyInsets()
        } catch (_: Throwable) {}
        applyBackground()
        openedId = noteId
        openedTitle = note.title
        openedContent = note.content
        val retained = restoredState
        if (retained != null) {
            // 横屏/分屏等配置变化重建：恢复撤销栈、选区、滚动位置、当前页与页内播放状态
            undoStack.clear(); redoStack.clear()
            undoStack.addAll(retained.undo)
            redoStack.addAll(retained.redo)
            val len = editor.text?.length ?: 0
            editor.setSelection(retained.selStart.coerceIn(0, len), retained.selEnd.coerceIn(0, len))
            editor.setVisiblePage(retained.visiblePage)
            restVideoPaused = retained.restPaused
            val targetScroll = retained.scrollY
            scrollView.post { scrollView.scrollTo(0, targetScroll) }
        } else {
            // 跨进出撤销：把上次离开前的状态放到撤销栈底
            try {
                Settings.prevNoteContent(noteId)?.let { pc ->
                    val parsedPrev = RichText.fromJsonOrNull(this, pc, d)
                    val prevText = if (parsedPrev != null) SpannableStringBuilder(parsedPrev) else SpannableStringBuilder(RichText.rawText(pc))
                    val states = ArrayList<MediaState>()
                    for (m in prevText.getSpans(0, prevText.length, FlowElementSpan::class.java)) {
                        states.add(MediaState(
                    m, m.flowWidthPx(), m.flowMode(),
                    m.flowHasExplicitPlacement(), m.flowX(), m.flowY(),
                    m.flowShape(), m.flowShapeRadius()
                ))
                    }
                    undoStack.addLast(Snapshot(prevText, 0, 0, states, Settings.prevNoteTitle(noteId) ?: note.title))
                    Settings.setPrevNote(noteId, null, null)
                }
            } catch (e: Throwable) { Logs.w("FlowEditActivity", "读取上次撤销快照失败: ${e.message}") }
        }
        updateMetaText()
        pageHost.postDelayed({ updateRestMedia(); try { if (::magic.isInitialized) magic.enterRest() } catch (_: Throwable) {} }, 220L)
    }

    private fun hideKeyboard() {
        try {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            val token = when {
                ::editor.isInitialized -> editor.windowToken
                ::titleView.isInitialized -> titleView.windowToken
                else -> window.decorView.windowToken
            }
            imm.hideSoftInputFromWindow(token, 0)
        } catch (_: Throwable) {
        }
    }

    /** 面板抽屉打开时，单击标题 = 关闭抽屉，不弹键盘（沿用旧编辑器规则）。 */
    private fun installTitlePanelTapClose(title: android.widget.EditText) {
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        var downX = 0f
        var downY = 0f
        var moved = false
        title.setOnTouchListener { _, e ->
            val p = formatPanel
            if (p?.isDrawerOpen != true) return@setOnTouchListener false
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY; moved = false
                    true
                }
                android.view.MotionEvent.ACTION_MOVE -> {
                    if (kotlin.math.abs(e.rawX - downX) > slop ||
                        kotlin.math.abs(e.rawY - downY) > slop
                    ) moved = true
                    true
                }
                android.view.MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        hideKeyboard()
                        p.closeDrawer()
                    }
                    true
                }
                android.view.MotionEvent.ACTION_CANCEL -> true
                else -> false
            }
        }
    }

    private fun selectedStyleRange(): Pair<Int, Int> {
        val t = editor.text ?: return 0 to 0
        val (a, b) = editor.selectedRange()
        if (b <= a) return 0 to 0
        return a.coerceIn(0, t.length) to b.coerceIn(0, t.length)
    }

    private fun hasSelectedSpan(clazz: Class<*>): Boolean {
        val t = editor.text ?: return false
        val (a, b) = selectedStyleRange()
        if (b <= a) return false
        return t.getSpans(a, b, clazz).isNotEmpty()
    }

    private fun hasSelectedLegacyStyle(style: Int): Boolean {
        val t = editor.text ?: return false
        val (a, b) = selectedStyleRange()
        if (b <= a) return false
        return t.getSpans(a, b, android.text.style.StyleSpan::class.java)
            .any { it.style == style }
    }

    /** 构建底部面板的 26 个工具：前 20 个严格按旧 4×5 分组；后 6 个为新工具/历史顶栏工具。 */
    private fun buildFlowFormatTools(): List<FlowFormatPanel.Tool> {
        fun hasSel(): Boolean {
            val (a, b) = selectedStyleRange()
            return b > a
        }
        return listOf(
            FlowFormatPanel.Tool(
                "bold", "B",
                onClick = { withUndo { editor.toggleBold() }; scheduleSave() },
                onLongClick = { v -> showBoldWeightDialog(v) },
                isSelected = {
                    hasSelectedSpan(BoldSpan::class.java) ||
                        hasSelectedLegacyStyle(android.graphics.Typeface.BOLD)
                },
                longPressMs = 350L
            ),
            FlowFormatPanel.Tool(
                "italic", "I",
                onClick = { withUndo { editor.toggleItalic() }; scheduleSave() },
                onLongClick = { v -> showItalicDialog(v) },
                isSelected = {
                    hasSelectedSpan(ItalicSpan::class.java) ||
                        hasSelectedLegacyStyle(android.graphics.Typeface.ITALIC)
                }
            ),
            FlowFormatPanel.Tool(
                "underline", "U",
                onClick = { withUndo { editor.toggleUnderline() }; scheduleSave() },
                onLongClick = { v -> showUnderlineDialog(v) },
                isSelected = {
                    hasSelectedSpan(UnderlineGapSpan::class.java) ||
                        hasSelectedSpan(android.text.style.UnderlineSpan::class.java)
                }
            ),
            FlowFormatPanel.Tool(
                "strike", "S",
                onClick = { withUndo { editor.toggleStrike() }; scheduleSave() },
                onLongClick = { v -> showStrikeDialog(v) },
                isSelected = {
                    hasSelectedSpan(StrikeStyleSpan::class.java) ||
                        hasSelectedSpan(android.text.style.StrikethroughSpan::class.java)
                }
            ),
            FlowFormatPanel.Tool(
                "shadow", "阴影",
                onClick = { withUndo { editor.toggleShadow() }; scheduleSave() },
                onLongClick = { v -> showShadowDialog(v) },
                isSelected = { hasSelectedSpan(ShadowSpan::class.java) }
            ),
            FlowFormatPanel.Tool(
                "color", "字色",
                onClick = { showColorDialog() },
                isSelected = { hasSelectedSpan(TextColorSpan::class.java) }
            ),
            FlowFormatPanel.Tool(
                "alpha", "透明",
                onClick = { showAlphaDialog() },
                onLongClick = { v -> showNoteTextAlphaDialog(v) },
                isSelected = { hasSelectedSpan(TextAlphaSpan::class.java) }
            ),
            FlowFormatPanel.Tool(
                "size_down", "A-",
                onClick = { withUndo { editor.scaleSelectionSize(0.9f) }; scheduleSave() },
                onLongClick = { v -> showDefaultFontDialog(v) },
                longPressMs = 350L
            ),
            FlowFormatPanel.Tool(
                "size_up", "A+",
                onClick = { withUndo { editor.scaleSelectionSize(1.12f) }; scheduleSave() },
                onLongClick = { v -> showDefaultFontDialog(v) },
                longPressMs = 350L
            ),
            FlowFormatPanel.Tool(
                "quote", "引用",
                onClick = { withUndo { editor.toggleQuote() }; scheduleSave() },
                onLongClick = { v -> showQuoteDialog(v) },
                isSelected = { hasSelectedSpan(QuoteBarSpan::class.java) }
            ),
            FlowFormatPanel.Tool(
                "divider", "—",
                onClick = { insertDivider() },
                onLongClick = { v -> showDividerDialog(v) }
            ),
            FlowFormatPanel.Tool(
                "para_gap", "段距",
                onClick = { showParaGapDialog() },
                onLongClick = { v -> showParaGapDialog(v) }
            ),
            FlowFormatPanel.Tool(
                "indent", "缩进",
                onClick = {
                    val snap = takeSnapshot()
                    if (editor.indentParagraphs()) {
                        if (snap != null) pushUndo(snap)
                        scheduleSave()
                    } else Toast.makeText(this, "没有需要缩进的正文段落", Toast.LENGTH_SHORT).show()
                },
                onLongClick = { v -> showIndentDialog(v) }
            ),
            FlowFormatPanel.Tool(
                "paper", "纸底",
                onClick = { onPaperBackdropButton() },
                onLongClick = { v -> showPaperBackdropDialog(v) },
                isSelected = {
                    editor.hasPaperBackdropSelection() ||
                        (!hasSel() && try { Settings.notePaperBackdrop(noteId) } catch (_: Throwable) { false })
                },
                selectedLabel = "纸底✓"
            ),
            FlowFormatPanel.Tool(
                "cleanup", "清理",
                onClick = { showCleanupDialog() },
                onLongClick = { v -> showCleanupDialog(v) }
            ),
            FlowFormatPanel.Tool(
                "hole_preview", "黑洞",
                onClick = { toggleHolePreview() },
                onLongClick = { v -> showHoleOptionCard(v) },
                isSelected = { holeSummoned }
            ),
            FlowFormatPanel.Tool(
                "hole_eat", "吞噬",
                onClick = { eatSelectionWithHole() }
            ),
            FlowFormatPanel.Tool(
                "image", "插图",
                onClick = { imagePicker.launch("image/*") },
                onLongClick = { v -> showImageOptionDialog(v) }
            ),
            FlowFormatPanel.Tool(
                "fold", "折叠",
                onClick = { foldSelection() },
                onLongClick = { v -> showFoldOptionDialog(v) }
            ),
            FlowFormatPanel.Tool(
                "formula", "公式",
                onClick = { showFormulaDialog(null) }
            ),
            // 第二页：历史顶栏/新工具
            FlowFormatPanel.Tool(
                "undo", "↶",
                onClick = { undo() },
                isEnabled = { undoStack.isNotEmpty() }
            ),
            FlowFormatPanel.Tool(
                "redo", "↷",
                onClick = { redo() },
                isEnabled = { redoStack.isNotEmpty() }
            ),
            FlowFormatPanel.Tool(
                "new_page", "新页",
                onClick = { insertPageBreak() }
            ),
            FlowFormatPanel.Tool(
                "video", "视频",
                onClick = { videoPicker.launch("video/*") }
            ),
            FlowFormatPanel.Tool(
                "audio", "音频",
                onClick = { audioPicker.launch("audio/*") }
            ),
            FlowFormatPanel.Tool(
                "link", "跳转",
                onClick = { showNoteLinkPicker() }
            )
        )
    }

    private fun showHoleOptionCard(anchor: TextView) {
        val box = dialogBox()
        fun action(label: String, run: () -> Unit) {
            box.addView(TextView(this).apply {
                text = label
                textSize = 13.5f
                setPadding(dp(12f), dp(11f), dp(12f), dp(11f))
                setTextColor(try { Themes.color(this@FlowEditActivity, R.attr.cInk) } catch (_: Throwable) { android.graphics.Color.BLACK })
                background = androidx.core.content.ContextCompat.getDrawable(this@FlowEditActivity, R.drawable.bg_btn_line)
                setOnClickListener { run() }
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6f) })
        }
        action(if (holeSummoned) "收起黑洞预览" else "召唤黑洞预览") { toggleHolePreview() }
        action("吞噬当前选区") { eatSelectionWithHole() }
        action("黑洞样式 / 配色设置") { startActivity(android.content.Intent(this, CustomStyleActivity::class.java)) }
        showNonFocusCard(anchor, box)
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
        try { formatPanel?.refreshSurfaceColor() } catch (_: Throwable) {}
        formatPanel?.post { formatPanel?.refreshStates() }
    }

    private fun hideHolePreview() {
        if (::holePreview.isInitialized) {
            holePreview.hideHole()
        }
        holeSummoned = false
        formatPanel?.post { formatPanel?.refreshStates() }
    }

    private fun backgroundOwner(): String = "flowbg:$noteId"

    private fun isLandscapeWindow(): Boolean =
        resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE

    private fun applyBackground() {
        val bg = try { Settings.paperColor("note") } catch (_: Throwable) { 0xFFFBF8F0.toInt() }
        rootOuter.setBackgroundColor(bg)
        // 竖屏铺满裁切；横屏壁纸展示更多原图/动态图内容（完整显示，不再按竖屏窗口紧裁）
        if (::bgImage.isInitialized) {
            bgImage.scaleType = if (isLandscapeWindow()) ImageView.ScaleType.FIT_CENTER
            else ImageView.ScaleType.CENTER_CROP
        }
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
        applyEditorAlpha()
        try {
            if (::editor.isInitialized) {
                editor.paperBaseColor = bg
                editor.paperScrimPct = scrimPct
                editor.autoPaperEnabled = Settings.notePaperBackdrop(noteId)
                val wallFile = if (DynamicWall.kind(noteWall).isNotEmpty()) DynamicWall.noteFile(filesDir, noteWall, noteId)
                    else java.io.File(filesDir, "wallnote_$noteId.jpg")
                val key = noteWall + ":" + wallFile.length() + ":" + wallFile.lastModified()
                if (key != autoPaperKey) {
                    val old = autoPaperBmp
                    autoPaperBmp = captureWallBitmap(bg)
                    autoPaperKey = key
                    editor.paperWallBmp = autoPaperBmp
                    try { if (old != null && old !== autoPaperBmp) old.recycle() } catch (_: Throwable) {}
                }
            }
        } catch (_: Throwable) {}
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
        val srcKey = DynamicWall.sourceKey(java.io.File(path))
        // 从首页卡片进来且卡片视频与笔记背景视频是同一个文件：直接交接 MediaPlayer 会话，
        // 不重建播放器、不从头播放，进度/音频连续（卡片 owner = card:<id>）。
        if (wallVideoToken < 0) {
            try {
                if (VideoPlayback.handoff("card:$noteId", owner, path, srcKey)) {
                    Logs.w("FlowEditActivity", "首页卡片视频交接为笔记背景视频 owner=$owner")
                }
            } catch (_: Throwable) {}
        }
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
        }, srcKey)
        wallVideoToken = token
        VideoPlayback.setActiveAudio(owner)
        VideoPlayback.setPlaying(owner, true)
    }

    private fun applyBackgroundVideoMatrix() {
        if (!::bgVideo.isInitialized) return
        val vw = bgVideo.width
        val vh = bgVideo.height
        if (vw <= 0 || vh <= 0 || wallVideoW <= 0 || wallVideoH <= 0) return
        if (isLandscapeWindow()) {
            // 横屏展示更多：完整显示原视频；竖屏的取景 focus/zoom 保留不覆盖，转回竖屏恢复
            bgVideo.setTransform(DynamicWall.videoContainMatrix(vw, vh, wallVideoW, wallVideoH))
        } else {
            bgVideo.setTransform(
                DynamicWall.videoMatrix(
                    vw, vh, wallVideoW, wallVideoH,
                    Settings.noteDynCropZ(noteId), Settings.noteDynCropX(noteId), Settings.noteDynCropY(noteId)
                )
            )
        }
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
            val tmp = java.io.File(cacheDir, "flow_wall_src.jpg")
            contentResolver.openInputStream(uri)?.use { input ->
                tmp.outputStream().use { out -> input.copyTo(out) }
            } ?: run {
                Toast.makeText(this, "壁纸读取失败", Toast.LENGTH_SHORT).show()
                return
            }
            val outFile = java.io.File(filesDir, "wallnote_$noteId.jpg")
            // 静态壁纸先进入取景页（拖动/双指/滑条缩放 + 框外压暗 + 重置适配），确认后才保存
            try {
                noteWallCropResult.launch(
                    android.content.Intent(this, CropActivity::class.java)
                        .putExtra("src", tmp.absolutePath)
                        .putExtra("target", "note")
                        .putExtra("shape", "rect")
                        .putExtra("outPath", outFile.absolutePath)
                        .putExtra("deleteSrc", false)
                )
            } catch (_: Throwable) {
                // 兜底：旧直接保存
                val bmp = Settings.decodeUpright(tmp.absolutePath, 2560)
                if (bmp == null) { Toast.makeText(this, "壁纸读取失败", Toast.LENGTH_SHORT).show(); return }
                outFile.outputStream().use { out -> bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 95, out) }
                noteWall = "custom"; applyBackground(); saveNow(); lookBar?.rebuild()
            }
        } catch (e: Throwable) {
            Logs.e("FlowEditActivity", e, "设置笔记壁纸失败")
            Toast.makeText(this, "壁纸读取失败", Toast.LENGTH_SHORT).show()
        }
    }

    private fun handlePickedWall(uri: Uri) {
        val mime = contentResolver.getType(uri) ?: ""
        when {
            mime.startsWith("video/") -> setNoteDynamicWall(uri, "video")
            isAnimatedUri(uri) -> setNoteDynamicWall(uri, "gif")
            else -> setWallpaperFromUri(uri)
        }
    }

    private fun setNoteDynamicWall(uri: Uri, kind: String) {
        try {
            val w = DynamicWall.wallValue(kind)
            val dest = DynamicWall.noteFile(filesDir, w, noteId)
            stopBackgroundVideo()
            VideoPlayback.release(backgroundOwner(), null)
            VideoPlayback.release("card:$noteId", null)
            if (!DynamicWall.copyUri(this, uri, dest)) {
                Toast.makeText(this, "壁纸读取失败", Toast.LENGTH_SHORT).show()
                return
            }
            noteWall = w
            applyBackground()
            saveNow()
            lookBar?.rebuild()
            Toast.makeText(
                this,
                if (kind == "video") "已设置本笔记视频壁纸" else "已设置本笔记动态图壁纸",
                Toast.LENGTH_SHORT
            ).show()
            if (kind == "video") {
                noteVideoCropResult.launch(
                    android.content.Intent(this, VideoCropActivity::class.java)
                        .putExtra("video", dest.absolutePath)
                        .putExtra("aspect", DynamicWall.windowAspect(this))
                        .putExtra("focusX", Settings.noteDynCropX(noteId))
                        .putExtra("focusY", Settings.noteDynCropY(noteId))
                        .putExtra("zoom", Settings.noteDynCropZ(noteId))
                )
            }
        } catch (e: Throwable) {
            Logs.e("FlowEditActivity", e, "设置动态壁纸失败")
            Toast.makeText(this, "壁纸读取失败", Toast.LENGTH_SHORT).show()
        }
    }

    // ───────────────────────── 分享（文本 / 长图）─────────────────────────

    private fun showShareDialog() {
        android.app.AlertDialog.Builder(this)
            .setTitle("分享这篇笔记")
            .setItems(arrayOf("分享为文本", "生成长图并分享")) { _, w ->
                if (w == 0) shareFlowText() else shareFlowLongImage()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun shareFlowText() {
        try {
            val body = StringBuilder()
            val title = titleView.text.toString().trim()
            if (title.isNotEmpty()) body.append(title).append("\n\n")
            val t = editor.text
            body.append(if (t != null) flowSelectionPlainText(0, t.length) else "")
            val i = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(android.content.Intent.EXTRA_TEXT, body.toString())
            }
            startActivity(android.content.Intent.createChooser(i, "分享"))
        } catch (e: Throwable) {
            Logs.e("FlowEditActivity", e, "分享文本失败")
            Toast.makeText(this, "分享失败", Toast.LENGTH_SHORT).show()
        }
    }

    private fun shareFlowLongImage() {
        val t = editor.text ?: return
        try {
            val W = 1080
            val pad = dp(56f)
            val innerW = (W - pad * 2).coerceAtLeast(120)
            val contentW = (editor.width - editor.compoundPaddingLeft - editor.compoundPaddingRight).coerceAtLeast(1)
            val scale = innerW.toFloat() / contentW.toFloat()
            val ink = try { Themes.color(this, R.attr.cInk) } catch (_: Throwable) { android.graphics.Color.BLACK }
            val sub = try { Themes.color(this, R.attr.cSub) } catch (_: Throwable) { 0xFF888888.toInt() }
            val paper = try { Settings.paperColor("note") } catch (_: Throwable) { 0xFFFBF8F0.toInt() }
            val typeface = editor.typeface
            val basePaint = android.text.TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                this.color = ink
                this.typeface = typeface
                this.textSize = editor.baseFontPx
            }
            val measurer = AndroidFlowMeasurer(basePaint, editor.baseFontPx)
            val layout = FlowLayout(measurer)
            val res = layout.layout(
                t,
                FlowLayout.Config(contentW.toFloat(), editor.baseFontPx, editor.flowLineSpacing)
            )
            val painter = FlowTextPainter(basePaint, editor.baseFontPx)

            val titleTv = TextView(this).apply {
                text = titleView.text.toString().ifBlank { "无标题" }
                setTextColor(ink)
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, dp(28f).toFloat())
                setTypeface(android.graphics.Typeface.create(typeface, android.graphics.Typeface.BOLD))
                maxLines = 3
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
            val specW = View.MeasureSpec.makeMeasureSpec(innerW, View.MeasureSpec.EXACTLY)
            val specH = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            titleTv.measure(specW, specH)
            val headH = titleTv.measuredHeight
            val footH = dp(46f)
            val pageGap = dp(10f)
            val pages = res.pages
            var bodyH = 0f
            for (p in pages) bodyH += p.height * scale
            if (pages.size > 1) bodyH += pageGap * (pages.size - 1)
            var H = pad + headH + dp(20f) + bodyH.toInt() + dp(18f) + footH + pad
            val truncated = H > 16000
            if (truncated) H = 16000
            val bmp = android.graphics.Bitmap.createBitmap(W, H, android.graphics.Bitmap.Config.ARGB_8888)
            val c = android.graphics.Canvas(bmp)
            c.drawColor(paper)
            c.save()
            c.translate(pad.toFloat(), pad.toFloat())
            titleTv.layout(0, 0, innerW, headH)
            titleTv.draw(c)
            c.restore()
            var yPx = (pad + headH + dp(20f)).toFloat()
            for (p in pages) {
                val ph = p.height * scale
                if (yPx >= H - pad - footH) break
                c.save()
                c.translate(pad.toFloat(), yPx)
                c.scale(scale, scale)
                painter.drawPage(c, res, p)
                c.restore()
                yPx += ph + pageGap
            }
            val fp = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = sub
                textSize = dp(13f).toFloat()
                setTypeface(typeface)
            }
            val df = java.text.SimpleDateFormat("M月d日", java.util.Locale.CHINA)
            c.drawText(
                "拾念 · " + df.format(java.util.Date()),
                pad.toFloat(), (H - pad - footH + dp(30f)).toFloat(), fp
            )
            val f = java.io.File(cacheDir, "share_note_" + noteId + ".png")
            java.io.FileOutputStream(f).use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            val uri = androidx.core.content.FileProvider.getUriForFile(this, "com.sideroca.shinian.files", f)
            val i = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(android.content.Intent.EXTRA_STREAM, uri)
                addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(android.content.Intent.createChooser(i, "分享长图"))
            if (truncated) Toast.makeText(this, "内容较长，长图已截断（可分段分享）", Toast.LENGTH_SHORT).show()
        } catch (e: Throwable) {
            Logs.e("FlowEditActivity", e, "生成长图失败")
            Toast.makeText(this, "长图生成失败：${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    // ───────────────────────── 迁移：旧编辑器格式/外观工具 ─────────────────────────

    private fun tabLabel(parent: LinearLayout, text: String) {
        parent.addView(TextView(this).apply {
            this.text = text
            textSize = 12f
            setTextColor(try { Themes.color(this@FlowEditActivity, R.attr.cSub) } catch (_: Throwable) { 0xFF888888.toInt() })
            setPadding(0, dp(8f), 0, dp(2f))
        })
    }

    private fun addSliderRow(
        parent: LinearLayout,
        title: String,
        minV: Int,
        maxV: Int,
        value: Int,
        fmt: (Int) -> String = { it.toString() },
        onChange: (Int) -> Unit
    ): android.widget.SeekBar {
        val label = TextView(this).apply {
            text = "$title：${fmt(value)}"
            textSize = 12.5f
            setTextColor(try { Themes.color(this@FlowEditActivity, R.attr.cInk) } catch (_: Throwable) { android.graphics.Color.BLACK })
        }
        parent.addView(label)
        val seek = android.widget.SeekBar(this).apply {
            max = (maxV - minV).coerceAtLeast(1)
            progress = (value - minV).coerceIn(0, maxV - minV)
        }
        parent.addView(seek)
        seek.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: android.widget.SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                val v = minV + progress
                label.text = "$title：${fmt(v)}"
                onChange(v)
            }
            override fun onStartTrackingTouch(sb: android.widget.SeekBar?) {}
            override fun onStopTrackingTouch(sb: android.widget.SeekBar?) {}
        })
        return seek
    }

    private fun dialogBox(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(20f), dp(8f), dp(20f), dp(4f))
    }

    /** 长按工具卡：非焦点全屏透明 PopupWindow，键盘不收起、点外部关闭（延续旧编辑器手感）。 */
    private fun showNonFocusCard(anchor: View, content: LinearLayout, onDismiss: (() -> Unit)? = null): android.widget.PopupWindow? {
        val root = FrameLayout(this)
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = androidx.core.content.ContextCompat.getDrawable(this@FlowEditActivity, R.drawable.bg_card)
            elevation = dp(12f).toFloat()
            setPadding(dp(8f), dp(6f), dp(8f), dp(8f))
            isClickable = true
            setOnClickListener { }
        }
        val cardScroll = android.widget.ScrollView(this).apply {
            isFillViewport = false
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            addView(content, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ))
        }
        wrap.addView(cardScroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))
        val cardLp = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT
        )
        root.addView(wrap, cardLp)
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
            setOnDismissListener { onDismiss?.invoke() }
        }
        anchor.post {
            val sw = resources.displayMetrics.widthPixels
            val sh = resources.displayMetrics.heightPixels
            val margin = dp(8f)
            // 始终在屏幕可视区居中（键盘弹出时按键盘上方剩余区域居中，不再贴近长按按钮把卡片顶到屏幕最上方）
            var topIn = 0; var bottomIn = 0; var leftIn = 0; var rightIn = 0
            try {
                val wi = androidx.core.view.ViewCompat.getRootWindowInsets(anchor)
                if (wi != null) {
                    val sys = wi.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars())
                    val ime = wi.getInsets(androidx.core.view.WindowInsetsCompat.Type.ime())
                    topIn = sys.top; leftIn = sys.left; rightIn = sys.right
                    bottomIn = maxOf(sys.bottom, ime.bottom)
                }
            } catch (_: Throwable) {}
            val visTop = topIn
            val visBottom = (sh - bottomIn).coerceAtLeast(visTop + dp(80f))
            val visLeft = leftIn
            val visRight = (sw - rightIn).coerceAtLeast(visLeft + dp(80f))
            val visW = visRight - visLeft
            val visH = visBottom - visTop
            val w = dp(304f).coerceAtMost((visW - margin * 2).coerceAtLeast(dp(120f)))
            wrap.measure(
                View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            val maxH = (visH - margin * 2).coerceAtLeast(dp(100f)).coerceAtMost((sh * 0.72f).toInt())
            val measuredH = wrap.measuredHeight.coerceAtMost(maxH)
            cardLp.width = w
            cardLp.height = measuredH
            val cx = (visLeft + visRight) / 2
            val cy = (visTop + visBottom) / 2
            val x = (cx - w / 2).coerceIn(visLeft + margin, (visRight - w - margin).coerceAtLeast(visLeft + margin))
            val y = (cy - measuredH / 2).coerceIn(visTop + margin, (visBottom - measuredH - margin).coerceAtLeast(visTop + margin))
            cardLp.leftMargin = x
            cardLp.topMargin = y
            wrap.layoutParams = cardLp
            try { popup.showAtLocation(anchor, Gravity.NO_GRAVITY, 0, 0) } catch (_: Throwable) {}
        }
        return popup
    }

    private fun showSliderSettings(title: String, anchor: TextView? = null, build: (LinearLayout) -> Unit) {
        val box = dialogBox()
        build(box)
        if (anchor != null) {
            showNonFocusCard(anchor, box)
            return
        }
        android.app.AlertDialog.Builder(this)
            .setTitle(title)
            .setView(android.widget.ScrollView(this).apply { addView(box) })
            .setPositiveButton("完成", null)
            .setNegativeButton("关闭", null)
            .show()
    }

    private fun showColorPaletteDialog(title: String, onPick: (Int) -> Unit) {
        val box = dialogBox()
        val grid = android.widget.GridLayout(this).apply {
            columnCount = 5
            setPadding(dp(8f), dp(8f), dp(8f), dp(8f))
        }
        val dlgHolder = arrayOfNulls<android.app.AlertDialog>(1)
        fun swatch(c: Int, name: String) {
            val v = TextView(this).apply {
                text = ""
                contentDescription = name
                background = android.graphics.drawable.GradientDrawable().apply {
                    shape = android.graphics.drawable.GradientDrawable.OVAL
                    setColor(c)
                    setStroke(dp(1f), 0x55000000)
                }
                setOnClickListener {
                    onPick(c)
                    dlgHolder[0]?.dismiss()
                }
            }
            grid.addView(v, android.widget.GridLayout.LayoutParams().apply {
                width = dp(38f); height = dp(38f); marginEnd = dp(8f); bottomMargin = dp(8f)
            })
        }
        TextPalette.DISTINCT.forEach { name -> TextPalette.colorOf(name)?.let { swatch(it, name) } }
        TextPalette.COLORS.forEach { (name, c) -> swatch(c, name) }
        box.addView(android.widget.HorizontalScrollView(this).apply { addView(grid) })
        val dlg = android.app.AlertDialog.Builder(this)
            .setTitle(title)
            .setView(box)
            .setNeutralButton("默认颜色", null)
            .setNegativeButton("取消", null)
            .create()
        dlgHolder[0] = dlg
        dlg.setOnShowListener {
            dlg.getButton(android.app.AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                onPick(0)
                dlg.dismiss()
            }
        }
        dlg.show()
    }

    private fun showBoldWeightDialog(anchor: TextView? = null) {
        showSliderSettings("加粗力度（B 长按）", anchor) { box ->
            addSliderRow(box, "力度", 0, 160, (Settings.boldWeight() * 100).toInt(), { String.format("%.2f", it / 100f) }) { v ->
                val w = v / 100f
                Settings.setBoldWeight(w)
                editor.updateBoldWeight(w)
            }
        }
    }

    private fun showItalicDialog(anchor: TextView? = null) {
        showSliderSettings("斜体倾斜（I 长按）", anchor) { box ->
            addSliderRow(box, "倾斜", 0, 80, (Settings.italicSkew() * 100).toInt(), { String.format("%.2f", it / 100f) }) { v ->
                val s = v / 100f
                Settings.setItalicSkew(s)
                editor.updateItalicSkew(s)
            }
        }
    }

    private fun showUnderlineDialog(anchor: TextView? = null) {
        showSliderSettings("下划线（U 长按）", anchor) { box ->
            addSliderRow(box, "粗细", 5, 35, (Settings.underlineWidthDp() * 10).toInt(), { String.format("%.1f dp", it / 10f) }) { v ->
                Settings.setUnderlineWidthDp(v / 10f); editor.refreshFlowLayout()
            }
            addSliderRow(box, "离字距离", 5, 90, (Settings.underlineGapDp() * 10).toInt(), { String.format("%.1f dp", it / 10f) }) { v ->
                Settings.setUnderlineGapDp(v / 10f); editor.refreshFlowLayout()
            }
            val cb = android.widget.CheckBox(this).apply {
                text = "知乎风虚线"
                isChecked = Settings.underlineStyle() == 1
                setTextColor(try { Themes.color(this@FlowEditActivity, R.attr.cInk) } catch (_: Throwable) { android.graphics.Color.BLACK })
                setOnCheckedChangeListener { _, on -> Settings.setUnderlineStyle(if (on) 1 else 0); editor.refreshFlowLayout() }
            }
            box.addView(cb)
            box.addView(TextView(this).apply {
                text = "颜色：点击选择"; textSize = 12.5f
                setPadding(0, dp(8f), 0, dp(4f))
                setOnClickListener { showColorPaletteDialog("下划线颜色") { c -> Settings.setUnderlineColor(c); editor.refreshFlowLayout() } }
            })
        }
    }

    private fun showStrikeDialog(anchor: TextView? = null) {
        showSliderSettings("删除线（S 长按）", anchor) { box ->
            addSliderRow(box, "粗细", 5, 40, (Settings.strikeWidthDp() * 10).toInt(), { String.format("%.1f dp", it / 10f) }) { v ->
                Settings.setStrikeWidthDp(v / 10f); editor.refreshFlowLayout()
            }
            addSliderRow(box, "位置", -30, 30, Settings.strikePosPct(), { "$it%" }) { v ->
                Settings.setStrikePosPct(v); editor.refreshFlowLayout()
            }
            box.addView(TextView(this).apply {
                text = "颜色：点击选择"; textSize = 12.5f
                setPadding(0, dp(8f), 0, dp(4f))
                setOnClickListener { showColorPaletteDialog("删除线颜色") { c -> Settings.setStrikeColor(c); editor.refreshFlowLayout() } }
            })
        }
    }

    private fun showShadowDialog(anchor: TextView? = null) {
        showSliderSettings("阴影（长按）", anchor) { box ->
            addSliderRow(box, "模糊", 0, 160, (Settings.shadowRadiusDp() * 10).toInt(), { String.format("%.1f dp", it / 10f) }) { v ->
                Settings.setShadowRadiusDp(v / 10f); editor.refreshFlowLayout()
            }
            addSliderRow(box, "X 偏移", -100, 100, (Settings.shadowDxDp() * 10).toInt(), { String.format("%.1f dp", it / 10f) }) { v ->
                Settings.setShadowDxDp(v / 10f); editor.refreshFlowLayout()
            }
            addSliderRow(box, "Y 偏移", -100, 100, (Settings.shadowDyDp() * 10).toInt(), { String.format("%.1f dp", it / 10f) }) { v ->
                Settings.setShadowDyDp(v / 10f); editor.refreshFlowLayout()
            }
            addSliderRow(box, "透明度", 0, 100, Settings.shadowAlpha()) { v ->
                Settings.setShadowAlpha(v); editor.refreshFlowLayout()
            }
            box.addView(TextView(this).apply {
                text = "颜色：点击选择"; textSize = 12.5f
                setPadding(0, dp(8f), 0, dp(4f))
                setOnClickListener { showColorPaletteDialog("阴影颜色") { c -> Settings.setShadowColor(c); editor.refreshFlowLayout() } }
            })
        }
    }

    private fun showQuoteDialog(anchor: TextView? = null) {
        showSliderSettings("引用样式（长按）", anchor) { box ->
            addSliderRow(box, "竖条宽度", 10, 100, (Settings.quoteBarWidthDp() * 10).toInt(), { String.format("%.1f dp", it / 10f) }) { v ->
                Settings.setQuoteBarWidthDp(v / 10f); editor.refreshFlowLayout()
            }
            addSliderRow(box, "左侧留白", 4, 40, Settings.quoteGapDp().toInt(), { "$it dp" }) { v ->
                Settings.setQuoteGapDp(v.toFloat()); editor.refreshFlowLayout()
            }
            addSliderRow(box, "文字淡化", 20, 100, Settings.quoteTextAlphaPct(), { "$it%" }) { v ->
                Settings.setQuoteTextAlphaPct(v); editor.refreshFlowLayout()
            }
            box.addView(TextView(this).apply {
                text = "竖条颜色：点击选择"; textSize = 12.5f
                setPadding(0, dp(8f), 0, dp(4f))
                setOnClickListener { showColorPaletteDialog("引用竖条颜色") { c -> Settings.setQuoteBarColor(c); editor.refreshFlowLayout() } }
            })
        }
    }

    private fun showDefaultFontDialog(anchor: TextView? = null) {
        showSliderSettings("默认字号 / 笔画", anchor) { box ->
            addSliderRow(box, "笔记默认字号", 12, 24, baseSizeSp.roundToInt()) { v ->
                baseSizeSp = v.toFloat()
                Settings.setNoteFontSize(v.toFloat())
                Settings.setNoteFontBase(noteId, v.toFloat())
                editor.baseFontPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v.toFloat(), resources.displayMetrics)
            }
            addSliderRow(box, "正文笔画粗细", 0, 8, Settings.bodyStroke()) { v ->
                Settings.setBodyStroke(v)
                editor.requestLayout(); editor.invalidate()
            }
        }
    }

    private fun showNoteTextAlphaDialog(anchor: TextView? = null) {
        showSliderSettings("整篇文字透明度", anchor) { box ->
            addSliderRow(box, "文字透明", 0, 100, Settings.noteTextAlpha(noteId), { "$it%" }) { v ->
                Settings.setNoteTextAlpha(noteId, v)
                applyEditorAlpha()
            }
        }
    }

    private fun applyEditorAlpha() {
        val a = try { Settings.noteTextAlpha(noteId).coerceIn(0, 100) / 100f } catch (_: Throwable) { 1f }
        try { if (::editor.isInitialized) editor.alpha = a } catch (_: Throwable) {}
        try { if (::titleView.isInitialized) {
            titleView.alpha = a
            val tc = Settings.noteTitleColor(noteId)
            if (tc != 0) titleView.setTextColor(tc)
            if (::editor.isInitialized) titleView.typeface = editor.typeface
        } } catch (_: Throwable) {}
    }

    private fun showParaGapDialog(anchor: TextView? = null) {
        showSliderSettings("段落间距", anchor) { box ->
            addSliderRow(box, "段距（只影响回车处）", 10, 100, Settings.paraGap()) { v ->
                Settings.setParaGap(v)
                editor.applyParagraphGaps()
                editor.refreshFlowLayout()
                scheduleSave()
            }
        }
    }

    private fun showIndentDialog(anchor: TextView? = null) {
        showSliderSettings("缩进（长按）", anchor) { box ->
            addSliderRow(box, "缩进字符数", 1, 6, Settings.indentCount()) { v -> Settings.setIndentCount(v) }
            val cb = android.widget.CheckBox(this).apply {
                text = "半角空格（默认全角）"
                isChecked = Settings.indentHalfWidth()
                setTextColor(try { Themes.color(this@FlowEditActivity, R.attr.cInk) } catch (_: Throwable) { android.graphics.Color.BLACK })
                setOnCheckedChangeListener { _, on -> Settings.setIndentHalfWidth(on) }
            }
            box.addView(cb)
        }
    }

    private fun captureWallBitmap(fallback: Int): android.graphics.Bitmap? {
        try {
            val w = resources.displayMetrics.widthPixels
            val h = resources.displayMetrics.heightPixels
            if (::bgVideo.isInitialized && bgVideo.visibility == View.VISIBLE) {
                try { bgVideo.getBitmap(w, h)?.let { return it } } catch (_: Throwable) {}
            }
            if (::bgImage.isInitialized && bgImage.visibility == View.VISIBLE) {
                val dr = bgImage.drawable ?: return null
                val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
                val c = android.graphics.Canvas(bmp)
                c.drawColor(fallback)
                val iw = dr.intrinsicWidth; val ih = dr.intrinsicHeight
                if (iw > 0 && ih > 0) {
                    val sc = maxOf(w.toFloat() / iw, h.toFloat() / ih)
                    val dw = (iw * sc).toInt(); val dh = (ih * sc).toInt()
                    dr.setBounds((w - dw) / 2, (h - dh) / 2, (w + dw) / 2, (h + dh) / 2)
                } else {
                    dr.setBounds(0, 0, w, h)
                }
                dr.draw(c)
                return bmp
            }
        } catch (_: Throwable) {}
        return null
    }

    private fun onPaperBackdropButton() {
        val (a, b) = editor.selectedRange()
        if (b > a) {
            showPaperBackdropDialog()
            return
        }
        val on = !try { Settings.notePaperBackdrop(noteId) } catch (_: Throwable) { false }
        Settings.setNotePaperBackdrop(noteId, on)
        editor.autoPaperEnabled = on
        formatPanel?.post { formatPanel?.refreshStates() }
        Toast.makeText(this, if (on) "已开启整篇自动纸底" else "已关闭整篇自动纸底", Toast.LENGTH_SHORT).show()
    }

    private fun showPaperBackdropDialog(anchor: TextView? = null) {
        var chosenColor = try {
            val c = Settings.paperVeilColor()
            if (c == 0) Settings.paperColor("note") else c
        } catch (_: Throwable) { 0xFFF7F2E6.toInt() }
        var chosenHeight = try { Settings.paperVeilHeight() } catch (_: Throwable) { 35 }
        val box = dialogBox()
        addSliderRow(box, "纸底高度", 10, 100, chosenHeight, { "$it%" }) { v ->
            chosenHeight = v
            Settings.setPaperVeilHeight(v)
        }
        box.addView(TextView(this).apply {
            text = "纸底颜色：点击选择"
            textSize = 12.5f
            setPadding(0, dp(8f), 0, dp(4f))
            setOnClickListener {
                showColorPaletteDialog("纸底颜色") { c ->
                    chosenColor = if (c == 0) try { Settings.paperColor("note") } catch (_: Throwable) { 0xFFFFFFFF.toInt() } else c
                    try { Settings.setPaperVeilColor(c) } catch (_: Throwable) {}
                }
            }
        })
        val autoCb = android.widget.CheckBox(this).apply {
            text = "整篇自动纸底（按壁纸对比度）"
            isChecked = try { Settings.notePaperBackdrop(noteId) } catch (_: Throwable) { false }
            setTextColor(try { Themes.color(this@FlowEditActivity, R.attr.cInk) } catch (_: Throwable) { android.graphics.Color.BLACK })
            setOnCheckedChangeListener { _, on ->
                Settings.setNotePaperBackdrop(noteId, on)
                editor.autoPaperEnabled = on
                formatPanel?.post { formatPanel?.refreshStates() }
            }
        }
        box.addView(autoCb)
        box.addView(TextView(this).apply {
            text = "应用到选中文字（长按纸底可调高度/颜色；无选区先选文字）"
            textSize = 11.5f
            setPadding(0, dp(6f), 0, dp(2f))
            setTextColor(try { Themes.color(this@FlowEditActivity, R.attr.cSub) } catch (_: Throwable) { 0xFF888888.toInt() })
        })
        if (anchor != null) {
            val popupRef = arrayOfNulls<android.widget.PopupWindow>(1)
            fun action(label: String, run: () -> Unit) {
                box.addView(TextView(this).apply {
                    text = label
                    textSize = 13f
                    gravity = Gravity.CENTER
                    setPadding(dp(10f), dp(9f), dp(10f), dp(9f))
                    background = androidx.core.content.ContextCompat.getDrawable(this@FlowEditActivity, R.drawable.bg_btn_line)
                    setOnClickListener { run() }
                }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6f) })
            }
            action("应用到选区") {
                if (editor.applyManualPaperBackdrop(chosenColor, chosenHeight)) {
                    scheduleSave()
                    formatPanel?.post { formatPanel?.refreshStates() }
                    popupRef[0]?.dismiss()
                } else Toast.makeText(this, "先选中要加纸底的文字", Toast.LENGTH_SHORT).show()
            }
            action("清除选区纸底") {
                if (editor.clearPaperBackdropSelection()) {
                    scheduleSave(); Toast.makeText(this, "已清除选区纸底", Toast.LENGTH_SHORT).show()
                    formatPanel?.post { formatPanel?.refreshStates() }
                    popupRef[0]?.dismiss()
                } else Toast.makeText(this, "选区没有手动纸底", Toast.LENGTH_SHORT).show()
            }
            popupRef[0] = showNonFocusCard(anchor, box)
            return
        }
        val dlg = android.app.AlertDialog.Builder(this)
            .setTitle("纸底（手动选区）")
            .setView(android.widget.ScrollView(this).apply { addView(box) })
            .setPositiveButton("应用到选区", null)
            .setNeutralButton("清除选区纸底", null)
            .setNegativeButton("取消", null)
            .create()
        dlg.setOnShowListener {
            dlg.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                if (editor.applyManualPaperBackdrop(chosenColor, chosenHeight)) {
                    scheduleSave()
                    formatPanel?.post { formatPanel?.refreshStates() }
                    dlg.dismiss()
                } else Toast.makeText(this, "先选中要加纸底的文字", Toast.LENGTH_SHORT).show()
            }
            dlg.getButton(android.app.AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                if (editor.clearPaperBackdropSelection()) {
                    scheduleSave(); Toast.makeText(this, "已清除选区纸底", Toast.LENGTH_SHORT).show()
                    formatPanel?.post { formatPanel?.refreshStates() }
                    dlg.dismiss()
                } else Toast.makeText(this, "选区没有手动纸底", Toast.LENGTH_SHORT).show()
            }
        }
        dlg.show()
    }

    private fun showDividerDialog(anchor: TextView? = null) {
        val box = dialogBox()
        tabLabel(box, "线条样式")
        val styleRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val styles = arrayOf("─", "━", "═", "┈", "┄")
        val styleBtns = ArrayList<TextView>()
        for (i in styles.indices) {
            val btn = TextView(this).apply {
                text = styles[i]
                textSize = 16f
                gravity = Gravity.CENTER
                setPadding(dp(4f), dp(8f), dp(4f), dp(8f))
                background = androidx.core.content.ContextCompat.getDrawable(this@FlowEditActivity, R.drawable.bg_btn_line)
                setOnClickListener {
                    Settings.setDividerStyle(i)
                    for (j in styleBtns.indices) styleBtns[j].alpha = if (j == i) 1f else 0.55f
                }
            }
            styleRow.addView(btn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = if (i < styles.lastIndex) dp(4f) else 0
            })
            styleBtns.add(btn)
        }
        box.addView(styleRow)
        val curStyle = try { Settings.dividerStyle() } catch (_: Throwable) { 0 }
        for (j in styleBtns.indices) styleBtns[j].alpha = if (j == curStyle) 1f else 0.55f
        addSliderRow(box, "单次长度", 20, 100, try { Settings.dividerStepPct() } catch (_: Throwable) { 33 }, { "$it% 行宽" }) {
            Settings.setDividerStepPct(it)
        }
        box.addView(TextView(this).apply {
            text = "把光标所在的分割线换成此样式"
            textSize = 13f
            setPadding(dp(10f), dp(10f), dp(10f), dp(10f))
            background = androidx.core.content.ContextCompat.getDrawable(this@FlowEditActivity, R.drawable.bg_btn_line)
            setOnClickListener { restyleCurrentDivider() }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6f) })
        if (anchor != null) { showNonFocusCard(anchor, box); return }
        android.app.AlertDialog.Builder(this)
            .setTitle("分割线样式")
            .setView(android.widget.ScrollView(this).apply { addView(box) })
            .setNegativeButton("关闭", null)
            .show()
    }

    private fun restyleCurrentDivider() {
        val t = editor.text ?: return
        val pos = editor.selectionStart.coerceIn(0, t.length)
        var a = pos
        while (a > 0 && t[a - 1] != '\n') a--
        var b = pos
        while (b < t.length && t[b] != '\n') b++
        val line = t.subSequence(a, b).toString()
        if (line.isEmpty() || !line.all { "─━═┈┄".contains(it) }) {
            Toast.makeText(this, "光标不在分割线所在行", Toast.LENGTH_SHORT).show()
            return
        }
        val snap = takeSnapshot()
        val ch = Settings.dividerChar()
        t.replace(a, b, ch.repeat(line.length))
        editor.setSelection((a + line.length).coerceIn(0, t.length))
        if (snap != null) pushUndo(snap)
        editor.refreshFlowLayout()
        scheduleSave()
    }

    private fun showImageOptionDialog(anchor: TextView? = null) {
        val dims = intArrayOf(1600, 2560, 4096, 8192)
        val labels = arrayOf("1600（省空间）", "2560", "4096（默认）", "8192（原图优先）")
        val current = Settings.insertImageMaxDim()
        val checked = dims.indexOfFirst { it >= current }.let { if (it < 0) 2 else it }
        val opts = arrayOf(
            "默认插入方式：" + (if (Settings.insertImageInlineDefault()) "随文" else "左浮（推荐）"),
            "保留分辨率：" + labels[checked.coerceIn(0, labels.lastIndex)]
        )
        android.app.AlertDialog.Builder(this)
            .setTitle("插图设置（长按）")
            .setItems(opts) { _, which ->
                if (which == 0) {
                    Settings.setInsertImageInlineDefault(!Settings.insertImageInlineDefault())
                } else {
                    android.app.AlertDialog.Builder(this)
                        .setTitle("插图保留分辨率")
                        .setItems(labels) { _, i -> Settings.setInsertImageMaxDim(dims[i]) }
                        .show()
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun showFoldOptionDialog(anchor: TextView? = null) {
        val t = editor.text ?: return
        val folds = t.getSpans(0, t.length, FoldSpan::class.java)
        android.app.AlertDialog.Builder(this)
            .setTitle("折叠（长按）")
            .setItems(arrayOf("展开全部折叠（${folds.size} 个）")) { _, _ ->
                if (folds.isEmpty()) return@setItems
                for (fold in folds.sortedByDescending { t.getSpanStart(it) }) {
                    val start = t.getSpanStart(fold)
                    val end = t.getSpanEnd(fold)
                    if (start >= 0 && end > start) {
                        val hidden = android.text.SpannableStringBuilder(fold.hidden)
                        t.removeSpan(fold)
                        t.replace(start, end, hidden)
                    }
                }
                editor.refreshFlowLayout(); rebuildFolds(); scheduleSave()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    // ───────────────────────── 清理（迁移旧编辑器规则）─────────────────────────

    private fun applyCleanRule(t: Editable, rule: CleanTextRule): Int {
        val matches = rule.regex.findAll(t.toString()).toList()
        if (matches.isEmpty()) return 0
        var n = 0
        val protected = setOf(Doc.PH, RichText.FOLD_MARK, RichText.MATH_MARK, FlowLayout.PAGE_BREAK)
        for (m in matches.asReversed()) {
            val s = m.range.first; val e = m.range.last + 1
            if (s < 0 || e <= s || e > t.length) continue
            var touchesProtected = false
            for (i in s until e) {
                val c = t[i]
                if (c in protected) { touchesProtected = true; break }
            }
            if (touchesProtected) continue
            t.replace(s, e, rule.replacement)
            n++
        }
        return n
    }

    private fun applyCleanRules(rules: List<CleanTextRule>): Int {
        val t = editor.text ?: return 0
        if (rules.isEmpty()) return 0
        var total = 0
        try {
            for (r in rules) total += applyCleanRule(t, r)
        } catch (e: Throwable) {
            Logs.e("FlowEditActivity", e, "批量清理失败")
        }
        editor.refreshFlowLayout()
        if (total > 0) scheduleSave()
        return total
    }

    private fun confirmCleanup(label: String, rules: List<CleanTextRule>) {
        val t = editor.text ?: return
        val n = Cleanup.count(t.toString(), rules)
        if (n <= 0) {
            Toast.makeText(this, "没有找到需要清理的内容", Toast.LENGTH_SHORT).show()
            return
        }
        android.app.AlertDialog.Builder(this)
            .setTitle(label)
            .setMessage("将修改约 $n 处。\n只作用于当前笔记，执行后可撤销。")
            .setPositiveButton("执行") { _, _ ->
                val snap = takeSnapshot()
                val oldRestoring = restoring
                restoring = true
                val done = try { applyCleanRules(rules) } finally { restoring = oldRestoring }
                if (snap != null && done > 0) pushUndo(snap)
                Toast.makeText(this, "已清理 $done 处", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun showCleanupDialog(anchor: TextView? = null) {
        val box = dialogBox()
        fun action(label: String, run: () -> Unit) {
            box.addView(TextView(this).apply {
                text = label
                textSize = 13.5f
                setPadding(dp(12f), dp(11f), dp(12f), dp(11f))
                setTextColor(try { Themes.color(this@FlowEditActivity, R.attr.cInk) } catch (_: Throwable) { android.graphics.Color.BLACK })
                background = androidx.core.content.ContextCompat.getDrawable(this@FlowEditActivity, R.drawable.bg_btn_line)
                setOnClickListener { run() }
            }, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(6f) })
        }
        action("AI 粘贴清理（去行首 > / 特殊空格 / 多余空格）") { confirmCleanup("AI 粘贴清理", Cleanup.aiPaste()) }
        action("只去掉每行开头的 >") { confirmCleanup("去掉行首 >", listOf(Cleanup.geminiQuote())) }
        action("只清特殊空格 / 零宽字符") { confirmCleanup("清理特殊空格", Cleanup.spacesOnly()) }
        action("只清零宽 / 不可见格式字符（不动空格）") { confirmCleanup("清理零宽字符", listOf(Cleanup.zeroWidth())) }
        action("整理半角空格（去行尾空格 / 连续空格压成一个）") { confirmCleanup("整理半角空格", Cleanup.tidySpaces()) }
        action("去掉 Markdown 标记") { confirmCleanup("去 Markdown 标记", Cleanup.markdown()) }
        action("去掉行首列表符号") { confirmCleanup("去行首列表符号", listOf(Cleanup.listBullets())) }
        action("清除选区/全文文字格式（保留图片/折叠/公式）") {
            val t = editor.text ?: return@action
            val (sa, sb) = editor.selectedRange()
            val a = if (sb > sa) sa else 0
            val b = if (sb > sa) sb else t.length
            val snap = takeSnapshot()
            for (cls in listOf(
                BoldSpan::class.java, ItalicSpan::class.java, UnderlineGapSpan::class.java,
                StrikeStyleSpan::class.java, ShadowSpan::class.java, TextColorSpan::class.java,
                TextAlphaSpan::class.java, QuoteTextSpan::class.java, QuoteBarSpan::class.java
            )) {
                t.getSpans(a, b, cls).forEach { sp ->
                    val ss = t.getSpanStart(sp); val ee = t.getSpanEnd(sp)
                    t.removeSpan(sp)
                    // 部分选区的格式 span 可能跨出选区；简化处理为整段移除（旧编辑器也只在选区上生效）
                    if (ss >= 0 && ee >= 0) { /* no-op */ }
                }
            }
            t.getSpans(a, b, android.text.style.RelativeSizeSpan::class.java)
                .filter { t.getSpanStart(it) >= a && t.getSpanEnd(it) <= b }
                .forEach { t.removeSpan(it) }
            if (snap != null) pushUndo(snap)
            editor.refreshFlowLayout(); scheduleSave()
            Toast.makeText(this, "已清除格式", Toast.LENGTH_SHORT).show()
        }
        if (anchor != null) {
            showNonFocusCard(anchor, box)
            return
        }
        val dlg = android.app.AlertDialog.Builder(this)
            .setTitle("清理")
            .setView(android.widget.ScrollView(this).apply { addView(box) })
            .setNegativeButton("关闭", null)
            .create()
        dlg.show()
    }

    private fun showAppearanceDialog() {
        if (!this::rootOuter.isInitialized) return
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18f), dp(6f), dp(18f), dp(4f))
        }
        // 复用旧编辑器的外观条：预设壁纸/相册选图或视频/遮罩/文字透明度
        val lookHost = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val lb = LookBar(
            this,
            { noteWall },
            { noteWall = it },
            "note",
            { java.io.File(filesDir, "wallnote_$noteId.jpg") },
            { applyBackground(); scheduleSave() },
            {
                wallVisualPicker.launch(
                    androidx.activity.result.PickVisualMediaRequest(
                        androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageAndVideo
                    )
                )
            },
            showPreview = false,
            // 笔记内「外观」也提供首页卡片浓度（作用于当前首页页的卡片）
            cardOpTarget = Settings.pageTarget(Settings.currentPage()),
            scrimGet = { Settings.noteScrim(noteId) },
            scrimSet = { Settings.setNoteScrim(noteId, it) },
            textAlphaGet = { Settings.noteTextAlpha(noteId) },
            textAlphaSet = { Settings.setNoteTextAlpha(noteId, it) }
        )
        lookBar = lb
        lb.attach(lookHost)
        box.addView(lookHost, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        fun action(label: String, run: () -> Unit): TextView = TextView(this).apply {
            text = label
            textSize = 14f
            setTextColor(Themes.color(this@FlowEditActivity, R.attr.cInk))
            setPadding(dp(8f), dp(10f), dp(8f), dp(10f))
            setBackgroundResource(R.drawable.bg_btn_line)
            setOnClickListener { run() }
        }
        val dlgHolder = arrayOfNulls<android.app.AlertDialog>(1)
        box.addView(action("清除壁纸") {
            noteWall = ""
            applyBackground()
            saveNow()
            lb.rebuild()
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10f); bottomMargin = dp(8f) })
        box.addView(action("字体：${Fonts.label(try { Settings.editorFont() } catch (_: Throwable) { "serif" })}") {
            val keys = arrayOf("serif", "sans", "mono", "wenkai", "xingshu", "xiaowei", "smiley")
            val labels = keys.map { Fonts.label(it) }.toTypedArray()
            android.app.AlertDialog.Builder(this)
                .setTitle("正文字体")
                .setItems(labels) { _, which ->
                    Settings.setEditorFont(keys[which])
                    val tf = Fonts.typeface(this, keys[which])
                    editor.setEditorTypeface(tf)
                    titleView.typeface = tf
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
        dlg.setOnDismissListener { if (lookBar === lb) lookBar = null }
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
            val mode = if (try { Settings.insertImageInlineDefault() } catch (_: Throwable) { false }) {
                Doc.FloatMode.INLINE
            } else {
                Doc.FloatMode.LEFT
            }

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
                val rowY = editor.insertionRowY(pos)
                val anchorX = editor.insertionAnchorX(pos)
                val fallbackY = editor.insertionRowBottom(pos)
                val cw = editor.contentWidthForMedia()
                val gap = editor.baseFontPx * FlowLayout.DEFAULT_MEDIA_GAP_EM
                val textGap = dp(Settings.mediaTextGapDp().toFloat())
                val temp = FlowGifSpan(file.absolutePath, 1, mode, 0f)
                val ratio = temp.aspectRatio().coerceAtLeast(0.05f)
                val baseW = if (mode == Doc.FloatMode.INLINE) (maxW * 0.42f).toInt() else (maxW * 0.55f).toInt()
                val w = baseW.coerceAtLeast(minW.coerceAtMost(maxW - 1))
                val hPx = w * ratio
                val lines = if (editor.baseFontPx > 0f) hPx / (editor.baseFontPx * 1.85f) else 0f
                val span = FlowGifSpan(file.absolutePath, w, mode, lines, editor)
                MediaLayout.placeNew(t, span, cw, rowY, gap, anchorX, fallbackY, textGap.toFloat())
                t.insert(pos, Doc.PH.toString())
                t.setSpan(span, pos, pos + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                editor.setSelection(pos + 1)
                editor.bindMediaHosts()
                editor.refreshFlowLayout()
                scheduleSave()
                return
            }

            val rowY = editor.insertionRowY(pos)
            val anchorX = editor.insertionAnchorX(pos)
            val fallbackY = editor.insertionRowBottom(pos)
            val cw = editor.contentWidthForMedia()
            val gap = editor.baseFontPx * FlowLayout.DEFAULT_MEDIA_GAP_EM
            val textGap = dp(Settings.mediaTextGapDp().toFloat())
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
            MediaLayout.placeNew(t, span, cw, rowY, gap, anchorX, fallbackY, textGap.toFloat())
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
            val rowY = editor.insertionRowY(pos)
            val anchorX = editor.insertionAnchorX(pos)
            val fallbackY = editor.insertionRowBottom(pos)
            val cw = editor.contentWidthForMedia()
            val gap = editor.baseFontPx * FlowLayout.DEFAULT_MEDIA_GAP_EM
            val textGap = dp(Settings.mediaTextGapDp().toFloat())
            // 方向考官：拿系统相册缩略图（正向）和 MediaCodec 原始帧比对，选出最像的旋转角；
            // 不再用旋转 metadata 接口判断方向。失败则回退旧逻辑。
            val oracle = try { VideoOrientationOracle.resolve(this, uri, file.absolutePath) } catch (_: Throwable) { null }
            if (oracle != null) {
                Logs.w("VideoOrientation", "考官选中 ${oracle.angleDeg}° score=${"%.2f".format(oracle.score)} margin=${"%.2f".format(oracle.margin)} source=${oracle.source}")
            }
            val ratio: Float = if (oracle != null && oracle.rawW > 0 && oracle.rawH > 0) {
                val swap = oracle.angleDeg % 180 != 0
                val dispW = if (swap) oracle.rawH else oracle.rawW
                val dispH = if (swap) oracle.rawW else oracle.rawH
                (dispH.toFloat() / dispW.coerceAtLeast(1)).coerceIn(0.1f, 3f)
            } else {
                val temp = FlowVideoSpan(file.absolutePath, 1, mode, 0f)
                val r = temp.aspectRatio().coerceIn(0.1f, 3f)
                temp.release()
                r
            }
            var baseW = if (mode == Doc.FloatMode.INLINE) (maxW * 0.55f).toInt() else (maxW * 0.62f).toInt()
            // 竖屏超高视频默认面积缩小约 15%（面积∝宽度² -> 宽度×sqrt(0.85)），避免一插入就几乎占满屏幕
            if (ratio > 1.45f) {
                baseW = (baseW * kotlin.math.sqrt(0.85f)).toInt()
            }
            val w = baseW.coerceAtLeast(minW.coerceAtMost(maxW - 1))
            val hPx = w * ratio
            val lines = if (editor.baseFontPx > 0f) hPx / (editor.baseFontPx * 1.85f) else 0f
            val span = if (oracle != null)
                FlowVideoSpan(
                    file.absolutePath, w, mode, lines, 0, oracle.angleDeg,
                    trustedBaseRotation = true,
                    skipNormalize = true,
                    preRawFrame = oracle.rawFrame
                )
            else FlowVideoSpan(file.absolutePath, w, mode, lines)
            MediaLayout.placeNew(t, span, cw, rowY, gap, anchorX, fallbackY, textGap.toFloat())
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

    private fun playVideoFullscreen(span: FlowVideoSpan) {
        try {
            fullscreenVideo?.dismiss()
            val d = VideoFullscreenDialog(this, span)
            fullscreenVideo = d
            d.show()
        } catch (e: Throwable) {
            Logs.e("FlowEditActivity", e, "打开全屏视频失败")
            Toast.makeText(this, "视频播放失败：${e.message ?: e.javaClass.simpleName}", Toast.LENGTH_SHORT).show()
        }
    }

    // 旧版 MediaPlayer + TextureView + tv.rotation 的全屏播放器已移除（会与 metadata 双转）；
    // 短按视频改走 VideoFullscreenDialog（GL 同款旋转公式 + 音频）。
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

    /** 旧/自动浮动媒体打开面板时，先把当前位置固化成显式坐标；之后缩尺寸不会因自动浮动重新跑回最左。 */
    private fun ensureExplicitPlacement(element: FlowElementSpan) {
        if (element.flowHasExplicitPlacement()) return
        try {
            val res = editor.layoutSnapshot() ?: return
            val pg = res.pages.getOrNull(editor.visiblePage) ?: res.pages.firstOrNull() ?: return
            val pl = pg.placements.firstOrNull { it.element === element } ?: return
            element.flowSetPlacement(pl.x, pl.y)
        } catch (_: Throwable) {}
    }

    private fun showElementDialog(element: FlowElementSpan) {
        val t = editor.text ?: return
        val start = t.getSpanStart(element as Any)
        val end = t.getSpanEnd(element as Any)
        if (start < 0 || end <= start) return
        ensureExplicitPlacement(element)
        fun dp(v: Float) = (v * d).toInt()
        val maxW = editor.contentWidthForMedia().toInt().coerceAtLeast(dp(80f))
        val minW = dp(24f)
        val origW = element.flowWidthPx()
        val origMode = element.flowMode()
        val origX = element.flowX()
        val origY = element.flowY()
        val origShape = element.flowShape()
        val origShapeRadius = element.flowShapeRadius()
        val neighborBackup = try {
            val tx = editor.text
            if (tx != null && element.flowHasExplicitPlacement()) {
                tx.getSpans(0, tx.length, FlowElementSpan::class.java)
                    .filter { it !== element && it.flowHasExplicitPlacement() }
                    .map { it to Triple(it.flowWidthPx(), it.flowX(), it.flowY()) }
            } else emptyList()
        } catch (_: Throwable) { emptyList() }
        val beforeSnap = takeSnapshot()
        var changed = false

        var dlgRefForElement: android.app.AlertDialog? = null
        var dialogNormalBg: android.graphics.drawable.Drawable? = null
        var dialogNormalDim = -1f
        fun setMediaCardPreviewTransparent(on: Boolean) {
            val win = dlgRefForElement?.window ?: return
            try {
                if (on) {
                    if (dialogNormalDim < 0f) dialogNormalDim = win.attributes.dimAmount
                    win.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
                    win.decorView.setBackgroundColor(android.graphics.Color.TRANSPARENT)
                    val attrs = win.attributes
                    attrs.dimAmount = 0f
                    win.attributes = attrs
                } else {
                    val bg = dialogNormalBg ?: androidx.core.content.ContextCompat.getDrawable(this@FlowEditActivity, R.drawable.bg_card)
                    win.setBackgroundDrawable(bg)
                    val attrs = win.attributes
                    attrs.dimAmount = if (dialogNormalDim >= 0f) dialogNormalDim else 0.10f
                    win.attributes = attrs
                }
            } catch (_: Throwable) {}
        }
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
        // 媒体卡片「移动」：进入移动模式后可长按/拖动图片/视频自由改位置，拉开间距给文字留空间
        val moveBtn = TextView(this).apply {
            text = "✥ 移动（长按拖动图片/视频改位置）"
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding(dp(8f), dp(10f), dp(8f), dp(10f))
            setTextColor(Themes.color(this@FlowEditActivity, R.attr.cAccent))
            setBackgroundResource(R.drawable.bg_btn_line)
            setOnClickListener {
                dlgRefForElement?.dismiss()
                editor.setMediaMoveMode(true, element)
                editor.selectElement(element)
                Toast.makeText(
                    this@FlowEditActivity,
                    "移动模式：长按图片/视频自由拖动位置；点空白或文字结束",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
        box.addView(moveBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(8f) })
        if (element is FlowVideoSpan) {
            val play = TextView(this).apply {
                text = if (restVideoPaused) "▶ 在本页继续播放" else "⏸ 暂停页内播放"
                textSize = 14f
                gravity = Gravity.CENTER
                setPadding(dp(8f), dp(10f), dp(8f), dp(10f))
                setTextColor(Themes.color(this@FlowEditActivity, R.attr.cAccent))
                setBackgroundResource(R.drawable.bg_btn_line)
                setOnClickListener {
                    restVideoPaused = !restVideoPaused
                    try { magic.setRestPaused(restVideoPaused) } catch (_: Throwable) {}
                    Toast.makeText(
                        this@FlowEditActivity,
                        if (restVideoPaused) "已暂停页内播放" else "已在笔记内继续播放",
                        Toast.LENGTH_SHORT
                    ).show()
                    dlgRefForElement?.dismiss()
                }
            }
            box.addView(play, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8f) })
            val oriLabel = TextView(this).apply {
                text = "方向 ${element.rotation}°（文件 ${element.baseRotationDeg()}° + 手动 ${element.rotationOffsetDeg()}°）"
                textSize = 12f
                setTextColor(Themes.color(this@FlowEditActivity, R.attr.cSub))
                setPadding(dp(2f), 0, dp(2f), dp(4f))
            }
            box.addView(oriLabel, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ))
            fun doRotate(delta: Int, reset: Boolean = false) {
                beforeSnap?.let { pushUndo(it) }
                changed = false
                if (reset) element.resetRotationOffset() else element.rotateBy(delta)
                editor.refreshFlowLayout()
                scheduleSave()
                pageHost.post { if (!pageTurning) updateRestMedia() }
                Toast.makeText(
                    this@FlowEditActivity,
                    if (reset) "方向已复位到文件默认 ${element.rotation}°" else "已旋转为 ${element.rotation}°",
                    Toast.LENGTH_SHORT
                ).show()
                dlgRefForElement?.dismiss()
            }
            val oriRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            val oriDefs = arrayOf("↺ 左转 90°", "↻ 右转 90°", "复位")
            for (i in oriDefs.indices) {
                val ob = TextView(this).apply {
                    text = oriDefs[i]
                    textSize = 13f
                    gravity = Gravity.CENTER
                    setPadding(dp(4f), dp(9f), dp(4f), dp(9f))
                    setTextColor(Themes.color(this@FlowEditActivity, R.attr.cInk))
                    setBackgroundResource(R.drawable.bg_btn_line)
                    setOnClickListener {
                        when (i) {
                            0 -> doRotate(-90)
                            1 -> doRotate(90)
                            else -> doRotate(0, true)
                        }
                    }
                }
                oriRow.addView(ob, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = if (i < oriDefs.size - 1) dp(4f) else 0
                })
            }
            box.addView(oriRow, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8f) })
        }
        val label = TextView(this).apply {
            text = "面积 100%（宽高同步）"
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
                    if (element.flowHasExplicitPlacement()) {
                        val cw = editor.contentWidthForMedia()
                        val wNow = element.flowWidthPx()
                        val nx = when (modes[i]) {
                            Doc.FloatMode.RIGHT -> (cw - wNow).coerceAtLeast(0f)
                            Doc.FloatMode.CENTER -> ((cw - wNow) / 2f).coerceAtLeast(0f)
                            else -> 0f
                        }
                        element.flowSetPlacement(nx, element.flowY())
                        val tt = editor.text
                        if (tt != null) MediaLayout.squeezeRightNeighbors(tt, element, cw, dp(10f).toFloat(), dp(44f).toFloat())
                    }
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

        val shapeModes = arrayOf(MediaShape.RECT, MediaShape.ROUND, MediaShape.CIRCLE)
        val shapeNames = arrayOf("长方形", "圆角", "圆形/椭圆")
        val shapeRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val shapeBtns = ArrayList<TextView>()
        for (i in shapeModes.indices) {
            val sb = TextView(this).apply {
                text = shapeNames[i]
                textSize = 13f
                gravity = Gravity.CENTER
                setPadding(dp(4f), dp(8f), dp(4f), dp(8f))
                setTextColor(Themes.color(this@FlowEditActivity, R.attr.cInk))
                setBackgroundResource(R.drawable.bg_btn_line)
                setOnClickListener {
                    val curW = element.flowWidthPx().coerceAtLeast(1f)
                    val curH = element.flowHeightPx().coerceAtLeast(1f)
                    val radius = when (shapeModes[i]) {
                        MediaShape.ROUND -> minOf(curW, curH) * 0.20f
                        else -> 0f
                    }
                    changed = true
                    element.flowSetShape(shapeModes[i], radius)
                    editor.refreshFlowLayout()
                    scheduleSave()
                    updateModeButtons(shapeBtns, shapeNames, shapeModes, shapeModes[i])
                }
            }
            shapeRow.addView(sb, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = if (i < shapeModes.size - 1) dp(4f) else 0
            })
            shapeBtns.add(sb)
        }
        box.addView(shapeRow, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(6f) })
        updateModeButtons(shapeBtns, shapeNames, shapeModes, element.flowShape())

        seek.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: android.widget.SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                changed = true
                val w = minW + (maxW - minW) * progress / 1000f
                element.flowSetWidthPx(w)
                if (element.flowHasExplicitPlacement()) {
                    // 改面积时选中媒体本身的位置绝不动（不因右侧溢出把它往左拉）；
                    // 只有变大时才挤右侧邻居，且不改变右邻位置（见 MediaLayout.squeezeRightNeighbors）。
                    val cw = editor.contentWidthForMedia()
                    if (w >= cw - 1f) {
                        // 拉到满宽 = 从正文左边到右边整行铺满：x 归 0（其他宽度保持原位置不变）
                        element.flowSetPlacement(0f, element.flowY())
                    }
                    val tt = editor.text
                    if (tt != null && w > origW + 0.01f) {
                        MediaLayout.squeezeRightNeighbors(tt, element, cw, dp(10f).toFloat(), dp(44f).toFloat())
                    }
                }
                val ratio = w / origW.coerceAtLeast(1f)
                val areaPct = (ratio * ratio * 100f).roundToInt()
                label.text = "面积 ${areaPct}%（宽高同步）"
                editor.refreshFlowLayout()
            }
            override fun onStartTrackingTouch(sb: android.widget.SeekBar?) {
                // 手还在拖面积滑条：把媒体卡片背景透明化/去压暗，实时看清媒体缩小成什么样
                setMediaCardPreviewTransparent(true)
            }
            override fun onStopTrackingTouch(sb: android.widget.SeekBar?) {
                setMediaCardPreviewTransparent(false)
                scheduleSave()
            }
        })

        fun restore() {
            element.flowSetWidthPx(origW)
            element.flowSetMode(origMode)
            if (element.flowHasExplicitPlacement()) element.flowSetPlacement(origX, origY)
            element.flowSetShape(origShape, origShapeRadius)
            for ((el, bak) in neighborBackup) {
                el.flowSetWidthPx(bak.first)
                el.flowSetPlacement(bak.second, bak.third)
            }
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
            try {
                val win = dlg.window
                if (win != null) {
                    dialogNormalDim = win.attributes.dimAmount
                    dialogNormalBg = win.decorView.background
                }
            } catch (_: Throwable) {}
            dlg.getButton(android.app.AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                restore()
                try { (element as? FlowGifSpan)?.stop() } catch (_: Throwable) {}
                // 直接删文字范围（span 随之移除）：让 FlowEditorView watcher 能先截图并放燃烧动画
                t.delete(start.coerceIn(0, t.length), end.coerceIn(0, t.length))
                editor.clearElementSelection()
                editor.refreshFlowLayout()
                scheduleSave()
                dlg.dismiss()
            }
        }
        dlg.setOnCancelListener { restore() }
        dlg.setOnDismissListener { setMediaCardPreviewTransparent(false) }
        dlg.show()
        try { dlg.window?.setDimAmount(0.10f) } catch (_: Throwable) {}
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
        val bar = selectionActionBar
        if (bar != null && bar.visibility != View.GONE) bar.visibility = View.GONE
        val p = formatPanel
        if (p != null && p.visibility != View.VISIBLE) p.visibility = View.VISIBLE
    }

    private fun showSelectionMenuForSelection() {
        val (a, b) = editor.selectedRange()
        if (b <= a) { dismissSelectionMenu(); return }
        val mediaOnly = editor.selectedMediaOnly()
        val items = ArrayList<Pair<String, () -> Unit>>()
        items.add("复制" to {
            copyFlowSelection(a, b, mediaOnly)
        })
        items.add("剪切" to {
            copyFlowSelection(a, b, mediaOnly)
            deleteFlowSelection(a, b)
            dismissSelectionMenu()
        })
        items.add("分享" to {
            shareFlowSelection(a, b, mediaOnly)
        })
        if (mediaOnly != null) {
            items.add("改尺寸" to {
                dismissSelectionMenu()
                editor.selectElement(mediaOnly)
                showElementDialog(mediaOnly)
            })
        }
        items.add("全选" to {
            editor.selectAll()
            editor.post { showSelectionMenuForSelection() }
        })
        items.add("删除" to {
            deleteFlowSelection(a, b)
            dismissSelectionMenu()
        })
        showSelectionActionBar(items, editor.selectionScreenRect())
    }

    private fun showSelectionActionBar(
        items: List<Pair<String, () -> Unit>>,
        anchor: android.graphics.RectF?
    ) {
        // 固定大号选区操作条：不再用跟随选区的小 PopupWindow，也不受键盘遮挡。
        dismissSelectionMenuSilently()
        val bar = selectionActionBar ?: return
        bar.removeAllViews()
        val ink = try { Themes.color(this, R.attr.cInk) } catch (_: Throwable) { android.graphics.Color.BLACK }
        for ((label, action) in items) {
            val btn = TextView(this).apply {
                text = label
                textSize = 15f
                gravity = Gravity.CENTER
                minHeight = dp(48f)
                setTextColor(ink)
                setBackgroundResource(R.drawable.bg_btn_line)
                setPadding(dp(4f), dp(12f), dp(4f), dp(12f))
                isClickable = true
                setOnClickListener { action() }
            }
            val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            if (bar.childCount > 0) lp.marginStart = dp(4f)
            bar.addView(btn, lp)
        }
        bar.visibility = View.VISIBLE
        var panel = formatPanel
        if (panel != null) {
            try { if (panel.isDrawerOpen) panel.closeDrawer() } catch (_: Throwable) {}
            panel.visibility = View.GONE
        }
    }

    private fun dismissSelectionMenuSilently() {
        try { selectionMenuPopup?.dismiss() } catch (_: Throwable) {}
        selectionMenuPopup = null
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
        try {
            t.getSpans(s, e, FlowAudioSpan::class.java).forEach { au ->
                if (AudioNotePlayer.isPlaying(au.path)) AudioNotePlayer.stop()
            }
        } catch (_: Throwable) {}
        try {
            if (t.getSpans(s, e, FlowVideoSpan::class.java).isNotEmpty()) InlineVideoSound.stopAll()
        } catch (_: Throwable) {}
        try { t.delete(s, e) } catch (_: Throwable) {}
        editor.clearElementSelection()
        editor.refreshFlowLayout()
        try { pageHost.post { if (!pageTurning) updateRestMedia() } } catch (_: Throwable) {}
        scheduleSave()
    }

    /** 重新登记当前所有折叠标记及位置。 */
    private fun rebuildFolds() {
        try {
            val t = editor.text ?: return
            lastFolds.clear()
            t.getSpans(0, t.length, FoldSpan::class.java).forEach {
                lastFolds[it] = t.getSpanStart(it)
            }
        } catch (_: Throwable) {}
    }

    /** 删掉折叠占位符 = 展开并放回隐藏原文，绝不能一下退格毁掉一段话。 */
    private fun guardFolds() {
        if (foldFixing) return
        val t = editor?.text ?: return
        if (lastFolds.isEmpty()) {
            rebuildFolds()
            return
        }
        val gone = ArrayList<Pair<FoldSpan, Int>>()
        for ((sp, at) in lastFolds) {
            if (t.getSpanStart(sp) < 0) gone.add(sp to at)
        }
        if (gone.isNotEmpty()) {
            foldFixing = true
            try {
                for ((sp, at) in gone.sortedByDescending { it.second }) {
                    t.insert(at.coerceIn(0, t.length), sp.hidden)
                }
                Logs.w("FlowEditActivity", "折叠标记被删 → 已自动展开放回 ${gone.size} 处原文")
            } catch (e: Throwable) {
                Logs.e("FlowEditActivity", e, "折叠回填失败")
            } finally {
                foldFixing = false
            }
        }
        lastFolds.clear()
        rebuildFolds()
    }

    private fun takeSnapshot(): Snapshot? {
        val t = editor.text ?: return null
        val s = editor.selectionStart.coerceIn(0, t.length)
        val e = editor.selectionEnd.coerceIn(0, t.length)
        val states = ArrayList<MediaState>()
        try {
            for (m in t.getSpans(0, t.length, FlowElementSpan::class.java)) {
                states.add(MediaState(
                    m, m.flowWidthPx(), m.flowMode(),
                    m.flowHasExplicitPlacement(), m.flowX(), m.flowY(),
                    m.flowShape(), m.flowShapeRadius()
                ))
            }
        } catch (_: Throwable) {}
        val title = if (::titleView.isInitialized) titleView.text.toString() else ""
        return Snapshot(android.text.SpannableStringBuilder(t), minOf(s, e), maxOf(s, e), states, title)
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
            if (::titleView.isInitialized && titleView.text.toString() != snap.title) {
                titleView.setText(snap.title)
            }
            editor.suppressBurnFx = true
            editor.setText(t)
            editor.suppressBurnFx = false
            val a = snap.selStart.coerceIn(0, t.length)
            val b = snap.selEnd.coerceIn(0, t.length)
            for (ms in snap.mediaStates) {
                try {
                    ms.span.flowSetWidthPx(ms.widthPx)
                    ms.span.flowSetMode(ms.mode)
                    if (ms.hasPos) ms.span.flowSetPlacement(ms.x, ms.y)
                    ms.span.flowSetShape(ms.shape, ms.shapeRadius)
                } catch (_: Throwable) {}
            }
            editor.setSelection(a, b)
            editor.refreshFlowLayout()
            editor.bindMediaHosts()
            rebuildFolds()
            editor.post { editor.revealSelection() }
        } finally {
            restoring = false
        }
        scheduleSave()
        formatPanel?.post { formatPanel?.refreshStates() }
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

    private fun mediaSpecs(pageIdx: Int, pageScroll: Int, onlyVideo: Boolean): List<LiveMediaSpec> {
        val out = ArrayList<LiveMediaSpec>()
        val locE = IntArray(2)
        val locM = IntArray(2)
        editor.getLocationOnScreen(locE)
        magic.getLocationOnScreen(locM)
        val dx = (locE[0] - locM[0]).toFloat()
        // editor 在窗口里的位置已包含父 ScrollView 当前滚动；加回当前滚动、减去目标页的滚动量，
        // 得到“该页视口坐标”在 GL overlay 里的位置（rest 当前页/翻页旧页=当前 scroll，翻页新页=0）。
        val dy = (locE[1] - locM[1]).toFloat() + scrollView.scrollY - pageScroll
        val vw = magic.width.coerceAtLeast(1)
        val vh = magic.height.coerceAtLeast(1)
        for (mr in editor.mediaRectsInLocal(pageIdx)) {
            if (onlyVideo && mr.kind != "video") continue
            val el = android.graphics.RectF(mr.rect)
            el.offset(dx, dy)
            val cl = android.graphics.RectF(el)
            if (!cl.intersect(0f, 0f, vw.toFloat(), vh.toFloat())) continue
            val kind = if (mr.kind == "video") LIVE_KIND_VIDEO else LIVE_KIND_GIF
            out.add(
                LiveMediaSpec(
                    kind = kind,
                    path = mr.path,
                    elL = el.left, elT = el.top, elR = el.right, elB = el.bottom,
                    clL = cl.left, clT = cl.top, clR = cl.right, clB = cl.bottom,
                    mediaW = mr.mediaW, mediaH = mr.mediaH,
                    loop = true, volume = 0f, rotation = mr.rotation,
                    bufferW = mr.bufferW, bufferH = mr.bufferH,
                    shape = MediaShape.shapeCode(mr.shape), cornerPx = mr.shapeRadius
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
            val specs = mediaSpecs(editor.visiblePage, scrollView.scrollY, onlyVideo = true)
            magic.setRestMedia(specs)
            if (restVideoPaused) magic.setRestPaused(true)
            editor.setLiveVideoPaths(specs.filter { it.kind == LIVE_KIND_VIDEO }.map { it.path }.toSet())
            if (::soundOverlay.isInitialized) {
                val items = specs.filter { it.kind == LIVE_KIND_VIDEO }.map { sp ->
                    VideoSoundOverlayView.Item(
                        sp.path,
                        android.graphics.RectF(sp.elL, sp.elT, sp.elR, sp.elB),
                        soundEnabledPaths.contains(sp.path)
                    )
                }
                soundOverlay.setItems(items)
            }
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
            val oldLive = mediaSpecs(cur, oldScroll, onlyVideo = false)
            val newLive = mediaSpecs(target, 0, onlyVideo = false)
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
        var a = pos
        while (a > 0 && t[a - 1] != '\n') a--
        var b = pos
        while (b < t.length && t[b] != '\n') b++
        val line = t.subSequence(a, b).toString().trim()
        val dashW = try { editor.paint.measureText("─").coerceAtLeast(1f) } catch (_: Throwable) { editor.baseFontPx * 0.8f }
        val contentW = (editor.width - editor.compoundPaddingLeft - editor.compoundPaddingRight).coerceAtLeast(1).toFloat()
        val fullCols = DividerMath.fullCols(contentW, dashW)
        val pct = try { Settings.dividerStepPct() } catch (_: Throwable) { 33 }
        val unit = ((fullCols * pct + 50) / 100).coerceIn(3, fullCols)
        val ch = try { Settings.dividerChar() } catch (_: Throwable) { "─" }
        val dividerChars = "─━═┈┄"
        val snap = takeSnapshot()
        if (line.isNotEmpty() && line.all { dividerChars.contains(it) }) {
            val have = t.subSequence(a, b).toString().trim().length
            val remain = fullCols - have
            if (remain <= 0) {
                Toast.makeText(this, "这一行已经铺满了", Toast.LENGTH_SHORT).show()
                editor.setSelection((a + have).coerceIn(0, t.length))
                return
            }
            val addN = if (pct >= 100 || remain <= unit + 2) remain else minOf(unit, remain)
            val add = ch.repeat(addN)
            t.insert((a + have).coerceIn(0, t.length), add)
            editor.setSelection((a + have + addN).coerceIn(0, t.length))
        } else {
            val lead = if (pos == 0 || t[pos - 1] == '\n') "" else "\n"
            val seg = lead + ch.repeat(unit) + "\n"
            t.insert(pos.coerceIn(0, t.length), seg)
            editor.setSelection((pos + lead.length + unit).coerceIn(0, t.length))
        }
        if (snap != null) pushUndo(snap)
        editor.refreshFlowLayout()
        scheduleSave()
    }

    private fun showColorDialog() {
        val titleMode = ::titleView.isInitialized && titleView.hasFocus()
        val (a, b) = editor.selectedRange()
        val noSelectionBody = !titleMode && a >= b
        val box = dialogBox()
        val cLine = try { Themes.color(this, R.attr.cLine) } catch (_: Throwable) { 0xFFCCCCCC.toInt() }
        val dlgRef = arrayOfNulls<android.app.AlertDialog>(1)
        fun applyColor(color: Int, name: String) {
            if (titleMode) {
                Settings.setNoteTitleColor(noteId, color)
                val ink = try { Themes.color(this, R.attr.cInk) } catch (_: Throwable) { android.graphics.Color.BLACK }
                titleView.setTextColor(if (color == 0) ink else color)
            } else if (noSelectionBody) {
                // 无选区：设为接下来输入文字的默认字色（不改已有文字）
                editor.pendingTextColor = if (color == 0) null else color
            } else {
                withUndo { editor.applySelectionColor(color) }
            }
            if (color != 0) try { Settings.addCustomTextColor(color) } catch (_: Throwable) {}
            scheduleSave()
            Toast.makeText(
                this,
                when {
                    titleMode -> "标题色：$name"
                    noSelectionBody -> "后续输入字色：$name"
                    else -> "字色：$name"
                },
                Toast.LENGTH_SHORT
            ).show()
            dlgRef[0]?.dismiss()
        }
        fun addSwatchRow(colors: List<Pair<String, Int>>) {
            val grid = android.widget.GridLayout(this).apply {
                columnCount = 5
                setPadding(dp(4f), dp(4f), dp(4f), dp(4f))
            }
            for ((name, color) in colors) {
                val v = TextView(this).apply {
                    text = ""
                    contentDescription = name
                    background = android.graphics.drawable.GradientDrawable().apply {
                        shape = android.graphics.drawable.GradientDrawable.OVAL
                        setColor(color)
                        setStroke(dp(1f), cLine)
                    }
                    setOnClickListener { applyColor(color, name) }
                }
                grid.addView(v, android.widget.GridLayout.LayoutParams().apply {
                    width = dp(38f); height = dp(38f); marginEnd = dp(8f); bottomMargin = dp(8f)
                })
            }
            box.addView(grid)
        }
        val recent = try { Settings.customTextColors() } catch (_: Throwable) { emptyList() }
        if (recent.isNotEmpty()) {
            tabLabel(box, "最近使用")
            addSwatchRow(recent.take(10).map { String.format("#%06X", it and 0xFFFFFF) to it })
        }
        tabLabel(box, "常用")
        addSwatchRow(TextPalette.DISTINCT.mapNotNull { name -> TextPalette.colorOf(name)?.let { name to it } })
        tabLabel(box, "更多传统色")
        addSwatchRow(TextPalette.COLORS.map { (name, c) -> name to c })
        val custom = TextView(this).apply {
            text = "自定义颜色（#RRGGBB）"
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding(dp(10f), dp(10f), dp(10f), dp(10f))
            background = androidx.core.content.ContextCompat.getDrawable(this@FlowEditActivity, R.drawable.bg_btn_line)
            setOnClickListener {
                val input = android.widget.EditText(this@FlowEditActivity).apply {
                    hint = "#RRGGBB"
                    setSingleLine(true)
                    textSize = 14f
                    setPadding(dp(8f), dp(8f), dp(8f), dp(8f))
                }
                android.app.AlertDialog.Builder(this@FlowEditActivity)
                    .setTitle("自定义颜色")
                    .setView(input)
                    .setPositiveButton("应用") { _, _ ->
                        val raw = input.text.toString().trim().removePrefix("#")
                        val hex = when (raw.length) {
                            3 -> raw.map { "$it$it" }.joinToString("")
                            6 -> raw
                            else -> null
                        }
                        val color = try { hex?.let { 0xFF000000.toInt() or it.toInt(16) } } catch (_: Throwable) { null }
                        if (color == null) Toast.makeText(this@FlowEditActivity, "格式应为 #RGB 或 #RRGGBB", Toast.LENGTH_SHORT).show()
                        else {
                            dlgRef[0]?.dismiss()
                            applyColor(color, String.format("#%06X", color and 0xFFFFFF))
                        }
                    }
                    .setNegativeButton("取消", null)
                    .show()
            }
        }
        box.addView(custom, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6f) })
        val dlg = android.app.AlertDialog.Builder(this)
            .setTitle(if (titleMode) "标题颜色" else if (noSelectionBody) "选择字色（无选区：用于后续输入）" else "选择字色")
            .setView(android.widget.ScrollView(this).apply { addView(box) })
            .setNegativeButton("取消", null)
            .setNeutralButton("恢复默认", null)
            .create()
        dlgRef[0] = dlg
        dlg.setOnShowListener {
            dlg.getButton(android.app.AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                applyColor(0, "默认")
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
            is NoteLinkSpan -> openLinkedNote(span)
            is FlowAudioSpan -> {
                AudioNotePlayer.toggle(span.path)
                editor.invalidate()
            }
        }
    }

    private fun insertAudio(uri: Uri) {
        try {
            val mime = contentResolver.getType(uri) ?: "audio/wav"
            val ext = when {
                mime.contains("mpeg", true) || mime.contains("mp3", true) -> ".mp3"
                mime.contains("mp4", true) || mime.contains("m4a", true) -> ".m4a"
                mime.contains("ogg", true) -> ".ogg"
                mime.contains("flac", true) -> ".flac"
                mime.contains("webm", true) -> ".webm"
                else -> ".wav"
            }
            val file = java.io.File(filesDir, "audio_" + System.currentTimeMillis() + ext)
            contentResolver.openInputStream(uri)?.use { ins ->
                file.outputStream().use { out -> ins.copyTo(out) }
            } ?: run {
                Toast.makeText(this, "音频文件读取失败", Toast.LENGTH_SHORT).show()
                return
            }
            val t = editor.text ?: return
            val pos = editor.selectionStart.coerceIn(0, t.length)
            var title = ""
            try {
                contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) title = c.getString(0) ?: ""
                }
            } catch (_: Throwable) {}
            if (title.isBlank()) title = file.nameWithoutExtension
            title = title.substringBeforeLast('.').ifBlank { "语音" }.take(40)
            var dur = 0L
            try {
                val r = android.media.MediaMetadataRetriever()
                try {
                    r.setDataSource(file.absolutePath)
                    dur = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                } finally { try { r.release() } catch (_: Throwable) {} }
            } catch (_: Throwable) {}
            val snap = takeSnapshot()
            t.insert(pos, Doc.PH.toString())
            t.setSpan(FlowAudioSpan(file.absolutePath, title, dur, d), pos, pos + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            editor.setSelection((pos + 1).coerceAtMost(t.length))
            if (snap != null) pushUndo(snap)
            editor.refreshFlowLayout()
            scheduleSave()
            Toast.makeText(this, "已插入音频：$title", Toast.LENGTH_SHORT).show()
        } catch (e: Throwable) {
            Logs.e("FlowEditActivity", e, "插入音频失败")
            Toast.makeText(this, "音频插入失败", Toast.LENGTH_SHORT).show()
        }
    }

    /** 插入一个跳到其他笔记/卡片的按钮（类似知乎回答内跳转条）。 */
    private fun showNoteLinkPicker() {
        try {
            val all = Repo.allNotes().filter { it.deletedAt == 0L && it.id != noteId }
                .sortedByDescending { it.updatedAt }
            if (all.isEmpty()) {
                Toast.makeText(this, "没有可跳转的其他笔记", Toast.LENGTH_SHORT).show()
                return
            }
            fun insertLinkTo(target: Note) {
                val t = editor.text ?: return
                val a0 = minOf(editor.selectionStart, editor.selectionEnd).coerceIn(0, t.length)
                val b0 = maxOf(editor.selectionStart, editor.selectionEnd).coerceIn(0, t.length)
                val selected = if (b0 > a0) t.subSequence(a0, b0).toString().trim() else ""
                val label = selected.ifEmpty { target.title }.ifBlank { "跳转笔记" }.take(28)
                val snap = takeSnapshot()
                t.replace(a0, b0, Doc.PH.toString())
                t.setSpan(NoteLinkSpan(target.id, label, d), a0, a0 + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                editor.setSelection((a0 + 1).coerceAtMost(t.length))
                if (snap != null) pushUndo(snap)
                editor.refreshFlowLayout()
                scheduleSave()
                Toast.makeText(this, "已插入跳转按钮 → ${target.title.ifBlank { "笔记" }}", Toast.LENGTH_SHORT).show()
            }
            val ink = try { Themes.color(this, R.attr.cInk) } catch (_: Throwable) { android.graphics.Color.BLACK }
            val sub = try { Themes.color(this, R.attr.cSub) } catch (_: Throwable) { android.graphics.Color.GRAY }
            val search = android.widget.EditText(this).apply {
                hint = "搜索笔记标题或正文…"
                textSize = 14f
                setTextColor(ink)
                setHintTextColor(sub)
                setPadding(dp(10f), dp(8f), dp(10f), dp(8f))
                setSingleLine(true)
            }
            val listBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            val scroll = android.widget.ScrollView(this).apply {
                addView(listBox)
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(320f))
            }
            val root = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16f), dp(8f), dp(16f), dp(4f))
                addView(search, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
                addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8f) })
            }
            val dlgRef = arrayOfNulls<android.app.AlertDialog>(1)
            fun rebuildList(q: String) {
                listBox.removeAllViews()
                val query = q.trim().lowercase()
                val filtered = if (query.isEmpty()) all else all.filter { n ->
                    val title = n.title.lowercase()
                    var body = ""
                    if (query !in title) body = try { RichText.plain(n.content).lowercase() } catch (_: Throwable) { "" }
                    query in title || query in body
                }
                if (filtered.isEmpty()) {
                    listBox.addView(TextView(this@FlowEditActivity).apply {
                        text = "没有匹配的笔记"
                        textSize = 13f
                        setTextColor(sub)
                        setPadding(dp(8f), dp(14f), dp(8f), dp(14f))
                        gravity = Gravity.CENTER
                    }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
                } else for (n in filtered.take(80)) {
                    val title = n.title.ifBlank { "（无标题笔记）" }
                    val date = java.text.SimpleDateFormat("MM-dd", java.util.Locale.CHINA).format(java.util.Date(n.updatedAt))
                    val row = TextView(this@FlowEditActivity).apply {
                        text = "↗ $title    $date"
                        textSize = 14f
                        maxLines = 1
                        ellipsize = android.text.TextUtils.TruncateAt.END
                        setTextColor(ink)
                        setPadding(dp(8f), dp(12f), dp(8f), dp(12f))
                        background = androidx.core.content.ContextCompat.getDrawable(this@FlowEditActivity, R.drawable.bg_btn_line)
                        setOnClickListener {
                            dlgRef[0]?.dismiss()
                            insertLinkTo(n)
                        }
                    }
                    listBox.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6f) })
                }
            }
            rebuildList("")
            search.addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: android.text.Editable?) { rebuildList(s?.toString() ?: "") }
            })
            val dlg = android.app.AlertDialog.Builder(this)
                .setTitle("插入跳转按钮")
                .setView(root)
                .setNegativeButton("取消", null)
                .create()
            dlgRef[0] = dlg
            dlg.show()
        } catch (e: Throwable) {
            Logs.e("FlowEditActivity", e, "插入跳转按钮失败")
            Toast.makeText(this, "读取笔记列表失败", Toast.LENGTH_SHORT).show()
        }
    }

    private fun openLinkedNote(link: NoteLinkSpan) {
        try {
            saveNow()
            val target = Repo.allNotes().firstOrNull { it.id == link.targetId && it.deletedAt == 0L }
            if (target == null) {
                Toast.makeText(this, "目标笔记已不存在", Toast.LENGTH_SHORT).show()
                return
            }
            startActivity(android.content.Intent(this, FlowEditActivity::class.java).putExtra("id", target.id))
        } catch (e: Throwable) {
            Logs.e("FlowEditActivity", e, "打开跳转笔记失败")
            Toast.makeText(this, "跳转失败", Toast.LENGTH_SHORT).show()
        }
    }

    /** 展开折叠（含中间窄区限高检查）。 */
    private fun expandFold(fold: FoldSpan) {
        val t = editor.text ?: return
        val start = t.getSpanStart(fold)
        val end = t.getSpanEnd(fold)
        if (start < 0 || end <= start) return
        val hidden = android.text.SpannableStringBuilder(fold.hidden)
        // 中间窄区折叠：展开后内容高度不能超过所在横向区域高度
        val reg = try { editor.regionAtOffset(start) } catch (_: Throwable) { null }
        val cw = editor.contentWidthForMedia()
        if (reg != null && reg.x0 > 0.5f && reg.x1 < cw - 0.5f && reg.height < Float.MAX_VALUE / 2f) {
            val hNeed = editor.measureContentHeight(hidden, reg.width)
            if (hNeed > reg.height + 0.5f) {
                Toast.makeText(this, "中间窄区放不下展开内容；请把折叠移到左右区，或改用跳转按钮", Toast.LENGTH_LONG).show()
                return
            }
        }
        val snap = takeSnapshot()
        t.removeSpan(fold)
        t.replace(start, end, hidden)
        if (snap != null) pushUndo(snap)
        editor.refreshFlowLayout()
        rebuildFolds()
        scheduleSave()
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
                expandFold(fold)
                dlg.dismiss()
            }
        }
        dlg.show()
    }

    private fun foldSelection() {
        val t = editor.text ?: return
        val (a0, b) = editor.selectedRange()
        if (b - a0 < 2) {
            Toast.makeText(this, "先选中要折叠的内容", Toast.LENGTH_SHORT).show()
            return
        }
        // 保留第一行（视觉行）：折叠从选区起点所在视觉行的行尾开始
        val a = editor.visualLineEndAt(a0).coerceAtMost(b)
        if (b - a < 2) {
            Toast.makeText(this, "这段只有一行，没什么可折的", Toast.LENGTH_SHORT).show()
            return
        }
        val hidden = android.text.SpannableStringBuilder(t.subSequence(a, b))
        if (hidden.isBlank()) return
        if (hidden.toString().indexOf(RichText.FOLD_MARK) >= 0) {
            Toast.makeText(this, "选中的内容里已经有折叠标记了", Toast.LENGTH_SHORT).show()
            return
        }
        val fold = FoldSpan(hidden, d, "")
        val snap = takeSnapshot()
        val oldRestoring = restoring
        restoring = true
        try {
            t.replace(a, b, RichText.FOLD_MARK.toString())
            t.setSpan(fold, a, a + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            editor.setSelection((a + 1).coerceAtMost(t.length))
        } finally {
            restoring = oldRestoring
        }
        if (snap != null) pushUndo(snap)
        editor.refreshFlowLayout()
        rebuildFolds()
        scheduleSave()
        Toast.makeText(this, "已折叠（首行保留）· 点气泡展开，长按改标题", Toast.LENGTH_SHORT).show()
        if (try { Settings.foldAskTitle() } catch (_: Throwable) { false }) showFoldDialog(fold)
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
        val preview = ImageView(this).apply {
            adjustViewBounds = true
            maxHeight = dp(180f)
            setPadding(dp(4f), dp(6f), dp(4f), dp(6f))
        }
        box.addView(input)
        box.addView(displayCb)
        box.addView(preview)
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
                mathRenderer.render(tex, displayCb.isChecked, color, editor.baseFontPx) { bmp, err ->
                    if (dlgRef?.isShowing != true) return@render
                    preview.setImageBitmap(bmp)
                    status.text = if (err != null) "⚠ " + err else if (bmp != null) "预览渲染完成" else "预览为空"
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
            val snap = takeSnapshot()
            editSpan.latex = latex
            editSpan.display = display
            editSpan.bitmap = null
            editSpan.error = null
            editSpan.renderedColor = 0
            editSpan.queued = false
            if (snap != null) pushUndo(snap)
        } else {
            val ss = editor.selectionStart.coerceIn(0, t.length)
            val se = editor.selectionEnd.coerceIn(0, t.length)
            val a = minOf(ss, se)
            val b = maxOf(ss, se)
            val mark = RichText.MATH_MARK.toString()
            val ins = if (!display) mark else {
                val pre = if (a > 0 && t[a - 1] != '\n') "\n" else ""
                pre + mark + "\n"
            }
            t.replace(a, b, ins)
            val pos = a + ins.indexOf(RichText.MATH_MARK)
            val ns = MathSpan(latex, display, d)
            t.setSpan(ns, pos, pos + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            editor.setSelection((pos + 1).coerceAtMost(t.length))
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

    private fun updateMetaText() {
        try {
            val df = java.text.SimpleDateFormat("M月d日", java.util.Locale.CHINA)
            val ts = Repo.byId(noteId)?.updatedAt ?: System.currentTimeMillis()
            val len = if (::editor.isInitialized) (editor.text?.length ?: 0) else 0
            metaView?.text = df.format(java.util.Date(ts)) + " · " + len + " 字"
        } catch (_: Throwable) {}
    }

    // ───────────────────────── 本地 AI 控制台方法（只由主线程调用） ─────────────────────────

    private fun aiApplyStyle(t: android.text.Spannable, a: Int, b: Int, st: org.json.JSONObject) {
        if (a >= b) return
        aiResolveColor(st.opt("color"))?.let {
            val old = t.getSpans(a, b, TextColorSpan::class.java)
            old.forEach { t.removeSpan(it) }
            t.setSpan(TextColorSpan(it), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE or (0x20 shl 16))
        }
        if (st.has("sizeScale")) {
            val sc = st.optDouble("sizeScale", 1.0).toFloat().coerceIn(0.3f, 4f)
            t.setSpan(android.text.style.RelativeSizeSpan(sc), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        if (st.optBoolean("bold", false)) {
            val w = try { Settings.boldWeight() } catch (_: Throwable) { 0.45f }
            t.setSpan(BoldSpan(w), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        if (st.optBoolean("italic", false)) {
            val skew = try { Settings.italicSkew() } catch (_: Throwable) { 0.16f }
            t.setSpan(ItalicSpan(skew), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        if (st.optBoolean("underline", false)) t.setSpan(UnderlineGapSpan(), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        if (st.optBoolean("strike", false)) t.setSpan(StrikeStyleSpan(), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        if (st.optBoolean("shadow", false)) t.setSpan(ShadowSpan(), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    private fun aiResolveColor(v: Any?): Int? {
        try {
            when (v) {
                is Number -> return v.toInt() or 0xFF000000.toInt()
                is org.json.JSONArray -> {
                    val r = v.optInt(0, 0).coerceIn(0, 255)
                    val g = v.optInt(1, 0).coerceIn(0, 255)
                    val b = v.optInt(2, 0).coerceIn(0, 255)
                    val a = if (v.length() > 3) v.optInt(3, 255).coerceIn(0, 255) else 255
                    return (a shl 24) or (r shl 16) or (g shl 8) or b
                }
                is String -> {
                    val s = v.trim()
                    if (s.startsWith("#")) return android.graphics.Color.parseColor(s)
                    val rgb = Regex("^rgb\\(\\s*(\\d+)\\s*,\\s*(\\d+)\\s*,\\s*(\\d+)\\s*\\)$", RegexOption.IGNORE_CASE).matchEntire(s)
                    if (rgb != null) {
                        val r = rgb.groupValues[1].toInt().coerceIn(0, 255)
                        val g = rgb.groupValues[2].toInt().coerceIn(0, 255)
                        val b = rgb.groupValues[3].toInt().coerceIn(0, 255)
                        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                    }
                    val token = when (s.lowercase()) {
                        "ink" -> R.attr.cInk
                        "note_ink", "noteink" -> R.attr.cNoteInk
                        "sub", "subtext" -> R.attr.cSub
                        "accent" -> R.attr.cAccent
                        "page", "bg", "background" -> R.attr.cBg
                        "card" -> R.attr.cCard
                        "line" -> R.attr.cLine
                        "danger", "red" -> R.attr.cRed
                        else -> 0
                    }
                    if (s.equals("quote", true)) return RichText.QUOTE_TEXT
                    if (token != 0) {
                        val c = Themes.color(this, token)
                        return c
                    }
                    TextPalette.colorOf(s)?.let { return it }
                }
            }
        } catch (_: Throwable) {}
        return null
    }

    override fun aiState(): org.json.JSONObject {
        val out = org.json.JSONObject().put("ok", true)
        try {
            val t = editor.text
            out.put("noteId", noteId)
                .put("title", if (::titleView.isInitialized) titleView.text.toString() else note.title)
                .put("text", t?.toString() ?: "")
                .put("selectionStart", editor.selectionStart)
                .put("selectionEnd", editor.selectionEnd)
                .put("visiblePage", editor.visiblePage)
                .put("pageCount", editor.pageCount())
                .put("undoDepth", undoStack.size)
                .put("redoDepth", redoStack.size)
            val tools = org.json.JSONArray()
            for (tool in formatTools) tools.put(tool.id)
            out.put("tools", tools)
            val media = org.json.JSONArray()
            val res = editor.layoutSnapshot()
            val pg = res?.pages?.getOrNull(editor.visiblePage) ?: res?.pages?.firstOrNull()
            if (pg != null) {
                out.put("pageHeight", pg.height)
                for (pl in pg.placements) {
                    val e = pl.element ?: continue
                    val m = org.json.JSONObject()
                        .put("offset", pl.offset).put("x", pl.x).put("y", pl.y)
                        .put("width", pl.width).put("height", pl.height)
                        .put("kind", e.flowKind())
                        .put("shape", e.flowShape()).put("shapeRadius", e.flowShapeRadius())
                        .put("explicit", e.flowHasExplicitPlacement())
                    when (e) {
                        is FlowVideoSpan -> m.put("path", e.path).put("rotation", e.rotation)
                        is FlowGifSpan -> m.put("path", e.path)
                        is RichImageSpan -> m.put("path", e.path)
                    }
                    media.put(m)
                }
                val spans = if (t != null) t.getSpans(0, t.length, FlowElementSpan::class.java) else emptyArray()
                out.put("mediaSpans", spans.size)
            }
            out.put("media", media)
        } catch (t: Throwable) {
            out.put("ok", false).put("error", t.message ?: "state_failed")
        }
        return out
    }

    override fun aiSnapshotPng(): ByteArray? {
        return try {
            if (!::rootOuter.isInitialized) return null
            val v = rootOuter
            val w = v.width; val h = v.height
            if (w <= 0 || h <= 0) return null
            val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
            val c = android.graphics.Canvas(bmp)
            v.draw(c)
            val out = java.io.ByteArrayOutputStream()
            bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
            try { bmp.recycle() } catch (_: Throwable) {}
            out.toByteArray()
        } catch (_: Throwable) { null }
    }

    private fun aiFindMedia(args: org.json.JSONObject): FlowElementSpan? {
        val t = editor.text ?: return null
        val spans = t.getSpans(0, t.length, FlowElementSpan::class.java).sortedBy { t.getSpanStart(it) }
        val off = args.optInt("offset", -1)
        if (off >= 0) return spans.firstOrNull { t.getSpanStart(it) == off }
        val idx = args.optInt("mediaIndex", args.optInt("index", -1))
        if (idx >= 0) return spans.getOrNull(idx)
        return null
    }

    private fun aiInsertMediaSpan(span: FlowElementSpan, args: org.json.JSONObject, kind: String) {
        val t = editor.text ?: return
        val pos = editor.selectionStart.coerceIn(0, t.length)
        val cw = editor.contentWidthForMedia()
        val gap = editor.baseFontPx * FlowLayout.DEFAULT_MEDIA_GAP_EM
        val textGap = dp(Settings.mediaTextGapDp().toFloat())
        val rowY = editor.insertionRowY(pos)
        val anchorX = editor.insertionAnchorX(pos)
        val fallbackY = editor.insertionRowBottom(pos)
        if (args.has("width")) {
            val w = args.optDouble("width", span.flowWidthPx().toDouble()).toFloat().coerceAtLeast(8f)
            span.flowSetWidthPx(w)
        }
        val hasXY = args.has("x") && args.has("y")
        if (hasXY) {
            val x = args.optDouble("x", 0.0).toFloat().coerceIn(0f, cw.coerceAtLeast(0f))
            val y = args.optDouble("y", rowY.toDouble()).toFloat().coerceAtLeast(0f)
            span.flowSetPlacement(x, y)
        } else {
            MediaLayout.placeNew(t, span, cw, rowY, gap, anchorX, fallbackY, textGap.toFloat())
        }
        if (args.has("shape")) {
            val sh = args.optString("shape", MediaShape.RECT)
            val rad = args.optDouble("shapeRadius", 0.0).toFloat()
            span.flowSetShape(sh, rad)
        }
        val snap = takeSnapshot()
        t.insert(pos, Doc.PH.toString())
        t.setSpan(span, pos, pos + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        editor.setSelection((pos + 1).coerceAtMost(t.length))
        if (snap != null) pushUndo(snap)
        editor.refreshFlowLayout()
        editor.bindMediaHosts()
        scheduleSave()
    }

    private fun aiInsertImage(path: String, args: org.json.JSONObject) {
        val f = java.io.File(path)
        if (!f.exists() || f.length() <= 0) throw IllegalArgumentException("image_not_found")
        val maxW = (editor.width - editor.compoundPaddingLeft - editor.compoundPaddingRight - dp(8f)).coerceAtLeast(dp(120f))
        val ext = f.name.substringAfterLast('.', "").lowercase()
        if (ext == "gif") {
            val temp = FlowGifSpan(path, 1, Doc.FloatMode.LEFT, 0f)
            val ratio = temp.aspectRatio().coerceAtLeast(0.05f)
            val w = args.optInt("width", (maxW * 0.55f).toInt()).coerceIn(dp(20f), maxW)
            val hPx = w * ratio
            val lines = if (editor.baseFontPx > 0f) hPx / (editor.baseFontPx * 1.85f) else 0f
            aiInsertMediaSpan(FlowGifSpan(path, w, Doc.FloatMode.LEFT, lines, editor), args, "gif")
            return
        }
        val bmp = try { android.graphics.BitmapFactory.decodeFile(path) } catch (_: Throwable) { null }
            ?: throw IllegalArgumentException("image_decode_failed")
        val maxDim = Settings.insertImageMaxDim().coerceAtLeast(1)
        val up = try { Settings.decodeUpright(path, maxDim) } catch (_: Throwable) { null }
        val decoded = up ?: bmp
        val w = args.optInt("width", (maxW * 0.55f).toInt()).coerceIn(dp(20f), maxW)
        val hPx = w.toFloat() * decoded.height / decoded.width.coerceAtLeast(1)
        val lines = if (editor.baseFontPx > 0f) hPx / (editor.baseFontPx * 1.85f) else 0f
        aiInsertMediaSpan(RichImageSpan(this, decoded, path, w, Doc.FloatMode.LEFT, lines), args, "image")
    }

    private fun aiInsertVideo(path: String, args: org.json.JSONObject) {
        val f = java.io.File(path)
        if (!f.exists() || f.length() <= 0) throw IllegalArgumentException("video_not_found")
        val maxW = (editor.width - editor.compoundPaddingLeft - editor.compoundPaddingRight - dp(8f)).coerceAtLeast(dp(120f))
        val baseDeg = if (args.has("rotation")) args.optInt("rotation", 0) else null
        val temp = if (baseDeg != null) FlowVideoSpan(path, 1, Doc.FloatMode.LEFT, 0f, 0, baseDeg, trustedBaseRotation = true)
                   else FlowVideoSpan(path, 1, Doc.FloatMode.LEFT, 0f)
        val ratio = temp.aspectRatio().coerceIn(0.1f, 3f)
        val w = args.optInt("width", (maxW * 0.55f).toInt()).coerceIn(dp(20f), maxW)
        val hPx = w * ratio
        val lines = if (editor.baseFontPx > 0f) hPx / (editor.baseFontPx * 1.85f) else 0f
        val span = if (baseDeg != null) FlowVideoSpan(path, w, Doc.FloatMode.LEFT, lines, 0, baseDeg, trustedBaseRotation = true)
                   else FlowVideoSpan(path, w, Doc.FloatMode.LEFT, lines)
        temp.release()
        aiInsertMediaSpan(span, args, "video")
    }

    private fun aiInsertAudio(path: String, args: org.json.JSONObject) {
        val f = java.io.File(path)
        if (!f.exists() || f.length() <= 0) throw IllegalArgumentException("audio_not_found")
        val t = editor.text ?: return
        val pos = editor.selectionStart.coerceIn(0, t.length)
        val title = args.optString("title", f.nameWithoutExtension).ifBlank { "语音" }
        var dur = 0L
        try {
            val r = android.media.MediaMetadataRetriever()
            try {
                r.setDataSource(path)
                dur = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            } finally { try { r.release() } catch (_: Throwable) {} }
        } catch (_: Throwable) {}
        val snap = takeSnapshot()
        t.insert(pos, Doc.PH.toString())
        t.setSpan(FlowAudioSpan(path, title, dur, d), pos, pos + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        editor.setSelection((pos + 1).coerceAtMost(t.length))
        if (snap != null) pushUndo(snap)
        editor.refreshFlowLayout()
        scheduleSave()
    }

    override fun aiAction(action: String, args: org.json.JSONObject): org.json.JSONObject {
        val out = org.json.JSONObject()
        try {
            when (action) {
                "invoke_tool" -> {
                    val id = args.optString("tool", args.optString("id", ""))
                    val tool = formatTools.firstOrNull { it.id == id } ?: return out.put("ok", false).put("error", "unknown_tool")
                    if (tool.isEnabled?.invoke() == false) return out.put("ok", false).put("error", "tool_disabled")
                    tool.onClick()
                    formatPanel?.refreshStates()
                    scheduleSave()
                    return out.put("ok", true).put("tool", id)
                }
                "undo" -> { undo(); return out.put("ok", true) }
                "redo" -> { redo(); return out.put("ok", true) }
                "save" -> { saveNow(); return out.put("ok", true) }
                "new_page" -> { insertPageBreak(); return out.put("ok", true) }
                "set_text_color" -> {
                    val t = editor.text ?: return out.put("ok", false).put("error", "no_editor")
                    val color = aiResolveColor(args.opt("color"))
                        ?: return out.put("ok", false).put("error", "invalid_color")
                    if (args.has("start") && args.has("end")) {
                        val a = args.optInt("start", 0).coerceIn(0, t.length)
                        val b = args.optInt("end", a).coerceIn(0, t.length)
                        editor.setSelection(minOf(a, b), maxOf(a, b))
                    }
                    val (sa, sb) = editor.selectedRange()
                    if (sb <= sa) return out.put("ok", false).put("error", "selection_required")
                    val snap = takeSnapshot()
                    editor.applySelectionColor(color)
                    if (snap != null) pushUndo(snap)
                    scheduleSave()
                    return out.put("ok", true).put("color", String.format("#%08X", color))
                }
                "set_theme" -> {
                    val id = args.optString("id", args.optString("theme", ""))
                    if (id.isNotEmpty() && Themes.byId(this, id) == null)
                        return out.put("ok", false).put("error", "unknown_theme")
                    Themes.select(this, id)
                    scheduleSave()
                    rootOuter.post { try { recreate() } catch (_: Throwable) {} }
                    return out.put("ok", true).put("theme", id.ifEmpty { "default" })
                }
                "set_title" -> {
                    val txt = args.optString("text", args.optString("title", ""))
                    titleView.setText(txt)
                    return out.put("ok", true)
                }
                "set_text" -> {
                    val t = editor.text ?: return out.put("ok", false).put("error", "no_editor")
                    val snap = takeSnapshot()
                    val txt = args.optString("text", "")
                    editor.suppressBurnFx = true
                    editor.setTextProgrammatic(txt)
                    editor.suppressBurnFx = false
                    rebuildFolds()
                    if (snap != null) pushUndo(snap)
                    editor.refreshFlowLayout()
                    updateMetaText(); scheduleSave()
                    return out.put("ok", true).put("chars", txt.length)
                }
                "insert_text" -> {
                    val t = editor.text ?: return out.put("ok", false).put("error", "no_editor")
                    val txt = args.optString("text", "")
                    if (txt.isEmpty()) return out.put("ok", true).put("inserted", 0)
                    val a0 = if (args.has("at")) args.optInt("at", 0).coerceIn(0, t.length) else minOf(editor.selectionStart, editor.selectionEnd).coerceIn(0, t.length)
                    val b0 = if (args.has("at")) a0 else maxOf(editor.selectionStart, editor.selectionEnd).coerceIn(0, t.length)
                    val snap = takeSnapshot()
                    t.replace(a0, b0, txt)
                    val end = (a0 + txt.length).coerceAtMost(t.length)
                    args.optJSONObject("style")?.let { st -> aiApplyStyle(t, a0, end, st) }
                    editor.setSelection(end)
                    if (snap != null) pushUndo(snap)
                    editor.refreshFlowLayout()
                    updateMetaText(); scheduleSave()
                    return out.put("ok", true).put("inserted", txt.length).put("end", end)
                }
                "measure_text" -> {
                    val txt = args.optString("text", "")
                    val width = args.optDouble("width", editor.contentWidthForMedia().toDouble()).toFloat().coerceAtLeast(1f)
                    val scale = args.optDouble("sizeScale", 1.0).toFloat().coerceIn(0.3f, 4f)
                    val sp = android.text.SpannableStringBuilder(txt)
                    if (kotlin.math.abs(scale - 1f) > 0.001f) {
                        sp.setSpan(android.text.style.RelativeSizeSpan(scale), 0, sp.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                    val tp = android.text.TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG)
                    tp.typeface = editor.typeface
                    tp.textSize = editor.baseFontPx
                    val meas = AndroidFlowMeasurer(tp, editor.baseFontPx)
                    val cfg = FlowLayout.Config(
                        contentWidth = width,
                        baseFontPx = editor.baseFontPx,
                        lineSpacingMultiplier = editor.flowLineSpacing,
                        lineSpacingExtra = editor.flowLineSpacingExtra,
                        textMediaGapPx = 0f
                    )
                    val res = FlowLayout(meas).layout(sp, cfg)
                    val rows = res.pages.flatMap { it.rows }
                    val height = rows.lastOrNull()?.let { it.y + it.height } ?: 0f
                    val lines = rows.size
                    val cpl = if (lines > 0) ((txt.length + lines - 1) / lines) else 0
                    return out.put("ok", true).put("lines", lines).put("height", height.toDouble())
                        .put("charsPerLine", cpl).put("chars", txt.length)
                }
                "select" -> {
                    val t = editor.text ?: return out.put("ok", false).put("error", "no_editor")
                    val a = args.optInt("start", 0).coerceIn(0, t.length)
                    val b = args.optInt("end", a).coerceIn(0, t.length)
                    editor.requestFocus()
                    editor.setSelection(minOf(a, b), maxOf(a, b))
                    return out.put("ok", true)
                }
                "insert_image" -> { aiInsertImage(args.optString("path", ""), args); return out.put("ok", true) }
                "insert_video" -> { aiInsertVideo(args.optString("path", ""), args); return out.put("ok", true) }
                "insert_audio" -> { aiInsertAudio(args.optString("path", ""), args); return out.put("ok", true) }
                "insert_link" -> {
                    val targetId = args.optLong("targetId", args.optLong("id", -1L))
                    if (targetId <= 0) return out.put("ok", false).put("error", "targetId_required")
                    val label = args.optString("label", "")
                    val t = editor.text ?: return out.put("ok", false).put("error", "no_editor")
                    val pos = editor.selectionStart.coerceIn(0, t.length)
                    val snap = takeSnapshot()
                    t.insert(pos, Doc.PH.toString())
                    t.setSpan(NoteLinkSpan(targetId, label.ifBlank { "跳转笔记" }, d), pos, pos + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    editor.setSelection((pos + 1).coerceAtMost(t.length))
                    if (snap != null) pushUndo(snap)
                    editor.refreshFlowLayout(); scheduleSave()
                    return out.put("ok", true)
                }
                "insert_formula" -> {
                    val latex = args.optString("latex", "")
                    if (latex.isBlank()) return out.put("ok", false).put("error", "latex_required")
                    val display = args.optBoolean("display", false)
                    val t = editor.text ?: return out.put("ok", false).put("error", "no_editor")
                    val pos = editor.selectionStart.coerceIn(0, t.length)
                    val snap = takeSnapshot()
                    t.insert(pos, RichText.MATH_MARK.toString())
                    t.setSpan(MathSpan(latex, display, d), pos, pos + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    editor.setSelection((pos + 1).coerceAtMost(t.length))
                    if (snap != null) pushUndo(snap)
                    editor.refreshFlowLayout(); scheduleMathRenders(); scheduleSave()
                    return out.put("ok", true)
                }
                "newspaper_row" -> {
                    val t = editor.text ?: return out.put("ok", false).put("error", "no_editor")
                    val side = args.optString("side", "left").lowercase()
                    val isVideo = args.optString("kind", "").equals("video", true) ||
                        args.optString("path", "").lowercase().endsWith(".mp4") ||
                        args.optString("path", "").lowercase().endsWith(".webm")
                    var mediaPath = args.optString("path", args.optString("media", ""))
                    if (mediaPath.isEmpty()) {
                        val an = args.optString("asset", args.optString("assetId", ""))
                        if (an.isNotEmpty()) {
                            val f = java.io.File(java.io.File(filesDir, "ai_assets"), an.replace(Regex("[^A-Za-z0-9._-]"), "_"))
                            if (f.exists()) mediaPath = f.absolutePath
                        }
                    }
                    if (mediaPath.isEmpty() || !java.io.File(mediaPath).exists())
                        return out.put("ok", false).put("error", "media_not_found")
                    val cw = editor.contentWidthForMedia()
                    val pct = args.optDouble("widthPct", 42.0).coerceIn(15.0, 70.0).toFloat() / 100f
                    val w = (cw * pct).coerceIn(dp(60f).toFloat(), cw.coerceAtLeast(dp(60f).toFloat()))
                    val x = if (side == "right") (cw - w).coerceAtLeast(0f) else 0f
                    val res0 = editor.layoutSnapshot()
                    val pg0 = res0?.pages?.getOrNull(editor.visiblePage) ?: res0?.pages?.firstOrNull()
                    val baseH = pg0?.height ?: 0f
                    val rowGap = if (baseH > 0.5f) dp(Settings.flowLineSpacingExtraDp().toFloat()).toFloat() else 0f
                    val rowY = baseH + rowGap
                    val title = args.optString("title", "")
                    val body = args.optString("text", "")
                    val composed = when {
                        title.isNotEmpty() && body.isNotEmpty() -> title + "\n" + body
                        title.isNotEmpty() -> title
                        else -> body
                    }
                    val bodyStyle = args.optJSONObject("style")
                    val titleStyle = args.optJSONObject("titleStyle")
                    fun insertMediaAtEnd() {
                        editor.setSelection(t.length)
                        val ma = org.json.JSONObject()
                            .put("path", mediaPath).put("x", x.toDouble()).put("y", rowY.toDouble())
                            .put("width", w.toDouble())
                        if (args.has("shape")) ma.put("shape", args.optString("shape"))
                        if (args.has("shapeRadius")) ma.put("shapeRadius", args.optDouble("shapeRadius"))
                        if (args.has("rotation")) ma.put("rotation", args.optInt("rotation"))
                        if (isVideo) aiInsertVideo(mediaPath, ma) else aiInsertImage(mediaPath, ma)
                    }
                    fun insertTextAtEnd(): Int {
                        val snap = takeSnapshot()
                        val start = t.length
                        t.insert(start, composed)
                        val end = start + composed.length
                        if (bodyStyle != null) aiApplyStyle(t, start, end, bodyStyle)
                        if (titleStyle != null && title.isNotEmpty()) aiApplyStyle(t, start, (start + title.length).coerceAtMost(end), titleStyle)
                        editor.setSelection(end)
                        if (snap != null) pushUndo(snap)
                        editor.refreshFlowLayout()
                        updateMetaText(); scheduleSave()
                        return end
                    }
                    if (side == "right") {
                        insertTextAtEnd()
                        insertMediaAtEnd()
                    } else {
                        insertMediaAtEnd()
                        insertTextAtEnd()
                    }
                    val res1 = editor.layoutSnapshot()
                    val pg1 = res1?.pages?.getOrNull(editor.visiblePage) ?: res1?.pages?.firstOrNull()
                    return out.put("ok", true).put("side", side).put("rowY", rowY.toDouble())
                        .put("nextRowY", pg1?.height?.toDouble() ?: 0.0)
                }
                "set_media_rect" -> {
                    val el = aiFindMedia(args) ?: return out.put("ok", false).put("error", "media_not_found")
                    if (args.has("width")) el.flowSetWidthPx(args.optDouble("width").toFloat().coerceAtLeast(8f))
                    if (args.has("x") || args.has("y")) {
                        val nx = args.optDouble("x", el.flowX().toDouble()).toFloat()
                        val ny = args.optDouble("y", el.flowY().toDouble()).toFloat().coerceAtLeast(0f)
                        el.flowSetPlacement(nx.coerceAtLeast(0f), ny)
                    }
                    if (args.has("rotation") && el is FlowVideoSpan) {
                        val target = ((args.optInt("rotation", el.rotation) % 360) + 360) % 360
                        el.rotateBy(target - el.rotation)
                    }
                    editor.refreshFlowLayout(); scheduleSave()
                    return out.put("ok", true)
                }
                "set_media_shape" -> {
                    val el = aiFindMedia(args) ?: return out.put("ok", false).put("error", "media_not_found")
                    el.flowSetShape(args.optString("shape", MediaShape.RECT), args.optDouble("shapeRadius", 0.0).toFloat())
                    editor.refreshFlowLayout(); scheduleSave()
                    return out.put("ok", true)
                }
                "insert_fold" -> {
                    val t = editor.text ?: return out.put("ok", false).put("error", "no_editor")
                    val text = args.optString("text", "")
                    val title = args.optString("title", "")
                    if (text.isEmpty()) return out.put("ok", false).put("error", "text_required")
                    val pos = editor.selectionStart.coerceIn(0, t.length)
                    val snap = takeSnapshot()
                    t.insert(pos, RichText.FOLD_MARK.toString())
                    t.setSpan(FoldSpan(android.text.SpannableStringBuilder(text), d, title), pos, pos + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    editor.setSelection((pos + 1).coerceAtMost(t.length))
                    if (snap != null) pushUndo(snap)
                    editor.refreshFlowLayout(); rebuildFolds(); scheduleSave()
                    return out.put("ok", true)
                }
                else -> return out.put("ok", false).put("error", "unknown_action")
            }
        } catch (t: Throwable) {
            return out.put("ok", false).put("error", t.message ?: "action_failed")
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

    override fun onRetainCustomNonConfigurationInstance(): Any? {
        if (!::editor.isInitialized) return null
        return EditState(
            noteId,
            undoStack.toList(),
            redoStack.toList(),
            editor.selectionStart,
            editor.selectionEnd,
            if (::scrollView.isInitialized) scrollView.scrollY else 0,
            editor.visiblePage,
            restVideoPaused
        )
    }

    override fun onPause() {
        try { fullscreenVideo?.dismiss(); fullscreenVideo = null } catch (_: Throwable) {}
        dismissSelectionMenu()
        try { com.sideroca.shinian.magic.LiveMedia.setAllVideosPausedOnMain(true) } catch (_: Throwable) {}
        try { InlineVideoSound.setPaused(true) } catch (_: Throwable) {}
        try { AudioNotePlayer.stop() } catch (_: Throwable) {}
        try { if (::magic.isInitialized) magic.onPause() } catch (_: Throwable) {}
        hideHolePreview()
        if (wallVideoPath != null) {
            var handedBack = false
            if (isFinishing) {
                // 退出笔记回首页：如果首页卡片用的也是这段视频，把会话交还给 card:<id>，
                // 回去后同一播放器继续播放、进度不断。
                try {
                    val p = wallVideoPath!!
                    val cardSrc = DynamicWall.cardSource(filesDir, noteId, noteWall, Settings.noteCoverWall(noteId))
                    if (cardSrc != null && cardSrc.first.absolutePath == p) {
                        handedBack = VideoPlayback.handoff(
                            backgroundOwner(), "card:$noteId", p, DynamicWall.sourceKey(cardSrc.first)
                        )
                    }
                } catch (_: Throwable) {}
            }
            if (handedBack) {
                wallVideoToken = -1L
            } else {
                VideoPlayback.setPlaying(backgroundOwner(), false)
            }
        }
        // 内容变了 → 留下“打开时的样子”，下次进来能撤回上次修改
        try {
            if (!isChangingConfigurations && openedId > 0 && openedContent != null && ::editor.isInitialized) {
                val nowContent = RichText.toJsonKeeping(editor.text ?: "", d, extraJson)
                if (nowContent != openedContent) {
                    Settings.setPrevNote(openedId, openedTitle ?: titleView.text.toString(), openedContent)
                } else {
                    Settings.setPrevNote(openedId, null, null)
                }
            }
        } catch (e: Throwable) { Logs.w("FlowEditActivity", "离页留快照失败: ${e.message}") }
        saveNow()
        super.onPause()
    }

    override fun onBackPressed() {
        // 有文字/媒体选区时：返回键先取消选区，不直接退出笔记
        try {
            val (sa, sb) = editor.selectedRange()
            if (sb > sa) {
                val t = editor.text
                if (t != null) android.text.Selection.setSelection(t, sb.coerceIn(0, t.length))
                dismissSelectionMenu()
                return
            }
        } catch (_: Throwable) {}
        if (formatPanel?.onBackPressed() == true) return
        super.onBackPressed()
    }

    override fun onResume() {
        super.onResume()
        // 从自定义外观返回时重读行距/底部操作栏高度设置
        try { if (::editor.isInitialized) editor.flowLineSpacingExtra = dp(Settings.flowLineSpacingExtraDp().toFloat()).toFloat() } catch (_: Throwable) {}
        try {
            val bm = dp(Settings.flowPanelBottomMarginDp().toFloat())
            (formatPanel?.layoutParams as? LinearLayout.LayoutParams)?.let { it.bottomMargin = bm; formatPanel?.layoutParams = it }
            (selectionActionBar?.layoutParams as? LinearLayout.LayoutParams)?.let { it.bottomMargin = bm; selectionActionBar?.layoutParams = it }
        } catch (_: Throwable) {}
        formatPanel?.post { formatPanel?.refreshStates() }
        try { com.sideroca.shinian.magic.LiveMedia.setAllVideosPausedOnMain(false) } catch (_: Throwable) {}
        try { InlineVideoSound.setPaused(false) } catch (_: Throwable) {}
        try { if (::soundOverlay.isInitialized) { soundOverlay.invalidate(); if (::pageHost.isInitialized) pageHost.post { if (!pageTurning) updateRestMedia() } } } catch (_: Throwable) {}
        try { if (::magic.isInitialized) magic.onResume() } catch (_: Throwable) {}
        if (::pageHost.isInitialized) pageHost.postDelayed({ updateRestMedia() }, 160L)
        if (wallVideoPath != null && java.io.File(wallVideoPath!!).exists()) {
            if (bgVideo.isAvailable) bindBackgroundVideoSurface()
            else bindBackgroundVideo(java.io.File(wallVideoPath!!))
        }
    }

    override fun onStart() {
        super.onStart()
        AiApiBridge.attach(this)
    }

    override fun onStop() {
        AiApiBridge.detach(this)
        try { saveNow() } catch (_: Throwable) {}
        super.onStop()
    }

    override fun onDestroy() {
        saveHandler.removeCallbacksAndMessages(null)
        try { if (::magic.isInitialized) { magic.listener = null; magic.shutdown() } } catch (_: Throwable) {}
        try { AudioNotePlayer.onStateChanged = null; AudioNotePlayer.stop() } catch (_: Throwable) {}
        try { AiApiBridge.detach(this) } catch (_: Throwable) {}
        try { stopBackgroundVideo() } catch (_: Throwable) {}
        try { InlineVideoSound.stopAll() } catch (_: Throwable) {}
        try { if (::mathRenderer.isInitialized) mathRenderer.destroy() } catch (_: Throwable) {}
        super.onDestroy()
    }
}

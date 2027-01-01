package com.sideroca.shinian

import com.sideroca.shinian.paper.PaperBackdropPainter

import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import com.sideroca.shinian.editor.audio.AmbientAudioController
import com.sideroca.shinian.ui.HomePageSpec
import com.sideroca.shinian.ui.PageSpecDialogs
import com.sideroca.shinian.ui.UiControlRuntime
import com.sideroca.shinian.ui.UiControlTags
import com.sideroca.shinian.ui.UiHitOverlay
import com.sideroca.shinian.ui.UiPageSpecRenderer
import com.sideroca.shinian.ui.shinianUiThemeTokens
import com.sideroca.shinian.core.ui.UiActionRegistry
import com.sideroca.shinian.core.ui.UiPageSpec
import com.sideroca.shinian.core.ui.UiNode
import com.sideroca.shinian.editor.audio.AmbientConfig
import com.sideroca.shinian.editor.audio.AmbientAudioStore
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import java.io.File
import kotlin.math.abs

class MainActivity : AppCompatActivity() {

    private val d by lazy { resources.displayMetrics.density }
    private fun dp(v: Float) = (v * d).toInt()

    /** rowsBox 现在延伸到屏幕底边（为了最外围笔记可触摸）；网格/视角/黑洞默认位仍按「减去底部 74dp」算 */
    private fun canvasH(box: View): Int = (box.height - dp(74f)).coerceAtLeast(1)

    private var firstRows = true
    private var curPage = 1L
    private var themeVersion = -1
    /** 非空 = 现在打开的是某个文件夹的画布页（新“文件夹首页”）；空 = 普通首页 */
    private var folderScope: String? = null
    private var autoNotePos = HashMap<Long, IntArray>()
    private var autoFolderPos = HashMap<String, IntArray>()

    private fun scopeFolders(): List<FolderEntity> =
        folderScope?.let { Repo.childFolders(it) } ?: Repo.topFolders(curPage)

    private fun scopeNotes(): List<Note> =
        folderScope?.let { Repo.inFolder(it) } ?: Repo.homeNotes().filter { it.pageId == curPage }

    /** 打开某个文件夹的新画布页（支持嵌套：再点里面的子文件夹继续开下一层） */
    private fun openFolder(name: String) {
        startActivity(Intent(this, MainActivity::class.java).putExtra("folder", name))
    }

    private fun restorePageBarVisibility() {
        findViewById<View>(R.id.pageBar).visibility =
            if (folderScope != null) View.GONE else View.VISIBLE
    }

    /** 文件夹块上的数量 = 该文件夹 + 所有子文件夹里的笔记总数 */
    private fun subtreeCountMap(): HashMap<String, Int> {
        val all = Repo.folders()
        val direct = HashMap<String, Int>()
        Repo.counts().forEach { direct[it.folder] = it.cnt }
        val children = all.groupBy { it.parent }
        val memo = HashMap<String, Int>()
        fun calc(name: String, path: HashSet<String>): Int {
            memo[name]?.let { return it }
            if (!path.add(name)) return direct[name] ?: 0
            var total = direct[name] ?: 0
            for (c in children[name].orEmpty()) total += calc(c.name, path)
            path.remove(name)
            memo[name] = total
            return total
        }
        all.forEach { calc(it.name, HashSet()) }
        return memo
    }
    /** 防止 rowsBox 还没测量时反复 post 渲染（首屏重建两次会把入场动画直接抹掉） */
    private var renderQueued = false
    /** 视角“适应内容”的动画（双击空白 / 整理后归位） */
    private var canvasAnim: android.animation.ValueAnimator? = null

    // 外观已搬去独立的 LookActivity（原来贴在底部的半屏面板作废）

    // ===== 拖拽状态（自由摆放：幽灵层 + 落点即定）=====
    private val blockViews = LinkedHashMap<String, View>()
    private var dragGhost: View? = null
    private var dragOriginal: View? = null
    private var dragFolder: FolderEntity? = null
    private val hostLoc = IntArray(2)
    private var grabDX = 0f
    private var grabDY = 0f
    private var trashHot = false
    private var dragNote: Note? = null
    /** 拖拽幽灵的实时视频会话（拖动中继续播放封面视频，松手释放） */
    private var dragGhostLiveOwner: String? = null
    private val noteViews = mutableListOf<View>()
    /** 首页卡片翻转原型：记住已翻到背面的笔记 id（内存态，重建首页时保持当前面）。 */
    private val flippedNoteIds = HashSet<Long>()

    /**
     * 原型事件回调：点击卡片背面时触发。
     * 返回 true = 已处理（后续可在这里打开「背面笔记」/自由文本编辑器）；
     * 返回 false / 未设置 = 走默认的原型占位弹窗。
     */
    var onNoteBackFaceClick: ((Note) -> Boolean)? = null

    /** 首页卡片视频缩略图（封面继承内部视频 / 独立封面视频） */
    private class CardVideoHolder(
        val noteId: Long,
        val block: FrameLayout,
        val file: java.io.File,
        val kind: String
    ) {
        var texture: android.view.TextureView? = null
        var image: android.widget.ImageView? = null
        var anim: android.graphics.drawable.AnimatedImageDrawable? = null
        var videoW = 0
        var videoH = 0
        var visible = false
        var cropX = 0.5f
        var cropY = 0.5f
        var cropZ = 1f
        var matrixApplied = false
        var videoToken = -1L
        /** 这张卡片自己的封面视频声音开关；多张卡片可以同时为 true（允许同时多路音频） */
        var soundOn = false
        /** 视频是否已经出过第一帧（未出帧前 TextureView 透明，露出首帧占位） */
        var frameShown = false
    }

    private val cardVideos = HashMap<Long, CardVideoHolder>()
    private val ghostFrameCache = HashMap<String, android.graphics.Bitmap?>()
    private val firstFrameExec = java.util.concurrent.Executors.newSingleThreadExecutor()
    private var homeAmbientConfig: AmbientConfig = AmbientConfig()
    private var homeAmbientKey: String = ""
    private var homeAmbientSig: String = ""
    /** 最近一次出声的卡片：点空白静音后记住它，按音量上键可以恢复出声 */
    private var lastAudibleCardId = -1L
    private var cardAudioMutedByBlank = false
    private var volumeUpUnmuteHandled = false
    // 同时解码播放的可见卡片视频上限（用户要求 8 张；超过设备解码器能力时 MediaPlayer 会报错跳过，不会崩）
    private val maxCardVideos = 8
    private val folderCountViews = HashMap<String, TextView>()
    /** 上次渲染时的数据/设置签名：onResume 没变化就不整页重建，避免“回来一滑就分裂/闪” */
    private var lastRenderSig = ""
    /** 直接命中：内容可能画在 rowsBox 布局边界外，正常子树分不到触摸；这里按屏幕矩形直接派给块 */
    private var directTarget: View? = null
    private val directLoc = IntArray(2)
    private var directSx = 1f
    private var directSy = 1f
    /** 空白拖拽走了 Activity 级兜底：画布缩放 <1 时，CanvasView 的触摸框会缩小，边缘空白收不到事件 */
    private var canvasDirect = false
    /** 「外观」连点防抖：避免一次没看到转场就连开好几个设置页 */
    private var lastAppearTap = 0L

    // ===== 首页卡片长按快捷编辑（背景/封面/视频取景，不必先进笔记）=====
    private var pendingPickNoteId = -1L
    private var pendingImageCropNoteId = -1L
    private var pendingVideoCropNoteId = -1L
    private var pendingVideoCropKind = "note"

    private val homeNoteImagePick = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val id = pendingPickNoteId
        pendingPickNoteId = -1L
        if (uri != null && id > 0L) beginHomeNoteImageCrop(uri, id)
    }
    private val homeNoteGifPick = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val id = pendingPickNoteId
        pendingPickNoteId = -1L
        if (uri != null && id > 0L) applyHomeNoteGif(uri, id)
    }
    private val homeNoteVideoPick = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val id = pendingPickNoteId
        pendingPickNoteId = -1L
        if (uri != null && id > 0L) applyHomeNoteVideo(uri, id)
    }
    private val homeCoverVideoPick = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val id = pendingPickNoteId
        pendingPickNoteId = -1L
        if (uri != null && id > 0L) applyHomeCoverVideo(uri, id)
    }
    private val homeImageCropResult = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val id = pendingImageCropNoteId
        pendingImageCropNoteId = -1L
        if (res.resultCode == android.app.Activity.RESULT_OK && id > 0L) {
            Repo.byId(id)?.let { n ->
                n.wall = "custom"
                Repo.update(n)
            }
            refreshHomeAfterCardEdit()
            Toast.makeText(this, "已更新卡片背景图", Toast.LENGTH_SHORT).show()
        }
    }
    private val homeVideoCropResult = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val id = pendingVideoCropNoteId
        val kind = pendingVideoCropKind
        pendingVideoCropNoteId = -1L
        if (res.resultCode == android.app.Activity.RESULT_OK && id > 0L) {
            val i = res.data
            val fx = i?.getFloatExtra("focusX", 0.5f) ?: 0.5f
            val fy = i?.getFloatExtra("focusY", 0.5f) ?: 0.5f
            val z = i?.getFloatExtra("zoom", 1f) ?: 1f
            when (kind) {
                "cover" -> {
                    Settings.setNoteCoverCrop(id, fx, fy, z)
                    Settings.setNoteCoverWall(id, DynamicWall.PAGE_VIDEO)
                    Toast.makeText(this, "已设置独立封面视频（含取景）", Toast.LENGTH_SHORT).show()
                }
                "card" -> {
                    Settings.setNoteCardVideoCrop(id, fx, fy, z)
                    Toast.makeText(this, "已更新封面取景", Toast.LENGTH_SHORT).show()
                }
                "gifcard" -> {
                    Settings.setNoteCardGifCrop(id, fx, fy, z)
                    Toast.makeText(this, "已更新动态图封面取景", Toast.LENGTH_SHORT).show()
                }
                "gifbg" -> {
                    Settings.setNoteGifCrop(id, fx, fy, z)
                    Toast.makeText(this, "已更新动态图背景取景", Toast.LENGTH_SHORT).show()
                }
                else -> {
                    Settings.setNoteDynCrop(id, fx, fy, z)
                    Toast.makeText(this, "已更新笔记视频取景", Toast.LENGTH_SHORT).show()
                }
            }
            refreshHomeAfterCardEdit()
        }
    }

    // ===== 画布（缩放/拖动）=====
    /** 画布缩放的上下限。「无限变小」是用户明确要的 —— 0.1 已经足够把整张纸收进视野 */
    private val minZoom = 0.1f
    private val maxZoom = 4f

    private var canvasScale: Float
        get() = canvasView.state.scale
        set(v) { canvasView.state = canvasView.state.copy(scale = v) }
    private var canvasTx: Float
        get() = canvasView.state.tx
        set(v) { canvasView.state = canvasView.state.copy(tx = v) }
    private var canvasTy: Float
        get() = canvasView.state.ty
        set(v) { canvasView.state = canvasView.state.copy(ty = v) }
    private lateinit var canvasView: CanvasView
    /** 数据库是否已经安全打开；失败时 onResume 不再碰 Repo，避免二次崩溃 */
    private var repoReady = false

    // ===== 首页壁纸边缘长按慢速平移（笔记/卡片保持不动）=====
    private var wallPanX = 0.5f
    private var wallExtraX = 0f
    /** 上一张显示的静态壁纸指纹：相同图片换页时保留当前 pan，不跳位置 */
    private var lastStaticWallKey: String? = null
    private val wallImageKeyCache = HashMap<String, String>()
    private var animatedWall: android.graphics.drawable.AnimatedImageDrawable? = null
    private var wallPlayer: android.media.MediaPlayer? = null
    private var wallVideoPath: String? = null
    private var wallVideoKey: String? = null
    /** 视频壁纸带音轨时，右下角音频按钮可按需出现并切换声音（默认仍静音循环）。 */
    private var wallVideoHasAudio = false
    private var wallVideoSoundOn = false
    /** 当前绑定的壁纸视频属于哪一页（切换页面时 curPage 先变，布局回调不能拿新页取景套旧视频） */
    private var wallVideoTarget = "page"
    private var wallVideoW = 0
    private var wallVideoH = 0
    private var wallHoldCandidate = false
    private var wallHoldTriggered = false
    private var wallHoldSide = 0
    private var wallHoldDownX = 0f
    private var wallHoldDownY = 0f
    private var wallHoldRunnable: Runnable? = null
    private var wallPanAnimator: android.animation.ValueAnimator? = null
    private var wallPanSliderWrap: FrameLayout? = null
    private var wallPanSlider: android.widget.SeekBar? = null
    private var wallAudioBtn: FrameLayout? = null
    private var wallAudioIcon: android.widget.ImageView? = null
    private var wallAudioBadge: android.widget.TextView? = null
    private var wallAudioIconKey: String = ""
    private var wallAudioAnim: android.graphics.drawable.Drawable? = null
    private var wallPanHideRunnable: Runnable? = null
    private var wallSliderDragging = false
    /** #37 滑条显示期间被临时隐身/降透明的首页 UI 视图及其原始状态 */
    private val wallSliderUiSaved = java.util.IdentityHashMap<android.view.View, Pair<Int, Float>>()
    private var wallSliderUiApplied = false
    /** 滑条存在期间点击屏幕：本次手势只负责收起滑条，吞掉后续 MOVE/UP 防止误触 */
    private var wallSliderDismissSwallow = false
    private var updatingWallSlider = false
    private var audioLinkOverlay: AudioLinkOverlay? = null
    private var audioBtnGestureActive = false
    private var audioBtnGestureDragging = false
    private var audioBtnDownX = 0f
    private var audioBtnDownY = 0f
    private var audioBtnGestureTargetId = -1L
    private var audioBtnAnchorX = 0f
    private var audioBtnAnchorY = 0f

    private fun withAlpha(c: Int, a: Int): Int =
        (c and 0x00FFFFFF) or (a.coerceIn(0, 255) shl 24)

    /** 当前首页页面自己的皮肤 target（page:<id>；旧数据退回 page） */
    private fun curPageTarget(): String = Settings.pageTarget(curPage)

    /**
     * 「纸」有多大（局部坐标允许的范围 = 这个倍数 × 一屏）。
     *
     * ⚠️ **不要改回 1** —— 那正是用户实测到的"松手时位移"的来源：
     *   纸只有一屏大时，把块往屏幕边缘拖会被 `coerceIn` **硬夹回来**；
     *   缩放之后更明显（scale=2 时屏幕右半边的局部坐标必然超界 → 拖到右半屏必被夹）。
     */
    private val paperSpan = 100f
    private lateinit var scaleDetector: android.view.ScaleGestureDetector
    /** ScaleGestureDetector 的真实进行状态；不用 isInProgress 直接判断，避免复杂交互后残留 true */
    private var scaleGestureActive = false
    /** 这一次双指缩放开始时的比例：结束时判断这次是放大还是缩小 */
    private var scaleAtGestureBegin = 1f

    // ===== 首页内搜索模式 =====
    private var searchMode = false
    private var searchImeWasOpen = false
    /** UI 自由化首页试点：动作表（命中层/将来 UI 编辑器/AI 共用） */
    private val uiActions = UiActionRegistry()
    private val sHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var sPending: Runnable? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        Themes.applyTheme(this)
        themeVersion = Themes.version
        super.onCreate(savedInstanceState)
        // 首页壁纸要铺到状态栏后面：单层 bgImage 画满整窗，状态栏透明。
        // 这是“状态栏继续显示壁纸、又不出现两层错位重影”的正解。
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        Settings.init(this)
        folderScope = if (intent.hasExtra("folder")) (intent.getStringExtra("folder") ?: "") else null
        if (!initRepoWithRecovery()) return
        if (folderScope != null && Repo.folders().none { it.name == folderScope }) {
            finish()
            return
        }
        // ★ 数据保险：版本升级 / 每天首次启动，在后台留一份完整快照（不阻塞开屏）
        Thread {
            try {
                Backup.autoIfDue(applicationContext)
            } catch (t: Throwable) {
                Logs.e("MainActivity", t, "自动快照启动失败")
            }
        }.start()
        Logs.i("App", "拾念启动 v" + BuildConfig.VERSION_NAME + " · 笔记 " + Repo.allNotes().size + " 条")
        setContentView(R.layout.activity_main)
        applyHomeChromePageSpec()
        applyHomePageBarPageSpec()
        applyHomeTopBarPageSpec()
        applyHomeSearchLayerPageSpec()
        applyHomeCanvasPageSpec()
        findViewById<View>(android.R.id.content)?.post {
            try {
                com.sideroca.shinian.ui.UiMotionPlayer.playEnter(
                    findViewById(android.R.id.content),
                    com.sideroca.shinian.core.ui.UiMotionSpec(type = "fade", durationMs = 220)
                )
            } catch (_: Throwable) {}
        }
        applyEdgeInsets()
        setupFolderScopeUi()
        // 长按首页标题「拾念」：开启自定义模式并召唤悬浮球（之后可拖到任意页面）
        val homeTitle = findViewById<TextView>(R.id.tvTitle)
        if (folderScope == null) {
            homeTitle.isLongClickable = true
            homeTitle.setOnLongClickListener {
                Settings.setUiEditEntryBall(true)
                UiEditHost.syncBall(this)
                it.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                Toast.makeText(this, "已开启自定义模式：点击悬浮球打开卡片，可拖动/编辑/删除", Toast.LENGTH_SHORT).show()
                true
            }
        }
        canvasView = findViewById(R.id.rowsBox)
        canvasView.onTransformChanged = {
            applyCanvas()
            refreshCardVideos()
        }
        canvasView.onDoubleTap = { fitCanvas(canvasView) }
        // 点击卡片以外的空白区域：把所有卡片视频静音（继续播放，不暂停、不改进度）
        canvasView.onTapEmpty = { showWallControlsOnTap() }
        findViewById<ImageView>(R.id.bgImage)?.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            if (DynamicWall.kind(Settings.wall(Settings.pageTarget(curPage))) == "gif") applyGifWallMatrixRetry(8)
            else applyWallpaperPanMatrix()
        }
        setupDynamicWallVideo()
        setupWallPanSlider()
        // 双指缩放期间禁止 CanvasView 再用单指流平移：split-motion 会把第一根手指
        // 作为单指事件送来，和 ScaleGestureDetector 同时改 tx/ty，缩放时位置会来回闪。
        canvasView.isScaleInProgress = { scaleGestureActive }

        // 「外观」现在是一个**独立整页**（原来贴在底部的半屏面板已作废）
        findViewById<TextView>(R.id.btnAppear).setOnClickListener {
            val now = android.os.SystemClock.uptimeMillis()
            if (now - lastAppearTap < 600L) return@setOnClickListener
            lastAppearTap = now
            startActivity(Intent(this, LookActivity::class.java).putExtra("pageId", curPage))
        }
        Touch.press(findViewById(R.id.btnAppear), 0.95f)

        val fab = findViewById<TextView>(R.id.fabAdd)
        fab.setOnClickListener { askNewFolder() }
        Touch.press(fab, 0.92f)
        // 试验田备用入口：长按左上角版本号（主入口在外观页里）
        // 长按左上角版本号：试验田 / 运行监测 / 运行日志
        findViewById<TextView>(R.id.tvInfo).setOnLongClickListener {
            PageSpecDialogs.choice(
                this, "dialog.home.tools", "拾念 · 工具",
                listOf("物理试验页", "运行监测（录制 12 秒）", "运行日志"),
                cancelLabel = null
            ) { w ->
                when (w) {
                    0 -> openLab()
                    1 -> startActivity(Intent(this, DiagnosticsActivity::class.java))
                    else -> startActivity(Intent(this, LogActivity::class.java))
                }
            }
            true
        }
        curPage = Settings.currentPage()

        // ── 垃圾桶 → 固定黑洞 ──
        // 黑洞画在覆盖层上；垃圾桶原来的图标全部隐藏，只留 trashDisc 当"位置锚点"
        holeView = findViewById(R.id.holeView)
        // 设置里可以完全隐藏主页黑洞：一进来就按设置摆好，避免首帧闪一下
        applyHoleHiddenState()
        // 不在首页常驻 RenderEffect：缩放/拖动时它会让整层画面闪；拖动洞的弯折由整页网格快照负责
        holeView.lensTarget = null
        findViewById<android.widget.ImageView>(R.id.trashCan).visibility = View.GONE
        findViewById<TextView>(R.id.trashX).visibility = View.GONE
        findViewById<FrameLayout>(R.id.trashDisc).background = null
        holeView.post { placeHole() }
        // 根布局尺寸变化（旋转 / 键盘开合）时重新摆洞：否则它会留在旧坐标，或者被屏幕裁掉
        findViewById<View>(android.R.id.content).addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
            if (r - l != or - ol || b - t != ob - ot) {
                holeView.post { placeHole() }
            }
        }

        // 底部搜索条（留在本页：搜索模式）/ 正文字体 / 备份与恢复 / 回收站
        findViewById<TextView>(R.id.btnSearchBar).setOnClickListener { enterSearch() }
        Touch.press(findViewById(R.id.btnSearchBar), 0.97f)
        // 退出搜索：点空白处（不再有「取消」按钮，搜索框长度固定）；返回键同样有效
        findViewById<View>(R.id.searchLayer).setOnClickListener { exitSearch() }
        findViewById<View>(R.id.searchScroll).setOnClickListener { exitSearch() }
        findViewById<View>(R.id.searchResults).setOnClickListener { exitSearch() }
        findViewById<TextView>(R.id.fabAdd2).setOnClickListener { askNewFolder() }
        Touch.press(findViewById(R.id.fabAdd2), 0.92f)
        findViewById<EditText>(R.id.etSearchBox).addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                sPending?.let { sHandler.removeCallbacks(it) }
                val r = Runnable { runSearchNow(findViewById<EditText>(R.id.etSearchBox).text.toString().trim()) }
                sPending = r
                sHandler.postDelayed(r, 220)
            }
        })
        // 正文字体 / 备份与恢复 / 回收站 已搬去外观页（它们本来就是"设置"）
        // 整理：短按 = 经典整理；长按 = 选择整理方式（经典 / 时间线）
        findViewById<TextView>(R.id.btnTidy).setOnClickListener { tidyUp(TidyMode.CLASSIC) }
        findViewById<TextView>(R.id.btnTidy).setOnLongClickListener {
            showTidyModeDialog()
            true
        }
        Touch.press(findViewById(R.id.btnTidy), 0.95f)

        // UI 自由化首页试点：给 5 个入口挂稳定 controlId，后续由 UiControlRuntime 按 pack 覆盖
        UiControlTags.tag(findViewById(R.id.btnSearchBar), "home.search")
        UiControlTags.tag(findViewById(R.id.btnAppear), "home.appearance")
        UiControlTags.tag(findViewById(R.id.btnTidy), "home.tidy")
        UiControlTags.tag(findViewById(R.id.fabAdd), "home.new_folder")
        UiControlTags.tag(findViewById(R.id.fabAdd2), "home.new_search_folder")
        findViewById<View>(R.id.searchLayer)?.let { UiControlTags.tag(it, "home.surface.search") }
        UiControlTags.tag(findViewById(R.id.bgBase), "home.surface.base")
        UiControlTags.tag(findViewById(R.id.mainContent), "home.surface.page")
        try { UiControlRuntime.migrateLegacySkinIfNeeded(this) } catch (_: Throwable) {}
        UiControlRuntime.applyPage(this, findViewById(android.R.id.content), UiControlRuntime.HOME_PAGE)
        setupHomeUiActions()
        UiHitOverlay.install(findViewById(android.R.id.content), UiControlRuntime.HOME_PAGE, uiActions)
        findViewById<View>(android.R.id.content).post {
            try { UiControlRuntime.applyPage(this, findViewById(android.R.id.content), UiControlRuntime.HOME_PAGE) } catch (_: Throwable) {}
        }

        val box = findViewById<FrameLayout>(R.id.rowsBox)

        // 画布：恢复上次的缩放/位移
        val cp = getSharedPreferences("canvas", MODE_PRIVATE)
        // 旧版本可能把失控的 tx/ty 存进 prefs（实测出现过 7 千万）；读的时候先拦掉 NaN/Inf 和超界
        canvasScale = cp.getFloat("s", 1f).let {
            if (it.isFinite()) it.coerceIn(minZoom, maxZoom) else 1f
        }
        canvasTx = cp.getFloat("x", 0f).let { if (it.isFinite()) it else 0f }
        canvasTy = cp.getFloat("y", 0f).let { if (it.isFinite()) it else 0f }

        // 双指缩放（以手指焦点为中心，0.5x ~ 4x）
        scaleDetector = android.view.ScaleGestureDetector(this, object : android.view.ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScaleBegin(d: android.view.ScaleGestureDetector): Boolean {
                scaleGestureActive = true
                scaleAtGestureBegin = canvasScale
                // 双指缩放开始：中止首页卡片可能还在继续的翻转惯性，避免一边甩卡一边缩放画布
                abortCardFlipInertia()
                return true
            }

            override fun onScaleEnd(d: android.view.ScaleGestureDetector) {
                scaleGestureActive = false
                // 以「缩小」结束的手势，再兜一次底：手指最后几帧可能没走 onScale
                if (canvasScale < scaleAtGestureBegin - 0.001f) revealContentIfFits()
            }

            override fun onScale(d: android.view.ScaleGestureDetector): Boolean {
                canvasAnim?.cancel()
                // 先夹一次：旧 prefs / 上一次失控的值会在这里被拉回纸面附近，
                // 否则 flX 会变成几千万，缩放焦点直接飞掉。
                clampCanvas()
                val old = canvasScale
                val ns = (old * d.scaleFactor).coerceIn(minZoom, maxZoom)
                if (abs(ns - old) < 0.001f) return true
                // ★ 手指落在离内容很远的空白处时，焦点会贴着屏幕边缘，缩放会把整簇内容推到视野外。
                //   把焦点夹到「内容包围盒 + 48dp」内：仍然跟手，但不会把内容越推越远。
                val cb = contentBoundsInViewport(box)
                val focusBounds = cb?.let {
                    CanvasMath.Bounds(it.left, it.top, it.right, it.bottom)
                }
                val st = CanvasMath.zoomAt(
                    CanvasMath.State(canvasScale, canvasTx, canvasTy),
                    d.focusX, d.focusY,
                    box.left.toFloat(), box.top.toFloat(),
                    d.scaleFactor,
                    minZoom, maxZoom,
                    focusBounds,
                    dp(48f).toFloat()
                )
                canvasScale = st.scale
                canvasTx = st.tx
                canvasTy = st.ty
                applyCanvas()
                // 缩小到「内容已经装得下」时，顺手把视角收进来，
                // 避免最右/最下的卡片被屏幕边缘切掉。
                if (ns < old) revealContentIfFits()
                return true
            }
        })


        applyLook()
        // 首屏只由 onResume 渲染一次：onCreate 再调一次会把刚启动的入场动画整体重建掉
        applyCanvas()
        box.post { applyCanvas() }

        val crash = getSharedPreferences("crash", MODE_PRIVATE).getString("last", null)
        if (!crash.isNullOrEmpty()) {
            // 启动时只弹一次：取出后立即消费，避免每次重建/更新软件都重复弹同一条旧崩溃。
            // 完整现场仍保留在 lastLog 中，可从「运行日志 → 上次崩溃」查看。
            getSharedPreferences("crash", MODE_PRIVATE).edit().remove("last").apply()
            showCrashDialog(crash)
        }
    }

    /**
     * 打开数据库；如果升级迁移/旧库损坏导致失败，先用「升级前原样快照」
     * 自动恢复一次，再重试。
     *
     * 用户最在意的事：更新不能把已经写下的内容弄丢。原先虽然会在开库前
     * 复制一份 .db，但迁移失败时 App 直接起不来，那份快照用户拿不到。
     * 现在把它接成自动自救：能恢复就恢复，恢复不了才弹窗说明。
     */
    private fun initRepoWithRecovery(): Boolean {
        try {
            Repo.init(this)
            repoReady = true
            return true
        } catch (t: Throwable) {
            Logs.e("MainActivity", t, "数据库打开失败，尝试恢复升级前快照")
            Repo.resetForRecovery()
            // 从新到旧逐份试：最新那份可能正是坏库的副本，不能只试一份
            for (snap in Backup.listPreopen(this).take(8)) {
                Repo.resetForRecovery()
                if (!Backup.restorePreopen(this, snap)) continue
                try {
                    Repo.init(this)
                    repoReady = true
                    Toast.makeText(
                        this,
                        "检测到升级异常，已自动恢复到：" + snap.name,
                        Toast.LENGTH_LONG
                    ).show()
                    return true
                } catch (t2: Throwable) {
                    Logs.e("MainActivity", t2, "恢复快照后仍无法打开数据库：" + snap.name)
                }
            }
            androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("数据库打不开")
                .setMessage(
                    "拾念没能打开本地数据库。\n\n" +
                        "升级前的原样快照保存在 App 私有目录 autobackup/preopen，没有删除。\n" +
                        "请把这段文字和「运行日志」发给开发者，不要卸载 App（卸载会清掉数据）。"
                )
                .setPositiveButton("退出") { _, _ -> finish() }
                .setCancelable(false)
                .show().also { com.sideroca.shinian.ui.UiDialogControls.attach(this@MainActivity, it) }
            return false
        }
    }

    /** 文件夹画布页：隐藏分页条，标题改成文件夹名，左上角给返回；点左上角标题空白处可重命名当前文件夹 */
    private fun setupFolderScopeUi() {
        val scope = folderScope ?: return
        findViewById<View>(R.id.pageBar).visibility = View.GONE
        val back = findViewById<TextView>(R.id.tvScopeBack)
        back.visibility = View.VISIBLE
        back.setOnClickListener { finish() }
        val title = findViewById<TextView>(R.id.tvTitle)
        title.text = scope
        // 空名文件夹时标题为空，必须给最小尺寸才有可点击的“空白按钮”
        title.minWidth = dp(140f)
        title.minHeight = dp(34f)
        title.isClickable = true
        title.isFocusable = true
        title.contentDescription = if (scope.isBlank()) "文件夹名，点击重命名" else "文件夹名 " + scope + "，点击重命名"
        title.setOnClickListener {
            val old = folderScope ?: return@setOnClickListener
            renameFolderDialog(old) { newName ->
                folderScope = newName
                intent.putExtra("folder", newName)
                setupFolderScopeUi()
                updateInfo()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (themeVersion != Themes.version) {
            themeVersion = Themes.version
            recreate()
            return
        }
        if (!repoReady) return
        canvasView.post { refreshCardVideos() }
        if (this::holeView.isInitialized) holeView.cancelTransient()
        Diagnostics.attach(this)
        val sig = dataSig()
        if (Diagnostics.enabled) {
            Diagnostics.event("MainActivity onResume sig=$sig last=$lastRenderSig")
        }
        // 只在数据/版式设置真的变了时重建：每次回来都 removeAllViews 会让画布层重建，
        // 紧接着滑动就可能出现“旧层/新层一分为二”的残影。
        if (sig != lastRenderSig) {
            fillRows()
        }
        // 外观页可能改过黑洞配色 / 显示开关；回首页时立刻应用，再把洞夹回视野
        applyHoleHiddenState()
        holeView.post { placeHole() }
        applyCanvas()
        applyUiEdits()
        refreshHomeAmbient()
        try { UiControlRuntime.applyPage(this, findViewById(android.R.id.content), UiControlRuntime.HOME_PAGE) } catch (_: Throwable) {}
        // 壁纸最后应用：UiControl/旧自定义可能给 mainContent/bgBase 套主题底色，
        // 若在 applyLook 之后再套会把用户选的首页壁纸盖住（64 配色下“壁纸没反应”的嫌疑根因）。
        applyLook()
        if (Diagnostics.enabled) {
            Diagnostics.stats(this)
            diagInvariants("resume")
        }
    }

    override fun onBackPressed() {
        if (UiEditHost.finishIfEditing(this)) return
        if (searchMode) {
            exitSearch()
            return
        }
        super.onBackPressed()
    }

    override fun onPause() {
        try { UiControlRuntime.capturePreview(this, UiControlRuntime.HOME_PAGE, findViewById(android.R.id.content)) } catch (_: Throwable) {}
        // 注意：不能无差别暂停所有视频会话——如果刚把某张卡片交接给笔记，
        // 那个会话 owner 已变成 "note:<id>"，这里只暂停仍属于首页卡片的会话（已交接的会自动 no-op）。
        for (h in cardVideos.values) pauseCardVideo(h)
        DynamicWall.stopAnimated(animatedWall)
        try {
            if (wallPlayer?.isPlaying == true) wallPlayer?.pause()
        } catch (_: Throwable) {
        }
        diagInvariants("pause")
        Diagnostics.event("MainActivity onPause")
        canvasAnim?.cancel()
        directTarget = null
        if (this::holeView.isInitialized) {
            tempHole = false
            holeView.cancelTransient()
        }
        cancelWallHoldTimer()
        wallHoldCandidate = false
        wallHoldTriggered = false
        wallSliderDragging = false
        cancelWallSliderHide()
        wallPanSliderWrap?.animate()?.cancel()
        wallPanSliderWrap?.visibility = View.GONE
        wallAudioBtn?.animate()?.cancel()
        wallAudioBtn?.visibility = View.GONE
        setWallSliderUiActive(false)
        stopWallPan()
        if (dragGhost != null) endDrag(0f, 0f, true)
        getSharedPreferences("canvas", MODE_PRIVATE).edit()
            .putFloat("s", canvasScale)
            .putFloat("x", canvasTx)
            .putFloat("y", canvasTy)
            .apply()
        super.onPause()
    }

    private var uiOverlayGesture = false

    private fun hitsUiEditOverlay(rawX: Float, rawY: Float): Boolean {
        val content = findViewById<ViewGroup>(android.R.id.content) ?: return false
        for (i in 0 until content.childCount) {
            val c = content.getChildAt(i) ?: continue
            if (c.tag == "ui_edit_ball" || c.tag == "ui_edit_overlay") {
                if (c.visibility == View.VISIBLE && screenRectContains(c, rawX, rawY)) return true
            }
        }
        return false
    }

    /**
     * 耳机/手机音量键：当卡片被「点空白」静音后，按一下音量加键直接把声音恢复到
     * 当前系统媒体音量（不把系统媒体音量从 0 往上加），并吞掉这一次音量键；
     * 没有处于「点空白静音」状态时音量键完全交还系统正常调音量。
     */
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (event.keyCode == android.view.KeyEvent.KEYCODE_VOLUME_UP) {
            if (event.action == android.view.KeyEvent.ACTION_DOWN && !volumeUpUnmuteHandled) {
                if (tryUnmuteCardByVolumeUp()) {
                    volumeUpUnmuteHandled = true
                    return true
                }
            } else if (volumeUpUnmuteHandled) {
                if (event.action == android.view.KeyEvent.ACTION_UP) {
                    volumeUpUnmuteHandled = false
                }
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    /** 首页当前页的氛围音频：全局播放器持续播放；只有切到配置了另一条氛围音乐的页面才切换，当前页没有氛围音乐不打断。 */
    private fun refreshHomeAmbient() {
        val oldPath = homeAmbientConfig.path
        val key = AmbientAudioStore.homeKey(Settings.currentPage())
        homeAmbientKey = key
        var cfg = AmbientAudioStore.loadKey(this, key)
        val exists = cfg.path.isNotBlank() && java.io.File(cfg.path).exists()
        // 默认保持上次开关；设置里选“每次打开自动播放”时才强制启用
        if (exists && Settings.ambientAutoPlayOnOpen() && !cfg.enabled) {
            cfg = cfg.copy(enabled = true)
            AmbientAudioStore.saveKey(this, key, cfg)
        }
        homeAmbientConfig = cfg
        if (!exists) {
            // 当前页的氛围音乐被移除/文件丢失：把之前那首停掉，不能“移除后还在响”
            if (oldPath.isNotEmpty()) AmbientAudioController.stopIfPath(oldPath)
            updateWallAudioButton()
            return
        }
        if (!cfg.enabled) {
            if (AmbientAudioController.currentPath() == cfg.path) AmbientAudioController.pause()
            updateWallAudioButton()
            return
        }
        AmbientAudioController.play(cfg.path, cfg.volumePct)
        updateWallAudioButton()
    }

    private fun anyCardAudioPlaying(): Boolean = cardVideos.values.any { it.kind == "video" && it.soundOn }

    private fun muteCardAudioByBlankTap() {
        val playing = cardVideos.values.filter { it.kind == "video" && it.soundOn }
        if (playing.isNotEmpty()) {
            lastAudibleCardId = playing.last().noteId
            cardAudioMutedByBlank = true
        }
        playing.forEach {
            it.soundOn = false
            Settings.setCardVideoSoundOn(it.noteId, false)
        }
        syncCardVideoVolumes()
    }

    private fun tryUnmuteCardByVolumeUp(): Boolean {
        if (!cardAudioMutedByBlank) return false
        val id = lastAudibleCardId
        if (id <= 0) {
            cardAudioMutedByBlank = false
            return false
        }
        val h = cardVideos[id] ?: return false
        if (h.kind != "video" || !(h.visible || h.block.visibility == View.VISIBLE)) return false
        h.soundOn = true
        Settings.setCardVideoSoundOn(h.noteId, true)
        cardAudioMutedByBlank = false
        syncCardVideoVolumes()
        return true
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        // 右下角声音按钮：Activity 级直接接管，保证点击/按住拖到卡片都可靠，不被画布代理抢走
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            if (hitsWallAudioButton(ev.rawX, ev.rawY)) {
                startAudioButtonGesture(ev.rawX, ev.rawY)
                return true
            }
        }
        if (audioBtnGestureActive) {
            when (ev.actionMasked) {
                MotionEvent.ACTION_MOVE -> updateAudioButtonGesture(ev.rawX, ev.rawY)
                MotionEvent.ACTION_UP -> finishAudioButtonGesture(ev.rawX, ev.rawY, cancelled = false)
                MotionEvent.ACTION_CANCEL -> finishAudioButtonGesture(ev.rawX, ev.rawY, cancelled = true)
                else -> {}
            }
            return true
        }
        // #37 滑条显示期间：把 UI/笔记卡片临时隐身或降透明；点屏幕先收起滑条、这一下不误触
        if (wallSliderDismissSwallow) {
            if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) {
                wallSliderDismissSwallow = false
            }
            return true
        }
        if (ev.actionMasked == MotionEvent.ACTION_DOWN &&
            wallPanSliderWrap?.visibility == View.VISIBLE &&
            !hitsWallPanSlider(ev.rawX, ev.rawY)
        ) {
            hideWallPanSlider(immediate = true)
            wallSliderDismissSwallow = true
            return true
        }
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            uiOverlayGesture = hitsUiEditOverlay(ev.rawX, ev.rawY) ||
                hitsWallPanSlider(ev.rawX, ev.rawY)
        }
        try {
            if (this::scaleDetector.isInitialized) {
                val pv = findViewById<View>(R.id.rowsBox)?.parent as? View
                if (pv != null) {
                    val pl = IntArray(2)
                    pv.getLocationOnScreen(pl)
                    val dl = IntArray(2)
                    window.decorView.getLocationOnScreen(dl)
                    val copy = MotionEvent.obtain(ev)
                    copy.offsetLocation((dl[0] - pl[0]).toFloat(), (dl[1] - pl[1]).toFloat())
                    scaleDetector.onTouchEvent(copy)
                    copy.recycle()
                }
            }
        } catch (t: Throwable) {
        }
        // 兜底：复杂交互（指针换手/子视图取消）后，detector 的 onScaleEnd 偶尔没走到；
        // 手指全抬起时必须把缩放闸门放掉，否则空白拖动会永远被 CanvasView 拒绝。
        if (ev.actionMasked == MotionEvent.ACTION_UP ||
            ev.actionMasked == MotionEvent.ACTION_CANCEL
        ) {
            scaleGestureActive = false
        }
        // 首页壁纸边缘长按 1.8s → 壁纸缓慢平移；先于画布代理处理
        if (!uiOverlayGesture && handleWallpaperEdgeHold(ev)) return true
        // ★ 内容可能画在 rowsBox 的布局边界外（clipChildren=false 只保证看得见）。
        //   正常子树分不到这种触摸；这里按屏幕矩形直接命中块，再把事件按块本地坐标派进去。
        //   但「自定」悬浮球/自定义模式覆盖层必须优先走正常 View 分发，不能被画布代理吞掉。
        if (!uiOverlayGesture) {
            if (proxyBlockTouch(ev)) return true
            if (proxyCanvasTouch(ev)) return true
        }
        val handled = super.dispatchTouchEvent(ev)
        if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) {
            uiOverlayGesture = false
        }
        return handled
    }

    /** 动态图壁纸（GIF/动态 WebP/APNG）也使用每页取景 focus/zoom（与视频/笔记背景动态图同一套矩阵）。 */
    private fun applyGifWallMatrix(): Boolean {
        val iv = findViewById<ImageView>(R.id.bgImage) ?: return false
        val dr = iv.drawable ?: return false
        val w = dr.intrinsicWidth
        val h = dr.intrinsicHeight
        if (iv.visibility != View.VISIBLE || iv.width <= 0 || iv.height <= 0 || w <= 0 || h <= 0) return false
        val target = Settings.pageTarget(curPage)
        val zoom = Settings.dynPageCropZ(target)
        val fy = Settings.dynPageCropY(target)
        val fit = VideoMatrixMath.fit(iv.width.toFloat(), iv.height.toFloat(), w.toFloat(), h.toFloat(), zoom, wallPanX, fy)
        wallExtraX = maxOf(0f, iv.width.toFloat() * (fit.sx - 1f))
        iv.scaleType = ImageView.ScaleType.MATRIX
        iv.imageMatrix = DynamicWall.imageViewCropMatrix(iv.width, iv.height, w, h, zoom, wallPanX, fy)
        syncWallPanSlider()
        return true
    }

    private fun applyGifWallMatrixRetry(retries: Int = 8) {
        if (applyGifWallMatrix()) return
        if (retries <= 0) return
        val iv = findViewById<ImageView>(R.id.bgImage) ?: return
        iv.postDelayed({ applyGifWallMatrixRetry(retries - 1) }, 50L)
    }

    private fun applyCurrentWallMatrix() {
        val target = Settings.pageTarget(curPage)
        when (DynamicWall.kind(Settings.wall(target))) {
            "gif" -> { if (!applyGifWallMatrix()) applyGifWallMatrixRetry(8) }
            "video" -> applyWallVideoMatrix()
            else -> applyWallpaperPanMatrix()
        }
    }

    private fun saveWallPanPosition(explicit: Boolean = true) {
        val target = Settings.pageTarget(curPage)
        if (DynamicWall.kind(Settings.wall(target)).isEmpty()) {
            Settings.setWallPanPos(wallPanX, target, explicit = explicit)
        } else {
            Settings.setDynPageCrop(wallPanX, Settings.dynPageCropY(target), Settings.dynPageCropZ(target), target)
        }
    }

    private fun applyWallpaperPanMatrix() {
        val iv = findViewById<ImageView>(R.id.bgImage) ?: run { wallExtraX = 0f; return }
        val bmp = (iv.drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap
        if (iv.visibility != View.VISIBLE || bmp == null || bmp.isRecycled ||
            iv.width <= 0 || iv.height <= 0
        ) {
            wallExtraX = 0f
            return
        }
        val vw = iv.width.toFloat()
        val vh = iv.height.toFloat()
        val sc = maxOf(vw / bmp.width, vh / bmp.height)
        val dw = bmp.width * sc
        val dh = bmp.height * sc
        val ex = maxOf(0f, dw - vw)
        val ey = maxOf(0f, dh - vh)
        wallExtraX = ex
        val m = android.graphics.Matrix()
        m.setScale(sc, sc)
        m.postTranslate(-ex * wallPanX.coerceIn(0f, 1f), -(ey * 0.5f))
        iv.scaleType = ImageView.ScaleType.MATRIX
        iv.imageMatrix = m
    }

    /** 静态壁纸内容指纹（用于判断换页前后是不是同一张图；不读完整大图，只采样首尾 64KB + 长度） */
    private fun staticWallImageKey(target: String): String? {
        val w = Settings.wall(target)
        if (w == "custom") {
            val f = Settings.customFile(this, target)
            if (!f.exists() || f.length() <= 0L) return null
            val stamp = f.absolutePath + "|" + f.length() + "|" + f.lastModified()
            wallImageKeyCache[stamp]?.let { return it }
            return try {
                val crc = java.util.zip.CRC32()
                val buf = ByteArray(64 * 1024)
                f.inputStream().use { ins ->
                    val n = ins.read(buf)
                    if (n > 0) crc.update(buf, 0, n)
                }
                val len = f.length()
                if (len > 128L * 1024L) {
                    java.io.RandomAccessFile(f, "r").use { raf ->
                        raf.seek(len - 64L * 1024L)
                        val n = raf.read(buf)
                        if (n > 0) crc.update(buf, 0, n)
                    }
                }
                val key = "custom:$len:${crc.value}"
                if (wallImageKeyCache.size > 64) wallImageKeyCache.clear()
                wallImageKeyCache[stamp] = key
                key
            } catch (_: Throwable) {
                null
            }
        }
        val oi = Settings.openIndex(w)
        if (oi >= 0) return "open:$oi"
        return null
    }

    private fun cancelWallHoldTimer() {
        wallHoldRunnable?.let { window.decorView.removeCallbacks(it) }
        wallHoldRunnable = null
    }

    /** 返回 true = 这次事件已被壁纸边缘长按平移消费 */
    private fun handleWallpaperEdgeHold(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                cancelWallHoldTimer()
                wallHoldCandidate = false
                wallHoldTriggered = false
                if (uiOverlayGesture || searchMode || dragGhost != null) return false
                if (wallExtraX <= dp(2f).toFloat() || Settings.wallPanSpeed() <= 0) return false
                val x = ev.rawX
                val y = ev.rawY
                val edge = dp(Settings.wallPanEdgeDp().toFloat()).toFloat()
                val side = when {
                    x <= edge -> -1
                    x >= resources.displayMetrics.widthPixels - edge -> 1
                    else -> 0
                }
                if (side == 0) return false
                val box = findViewById<View>(R.id.rowsBox) ?: return false
                val bl = IntArray(2)
                box.getLocationOnScreen(bl)
                if (y < bl[1] || y > bl[1] + box.height) return false
                if (findBlockAtScreen(x, y) != null) return false
                if (holeGrabAt(x, y)) return false
                if (screenRectContains(findViewById(R.id.pageBar), x, y)) return false
                if (screenRectContains(findViewById(R.id.bottomBar), x, y)) return false
                wallHoldCandidate = true
                wallHoldSide = side
                wallHoldDownX = x
                wallHoldDownY = y
                val r = Runnable {
                    if (wallHoldCandidate && !wallHoldTriggered) {
                        wallHoldTriggered = true
                        showWallPanSlider()
                        startWallPan(wallHoldSide)
                    }
                }
                wallHoldRunnable = r
                window.decorView.postDelayed(r, Settings.wallPanHoldMs().toLong())
                return false
            }
            MotionEvent.ACTION_MOVE -> {
                if (wallHoldTriggered) return true
                if (wallHoldCandidate) {
                    val slop = ViewConfiguration.get(this).scaledTouchSlop
                    if (abs(ev.rawX - wallHoldDownX) > slop || abs(ev.rawY - wallHoldDownY) > slop) {
                        cancelWallHoldTimer()
                        wallHoldCandidate = false
                    }
                }
                return false
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                cancelWallHoldTimer()
                wallHoldCandidate = false
                if (wallHoldTriggered) {
                    wallHoldTriggered = false
                    stopWallPan()
                    scheduleWallSliderHide()
                    canvasDirect = false
                    return true
                }
                return false
            }
        }
        return false
    }

    private fun startWallPan(side: Int) {
        val extra = wallExtraX
        if (extra <= 0f) return
        val speedPct = Settings.wallPanSpeed().coerceIn(1, 100)
        val speedDp = 2f + speedPct * 0.8f
        val speedPx = dp(speedDp).coerceAtLeast(1).toFloat()
        val target = if (side > 0) 1f else 0f
        if (abs(target - wallPanX) < 0.0001f) return
        val distPx = abs(target - wallPanX) * extra
        val dur = (distPx / speedPx * 1000f).toLong().coerceAtLeast(180L)
        wallPanAnimator?.cancel()
        val anim = android.animation.ValueAnimator.ofFloat(wallPanX, target)
        anim.duration = dur
        anim.interpolator = android.view.animation.LinearInterpolator()
        anim.addUpdateListener {
            wallPanX = (it.animatedValue as Float).coerceIn(0f, 1f)
            applyCurrentWallMatrix()
            syncWallPanSlider()
        }
        anim.addListener(object : android.animation.AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: android.animation.Animator) {
                if (wallPanAnimator === animation) wallPanAnimator = null
                saveWallPanPosition(explicit = true)
            }
        })
        wallPanAnimator = anim
        anim.start()
    }

    private fun stopWallPan(markExplicit: Boolean = true) {
        val wasAnimating = wallPanAnimator != null
        wallPanAnimator?.cancel()
        wallPanAnimator = null
        // 普通 onPause 调用时（没在拖/没动画）不要落盘：否则会把继承来的位置写成这一页的固定位置
        if (!wasAnimating && !wallHoldTriggered) return
        if (DynamicWall.kind(Settings.wall(Settings.pageTarget(curPage))).isEmpty()) {
            Settings.setWallPanPos(
                wallPanX, Settings.pageTarget(curPage),
                explicit = markExplicit && (wasAnimating || wallHoldTriggered)
            )
        } else {
            saveWallPanPosition(explicit = markExplicit && (wasAnimating || wallHoldTriggered))
        }
    }

    private fun hasHomeAmbient(): Boolean {
        val cfg = homeAmbientConfig
        return cfg.path.isNotBlank() && java.io.File(cfg.path).exists()
    }

    /** 单击首页空白：按壁纸是否真有横向多余内容显示底部位置滑条；有可见卡片视频则显示声音按钮。 */
    private fun showWallControlsOnTap() {
        if (uiOverlayGesture || searchMode || dragGhost != null) return
        val hasPan = wallExtraX > dp(2f).toFloat()
        val hasAudio = cardVideos.values.any { it.kind == "video" } || hasHomeAmbient() ||
            (AmbientAudioController.currentPath().isNotEmpty() && AmbientAudioController.isWanted()) ||
            (wallVideoHasAudio && wallPlayer != null)
        if (!hasPan && !hasAudio) return
        cancelWallSliderHide()
        updateWallPanSliderPos()
        if (hasPan) showWallPanSlider()
        if (hasAudio) {
            updateWallAudioButton()
            wallAudioBtn?.visibility = View.VISIBLE
            wallAudioBtn?.alpha = 0f
            wallAudioBtn?.animate()?.alpha(0.9f)?.setDuration(160)?.start()
        }
        scheduleWallSliderHide()
    }

    private fun updateWallAudioButton() {
        val icon = wallAudioIcon ?: return
        // 真实在响的氛围音乐可能是首页的，也可能是刚从笔记页带回来的全局氛围音乐
        val ambientAudible = AmbientAudioController.currentPath().isNotEmpty() &&
            AmbientAudioController.isWanted()
        val cardAudible = anyCardAudioPlaying()
        val wallAudible = wallVideoHasAudio && wallVideoSoundOn
        val audible = ambientAudible || cardAudible || wallAudible
        wallAudioBadge?.visibility = if (audible) View.GONE else View.VISIBLE
        icon.alpha = if (audible) 1f else 0.55f
        val style = try { Settings.homeAudioIconStyle() } catch (_: Throwable) { "a4" }
        val key = if (style == "custom") "custom|${Settings.homeAudioIconPath()}" else style
        if (key == wallAudioIconKey) return
        wallAudioIconKey = key
        try { (wallAudioAnim as? android.graphics.drawable.AnimatedImageDrawable)?.stop() } catch (_: Throwable) {}
        wallAudioAnim = null
        if (style == "custom") {
            val path = Settings.homeAudioIconPath()
            val f = if (path.isNotBlank()) java.io.File(path) else Settings.homeAudioIconFile(this)
            val dr = if (f.exists() && f.length() > 0) DynamicWall.decodeDrawable(f) else null
            if (dr != null) {
                wallAudioAnim = dr
                icon.setImageDrawable(dr)
                if (dr is android.graphics.drawable.AnimatedImageDrawable) {
                    try {
                        dr.repeatCount = android.graphics.drawable.AnimatedImageDrawable.REPEAT_INFINITE
                        dr.start()
                    } catch (_: Throwable) {}
                }
                return
            }
        }
        val res = when (style) {
            "m2" -> R.drawable.home_audio_m2
            "m3" -> R.drawable.home_audio_m3
            else -> R.drawable.home_audio_a4
        }
        icon.setImageResource(res)
    }

    private fun toggleCardAudioFromWallButton() {
        // 只要当前有氛围音乐在响（无论它属于首页还是刚从笔记页带过来），点一下音频按钮就关掉它
        val activeAmbientPath = AmbientAudioController.currentPath()
        val ambientAudible = activeAmbientPath.isNotEmpty() && AmbientAudioController.isWanted()
        if (ambientAudible) {
            AmbientAudioController.pause()
            if (homeAmbientConfig.path == activeAmbientPath && homeAmbientConfig.enabled) {
                val off = homeAmbientConfig.copy(enabled = false)
                homeAmbientConfig = off
                AmbientAudioStore.saveKey(this, homeAmbientKey, off)
            }
            updateWallAudioButton()
            cancelWallSliderHide()
            scheduleWallSliderHide()
            return
        }
        if (hasHomeAmbient()) {
            val cfg = homeAmbientConfig
            val exists = java.io.File(cfg.path).exists()
            if (exists) {
                val on = cfg.copy(enabled = true)
                homeAmbientConfig = on
                AmbientAudioStore.saveKey(this, homeAmbientKey, on)
                // 只控制氛围音乐；不改变卡片视频各自的音频状态（允许多路同时播放）
                AmbientAudioController.play(on.path, on.volumePct)
            }
            updateWallAudioButton()
            cancelWallSliderHide()
            scheduleWallSliderHide()
            return
        }
        // 视频壁纸带音轨：没有卡片视频在响时，音频按钮负责切换壁纸视频声音（默认静音循环）。
        if (wallVideoHasAudio && !anyCardAudioPlaying()) {
            wallVideoSoundOn = !wallVideoSoundOn
            try { Settings.setVideoWallSoundEnabled(wallVideoTarget, wallVideoSoundOn) } catch (_: Throwable) {}
            applyWallVideoVolume(wallPlayer)
            updateWallAudioButton()
            cancelWallSliderHide()
            scheduleWallSliderHide()
            return
        }
        val anyAudible = anyCardAudioPlaying()
        if (anyAudible) {
            muteCardAudioByBlankTap()
        } else {
            if (!tryUnmuteCardByVolumeUp()) {
                val visibleVid = cardVideos.entries.firstOrNull { it.value.kind == "video" && it.value.visible }
                    ?: cardVideos.entries.firstOrNull {
                        it.value.kind == "video" && it.value.block.visibility == View.VISIBLE
                    }
                if (visibleVid != null) {
                    visibleVid.value.soundOn = true
                    Settings.setCardVideoSoundOn(visibleVid.key, true)
                    lastAudibleCardId = visibleVid.key
                    cardAudioMutedByBlank = false
                    syncCardVideoVolumes()
                }
            }
        }
        updateWallAudioButton()
        cancelWallSliderHide()
        scheduleWallSliderHide()
    }

    private fun hitsWallAudioButton(rawX: Float, rawY: Float): Boolean {
        val b = wallAudioBtn ?: return false
        if (b.visibility != View.VISIBLE) return false
        val l = IntArray(2)
        b.getLocationOnScreen(l)
        val pad = dp(8f).toFloat()
        return rawX >= l[0] - pad && rawX <= l[0] + b.width + pad &&
            rawY >= l[1] - pad && rawY <= l[1] + b.height + pad
    }

    private fun audioBtnAnchorInOverlay(): Pair<Float, Float> {
        val b = wallAudioBtn
        val ov = audioLinkOverlay
        if (b == null || ov == null) return Pair(0f, 0f)
        val bl = IntArray(2); val ol = IntArray(2)
        b.getLocationOnScreen(bl)
        ov.getLocationOnScreen(ol)
        return Pair(bl[0] + b.width / 2f - ol[0], bl[1] + b.height / 2f - ol[1])
    }

    private fun blockScreenRect(v: View): android.graphics.RectF {
        val l = IntArray(2)
        v.getLocationOnScreen(l)
        val sx = (v.scaleX * canvasScale).coerceAtLeast(0.01f)
        val sy = (v.scaleY * canvasScale).coerceAtLeast(0.01f)
        return android.graphics.RectF(
            l[0].toFloat(), l[1].toFloat(),
            l[0] + v.width * sx, l[1] + v.height * sy
        )
    }

    /** 手指下的卡片封面视频目标；没有封面视频的卡片/文件夹不算目标。 */
    private fun findCardVideoTargetAt(rawX: Float, rawY: Float): Long {
        val v = findBlockAtScreen(rawX, rawY) ?: return -1L
        val id = (v.tag as? Long) ?: v.tag?.toString()?.toLongOrNull() ?: return -1L
        val h = cardVideos[id] ?: return -1L
        if (h.kind != "video" || h.block !== v || v.visibility != View.VISIBLE) return -1L
        return id
    }

    private fun startAudioButtonGesture(rawX: Float, rawY: Float) {
        audioBtnGestureActive = true
        audioBtnGestureDragging = false
        audioBtnGestureTargetId = -1L
        audioBtnDownX = rawX
        audioBtnDownY = rawY
        uiOverlayGesture = true
        cancelWallSliderHide()
        val (ax, ay) = audioBtnAnchorInOverlay()
        audioBtnAnchorX = ax
        audioBtnAnchorY = ay
        wallAudioBtn?.animate()?.scaleX(1.08f)?.scaleY(1.08f)?.setDuration(80)?.start()
    }

    private fun updateAudioButtonGesture(rawX: Float, rawY: Float) {
        if (!audioBtnGestureDragging) {
            val slop = android.view.ViewConfiguration.get(this).scaledTouchSlop.toFloat()
            if (kotlin.math.hypot((rawX - audioBtnDownX).toDouble(), (rawY - audioBtnDownY).toDouble()).toFloat() < slop) return
            audioBtnGestureDragging = true
            audioLinkOverlay?.begin(audioBtnAnchorX, audioBtnAnchorY)
        }
        val ov = audioLinkOverlay ?: return
        val ol = IntArray(2)
        ov.getLocationOnScreen(ol)
        val targetId = findCardVideoTargetAt(rawX, rawY)
        if (targetId != audioBtnGestureTargetId) {
            audioBtnGestureTargetId = targetId
            if (targetId > 0) wallAudioBtn?.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
        }
        val rect = if (targetId > 0) {
            cardVideos[targetId]?.block?.let { blockScreenRect(it) }?.also {
                it.offset(-ol[0].toFloat(), -ol[1].toFloat())
            }
        } else null
        ov.update(rawX - ol[0], rawY - ol[1], rect)
    }

    private fun finishAudioButtonGesture(rawX: Float, rawY: Float, cancelled: Boolean) {
        val wasDragging = audioBtnGestureDragging
        val targetId = audioBtnGestureTargetId
        audioBtnGestureActive = false
        audioBtnGestureDragging = false
        audioBtnGestureTargetId = -1L
        uiOverlayGesture = false
        audioLinkOverlay?.finish()
        wallAudioBtn?.animate()?.scaleX(1f)?.scaleY(1f)?.setDuration(80)?.start()
        if (!cancelled) {
            if (wasDragging) {
                if (targetId > 0) toggleCardAudioForCard(targetId)
            } else {
                toggleCardAudioFromWallButton()
            }
        }
        cancelWallSliderHide()
        scheduleWallSliderHide()
    }

    private fun toggleCardAudioForCard(id: Long) {
        val h = cardVideos[id] ?: return
        if (h.kind != "video") return
        if (!h.visible) {
            h.visible = true
            startCardVideo(h)
        }
        // 只切换这张卡片自己的封面声音；不改其他卡片，也完全不碰氛围音乐
        val audible = h.soundOn
        h.soundOn = !audible
        Settings.setCardVideoSoundOn(id, h.soundOn)
        if (audible) {
            lastAudibleCardId = id
            cardAudioMutedByBlank = !anyCardAudioPlaying()
            Toast.makeText(this, "已静音该卡片的封面声音", Toast.LENGTH_SHORT).show()
        } else {
            lastAudibleCardId = id
            cardAudioMutedByBlank = false
            val title = Repo.byId(id)?.title?.trim().orEmpty().ifEmpty { "卡片" }
            Toast.makeText(this, "「" + title + "」封面声音已开启", Toast.LENGTH_SHORT).show()
        }
        syncCardVideoVolumes()
        updateWallAudioButton()
    }

    // ── 壁纸边缘长按后临时出现的底部快捷滑条（细、半透明、自动消失） ──
    private fun setupWallPanSlider() {
        val root = (findViewById<View>(R.id.bgImage)?.parent as? FrameLayout) ?: return
        val cPanel = Themes.color(this, R.attr.cPanel)
        val cLine = Themes.color(this, R.attr.cLine)
        val cAccent = Themes.color(this, R.attr.cAccent)
        val wrap = FrameLayout(this).apply {
            visibility = View.GONE
            alpha = 0f
            elevation = dp(2f).toFloat()
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = dp(15f).toFloat()
                setColor(withAlpha(cPanel, 0xB8))
                setStroke(dp(1f), withAlpha(cLine, 0x66))
            }
        }
        val sb = android.widget.SeekBar(this).apply {
            max = 100
            progress = (wallPanX * 100f).toInt().coerceIn(0, 100)
            splitTrack = false
            background = null
            thumb = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.OVAL
                setColor(withAlpha(cAccent, 0xCC))
                setStroke(dp(1f), withAlpha(cAccent, 0x55))
                setSize(dp(10f).coerceAtLeast(1), dp(10f).coerceAtLeast(1))
            }
            progressTintList = android.content.res.ColorStateList.valueOf(withAlpha(cAccent, 0x99))
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(withAlpha(cLine, 0x88))
            setPadding(dp(12f), 0, dp(12f), 0)
            setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                override fun onStartTrackingTouch(s: android.widget.SeekBar?) {
                    cancelWallSliderHide()
                    wallSliderDragging = true
                    stopWallPan(markExplicit = false)
                }

                override fun onProgressChanged(
                    s: android.widget.SeekBar?, progress: Int, fromUser: Boolean
                ) {
                    if (updatingWallSlider) return
                    if (!fromUser && !wallSliderDragging) return
                    wallPanX = (progress.coerceIn(0, 100) / 100f)
                    applyCurrentWallMatrix()
                }

                override fun onStopTrackingTouch(s: android.widget.SeekBar?) {
                    wallSliderDragging = false
                    saveWallPanPosition(explicit = true)
                    scheduleWallSliderHide()
                }
            })
        }
        wrap.addView(sb, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, dp(30f), Gravity.CENTER
        ))
        root.addView(wrap, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, dp(30f),
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        ).apply {
            leftMargin = dp(58f)
            rightMargin = dp(58f)
            bottomMargin = dp(132f)
        })
        wallPanSliderWrap = wrap
        wallPanSlider = sb
        val audioBtn = FrameLayout(this).apply {
            elevation = dp(6f).toFloat()
            visibility = View.GONE
            alpha = 0f
            isClickable = true
            isFocusable = false
            setOnClickListener { toggleCardAudioFromWallButton() }
        }
        val iconView = android.widget.ImageView(this).apply {
            scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
            setPadding(dp(2f), dp(2f), dp(2f), dp(2f))
            isClickable = false
        }
        audioBtn.addView(iconView, FrameLayout.LayoutParams(dp(44f), dp(44f), Gravity.CENTER))
        val badge = android.widget.TextView(this).apply {
            text = "╳"
            textSize = 27f
            gravity = Gravity.CENTER
            setTextColor(0xCCB8BDC4.toInt())
            setShadowLayer(dp(1.5f).toFloat(), 0f, dp(0.8f).toFloat(), 0x55000000)
            background = null
            visibility = View.GONE
            isClickable = false
        }
        audioBtn.addView(badge, FrameLayout.LayoutParams(dp(44f), dp(44f), Gravity.CENTER))
        wallAudioIcon = iconView
        wallAudioBadge = badge
        root.addView(audioBtn, FrameLayout.LayoutParams(dp(44f), dp(44f), Gravity.BOTTOM or Gravity.END).apply {
            rightMargin = dp(14f)
            bottomMargin = dp(132f)
        })
        wallAudioBtn = audioBtn
        val linkOverlay = AudioLinkOverlay(this)
        linkOverlay.elevation = dp(40f).toFloat()
        root.addView(linkOverlay, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ))
        audioLinkOverlay = linkOverlay
        root.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            updateWallPanSliderPos()
        }
        root.post { updateWallPanSliderPos() }
    }

    private fun updateWallPanSliderPos() {
        val wrap = wallPanSliderWrap ?: return
        val root = wrap.parent as? View ?: return
        val lp = wrap.layoutParams as? FrameLayout.LayoutParams ?: return
        val pageBar = findViewById<View>(R.id.pageBar)
        val bottomBar = findViewById<View>(R.id.bottomBar)
        val anchor = if (pageBar.visibility == View.VISIBLE) pageBar else bottomBar
        val anchorTop = anchor.top
        val nb = if (root.height > 0 && anchorTop > 0)
            (root.height - anchorTop + dp(8f)).coerceAtLeast(dp(64f))
        else dp(132f)
        if (lp.bottomMargin != nb) {
            lp.bottomMargin = nb
            wrap.layoutParams = lp
        }
        val ab = wallAudioBtn
        if (ab != null) {
            val alp = ab.layoutParams as? FrameLayout.LayoutParams
            if (alp != null) {
                val offX = Settings.homeAudioIconOffsetXDp()
                val offY = Settings.homeAudioIconOffsetYDp()
                // 听筒默认位置在默认偏移基础上再上调 30px、左移 20px（只作用于默认值，自定义偏移仍按用户输入）
                val defaultLeftPx = if (offX == -15) 20f else 0f
                val defaultUpPx = if (offY == -15) 30f else 0f
                val wantRight = (dp(14f - offX) + defaultLeftPx).toInt()
                val wantBottom = (nb + dp(8f - offY) + defaultUpPx).toInt()
                if (alp.rightMargin != wantRight || alp.bottomMargin != wantBottom) {
                    alp.rightMargin = wantRight
                    alp.bottomMargin = wantBottom
                    ab.layoutParams = alp
                }
            }
        }
    }

    private fun hitsWallPanSlider(rawX: Float, rawY: Float): Boolean {
        wallPanSliderWrap?.takeIf { it.visibility == View.VISIBLE }?.let {
            if (screenRectContains(it, rawX, rawY)) return true
        }
        wallAudioBtn?.takeIf { it.visibility == View.VISIBLE }?.let {
            if (screenRectContains(it, rawX, rawY)) return true
        }
        return false
    }

    private fun showWallPanSlider() {
        cancelWallSliderHide()
        val wrap = wallPanSliderWrap ?: return
        updateWallPanSliderPos()
        updatingWallSlider = true
        wallPanSlider?.progress = (wallPanX * 100f).toInt().coerceIn(0, 100)
        updatingWallSlider = false
        wrap.animate().cancel()
        if (wrap.visibility != View.VISIBLE) {
            wrap.visibility = View.VISIBLE
            wrap.alpha = 0f
        }
        setWallSliderUiActive(true)
        wrap.animate().alpha(0.72f).setDuration(180).start()
    }

    /** 首页 UI/卡片候选视图（滑条显示期间统一隐身或降透明；滑条/喇叭按钮在独立层不受影响）。 */
    private fun wallSliderUiTargets(): List<android.view.View> {
        val out = ArrayList<android.view.View>(3)
        findViewById<android.view.View>(R.id.mainContent)?.let { out.add(it) }
        findViewById<android.view.View>(R.id.pageBar)?.let { out.add(it) }
        findViewById<android.view.View>(R.id.bottomBar)?.let { out.add(it) }
        return out
    }

    private fun setWallSliderUiActive(active: Boolean) {
        if (active == wallSliderUiApplied) return
        wallSliderUiApplied = active
        if (active) {
            wallSliderUiSaved.clear()
            val mode = try { Settings.wallPanSliderUiMode() } catch (_: Throwable) { "hide" }
            for (v in wallSliderUiTargets()) {
                v.animate().cancel()
                wallSliderUiSaved[v] = v.visibility to v.alpha
                if (mode == "dim") {
                    v.animate().alpha(0.12f).setDuration(140).start()
                } else {
                    v.alpha = 0f
                    v.visibility = View.INVISIBLE
                }
            }
        } else {
            for ((v, saved) in wallSliderUiSaved) {
                v.animate().cancel()
                v.visibility = saved.first
                v.alpha = saved.second
            }
            wallSliderUiSaved.clear()
        }
    }

    private fun syncWallPanSlider() {
        val wrap = wallPanSliderWrap ?: return
        if (wrap.visibility != View.VISIBLE || wallSliderDragging) return
        updatingWallSlider = true
        wallPanSlider?.progress = (wallPanX * 100f).toInt().coerceIn(0, 100)
        updatingWallSlider = false
    }

    private fun scheduleWallSliderHide() {
        cancelWallSliderHide()
        val sliderShown = wallPanSliderWrap?.visibility == View.VISIBLE
        val audioShown = wallAudioBtn?.visibility == View.VISIBLE
        if (!sliderShown && !audioShown) return
        val r = Runnable {
            if (!wallSliderDragging) hideWallPanSlider()
        }
        wallPanHideRunnable = r
        window.decorView.postDelayed(r, Settings.wallPanSliderMs().toLong())
    }

    private fun cancelWallSliderHide() {
        wallPanHideRunnable?.let { window.decorView.removeCallbacks(it) }
        wallPanHideRunnable = null
    }

    private fun hideWallPanSlider(immediate: Boolean = false) {
        cancelWallSliderHide()
        val dur = if (immediate) 60L else 220L
        wallSliderDismissSwallow = false
        val wrap = wallPanSliderWrap
        if (wrap != null && wrap.visibility == View.VISIBLE) {
            wrap.animate().cancel()
            wrap.animate().alpha(0f).setDuration(dur).withEndAction {
                wrap.visibility = View.GONE
                setWallSliderUiActive(false)
            }.start()
        } else {
            setWallSliderUiActive(false)
        }
        val ab = wallAudioBtn
        if (ab != null && ab.visibility == View.VISIBLE) {
            ab.animate().cancel()
            ab.animate().alpha(0f).setDuration(dur).withEndAction {
                ab.visibility = View.GONE
            }.start()
        }
    }

    /** 画布上的块可视矩形直接命中（不依赖 rowsBox 的布局边界） */
    private fun findBlockAtScreen(x: Float, y: Float): View? {
        fun hit(v: View): Boolean {
            if (v.visibility != View.VISIBLE) return false
            val l = IntArray(2)
            v.getLocationOnScreen(l)
            val w = v.width * v.scaleX * canvasScale
            val h = v.height * v.scaleY * canvasScale
            return x >= l[0] && x <= l[0] + w && y >= l[1] && y <= l[1] + h
        }
        for (v in blockViews.values.reversed()) if (hit(v)) return v
        for (v in noteViews.asReversed()) if (hit(v)) return v
        return null
    }

    private fun screenRectContains(v: View?, x: Float, y: Float): Boolean {
        if (v == null || v.visibility != View.VISIBLE) return false
        val l = IntArray(2)
        v.getLocationOnScreen(l)
        return x >= l[0] && x <= l[0] + v.width && y >= l[1] && y <= l[1] + v.height
    }

    private fun dispatchToDirect(ev: MotionEvent): Boolean {
        val v = directTarget ?: return false
        if (directSx <= 0.01f || directSy <= 0.01f) return false
        val copy = MotionEvent.obtain(ev)
        // setLocation 改的是本地坐标；rawX/rawY 仍是屏幕坐标，拖拽逻辑不受影响
        copy.setLocation(
            (ev.rawX - directLoc[0]) / directSx,
            (ev.rawY - directLoc[1]) / directSy
        )
        val handled = try {
            v.dispatchTouchEvent(copy)
        } catch (t: Throwable) {
            Logs.e("MainActivity", t, "直接派发到块失败")
            false
        }
        copy.recycle()
        return handled
    }

    private fun proxyBlockTouch(ev: MotionEvent): Boolean {
        val action = ev.actionMasked
        if (action == MotionEvent.ACTION_DOWN) {
            directTarget = null
            if (searchMode || dragGhost != null) return false
            val box = findViewById<View>(R.id.rowsBox) ?: return false
            // 顶栏 / 分页条 / 底栏 / 黑洞优先，别抢它们的触摸
            if (ev.rawY < box.top) return false
            if (screenRectContains(findViewById(R.id.pageBar), ev.rawX, ev.rawY)) return false
            if (screenRectContains(findViewById(R.id.bottomBar), ev.rawX, ev.rawY)) return false
            if (holeGrabAt(ev.rawX, ev.rawY)) return false
            val v = findBlockAtScreen(ev.rawX, ev.rawY) ?: return false
            directTarget = v
            v.getLocationOnScreen(directLoc)
            directSx = (v.scaleX * canvasScale).coerceAtLeast(0.01f)
            directSy = (v.scaleY * canvasScale).coerceAtLeast(0.01f)
            Diagnostics.touch("DIRECT_HIT", ev.rawX, ev.rawY, "tag=" + v.tag + " " + Diagnostics.stats(this))
            if (!dispatchToDirect(ev)) {
                directTarget = null
                return false
            }
            return true
        }
        if (directTarget == null) return false
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            Diagnostics.touch("DIRECT_UP", ev.rawX, ev.rawY)
            dispatchToDirect(ev)
            directTarget = null
            diagInvariants("direct-up")
            return true
        }
        return dispatchToDirect(ev)
    }

    /**
     * 空白拖拽兜底。
     *
     * CanvasView 自己会被 scaleX/scaleY 缩放；缩放 < 1 时，Android 的命中框也跟着缩小，
     * 只有左上角那一块收得到「空白拖动」。整理后 fitCanvas 常把画布缩到 0.4–0.6，
     * 于是混合区周围的空白就拖不动了。
     *
     * 这里在 Activity 层按「画布布局矩形」重新接一遍空白触摸，再直接交给 CanvasView；
     * 它内部用的仍是 raw 屏幕坐标，不会形成旧的“局部坐标加进屏幕像素”正反馈。
     */
    private fun proxyCanvasTouch(ev: MotionEvent): Boolean {
        val action = ev.actionMasked
        if (action == MotionEvent.ACTION_DOWN) {
            canvasDirect = false
            if (searchMode || dragGhost != null) return false
            val box = findViewById<FrameLayout>(R.id.rowsBox) ?: return false
            val parent = box.parent as? View ?: return false
            val pl = IntArray(2)
            parent.getLocationOnScreen(pl)
            val left = pl[0] + box.left
            val top = pl[1] + box.top
            val right = left + box.width
            val bottom = top + box.height
            if (ev.rawX < left || ev.rawX > right || ev.rawY < top || ev.rawY > bottom) return false
            if (screenRectContains(findViewById(R.id.pageBar), ev.rawX, ev.rawY)) return false
            if (screenRectContains(findViewById(R.id.bottomBar), ev.rawX, ev.rawY)) return false
            if (holeGrabAt(ev.rawX, ev.rawY)) return false
            // 真的落在块上就交给上面的直接命中；这里只接空白
            if (findBlockAtScreen(ev.rawX, ev.rawY) != null) return false
            val handled = canvasView.onTouchEvent(ev)
            if (handled) {
                canvasDirect = true
                Diagnostics.touch("CANVAS_PROXY_DOWN", ev.rawX, ev.rawY)
            }
            return handled
        }
        if (!canvasDirect) return false
        canvasView.onTouchEvent(ev)
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            canvasDirect = false
            Diagnostics.touch("CANVAS_PROXY_UP", ev.rawX, ev.rawY)
        }
        // 从 DOWN 起就由这里接管，MOVE/UP 不能再掉给按缩放后边界命中的子树
        return true
    }

    private fun diagInvariants(where: String) {
        if (!Diagnostics.enabled) return
        try {
            val rows = findViewById<ViewGroup>(R.id.rowsBox)
            val expected = noteViews.size + blockViews.size
            val invisible = noteViews.count { it.visibility != View.VISIBLE } +
                blockViews.values.count { it.visibility != View.VISIBLE }
            val content = findViewById<ViewGroup>(android.R.id.content)
            var ghosts = 0
            for (i in 0 until content.childCount) {
                if (content.getChildAt(i).tag == "drag_ghost") ghosts++
            }
            val hole = findViewById<HoleView>(R.id.holeView)
            val eating = hole.debugState().contains("eaten=true")
            val msg = "invariants[$where] rowsChild=" + rows.childCount +
                " expected=" + expected +
                " invisible=" + invisible +
                " content=" + content.childCount +
                " ghosts=" + ghosts +
                " direct=" + (directTarget?.javaClass?.simpleName ?: "-") +
                " drag=" + (dragGhost != null) +
                " eating=" + eating
            Diagnostics.event(msg)
            if (rows.childCount != expected || (invisible > 0 && dragGhost == null && !eating)) {
                Logs.e("Diagnostics", null, msg)
            }
        } catch (t: Throwable) {
            Logs.e("Diagnostics", t, "invariants failed")
        }
    }

    /**
     * 画布边界消毒：
     *  1. scale/tx/ty 必须是有限数，scale 夹在 0.1–4；
     *  2. 纸面至少留 56dp 在视野内；
     *  3. 内容包围盒至少留 56dp 在视野内（这才是“找不到笔记”的真正兜底）。
     * 旧版本实测出现过 tx=73,392,088 这种失控值；只靠 fitCanvas 是救不回来的。
     */
    private fun contentBoundsCanvas(): CanvasMath.Bounds? {
        var cMinX = Float.MAX_VALUE
        var cMinY = Float.MAX_VALUE
        var cMaxX = -Float.MAX_VALUE
        var cMaxY = -Float.MAX_VALUE
        var any = false
        fun add(v: View) {
            if (v.width <= 0 || v.height <= 0) return
            cMinX = minOf(cMinX, v.x)
            cMinY = minOf(cMinY, v.y)
            cMaxX = maxOf(cMaxX, v.x + v.width)
            cMaxY = maxOf(cMaxY, v.y + v.height)
            any = true
        }
        blockViews.values.forEach(::add)
        noteViews.forEach(::add)
        if (!any) return null
        return CanvasMath.Bounds(cMinX, cMinY, cMaxX, cMaxY)
    }

    private fun clampCanvas() {
        val box = findViewById<FrameLayout>(R.id.rowsBox) ?: return
        if (box.width <= 0 || box.height <= 0) return
        val viewW = box.width.toFloat()
        val viewH = box.height.toFloat()
        val keep = dp(56f).toFloat()
        val beforeX = canvasTx
        val beforeY = canvasTy
        // 纸面尺寸按“未乘 scale 的纸面 × scale”
        val st = CanvasMath.clamp(
            CanvasMath.State(canvasScale, canvasTx, canvasTy),
            viewW,
            viewH,
            viewW * paperSpan * canvasScale,
            canvasH(box).toFloat() * paperSpan * canvasScale,
            keep,
            minZoom,
            maxZoom,
            contentBoundsCanvas()
        )
        canvasScale = st.scale
        canvasTx = st.tx
        canvasTy = st.ty
        if (abs(beforeX - canvasTx) > 1f || abs(beforeY - canvasTy) > 1f) {
            Diagnostics.event(
                "canvasClamp " + beforeX.toInt() + "," + beforeY.toInt() +
                    " -> " + canvasTx.toInt() + "," + canvasTy.toInt() +
                    " scale=" + canvasScale
            )
        }
    }

    private fun applyCanvas() {
        clampCanvas()
        canvasView.applyTransform()
        Diagnostics.canvas(canvasScale, canvasTx, canvasTy)
    }

    /**
     * 缩小画布时，如果所有内容已经能装进一屏，就把视角平移一下，让最右/最下
     * 的卡片也完整露出来。
     *
     * 用户实测：从更高处俯视时，最右边那张笔记会被屏幕边缘切掉一半。
     * 这不是缩放比例不对，而是缩放焦点/平移量还停在放大时的位置。只要内容
     * 包围盒（乘上当前 scale）已经装得下，就不该再让它有一部分在屏幕外。
     *
     * 只在「缩小」时调用；放大时用户可能正在看某个角落，不能强行拉回。
     */
    private fun revealContentIfFits() {
        val box = findViewById<FrameLayout>(R.id.rowsBox) ?: return
        if (box.width <= 0 || box.height <= 0) return
        val b = contentBoundsCanvas() ?: return
        val viewW = box.width.toFloat()
        val viewH = canvasH(box).toFloat()
        if (viewW <= 0f || viewH <= 0f) return
        val sw = b.width * canvasScale
        val sh = b.height * canvasScale
        if (sw <= viewW && sw > 0f) {
            val minTx = -b.left * canvasScale
            val maxTx = viewW - b.right * canvasScale
            if (minTx <= maxTx) canvasTx = canvasTx.coerceIn(minTx, maxTx)
        }
        if (sh <= viewH && sh > 0f) {
            val minTy = -b.top * canvasScale
            val maxTy = viewH - b.bottom * canvasScale
            if (minTy <= maxTy) canvasTy = canvasTy.coerceIn(minTy, maxTy)
        }
        applyCanvas()
    }

    // ===== 文件夹摆放（网格位 + 自定义坐标）=====
    private fun fillRows() {
        Diagnostics.event("fillRows curPage=$curPage folder=$folderScope")
        if (folderScope != null) {
            if (Repo.folders().none { it.name == folderScope }) {
                finish()
                return
            }
            renderFolders()
            return
        }
        val pages = Repo.pages()
        if (pages.isNotEmpty() && pages.none { it.id == curPage }) {
            curPage = pages.first().id
            Settings.setCurrentPage(curPage)
        }
        buildPageBar()
        renderFolders()
    }

    // ===== 首页分页标签栏（选中胶囊用强调色实心高亮，切换状态一眼可见） =====
    private fun buildPageBar() {
        val row = findViewById<LinearLayout>(R.id.pageRow) ?: return
        UiControlTags.tag(row, "home.surface.pagebar")
        row.removeAllViews()
        val pages = Repo.pages()
        val accent = Themes.color(this, R.attr.cAccent)
        val cardColor = Themes.color(this, R.attr.cCard)
        val inkColor = Themes.color(this, R.attr.cInk)
        // 选中态不用整块深强调色：把强调色只按少量比例混进卡片色，形成浅色/暗色都柔和的胶囊底，
        // 再加一圈强调色描边 + 粗体墨色字——既一眼看出选中，又不会比卡片深一大截。
        val darkCard = PaperBackdropPainter.lumOf(cardColor) < 0.42f
        val tintRatio = if (darkCard) 0.26f else 0.16f
        fun mix(base: Int, tint: Int, ratio: Float): Int {
            fun ch(c: Int, shift: Int) = (c shr shift) and 0xFF
            val r = (ch(base, 16) + (ch(tint, 16) - ch(base, 16)) * ratio).toInt().coerceIn(0, 255)
            val g = (ch(base, 8) + (ch(tint, 8) - ch(base, 8)) * ratio).toInt().coerceIn(0, 255)
            val b = (ch(base, 0) + (ch(tint, 0) - ch(base, 0)) * ratio).toInt().coerceIn(0, 255)
            return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        val selectedFill = mix(cardColor, accent, tintRatio)
        for (p in pages) {
            val active = p.id == curPage
            val chip = TextView(this).apply {
                text = p.name.ifEmpty { " " }
                textSize = 13.5f
                minWidth = dp(44f)
                gravity = Gravity.CENTER
                setPadding(dp(16f), dp(9f), dp(16f), dp(9f))
                isClickable = true
                setTag(R.id.ui_edit_key, "page_chip_" + p.id)
                setTextColor(if (active) inkColor else Themes.color(this@MainActivity, R.attr.cSub))
                background = if (active) {
                    android.graphics.drawable.GradientDrawable().apply {
                        cornerRadius = dp(14f).toFloat()
                        setColor(selectedFill)
                        setStroke(dp(1.5f), accent)
                    }
                } else {
                    ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_page_chip)?.mutate()
                }
                elevation = dp(if (active) 2.5f else 1.5f).toFloat()
                if (active) setTypeface(typeface, android.graphics.Typeface.BOLD)
            }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            lp.marginEnd = dp(8f)
            chip.setOnClickListener {
                if (p.id != curPage) {
                    curPage = p.id
                    Settings.setCurrentPage(curPage)
                    // 立刻重建分页条让新选中的胶囊马上高亮，不等卡片淡出结束
                    buildPageBar()
                    val box = findViewById<FrameLayout>(R.id.rowsBox)
                    box.animate().alpha(0f).setDuration(90).withEndAction {
                        // 每个页面有独立底图：切换页面后重新应用该页的壁纸/视频/遮罩/取景
                        applyLook()
                        renderFolders()
                        box.animate().alpha(1f).setDuration(170).start()
                    }.start()
                }
            }
            chip.setOnLongClickListener {
                pageMenu(p)
                true
            }
            row.addView(chip, lp)
        }
        // 页面栏不再放第二个“＋”（新建页面并入右下角唯一“＋”的下拉菜单里）。
        row.post {
            val idx = pages.indexOfFirst { it.id == curPage }
            if (idx >= 0 && idx < row.childCount) {
                val c = row.getChildAt(idx)
                findViewById<android.widget.HorizontalScrollView>(R.id.pageBar)
                    .smoothScrollTo((c.left - dp(40f)).coerceAtLeast(0), 0)
            }
            applyUiEdits()
        }
        applyUiEdits()
    }

    private fun askNewPage() {
        PageSpecDialogs.input(
            this, "dialog.home.page_new", "新建页面",
            hint = "页面名（可留空，最多 8 个字）",
            confirmLabel = "创建"
        ) { raw ->
            val id = Repo.addPage(raw)
            if (id != null && id > 0) {
                curPage = id
                Settings.setCurrentPage(id)
                refreshHomeAmbient()
                fillRows()
            } else {
                Toast.makeText(this, "名字不行（重复 / 超过 8 字）", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun pageMenu(p: PageEntity) {
        PageSpecDialogs.choice(
            this, "dialog.home.page_menu", "页面「" + p.name + "」",
            listOf("重命名", "删除"),
            cancelLabel = null
        ) { which ->
            if (which == 0) {
                PageSpecDialogs.input(
                    this, "dialog.home.page_rename", "重命名页面",
                    value = p.name, confirmLabel = "确定"
                ) { raw ->
                    if (!Repo.renamePage(p.id, raw)) {
                        Toast.makeText(this, "页面名最多 8 字且不能重复", Toast.LENGTH_SHORT).show()
                    }
                    buildPageBar()
                }
            } else {
                PageSpecDialogs.confirm(
                    this, "dialog.home.page_delete", "删除页面「" + p.name + "」？",
                    message = "页面内的笔记会移到其他页面。",
                    confirmLabel = "删除", danger = true
                ) {
                    Repo.deletePage(p.id)
                    if (Repo.pages().none { it.id == curPage }) {
                        curPage = Repo.pages().firstOrNull()?.id ?: 1L
                        Settings.setCurrentPage(curPage)
                    }
                    fillRows()
                }
            }
        }
    }

    private fun renderFolders(listIn: List<FolderEntity>? = null) {
        val list = listIn ?: scopeFolders()
        val counts = subtreeCountMap()
        updateInfo()

        val box = findViewById<FrameLayout>(R.id.rowsBox)
        directTarget = null
        // 还没测量：只排一次重绘。原来每次 fillRows 都 post，首屏会渲染两遍、入场动画被抹掉
        if (box.width == 0) {
            if (!renderQueued) {
                renderQueued = true
                box.post {
                    renderQueued = false
                    if (box.width > 0) renderFolders(list)
                }
            }
            return
        }
        releaseAllCardVideos()
        box.removeAllViews()
        blockViews.clear()
        noteViews.clear()
        folderCountViews.clear()

        val notes = scopeNotes()
        if (folderScope != null) {
            // 文件夹画布页：没摆过的笔记/子文件夹默认用整理网格；摆过就用保存的坐标
            val plan = computeTidyPlan(list, notes, box.width, canvasH(box))
            autoFolderPos = plan.folders
            autoNotePos = plan.notes
            // 第一次进入文件夹画布时把自动网格位落库，避免以后编辑排序变化导致卡片乱跳
            for (n in notes) {
                if (!n.hasFXY) plan.notes[n.id]?.let { Repo.setFolderNoteXY(n.id, it[0].toFloat(), it[1].toFloat()) }
            }
            for (f in list) {
                if (!f.hasCustom) plan.folders[f.name]?.let { Repo.setFolderXY(f.name, it[0].toFloat(), it[1].toFloat()) }
            }
        } else {
            autoFolderPos.clear()
            autoNotePos.clear()
        }
        layoutNotes(box, notes)
        layoutBlocks(box, list, counts)
        lastRenderSig = dataSig()
        // 布局完立刻按内容包围盒夹一次：旧 prefs 里可能存着上千万的 tx/ty
        applyCanvas()
        applyUiEdits()
        refreshHomeAmbient()
        // 清掉不属于当前页的卡片会话（比如从笔记返回后对应卡片已不在当前页，避免隐形播放）
        VideoPlayback.releaseCardSessionsNotIn(notes.map { it.id }.toSet())
        canvasView.post { refreshCardVideos() }
        try { UiControlRuntime.applyPage(this, findViewById(android.R.id.content), UiControlRuntime.HOME_PAGE) } catch (_: Throwable) {}
        Diagnostics.event("renderFolders children=" + box.childCount + " notes=" + noteViews.size + " folders=" + blockViews.size)
    }

    private fun updateInfo() {
        val tv = findViewById<TextView>(R.id.tvInfo)
        if (folderScope != null) {
            tv.text = "v" + BuildConfig.VERSION_NAME + " · 文件夹 · " + scopeNotes().size + " 条"
        } else {
            val total = Repo.allNotes().count { it.deletedAt == 0L }
            tv.text = "v" + BuildConfig.VERSION_NAME + " · 共 " + total + " 条 · 本机存储"
        }
    }

    private fun noteAppearanceSig(n: Note): String =
        n.id.toString() + "," + n.wall + "," + Settings.noteScrim(n.id) + "," +
            Settings.noteCardScrim(n.id) + "," + Settings.noteTextAlpha(n.id) + "," +
            Settings.noteCardCropX(n.id) + "," + Settings.noteCardCropY(n.id) + "," +
            Settings.noteCoverWall(n.id) + "," +
            Settings.noteDynCropX(n.id) + "," + Settings.noteDynCropY(n.id) + "," + Settings.noteDynCropZ(n.id) + "," +
            Settings.noteCoverCropX(n.id) + "," + Settings.noteCoverCropY(n.id) + "," + Settings.noteCoverCropZ(n.id)

    /** onResume 用：只有数据或会影响首页版式的设置变了，才值得整页重建 */
    private fun dataSig(): String {
        val scope = folderScope
        if (scope != null) {
            val notes = Repo.inFolder(scope)
            val ns = notes.joinToString("|") { n -> noteAppearanceSig(n) + "," + n.updatedAt }
            val fs = Repo.childFolders(scope).joinToString("|") { it.name + "," + it.parent }
            // 子文件夹里的增删/编辑也要让父层刷新计数，所以带上全库笔记变化指纹与全库文件夹表
            val all = Repo.allNotes()
            val active = all.count { it.deletedAt == 0L }
            val maxAllUpd = all.maxOfOrNull { it.updatedAt } ?: 0L
            val allFs = Repo.folders().joinToString("|") { it.name + "," + it.parent }
            return "F:$scope:$ns:$active:$maxAllUpd:$fs:$allFs:" +
                Settings.folderShape() + ":" + Settings.folderColor() + ":" +
                Settings.folderSizeDp() + ":" + Settings.cardOpacity(curPageTarget())
        }
        val notes = Repo.allNotes()
        val active = notes.count { it.deletedAt == 0L }
        // 只关心首页便签的修改时间；文件夹内笔记的编辑不该让首页整页重建
        val homeNotes = Repo.homeNotes()
        val maxUpd = homeNotes.maxOfOrNull { it.updatedAt } ?: 0L
        val noteApps = homeNotes.joinToString("|") { noteAppearanceSig(it) }
        // fx/fy 是拖拽后的当前位置；视图本身已经在了；放进签名会导致“拖一下再回来”就重建
        val backSig = notes.joinToString(",") { it.id.toString() + ":" + BackNoteStore.file(this, it.id).lastModified() }
        val fs = Repo.topFolders(curPage).joinToString("|") { it.name + "," + it.pageId + "," + it.parent }
        val ps = Repo.pages().joinToString("|") { it.id.toString() + "," + it.name + "," + it.pos }
        return "$active:$maxUpd:$noteApps:$backSig:$fs:$ps:$curPage:" +
            Settings.folderShape() + ":" + Settings.folderColor() + ":" +
            Settings.folderSizeDp() + ":" + Settings.cardOpacity(curPageTarget())
    }

    private fun removeNoteView(id: Long) {
        val idx = noteViews.indexOfFirst { it.tag == id }
        if (idx < 0) return
        val v = noteViews.removeAt(idx)
        if (directTarget === v) directTarget = null
        (v.parent as? ViewGroup)?.removeView(v)
    }

    private fun removeFolderView(name: String) {
        val v = blockViews.remove(name) ?: return
        if (directTarget === v) directTarget = null
        (v.parent as? ViewGroup)?.removeView(v)
        folderCountViews.remove(name)
    }

    private fun updateFolderCount(folder: String) {
        val cnt = Repo.subtreeNoteCount(folder)
        folderCountViews[folder]?.text = String.format("%02d", cnt)
    }

    /** 自由摆放渲染：没拖过的用网格位；拖动过的固定在自定义坐标 */
    private fun layoutBlocks(box: FrameLayout, list: List<FolderEntity>, counts: Map<String, Int>) {
        val grid = computeGrid(list, box.width, canvasH(box))

        for ((i, f) in list.withIndex()) {
            val sz = blockSizeOf(f.name, box.width)
            val w = sz[0]
            val h = sz[1]
            val b = makeFolderBlock(f.name, counts[f.name] ?: 0, w)
            blockViews[f.name] = b
            attachBlockTouch(b, f)
            box.addView(b, FrameLayout.LayoutParams(w, h))

            val g = if (folderScope != null) (autoFolderPos[f.name] ?: grid[f.name]) else grid[f.name]
            val custom = f.hasCustom
            val tx = if (custom) f.fx else (if (g != null) g[0].toFloat() else dp(6f).toFloat())
            val ty = if (custom) f.fy else (if (g != null) g[1].toFloat() else dp(6f).toFloat())
            val nx = tx.coerceIn(-box.width * paperSpan, (box.width * paperSpan - w).coerceAtLeast(0f))
            val ny = ty.coerceIn(-canvasH(box) * paperSpan, (canvasH(box) * paperSpan - h).coerceAtLeast(0f))

            b.translationZ = dp(6f).toFloat()
            if (firstRows) {
                b.alpha = 0f
                b.x = nx
                b.y = ny + dp(14f)
                b.animate()
                    .alpha(1f)
                    .y(ny)
                    .setDuration(160)
                    .setStartDelay((minOf(i, 6) * 16).toLong())
                    .setInterpolator(android.view.animation.DecelerateInterpolator())
                    .start()
            } else {
                b.alpha = 1f
                b.x = nx
                b.y = ny
            }
        }
        if (firstRows) {
            firstRows = false
            val fab = findViewById<TextView>(R.id.fabAdd)
            fab.alpha = 0f
            fab.scaleX = 0.9f
            fab.scaleY = 0.9f
            fab.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(280)
                .setStartDelay((list.size * 46 + 120).toLong())
                .setInterpolator(android.view.animation.DecelerateInterpolator())
                .start()
        }
    }

    /** 网格排布（每行最多 4 个、宽度自适应、行内居中）：没拖过的和「整理」都用它 */
    // ===== 首页笔记块：渲染 / 触摸 / 拖拽 =====
    private fun viewLabel(n: Note) = if (n.title.isEmpty()) " " else n.title

    private fun layoutNotes(box: FrameLayout, list: List<Note>) {
        for ((i, n) in list.withIndex()) {
            val w = dp(150f)
            val h = dp(138f)
            val b = makeNoteBlock(n)
            noteViews.add(b)
            attachNoteTouch(b, n)
            box.addView(b, FrameLayout.LayoutParams(w, h))
            val maxX = (box.width * paperSpan - w).coerceAtLeast(0f)
            val minX = -box.width * paperSpan
            val maxY = (canvasH(box) * paperSpan - h).coerceAtLeast(0f)
            val minY = -canvasH(box) * paperSpan
            val rawX: Float
            val rawY: Float
            if (folderScope != null) {
                if (n.hasFXY) {
                    rawX = n.fx
                    rawY = n.fy
                } else {
                    val auto = autoNotePos[n.id]
                    rawX = auto?.get(0)?.toFloat() ?: dp(40f).toFloat()
                    rawY = auto?.get(1)?.toFloat() ?: dp(60f).toFloat()
                }
            } else {
                rawX = if (n.hx.isFinite()) n.hx else 0f
                rawY = if (n.hy.isFinite()) n.hy else 0f
            }
            val nx = if (rawX.isFinite()) rawX.coerceIn(minX, maxX) else 0f
            val ny = if (rawY.isFinite()) rawY.coerceIn(minY, maxY) else 0f
            b.translationZ = dp(2.5f).toFloat()
            if (firstRows) {
                b.alpha = 0f
                b.x = nx
                b.y = ny + dp(14f)
                b.animate()
                    .alpha(1f)
                    .y(ny)
                    .setDuration(160)
                    .setStartDelay((minOf(i, 6) * 16).toLong())
                    .setInterpolator(android.view.animation.DecelerateInterpolator())
                    .start()
            } else {
                b.alpha = 1f
                b.x = nx
                b.y = ny
            }
        }
    }

    private fun firstFrameKey(file: File, kind: String): String = file.absolutePath + "|" + kind

    private fun cardThumbFile(file: File, kind: String): File {
        val h = Integer.toHexString((file.absolutePath + "|" + kind).hashCode())
        val dir = File(filesDir, "card_thumbs").apply { mkdirs() }
        return File(dir, "${h}_${file.lastModified()}_${file.length()}.jpg")
    }

    /** 取缓存的首帧缩略图（内存 + 磁盘）；没有则返回 null（异步加载用）。 */
    private fun cachedFirstFrame(file: File, kind: String): android.graphics.Bitmap? {
        val key = firstFrameKey(file, kind)
        if (ghostFrameCache.containsKey(key)) return ghostFrameCache[key]
        val tf = cardThumbFile(file, kind)
        if (tf.exists() && tf.length() > 0L) {
            val b = try { BitmapFactory.decodeFile(tf.absolutePath) } catch (_: Throwable) { null }
            if (b != null) {
                ghostFrameCache[key] = b
                return b
            }
        }
        return null
    }

    /** 后台解一帧缩略图并缓存（内存 + 磁盘），绝不在主线程做视频解码（开屏/重建不卡）。 */
    private fun loadFirstFrameAsync(file: File, kind: String, onDone: (android.graphics.Bitmap?) -> Unit) {
        val key = firstFrameKey(file, kind)
        val cached = cachedFirstFrame(file, kind)
        if (cached != null || ghostFrameCache.containsKey(key)) {
            onDone(cached)
            return
        }
        firstFrameExec.execute {
            val bmp = try { DynamicWall.firstFrameScaled(file, kind, 512) } catch (_: Throwable) { null }
            if (bmp != null) {
                try {
                    val tf = cardThumbFile(file, kind)
                    java.io.FileOutputStream(tf).use { out ->
                        bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 86, out)
                    }
                } catch (_: Throwable) {}
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                ghostFrameCache[key] = bmp
                onDone(bmp)
            }
        }
    }

    private fun makeNoteBlock(n: Note, registerVideo: Boolean = true): FrameLayout {
        val wall = n.wall
        val wallIdx = wall.toIntOrNull()
        val customWall = File(filesDir, "wallnote_" + n.id + ".jpg")
        val openIdx = Settings.openIndex(wall)
        val cropX = Settings.noteCardCropX(n.id)
        val cropY = Settings.noteCardCropY(n.id)
        val cardAspect = 150f / 138f
        // 封面默认跟随笔记内部动态视频；独立封面视频优先
        val cardMedia = DynamicWall.cardSource(filesDir, n.id, wall, Settings.noteCoverWall(n.id))
        val bmp: android.graphics.Bitmap? = if (cardMedia != null) null else when {
            wall == "custom" && customWall.exists() ->
                Settings.decodeCardWall(this, wall, customWall, cropX, cropY, cardAspect, 1600)
            openIdx >= 0 ->
                Settings.decodeCardWall(this, wall, null, cropX, cropY, cardAspect, 1600)
            else -> null
        }
        var scrimColor = 0
        if (bmp != null) {
            val sa = (Settings.noteCardScrim(n.id) * 255 / 100).coerceIn(0, 255)
            scrimColor = (sa shl 24) or (Settings.paperColor("note") and 0x00FFFFFF)
        }
        val darkImage = if (bmp != null) {
            CardWallDrawable.blendedIsDark(
                wall + "@" + n.id + "@" + scrimColor + "@" + cropX + "@" + cropY +
                    "@" + bmp.width + "x" + bmp.height,
                bmp, scrimColor
            )
        } else false
        val presetLightCard = bmp == null && wallIdx != null && wallIdx != 0
        val themeInk = Themes.color(this, R.attr.cInk)
        val rawInk = when {
            cardMedia != null -> 0xFFFFFFFF.toInt()
            bmp != null -> if (darkImage) 0xFFFFFFFF.toInt() else 0xFF1F2329.toInt()
            presetLightCard -> 0xFF1F2329.toInt()
            else -> themeInk
        }
        // 摘要/日期不再用旧暖纸色的土褐灰 #8D8370：浅底用中性墨灰（70% 透明），暗底用干净的浅白
        val rawSub = when {
            cardMedia != null -> 0xE6FFFFFF.toInt()
            bmp != null -> if (darkImage) 0xE0FFFFFF.toInt() else 0xB31F2329.toInt()
            presetLightCard -> 0xB31F2329.toInt()
            else -> (themeInk and 0x00FFFFFF) or (0xB3 shl 24)
        }
        // 笔记内部设置的「文字透明」也同步到卡片上的标题/摘要/日期
        val ta = Settings.noteTextAlpha(n.id).coerceIn(0, 100)
        fun fadeAlpha(c: Int): Int {
            val a = (android.graphics.Color.alpha(c) * ta / 100).coerceIn(0, 255)
            return (c and 0x00FFFFFF) or (a shl 24)
        }
        val inkColor = fadeAlpha(rawInk)
        val subColor = fadeAlpha(rawSub)
        // 笔记的壁纸跟着上卡片：图片壁纸 / 预设纸色 / 默认卡（放在正面，随翻转一起动）
        val rawCardBg: android.graphics.drawable.Drawable? = when {
            bmp != null -> CardWallDrawable(
                bmp,
                dp(HomeCardSpec.radiusDpFor(n.id)).toFloat(),
                scrimColor,
                Themes.color(this@MainActivity, R.attr.cLine),
                dp(1f).toFloat(),
                0.5f,
                0.5f,
                fillBounds = true
            )
            wallIdx != null -> Settings.presetDrawable(wallIdx, "note").apply {
                cornerRadius = dp(HomeCardSpec.radiusDpFor(n.id)).toFloat()
                setStroke(dp(1f), Themes.color(this@MainActivity, R.attr.cLine))
            }
            else -> ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_home_note_card)
        }
        val cardBg = rawCardBg?.mutate() ?: android.graphics.drawable.GradientDrawable()
        val block = CardFlipView(this).apply {
            tag = n.id
            setTag(R.id.ui_edit_key, "note_card_" + n.id)
            isClickable = true
            isFocusable = true
            // 叠在别的卡片上时，默认 6dp 的黑影会显得特别重；统一压成 2.5dp 的浅影
            translationZ = dp(2.5f).toFloat()
            if (android.os.Build.VERSION.SDK_INT >= 28) {
                outlineSpotShadowColor = 0x1A23201A
                outlineAmbientShadowColor = 0x1223201A
            }
        }
        block.front.background = cardBg
        UiControlTags.tag(block.front, "home.card.surface")
        block.back.background = (
            ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_home_note_card)
                ?.mutate() ?: android.graphics.drawable.GradientDrawable()
            )
        val cardShapeNow = HomeCardSpec.shapeFor(n.id)
        val cardRadiusPxNow = dp(HomeCardSpec.radiusDpFor(n.id)).toFloat()
        block.clipFaceToShape(block.front, cardShapeNow, cardRadiusPxNow)
        block.clipFaceToShape(block.back, cardShapeNow, cardRadiusPxNow)
        block.back.addView(
            CardFlipBackContent.build(this, n),
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        )
        if (n.id in flippedNoteIds) block.setShowingBack(true, notify = false)
        block.onFaceCommitted = { back ->
            if (back) flippedNoteIds.add(n.id) else flippedNoteIds.remove(n.id)
            refreshCardVideos()
        }
        // 视频/GIF 封面层：放在内容文字下面，随卡片圆角裁切
        if (cardMedia != null) {
            val (mf, mk) = cardMedia
            if (!registerVideo) {
                // 拖拽幽灵：先放首帧占位；视频用独立 ghost 会话继续播放（不占用也不抢原卡片的会话）
                if (mk == "video") {
                    val ph = ImageView(this).apply {
                        scaleType = ImageView.ScaleType.CENTER_CROP
                        setBackgroundColor(0xFF3A342B.toInt())
                    }
                    val cached = cachedFirstFrame(mf, mk)
                    if (cached != null) ph.setImageBitmap(cached)
                    block.front.addView(ph, FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
                    ))
                    val tv = android.view.TextureView(this)
                    tv.alpha = 0f
                    var ghostFrameShown = false
                    val owner = "ghostcard:${n.id}"
                    var token = -1L
                    var vw = 0
                    var vh = 0
                    val coverW = Settings.noteCoverWall(n.id)
                    val useCover = DynamicWall.kind(coverW).isNotEmpty() &&
                        DynamicWall.coverFile(filesDir, coverW, n.id).let { it.exists() && it.length() > 0 }
                    val cx = if (useCover) Settings.noteCoverCropX(n.id) else Settings.noteCardVideoCropX(n.id)
                    val cy = if (useCover) Settings.noteCoverCropY(n.id) else Settings.noteCardVideoCropY(n.id)
                    val cz = if (useCover) Settings.noteCoverCropZ(n.id) else Settings.noteCardVideoCropZ(n.id)
                    fun applyMatrix() {
                        val w = tv.width
                        val h = tv.height
                        if (w <= 0 || h <= 0 || vw <= 0 || vh <= 0) return
                        tv.setTransform(DynamicWall.videoMatrix(w, h, vw, vh, cz, cx, cy))
                    }
                    tv.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> applyMatrix() }
                    tv.surfaceTextureListener = object : android.view.TextureView.SurfaceTextureListener {
                        override fun onSurfaceTextureAvailable(st: android.graphics.SurfaceTexture, w: Int, h: Int) {
                            token = VideoPlayback.bind(owner, mf.absolutePath, android.view.Surface(st),
                                object : VideoPlayback.Listener {
                                    override fun onVideoReady(vw0: Int, vh0: Int) {
                                        vw = vw0; vh = vh0; applyMatrix()
                                    }
                                    override fun onVideoError(what: Int, extra: Int) {}
                                }, DynamicWall.sourceKey(mf))
                            VideoPlayback.setPlaying(owner, true)
                        }
                        override fun onSurfaceTextureSizeChanged(st: android.graphics.SurfaceTexture, w: Int, h: Int) {
                            applyMatrix()
                        }
                        override fun onSurfaceTextureDestroyed(st: android.graphics.SurfaceTexture): Boolean {
                            if (token != -1L) VideoPlayback.detachSurface(owner, token)
                            token = -1L
                            return true
                        }
                        override fun onSurfaceTextureUpdated(st: android.graphics.SurfaceTexture) {
                            if (!ghostFrameShown) {
                                ghostFrameShown = true
                                tv.alpha = 1f
                            }
                        }
                    }
                    block.front.addView(tv, FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
                    ))
                    dragGhostLiveOwner = owner
                } else {
                    val iv = ImageView(this)
                    iv.scaleType = ImageView.ScaleType.CENTER_CROP
                    try {
                        val bmp = cachedFirstFrame(mf, mk) ?: try {
                            val b = DynamicWall.firstFrame(mf, mk)
                            val key = firstFrameKey(mf, mk)
                            if (b != null) ghostFrameCache[key] = b
                            b
                        } catch (_: Throwable) { null }
                        if (bmp != null) iv.setImageBitmap(bmp) else iv.setBackgroundColor(0xFF3A342B.toInt())
                    } catch (_: Throwable) {}
                    block.front.addView(iv, FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
                    ))
                }
            } else {
            cardVideos.remove(n.id)?.let { releaseCardVideo(it) }
            val holder = CardVideoHolder(n.id, block, mf, mk)
            val coverW = Settings.noteCoverWall(n.id)
            val useCover = DynamicWall.kind(coverW).isNotEmpty() &&
                DynamicWall.coverFile(filesDir, coverW, n.id).let { it.exists() && it.length() > 0 }
            if (mk == "gif") {
                holder.cropX = if (useCover) Settings.noteCoverCropX(n.id) else Settings.noteCardGifCropX(n.id)
                holder.cropY = if (useCover) Settings.noteCoverCropY(n.id) else Settings.noteCardGifCropY(n.id)
                holder.cropZ = if (useCover) Settings.noteCoverCropZ(n.id) else Settings.noteCardGifCropZ(n.id)
            } else {
                holder.cropX = if (useCover) Settings.noteCoverCropX(n.id) else Settings.noteCardVideoCropX(n.id)
                holder.cropY = if (useCover) Settings.noteCoverCropY(n.id) else Settings.noteCardVideoCropY(n.id)
                holder.cropZ = if (useCover) Settings.noteCoverCropZ(n.id) else Settings.noteCardVideoCropZ(n.id)
            }
            cardVideos[n.id] = holder
            // 恢复这张卡片上次的封面视频声音开关
            holder.soundOn = Settings.cardVideoSoundOn(n.id)
            // 视频/GIF 首帧占位：未加载前先铺一层（缓存首帧或深色底），避免开屏时露出白色再突然出现视频
            val placeholder = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setBackgroundColor(0xFF3A342B.toInt())
                isClickable = false
                isFocusable = false
            }
            val cachedFrame = cachedFirstFrame(mf, mk)
            if (cachedFrame != null) {
                placeholder.setImageBitmap(cachedFrame)
            } else {
                loadFirstFrameAsync(mf, mk) { bmp ->
                    if (placeholder.parent != null && bmp != null) placeholder.setImageBitmap(bmp)
                }
            }
            block.front.addView(placeholder, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
            ))
            if (mk == "video") {
                val tv = android.view.TextureView(this)
                holder.texture = tv
                // 出第一帧前保持透明，露出后面的首帧占位，不能先盖一层黑/白
                tv.alpha = 0f
                tv.surfaceTextureListener = object : android.view.TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(st: android.graphics.SurfaceTexture, w: Int, h: Int) {
                        // Surface 重建后 TextureView 仍是原来的 tv，恢复引用，否则 bindCardVideo 会因为 texture==null 直接返回
                        holder.texture = tv
                        bindCardVideo(holder)
                    }
                    override fun onSurfaceTextureSizeChanged(st: android.graphics.SurfaceTexture, w: Int, h: Int) {
                        holder.matrixApplied = false
                        applyCardVideoMatrix(holder)
                    }
                    override fun onSurfaceTextureDestroyed(st: android.graphics.SurfaceTexture): Boolean {
                        // 只解绑画面输出，不释放播放器（播放器交给 VideoPlayback 会话池管理）
                        VideoPlayback.detachSurface("card:${holder.noteId}", holder.videoToken)
                        holder.texture = null
                        return true
                    }
                    override fun onSurfaceTextureUpdated(st: android.graphics.SurfaceTexture) {
                        if (!holder.frameShown) {
                            holder.frameShown = true
                            tv.alpha = 1f
                        }
                        // 兜底：首帧到来时如果矩阵还没成功套用，再补一次
                        if (!holder.matrixApplied && holder.videoW > 0 && holder.videoH > 0) {
                            applyCardVideoMatrix(holder)
                        }
                    }
                }
                tv.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                    holder.matrixApplied = false
                    applyCardVideoMatrix(holder)
                }
                block.front.addView(tv, FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
                ))
            } else {
                val iv = ImageView(this)
                iv.scaleType = ImageView.ScaleType.MATRIX
                holder.image = iv
                iv.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                    holder.matrixApplied = false
                    applyCardVideoMatrix(holder)
                }
                block.front.addView(iv, FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
                ))
            }
            } // end registerVideo
            // 视频卡不再整张压暗，也不加渐变暗角：视频保持 100% 原亮度
            // 文字可读性只靠紧贴字形的细阴影（见下方 setShadowLayer），不形成灰色“纸底”
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14f), dp(12f), dp(12f), 0)
        }
        val nameView = TextView(this).apply {
            text = viewLabel(n)
            setTextColor(inkColor)
            textSize = 16f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setTypeface(android.graphics.Typeface.create("serif", android.graphics.Typeface.NORMAL))
            if (cardMedia != null) {
                // 注意 setShadowLayer 的半径是像素，不是 dp；之前传 dp(4.5)=16px 形成大片灰晕像灰纸底。
                // 现在只用 ~1dp 紧贴字形的暗边，既清楚又不发灰。
                setShadowLayer(dp(1.0f).toFloat(), 0f, dp(0.4f).toFloat(), 0xE0000000.toInt())
            }
        }
        content.addView(nameView)
        val plain = RichText.plain(n.content).trim()
        if (plain.isNotEmpty()) {
            val excerpt = TextView(this).apply {
                text = plain
                setTextColor(subColor)
                textSize = 11f
                maxLines = 4
                ellipsize = android.text.TextUtils.TruncateAt.END
                setLineSpacing(dp(1.5f).toFloat(), 1f)
                if (cardMedia != null) {
                    // 注意 setShadowLayer 的半径是像素，不是 dp；之前传 dp(4.5)=16px 形成大片灰晕像灰纸底。
                // 现在只用 ~1dp 紧贴字形的暗边，既清楚又不发灰。
                setShadowLayer(dp(1.0f).toFloat(), 0f, dp(0.4f).toFloat(), 0xE0000000.toInt())
                }
            }
            val lpEx = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            lpEx.topMargin = dp(4f)
            content.addView(excerpt, lpEx)
        }
        block.front.addView(
            content,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT)
        )
        val date = TextView(this).apply {
            val df = java.text.SimpleDateFormat("M月d日", java.util.Locale.CHINA)
            text = df.format(java.util.Date(n.updatedAt))
            setTextColor(subColor)
            textSize = 11f
            letterSpacing = 0.08f
            if (cardMedia != null) {
                // 注意 setShadowLayer 的半径是像素，不是 dp；之前传 dp(4.5)=16px 形成大片灰晕像灰纸底。
                // 现在只用 ~1dp 紧贴字形的暗边，既清楚又不发灰。
                setShadowLayer(dp(1.0f).toFloat(), 0f, dp(0.4f).toFloat(), 0xE0000000.toInt())
            }
        }
        val lp2 = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.START
        )
        lp2.leftMargin = dp(14f)
        lp2.bottomMargin = dp(10f)
        block.front.addView(date, lp2)
        block.setOnClickListener {
            if (block.isShowingBack) {
                if (onNoteBackFaceClick?.invoke(n) == true) return@setOnClickListener
                startActivity(Intent(this, com.sideroca.shinian.editor.FinalEditActivity::class.java)
                    .putExtra("id", n.id).putExtra("back", true))
            } else {
                // B 方案正式入口：笔记卡片直接进 Flow 新编辑器；背景视频由 FlowEditActivity 自己建 flowbg 会话
                startActivity(Intent(this, com.sideroca.shinian.editor.FinalEditActivity::class.java).putExtra("id", n.id))
            }
        }
        block.setFaceAlpha((Settings.cardOpacity(curPageTarget()) * 255 / 100).coerceIn(26, 255))
        return block
    }

    // ===== 首页卡片快捷编辑（长按松手弹出，不用先进入笔记）=====
    private fun refreshHomeAfterCardEdit() {
        try { fillRows() } catch (_: Throwable) {}
        try { refreshHomeAmbient() } catch (_: Throwable) {}
    }

    private fun beginHomeNoteImageCrop(uri: Uri, noteId: Long) {
        try {
            val tmp = File(cacheDir, "home_wall_src_${noteId}.jpg")
            contentResolver.openInputStream(uri)?.use { input ->
                tmp.outputStream().use { out -> input.copyTo(out) }
            } ?: run {
                Toast.makeText(this, "背景读取失败", Toast.LENGTH_SHORT).show()
                return
            }
            val out = File(filesDir, "wallnote_${noteId}.jpg")
            pendingImageCropNoteId = noteId
            val cardView = noteViews.firstOrNull { it.tag == noteId }
            val cardAspect = if (cardView != null && cardView.width > 0 && cardView.height > 0) {
                cardView.width.toFloat() / cardView.height.toFloat()
            } else HomeCardSpec.aspectFor(noteId)
            homeImageCropResult.launch(
                Intent(this, CropActivity::class.java)
                    .putExtra("src", tmp.absolutePath)
                    .putExtra("target", "note")
                    .putExtra("shape", "rect")
                    .putExtra("aspect", cardAspect)
                    .putExtra("overlayShape", HomeCardSpec.shapeFor(noteId))
                    .putExtra("radiusDp", HomeCardSpec.radiusDpFor(noteId))
                    .putExtra("outPath", out.absolutePath)
                    .putExtra("deleteSrc", false)
            )
        } catch (_: Throwable) {
            Toast.makeText(this, "背景读取失败", Toast.LENGTH_SHORT).show()
        }
    }

    private fun applyHomeNoteGif(uri: Uri, noteId: Long) {
        val dest = DynamicWall.noteFile(filesDir, DynamicWall.PAGE_GIF, noteId)
        if (!DynamicWall.copyUri(this, uri, dest)) {
            Toast.makeText(this, "动态图读取失败", Toast.LENGTH_SHORT).show()
            return
        }
        Repo.byId(noteId)?.let { n ->
            n.wall = DynamicWall.PAGE_GIF
            Repo.update(n)
        }
        refreshHomeAfterCardEdit()
        Toast.makeText(this, "已设置卡片动态图背景", Toast.LENGTH_SHORT).show()
        launchHomeVideoCrop(noteId, "gifcard")
    }

    private fun applyHomeNoteVideo(uri: Uri, noteId: Long) {
        val dest = DynamicWall.noteFile(filesDir, DynamicWall.PAGE_VIDEO, noteId)
        try { VideoPlayback.release("card:$noteId", null) } catch (_: Throwable) {}
        try { VideoPlayback.release("note:$noteId", null) } catch (_: Throwable) {}
        if (!DynamicWall.copyUri(this, uri, dest)) {
            Toast.makeText(this, "视频背景读取失败", Toast.LENGTH_SHORT).show()
            return
        }
        Repo.byId(noteId)?.let { n ->
            n.wall = DynamicWall.PAGE_VIDEO
            Repo.update(n)
        }
        refreshHomeAfterCardEdit()
        Toast.makeText(this, "已设置卡片视频背景", Toast.LENGTH_SHORT).show()
        launchHomeVideoCrop(noteId, "note")
    }

    private fun applyHomeCoverVideo(uri: Uri, noteId: Long) {
        val dest = DynamicWall.coverFile(filesDir, DynamicWall.PAGE_VIDEO, noteId)
        try { VideoPlayback.release("card:$noteId", null) } catch (_: Throwable) {}
        if (!DynamicWall.copyUri(this, uri, dest)) {
            Toast.makeText(this, "封面视频读取失败", Toast.LENGTH_SHORT).show()
            return
        }
        launchHomeVideoCrop(noteId, "cover")
    }

    private fun launchHomeVideoCrop(noteId: Long, kind: String) {
        val cover = kind == "cover"
        val card = kind == "card"
        val gifCard = kind == "gifcard"
        val gifBg = kind == "gifbg"
        val wall = Repo.byId(noteId)?.wall ?: ""
        val file = if (cover) DynamicWall.coverFile(filesDir, DynamicWall.PAGE_VIDEO, noteId)
                   else DynamicWall.noteFile(filesDir, wall, noteId)
        if (!file.exists() || file.length() <= 0) {
            Toast.makeText(this, "当前没有可调整的封面媒体", Toast.LENGTH_SHORT).show()
            return
        }
        if (!cover) {
            val wk = DynamicWall.kind(wall)
            if ((gifCard || gifBg) && wk != "gif") {
                Toast.makeText(this, "当前没有笔记动态图背景可调整", Toast.LENGTH_SHORT).show()
                return
            }
            if (!(gifCard || gifBg) && wk != "video") {
                Toast.makeText(this, "当前没有笔记视频背景可调整", Toast.LENGTH_SHORT).show()
                return
            }
        }
        pendingVideoCropNoteId = noteId
        pendingVideoCropKind = kind
        val focusX = when {
            cover -> Settings.noteCoverCropX(noteId)
            card -> Settings.noteCardVideoCropX(noteId)
            gifCard -> Settings.noteCardGifCropX(noteId)
            gifBg -> Settings.noteGifCropX(noteId)
            else -> Settings.noteDynCropX(noteId)
        }
        val focusY = when {
            cover -> Settings.noteCoverCropY(noteId)
            card -> Settings.noteCardVideoCropY(noteId)
            gifCard -> Settings.noteCardGifCropY(noteId)
            gifBg -> Settings.noteGifCropY(noteId)
            else -> Settings.noteDynCropY(noteId)
        }
        val zoom = when {
            cover -> Settings.noteCoverCropZ(noteId)
            card -> Settings.noteCardVideoCropZ(noteId)
            gifCard -> Settings.noteCardGifCropZ(noteId)
            gifBg -> Settings.noteGifCropZ(noteId)
            else -> Settings.noteDynCropZ(noteId)
        }
        val cardShape = cover || card || gifCard
        // 取景比例按这张卡片当前真实布局尺寸来（而不是只信全局常量）；取不到时再回退 HomeCardSpec。
        val cardView = noteViews.firstOrNull { it.tag == noteId }
        val cardAspect = if (cardShape && cardView != null && cardView.width > 0 && cardView.height > 0) {
            cardView.width.toFloat() / cardView.height.toFloat()
        } else HomeCardSpec.aspectFor(noteId)
        homeVideoCropResult.launch(
            Intent(this, VideoCropActivity::class.java)
                .putExtra("video", file.absolutePath)
                .putExtra("aspect", if (cardShape) cardAspect else DynamicWall.windowAspect(this))
                .putExtra("shape", if (cardShape) HomeCardSpec.shapeFor(noteId) else "rect")
                .putExtra("radiusDp", if (cardShape) HomeCardSpec.radiusDpFor(noteId) else 0f)
                .putExtra("focusX", focusX)
                .putExtra("focusY", focusY)
                .putExtra("zoom", zoom)
        )
    }

    private fun homeCoverSummary(note: Note): String {
        val c = Settings.noteCoverWall(note.id)
        val f = DynamicWall.coverFile(filesDir, c, note.id)
        return when {
            DynamicWall.kind(c).isNotEmpty() && f.exists() && f.length() > 0 -> "已用独立封面 · 点击更改"
            DynamicWall.kind(note.wall).isNotEmpty() -> "跟随笔记内部视频 · 点击更改"
            else -> "未设置 · 点击选择封面视频"
        }
    }

    private fun homeCoverCropSummary(note: Note): String {
        val c = Settings.noteCoverWall(note.id)
        val cf = DynamicWall.coverFile(filesDir, c, note.id)
        if (DynamicWall.kind(c) == "video" && cf.exists() && cf.length() > 0) return "独立封面 · 卡片形状"
        val nf = DynamicWall.noteFile(filesDir, note.wall, note.id)
        if (DynamicWall.kind(note.wall) == "video" && nf.exists() && nf.length() > 0) return "笔记内部视频 · 卡片形状"
        if (DynamicWall.kind(note.wall) == "gif" && nf.exists() && nf.length() > 0) return "笔记内部动态图 · 卡片形状"
        return "暂无可调整的封面媒体"
    }

    private fun homeNoteBgCropSummary(note: Note): String {
        val nf = DynamicWall.noteFile(filesDir, note.wall, note.id)
        return if (DynamicWall.kind(note.wall) == "video" && nf.exists() && nf.length() > 0) "笔记背景视频 · 全屏" else "暂无背景视频"
    }

    private fun homeNoteBgGifCropSummary(note: Note): String {
        val nf = DynamicWall.noteFile(filesDir, note.wall, note.id)
        return if (DynamicWall.kind(note.wall) == "gif" && nf.exists() && nf.length() > 0) "笔记背景动态图 · 全屏" else "暂无动态图背景"
    }

    private fun showHomeCoverDialog(note: Note, anchor: View) {
        val box = com.sideroca.shinian.editor.ui.EditorUiKit.box(this)
        box.addView(com.sideroca.shinian.editor.ui.EditorUiKit.title(this, "封面视频"))
        box.addView(com.sideroca.shinian.editor.ui.EditorUiKit.hint(this, "只改首页卡片缩略图；默认跟随笔记内部视频/动态图。"))
        var popup: android.widget.PopupWindow? = null
        val dp = { v: Float -> (v * d).toInt() }
        fun act(label: String, run: () -> Unit) {
            box.addView(com.sideroca.shinian.editor.ui.EditorUiKit.actionButton(this, label) { popup?.dismiss(); run() },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6f) })
        }
        act("跟随笔记内部视频（默认）") {
            Settings.setNoteCoverWall(note.id, "")
            try { VideoPlayback.release("card:${note.id}", null) } catch (_: Throwable) {}
            refreshHomeAfterCardEdit()
        }
        act("选择独立封面视频…") {
            pendingPickNoteId = note.id
            homeCoverVideoPick.launch("video/*")
        }
        val c = Settings.noteCoverWall(note.id)
        val cf = DynamicWall.coverFile(filesDir, c, note.id)
        val hasIndependentVideo = DynamicWall.kind(c) == "video" && cf.exists() && cf.length() > 0
        val hasInternalVideo = DynamicWall.kind(note.wall) == "video" &&
            DynamicWall.noteFile(filesDir, note.wall, note.id).let { it.exists() && it.length() > 0 }
        if (hasIndependentVideo) {
            act("调整封面取景（卡片形状）…") { launchHomeVideoCrop(note.id, "cover") }
        } else if (hasInternalVideo) {
            act("调整封面取景（笔记内部视频·卡片形状）…") { launchHomeVideoCrop(note.id, "card") }
        }
        if (DynamicWall.kind(c).isNotEmpty() && cf.exists() && cf.length() > 0) {
            act("清除独立封面，恢复跟随") {
                Settings.setNoteCoverWall(note.id, "")
                try { VideoPlayback.release("card:${note.id}", null) } catch (_: Throwable) {}
                refreshHomeAfterCardEdit()
            }
        }
        popup = com.sideroca.shinian.ui.UiCardHost.showNativeCard(this, anchor, "card.home.cover", box)
    }

    private fun shapesLabel(shape: String): String = when (shape) {
        "roundrect" -> "圆角矩形"; "circle" -> "圆形"; "cut" -> "切角"; "rect" -> "矩形"
        "pill" -> "胶囊"; "diamond" -> "菱形"; "hexagon" -> "六边形"; "trapezoid" -> "梯形"
        "parallelogram" -> "平行四边形"; "arch" -> "拱形"; "bookmark" -> "书签"
        "dogear" -> "折角"; "bubble" -> "气泡"; "triangle" -> "三角"; else -> shape
    }

    /** 每张首页卡片独立选择形状/圆角；取景框与卡片本体共用同一份设置。 */
    private fun showHomeCardShapeDialog(noteId: Long, anchor: View) {
        val box = com.sideroca.shinian.editor.ui.EditorUiKit.box(this)
        box.addView(com.sideroca.shinian.editor.ui.EditorUiKit.title(this, "卡片形状"))
        box.addView(com.sideroca.shinian.editor.ui.EditorUiKit.hint(this, "每张卡片可单独设置；取景框会按当前卡片形状和实际宽高比裁切。"))
        val shapes = listOf(
            "roundrect" to "圆角矩形", "circle" to "圆形", "cut" to "切角",
            "rect" to "矩形", "pill" to "胶囊", "diamond" to "菱形",
            "hexagon" to "六边形", "trapezoid" to "梯形", "parallelogram" to "平行四边形",
            "arch" to "拱形", "bookmark" to "书签", "dogear" to "折角", "bubble" to "气泡",
            "triangle" to "三角"
        )
        val curShape = Settings.noteCardShape(noteId)
        var popup: android.widget.PopupWindow? = null
        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        var row: LinearLayout? = null
        var countInRow = 0
        for ((shape, label) in shapes) {
            if (row == null || countInRow >= 3) {
                row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, dp(4f), 0, 0)
                }
                grid.addView(row)
                countInRow = 0
            }
            val chip = com.sideroca.shinian.editor.ui.EditorUiKit.chip(this, if (shape == curShape) "✓$label" else label, selected = shape == curShape) {
                Settings.setNoteCardShape(noteId, shape)
                refreshHomeAfterCardEdit()
                Toast.makeText(this, "卡片形状：$label", Toast.LENGTH_SHORT).show()
                popup?.dismiss()
            }
            row?.addView(chip, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(6f)
            })
            countInRow++
        }
        box.addView(grid)
        box.addView(com.sideroca.shinian.editor.ui.EditorUiKit.sectionLabel(this, "圆角半径（仅圆角矩形生效）"))
        box.addView(com.sideroca.shinian.editor.ui.EditorUiKit.sliderRowWithTracking(
            this, "圆角半径", 0, 40,
            Math.round(HomeCardSpec.radiusDpFor(noteId)).coerceIn(0, 40),
            { "${it}dp" },
            onStartTracking = { com.sideroca.shinian.editor.ui.EditorUiKit.setPopupAlpha(popup, 0.62f) },
            onStopTracking = {
                com.sideroca.shinian.editor.ui.EditorUiKit.setPopupAlpha(popup, 1f)
                refreshHomeAfterCardEdit()
            }
        ) { v ->
            Settings.setNoteCardRadiusDp(noteId, v.toFloat())
        })
        popup = com.sideroca.shinian.editor.ui.EditorUiKit.showCard(this, anchor, box, onDismiss = {
            refreshHomeAfterCardEdit()
        })
    }

    private fun showHomeCardMenu(note: Note, anchor: View) {
        val box = com.sideroca.shinian.editor.ui.EditorUiKit.box(this)
        val ink = com.sideroca.shinian.editor.ui.EditorUiKit.ink(this)
        val sub = com.sideroca.shinian.editor.ui.EditorUiKit.sub(this)
        val accent = com.sideroca.shinian.editor.ui.EditorUiKit.accent(this)
        fun withPct(color: Int, pct: Int): Int {
            val a = (android.graphics.Color.alpha(color) * pct.coerceIn(0, 100) / 100f).toInt().coerceIn(0, 255)
            return (color and 0x00FFFFFF) or (a shl 24)
        }
        fun dp(v: Float) = (v * d).toInt()
        var popup: android.widget.PopupWindow? = null

        // 头部：标题 + 一行副标题，不再堆一长句说明
        box.addView(TextView(this).apply {
            text = note.title.ifBlank { "未命名卡片" }
            textSize = 18f
            typeface = android.graphics.Typeface.create("serif", android.graphics.Typeface.BOLD)
            setTextColor(ink)
            includeFontPadding = false
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        box.addView(TextView(this).apply {
            text = "卡片快捷设置 · 不用进入笔记"
            textSize = 11.5f
            letterSpacing = 0.04f
            setTextColor(withPct(sub, 85))
            includeFontPadding = false
            setPadding(0, dp(5f), 0, dp(2f))
        })

        fun sectionHeader(label: String): LinearLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2f), dp(14f), 0, dp(7f))
            addView(View(this@MainActivity).apply {
                background = android.graphics.drawable.GradientDrawable().apply {
                    cornerRadius = dp(2f).toFloat()
                    setColor(accent)
                }
            }, LinearLayout.LayoutParams(dp(3f), dp(12f)))
            addView(TextView(this@MainActivity).apply {
                text = label
                textSize = 12f
                letterSpacing = 0.12f
                typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
                setTextColor(accent)
                includeFontPadding = false
                setPadding(dp(7f), 0, 0, 0)
            })
        }

        fun optionRow(
            glyph: String, title: String, desc: String,
            selected: Boolean, onClick: () -> Unit
        ): LinearLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = ContextCompat.getDrawable(this@MainActivity, if (selected) R.drawable.bg_chip_on else R.drawable.bg_btn_line)
            isClickable = true
            setPadding(dp(12f), dp(11f), dp(10f), dp(11f))
            setOnClickListener { popup?.dismiss(); onClick() }
            Touch.press(this, 0.97f)
            addView(TextView(this@MainActivity).apply {
                text = glyph
                textSize = 16f
                gravity = Gravity.CENTER
                setTextColor(if (selected) accent else withPct(sub, 95))
                background = android.graphics.drawable.GradientDrawable().apply {
                    cornerRadius = dp(10f).toFloat()
                    setColor(withPct(if (selected) accent else ink, if (selected) 26 else 10))
                }
            }, LinearLayout.LayoutParams(dp(34f), dp(34f)))
            val texts = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
            }
            texts.addView(TextView(this@MainActivity).apply {
                text = title
                textSize = 14f
                setTextColor(if (selected) accent else ink)
                typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
                includeFontPadding = false
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
            texts.addView(TextView(this@MainActivity).apply {
                text = desc
                textSize = 11f
                setTextColor(withPct(sub, 90))
                includeFontPadding = false
                maxLines = 2
                setLineSpacing(dp(1.5f).toFloat(), 1f)
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(0, dp(4f), 0, 0)
            })
            addView(texts, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(10f)
            })
            addView(TextView(this@MainActivity).apply {
                text = if (selected) "✓" else "›"
                textSize = if (selected) 16f else 21f
                setTextColor(if (selected) accent else withPct(sub, 70))
                gravity = Gravity.CENTER
                includeFontPadding = false
            }, LinearLayout.LayoutParams(dp(22f), LinearLayout.LayoutParams.WRAP_CONTENT))
        }

        fun addOption(row: LinearLayout) {
            box.addView(row, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(6f) })
        }

        val wallKind = DynamicWall.kind(note.wall)
        val current = when {
            wallKind == "video" -> "video"
            wallKind == "gif" -> "gif"
            note.wall.isNotBlank() && note.wall != "none" -> "image"
            else -> "default"
        }
        box.addView(sectionHeader("卡片背景"))
        addOption(optionRow("▧", "图片背景", "相册选择 · 手动取景", current == "image") {
            pendingPickNoteId = note.id
            homeNoteImagePick.launch("image/*")
        })
        addOption(optionRow("◈", "动态图背景", "GIF / 动态 WebP / APNG", current == "gif") {
            pendingPickNoteId = note.id
            homeNoteGifPick.launch("image/*")
        })
        addOption(optionRow("▶", "视频背景", "静音循环 · 铺满卡片", current == "video") {
            pendingPickNoteId = note.id
            homeNoteVideoPick.launch("video/*")
        })
        addOption(optionRow("↺", "恢复默认", "回到笔记纸色背景", current == "default") {
            Repo.byId(note.id)?.let { n ->
                n.wall = ""
                Repo.update(n)
            }
            refreshHomeAfterCardEdit()
        })

        box.addView(sectionHeader("卡片外形"))
        val curShapeLabel = shapesLabel(Settings.noteCardShape(note.id))
        addOption(optionRow("◈", "卡片形状 / 圆角", "$curShapeLabel · 圆角 ${Math.round(HomeCardSpec.radiusDpFor(note.id))}dp", false) {
            showHomeCardShapeDialog(note.id, anchor)
        })

        box.addView(sectionHeader("首页封面"))
        val coverW = Settings.noteCoverWall(note.id)
        val coverF = DynamicWall.coverFile(filesDir, coverW, note.id)
        val hasCover = DynamicWall.kind(coverW).isNotEmpty() && coverF.exists() && coverF.length() > 0
        addOption(optionRow("▤", "封面视频", homeCoverSummary(note), hasCover) {
            showHomeCoverDialog(note, anchor)
        })
        addOption(optionRow("⌖", "封面取景", homeCoverCropSummary(note), false) {
            val c = Settings.noteCoverWall(note.id)
            val cf = DynamicWall.coverFile(filesDir, c, note.id)
            if (DynamicWall.kind(c) == "video" && cf.exists() && cf.length() > 0) launchHomeVideoCrop(note.id, "cover")
            else if (DynamicWall.kind(note.wall) == "video" &&
                DynamicWall.noteFile(filesDir, note.wall, note.id).let { it.exists() && it.length() > 0 }
            ) launchHomeVideoCrop(note.id, "card")
            else if (DynamicWall.kind(note.wall) == "gif" &&
                DynamicWall.noteFile(filesDir, note.wall, note.id).let { it.exists() && it.length() > 0 }
            ) launchHomeVideoCrop(note.id, "gifcard")
            else Toast.makeText(this, "当前没有封面媒体可调整", Toast.LENGTH_SHORT).show()
        })
        if (DynamicWall.kind(note.wall) == "video") {
            addOption(optionRow("▣", "背景视频取景", homeNoteBgCropSummary(note), false) {
                launchHomeVideoCrop(note.id, "note")
            })
        } else if (DynamicWall.kind(note.wall) == "gif") {
            addOption(optionRow("▣", "背景动态图取景", homeNoteBgGifCropSummary(note), false) {
                launchHomeVideoCrop(note.id, "gifbg")
            })
        }
        box.addView(sectionHeader("声音"))
        val cardSoundOn = try { Settings.cardVideoSoundOn(note.id) } catch (_: Throwable) { false }
        addOption(optionRow("♪", "卡片封面声音", if (cardSoundOn) "已开启" else "已关闭", cardSoundOn) {
            Settings.setCardVideoSoundOn(note.id, !cardSoundOn)
            refreshHomeAfterCardEdit()
        })
        val ambCfg = try { com.sideroca.shinian.editor.audio.AmbientAudioStore.load(this, note.id) } catch (_: Throwable) { com.sideroca.shinian.editor.audio.AmbientConfig() }
        val ambReady = ambCfg.path.isNotBlank() && File(ambCfg.path).exists()
        addOption(optionRow("♫", "本笔记背景声", if (!ambReady) "未设置（在笔记外观/氛围音乐中设置）" else if (ambCfg.enabled) "已开启" else "已关闭", ambReady && ambCfg.enabled) {
            if (!ambReady) {
                Toast.makeText(this, "本笔记还没有背景声，进入笔记后可设置", Toast.LENGTH_SHORT).show()
            } else {
                try {
                    com.sideroca.shinian.editor.audio.AmbientAudioStore.save(this, note.id, ambCfg.copy(enabled = !ambCfg.enabled))
                    Toast.makeText(this, if (ambCfg.enabled) "本笔记背景声已关闭" else "本笔记背景声已开启", Toast.LENGTH_SHORT).show()
                } catch (_: Throwable) {}
            }
        })
        popup = com.sideroca.shinian.ui.UiCardHost.showNativeCard(this, anchor, "card.home.card_menu", box)
    }

    private fun attachNoteTouch(block: View, note: Note) {
        val slop = ViewConfiguration.get(this).scaledTouchSlop.toFloat()
        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        val flip = block as? CardFlipView
        var downX = 0f
        var downY = 0f
        var lastX = 0f
        var lastY = 0f
        /** 这次手势里出现过第二根手指 = 捏合缩放，绝不能再当成长按拖拽/翻面 */
        var multi = false
        /** 本次手势已经进入翻面（短滑跟手旋转，后续不再触发长按拖动） */
        var flipActive = false
        /** 按下时正在惯性/吸附中被冻结：本次触摸只用于继续拖或轻点停面，不当作卡片点击 */
        var grabbedMotion = false
        var velocityTracker: android.view.VelocityTracker? = null

        fun flipSpan(): Float {
            val minSideOnScreen =
                minOf(block.width.toFloat(), block.height.toFloat()).coerceAtLeast(1f) * canvasScale
            return CardFlipMath.flipSpanPx(minSideOnScreen, resources.displayMetrics.density)
        }

        fun recycleTracker() {
            try {
                velocityTracker?.recycle()
            } catch (_: Throwable) {
            }
            velocityTracker = null
        }

        val startDrag = Runnable {
            if (dragGhost == null && !multi && !scaleDetector.isInProgress) {
                beginDragNote(block, note, lastX, lastY)
            }
        }
        block.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    multi = false
                    flipActive = false
                    // 惯性/吸附中再次触摸：先冻结在当前角度（可继续拖；轻点则在 UP 时吸附到最近面）
                    grabbedMotion = flip?.stopMotionForTouch() == true
                    downX = e.rawX
                    downY = e.rawY
                    lastX = downX
                    lastY = downY
                    // 甩动惯性需要松手速度：整段手势喂给 VelocityTracker
                    recycleTracker()
                    velocityTracker = android.view.VelocityTracker.obtain()
                    velocityTracker?.addMovement(e)
                    // 触碰某张卡片只打开这张卡片的声音，不静音其他正在出声的卡片（允许多路同时播放）
                    lastAudibleCardId = note.id
                    cardAudioMutedByBlank = false
                    cardVideos[note.id]?.takeIf { it.kind == "video" && !it.soundOn }?.let {
                        it.soundOn = true
                        Settings.setCardVideoSoundOn(note.id, true)
                        syncCardVideoVolumes()
                    }
                    // 双指已经进入缩放时，不要再给这张卡加“按下缩小”反馈：
                    // 它会在缩放过程中单独缩一下再弹回，看起来像卡片位置闪了一下。
                    if (!scaleDetector.isInProgress) {
                        v.animate().scaleX(0.96f).scaleY(0.96f).setDuration(80).start()
                        if (!grabbedMotion) handler.postDelayed(startDrag, 380)
                    }
                    false
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    velocityTracker?.addMovement(e)
                    // 双指落下：取消长按拖拽/翻面/惯性 + 立刻把按下缩小归零（不要用 120ms 动画慢慢回，
                    // 那会在缩放的开头几帧继续改变卡片大小，观感就是位置闪）。
                    multi = true
                    handler.removeCallbacks(startDrag)
                    if (dragGhost != null) endDrag(lastX, lastY, true)
                    if (flipActive) {
                        flip?.cancelDrag()
                        flipActive = false
                    } else if (flip?.isInertiaRunning == true) {
                        flip?.abortInertia()
                    }
                    v.animate().cancel()
                    v.scaleX = 1f
                    v.scaleY = 1f
                    false
                }
                MotionEvent.ACTION_MOVE -> {
                    velocityTracker?.addMovement(e)
                    lastX = e.rawX
                    lastY = e.rawY
                    if (multi || e.pointerCount > 1) {
                        multi = true
                        handler.removeCallbacks(startDrag)
                        false
                    } else if (dragGhost != null) {
                        moveDrag(e.rawX, e.rawY)
                        true
                    } else {
                        val dx = e.rawX - downX
                        val dy = e.rawY - downY
                        // 短滑（在 380ms 长按触发前离开 slop）= 翻面；长按后走上面的 dragGhost 拖动，
                        // 两条路互斥，不会一边转卡一边拖走。
                        if (!flipActive && flip != null && (abs(dx) > slop || abs(dy) > slop)) {
                            handler.removeCallbacks(startDrag)
                            val ax = CardFlipMath.axisForDrag(dx, dy, slop)
                            if (ax != null && ax != CardFlipMath.Axis.NONE) {
                                flip.beginDrag(ax)
                                flipActive = true
                            }
                        }
                        if (flipActive && flip != null) {
                            flip.updateDrag(dx, dy, flipSpan())
                            true
                        } else {
                            false
                        }
                    }
                }
                MotionEvent.ACTION_UP -> {
                    handler.removeCallbacks(startDrag)
                    velocityTracker?.addMovement(e)
                    var vx = 0f
                    var vy = 0f
                    velocityTracker?.let {
                        try {
                            it.computeCurrentVelocity(1000)
                            vx = it.xVelocity
                            vy = it.yVelocity
                        } catch (_: Throwable) {
                        }
                        try {
                            it.recycle()
                        } catch (_: Throwable) {
                        }
                    }
                    velocityTracker = null
                    if (multi) {
                        multi = false
                        // 缩放结束：如果长按幽灵/翻面/惯性还在（极端时序），先无条件取消并复原
                        if (dragGhost != null) endDrag(e.rawX, e.rawY, true)
                        if (flipActive) {
                            flip?.cancelDrag()
                            flipActive = false
                        } else if (grabbedMotion) {
                            flip?.settleToNearestFace()
                            grabbedMotion = false
                        }
                        v.animate().cancel()
                        v.scaleX = 1f
                        v.scaleY = 1f
                        false
                    } else if (dragGhost != null) {
                        val wasMoved = abs(e.rawX - downX) > slop || abs(e.rawY - downY) > slop
                        // 长按后原地松手（没拖动）→ 弹出卡片快捷编辑面板，不用进入笔记；
                        // 真正拖动过才落位移动。
                        endDrag(e.rawX, e.rawY, !wasMoved)
                        grabbedMotion = false
                        if (!wasMoved) block.postDelayed({
                            if (!isFinishing && !isDestroyed) showHomeCardMenu(note, block)
                        }, 80L)
                        true
                    } else if (flipActive && flip != null) {
                        // 松手：慢拖按 0.5 阈值；有足够速度则沿当前轴继续多圈惯性再吸附
                        val axisVelocity = CardFlipMath.axisVelocity(vx, vy, flip.axis)
                        flip.endDrag(axisVelocityPxPerSec = axisVelocity, spanPx = flipSpan())
                        flipActive = false
                        grabbedMotion = false
                        v.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
                        true
                    } else if (grabbedMotion && flip != null) {
                        // 惯性中轻点：吸附到最近整面，不触发卡片点击
                        flip.settleToNearestFace()
                        grabbedMotion = false
                        v.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
                        true
                    } else {
                        v.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
                        false
                    }
                }
                MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(startDrag)
                    recycleTracker()
                    multi = false
                    if (flipActive) {
                        flip?.cancelDrag()
                        flipActive = false
                    } else if (grabbedMotion) {
                        flip?.settleToNearestFace()
                    }
                    grabbedMotion = false
                    if (dragGhost != null) {
                        endDrag(lastX, lastY, true)
                    } else {
                        v.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
                    }
                    false
                }
                else -> false
            }
        }
    }

    /** 双指缩放开始：中止所有首页笔记卡片上还在跑的翻转惯性。 */
    private fun abortCardFlipInertia() {
        for (v in noteViews) {
            (v as? CardFlipView)?.abortInertia()
        }
    }

    /** 背面点击的默认原型占位（后续由 onNoteBackFaceClick / 背面笔记替代）。 */
    private fun openBackNotePrototype(note: Note) {
        PageSpecDialogs.confirm(
            this, "dialog.home.back_note_proto", "背面笔记（原型）",
            message = "《" + note.title.trim().ifEmpty { "无标题" } + "》\n\n" +
                "背面自由文本区域已预留。\n" +
                "后续可通过 onNoteBackFaceClick 打开独立的背面笔记/自由文本编辑器。",
            confirmLabel = "知道了", cancelLabel = ""
        ) {}
    }

    private fun beginDragNote(view: View, note: Note, rawX: Float, rawY: Float) {
        val host = findViewById<ViewGroup>(android.R.id.content) ?: return
        host.getLocationOnScreen(hostLoc)
        val desk = findViewById<FrameLayout>(R.id.rowsBox)
        val parent = desk.parent as? View ?: return
        val pl = IntArray(2)
        parent.getLocationOnScreen(pl)
        val deskScreenX = pl[0] + desk.left + canvasTx
        val deskScreenY = pl[1] + desk.top + canvasTy
        val viewScreenX = deskScreenX + canvasScale * view.x
        val viewScreenY = deskScreenY + canvasScale * view.y
        grabDX = rawX - viewScreenX
        grabDY = rawY - viewScreenY
        dragOriginal = view
        dragNote = note

        val ghost = makeNoteBlock(note, registerVideo = false)
        ghost.tag = "drag_ghost"
        // 拖拽幽灵保持原卡片当前面（背面卡片被拖起时也显示背面）
        if (ghost is CardFlipView && view is CardFlipView) {
            ghost.setShowingBack(view.isShowingBack, notify = false)
        }
        host.addView(ghost, FrameLayout.LayoutParams(view.width, view.height))
        ghost.x = viewScreenX - hostLoc[0]
        ghost.y = viewScreenY - hostLoc[1]
        ghost.pivotX = 0f
        ghost.pivotY = 0f
        // 幽灵层在 host（未缩放）里：大小必须乘上画布缩放，否则 0.1×/2× 时拖起来的卡片会和原卡片不一样大
        ghost.scaleX = 1.06f * canvasScale
        ghost.scaleY = 1.06f * canvasScale
        ghost.translationZ = dp(12f).toFloat()
        dragGhost = ghost

        view.visibility = View.INVISIBLE
        showTempHoleIfHidden()
        val chipV = findViewById<View>(R.id.trashChip)
        chipV.visibility = View.VISIBLE
        chipV.alpha = 0f
        chipV.scaleX = 0.86f
        chipV.scaleY = 0.86f
        chipV.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(200)
            .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
        chipV.post { alignTrashChipToHole() }
        findViewById<View>(R.id.btnSearchBar).visibility = View.INVISIBLE
        findViewById<View>(R.id.pageBar).visibility = View.INVISIBLE
        trashHot = false
        applyTrashColors()
        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    }

    private fun renameFolderDialog(oldName: String, onRenamed: (String) -> Unit = {}) {
        PageSpecDialogs.input(
            this, "dialog.home.folder_rename", "重命名文件夹",
            value = oldName, hint = "文件夹名（可留空）",
            confirmLabel = "确定", maxLength = 16
        ) { raw ->
            val newName = raw
            if (!Repo.renameFolder(oldName, newName)) {
                Toast.makeText(this, "文件夹名最多 16 字且不能重复", Toast.LENGTH_SHORT).show()
            } else {
                onRenamed(newName)
                fillRows()
            }
        }
    }

    private fun confirmDeleteNote(n: Note, restore: View? = null) {
        PageSpecDialogs.confirm(
            this, "dialog.home.note_delete", "删除「" + viewLabel(n) + "」？",
            message = "移入回收站，可恢复。",
            confirmLabel = "删除", danger = true,
            onCancel = { restore?.visibility = View.VISIBLE }
        ) {
            Repo.softDelete(listOf(n.id))
            Diagnostics.event("deleteNote id=${n.id} folder=${n.folder}")
            // 只摘掉这一张卡，不整页重建：removeAllViews 后再滑动容易出残影
            removeNoteView(n.id)
            updateFolderCount(n.folder)
            updateInfo()
            lastRenderSig = dataSig()
        }
    }

    private fun computeGrid(list: List<FolderEntity>, deskW: Int, deskH: Int): HashMap<String, IntArray> {
        val res = HashMap<String, IntArray>()
        if (deskW <= 0 || deskH <= 0) return res
        val gap = dp(9f)
        val rowGap = dp(12f)
        val startY = (deskH * 0.20f).toInt().coerceAtLeast(dp(24f))
        val rows = ArrayList<ArrayList<Pair<String, Int>>>()
        var cur = ArrayList<Pair<String, Int>>()
        var use = 0
        for (f in list) {
            val w = blockSizeOf(f.name, deskW)[0]
            if (cur.size >= 4 || (cur.isNotEmpty() && use + w + gap > deskW)) {
                rows.add(cur)
                cur = ArrayList()
                use = 0
            }
            cur.add(f.name to w)
            use += w + gap
        }
        if (cur.isNotEmpty()) rows.add(cur)
        var ry = startY
        for (row in rows) {
            var total = 0
            for (it in row) total += it.second
            total += gap * (row.size - 1)
            var rx = ((deskW - total) / 2).coerceAtLeast(dp(4f))
            for ((nm, w) in row) {
                res[nm] = intArrayOf(rx, ry)
                rx += w + gap
            }
            // 每行按这一行最高的块推进，避免自定义形状（带下方名字）互相压住
            val rowH = row.maxOf { blockSizeOf(it.first, deskW)[1] }
            ry += maxOf(rowH, if (Settings.folderShape().isEmpty()) dp(46f) else dp(62f)) + rowGap
        }
        return res
    }

    /**
     * 整理用的「简化圣诞树」排布。
     *
     * 行序：第 1 行 2 个（笔记、文件夹）→ 第 2 行 3 个（笔记、文件夹、笔记）
     *      → 第 3 行 2 个 → 第 4 行 3 个……依次交替。
     * 每行整体居中；文件夹在 3 个那行的正中间，笔记在两边。
     * 某一类用完时，用另一类补位，保证所有块都被摆进去。
     */
    private data class TidyItem(
        val note: Note?,
        val folder: FolderEntity?,
        val w: Int,
        val h: Int
    )

    private data class TidyPlan(
        val notes: HashMap<Long, IntArray>,
        val folders: HashMap<String, IntArray>
    )

    private enum class TidyMode { CLASSIC, TIMELINE }

    private fun computeTidyPlan(
        folders: List<FolderEntity>,
        notes: List<Note>,
        deskW: Int,
        deskH: Int
    ): TidyPlan {
        val noteXY = HashMap<Long, IntArray>()
        val folderXY = HashMap<String, IntArray>()
        if (deskW <= 0 || deskH <= 0) return TidyPlan(noteXY, folderXY)

        val gapBase = dp(12f)
        val rowGap = dp(16f)
        val noteW = dp(150f)
        val noteH = dp(138f)
        val startY = (deskH * 0.06f).toInt().coerceAtLeast(dp(8f))

        var ni = 0
        var fi = 0
        var row = 0
        var y = startY

        fun takeNote(): TidyItem? {
            if (ni >= notes.size) return null
            val n = notes[ni++]
            return TidyItem(n, null, noteW, noteH)
        }

        fun takeFolder(): TidyItem? {
            if (fi >= folders.size) return null
            val f = folders[fi++]
            val sz = blockSizeOf(f.name, deskW)
            return TidyItem(null, f, sz[0], sz[1])
        }

        while (ni < notes.size || fi < folders.size) {
            val pattern = if (row % 2 == 0) intArrayOf(0, 1) else intArrayOf(0, 1, 0)
            val items = ArrayList<TidyItem>(pattern.size)
            for (kind in pattern) {
                // kind=0 优先笔记，kind=1 优先文件夹；缺了就互相补位
                val picked = if (kind == 0) (takeNote() ?: takeFolder()) else (takeFolder() ?: takeNote())
                if (picked == null) break
                items.add(picked)
            }
            if (items.isEmpty()) break

            var sumW = 0
            for (it in items) sumW += it.w
            val gap = if (items.size > 1) {
                val room = (deskW - sumW).coerceAtLeast(0)
                minOf(gapBase, room / (items.size - 1))
            } else 0
            val totalW = sumW + gap * (items.size - 1)
            var x = (deskW - totalW) / 2f
            val rowH = items.maxOf { it.h }
            for (it in items) {
                // 同一行按垂直中心对齐：文件夹会落在两个笔记的中间高度
                val iy = y + (rowH - it.h) / 2f
                if (it.note != null) {
                    noteXY[it.note.id] = intArrayOf(x.toInt(), iy.toInt())
                } else if (it.folder != null) {
                    folderXY[it.folder.name] = intArrayOf(x.toInt(), iy.toInt())
                }
                x += it.w + gap
            }
            y += rowH + rowGap
            row++
        }
        return TidyPlan(noteXY, folderXY)
    }

    /**
     * 时间线整理：笔记和文件夹混在一起按 **创建时间** 升序，
     * 从左到右（越靠左越早）；一行放不下就换行，行与行也是从上到下越来越晚。
     */
    private fun computeTimelinePlan(
        folders: List<FolderEntity>,
        notes: List<Note>,
        deskW: Int,
        deskH: Int
    ): TidyPlan {
        val noteXY = HashMap<Long, IntArray>()
        val folderXY = HashMap<String, IntArray>()
        if (deskW <= 0 || deskH <= 0) return TidyPlan(noteXY, folderXY)

        // 分区：文件夹在上，笔记在下；各分区内部都按创建时间从早到晚、左早右晚
        val folderItems = folders
            .sortedWith(compareBy<FolderEntity>({ it.createdAt }, { it.name }))
            .map { f ->
                val sz = blockSizeOf(f.name, deskW)
                TidyItem(null, f, sz[0], sz[1])
            }
        val noteItems = notes
            .sortedWith(compareBy<Note>(
                {
                    when {
                        it.createdAt > 0L -> it.createdAt
                        it.updatedAt > 0L -> it.updatedAt
                        else -> it.id
                    }
                },
                { it.id }
            ))
            .map { n -> TidyItem(n, null, dp(150f), dp(138f)) }

        val padX = dp(12f).toFloat()
        val gapX = dp(12f).toFloat()
        val gapY = dp(16f).toFloat()
        var y = (deskH * 0.06f).coerceAtLeast(dp(8f).toFloat())

        // 固定两排：文件夹一排在上，笔记一排在下；每排都从左到右按创建时间排，绝不换行
        if (folderItems.isNotEmpty()) {
            val rowH = folderItems.maxOf { it.h }.toFloat()
            var x = padX
            for (it in folderItems) {
                val iy = (y + (rowH - it.h) / 2f).toInt()
                it.folder?.let { f -> folderXY[f.name] = intArrayOf(x.toInt(), iy) }
                x += it.w + gapX
            }
            y += rowH + gapY
        }
        if (noteItems.isNotEmpty()) {
            val rowH = noteItems.maxOf { it.h }.toFloat()
            var x = padX
            for (it in noteItems) {
                val iy = (y + (rowH - it.h) / 2f).toInt()
                it.note?.let { n -> noteXY[n.id] = intArrayOf(x.toInt(), iy) }
                x += it.w + gapX
            }
        }
        return TidyPlan(noteXY, folderXY)
    }

    private fun showTidyModeDialog() {
        PageSpecDialogs.choice(
            this, "dialog.home.tidy_mode", "选择整理方式",
            listOf(
                "经典整理（圣诞树）",
                "时间线整理（按创建时间 · 左早右晚）",
                "新编辑器 · Flow（B 实验）"
            )
        ) { which ->
            when (which) {
                0 -> tidyUp(TidyMode.CLASSIC)
                1 -> tidyUp(TidyMode.TIMELINE)
                2 -> {
                    val note = Repo.allNotes()
                        .filter { it.deletedAt == 0L }
                        .maxByOrNull { it.updatedAt }
                    if (note == null) android.widget.Toast.makeText(this, "还没有笔记", android.widget.Toast.LENGTH_SHORT).show()
                    else startActivity(Intent(this, com.sideroca.shinian.editor.FinalEditActivity::class.java).putExtra("id", note.id))
                }
            }
        }
    }

    /** 整理：清除全部自定义坐标，按所选方式动画归位 */
    private fun tidyUp(mode: TidyMode = TidyMode.CLASSIC) {
        val box = findViewById<FrameLayout>(R.id.rowsBox)
        if (box.width == 0) return
        val folders = scopeFolders()
        val notes = scopeNotes()
        val plan = when (mode) {
            TidyMode.CLASSIC -> computeTidyPlan(folders, notes, box.width, canvasH(box))
            TidyMode.TIMELINE -> computeTimelinePlan(folders, notes, box.width, canvasH(box))
        }

        val moves = ArrayList<Triple<View, Float, Float>>()
        for (f in folders) {
            val p = plan.folders[f.name] ?: continue
            val nx = p[0].toFloat()
            val ny = p[1].toFloat()
            Repo.setFolderXY(f.name, nx, ny)
            val v = blockViews[f.name] ?: continue
            moves.add(Triple(v, nx, ny))
        }
        for (n in notes) {
            val p = plan.notes[n.id] ?: continue
            val nx = p[0].toFloat()
            val ny = p[1].toFloat()
            if (folderScope != null) Repo.setFolderNoteXY(n.id, nx, ny) else Repo.setNoteXY(n.id, nx, ny)
            val v = noteViews.firstOrNull { it.tag == n.id } ?: continue
            moves.add(Triple(v, nx, ny))
        }

        // 从上到下、从左到右依次落位，看起来像树一层层展开
        moves.sortWith(compareBy({ it.third }, { it.second }))
        for ((idx, m) in moves.withIndex()) {
            m.first.animate()
                .x(m.second)
                .y(m.third)
                .setDuration(260)
                .setStartDelay((idx * 18).toLong())
                .setInterpolator(android.view.animation.DecelerateInterpolator())
                .start()
        }
        // 整理完把视角收回；延迟要覆盖最后一个动画
        box.postDelayed({ fitCanvas(box) }, (380L + moves.size * 18L))
        Toast.makeText(
            this,
            if (mode == TidyMode.TIMELINE) "已按时间线整理" else "已整理",
            Toast.LENGTH_SHORT
        ).show()
    }

    /**
     * 当前所有块在「mainContent 坐标」里的包围盒。
     * 缩放时用它把焦点夹在内容附近，避免手指落在远处空白时把整簇内容推出屏幕。
     */
    private fun contentBoundsInViewport(box: FrameLayout): android.graphics.RectF? {
        var minX = Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        var any = false
        fun add(v: View) {
            if (v.width <= 0 || v.height <= 0) return
            val l = box.left + canvasTx + v.x * canvasScale
            val t = box.top + canvasTy + v.y * canvasScale
            minX = minOf(minX, l)
            minY = minOf(minY, t)
            maxX = maxOf(maxX, l + v.width * canvasScale)
            maxY = maxOf(maxY, t + v.height * canvasScale)
            any = true
        }
        blockViews.values.forEach(::add)
        noteViews.forEach(::add)
        if (!any) return null
        return android.graphics.RectF(minX, minY, maxX, maxY)
    }

    /**
     * 视角「适应内容」：把所有块都收进视野里。
     * 这是"找不到东西"的**救命键** —— 缩放/平移走远了，一键回来。
     */
    private fun fitCanvas(box: FrameLayout) {
        if (box.width <= 0 || box.height <= 0) return
        val vs = ArrayList<View>()
        vs.addAll(blockViews.values)
        vs.addAll(noteViews)
        var minX = Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        for (v in vs) {
            if (v === dragGhost) continue
            minX = minOf(minX, v.x)
            minY = minOf(minY, v.y)
            maxX = maxOf(maxX, v.x + v.width)
            maxY = maxOf(maxY, v.y + v.height)
        }
        if (minX > maxX || minY > maxY) {
            animateCanvasTo(1f, 0f, 0f)
            return
        }
        val pad = dp(18f).toFloat()
        minX -= pad
        minY -= pad
        maxX += pad
        maxY += pad
        val cw = (maxX - minX).coerceAtLeast(1f)
        val ch = (maxY - minY).coerceAtLeast(1f)
        val vh = canvasH(box).toFloat()
        // 只缩小不放大（放大会让人失去空间感）；下限与捏合缩放一致，免得下次一捏就跳
        val s = minOf(box.width / cw, vh / ch).coerceIn(minZoom, 1f)
        val tx = (box.width - cw * s) / 2f - minX * s
        val ty = (vh - ch * s) / 2f - minY * s
        animateCanvasTo(s, tx, ty)
    }

    /** 视角动画：双击空白 / 整理后归位都走这里，避免“唰”地瞬移 */
    private fun animateCanvasTo(s: Float, tx: Float, ty: Float, duration: Long = 300L) {
        canvasAnim?.cancel()
        val s0 = canvasScale
        val x0 = canvasTx
        val y0 = canvasTy
        if (abs(s - s0) < 0.0005f && abs(tx - x0) < 0.5f && abs(ty - y0) < 0.5f) {
            setCanvas(s, tx, ty)
            return
        }
        val a = android.animation.ValueAnimator.ofFloat(0f, 1f)
        a.duration = duration
        a.interpolator = android.view.animation.DecelerateInterpolator()
        var cancelled = false
        a.addUpdateListener {
            val t = it.animatedValue as Float
            canvasScale = s0 + (s - s0) * t
            canvasTx = x0 + (tx - x0) * t
            canvasTy = y0 + (ty - y0) * t
            applyCanvas()
        }
        a.addListener(object : android.animation.AnimatorListenerAdapter() {
            override fun onAnimationCancel(animation: android.animation.Animator) {
                cancelled = true
            }

            override fun onAnimationEnd(animation: android.animation.Animator) {
                if (!cancelled) setCanvas(s, tx, ty)
                if (canvasAnim === a) canvasAnim = null
            }
        })
        canvasAnim = a
        a.start()
    }

    /** 设置视角并落盘 */
    private fun setCanvas(s: Float, tx: Float, ty: Float) {
        canvasScale = s
        canvasTx = tx
        canvasTy = ty
        applyCanvas()
        getSharedPreferences("canvas", MODE_PRIVATE).edit()
            .putFloat("s", s).putFloat("x", tx).putFloat("y", ty).apply()
    }

    private fun updateBlockAlpha() {
        val a = (Settings.cardOpacity(curPageTarget()) * 255 / 100).coerceIn(26, 255)
        for (v in blockViews.values) v.background?.alpha = a
        for (v in noteViews) {
            if (v is CardFlipView) v.setFaceAlpha(a) else v.background?.alpha = a
        }
    }

    private fun blockWidth(name: String): Int {
        val tp = android.graphics.Paint()
        tp.typeface = android.graphics.Typeface.create("serif", android.graphics.Typeface.NORMAL)
        tp.textSize = com.sideroca.shinian.SpUtil.spToPx(resources.displayMetrics, 15f)
        val w = tp.measureText(name) + dp(40f)
        return w.toInt().coerceIn(dp(64f), dp(300f))
    }

    /** 当前风格下每个块的占位（宽,高），单位 px */
    private fun blockSizeOf(name: String, maxW: Int = Int.MAX_VALUE): IntArray {
        val shape = Settings.folderShape()
        val base = dp(Settings.folderSizeDp().toFloat()).toFloat()
        val out = if (shape.isEmpty()) {
            FolderStyle.barFootprint(base, name)
        } else {
            FolderStyle.iconFootprint(base, shape, name)
        }
        // 名字再长也不能宽过画布（否则右边会被裁掉，看起来像“只显示两个字”）
        out[0] = out[0].coerceAtMost(maxW.coerceAtLeast(dp(40f)))
        return out
    }

    private fun makeFolderBlock(name: String, count: Int, widthPx: Int): LinearLayout {
        val shape = Settings.folderShape()
        val block = LinearLayout(this).apply {
            isClickable = true
            isFocusable = true
            setTag(R.id.ui_edit_key, "folder_block_" + name)
        }
        UiControlTags.tag(block, "home.folder.surface")
        if (shape.isEmpty()) {
            // 长条（吃颜色与大小；默认 = 原来的素笺观感）
            val S = Settings.folderSizeDp()
            val basePx = dp(S.toFloat()).toFloat()
            val fill = Settings.folderColor()
            block.orientation = LinearLayout.HORIZONTAL
            block.gravity = Gravity.CENTER_VERTICAL
            block.background = FolderShapeDrawable("bar", fill, dp(1f).toFloat())
            block.setPadding(
                dp(S * FolderStyle.BAR_PAD_L), 0, dp(S * FolderStyle.BAR_PAD_R), 0
            )
            val nameColor = FolderStyle.textColor(fill)
            // 长条不显示 01/02 之类计数；名字完整显示占满可用宽度
            val maxTextW = (widthPx - dp(S * FolderStyle.BAR_PAD_L) - dp(S * FolderStyle.BAR_PAD_R))
                .coerceAtLeast(dp(24f))
            val baseFont = FolderStyle.fontPx(basePx, "bar", name)
            val namePx = FolderStyle.fitTextPx(name, baseFont, maxTextW)
            val nameView = TextView(this).apply {
                text = name
                setTextColor(nameColor)
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, namePx)
                // 字号缩到下限仍放不下 → 水平轻压，保证完整标题，不裁切
                textScaleX = FolderStyle.fitTextScale(name, namePx, maxTextW)
                maxLines = 1
                ellipsize = null
                includeFontPadding = false
                setTypeface(android.graphics.Typeface.create("serif", android.graphics.Typeface.NORMAL))
            }
            block.addView(nameView, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        } else if (shape == "image") {
            // 自定义图标图片：圆角方形图片 + 下方名字（和自定义形状同一套排版）
            val S = Settings.folderSizeDp()
            val basePx = dp(S.toFloat()).toFloat()
            val iconSide = dp(S.toFloat()).coerceAtLeast(1)
            block.orientation = LinearLayout.VERTICAL
            block.gravity = Gravity.CENTER_HORIZONTAL
            block.setPadding(dp(2f), 0, dp(2f), 0)
            val icon = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                clipToOutline = true
                outlineProvider = object : android.view.ViewOutlineProvider() {
                    override fun getOutline(v: View, o: android.graphics.Outline) {
                        o.setRoundRect(0, 0, v.width, v.height, 0.22f * v.width)
                    }
                }
                val f = Settings.folderIconFile(this@MainActivity)
                val bmp = if (f.exists()) Settings.decode(f.absolutePath, 512) else null
                if (bmp != null) setImageBitmap(bmp)
                else background = FolderShapeDrawable("roundrect", Settings.folderColor(), dp(1f).toFloat())
                alpha = (Settings.cardOpacity(curPageTarget()) * 255 / 100).coerceIn(26, 255) / 255f
            }
            block.addView(icon, LinearLayout.LayoutParams(iconSide, iconSide))

            val labelPx = (basePx * 0.24f).coerceAtLeast(10f)
            val labelW = (widthPx - dp(4f)).coerceAtLeast(dp(30f))
            val labelTextW = labelW * 2
            val namePx = FolderStyle.fitTextPx(name, labelPx, labelTextW)
            val nameView = TextView(this).apply {
                text = name
                gravity = Gravity.CENTER
                maxLines = 2
                ellipsize = null
                includeFontPadding = false
                setTypeface(android.graphics.Typeface.create("serif", android.graphics.Typeface.NORMAL))
                setTextColor(Themes.color(this@MainActivity, R.attr.cInk))
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, namePx)
                textScaleX = FolderStyle.fitTextScale(name, namePx, labelTextW)
                setLineSpacing(0f, 0.95f)
            }
            val labelH = (labelPx * 2.55f).toInt()
            block.addView(
                nameView,
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, labelH)
            )
        } else {
            // 自定义形状：**形状保持原尺寸，名字放到下方一行**。
            // 这样圆/方/菱形再小，长标题也能完整显示，不会被裁成两个字。
            val S = Settings.folderSizeDp()
            val basePx = dp(S.toFloat()).toFloat()
            val fill = Settings.folderColor()
            // 统一正方形图标区：所有自定义形状看起来一样大，不会有的宽有的窄
            val iconSide = dp(S.toFloat()).coerceAtLeast(1)
            val labelPx = (basePx * 0.24f).coerceAtLeast(10f)
            val labelW = (widthPx - dp(4f)).coerceAtLeast(dp(30f))
            block.orientation = LinearLayout.VERTICAL
            block.gravity = Gravity.CENTER_HORIZONTAL
            block.setPadding(dp(2f), 0, dp(2f), 0)

            val icon = FrameLayout(this).apply {
                background = FolderShapeDrawable(shape, fill, dp(1f).toFloat())
            }
            if (shape == "triangle") icon.setPadding(0, dp(S * 0.30f), 0, 0)
            block.addView(
                icon,
                LinearLayout.LayoutParams(iconSide, iconSide)
            )

            // 名字允许折两行；按「两行总宽」估算，最后再用 textScaleX 兜底。
            val labelTextW = labelW * 2
            val namePx = FolderStyle.fitTextPx(name, labelPx, labelTextW)
            val nameView = TextView(this).apply {
                text = name
                gravity = Gravity.CENTER
                maxLines = 2
                ellipsize = null
                includeFontPadding = false
                setTypeface(android.graphics.Typeface.create("serif", android.graphics.Typeface.NORMAL))
                // ★ 名字在形状**下方**的纸面上，不能用形状内部的自动字色
                //   （绿底会算成白字，白字落在米白纸上 = 看起来标题消失）
                setTextColor(Themes.color(this@MainActivity, R.attr.cInk))
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, namePx)
                textScaleX = FolderStyle.fitTextScale(name, namePx, labelTextW)
                setLineSpacing(0f, 0.95f)
            }
            val labelH = (labelPx * 2.55f).toInt()
            block.addView(
                nameView,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, labelH
                )
            )
            icon.background?.let {
                it.mutate()
                it.alpha = (Settings.cardOpacity(curPageTarget()) * 255 / 100).coerceIn(26, 255)
            }
        }
        block.setOnClickListener {
            openFolder(name)
        }
        block.background?.let {
            it.mutate()
            it.alpha = (Settings.cardOpacity(curPageTarget()) * 255 / 100).coerceIn(26, 255)
        }
        return block
    }

    // ===== 拖拽交互（安全版）=====
    private fun attachBlockTouch(block: View, folder: FolderEntity) {
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        var downX = 0f
        var downY = 0f
        var lastX = 0f
        var lastY = 0f
        /** 这次手势里出现过第二根手指 = 捏合缩放，绝不能再当成长按拖拽 */
        var multi = false
        val startDrag = Runnable {
            if (dragGhost == null && !multi && !scaleDetector.isInProgress) {
                beginDrag(block, folder, lastX, lastY)
            }
        }
        block.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    multi = false
                    downX = e.rawX
                    downY = e.rawY
                    lastX = downX
                    lastY = downY
                    // 双指已经进入缩放时，不要再给这个块加“按下缩小”反馈（会看起来像位置闪）
                    if (!scaleDetector.isInProgress) {
                        v.animate().scaleX(0.96f).scaleY(0.96f).setDuration(80).start()
                        handler.postDelayed(startDrag, 380)
                    }
                    false
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    multi = true
                    handler.removeCallbacks(startDrag)
                    // 长按拖拽已经起来时，双指落下要立刻把原块放回去并清掉幽灵，
                    // 不能让幽灵留在原位置、被后续缩放晾在那里。
                    if (dragGhost != null) endDrag(lastX, lastY, true)
                    // 立刻归零，别用 120ms 动画在缩放开头继续改变块的大小
                    v.animate().cancel()
                    v.scaleX = 1f
                    v.scaleY = 1f
                    false
                }
                MotionEvent.ACTION_MOVE -> {
                    lastX = e.rawX
                    lastY = e.rawY
                    if (multi || e.pointerCount > 1) {
                        multi = true
                        handler.removeCallbacks(startDrag)
                        false
                    } else if (dragGhost != null) {
                        moveDrag(e.rawX, e.rawY)
                        true
                    } else {
                        if (abs(e.rawX - downX) > slop || abs(e.rawY - downY) > slop) {
                            handler.removeCallbacks(startDrag)
                        }
                        false
                    }
                }
                MotionEvent.ACTION_UP -> {
                    handler.removeCallbacks(startDrag)
                    if (multi) {
                        multi = false
                        // 缩放结束：如果长按幽灵还在（极端时序），先无条件取消并复原
                        if (dragGhost != null) endDrag(e.rawX, e.rawY, true)
                        v.animate().cancel()
                        v.scaleX = 1f
                        v.scaleY = 1f
                        false
                    } else if (dragGhost != null) {
                        val moved = abs(e.rawX - downX) > slop || abs(e.rawY - downY) > slop
                        // 原地松手只是取消拖拽（不弹菜单）；拖动过才落位
                        endDrag(e.rawX, e.rawY, !moved)
                        true
                    } else {
                        v.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
                        false
                    }
                }
                MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(startDrag)
                    multi = false
                    if (dragGhost != null) {
                        endDrag(lastX, lastY, true)
                    } else {
                        v.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
                    }
                    false
                }
                else -> false
            }
        }
    }

    private fun buildGhost(name: String): LinearLayout {
        val g = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_block)
            setPadding(dp(12f), 0, dp(12f), 0)
        }
        g.background?.let {
            it.mutate()
            it.alpha = (Settings.cardOpacity(curPageTarget()) * 255 / 100).coerceIn(26, 255)
        }
        val nameView = TextView(this).apply {
            text = name
            setTextColor(Themes.color(this@MainActivity, R.attr.cInk))
            textSize = 15f
            maxLines = 1
            typeface = android.graphics.Typeface.create("serif", android.graphics.Typeface.NORMAL)
        }
        g.addView(nameView, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        return g
    }

    private fun beginDrag(view: View, folder: FolderEntity, rawX: Float, rawY: Float) {
        val host = findViewById<ViewGroup>(android.R.id.content) ?: return
        host.getLocationOnScreen(hostLoc)
        val desk = findViewById<FrameLayout>(R.id.rowsBox)
        val parent = desk.parent as? View ?: return
        val pl = IntArray(2)
        parent.getLocationOnScreen(pl)
        // 正向公式算块的屏幕位置（画布坐标 → 屏幕）：不再向系统「问位」，避免测量口径不一致
        val deskScreenX = pl[0] + desk.left + canvasTx
        val deskScreenY = pl[1] + desk.top + canvasTy
        val viewScreenX = deskScreenX + canvasScale * view.x
        val viewScreenY = deskScreenY + canvasScale * view.y
        grabDX = rawX - viewScreenX
        grabDY = rawY - viewScreenY
        dragOriginal = view
        dragFolder = folder

        val ghost = buildGhost(folder.name)
        ghost.tag = "drag_ghost"
        val lp = FrameLayout.LayoutParams(view.width, view.height)
        host.addView(ghost, lp)
        ghost.x = viewScreenX - hostLoc[0]
        ghost.y = viewScreenY - hostLoc[1]
        ghost.pivotX = 0f
        ghost.pivotY = 0f
        // 幽灵层在 host（未缩放）里：大小必须乘上画布缩放，否则 0.1×/2× 时拖起来的卡片会和原卡片不一样大
        ghost.scaleX = 1.06f * canvasScale
        ghost.scaleY = 1.06f * canvasScale
        ghost.translationZ = dp(12f).toFloat()
        dragGhost = ghost

        view.visibility = View.INVISIBLE
        showTempHoleIfHidden()
        val chipV = findViewById<View>(R.id.trashChip)
        chipV.visibility = View.VISIBLE
        chipV.alpha = 0f
        chipV.scaleX = 0.86f
        chipV.scaleY = 0.86f
        chipV.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(200)
            .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
        chipV.post { alignTrashChipToHole() }
        findViewById<View>(R.id.btnSearchBar).visibility = View.INVISIBLE
        findViewById<View>(R.id.pageBar).visibility = View.INVISIBLE
        trashHot = false
        applyTrashColors()
        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    }

    private fun loc2(v: View, hostLoc: IntArray, idx: Int): Int {
        val l = IntArray(2)
        v.getLocationOnScreen(l)
        return l[idx] - hostLoc[idx]
    }

    private fun moveDrag(rawX: Float, rawY: Float) {
        val g = dragGhost ?: return
        g.x = rawX - hostLoc[0] - grabDX
        g.y = rawY - hostLoc[1] - grabDY
        updateTrashHot(rawX, rawY)
    }

    // ===== 首页那颗「固定黑洞」（垃圾桶的替身）=====
    private lateinit var holeView: HoleView
    /** 设置里隐藏了黑洞时：长按拖拽期间临时显示在底部中间的洞 */
    private var tempHole = false

    /**
     * 按设置应用主页黑洞的显示 / 完全隐藏。
     * 返回 true = 当前已隐藏（不绘制、不接触摸、不响应拖放删除）。
     */
    private fun applyHoleHiddenState(): Boolean {
        if (!this::holeView.isInitialized) return Settings.bhHidden() && !tempHole
        val hidden = Settings.bhHidden()
        if (hidden && !tempHole) {
            if (holeView.visibility != View.GONE) {
                holeView.cancelTransient()
                holeView.visibility = View.GONE
            }
            holeView.hot = false
            holeView.active = false
            return true
        }
        if (holeView.visibility != View.VISIBLE) holeView.visibility = View.VISIBLE
        return false
    }

    /** 隐藏状态下开始长按拖拽：把洞临时放到屏幕下中部，拖完/取消后再收起 */
    private fun showTempHoleIfHidden() {
        if (!Settings.bhHidden() || !this::holeView.isInitialized) return
        tempHole = true
        holeView.visibility = View.VISIBLE
        holeView.hot = false
        holeView.active = false
        placeHole(forceBottomCenter = true)
    }

    private fun hideTempHole() {
        if (!tempHole) return
        tempHole = false
        if (Settings.bhHidden() && this::holeView.isInitialized) {
            holeView.hot = false
            holeView.active = false
            if (holeView.visibility != View.GONE) {
                holeView.cancelTransient()
                holeView.visibility = View.GONE
            }
        }
    }

    /**
     * 把黑洞放到"原来垃圾桶"的位置：**底部居中、离底 72dp**。
     * （= 16dp 外边距 + 112dp 圆盘的一半。垃圾桶不显示时它的坐标是失效的，所以直接算。）
     * 颜色直接取黑洞的 5 个语义槽 —— 和编辑器里那颗是同一套。
     */
    private fun placeHole(forceBottomCenter: Boolean = false) {
        if (applyHoleHiddenState()) return
        val root = findViewById<View>(android.R.id.content)
        val w = if (root.width > 0) root.width else resources.displayMetrics.widthPixels
        val h = if (root.height > 0) root.height else resources.displayMetrics.heightPixels
        val hole = holeView.hole
        val style = Settings.bhStyle()
        if (hole.style != style) {
            hole.style = style
            hole.setSkin(loadHoleSkin(this, style), 3.4f)
        }
        hole.ringSpin = style == "cosmic"
        hole.cVoid = Settings.bhColor(Palette.Slot.VOID)
        hole.cRing = Settings.bhColor(Palette.Slot.RING)
        hole.cIn = Settings.bhColor(Palette.Slot.DISK_IN)
        hole.cOut = Settings.bhColor(Palette.Slot.DISK_OUT)
        hole.cGlow = Settings.bhColor(Palette.Slot.GLOW)
        holeView.lensMode = Settings.bhLensMode()
        holeView.lensScale = Settings.bhLensScale()
        holeView.lensStrength = Settings.bhLensStrength()
        // ★ 黑洞核半径 = 画面高 × size%；默认 4.0 = 旧版完全一样。
        //   size 可在「自定义外观 → 黑洞大小」里调；radiusMax 保持原来的 1.5625 倍关系。
        val sizePct = Settings.bhSizePct()
        hole.setRadius((h * sizePct / 100f).coerceAtLeast(dp(9f).toFloat()))
        hole.radiusMax = (h * sizePct * 1.5625f / 100f).coerceAtLeast(dp(14f).toFloat())
        hole.diskOuter = 2.4f
        // ★ 默认位置：**画布区域**的底部居中，离画布底 20dp。
        //   原来按整屏算（h - 64dp）→ 正好落在分页条 / 搜索条 / 加号上，和底部 UI 糊成一团（用户实测）。
        //   按画布底算才能落在"能扔东西的地方"。
        val box = findViewById<View>(R.id.rowsBox)
        val need = hole.radius * hole.flare * hole.diskOuter
        val defY = (box.top + canvasH(box)).toFloat() - need - dp(20f)
        val fx = Settings.bhPosX()
        val fy = Settings.bhPosY()
        val centerBottom = forceBottomCenter || tempHole
        val tempX = w / 2f + dp(Settings.bhHiddenOffsetXDp().toFloat())
        val tempY = defY + dp(Settings.bhHiddenOffsetYDp().toFloat())
        hole.moveTo(
            if (centerBottom) tempX else if (fx >= 0f) w * fx else w / 2f,
            if (centerBottom) tempY else if (fy >= 0f) h * fy else defY
        )
        // ★ 保证整颗（含吸积盘）都在视野里 —— 否则贴边会被切掉（用户实测"黑洞不是完整的"）
        hole.clampInto(w, h, dp(4f).toFloat())
        holeView.invalidate()
        holeView.refreshLens()
    }

    /**
     * 这个屏幕点是否落在「拖洞」的抓取范围里。
     * 这个范围必须和 HoleView.onTouchEvent 的实际 grab 半径完全一致：
     * 以前这里用了投放热区（52dp），比抓取半径大一圈，形成一圈“既拖不到洞、也不能拖空白”的死区。
     */
    private fun holeGrabAt(px: Float, py: Float): Boolean {
        if (!this::holeView.isInitialized) return false
        if (holeView.visibility != View.VISIBLE) return false
        val loc = IntArray(2)
        holeView.getLocationOnScreen(loc)
        val cx = loc[0] + holeView.hole.visualCx()
        val cy = loc[1] + holeView.hole.visualCy()
        val grab = maxOf(dp(20f).toFloat(), holeView.hole.radius * 1.35f)
        val dx = px - cx
        val dy = py - cy
        return dx * dx + dy * dy < grab * grab
    }

    /**
     * 这个屏幕点是否落在黑洞的「热区」里。
     * 判定必须和屏幕上画的那颗洞同源（含漂移后的视觉中心）。
     */
    private fun holeHotAt(px: Float, py: Float): Boolean {
        if (!this::holeView.isInitialized) return false
        if (holeView.visibility != View.VISIBLE) return false
        val loc = IntArray(2)
        holeView.getLocationOnScreen(loc)
        val cx = loc[0] + holeView.hole.visualCx()
        val cy = loc[1] + holeView.hole.visualCy()
        // 只认「核/事件视界附近」，不再按 3.6× 的蓝色外盘算；
        // 52dp 是手指/块的可操作下限，避免太小点不中。
        val r = maxOf(
            dp(52f).toFloat(),
            holeView.hole.radius * holeView.hole.flare * 1.35f
        )
        val dx = px - cx
        val dy = py - cy
        return dx * dx + dy * dy < r * r
    }

    /** 被拖块的视觉中心（屏幕坐标）——幽灵在 content 层，宽高要乘它自己的 scale。 */
    private fun dragGhostCenterScreen(g: View): Pair<Float, Float> {
        val cx = hostLoc[0] + g.x + g.width * g.scaleX / 2f
        val cy = hostLoc[1] + g.y + g.height * g.scaleY / 2f
        return Pair(cx, cy)
    }

    /** 靠近黑洞 → 「热」：放大 + 轻震动。
     *
     *  ⚠️ 判定范围必须跟着**屏幕上那颗洞**走，不能再用旧的 trashDisc 坐标。
     *  用户实测：把洞拖到别处后，拖文件到屏幕底部仍会触发删除，而洞在远处 ——
     *  动画飞向洞、判定却留在底部，两件事对不上。
     */
    private fun updateTrashHot(rawX: Float, rawY: Float) {
        // 用**被拖文件夹/笔记的视觉中心**判定，不是手指，也不是未经缩放的布局宽高：
        // 幽灵的 scaleX/scaleY = 1.06 × canvasScale，画布缩到 0.3× 时若仍按 width/2 算，
        // 中心会偏出近 200px，正好把「放到洞口」判成没放中 —— 这就是拖到黑洞没反应的根因。
        val g = dragGhost
        val hot = if (holeView.visibility != View.VISIBLE) false else if (g != null) {
            val c = dragGhostCenterScreen(g)
            holeHotAt(c.first, c.second)
        } else {
            holeHotAt(rawX, rawY)
        }
        if (hot != trashHot) {
            trashHot = hot
            applyTrashScale()
            applyTrashColors()
            if (hot) findViewById<View>(R.id.trashChip).performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        }
    }

    /** 把隐藏的垃圾桶锚点搬到黑洞中心（视觉上早已不画垃圾桶，但判定/缩放仍以它为中心） */
    private fun alignTrashChipToHole() {
        if (!this::holeView.isInitialized || holeView.visibility != View.VISIBLE) return
        val chip = findViewById<View>(R.id.trashChip)
        if (chip.width <= 0) return
        val loc = IntArray(2)
        chip.getLocationOnScreen(loc)
        val holeLoc = IntArray(2)
        holeView.getLocationOnScreen(holeLoc)
        val cx = holeLoc[0] + holeView.hole.visualCx()
        val cy = holeLoc[1] + holeView.hole.visualCy()
        chip.translationX = cx - (loc[0] + chip.width / 2f)
        chip.translationY = cy - (loc[1] + chip.height / 2f)
    }

    private fun resetTrashChip() {
        findViewById<View>(R.id.trashChip).translationX = 0f
        findViewById<View>(R.id.trashChip).translationY = 0f
    }

    private fun applyTrashScale() {
        val chip = findViewById<View>(R.id.trashChip)
        val s = if (trashHot) 1.12f else 1f
        chip.animate().scaleX(s).scaleY(s).setDuration(150)
            .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
    }

    /**
     * 垃圾桶已经变成黑洞：**不再画圆盘和红叉**，改成**让黑洞"鼓一下"**。
     * （原来那套"变红 + 换背景图"作废 —— 现在"热"的表现是黑洞变大、光晕更亮。）
     */
    private fun applyTrashColors() {
        holeView.hot = if (!this::holeView.isInitialized || holeView.visibility != View.VISIBLE) false else trashHot
        // ★ 不再把 active 跟 hot 绑在一起。
        //   active 会让 HoleFx 开启 drift（洞心每秒左右漂），松手时 settle 还会把
        //   漂移量写进洞的 cx/cy —— 于是拖笔记靠近洞口时，看起来就像笔记把洞“挤”走了。
        //   拖块靠近只应该让洞醒来/鼓一下（hot），洞的位置只能由用户直接拖洞来改。
    }

    private fun endDrag(rawX: Float, rawY: Float, cancel: Boolean) {
        val folder = dragFolder
        val note = dragNote
        val orig = dragOriginal
        var droppedOnTrash = false
        val chip = findViewById<View>(R.id.trashChip)
        // ★ 松手时再按「幽灵当前中心」实算一次，不只看上一帧缓存的 trashHot：
        //   快速拖到洞口立刻抬手时，最后一帧 MOVE 可能没来得及更新；也可能中心算偏。
        //   （这个兜底只在真落在热区时生效，不会扩大误删范围。）
        val ghost = dragGhost
        val dropScreen = if (ghost != null) dragGhostCenterScreen(ghost) else Pair(rawX, rawY)
        val overHole = if (ghost != null) {
            holeHotAt(dropScreen.first, dropScreen.second)
        } else {
            trashHot
        }
        if (!cancel && chip.visibility == View.VISIBLE && overHole) {
            droppedOnTrash = true
            Diagnostics.event("dropOnHole note=" + (note?.id ?: -1) + " folder=" + (folder?.name ?: "-"))
        }
        dragGhost?.let {
            try {
                (it.parent as? ViewGroup)?.removeView(it)
            } catch (t: Throwable) {
            }
        }
        dragGhost = null
        dragGhostLiveOwner?.let { owner ->
            try { VideoPlayback.release(owner, null) } catch (_: Throwable) {}
        }
        dragGhostLiveOwner = null
        directTarget = null
        chip.visibility = View.GONE
        resetTrashChip()
        findViewById<View>(R.id.btnSearchBar).visibility = View.VISIBLE
        restorePageBarVisibility()
        trashHot = false
        applyTrashColors()
        if (!droppedOnTrash) holeView.active = false
        dragOriginal = null
        dragFolder = null
        dragNote = null

        if (orig == null || (folder == null && note == null)) {
            hideTempHole()
            return
        }
        orig.animate().scaleX(1f).scaleY(1f).setDuration(140).start()

        if (cancel) {
            orig.visibility = View.VISIBLE
            hideTempHole()
            canvasView.post { refreshCardVideos() }
            return
        }
        if (droppedOnTrash) {
            // ★ 交给黑洞：块自己转着被吸进去（视界会把它"吃掉"），
            //   吞完再弹确认框 —— 点了取消就把块放回去
            val target = orig
            val hl = IntArray(2)
            holeView.getLocationOnScreen(hl)
            holeView.suck(
                target,
                dropScreen.first - hl[0],
                dropScreen.second - hl[1]
            ) {
                hideTempHole()
                if (note != null) {
                    confirmDeleteNote(note, target)
                } else if (folder != null) {
                    confirmDeleteFolder(folder.name, target)
                } else {
                    target.visibility = View.VISIBLE
                }
            }
            return
        }

        // 松手即定：落点 = 拿起时位置 + 手指位移（÷画布缩放）→ 画布坐标写库
        val box = findViewById<FrameLayout>(R.id.rowsBox)
        val parent = box.parent as? View ?: run {
            orig.visibility = View.VISIBLE
            hideTempHole()
            return
        }
        val pl = IntArray(2)
        parent.getLocationOnScreen(pl)
        val deskScreenX = pl[0] + box.left + canvasTx
        val deskScreenY = pl[1] + box.top + canvasTy
        val deskX = (rawX - grabDX - deskScreenX) / canvasScale
        val deskY = (rawY - grabDY - deskScreenY) / canvasScale
        val w = orig.width
        val h = orig.height
        // 笔记和文件夹都收在纸面内。paperSpan=2 远大于一屏，正常拖动不会撞到上限；
        // 但能防止“拖到纸外很远、再也找不回来”。（v1.0.9 的“不要同一条边线”仍然成立）
        val nx = deskX.coerceIn(-box.width * paperSpan, (box.width * paperSpan - w).coerceAtLeast(0f))
        val ny = deskY.coerceIn(-canvasH(box) * paperSpan, (canvasH(box) * paperSpan - h).coerceAtLeast(0f))
        orig.bringToFront()
        orig.x = nx
        orig.y = ny
        orig.visibility = View.VISIBLE
        if (note != null) {
            if (folderScope != null) Repo.setFolderNoteXY(note.id, nx, ny)
            else Repo.setNoteXY(note.id, nx, ny)
        } else if (folder != null) {
            Repo.setFolderXY(folder.name, nx, ny)
        }
        hideTempHole()
        canvasView.post { refreshCardVideos() }
    }

    // ===== 首页 chrome PageSpec 切片：底部 search/fab + 页面标签栏（NativeSlot 保留原 View）=====
    private fun renderHomeSlice(sliceId: String, fallback: UiNode, slots: Map<String, View>): View {
        val full = UiControlRuntime.loadPageSpec(this, HomePageSpec.PAGE_ID, HomePageSpec.default())
        val node = HomePageSpec.slice(full, sliceId, fallback)
        val sliceSpec = UiPageSpec(pageId = full.pageId, title = full.title, root = node)
        val renderer = UiPageSpecRenderer(
            this, uiActions,
            theme = shinianUiThemeTokens(),
            slotProvider = { id, _ -> slots[id] },
            controlTag = { v, id -> UiControlTags.tag(v, id) },
            controlDiscovered = { id, label ->
                try {
                    UiControlRuntime.discoverControl(
                        this, UiControlRuntime.HOME_PAGE,
                        com.sideroca.shinian.core.ui.UiControlDescriptor(
                            controlId = id, displayName = label, page = UiControlRuntime.HOME_PAGE
                        )
                    )
                } catch (_: Throwable) {}
            }
        )
        return renderer.render(sliceSpec)
    }

    private fun applyHomeChromePageSpec() {
        val bottom = findViewById<LinearLayout>(R.id.bottomBar) ?: return
        val search = findViewById<TextView>(R.id.btnSearchBar) ?: return
        val fab = findViewById<TextView>(R.id.fabAdd) ?: return
        val searchLp = search.layoutParams
        val fabLp = fab.layoutParams
        val minPx = dp(45f)
        search.minimumHeight = minPx
        fab.minimumWidth = minPx
        fab.minimumHeight = minPx
        // 先把原 View 从 bottomBar 摘下（addView 不允许已有 parent），渲染失败则原样放回
        bottom.removeAllViews()
        try {
            val rendered = renderHomeSlice(
                HomePageSpec.SLICE_BOTTOM, HomePageSpec.bottomChromeNode(),
                mapOf(HomePageSpec.SLOT_SEARCH to search, HomePageSpec.SLOT_FAB to fab)
            )
            bottom.addView(rendered, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ))
        } catch (t: Throwable) {
            Logs.e("MainActivity", t, "首页底部栏 PageSpec 渲染失败，回退原布局")
            listOf(search, fab).forEach { v -> (v.parent as? ViewGroup)?.removeView(v) }
            bottom.removeAllViews()
            try { bottom.addView(search, searchLp) } catch (_: Throwable) {}
            try { bottom.addView(fab, fabLp) } catch (_: Throwable) {}
        }
    }

    private fun applyHomePageBarPageSpec() {
        val pageBar = findViewById<android.widget.HorizontalScrollView>(R.id.pageBar) ?: return
        val pageRow = findViewById<LinearLayout>(R.id.pageRow) ?: return
        val rowLp = pageRow.layoutParams
        pageBar.removeAllViews()
        try {
            val rendered = renderHomeSlice(
                HomePageSpec.SLICE_PAGEBAR, HomePageSpec.pageBarNode(),
                mapOf(HomePageSpec.SLOT_PAGEBAR_ROW to pageRow)
            )
            pageBar.addView(rendered, rowLp ?: FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            ))
        } catch (t: Throwable) {
            Logs.e("MainActivity", t, "首页页面标签栏 PageSpec 渲染失败，回退原布局")
            (pageRow.parent as? ViewGroup)?.removeView(pageRow)
            pageBar.removeAllViews()
            try {
                pageBar.addView(pageRow, rowLp ?: FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT
                ))
            } catch (_: Throwable) {}
        }
    }

    private fun applyHomeTopBarPageSpec() {
        val mainContent = findViewById<LinearLayout>(R.id.mainContent) ?: return
        var topIndex = -1
        var topRow: View? = null
        for (i in 0 until mainContent.childCount) {
            val c = mainContent.getChildAt(i)
            if (c.findViewById<View>(R.id.tvTitle) != null) {
                topIndex = i
                topRow = c
                break
            }
        }
        val row = topRow ?: return
        if (topIndex < 0) return
        val rowLp = row.layoutParams
        mainContent.removeViewAt(topIndex)
        try {
            val rendered = renderHomeSlice(
                HomePageSpec.SLICE_TOPBAR, HomePageSpec.topBarNode(),
                mapOf(HomePageSpec.SLOT_TOPBAR_VIEW to row)
            )
            // 安全切片约束：顶栏必须仍保留原 tvTitle 等 View（覆盖删掉 NativeSlot 时回退原布局）
            if (rendered.findViewById<View>(R.id.tvTitle) == null) {
                throw IllegalStateException("topbar slice missing native topbar slot")
            }
            mainContent.addView(rendered, topIndex.coerceIn(0, mainContent.childCount), rowLp ?: LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ))
        } catch (t: Throwable) {
            Logs.e("MainActivity", t, "首页顶栏 PageSpec 渲染失败，回退原布局")
            (row.parent as? ViewGroup)?.removeView(row)
            try {
                mainContent.addView(row, topIndex.coerceIn(0, mainContent.childCount), rowLp)
            } catch (_: Throwable) {}
        }
    }

    private fun applyHomeSearchLayerPageSpec() {
        val searchLayer = findViewById<View>(R.id.searchLayer) ?: return
        val parent = searchLayer.parent as? ViewGroup ?: return
        val index = parent.indexOfChild(searchLayer)
        val lp = searchLayer.layoutParams
        parent.removeViewAt(index)
        try {
            val rendered = renderHomeSlice(
                HomePageSpec.SLICE_SEARCH, HomePageSpec.searchNode(),
                mapOf(HomePageSpec.SLOT_SEARCH_LAYER to searchLayer)
            )
            // 安全切片约束：搜索层必须仍保留原 searchLayer（覆盖删掉 NativeSlot 时回退原布局）
            if (rendered !== searchLayer && rendered.findViewById<View>(R.id.searchLayer) == null) {
                throw IllegalStateException("search slice missing native searchLayer slot")
            }
            parent.addView(rendered, index.coerceIn(0, parent.childCount), lp ?: FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            ))
        } catch (t: Throwable) {
            Logs.e("MainActivity", t, "首页搜索层 PageSpec 渲染失败，回退原布局")
            (searchLayer.parent as? ViewGroup)?.removeView(searchLayer)
            try {
                parent.addView(searchLayer, index.coerceIn(0, parent.childCount), lp)
            } catch (_: Throwable) {}
        }
    }

    private fun applyHomeCanvasPageSpec() {
        val canvas = findViewById<FrameLayout>(R.id.rowsBox) ?: return
        val parent = canvas.parent as? ViewGroup ?: return
        val index = parent.indexOfChild(canvas)
        val lp = canvas.layoutParams
        parent.removeViewAt(index)
        try {
            val rendered = renderHomeSlice(
                HomePageSpec.SLICE_CANVAS, HomePageSpec.canvasNode(),
                mapOf(HomePageSpec.SLOT_CANVAS_VIEW to canvas)
            )
            // 安全切片约束：必须仍是原 CanvasView 且直接挂在原 parent 下（保持 mainContent 坐标/weight/监听依赖）
            if (rendered !== canvas) {
                throw IllegalStateException("canvas slice must keep native rowsBox as direct child")
            }
            parent.addView(rendered, index.coerceIn(0, parent.childCount), lp ?: LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            ).apply { topMargin = dp(6f) })
        } catch (t: Throwable) {
            Logs.e("MainActivity", t, "首页画布 PageSpec 渲染失败，回退原布局")
            (canvas.parent as? ViewGroup)?.removeView(canvas)
            try {
                parent.addView(canvas, index.coerceIn(0, parent.childCount), lp)
            } catch (_: Throwable) {}
        }
    }

    // ===== 首页内搜索（不切页）=====
    private fun setupHomeUiActions() {
        uiActions.register("home.search") { enterSearch(); true }
        uiActions.register("home.appearance") {
            val now = android.os.SystemClock.uptimeMillis()
            if (now - lastAppearTap >= 600L) {
                lastAppearTap = now
                startActivity(Intent(this, LookActivity::class.java).putExtra("pageId", curPage))
            }
            true
        }
        uiActions.register("home.tidy") { tidyUp(TidyMode.CLASSIC); true }
        uiActions.register("home.newFolder") { askNewFolder(); true }
    }

    private fun enterSearch() {
        searchMode = true
        searchImeWasOpen = false
        findViewById<View>(R.id.searchLayer).visibility = View.VISIBLE
        findViewById<View>(R.id.bottomBar).visibility = View.GONE
        findViewById<View>(R.id.pageBar).visibility = View.GONE
        val et = findViewById<EditText>(R.id.etSearchBox)
        (et as? SearchEditText)?.onBackPressed = {
            if (searchMode) { exitSearch(); true } else false
        }
        et.setText("")
        findViewById<LinearLayout>(R.id.searchResults).removeAllViews()
        et.requestFocus()
        et.post {
            val imm = getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
            imm.showSoftInput(et, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
        }
    }

    private fun exitSearch() {
        searchMode = false
        searchImeWasOpen = false
        val et = findViewById<EditText>(R.id.etSearchBox)
        val imm = getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
        imm.hideSoftInputFromWindow(et.windowToken, 0)
        et.clearFocus()
        findViewById<View>(R.id.searchLayer).visibility = View.GONE
        findViewById<View>(R.id.bottomBar).visibility = View.VISIBLE
        restorePageBarVisibility()
        sPending?.let { sHandler.removeCallbacks(it) }
    }

    private fun renderSearchHint(t: String) {
        val box = findViewById<LinearLayout>(R.id.searchResults)
        box.removeAllViews()
        val tv = TextView(this).apply {
            text = t
            setTextColor(Themes.color(this@MainActivity, R.attr.cSub))
            textSize = 12.5f
            gravity = Gravity.CENTER
            setPadding(dp(16f), dp(9f), dp(16f), dp(9f))
            background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_search_pill)
        }
        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        lp.gravity = Gravity.CENTER_HORIZONTAL
        lp.topMargin = dp(120f)
        box.addView(tv, lp)
    }

    private fun runSearchNow(q: String) {
        if (!searchMode) return
        val box = findViewById<LinearLayout>(R.id.searchResults)
        if (q.isEmpty()) {
            box.removeAllViews()
            return
        }
        // 搜索范围：所有未删除笔记（含文件夹内）+ 文件夹名；
        // 文件夹名命中时，把它里面的笔记也一起列出来。
        val folderHits = Repo.folders().filter { it.name.contains(q, ignoreCase = true) }
        val direct = Repo.search(q)
        val inMatchedFolders = folderHits.flatMap { hit ->
            Repo.subtreeFolderNames(hit.name).flatMap { Repo.inFolder(it) }
        }
        val results = (direct + inMatchedFolders).distinctBy { it.id }
            .sortedByDescending { it.updatedAt }

        box.removeAllViews()
        if (results.isEmpty() && folderHits.isEmpty()) {
            renderSearchHint("没找到「" + q + "」相关的笔记或文件夹")
            return
        }
        val head = TextView(this).apply {
            text = if (folderHits.isEmpty()) "找到 " + results.size + " 条笔记"
            else "找到 " + results.size + " 条笔记 · " + folderHits.size + " 个文件夹"
            setTextColor(Themes.color(this@MainActivity, R.attr.cSub))
            textSize = 11f
            setPadding(0, dp(6f), 0, dp(8f))
        }
        box.addView(head)

        // 文件夹命中优先显示，点进去看整个文件夹
        for (f in folderHits) {
            val count = Repo.subtreeNoteCount(f.name)
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_card)
                setPadding(dp(14f), dp(11f), dp(14f), dp(11f))
                isClickable = true
                setOnClickListener {
                    openFolder(f.name)
                }
            }
            val title = TextView(this).apply {
                text = "文件夹 · " + f.name
                setTextColor(Themes.color(this@MainActivity, R.attr.cInk))
                textSize = 14f
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setTypeface(android.graphics.Typeface.create("serif", android.graphics.Typeface.NORMAL))
            }
            val meta = TextView(this).apply {
                text = count.toString() + " 条笔记"
                setTextColor(Themes.color(this@MainActivity, R.attr.cSub))
                textSize = 10.5f
                letterSpacing = 0.06f
                setPadding(0, dp(4f), 0, 0)
            }
            card.addView(title)
            card.addView(meta)
            val lpc = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            lpc.bottomMargin = dp(8f)
            box.addView(card, lpc)
            Touch.pressLift(card, 0.975f, 1.2f)
        }

        for (n in results) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_card)
                setPadding(dp(14f), dp(11f), dp(14f), dp(11f))
                isClickable = true
                setOnClickListener {
                    startActivity(Intent(this@MainActivity, com.sideroca.shinian.editor.FinalEditActivity::class.java).putExtra("id", n.id))
                }
            }
            val title = TextView(this).apply {
                text = if (n.title.isEmpty()) " " else n.title
                setTextColor(Themes.color(this@MainActivity, R.attr.cInk))
                textSize = 14f
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setTypeface(android.graphics.Typeface.create("serif", android.graphics.Typeface.NORMAL))
            }
            val snip = TextView(this).apply {
                setText(buildSearchSnippet(n, q), TextView.BufferType.SPANNABLE)
                setTextColor(Themes.color(this@MainActivity, R.attr.cSub))
                textSize = 11.5f
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
                setLineSpacing(dp(1.5f).toFloat(), 1f)
            }
            val meta = TextView(this).apply {
                text = n.folder
                setTextColor(Themes.color(this@MainActivity, R.attr.cSub))
                textSize = 9f
                letterSpacing = 0.08f
            }
            card.addView(title)
            val lp1 = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp1.topMargin = dp(3f)
            card.addView(snip, lp1)
            val lp2 = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp2.topMargin = dp(6f)
            card.addView(meta, lp2)
            val lpc = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lpc.bottomMargin = dp(8f)
            box.addView(card, lpc)
            Touch.pressLift(card, 0.975f, 1.2f)
        }
    }

    private fun buildSearchSnippet(n: Note, q: String): CharSequence {
        val plain = RichText.plain(n.content)
        val idx = plain.indexOf(q, ignoreCase = true)
        if (idx < 0) {
            return if (plain.length > 64) plain.substring(0, 64) + "…" else plain
        }
        val start = (idx - 14).coerceAtLeast(0)
        val end = (idx + q.length + 40).coerceAtMost(plain.length)
        val seg = plain.substring(start, end)
        val sp = android.text.SpannableString(seg)
        val rel = idx - start
        val accent = Themes.color(this@MainActivity, R.attr.cAccent)
        sp.setSpan(
            android.text.style.BackgroundColorSpan((accent and 0x00FFFFFF) or 0x33000000),
            rel, rel + q.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        sp.setSpan(
            android.text.style.ForegroundColorSpan(accent),
            rel, rel + q.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        val prefix = if (start > 0) "…" else ""
        val suffix = if (end < plain.length) "…" else ""
        return android.text.TextUtils.concat(prefix, sp, suffix)
    }

    // ===== 其它 =====
    private fun openLab() {
        startActivity(Intent(this, ExperimentActivity::class.java))
    }

    private fun askNewFolder() {
        // 0 = 新建文件夹 / 子文件夹；1 = 新建笔记；2 = 新建页面。首选始终是「新建笔记」。
        var mode = 1
        val input = EditText(this).apply {
            isSingleLine = true
            setTextColor(Themes.color(this@MainActivity, R.attr.cInk))
            setHintTextColor(Themes.color(this@MainActivity, R.attr.cSub))
        }
        val wrap = LinearLayout(this)
        wrap.setPadding(dp(20f), dp(10f), dp(20f), 0)
        wrap.addView(
            input,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )

        // 标题行：标题 + 很精致的小灰三角（点击可切换：文件夹 / 笔记）
        val titleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleTv = TextView(this).apply {
            textSize = 18f
            setTextColor(Themes.color(this@MainActivity, R.attr.cInk))
            setTypeface(android.graphics.Typeface.create("serif", android.graphics.Typeface.BOLD))
        }
        val caret = android.widget.ImageView(this).apply {
            setImageResource(R.drawable.ic_caret_down)
            setPadding(dp(5f), dp(6f), dp(5f), dp(6f))
        }
        titleRow.addView(titleTv)
        val clp = LinearLayout.LayoutParams(dp(20f), dp(20f))
        clp.marginStart = dp(3f)
        clp.topMargin = dp(3f)
        titleRow.addView(caret, clp)

        fun applyMode() {
            if (mode == 0) {
                titleTv.text = if (folderScope != null) "新建子文件夹" else "新建文件夹"
                input.hint = "文件夹名（可留空）"
                input.filters = arrayOf<android.text.InputFilter>(android.text.InputFilter.LengthFilter(16))
            } else if (mode == 2) {
                titleTv.text = "新建页面"
                input.hint = "页面名（可留空，最多 8 个字）"
                input.filters = arrayOf<android.text.InputFilter>(android.text.InputFilter.LengthFilter(8))
            } else {
                titleTv.text = "新建笔记"
                input.hint = "笔记标题（可留空）"
                input.filters = arrayOf<android.text.InputFilter>(android.text.InputFilter.LengthFilter(40))
            }
        }
        applyMode()

        var dlg: android.app.Dialog? = null
        val showMenu = {
            val pm = androidx.appcompat.widget.PopupMenu(this, titleRow)
            pm.menu.add(0, 2, 0, "新建笔记")
            pm.menu.add(0, 3, 1, "新建页面")
            pm.menu.add(0, 1, 2, if (folderScope != null) "新建子文件夹" else "新建文件夹")
            pm.setOnMenuItemClickListener { item ->
                mode = when (item.itemId) {
                    2 -> 1
                    3 -> 2
                    else -> 0
                }
                applyMode()
                true
            }
            pm.show()
        }
        caret.setOnClickListener { showMenu() }
        titleRow.setOnClickListener { showMenu() }
        dlg = PageSpecDialogs.shellDialog(
            this, "dialog.home.new_item",
            slots = listOf("title" to titleRow, "input" to wrap),
            actions = listOf(
                PageSpecDialogs.ShellAction("取消", "dialog.home.new_item.cancel"),
                PageSpecDialogs.ShellAction("创建", "dialog.home.new_item.confirm", style = "primary", dismissOnClick = false) {
                    if (mode == 2) {
                        val id = Repo.addPage(input.text.toString())
                        if (id != null && id > 0) {
                            curPage = id
                            Settings.setCurrentPage(id)
                            refreshHomeAmbient()
                            dlg?.dismiss()
                            fillRows()
                            buildPageBar()
                        } else {
                            Toast.makeText(this, "名字不行（重复 / 超过 8 字）", Toast.LENGTH_SHORT).show()
                        }
                    } else if (mode == 0) {
                        val parent = folderScope ?: ROOT_PARENT
                        val pageId = if (parent.isNotEmpty()) {
                            Repo.folders().firstOrNull { it.name == parent }?.pageId ?: curPage
                        } else curPage
                        if (Repo.addFolder(input.text.toString(), pageId, parent)) {
                            dlg?.dismiss()
                            fillRows()
                        } else {
                            Toast.makeText(this, "文件夹名最多 16 字且不能重复", Toast.LENGTH_SHORT).show()
                        }
                    } else {
                        val box = findViewById<FrameLayout>(R.id.rowsBox)
                        val nw = dp(150f).toFloat()
                        val nh = dp(138f).toFloat()
                        val x: Float
                        val y: Float
                        if (box.width > 0 && box.height > 0 && canvasScale > 0f) {
                            x = ((box.width / 2f - canvasTx) / canvasScale - nw / 2f)
                                .coerceIn(0f, (box.width * paperSpan - nw).coerceAtLeast(0f))
                            y = ((canvasH(box) / 2f - canvasTy) / canvasScale - nh / 2f)
                                .coerceIn(0f, (canvasH(box) * paperSpan - nh).coerceAtLeast(0f))
                        } else {
                            x = dp(40f).toFloat()
                            y = dp(60f).toFloat()
                        }
                        val id: Long
                        if (folderScope != null) {
                            id = Repo.createFolderNote(folderScope!!, input.text.toString(), x, y)
                        } else {
                            val folder = Repo.topFolders(curPage).firstOrNull()?.name
                                ?: Repo.folders().firstOrNull()?.name ?: "剧情"
                            id = Repo.createHomeNote(folder, input.text.toString(), x, y, curPage)
                        }
                        dlg?.dismiss()
                        fillRows()
                        startActivity(Intent(this, com.sideroca.shinian.editor.FinalEditActivity::class.java).putExtra("id", id))
                    }
                }
            ),
            paddingDp = 4f
        )
        dlg?.window?.setDimAmount(0.15f)
    }

    private fun confirmDeleteFolder(name: String, restore: View? = null) {
        val names = Repo.subtreeFolderNames(name)
        val ids = names.flatMap { Repo.inFolder(it).map { n -> n.id } }.distinct()
        val subs = (names.size - 1).coerceAtLeast(0)
        val msg = when {
            ids.isNotEmpty() && subs > 0 ->
                "其中的 " + ids.size + " 条笔记会移入回收站，" + subs + " 个子文件夹也会一起删除。"
            ids.isNotEmpty() -> "其中的 " + ids.size + " 条笔记会移入回收站。"
            subs > 0 -> "其中的 " + subs + " 个子文件夹也会一起删除。"
            else -> "这个文件夹是空的。"
        }
        PageSpecDialogs.confirm(
            this, "dialog.home.folder_delete", "删除文件夹「" + name + "」？",
            message = msg,
            confirmLabel = "删除", danger = true,
            onCancel = { restore?.visibility = View.VISIBLE }
        ) {
            Repo.deleteFolder(name)
            Diagnostics.event("deleteFolder name=$name ids=$ids")
            removeFolderView(name)
            ids.forEach { removeNoteView(it) }
            updateInfo()
            lastRenderSig = dataSig()
            Toast.makeText(this, "已删除「" + name + "」", Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * edge-to-edge：壁纸铺到状态栏后面，但**内容**仍要让开状态栏/导航栏。
     * 只加 padding，不动任何布局结构；状态栏透明后看到的就是同一张 bgImage，
     * 不会再出现“状态栏一层、内容一层”的双壁纸。
     */
    private fun applyEdgeInsets() {
        val main = findViewById<View>(R.id.mainContent)
        val mainTop = main.paddingTop
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(main) { v, insets ->
            val top = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.statusBars()).top
            v.setPadding(v.paddingLeft, mainTop + top, v.paddingRight, v.paddingBottom)
            insets
        }

        val search = findViewById<View>(R.id.searchLayer)
        val sTop = search.paddingTop
        val sBottom = search.paddingBottom
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(search) { v, insets ->
            val bars = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.statusBars()).top
            val ime = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.ime()).bottom
            val nav = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.navigationBars()).bottom
            // 键盘收起后 IME 高度为 0 时也要保留导航栏底部留白，否则搜索气泡会掉到屏幕最底端/三键后面。
            v.setPadding(v.paddingLeft, sTop + bars, v.paddingRight, sBottom + maxOf(ime, nav))
            // 全面屏手势返回时系统常常只先收键盘，SearchEditText 的 onKeyPreIme 收不到；
            // 键盘从弹出变成收起且仍在搜索模式，就同步退出搜索，避免搜索层留在首页盖住按钮。
            if (searchMode) {
                if (ime > 0) {
                    searchImeWasOpen = true
                } else if (searchImeWasOpen) {
                    searchImeWasOpen = false
                    v.post { if (searchMode) exitSearch() }
                }
            } else {
                searchImeWasOpen = false
            }
            insets
        }

        val bottom = findViewById<View>(R.id.bottomBar)
        val bBottom = bottom.paddingBottom
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(bottom) { v, insets ->
            val nav = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.navigationBars()).bottom
            v.setPadding(v.paddingLeft, v.paddingTop, v.paddingRight, bBottom + nav)
            insets
        }

        val page = findViewById<View>(R.id.pageBar)
        val pageLp = page.layoutParams as android.view.ViewGroup.MarginLayoutParams
        val pageMargin = pageLp.bottomMargin
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(page) { v, insets ->
            val nav = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.navigationBars()).bottom
            val lp = v.layoutParams as android.view.ViewGroup.MarginLayoutParams
            lp.bottomMargin = pageMargin + nav
            v.layoutParams = lp
            insets
        }

        main.requestApplyInsets()
        search.requestApplyInsets()
        bottom.requestApplyInsets()
        page.requestApplyInsets()
    }

    private fun applyLook() {
        val bg = findViewById<ImageView>(R.id.bgImage)
        val bgBase = findViewById<View>(R.id.bgBase)
        val bgScrim = findViewById<View>(R.id.bgScrim)
        val video = findViewById<android.view.TextureView>(R.id.bgVideo)
        if (curPage > 0) Settings.ensurePageProfile(this, curPage)
        val target = Settings.pageTarget(curPage)
        val w = Settings.wall(target)
        val dyn = DynamicWall.kind(w)
        val dynFile = DynamicWall.pageFile(filesDir, w, target)
        if (dyn.isNotEmpty() && dynFile.exists() && dynFile.length() > 0) {
            // 动态壁纸：底层纸色 + 遮罩照常显示，壁纸层换成 GIF/视频
            lastStaticWallKey = null
            bgBase.background = Settings.presetDrawable(0, target)
            bgScrim.setBackgroundColor(Settings.paperColor(target))
            bgScrim.alpha = Settings.scrim(target) / 100f
            wallExtraX = 0f
            wallPanX = try { Settings.dynPageCropX(target) } catch (_: Throwable) { 0.5f }
            if (dyn == "gif") {
                stopWallVideo(video, hide = true)
                val d = DynamicWall.decodeDrawable(dynFile)
                animatedWall = d as? android.graphics.drawable.AnimatedImageDrawable
                animatedWall?.let {
                    it.repeatCount = android.graphics.drawable.AnimatedImageDrawable.REPEAT_INFINITE
                    it.start()
                }
                bg.scaleType = ImageView.ScaleType.CENTER_CROP
                bg.visibility = View.VISIBLE
                bg.setImageDrawable(d)
                bg.post { applyGifWallMatrixRetry(8) }
            } else {
                DynamicWall.stopAnimated(animatedWall)
                animatedWall = null
                bg.visibility = View.GONE
                bg.setImageDrawable(null)
                bindWallVideo(video, dynFile, target)
            }
        } else {
            DynamicWall.stopAnimated(animatedWall)
            animatedWall = null
            stopWallVideo(video, hide = true)
            Settings.applyLook(this, target, bg, bgBase, bgScrim)
            if (bg.visibility == View.VISIBLE) {
                val key = staticWallImageKey(target)
                val sameImage = key != null && key == lastStaticWallKey
                // 同一张静态图换页、且这一页没有单独调过位置：沿用当前 pan，避免切页时壁纸突然横向跳/缩
                if (!(sameImage && !Settings.wallPanExplicit(target))) {
                    wallPanX = Settings.wallPanPos(target)
                }
                lastStaticWallKey = key
                bg.scaleType = ImageView.ScaleType.MATRIX
                applyWallpaperPanMatrix()
                bg.post { applyWallpaperPanMatrix() }
            } else {
                lastStaticWallKey = null
                wallExtraX = 0f
            }
        }
        // 首页已有全屏 bgImage/视频：状态栏只用纸色，避免同一张壁纸画两遍产生重影
        Settings.applyStatusBarFlat(this, target)
        val deco = w == "none" || w == "0"
        findViewById<View>(R.id.markView).visibility = if (deco) View.VISIBLE else View.GONE
        findViewById<View>(R.id.hairLine).visibility = if (deco) View.VISIBLE else View.GONE
    }

    // ───────────────────────── 首页卡片视频封面（多路 60fps 摘要播放） ─────────────────────────

    private fun syncCardVideoVolumes() {
        // 多路音频：所有 soundOn=true 的卡片都可同时出声（不再互斥）
        val owners = cardVideos.values
            .filter { it.kind == "video" && it.soundOn }
            .map { "card:${it.noteId}" }
        VideoPlayback.setAudibleOwners(owners)
    }

    /** 把卡片的 TextureView Surface 绑到 VideoPlayback 里 "card:<id>" 的会话上 */
    private fun bindCardVideo(h: CardVideoHolder) {
        if (h.kind != "video") return
        val tv = h.texture ?: return
        val st = tv.surfaceTexture ?: return
        if (!h.file.exists() || h.file.length() <= 0) return
        val owner = "card:${h.noteId}"
        val token = VideoPlayback.bind(owner, h.file.absolutePath,
            android.view.Surface(st), object : VideoPlayback.Listener {
                override fun onVideoReady(w: Int, hh: Int) {
                    if (h.texture !== tv) return
                    h.videoW = w
                    h.videoH = hh
                    h.matrixApplied = false
                    applyCardVideoMatrix(h)
                }
                override fun onVideoError(what: Int, extra: Int) {
                    Logs.w("MainActivity", "卡片视频错误 note=${h.noteId} what=$what extra=$extra")
                    h.videoW = 0
                    h.videoH = 0
                    // 会话已废弃并从池里移除：让下次 refreshCardVideos 重新 bind 重建播放器
                    if (h.texture === tv) h.videoToken = -1L
                }
            }, DynamicWall.sourceKey(h.file))
        h.videoToken = token
    }

    private fun applyCardVideoMatrix(h: CardVideoHolder) {
        val tv = h.texture
        val iv = h.image
        val view: View = tv ?: iv ?: return
        val vw = view.width
        val vh = view.height
        if (vw <= 0 || vh <= 0 || h.videoW <= 0 || h.videoH <= 0) return
        if (tv != null) {
            tv.setTransform(DynamicWall.videoMatrix(vw, vh, h.videoW, h.videoH, h.cropZ, h.cropX, h.cropY))
        } else if (iv != null) {
            iv.scaleType = ImageView.ScaleType.MATRIX
            iv.imageMatrix = DynamicWall.imageViewCropMatrix(vw, vh, h.videoW, h.videoH, h.cropZ, h.cropX, h.cropY)
        }
        h.matrixApplied = true
    }

    private fun startCardVideo(h: CardVideoHolder) {
        if (!h.visible) return
        if (h.kind == "video") {
            val owner = "card:${h.noteId}"
            // 交接回卡片/页面重建后，旧 token 可能已经失效（session 的 token=-1 或换了 Surface），必须重新 bind
            if (h.videoToken < 0 || !VideoPlayback.isBound(owner, h.videoToken)) bindCardVideo(h)
            VideoPlayback.setPlaying(owner, true)
        } else {
            if (h.anim == null) {
                val d = DynamicWall.decodeDrawable(h.file)
                h.anim = d as? android.graphics.drawable.AnimatedImageDrawable
                h.anim?.repeatCount = android.graphics.drawable.AnimatedImageDrawable.REPEAT_INFINITE
                h.image?.setImageDrawable(d)
            }
            val dr = h.image?.drawable
            if (dr != null && dr.intrinsicWidth > 0 && dr.intrinsicHeight > 0) {
                h.videoW = dr.intrinsicWidth
                h.videoH = dr.intrinsicHeight
            }
            h.matrixApplied = false
            applyCardVideoMatrix(h)
            DynamicWall.startAnimated(h.anim)
        }
    }

    private fun pauseCardVideo(h: CardVideoHolder) {
        if (h.kind == "video") {
            VideoPlayback.setPlaying("card:${h.noteId}", false)
        }
        DynamicWall.stopAnimated(h.anim)
    }

    private fun releaseCardVideo(h: CardVideoHolder) {
        DynamicWall.stopAnimated(h.anim)
        h.anim = null
        if (h.kind == "video" && h.videoToken >= 0) {
            VideoPlayback.release("card:${h.noteId}", h.videoToken)
            h.videoToken = -1L
        }
    }

    private fun releaseAllCardVideos() {
        for (h in cardVideos.values) releaseCardVideo(h)
        cardVideos.clear()
    }

    /**
     * 只播放当前视口内、面积最大的最多 4 张卡片视频；离屏/被遮住暂停。
     * 画布移动/缩放、onResume、重建后都会调用。
     */
    private fun refreshCardVideos() {
        if (cardVideos.isEmpty()) {
            syncCardVideoVolumes()
            return
        }
        if (!::canvasView.isInitialized) return
        val viewRect = android.graphics.Rect()
        val canvasVisible = canvasView.getGlobalVisibleRect(viewRect) &&
            canvasView.visibility == View.VISIBLE
        val candidates = ArrayList<Pair<CardVideoHolder, Int>>()
        for (h in cardVideos.values) {
            val r = android.graphics.Rect()
            val frontAvailable = (h.block as? CardFlipView)?.isShowingBack != true
            val vis = canvasVisible && frontAvailable &&
                h.block.visibility == View.VISIBLE &&
                h.block.getGlobalVisibleRect(r) &&
                android.graphics.Rect.intersects(r, viewRect) &&
                r.width() > dp(24f) && r.height() > dp(24f) &&
                !isFinishing && !isDestroyed
            if (vis) candidates.add(h to (r.width() * r.height()))
            else {
                h.visible = false
                pauseCardVideo(h)
            }
        }
        candidates.sortByDescending { it.second }
        candidates.forEachIndexed { idx, pair ->
            val h = pair.first
            if (idx < maxCardVideos) {
                h.visible = true
                startCardVideo(h)
            } else {
                h.visible = false
                pauseCardVideo(h)
            }
        }
        // 让 VideoPlayback 的出声集合跟当前卡片声音开关一致（重建/重开后恢复上次声音）
        syncCardVideoVolumes()
    }

    // ───────────────────────── 首页动态壁纸（GIF / 视频） ─────────────────────────

    /** 离开首页时释放动态壁纸解码器（视频） */
    override fun onDestroy() {
        dragGhostLiveOwner?.let { try { VideoPlayback.release(it, null) } catch (_: Throwable) {} }
        dragGhostLiveOwner = null
        releaseAllCardVideos()
        DynamicWall.stopAnimated(animatedWall)
        animatedWall = null
        releaseWallPlayer()
        super.onDestroy()
    }

    private fun setupDynamicWallVideo() {
        val video = findViewById<android.view.TextureView>(R.id.bgVideo)
        video.surfaceTextureListener = object : android.view.TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: android.graphics.SurfaceTexture, w: Int, h: Int) {
                if (wallVideoPath != null && wallPlayer == null) prepareWallVideo()
            }
            override fun onSurfaceTextureSizeChanged(st: android.graphics.SurfaceTexture, w: Int, h: Int) {
                applyWallVideoMatrix()
            }
            override fun onSurfaceTextureDestroyed(st: android.graphics.SurfaceTexture): Boolean {
                releaseWallPlayer()
                return true
            }
            override fun onSurfaceTextureUpdated(st: android.graphics.SurfaceTexture) {}
        }
        video.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> applyWallVideoMatrix() }
    }

    private fun bindWallVideo(video: android.view.TextureView, file: java.io.File, target: String) {
        val path = file.absolutePath
        val key = DynamicWall.sourceKey(file)
        wallVideoTarget = target
        if (wallVideoPath == path && wallVideoKey == key && wallPlayer != null) {
            video.visibility = View.VISIBLE
            try {
                if (wallPlayer?.isPlaying == false) wallPlayer?.start()
            } catch (_: Throwable) {
            }
            applyWallVideoMatrix()
            return
        }
        // 同一路径被新视频替换（重复选视频）→ 释放旧播放器重新加载
        releaseWallPlayer()
        wallVideoPath = path
        wallVideoKey = key
        wallVideoW = 0
        wallVideoH = 0
        video.visibility = View.VISIBLE
        if (video.isAvailable) prepareWallVideo()
    }

    private fun prepareWallVideo() {
        val video = findViewById<android.view.TextureView>(R.id.bgVideo)
        val st = video.surfaceTexture ?: return
        val path = wallVideoPath ?: return
        releaseWallPlayer()
        wallVideoSoundOn = try { Settings.videoWallSoundEnabled(wallVideoTarget) } catch (_: Throwable) { false }
        try {
            val mp = android.media.MediaPlayer()
            mp.setDataSource(path)
            mp.isLooping = true
            mp.setVolume(0f, 0f)
            mp.setSurface(android.view.Surface(st))
            mp.setOnVideoSizeChangedListener { _, w, h ->
                wallVideoW = w
                wallVideoH = h
                applyWallVideoMatrix()
            }
            mp.setOnPreparedListener { p ->
                if (p.videoWidth > 0 && p.videoHeight > 0) {
                    wallVideoW = p.videoWidth
                    wallVideoH = p.videoHeight
                }
                wallVideoHasAudio = try {
                    p.trackInfo.any { it.trackType == android.media.MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_AUDIO }
                } catch (_: Throwable) {
                    false
                }
                applyWallVideoVolume(p)
                if (wallAudioBtn?.visibility == View.VISIBLE) updateWallAudioButton()
                applyWallVideoMatrix()
                try {
                    if (!isFinishing && !isDestroyed) p.start()
                } catch (_: Throwable) {
                }
            }
            mp.setOnErrorListener { _, _, _ -> true }
            mp.prepareAsync()
            wallPlayer = mp
        } catch (t: Throwable) {
            Logs.e("MainActivity", t, "视频壁纸启动失败")
            wallVideoPath = null
            video.visibility = View.GONE
        }
    }

    private fun applyWallVideoMatrix() {
        val video = findViewById<android.view.TextureView>(R.id.bgVideo)
        val vw = video.width
        val vh = video.height
        if (vw <= 0 || vh <= 0 || wallVideoW <= 0 || wallVideoH <= 0) return
        val target = wallVideoTarget
        val zoom = Settings.dynPageCropZ(target)
        val fy = Settings.dynPageCropY(target)
        val fit = VideoMatrixMath.fit(vw.toFloat(), vh.toFloat(), wallVideoW.toFloat(), wallVideoH.toFloat(), zoom, wallPanX, fy)
        wallExtraX = maxOf(0f, vw.toFloat() * (fit.sx - 1f))
        video.setTransform(DynamicWall.videoMatrix(vw, vh, wallVideoW, wallVideoH, zoom, wallPanX, fy))
        syncWallPanSlider()
    }

    private fun applyWallVideoVolume(p: android.media.MediaPlayer?) {
        val mp = p ?: wallPlayer ?: return
        val v = if (wallVideoSoundOn && wallVideoHasAudio) 1f else 0f
        try { mp.setVolume(v, v) } catch (_: Throwable) {}
    }

    private fun releaseWallPlayer() {
        val p = wallPlayer
        wallPlayer = null
        wallVideoHasAudio = false
        wallVideoSoundOn = false
        if (p != null) {
            try {
                if (p.isPlaying) p.stop()
            } catch (_: Throwable) {
            }
            try {
                p.release()
            } catch (_: Throwable) {
            }
        }
    }

    private fun stopWallVideo(video: android.view.TextureView, hide: Boolean) {
        releaseWallPlayer()
        wallVideoPath = null
        wallVideoKey = null
        wallVideoTarget = "page"
        wallVideoW = 0
        wallVideoH = 0
        if (hide) video.visibility = View.GONE
        updateWallAudioButton()
    }

    // ===== 自定义模式（自由 UI 编辑 / 狙击镜）=====
    private fun applyUiEdits() {
        val content = findViewById<android.view.ViewGroup>(android.R.id.content) ?: return
        UiEdit.applyAll(content)
    }

    private fun showCrashDialog(trace: String) {
        PageSpecDialogs.confirmWithExtra(
            this, "dialog.home.crash", "上次崩溃日志（请截图发我）",
            message = trace,
            confirmLabel = "复制", extraLabel = "看全部日志", cancelLabel = "清除",
            confirmDanger = false, extraDanger = false, cancelable = false,
            onExtra = { startActivity(Intent(this, LogActivity::class.java)) },
            onCancelAction = {
                getSharedPreferences("crash", MODE_PRIVATE).edit().remove("last").remove("lastLog").apply()
            }
        ) {
            val cm = getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            cm.setPrimaryClip(android.content.ClipData.newPlainText("crash", trace))
            Toast.makeText(this, "已复制，粘贴发我即可", Toast.LENGTH_SHORT).show()
        }
    }
}

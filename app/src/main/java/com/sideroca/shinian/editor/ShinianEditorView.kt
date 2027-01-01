package com.sideroca.shinian.editor

import com.sideroca.shinian.Settings
import com.sideroca.shinian.Cursors
import android.content.Context
import android.graphics.Canvas
import android.graphics.Bitmap
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.text.TextPaint
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.HapticFeedbackConstants
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.widget.ScrollView
import com.sideroca.shinian.core.edit.ArticleSearchMatch
import com.sideroca.shinian.core.edit.EditorPerfCounters
import com.sideroca.shinian.core.edit.EditorSession
import com.sideroca.shinian.core.edit.SelectionHandles
import com.sideroca.shinian.core.edit.SelectionMath
import com.sideroca.shinian.core.edit.SmartSelection
import com.sideroca.shinian.core.layout.CaretPosition
import com.sideroca.shinian.core.layout.PageHit
import com.sideroca.shinian.core.layout.LayoutMode
import com.sideroca.shinian.core.layout.PageLayoutResult
import com.sideroca.shinian.core.layout.StreamLayoutConfig
import com.sideroca.shinian.core.media.MediaInsertionRule
import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.MediaBlock
import com.sideroca.shinian.core.model.MediaGeometry
import com.sideroca.shinian.core.model.MediaKind
import com.sideroca.shinian.core.model.InlineObject
import com.sideroca.shinian.core.model.MediaPlacement
import com.sideroca.shinian.core.paper.PaperAutoContext
import com.sideroca.shinian.core.paper.PaperAutoRenderSpec
import com.sideroca.shinian.core.ui.AudioBarColorResolver
import com.sideroca.shinian.core.ui.UiAudioBarSpec
import kotlin.math.max

/**
 * 终局编辑器视图控制器（只负责状态/触摸/焦点/输入法桥/委托绘制）：
 * - 文档与编辑：EditorSession（core/edit）
 * - 排版：ArticleLayout（core/layout）
 * - 绘制：EditorPageRenderer（独立文件）
 * - 输入法：EditorInputConnection（独立文件）
 */
/** 媒体在编辑视图坐标系里的位置/形状，供真实视频层等覆盖组件共用同一份几何。 */
data class MediaOverlaySpec(
    val blockId: BlockId,
    val block: MediaBlock,
    val placement: MediaPlacement,
    val rect: RectF
)

class ShinianEditorView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var baseFontPx: Float = com.sideroca.shinian.SpUtil.spToPx(resources.displayMetrics, 15f)
    var lineSpacingMultiplier: Float = 1f
    var lineSpacingExtraPx: Float = 6f * resources.displayMetrics.density
    var textColor: Int = 0xFF26231F.toInt()
    var paperColor: Int = 0xFFFBF8F0.toInt()
    private var paperSurfaceBitmap: android.graphics.Bitmap? = null
    private var paperSurfaceFill: Int? = null
    private var paperSurfacePaint: android.graphics.Paint? = null
    /** 自动可读性纸底缓存上下文（由页面层在壁纸/主题/设置变化时更新；绘制只做轻量采样）。 */
    private var autoPaperContext: PaperAutoContext? = null
    var caretColor: Int = 0xFFD65A31.toInt()
    var accentColor: Int = 0xFF9C7A54.toInt()
    var mediaPlaceholderColor: Int = 0xFFE7E1D7.toInt()
    /** 有整页壁纸时由页面层关闭，避免不透明纸色盖住壁纸。 */
    var drawPaperBackground: Boolean = true
    var baseTypeface: Typeface? = Typeface.DEFAULT

    var onArticleChanged: ((Article) -> Unit)? = null
    var onCaretChanged: ((com.sideroca.shinian.core.layout.CaretPosition?) -> Unit)? = null
    var onMediaTap: ((BlockId, MediaPlacement) -> Unit)? = null
    var onVideoSoundTap: ((BlockId) -> Unit)? = null
    var onMediaLongPress: ((BlockId, MediaPlacement) -> Unit)? = null
    var onInlineObjectTap: ((BlockId, InlineObject) -> Unit)? = null
    /** 长按折叠等行内对象：召唤样式/长度/形状卡片。 */
    var onInlineObjectLongPress: ((BlockId, InlineObject) -> Unit)? = null
    /** 删除文字时的“删字即焚”回调：snippet + 每个字符的视图内坐标/字号 */
    var onTextDeleteFx: ((String, List<com.sideroca.shinian.fx.BurnFx.GlyphPos>) -> Unit)? = null
    /** 页面/媒体几何变化（含媒体拖动、字体/宽度变化）时通知外部媒体覆盖层重排。 */
    var onLayoutChanged: (() -> Unit)? = null
    /** true=下一页，false=上一页（边缘横滑） */
    var onPageTurn: ((Boolean) -> Unit)? = null
    /** 选区/光标变化后给面板刷新状态用。 */
    var onSelectionChanged: (() -> Unit)? = null
    /** 长按选词/拖选松手后触发一次（用于召唤卡片）。 */
    var onLongPressSelectionFinished: (() -> Unit)? = null
    /** 抽屉面板展开时轻点正文/空白：返回 true 表示这次点击被消费（关闭抽屉，不落光标、不唤键盘）。 */
    var onOutsidePanelTap: (() -> Boolean)? = null
    /** 图片/视频帧提供者；由页面层注入缓存，渲染器本身不碰文件/解码。 */
    var mediaBitmapProvider: ((MediaBlock, MediaPlacement) -> Bitmap?)? = null
    var inlineObjectBitmapProvider: ((InlineObject, Int, Float) -> Bitmap?)? = null
    /** 折叠按钮导入填充图片（取景后的位图） */
    var inlineObjectFillProvider: ((InlineObject) -> Bitmap?)? = null

    private val density = resources.displayMetrics.density
    private val basePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = baseTypeface
        textSize = baseFontPx
    }
    private val spanTypefaceCache = HashMap<String, Typeface>()
    private fun typefaceFor(key: String?): Typeface? {
        if (key.isNullOrBlank()) return baseTypeface
        return spanTypefaceCache.getOrPut(key) {
            try { com.sideroca.shinian.Fonts.typeface(context, key) } catch (_: Throwable) { baseTypeface ?: Typeface.DEFAULT }
        }
    }
    private val measurer = AndroidTextMeasurer(basePaint, baseFontPx) { key -> typefaceFor(key) }
    private val pageRenderer = EditorPageRenderer()
    private var chromeOverlay: View? = null
    fun attachChromeOverlay(v: View) { chromeOverlay = v }
    override fun invalidate() {
        super.invalidate()
        chromeOverlay?.invalidate()
    }
    override fun postInvalidateOnAnimation() {
        super.postInvalidateOnAnimation()
        chromeOverlay?.postInvalidateOnAnimation()
    }
    /** 只刷新顶层编辑辅助层（光标闪烁/选区手柄等），不重绘正文静态层。 */
    fun invalidateAssistOnly() {
        val c = chromeOverlay
        if (c != null) {
            if (EditorPerfCounters.enabled) EditorPerfCounters.chromeOnlyInvalidates++
            c.invalidate()
        } else {
            invalidate()
        }
    }

    override fun requestLayout() {
        if (EditorPerfCounters.enabled) EditorPerfCounters.requestLayoutCalls++
        super.requestLayout()
    }
    /** 顶层编辑辅助层绘制：光标/拼音/选区手柄/媒体选择框，永远在视频/GIF 之上。 */
    internal fun drawChromeOverlay(canvas: Canvas) {
        val p = buildPageIfNeeded() ?: return
        val s = editorSession ?: return
        canvas.save()
        canvas.translate(paddingLeft.toFloat(), paddingTop.toFloat())
        pageRenderer.drawAssistLayer(
            canvas = canvas,
            article = s.article,
            page = p,
            session = s,
            theme = theme(),
            composingText = composingText,
            caretVisible = caretVisible,
            isFocused = isFocused
        )
        canvas.restore()
    }
    private val regionGrowRenderer = RegionGrowRenderer()
    private data class ActiveRegionHint(
        val rect: com.sideroca.shinian.core.layout.HintRect,
        val style: com.sideroca.shinian.core.layout.RegionGrowStyle,
        val startMs: Long
    )
    private val activeRegionHints = ArrayList<ActiveRegionHint>()
    private var prevRegionsSnapshot: List<com.sideroca.shinian.core.layout.TextRegion> = emptyList()
    private var regionHintImagePath: String = ""
    private var regionHintImage: android.graphics.Bitmap? = null

    private var editorSession: EditorSession? = null
    /** 测试/预览用：覆盖布局模式；null = 默认 LEGACY_RECT（旧行为）。 */
    internal var layoutModeOverride: LayoutMode? = null
    private var page: PageLayoutResult? = null
    private var layoutWidth = -1
    private var layoutArticle: Article? = null
    private var composingText = ""
    private var composingNewCursorPosition = 1
    private var caretVisible = true
    private var imeVisible = false
    private var inputConnection: EditorInputConnection? = null
    private var cursorStyleCache: String? = null
    private var cursorDrawableCache: android.graphics.drawable.Drawable? = null
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var longPressSelecting = false
    private var draggingHandle = 0
    private var fixedSelectionCaret: CaretPosition? = null
    private var longPressAnchor: CaretPosition? = null
    private var movingMediaBlock: BlockId? = null
    private var draggingMedia: BlockId? = null
    private var mediaDragStartX = 0f
    private var mediaDragStartY = 0f
    private var pressedMediaId: BlockId? = null
    private var mediaLongFired = false
    private var audioSeekDragging = false
    private var audioTrackPending = false
    private var audioSeekPath: String? = null
    private var audioSeekTitle: String? = null
    private var audioSeekTrackL = 0f
    private var audioSeekTrackR = 0f
    private var audioSeekDurationMs = 0
    private val mediaLongPressMs = 300L
    private var pageSwipeNext: Boolean? = null
    private var pageSwipeFired = false
    private val longPressHandler = Handler(Looper.getMainLooper())
    private var longPressRunnable: Runnable? = null
    private var layoutChangedScheduled = false
    private var previewLayoutScheduled = false
    private var appearStartMs = 0L
    private var previewMediaId: BlockId? = null
    private var objectLongFired = false
    private var mediaEdgeFlipped = false
    /** 书页模式开关（分页 + 魔法翻页状态机）；由 FinalEditActivity 按设置同步。 */
    var bookModeEnabled: Boolean = false
    private val wordSegmenter = AndroidWordSegmenter
    private val previewMediaPlacements = HashMap<BlockId, MediaPlacement>()
    private var previewPage: PageLayoutResult? = null
    /** 手画文字区域模式：拖一个矩形即建 FlowRegion，页面立刻切到 flow 排版。 */
    var flowDrawModeActive: Boolean = false
        private set
    var flowPolygonDrawModeActive: Boolean = false
        private set
    var flowAnchorPlaceModeActive: Boolean = false
        private set
    private val flowPolyPoints = ArrayList<com.sideroca.shinian.core.flow.FlowPoint>()
    private var flowDrawCorrectionMode: com.sideroca.shinian.core.flow.SketchCorrectionMode =
        com.sideroca.shinian.core.flow.SketchCorrectionMode.RAW
    private var flowPolyCorrectionMode: com.sideroca.shinian.core.flow.SketchCorrectionMode =
        com.sideroca.shinian.core.flow.SketchCorrectionMode.POLYGONIZE
    private var flowPolyLastTapMs = 0L
    private var flowAnchorDownX = 0f
    private var flowAnchorDownY = 0f
    /** 已有区域编辑模式：拖动顶点/锚点，长按顶点/锚点删除。 */
    var flowEditModeActive: Boolean = false
        private set
    private var flowEditRegionId: String? = null
    private var flowEditKind = 0 // 1=顶点 2=锚点 3=整体移动 4=右下角缩放
    private var flowEditRingIdx = 0
    private var flowEditIndex = 0
    private var flowEditDownX = 0f
    private var flowEditDownY = 0f
    private var flowEditDownMs = 0L
    private var flowEditCurX = 0f
    private var flowEditCurY = 0f
    private var flowEditMoved = false
    private var flowDrawStartX = 0f
    private var flowDrawStartY = 0f
    private var flowDrawCurX = 0f
    private var flowDrawCurY = 0f
    /** 画完但尚未 ✔ 确认的手画区域（仅在预览层显示，不写入 Article/不入撤销/不影响排版）。 */
    private var pendingFlowRegion: com.sideroca.shinian.core.flow.FlowRegion? = null
    private var pendingFlowRawStroke: List<com.sideroca.shinian.core.flow.FlowPoint>? = null
    private var pendingFlowRawMode: com.sideroca.shinian.core.flow.SketchCorrectionMode =
        com.sideroca.shinian.core.flow.SketchCorrectionMode.RAW
    private var pendingFlowRegionPath: Path? = null
    private var pendingFlowRawPath: Path? = null
    private var pendingFlowPathWidth = -1f
    var onFlowPendingConfirmationChanged: ((Boolean) -> Unit)? = null
    /** 添加洞：复用多边形点按画法，但结果作为目标 region 的内洞（rings[1..]）。 */
    private var flowPolyHoleRegionId: String? = null
    /** 单点拾取模式：1=起点 2=终点 3=数字 Marker。 */
    private var flowPickRegionId: String? = null
    private var flowPickKind = 0
    private var flowHighlightRegionId: String? = null
    private var flowHighlightAnchorId: String? = null
    /** 画区轮廓临时隐藏（按页，仅本次打开会话，不落盘）。 */
    private val flowOutlineTempHiddenPages = HashSet<Int>()
    private val flowDrawStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f * resources.displayMetrics.density
    }
    private val flowIdleStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.1f * resources.displayMetrics.density
    }
    private val flowDrawRawStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.25f * resources.displayMetrics.density
        pathEffect = DashPathEffect(
            floatArrayOf(5f * resources.displayMetrics.density, 4f * resources.displayMetrics.density), 0f
        )
    }
    private val flowDrawFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private data class FlowOverlayRegion(
        val region: com.sideroca.shinian.core.flow.FlowRegion,
        val path: Path
    )
    private var flowOverlayCacheArticle: Article? = null
    private var flowOverlayCachePage: Int = -1
    private var flowOverlayCacheWidth: Int = -1
    private var flowOverlayCache: List<FlowOverlayRegion> = emptyList()
    private var flowPolyPreviewPath: Path? = null
    private var previewCorrectionKey: String? = null
    private var previewCorrectionPath: Path? = null
    private var cachedTheme: EditorRenderTheme? = null
    /** 当前搜索命中高亮（只影响绘制，不改 Article/光标）。 */
    private var searchHighlightMatch: ArticleSearchMatch? = null
    private var searchHighlightColor: Int = 0x66FFD54F.toInt()
    /** 测试用：自定义 RecordingCanvas 拦截绘制指令时禁用 Picture 静态层缓存，保证能观察到真实 draw 调用。 */
    internal var pictureCacheDisabled = false
    internal var lastDocumentDesiredHeight: Int = -1
    /** 正文静态层全分辨率矢量录制缓存（Picture；不降采样）。光标/选区/IME 辅助层与诊断/Hints 仍独立绘制。 */
    private var pageContentPicture: android.graphics.Picture? = null
    private var picturePage: PageLayoutResult? = null
    private var pictureArticle: Article? = null
    private var pictureTheme: EditorRenderTheme? = null
    private var pictureSelectionKey: Any? = null
    private var pictureSearchMatch: ArticleSearchMatch? = null
    private var pictureSearchColor: Int = 0
    private var pictureSkipMediaIds: Set<BlockId> = emptySet()
    private var pictureWidth: Int = -1
    private var pictureHeight: Int = -1
    private val flowDiagPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * resources.displayMetrics.density
        color = 0xFFD14343.toInt()
    }
    private val flowDiagText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFD14343.toInt()
        textSize = 12f * resources.displayMetrics.scaledDensity
        typeface = Typeface.DEFAULT_BOLD
    }
    private val flowOverlayText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        textSize = 9.5f * resources.displayMetrics.scaledDensity
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }
    private var previewLayoutAtMs = 0L
    private var previewReflowRunnable: Runnable? = null

    private val blinkRunnable = object : Runnable {
        override fun run() {
            if (!isFocused) return
            caretVisible = !caretVisible
            invalidateAssistOnly()
            postDelayed(this, 520L)
        }
    }

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        setWillNotDraw(false)
        setPadding((20f * density).toInt(), (14f * density).toInt(), (20f * density).toInt(), (120f * density).toInt())
    }

    fun setArticle(article: Article) {
        resetFlowInteractionModes()
        editorSession = EditorSession(article)
        refreshTextDefaults()
        composingText = ""
        composingNewCursorPosition = 1
        invalidatePageCache()
        invalidate()
        requestLayout()
        onCaretChanged?.invoke(null)
        onSelectionChanged?.invoke()
        post { postLayoutChanged() }
    }

    /** 供页面层接管/保存当前编辑会话（例如恢复光标、跨配置重建）。 */
    fun attachSession(session: EditorSession) {
        resetFlowInteractionModes()
        editorSession = session
        refreshTextDefaults()
        composingText = ""
        composingNewCursorPosition = 1
        invalidatePageCache()
        invalidate()
        requestLayout()
        onCaretChanged?.invoke(session.caret)
        onSelectionChanged?.invoke()
        post { postLayoutChanged() }
    }

    /** 重新从设置读取“新输入文字默认状态机”（默认字号/透明度），并套到当前会话。 */
    fun refreshTextDefaults() {
        try {
            editorSession?.let { s ->
                s.textDefaults = Settings.textDefaults()
                // 默认状态机刚变化时，旧的 pendingStyle 完整快照会覆盖新默认字号/透明度，丢弃旧待用样式。
                s.clearPendingStyle()
            }
        } catch (_: Throwable) {
        }
        // 样式参数卡（透明度/删除线/阴影等）改的是 Settings，刷新后需要重绘让新样式立刻可见
        cachedTheme = null
        try {
            postInvalidateOnAnimation()
        } catch (_: Throwable) {
        }
    }

    val session: EditorSession? get() = editorSession

    fun currentSession(): EditorSession? = editorSession
    fun currentArticle(): Article? = editorSession?.article

    fun undo(): Boolean {
        clearComposition()
        // 待确认预览不在 Article/撤销栈里：按撤销先取消预览，避免误撤掉上一条真实编辑。
        val hadPending = pendingFlowRegion != null
        resetFlowInteractionModes()
        if (hadPending) {
            invalidate()
            return true
        }
        val ok = editorSession?.undo() ?: false
        if (ok) afterDocumentChanged() else invalidate()
        return ok
    }

    fun redo(): Boolean {
        clearComposition()
        val hadPending = pendingFlowRegion != null
        resetFlowInteractionModes()
        if (hadPending) {
            invalidate()
            return false
        }
        val ok = editorSession?.redo() ?: false
        if (ok) afterDocumentChanged() else invalidate()
        return ok
    }

    /** 供面板/动作/AI 执行后主动刷新。 */
    fun notifyDocumentMutated() {
        clearComposition()
        afterDocumentChanged()
    }

    /** 滑条/拖动实时预览媒体几何变化：只重排重绘，不写文章、不触发自动保存。 */
    fun previewMediaGeometryChanged() {
        invalidatePageCache()
        if (previewLayoutScheduled) return
        previewLayoutScheduled = true
        postOnAnimation {
            previewLayoutScheduled = false
            requestLayout()
            invalidate()
            postLayoutChanged()
        }
    }

    /** 滑条实时预览字符间距：只重排重绘，不写文章、不触发自动保存/撤销。 */
    fun previewGlyphSpacingChanged() {
        invalidatePageCache()
        invalidate()
        requestLayout()
        postLayoutChanged()
    }

    /** 设置/清除正文搜索命中高亮（只重绘，不改文档；颜色 ARGB）。 */
    fun setSearchHighlight(match: ArticleSearchMatch?, color: Int = 0) {
        searchHighlightMatch = match
        if (match != null && color != 0) searchHighlightColor = color
        invalidate()
    }

    fun clearSearchHighlight() {
        if (searchHighlightMatch == null) return
        searchHighlightMatch = null
        invalidate()
    }

    /** 搜索跳转/光标定位后把当前光标滚动进视口。 */
    fun revealCaret() {
        try { bringCaretIntoView() } catch (_: Throwable) {}
        invalidate()
    }

    /** 外观改变（字号、字体、颜色、行距）后重建。 */
    /** 笔记纸张/底色 Surface 覆盖：图片按 centerCrop 铺在纸张层，fillColor 覆盖纸色。 */
    fun applyPaperSurface(bitmap: android.graphics.Bitmap?, fillColor: Int?) {
        paperSurfaceBitmap = bitmap
        paperSurfaceFill = fillColor
        invalidate()
    }

    /** 自动可读性纸底：由 FinalEditActivity 采样壁纸/背景图后缓存传入；null=关闭。 */
    fun applyAutoPaper(context: PaperAutoContext?) {
        autoPaperContext = context
        cachedTheme = null
        invalidate()
    }

    private fun autoPaperRenderSpec(): PaperAutoRenderSpec? {
        val ctx = autoPaperContext ?: return null
        if (!ctx.profile.enabled) return null
        val root: View? = rootView
        val rw = (root?.width ?: width).toFloat()
        val rh = (root?.height ?: height).toFloat()
        if (rw <= 0f || rh <= 0f) return null
        val loc = IntArray(2)
        val rootLoc = IntArray(2)
        getLocationInWindow(loc)
        root?.getLocationInWindow(rootLoc)
        return PaperAutoRenderSpec(
            luma = ctx.luma,
            profile = ctx.profile,
            scrimPct = ctx.scrimPct,
            scrimColor = ctx.scrimColor,
            rootWidth = rw,
            rootHeight = rh,
            editorLeftInRoot = (if (root != null) loc[0] - rootLoc[0] else loc[0]).toFloat(),
            editorTopInRoot = (if (root != null) loc[1] - rootLoc[1] else loc[1]).toFloat(),
            paddingLeft = paddingLeft.toFloat(),
            paddingTop = paddingTop.toFloat()
        )
    }

    fun refreshStyle() {
        basePaint.typeface = baseTypeface
        basePaint.textSize = baseFontPx
        cursorStyleCache = null
        cursorDrawableCache = null
        cachedTheme = null
        invalidatePageCache()
        invalidate()
        requestLayout()
    }

    private fun cursorStyleNow(): String = try { Settings.cursorStyle() } catch (_: Throwable) { "torch" }

    private fun cursorDrawableNow(): android.graphics.drawable.Drawable? {
        val style = cursorStyleNow()
        if (style == "default" || style == "line") return null
        if (style != cursorStyleCache) {
            cursorStyleCache = style
            cursorDrawableCache = try { Cursors.previewDrawable(context) } catch (_: Throwable) { null }
        }
        return cursorDrawableCache
    }

    /** 进入笔记时文字/内容轻微浮现（300ms），不影响布局与输入。 */
    fun startTextAppearAnimation() {
        appearStartMs = android.os.SystemClock.uptimeMillis()
        invalidate()
    }

    private fun invalidatePageCache() {
        page = null
        layoutWidth = -1
        layoutArticle = null
        pageContentPicture = null
        picturePage = null
        pictureArticle = null
        pictureTheme = null
        pictureSelectionKey = null
        pictureSearchMatch = null
        pictureSkipMediaIds = emptySet()
        pictureWidth = -1
        pictureHeight = -1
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
            mediaVerticalPad = lineSpacingExtraPx,
            punctuationHangEnabled = try { Settings.punctuationHangEnabled() } catch (_: Throwable) { true },
            defaultGlyphAdjust = try { Settings.defaultGlyphAdjust() } catch (_: Throwable) { null },
            glyphDefaults = try { Settings.glyphDefaults() } catch (_: Throwable) { com.sideroca.shinian.core.model.GlyphDefaults.EMPTY },
            // 统一轮廓口径（2027-01）：simpleFlow 走 POLYGON_V2 + 同一份 MediaFootprint 轮廓；
            // 旧矩形行为仍可通过测试 layoutModeOverride=LEGACY_RECT 兼容验证。
            layoutMode = layoutModeOverride ?: LayoutMode.POLYGON_V2,
            useDisplayShapeContour = layoutModeOverride != LayoutMode.LEGACY_RECT,
            simpleFlow = true
        )
    }

    private fun contentWidthPx(): Float =
        (width - paddingLeft - paddingRight).coerceAtLeast(1).toFloat()

    /** 是否存在等待 ✔/✘ 确认的手画区域预览（尚未写入 Article/撤销栈，也不影响正文排版）。 */
    val hasPendingFlowRegion: Boolean get() = pendingFlowRegion != null

    /** 当前页画区轮廓是否临时隐藏（本次会话，不落盘）。 */
    fun isFlowRegionOutlineTempHidden(): Boolean = currentPage() in flowOutlineTempHiddenPages

    /** 切换当前页画区轮廓临时隐藏；返回切换后是否隐藏。 */
    fun toggleFlowRegionOutlineTempHidden(): Boolean {
        val page = currentPage()
        val hidden = if (!flowOutlineTempHiddenPages.add(page)) {
            flowOutlineTempHiddenPages.remove(page)
            false
        } else true
        invalidate()
        return hidden
    }

    fun setFlowRegionOutlineTempHidden(hidden: Boolean) {
        val page = currentPage()
        if (hidden) flowOutlineTempHiddenPages.add(page) else flowOutlineTempHiddenPages.remove(page)
        invalidate()
    }

    /** 常驻隐藏设置变化后刷新画区轮廓显示。 */
    fun refreshFlowOutlineVisibility() { invalidate() }

    private fun flowOutlinePersistentHidden(): Boolean =
        try { Settings.flowRegionOutlineHidden() } catch (_: Throwable) { false }

    private fun clearPendingFlowRegionState(notify: Boolean = true) {
        val had = pendingFlowRegion != null
        pendingFlowRegion = null
        pendingFlowRawStroke = null
        pendingFlowRawMode = com.sideroca.shinian.core.flow.SketchCorrectionMode.RAW
        pendingFlowRegionPath = null
        pendingFlowRawPath = null
        pendingFlowPathWidth = -1f
        if (had && notify) {
            onFlowPendingConfirmationChanged?.invoke(false)
            invalidate()
        }
    }

    /** 撤销/重做/切页/换文档时重置所有画区辅助层状态（模式、拖拽、待确认预览）。 */
    private fun resetFlowInteractionModes() {
        flowDrawModeActive = false
        flowPolygonDrawModeActive = false
        flowAnchorPlaceModeActive = false
        flowPolyPoints.clear()
        flowPolyPreviewPath = null
        previewCorrectionKey = null
        previewCorrectionPath = null
        flowDrawStartX = -1f; flowDrawStartY = -1f; flowDrawCurX = -1f; flowDrawCurY = -1f
        flowEditModeActive = false
        flowEditRegionId = null
        flowEditKind = 0
        flowEditMoved = false
        flowPolyHoleRegionId = null
        flowPickRegionId = null
        flowPickKind = 0
        flowHighlightRegionId = null
        flowHighlightAnchorId = null
        clearPendingFlowRegionState()
    }

    private fun setPendingFlowRegion(
        region: com.sideroca.shinian.core.flow.FlowRegion,
        rawStroke: List<com.sideroca.shinian.core.flow.FlowPoint>,
        mode: com.sideroca.shinian.core.flow.SketchCorrectionMode
    ) {
        pendingFlowRegion = region
        pendingFlowRawStroke = rawStroke
        pendingFlowRawMode = mode
        pendingFlowRegionPath = null
        pendingFlowRawPath = null
        pendingFlowPathWidth = -1f
        onFlowPendingConfirmationChanged?.invoke(true)
        invalidate()
    }

    /**
     * ✔ 确认使用当前待确认区域：只在这里调用一次 EditorSession.addFlowRegion（一次 undo）；
     * 确认前不改 Article/流归属/排版。
     */
    fun confirmPendingFlowRegion(): Boolean {
        val s = editorSession ?: return false
        val region = pendingFlowRegion ?: return false
        val ok = s.addFlowRegion(region)
        clearPendingFlowRegionState(notify = false)
        onFlowPendingConfirmationChanged?.invoke(false)
        if (ok) {
            invalidatePageCache(); requestLayout(); invalidate()
            onArticleChanged?.invoke(s.article)
            onCaretChanged?.invoke(s.caret)
            onSelectionChanged?.invoke()
            post { postLayoutChanged() }
            try {
                android.widget.Toast.makeText(context, "已使用手画区域（可一次撤销）", android.widget.Toast.LENGTH_SHORT).show()
            } catch (_: Throwable) {}
        } else {
            invalidate()
            try {
                android.widget.Toast.makeText(context, "区域无效，未使用", android.widget.Toast.LENGTH_SHORT).show()
            } catch (_: Throwable) {}
        }
        return ok
    }

    /** ✘ 取消丢弃待确认区域：不改 Article、不入 undo。 */
    fun cancelPendingFlowRegion(): Boolean {
        if (pendingFlowRegion == null) return false
        clearPendingFlowRegionState()
        return true
    }

    /** 进入手画区域模式：在正文上拖一个矩形区域，松手进入 ✔/✘ 待确认预览态。 */
    fun startFlowRegionDrawMode(
        correctionMode: com.sideroca.shinian.core.flow.SketchCorrectionMode? = null
    ): Boolean {
        val s = editorSession ?: return false
        if (composingText.isNotEmpty()) imeFinishComposing()
        clearPendingFlowRegionState()
        flowDrawCorrectionMode = correctionMode ?: com.sideroca.shinian.core.flow.SketchCorrectionMode.RAW
        flowPolygonDrawModeActive = false
        flowAnchorPlaceModeActive = false
        flowDrawModeActive = true
        flowDrawStartX = -1f; flowDrawStartY = -1f; flowDrawCurX = -1f; flowDrawCurY = -1f
        flowPolyPreviewPath = null
        invalidate()
        return true
    }

    /** 多边形画区：依次点按加点，双击/点回起点/点已有最后点闭合。 */
    fun startFlowPolygonDrawMode(
        correctionMode: com.sideroca.shinian.core.flow.SketchCorrectionMode? = null
    ): Boolean {
        val s = editorSession ?: return false
        if (composingText.isNotEmpty()) imeFinishComposing()
        clearPendingFlowRegionState()
        flowPolyCorrectionMode = correctionMode ?: com.sideroca.shinian.core.flow.SketchCorrectionMode.POLYGONIZE
        flowDrawModeActive = false
        flowAnchorPlaceModeActive = false
        flowPolygonDrawModeActive = true
        flowPolyPoints.clear()
        flowPolyPreviewPath = null
        previewCorrectionKey = null
        previewCorrectionPath = null
        flowPolyLastTapMs = 0L
        s.pageIndex
        invalidate()
        return true
    }

    /** 放置流动锚点模式：下一次点击落在某个 FlowRegion 内即添加一个锚点。 */
    fun startFlowAnchorPlaceMode(): Boolean {
        val s = editorSession ?: return false
        if (composingText.isNotEmpty()) imeFinishComposing()
        clearPendingFlowRegionState()
        flowDrawModeActive = false
        flowPolygonDrawModeActive = false
        flowAnchorPlaceModeActive = true
        invalidate()
        return true
    }

    fun cancelFlowDrawModes() {
        flowDrawModeActive = false
        flowPolygonDrawModeActive = false
        flowAnchorPlaceModeActive = false
        flowPolyPoints.clear()
        flowPolyPreviewPath = null
        previewCorrectionKey = null
        previewCorrectionPath = null
        flowDrawStartX = -1f; flowDrawStartY = -1f; flowDrawCurX = -1f; flowDrawCurY = -1f
        flowPolyHoleRegionId = null
        flowPickRegionId = null
        flowPickKind = 0
        clearPendingFlowRegionState()
        invalidate()
    }

    private fun finishFlowPolygonDraw() {
        val s = editorSession ?: return
        val pts = flowPolyPoints.toList()
        flowPolygonDrawModeActive = false
        flowPolyPoints.clear()
        flowPolyPreviewPath = null
        previewCorrectionKey = null
        previewCorrectionPath = null
        val holeRegionId = flowPolyHoleRegionId
        flowPolyHoleRegionId = null
        if (pts.size < 3) { invalidate(); return }
        val cw = contentWidthPx()
        if (holeRegionId != null) {
            val region = flowRegionOnCurrentPage(holeRegionId)
            if (region == null) {
                invalidate()
                return
            }
            val scale = cw / region.referenceWidth.coerceAtLeast(1f)
            val inv = 1f / scale.coerceAtLeast(0.01f)
            val holePts = pts.map { com.sideroca.shinian.core.flow.FlowPoint(it.x * inv, it.y) }
            val candidate = region.copy(rings = region.rings + com.sideroca.shinian.core.flow.FlowRing(holePts))
            val ok = commitFlowCandidate(s, region, candidate)
            if (ok) {
                try { android.widget.Toast.makeText(context, "已添加洞（可一次撤销）", android.widget.Toast.LENGTH_SHORT).show() } catch (_: Throwable) {}
            } else {
                try { android.widget.Toast.makeText(context, "洞无效：需完全在外轮廓内、不自交且面积足够", android.widget.Toast.LENGTH_SHORT).show() } catch (_: Throwable) {}
                invalidate()
            }
            return
        }
        val page = s.pageIndex
        val nextOrder = (s.article.flowRegions.filter { it.pageIndex == page }.maxOfOrNull { it.order } ?: 0) + 1
        val id = "flow_${System.currentTimeMillis().toString(36)}_${nextOrder}"
        val correction = com.sideroca.shinian.core.flow.FlowRegionCorrection.createFromStroke(
            id = id, pageIndex = page, order = nextOrder, sourceStroke = pts,
            mode = flowPolyCorrectionMode,
            options = com.sideroca.shinian.core.flow.SketchCorrectionOptions(),
            referenceWidth = cw, closed = true
        )
        val region = correction?.region
        if (region != null) {
            // 先进入待确认预览：不写 Article、不改排版/归属、不入撤销；点 ✔ 才提交。
            setPendingFlowRegion(region, pts, flowPolyCorrectionMode)
            try {
                android.widget.Toast.makeText(context, "已画出区域：点 ✔ 使用 或 ✘ 取消", android.widget.Toast.LENGTH_SHORT).show()
            } catch (_: Throwable) {}
        } else {
            invalidate()
            android.widget.Toast.makeText(context, "区域无效（自交/太小），请重画", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    private fun placeFlowAnchorAtContent(x: Float, y: Float): Boolean {
        val s = editorSession ?: return false
        val page = buildPageIfNeeded() ?: return false
        val fp = s.currentFlowPage() ?: return false
        val cw = contentWidthPx()
        val region = fp.regions.asReversed().firstOrNull { r ->
            val sx = cw / r.referenceWidth.coerceAtLeast(1f)
            com.sideroca.shinian.core.flow.FlowRegionGeometry.contains(r, x, y, sx)
        } ?: return false
        val sx = cw / region.referenceWidth.coerceAtLeast(1f)
        val grid = s.flowRegionGrid(region.id)
            ?: com.sideroca.shinian.core.flow.FlowAnchorPlan.gridFor(region, page.baseLineHeight.coerceAtLeast(1f))
        val lh = grid.validLineHeight
        val ax: Float
        val ay: Float
        if (!region.effectiveFlowFrame.isDefaultHorizontal) {
            // 非默认流向：按 frame 空间 v 网格吸附（竖排列/斜向行/ribbon 法向偏移）。
            val snapped = com.sideroca.shinian.core.flow.FlowAnchorPlan.snapAnchorPoint(region, cw, lh, x, y) ?: return false
            if (!com.sideroca.shinian.core.flow.FlowRegionGeometry.contains(region, snapped.x, snapped.y, 1f)) return false
            ax = snapped.x / sx.coerceAtLeast(0.01f)
            ay = snapped.y
        } else {
            ax = x / sx.coerceAtLeast(0.01f)
            ay = grid.snapY(y)
            if (!com.sideroca.shinian.core.flow.FlowRegionGeometry.contains(region, ax, ay, 1f)) return false
        }
        val order = (region.anchors.maxOfOrNull { it.order } ?: 0) + 1
        val anchor = com.sideroca.shinian.core.flow.FlowAnchor(
            id = "a_${region.id}_$order", regionId = region.id, x = ax, y = ay, order = order
        )
        val ok = s.addFlowAnchor(region.id, anchor)
        if (ok) {
            invalidatePageCache(); requestLayout(); invalidate()
            onArticleChanged?.invoke(s.article)
            onCaretChanged?.invoke(s.caret)
            onSelectionChanged?.invoke()
        }
        return ok
    }

    /** 切换当前页最后一个手画区域的纠正档（FILL/POLYGONIZE/RAW）：sourceStroke 不变，一步 undo。 */
    fun switchLastFlowRegionCorrection(mode: com.sideroca.shinian.core.flow.SketchCorrectionMode): Boolean {
        val s = editorSession ?: return false
        val page = s.pageIndex
        val region = s.article.flowRegions.filter { it.pageIndex == page }
            .maxWithOrNull(compareBy<com.sideroca.shinian.core.flow.FlowRegion>({ it.order }, { it.id })) ?: return false
        val res = com.sideroca.shinian.core.flow.FlowRegionCorrection.correct(region, mode) ?: return false
        if (!s.replaceFlowRegion(res.region)) return false
        invalidatePageCache(); requestLayout(); invalidate()
        onArticleChanged?.invoke(s.article)
        onCaretChanged?.invoke(s.caret)
        onSelectionChanged?.invoke()
        post { postLayoutChanged() }
        return true
    }

    private fun lastFlowRegionOnPage(): com.sideroca.shinian.core.flow.FlowRegion? {
        val s = editorSession ?: return null
        val page = s.pageIndex
        return s.article.flowRegions.filter { it.pageIndex == page }
            .maxWithOrNull(compareBy<com.sideroca.shinian.core.flow.FlowRegion>({ it.order }, { it.id }))
    }

    /** 调整当前页最后一个区域的 order（与相邻区域交换），一次原子 undo。 */
    fun moveLastFlowRegionOrder(delta: Int): Boolean {
        val s = editorSession ?: return false
        val page = s.pageIndex
        val sorted = s.article.flowRegions.filter { it.pageIndex == page }
            .sortedWith(compareBy<com.sideroca.shinian.core.flow.FlowRegion>({ it.order }, { it.id }))
        if (sorted.size < 2) return false
        val idx = sorted.lastIndex
        val j = (idx + delta).coerceIn(0, sorted.lastIndex)
        if (j == idx) return false
        val a = sorted[idx]; val b = sorted[j]
        val errs = s.setFlowRegionOrders(listOf(a.id to b.order, b.id to a.order))
        if (errs.isNotEmpty()) return false
        refreshAfterFlowRegionEdit(s)
        return true
    }

    fun deleteLastFlowRegion(): Boolean {
        val s = editorSession ?: return false
        val last = lastFlowRegionOnPage() ?: return false
        if (!s.removeFlowRegion(last.id)) return false
        refreshAfterFlowRegionEdit(s)
        return true
    }

    fun toggleLastFlowRegionHiddenVertices(): Boolean {
        val s = editorSession ?: return false
        val last = lastFlowRegionOnPage() ?: return false
        val candidate = last.copy(hiddenVertices = !last.hiddenVertices)
        if (!s.replaceFlowRegion(candidate)) return false
        refreshAfterFlowRegionEdit(s)
        return true
    }

    private fun flowRegionOnCurrentPage(regionId: String): com.sideroca.shinian.core.flow.FlowRegion? {
        val s = editorSession ?: return null
        return s.article.flowRegions.firstOrNull { it.id == regionId && it.pageIndex == s.pageIndex }
    }

    /** 统一提交候选区域：sanitize/结构/锚点布局校验全部通过且确有变化才 replaceFlowRegion（一次 undo）。 */
    private fun commitFlowCandidate(
        s: EditorSession,
        region: com.sideroca.shinian.core.flow.FlowRegion,
        candidate: com.sideroca.shinian.core.flow.FlowRegion
    ): Boolean {
        if (candidate == region) return false
        val clean = com.sideroca.shinian.core.flow.FlowRegionGeometry.sanitize(candidate) ?: return false
        if (clean == region) return false
        if (com.sideroca.shinian.core.flow.FlowAnchorPlan.validateStructure(clean).isNotEmpty()) return false
        if (clean.anchors.isNotEmpty()) {
            val grid = s.flowRegionGrid(region.id)
            if (grid != null &&
                com.sideroca.shinian.core.flow.FlowAnchorPlan.validate(clean, s.layoutContentWidth(), grid.validLineHeight).isNotEmpty()
            ) return false
        }
        if (!s.replaceFlowRegion(clean)) return false
        refreshAfterFlowRegionEdit(s)
        return true
    }

    /** 进入"添加洞"：复用多边形点按画法，闭合后校验洞在外环内且不自交，直接一次 undo。 */
    fun startFlowHoleDraw(regionId: String): Boolean {
        val s = editorSession ?: return false
        val region = flowRegionOnCurrentPage(regionId) ?: return false
        if (region.rings.isEmpty()) return false
        clearPendingFlowRegionState()
        flowDrawModeActive = false
        flowAnchorPlaceModeActive = false
        flowEditModeActive = false
        flowEditRegionId = null; flowEditKind = 0
        flowPickRegionId = null; flowPickKind = 0
        flowPolyCorrectionMode = com.sideroca.shinian.core.flow.SketchCorrectionMode.RAW
        flowPolygonDrawModeActive = true
        flowPolyHoleRegionId = region.id
        flowPolyPoints.clear()
        flowPolyPreviewPath = null
        previewCorrectionKey = null; previewCorrectionPath = null
        flowPolyLastTapMs = 0L
        invalidate()
        return true
    }

    /** 删除指定洞（holeIndex 从 0 起，对应 rings[holeIndex + 1]）；一次 undo。 */
    fun removeFlowHole(regionId: String, holeIndex: Int): Boolean {
        val s = editorSession ?: return false
        val region = flowRegionOnCurrentPage(regionId) ?: return false
        val holeCount = (region.rings.size - 1).coerceAtLeast(0)
        if (holeIndex !in 0 until holeCount) return false
        val newRings = region.rings.filterIndexed { i, _ -> i != holeIndex + 1 }
        return commitFlowCandidate(s, region, region.copy(rings = newRings))
    }

    fun removeLastFlowHole(regionId: String): Boolean {
        val region = flowRegionOnCurrentPage(regionId) ?: return false
        val holeCount = (region.rings.size - 1).coerceAtLeast(0)
        if (holeCount <= 0) return false
        return removeFlowHole(regionId, holeCount - 1)
    }

    private fun enterFlowPick(regionId: String, kind: Int): Boolean {
        val region = flowRegionOnCurrentPage(regionId) ?: return false
        if (region.rings.isEmpty()) return false
        clearPendingFlowRegionState()
        flowDrawModeActive = false
        flowPolygonDrawModeActive = false
        flowAnchorPlaceModeActive = false
        flowPolyPoints.clear()
        flowPolyHoleRegionId = null
        flowEditModeActive = false
        flowEditRegionId = null; flowEditKind = 0
        flowPickRegionId = region.id
        flowPickKind = kind
        invalidate()
        return true
    }

    fun startFlowStartPick(regionId: String): Boolean = enterFlowPick(regionId, 1)
    fun startFlowEndPick(regionId: String): Boolean = enterFlowPick(regionId, 2)
    fun startFlowMarkerPick(regionId: String): Boolean = enterFlowPick(regionId, 3)

    fun cancelFlowPickMode() {
        if (flowPickRegionId == null && flowPickKind == 0) return
        flowPickRegionId = null; flowPickKind = 0
        invalidate()
    }

    private fun performFlowPickAt(lx: Float, ly: Float): Boolean {
        val rid = flowPickRegionId ?: return false
        val kind = flowPickKind
        val s = editorSession ?: return false
        val region = s.article.flowRegions.firstOrNull { it.id == rid } ?: run {
            cancelFlowPickMode(); return false
        }
        val scale = contentWidthPx() / region.referenceWidth.coerceAtLeast(1f)
        val ok = when (kind) {
            1 -> setFlowRegionStartAt(rid, lx, ly)
            2 -> setFlowRegionEndAt(rid, lx, ly)
            3 -> addFlowMarkerAt(rid, lx, ly)
            else -> false
        }
        if (ok) {
            flowPickRegionId = null; flowPickKind = 0
            invalidate()
        } else {
            try {
                android.widget.Toast.makeText(context, "请点在区域内部（不能落在洞/区域外）", android.widget.Toast.LENGTH_SHORT).show()
            } catch (_: Throwable) {}
        }
        return ok
    }

    /** 页面内容坐标 → region 坐标并校验在区域内部（洞内不算）。 */
    private fun toRegionPointInside(region: com.sideroca.shinian.core.flow.FlowRegion, pageX: Float, pageY: Float): com.sideroca.shinian.core.flow.FlowPoint? {
        val cw = contentWidthPx()
        val scale = cw / region.referenceWidth.coerceAtLeast(1f)
        if (!com.sideroca.shinian.core.flow.FlowRegionGeometry.contains(region, pageX, pageY, scale)) return null
        return com.sideroca.shinian.core.flow.FlowPoint(pageX / scale.coerceAtLeast(0.01f), pageY)
    }

    /** 设置独立起点（pageX/pageY 为页面内容坐标；写入时转 region 坐标）；一次 undo。 */
    fun setFlowRegionStartAt(regionId: String, pageX: Float, pageY: Float): Boolean {
        val s = editorSession ?: return false
        val region = flowRegionOnCurrentPage(regionId) ?: return false
        val p = toRegionPointInside(region, pageX, pageY) ?: return false
        return commitFlowCandidate(s, region, region.copy(start = p))
    }

    fun setFlowRegionEndAt(regionId: String, pageX: Float, pageY: Float): Boolean {
        val s = editorSession ?: return false
        val region = flowRegionOnCurrentPage(regionId) ?: return false
        val p = toRegionPointInside(region, pageX, pageY) ?: return false
        return commitFlowCandidate(s, region, region.copy(end = p))
    }

    fun clearFlowRegionStart(regionId: String): Boolean {
        val s = editorSession ?: return false
        val region = flowRegionOnCurrentPage(regionId) ?: return false
        if (region.start == null) return false
        return commitFlowCandidate(s, region, region.copy(start = null))
    }

    fun clearFlowRegionEnd(regionId: String): Boolean {
        val s = editorSession ?: return false
        val region = flowRegionOnCurrentPage(regionId) ?: return false
        if (region.end == null) return false
        return commitFlowCandidate(s, region, region.copy(end = null))
    }

    /** 在区域内部点一点添加数字 marker（number 自增，vertexIndex=-1）；一次 undo。 */
    fun addFlowMarkerAt(regionId: String, pageX: Float, pageY: Float): Boolean {
        val s = editorSession ?: return false
        val region = flowRegionOnCurrentPage(regionId) ?: return false
        val p = toRegionPointInside(region, pageX, pageY) ?: return false
        val existing = region.markers.map { it.id }.toHashSet()
        var number = (region.markers.maxOfOrNull { it.number } ?: 0) + 1
        var id = "m_${region.id}_$number"
        while (id in existing) {
            number++
            id = "m_${region.id}_$number"
        }
        val marker = com.sideroca.shinian.core.flow.FlowMarker(id, p.x, p.y, number, -1)
        return commitFlowCandidate(s, region, region.copy(markers = region.markers + marker))
    }

    fun removeLastFlowMarker(regionId: String): Boolean {
        val s = editorSession ?: return false
        val region = flowRegionOnCurrentPage(regionId) ?: return false
        if (region.markers.isEmpty()) return false
        return commitFlowCandidate(s, region, region.copy(markers = region.markers.dropLast(1)))
    }

    fun clearFlowMarkers(regionId: String): Boolean {
        val s = editorSession ?: return false
        val region = flowRegionOnCurrentPage(regionId) ?: return false
        if (region.markers.isEmpty()) return false
        return commitFlowCandidate(s, region, region.copy(markers = emptyList()))
    }

    /** 锚点列表上移/下移（相邻交换 order 值；非法顺序不提交）；一次 undo。 */
    fun moveFlowAnchorOrder(regionId: String, anchorId: String, delta: Int): Boolean {
        val s = editorSession ?: return false
        val region = flowRegionOnCurrentPage(regionId) ?: return false
        val sorted = region.anchors.sortedWith(compareBy({ it.order }, { it.id }))
        val idx = sorted.indexOfFirst { it.id == anchorId }
        if (idx < 0) return false
        val j = (idx + delta).coerceIn(0, sorted.lastIndex)
        if (j == idx) return false
        val a = sorted[idx]; val b = sorted[j]
        if (a.order == b.order) return false
        val newAnchors = region.anchors.map { anc ->
            when (anc.id) {
                a.id -> anc.copy(order = b.order)
                b.id -> anc.copy(order = a.order)
                else -> anc
            }
        }
        return commitFlowCandidate(s, region, region.copy(anchors = newAnchors))
    }

    fun deleteFlowAnchor(regionId: String, anchorId: String): Boolean {
        val s = editorSession ?: return false
        val region = flowRegionOnCurrentPage(regionId) ?: return false
        if (region.anchors.none { it.id == anchorId }) return false
        return commitFlowCandidate(s, region, region.copy(anchors = region.anchors.filterNot { it.id == anchorId }))
    }

    /** 高亮某锚点（区域列表面板点选定位用）。 */
    fun highlightFlowAnchor(regionId: String, anchorId: String): Boolean {
        val region = flowRegionOnCurrentPage(regionId) ?: return false
        if (region.anchors.none { it.id == anchorId }) return false
        flowHighlightRegionId = regionId
        flowHighlightAnchorId = anchorId
        invalidate()
        return true
    }

    /** 在区域列表面板选中某区域：进入编辑模式并高亮该区域。 */
    fun focusFlowRegion(regionId: String): Boolean {
        val region = flowRegionOnCurrentPage(regionId) ?: return false
        clearPendingFlowRegionState()
        flowDrawModeActive = false
        flowPolygonDrawModeActive = false
        flowAnchorPlaceModeActive = false
        flowPolyPoints.clear()
        flowPickRegionId = null; flowPickKind = 0
        flowEditModeActive = true
        flowHighlightRegionId = region.id
        flowHighlightAnchorId = null
        invalidate()
        return true
    }

    /** 本页各 story 真实待排(pending)字数（来自真实排版结果，不写死容量）。 */
    fun flowRegionPendingChars(): Map<String, Int> {
        val p = buildPageIfNeeded() ?: return emptyMap()
        val fp = editorSession?.flowPageFor(p) ?: return emptyMap()
        val out = HashMap<String, Int>()
        for (story in fp.stories) {
            val chars = story.flow.pending.sumOf { (it.end - it.start).coerceAtLeast(0) }
            if (chars > 0 || story.flow.overflow) {
                for (r in story.regions) out[r.id] = chars
            }
        }
        return out
    }

    /** 调整指定区域在本页顺序（与相邻区域交换 order，一次 setFlowRegionOrders 事务 undo）。 */
    fun moveFlowRegionOrder(regionId: String, delta: Int): Boolean {
        val s = editorSession ?: return false
        val page = s.pageIndex
        val sorted = s.article.flowRegions.filter { it.pageIndex == page }
            .sortedWith(compareBy<com.sideroca.shinian.core.flow.FlowRegion>({ it.order }, { it.id }))
        val idx = sorted.indexOfFirst { it.id == regionId }
        if (idx < 0) return false
        val j = (idx + delta).coerceIn(0, sorted.lastIndex)
        if (j == idx) return false
        val a = sorted[idx]; val b = sorted[j]
        if (a.order == b.order) return false
        val errs = s.setFlowRegionOrders(listOf(a.id to b.order, b.id to a.order))
        if (errs.isNotEmpty()) return false
        refreshAfterFlowRegionEdit(s)
        return true
    }

    fun deleteFlowRegion(regionId: String): Boolean {
        val s = editorSession ?: return false
        val region = flowRegionOnCurrentPage(regionId) ?: return false
        if (!s.removeFlowRegion(region.id)) return false
        if (flowHighlightRegionId == regionId) { flowHighlightRegionId = null; flowHighlightAnchorId = null }
        refreshAfterFlowRegionEdit(s)
        return true
    }

    fun toggleFlowRegionHiddenVertices(regionId: String): Boolean {
        val s = editorSession ?: return false
        val region = flowRegionOnCurrentPage(regionId) ?: return false
        return commitFlowCandidate(s, region, region.copy(hiddenVertices = !region.hiddenVertices))
    }

    /** 切换指定区域纠正档（sourceStroke 不变，一次 undo）。 */
    fun switchFlowRegionCorrection(regionId: String, mode: com.sideroca.shinian.core.flow.SketchCorrectionMode): Boolean {
        val s = editorSession ?: return false
        val region = flowRegionOnCurrentPage(regionId) ?: return false
        val res = com.sideroca.shinian.core.flow.FlowRegionCorrection.correct(region, mode) ?: return false
        if (res.region == region) return false
        return commitFlowCandidate(s, region, res.region)
    }

    /** 设置/清除区域流向（FlowFrameSpec；null/默认横排会清空为 null）；一次 undo。 */
    fun setFlowRegionFrame(regionId: String, frame: com.sideroca.shinian.core.flow.FlowFrameSpec?): Boolean {
        val s = editorSession ?: return false
        val region = flowRegionOnCurrentPage(regionId) ?: return false
        val cleaned: com.sideroca.shinian.core.flow.FlowFrameSpec? = if (frame == null || frame.isDefaultHorizontal) null else frame
        if (cleaned != null) {
            if (!cleaned.angleDeg.isFinite() || !cleaned.shearDeg.isFinite() ||
                !cleaned.originX.isFinite() || !cleaned.originY.isFinite() ||
                !cleaned.ribbonWidth.isFinite()
            ) return false
            if (cleaned.preset == com.sideroca.shinian.core.flow.FlowFramePreset.RIBBON &&
                cleaned.ribbonCenterline.size < 2
            ) return false
            if (cleaned.ribbonCenterline.any { !it.x.isFinite() || !it.y.isFinite() }) return false
        }
        val candidate = region.copy(flowFrame = cleaned)
        if (candidate == region) return false
        if (cleaned != null) {
            val space = com.sideroca.shinian.core.flow.FlowFrameSpace.of(candidate, contentWidthPx())
            // 非法/退化 frame 会被 core 安全回退为 identity；这里拒绝保存，避免 UI 显示与排版不一致。
            if (space.isIdentity) return false
        }
        return commitFlowCandidate(s, region, candidate)
    }

    /** 进入/退出已有区域编辑模式；返回当前是否激活。 */
    fun toggleFlowRegionEditMode(): Boolean {
        val s = editorSession ?: return false
        if (composingText.isNotEmpty()) imeFinishComposing()
        clearPendingFlowRegionState()
        flowDrawModeActive = false
        flowPolygonDrawModeActive = false
        flowAnchorPlaceModeActive = false
        flowPolyPoints.clear()
        flowPolyPreviewPath = null
        flowPolyHoleRegionId = null
        flowPickRegionId = null
        flowPickKind = 0
        flowEditModeActive = !flowEditModeActive
        flowEditRegionId = null
        flowEditKind = 0
        invalidate()
        return flowEditModeActive
    }

    private fun refreshAfterFlowRegionEdit(s: EditorSession) {
        invalidatePageCache(); requestLayout(); invalidate()
        onArticleChanged?.invoke(s.article)
        onCaretChanged?.invoke(s.caret)
        onSelectionChanged?.invoke()
        post { postLayoutChanged() }
    }

    private fun findFlowEditTarget(lx: Float, ly: Float): Boolean {
        val s = editorSession ?: return false
        val page = buildPageIfNeeded() ?: return false
        val fp = s.currentFlowPage() ?: return false
        val cw = contentWidthPx()
        val anchorR = 20f * density
        val vertexR = 18f * density
        val scaleR = 20f * density
        // 右下角缩放手柄优先（位于 bounds 右下角外侧，避免和角顶点抢触点）
        for (r in fp.regions.asReversed()) {
            val bb = com.sideroca.shinian.core.flow.FlowRegionGeometry.bounds(r) ?: continue
            val scale = cw / r.referenceWidth.coerceAtLeast(1f)
            val hx = bb.right * scale + 16f * density
            val hy = bb.bottom + 16f * density
            if (kotlin.math.hypot((hx - lx).toDouble(), (hy - ly).toDouble()) <= scaleR) {
                flowEditRegionId = r.id; flowEditKind = 4
                flowEditCurX = lx; flowEditCurY = ly
                flowHighlightRegionId = r.id
                return true
            }
        }
        // 锚点优先
        for (r in fp.regions.asReversed()) {
            val scale = cw / r.referenceWidth.coerceAtLeast(1f)
            for ((idx, a) in r.anchors.withIndex()) {
                val ax = a.x * scale; val ay = a.y
                if (kotlin.math.hypot((ax - lx).toDouble(), (ay - ly).toDouble()) <= anchorR) {
                    flowEditRegionId = r.id; flowEditKind = 2; flowEditIndex = idx
                    flowEditCurX = lx; flowEditCurY = ly
                    return true
                }
            }
        }
        for (r in fp.regions.asReversed()) {
            if (r.hiddenVertices) continue
            val scale = cw / r.referenceWidth.coerceAtLeast(1f)
            for ((ri, ring) in r.rings.withIndex()) {
                for ((pi, pt) in ring.points.withIndex()) {
                    val px = pt.x * scale; val py = pt.y
                    if (kotlin.math.hypot((px - lx).toDouble(), (py - ly).toDouble()) <= vertexR) {
                        flowEditRegionId = r.id; flowEditKind = 1
                        flowEditRingIdx = ri; flowEditIndex = pi
                        flowEditCurX = lx; flowEditCurY = ly
                        return true
                    }
                }
            }
        }
        // 点/拖区域内部（非顶点/锚点）：整体移动整个手画区域
        for (r in fp.regions.asReversed()) {
            val scale = cw / r.referenceWidth.coerceAtLeast(1f)
            if (com.sideroca.shinian.core.flow.FlowRegionGeometry.contains(r, lx, ly, scale)) {
                flowEditRegionId = r.id; flowEditKind = 3
                flowEditCurX = lx; flowEditCurY = ly
                return true
            }
        }
        return false
    }

    private fun finishFlowEditGesture(deleteTarget: Boolean) {
        val s = editorSession ?: return
        val rid = flowEditRegionId ?: return
        val region = s.article.flowRegions.firstOrNull { it.id == rid } ?: return
        val cw = contentWidthPx()
        val scale = cw / region.referenceWidth.coerceAtLeast(1f)
        val invScale = 1f / scale.coerceAtLeast(0.01f)
        if (flowEditKind == 2) {
            val anchors = region.anchors.toMutableList()
            if (flowEditIndex !in anchors.indices) return
            if (deleteTarget) {
                anchors.removeAt(flowEditIndex)
            } else {
                val old = anchors[flowEditIndex]
                val grid = s.flowRegionGrid(rid)
                val lh = grid?.validLineHeight ?: pageBaseLineHeightSafe()
                if (!region.effectiveFlowFrame.isDefaultHorizontal) {
                    val snapped = com.sideroca.shinian.core.flow.FlowAnchorPlan.snapAnchorPoint(
                        region, cw, lh, flowEditCurX, flowEditCurY
                    ) ?: return
                    if (!com.sideroca.shinian.core.flow.FlowRegionGeometry.contains(region, snapped.x, snapped.y, 1f)) return
                    anchors[flowEditIndex] = old.copy(x = snapped.x * invScale, y = snapped.y)
                } else {
                    val rawY = flowEditCurY
                    val snapY = if (grid != null) grid.snapY(rawY) else com.sideroca.shinian.core.flow.FlowAnchorPlan.snapY(region, rawY, lh)
                    val ax = flowEditCurX * invScale
                    anchors[flowEditIndex] = old.copy(x = ax, y = snapY)
                }
            }
            val candidate = region.copy(anchors = anchors)
            val structErr = com.sideroca.shinian.core.flow.FlowAnchorPlan.validateStructure(candidate)
            if (structErr.isNotEmpty()) return
            val grid = s.flowRegionGrid(rid)
            val cw2 = s.layoutContentWidth()
            if (grid != null && candidate.anchors.isNotEmpty()) {
                if (com.sideroca.shinian.core.flow.FlowAnchorPlan.validate(candidate, cw2, grid.validLineHeight).isNotEmpty()) return
            }
            if (candidate == region) return
            if (s.replaceFlowRegion(candidate)) refreshAfterFlowRegionEdit(s)
        } else if (flowEditKind == 1) {
            val ringLists = region.rings.map { it.points.toMutableList() }.toMutableList()
            val pts = ringLists.getOrNull(flowEditRingIdx) ?: return
            if (deleteTarget) {
                if (pts.size <= 3) return
                pts.removeAt(flowEditIndex.coerceIn(pts.indices))
            } else {
                if (flowEditIndex !in pts.indices) return
                pts[flowEditIndex] = com.sideroca.shinian.core.flow.FlowPoint(flowEditCurX * invScale, flowEditCurY)
            }
            val newRings = ringLists.map { com.sideroca.shinian.core.flow.FlowRing(it.toList()) }
            val newOuter = ringLists.firstOrNull()?.toList() ?: return
            val candidate = region.copy(
                rings = newRings,
                sourceStroke = newOuter,
                correctionMode = com.sideroca.shinian.core.flow.SketchCorrectionMode.RAW
            )
            val clean = com.sideroca.shinian.core.flow.FlowRegionGeometry.sanitize(candidate) ?: return
            if (clean == region) return
            if (com.sideroca.shinian.core.flow.FlowAnchorPlan.validateStructure(clean).isNotEmpty()) return
            if (s.replaceFlowRegion(clean)) refreshAfterFlowRegionEdit(s)
        } else if (flowEditKind == 3) {
            if (!flowEditMoved) return
            val dxLocal = flowEditCurX - flowEditDownX
            val dyLocal = flowEditCurY - flowEditDownY
            if (kotlin.math.hypot(dxLocal.toDouble(), dyLocal.toDouble()) < touchSlop) return
            val dxRef = dxLocal * invScale
            val dyRef = dyLocal
            fun shift(p: com.sideroca.shinian.core.flow.FlowPoint) =
                com.sideroca.shinian.core.flow.FlowPoint(p.x + dxRef, p.y + dyRef)
            val rings = region.rings.map { com.sideroca.shinian.core.flow.FlowRing(it.points.map(::shift)) }
            val candidate = region.copy(
                rings = rings,
                sourceStroke = region.sourceStroke?.map(::shift),
                anchors = region.anchors.map { it.copy(x = it.x + dxRef, y = it.y + dyRef) },
                markers = region.markers.map { it.copy(x = it.x + dxRef, y = it.y + dyRef) },
                start = region.start?.let(::shift),
                end = region.end?.let(::shift),
                flowFrame = region.flowFrame?.let { ff ->
                    ff.copy(
                        originX = ff.originX + dxRef,
                        originY = ff.originY + dyRef,
                        ribbonCenterline = ff.ribbonCenterline.map { com.sideroca.shinian.core.flow.FlowPoint(it.x + dxRef, it.y + dyRef) }
                    )
                }
            )
            val clean = com.sideroca.shinian.core.flow.FlowRegionGeometry.sanitize(candidate) ?: return
            if (clean == region) return
            if (com.sideroca.shinian.core.flow.FlowAnchorPlan.validateStructure(clean).isNotEmpty()) return
            if (s.replaceFlowRegion(clean)) refreshAfterFlowRegionEdit(s)
        } else if (flowEditKind == 4) {
            if (!flowEditMoved) return
            val dxLocal = flowEditCurX - flowEditDownX
            val dyLocal = flowEditCurY - flowEditDownY
            if (kotlin.math.hypot(dxLocal.toDouble(), dyLocal.toDouble()) < touchSlop) return
            val (sx, sy) = flowScaleFactors(region, cw)
            if (!sx.isFinite() || !sy.isFinite() || sx <= 0.05f || sy <= 0.05f) return
            val scaled = scaleFlowRegionGeometry(region, sx, sy)
            val clean = com.sideroca.shinian.core.flow.FlowRegionGeometry.sanitize(scaled) ?: return
            if (clean == region) return
            if (com.sideroca.shinian.core.flow.FlowAnchorPlan.validateStructure(clean).isNotEmpty()) return
            if (clean.anchors.isNotEmpty()) {
                val grid = s.flowRegionGrid(rid)
                if (grid != null &&
                    com.sideroca.shinian.core.flow.FlowAnchorPlan.validate(clean, s.layoutContentWidth(), grid.validLineHeight).isNotEmpty()
                ) return
            }
            if (s.replaceFlowRegion(clean)) refreshAfterFlowRegionEdit(s)
        }
    }

    /** 右下角手柄拖动比例（以区域 bounds 左上为锚点，等比/非等比）。 */
    private fun flowScaleFactors(
        region: com.sideroca.shinian.core.flow.FlowRegion,
        cw: Float
    ): Pair<Float, Float> {
        val bb = com.sideroca.shinian.core.flow.FlowRegionGeometry.bounds(region) ?: return 1f to 1f
        val scale = cw / region.referenceWidth.coerceAtLeast(1f)
        val inv = 1f / scale.coerceAtLeast(0.01f)
        val dxRef = (flowEditCurX - flowEditDownX) * inv
        val dyRef = flowEditCurY - flowEditDownY
        val w = (bb.right - bb.left).coerceAtLeast(0.01f)
        val h = (bb.bottom - bb.top).coerceAtLeast(0.01f)
        return ((w + dxRef) / w) to ((h + dyRef) / h)
    }

    private fun scaleFlowRegionGeometry(
        region: com.sideroca.shinian.core.flow.FlowRegion,
        sx: Float,
        sy: Float
    ): com.sideroca.shinian.core.flow.FlowRegion {
        val bb = com.sideroca.shinian.core.flow.FlowRegionGeometry.bounds(region) ?: return region
        fun scalePoint(p: com.sideroca.shinian.core.flow.FlowPoint) = com.sideroca.shinian.core.flow.FlowPoint(
            bb.left + (p.x - bb.left) * sx,
            bb.top + (p.y - bb.top) * sy
        )
        return region.copy(
            rings = region.rings.map { ring -> com.sideroca.shinian.core.flow.FlowRing(ring.points.map(::scalePoint)) },
            sourceStroke = region.sourceStroke?.map(::scalePoint),
            anchors = region.anchors.map {
                it.copy(x = bb.left + (it.x - bb.left) * sx, y = bb.top + (it.y - bb.top) * sy)
            },
            markers = region.markers.map {
                it.copy(x = bb.left + (it.x - bb.left) * sx, y = bb.top + (it.y - bb.top) * sy)
            },
            start = region.start?.let(::scalePoint),
            end = region.end?.let(::scalePoint),
            flowFrame = region.flowFrame?.let { ff ->
                ff.copy(
                    originX = bb.left + (ff.originX - bb.left) * sx,
                    originY = bb.top + (ff.originY - bb.top) * sy,
                    ribbonCenterline = ff.ribbonCenterline.map(::scalePoint)
                )
            }
        )
    }

    private fun pageBaseLineHeightSafe(): Float =
        editorSession?.currentRenderedPage()?.baseLineHeight ?: 13f

    fun cancelFlowRegionDrawMode() {
        val hadPending = pendingFlowRegion != null
        if (!flowDrawModeActive && !hadPending) return
        flowDrawModeActive = false
        flowDrawStartX = -1f; flowDrawStartY = -1f; flowDrawCurX = -1f; flowDrawCurY = -1f
        clearPendingFlowRegionState()
        invalidate()
    }

    private fun finishFlowRegionDraw() {
        val s = editorSession ?: return
        val x0 = minOf(flowDrawStartX, flowDrawCurX)
        val x1 = maxOf(flowDrawStartX, flowDrawCurX)
        val y0 = minOf(flowDrawStartY, flowDrawCurY).coerceAtLeast(0f)
        val y1 = maxOf(flowDrawStartY, flowDrawCurY).coerceAtLeast(0f)
        flowDrawModeActive = false
        flowDrawStartX = -1f; flowDrawStartY = -1f; flowDrawCurX = -1f; flowDrawCurY = -1f
        if (x1 - x0 < 24f * density || y1 - y0 < 16f * density) {
            invalidate()
            return
        }
        val cw = contentWidthPx()
        val page = s.pageIndex
        val nextOrder = (s.article.flowRegions.filter { it.pageIndex == page }.maxOfOrNull { it.order } ?: 0) + 1
        val id = "flow_${System.currentTimeMillis().toString(36)}_${nextOrder}"
        val raw = listOf(
            com.sideroca.shinian.core.flow.FlowPoint(x0, y0),
            com.sideroca.shinian.core.flow.FlowPoint(x1, y0),
            com.sideroca.shinian.core.flow.FlowPoint(x1, y1),
            com.sideroca.shinian.core.flow.FlowPoint(x0, y1)
        )
        val correction = com.sideroca.shinian.core.flow.FlowRegionCorrection.createFromStroke(
            id = id, pageIndex = page, order = nextOrder, sourceStroke = raw,
            mode = flowDrawCorrectionMode,
            options = com.sideroca.shinian.core.flow.SketchCorrectionOptions(),
            referenceWidth = cw, closed = true
        )
        val region = correction?.region
        if (region != null) {
            // 先进入 ✔/✘ 待确认预览态：确认前不改 Article/排版/归属/撤销。
            setPendingFlowRegion(region, raw, flowDrawCorrectionMode)
            try {
                android.widget.Toast.makeText(context, "已画出区域：点 ✔ 使用 或 ✘ 取消", android.widget.Toast.LENGTH_SHORT).show()
            } catch (_: Throwable) {}
        } else {
            invalidate()
        }
    }

    private fun buildPolylinePath(
        points: List<com.sideroca.shinian.core.flow.FlowPoint>,
        scale: Float,
        closed: Boolean
    ): Path {
        val path = Path()
        if (points.isEmpty()) return path
        for ((i, pt) in points.withIndex()) {
            val x = pt.x * scale; val y = pt.y
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        if (closed) path.close()
        return path
    }

    private fun buildFlowRegionPath(
        region: com.sideroca.shinian.core.flow.FlowRegion,
        cw: Float
    ): Path {
        val scale = cw / region.referenceWidth.coerceAtLeast(1f)
        val path = Path()
        path.fillType = Path.FillType.EVEN_ODD
        for (ring in region.rings) {
            val pts = ring.points
            if (pts.size < 3) continue
            for ((i, pt) in pts.withIndex()) {
                val x = pt.x * scale; val y = pt.y
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
        }
        return path
    }

    /** 当前页 flow 区域轮廓 Path 缓存：只在文章/页/内容宽度变化时重建，避免每帧 new Path。 */
    private fun flowOverlayRegionsFor(s: EditorSession): List<FlowOverlayRegion> {
        val cw = contentWidthPx()
        val w = cw.toInt()
        if (flowOverlayCacheArticle === s.article && flowOverlayCachePage == s.pageIndex && flowOverlayCacheWidth == w) {
            return flowOverlayCache
        }
        val out = ArrayList<FlowOverlayRegion>()
        for (r in s.article.flowRegions) {
            if (r.pageIndex != s.pageIndex) continue
            out.add(FlowOverlayRegion(r, buildFlowRegionPath(r, cw)))
        }
        flowOverlayCacheArticle = s.article
        flowOverlayCachePage = s.pageIndex
        flowOverlayCacheWidth = w
        flowOverlayCache = out
        return out
    }

    private fun ensurePendingFlowPaths(cw: Float) {
        val r = pendingFlowRegion ?: return
        if (pendingFlowRegionPath != null && pendingFlowPathWidth == cw) return
        pendingFlowRegionPath = buildFlowRegionPath(r, cw)
        val raw = pendingFlowRawStroke
        pendingFlowRawPath = if (raw != null && raw.size >= 3 &&
            pendingFlowRawMode != com.sideroca.shinian.core.flow.SketchCorrectionMode.RAW
        ) {
            val scale = cw / r.referenceWidth.coerceAtLeast(1f)
            buildPolylinePath(raw, scale, true)
        } else null
        pendingFlowPathWidth = cw
    }

    /** 纠正档预览 Path 缓存：同一批点/同一模式不重复算 SketchCorrection。 */
    private fun correctedPreviewPath(
        rawPts: List<com.sideroca.shinian.core.flow.FlowPoint>,
        mode: com.sideroca.shinian.core.flow.SketchCorrectionMode
    ): Path? {
        if (rawPts.size < 3 || mode == com.sideroca.shinian.core.flow.SketchCorrectionMode.RAW) return null
        val key = buildString {
            append(mode.name)
            for (p in rawPts) {
                append('|'); append(p.x); append(','); append(p.y)
            }
        }
        if (key == previewCorrectionKey) return previewCorrectionPath
        val res = com.sideroca.shinian.core.flow.SketchCorrection.correct(rawPts, mode) ?: return null
        val ring = res.components.firstOrNull()?.outer?.points ?: return null
        if (ring.size < 3) return null
        val path = buildPolylinePath(ring, 1f, true)
        previewCorrectionKey = key
        previewCorrectionPath = path
        return path
    }

    private fun drawFlowDrawOverlay(canvas: Canvas) {
        val s = editorSession ?: return
        val interactive = flowDrawModeActive || flowPolygonDrawModeActive || flowAnchorPlaceModeActive ||
            flowEditModeActive || pendingFlowRegion != null || (flowPickRegionId != null && flowPickKind > 0)
        val showIdleOutlines = !interactive &&
            !flowOutlinePersistentHidden() && s.pageIndex !in flowOutlineTempHiddenPages
        if (!interactive && !showIdleOutlines) return
        val d = density
        val cw = contentWidthPx()
        val regions = flowOverlayRegionsFor(s)
        canvas.save()
        canvas.translate(paddingLeft.toFloat(), paddingTop.toFloat())
        // 已有区域轮廓：常态若隐若现（低透明度细线）；画图/编辑/待确认时更明显。
        if (interactive || showIdleOutlines) {
            val paint = if (interactive) flowDrawStroke else flowIdleStroke
            paint.color = accentColor
            paint.alpha = if (interactive) 130 else 56
            for (item in regions) {
                if (!item.path.isEmpty) canvas.drawPath(item.path, paint)
            }
            val hi = flowHighlightRegionId
            if (hi != null) {
                regions.firstOrNull { it.region.id == hi }?.let { item ->
                    if (!item.path.isEmpty) {
                        flowDrawStroke.color = accentColor
                        flowDrawStroke.alpha = 210
                        canvas.drawPath(item.path, flowDrawStroke)
                    }
                }
            }
        }
        // 进行中的矩形拖动 + 纠正预览
        if (flowDrawModeActive && flowDrawStartX >= 0f) {
            val l = minOf(flowDrawStartX, flowDrawCurX)
            val t = minOf(flowDrawStartY, flowDrawCurY)
            val r = maxOf(flowDrawStartX, flowDrawCurX)
            val b = maxOf(flowDrawStartY, flowDrawCurY)
            flowDrawFill.color = (accentColor and 0x00FFFFFF) or 0x22000000
            flowDrawFill.alpha = 50
            flowDrawStroke.color = accentColor
            flowDrawStroke.alpha = 255
            canvas.drawRect(l, t, r, b, flowDrawFill)
            canvas.drawRect(l, t, r, b, flowDrawStroke)
            if (flowDrawCorrectionMode != com.sideroca.shinian.core.flow.SketchCorrectionMode.RAW) {
                val raw = listOf(
                    com.sideroca.shinian.core.flow.FlowPoint(l, t),
                    com.sideroca.shinian.core.flow.FlowPoint(r, t),
                    com.sideroca.shinian.core.flow.FlowPoint(r, b),
                    com.sideroca.shinian.core.flow.FlowPoint(l, b)
                )
                correctedPreviewPath(raw, flowDrawCorrectionMode)?.let { path ->
                    flowDrawFill.alpha = 65
                    canvas.drawPath(path, flowDrawFill)
                    flowDrawStroke.alpha = 255
                    canvas.drawPath(path, flowDrawStroke)
                }
            }
        }
        // 多边形点按中
        if (flowPolygonDrawModeActive && flowPolyPoints.isNotEmpty()) {
            val path = flowPolyPreviewPath
                ?: buildPolylinePath(flowPolyPoints, 1f, false).also { flowPolyPreviewPath = it }
            flowDrawStroke.color = accentColor
            flowDrawStroke.alpha = 220
            canvas.drawPath(path, flowDrawStroke)
            flowDrawFill.color = (accentColor and 0x00FFFFFF) or 0x22000000
            flowDrawFill.alpha = 70
            for (pt in flowPolyPoints) canvas.drawCircle(pt.x, pt.y, 5f * d, flowDrawFill)
            if (flowPolyPoints.size >= 3) {
                correctedPreviewPath(flowPolyPoints, flowPolyCorrectionMode)?.let { cp ->
                    flowDrawFill.alpha = 65
                    canvas.drawPath(cp, flowDrawFill)
                    flowDrawStroke.alpha = 255
                    canvas.drawPath(cp, flowDrawStroke)
                }
            }
        }
        // 待确认区域预览（仅 Overlay 绘制，尚未写入 Article）
        val pending = pendingFlowRegion
        if (pending != null) {
            ensurePendingFlowPaths(cw)
            val path = pendingFlowRegionPath
            if (path != null) {
                flowDrawFill.color = (accentColor and 0x00FFFFFF) or 0x22000000
                flowDrawFill.alpha = 48
                canvas.drawPath(path, flowDrawFill)
                flowDrawStroke.color = accentColor
                flowDrawStroke.alpha = 245
                canvas.drawPath(path, flowDrawStroke)
                var totalPts = 0
                for (ring in pending.rings) totalPts += ring.points.size
                if (totalPts <= 128) {
                    flowDrawFill.alpha = 210
                    val scale = cw / pending.referenceWidth.coerceAtLeast(1f)
                    for (ring in pending.rings) for (pt in ring.points) {
                        canvas.drawCircle(pt.x * scale, pt.y, 3f * d, flowDrawFill)
                    }
                }
            }
            pendingFlowRawPath?.let { rawPath ->
                flowDrawRawStroke.color = accentColor
                flowDrawRawStroke.alpha = 110
                canvas.drawPath(rawPath, flowDrawRawStroke)
            }
        }
        // 已有区域编辑模式：顶点/锚点手柄；拖区域内部时用缓存路径平移预览
        if (flowEditModeActive) {
            val fp = s.currentFlowPage()
            if (fp != null) {
                if (flowEditKind == 3 && flowEditRegionId != null) {
                    val item = regions.firstOrNull { it.region.id == flowEditRegionId }
                    if (item != null) {
                        val dx = flowEditCurX - flowEditDownX
                        val dy = flowEditCurY - flowEditDownY
                        flowDrawStroke.color = accentColor
                        flowDrawStroke.alpha = 255
                        canvas.save()
                        canvas.translate(dx, dy)
                        canvas.drawPath(item.path, flowDrawStroke)
                        canvas.restore()
                    }
                } else if (flowEditKind == 4 && flowEditRegionId != null) {
                    val item = regions.firstOrNull { it.region.id == flowEditRegionId }
                    val bb = item?.let { com.sideroca.shinian.core.flow.FlowRegionGeometry.bounds(it.region) }
                    if (item != null && bb != null) {
                        val (sx, sy) = flowScaleFactors(item.region, cw)
                        if (sx.isFinite() && sy.isFinite() && sx > 0.02f && sy > 0.02f) {
                            val scale = cw / item.region.referenceWidth.coerceAtLeast(1f)
                            flowDrawStroke.color = accentColor
                            flowDrawStroke.alpha = 255
                            canvas.save()
                            canvas.scale(sx, sy, bb.left * scale, bb.top)
                            canvas.drawPath(item.path, flowDrawStroke)
                            canvas.restore()
                        }
                    }
                }
                // 每个区域右下角缩放手柄（圆形 + ↘）
                for (item in regions) {
                    val bb = com.sideroca.shinian.core.flow.FlowRegionGeometry.bounds(item.region) ?: continue
                    val scale = cw / item.region.referenceWidth.coerceAtLeast(1f)
                    val hx = bb.right * scale + 16f * d
                    val hy = bb.bottom + 16f * d
                    flowDrawFill.color = accentColor
                    flowDrawFill.alpha = 255
                    flowDrawStroke.color = accentColor
                    flowDrawStroke.alpha = 255
                    canvas.drawCircle(hx, hy, 8f * d, flowDrawFill)
                    canvas.drawCircle(hx, hy, 8f * d, flowDrawStroke)
                    flowOverlayText.color = 0xFFFFFFFF.toInt()
                    canvas.drawText("↘", hx, hy + 3.5f * d, flowOverlayText)
                }
                for (item in regions) {
                    val r = item.region
                    if (r.hiddenVertices) continue
                    val scale = cw / r.referenceWidth.coerceAtLeast(1f)
                    for (ring in r.rings) for (pt in ring.points) {
                        val px = pt.x * scale; val py = pt.y
                        flowDrawFill.color = (accentColor and 0x00FFFFFF) or 0x22000000
                        flowDrawFill.alpha = 200
                        flowDrawStroke.color = accentColor
                        flowDrawStroke.alpha = 255
                        canvas.drawRect(px - 5f * d, py - 5f * d, px + 5f * d, py + 5f * d, flowDrawFill)
                        canvas.drawRect(px - 5f * d, py - 5f * d, px + 5f * d, py + 5f * d, flowDrawStroke)
                    }
                }
                if (flowEditRegionId != null && (flowEditKind == 1 || flowEditKind == 2 || flowEditKind == 4)) {
                    flowDrawFill.color = (accentColor and 0x00FFFFFF) or 0x22000000
                    flowDrawFill.alpha = 230
                    flowDrawStroke.color = accentColor
                    flowDrawStroke.alpha = 255
                    canvas.drawCircle(flowEditCurX, flowEditCurY, 7f * d, flowDrawFill)
                    canvas.drawCircle(flowEditCurX, flowEditCurY, 7f * d, flowDrawStroke)
                }
            }
        }
        // 起点/终点 + 数字 Markers（独立语义；与锚点用不同颜色/徽标区分）
        if (interactive || showIdleOutlines) {
            for (item in regions) {
                val r = item.region
                val scale = cw / r.referenceWidth.coerceAtLeast(1f)
                r.start?.let { sp ->
                    val sx = sp.x * scale; val sy = sp.y
                    val oldColor = flowDrawFill.color
                    flowDrawFill.color = 0xFF2E9D57.toInt(); flowDrawFill.alpha = 235
                    flowDrawStroke.color = 0xFFFFFFFF.toInt(); flowDrawStroke.alpha = 255
                    canvas.drawCircle(sx, sy, 9f * d, flowDrawFill)
                    canvas.drawCircle(sx, sy, 9f * d, flowDrawStroke)
                    flowOverlayText.color = 0xFFFFFFFF.toInt()
                    canvas.drawText("起", sx, sy + 3.5f * d, flowOverlayText)
                    flowDrawFill.color = oldColor
                }
                r.end?.let { ep ->
                    val ex = ep.x * scale; val ey = ep.y
                    flowDrawFill.color = 0xFFD14343.toInt(); flowDrawFill.alpha = 235
                    flowDrawStroke.color = 0xFFFFFFFF.toInt(); flowDrawStroke.alpha = 255
                    canvas.drawCircle(ex, ey, 9f * d, flowDrawFill)
                    canvas.drawCircle(ex, ey, 9f * d, flowDrawStroke)
                    flowOverlayText.color = 0xFFFFFFFF.toInt()
                    canvas.drawText("终", ex, ey + 3.5f * d, flowOverlayText)
                }
                for (m in r.markers) {
                    val mx = m.x * scale; val my = m.y
                    flowDrawFill.color = 0xFF2B6FD6.toInt(); flowDrawFill.alpha = 235
                    flowDrawStroke.color = 0xFFFFFFFF.toInt(); flowDrawStroke.alpha = 255
                    canvas.drawCircle(mx, my, 8f * d, flowDrawFill)
                    canvas.drawCircle(mx, my, 8f * d, flowDrawStroke)
                    flowOverlayText.color = 0xFFFFFFFF.toInt()
                    canvas.drawText(m.number.toString(), mx, my + 3.2f * d, flowOverlayText)
                }
            }
        }
        // 锚点编号（画区/锚点/编辑模式下显示；常态隐身轮廓只画高亮锚点，避免打扰正文）
        val showAllAnchors = flowDrawModeActive || flowPolygonDrawModeActive || flowAnchorPlaceModeActive || flowEditModeActive
        if (showAllAnchors || flowHighlightAnchorId != null) {
            for (item in regions) {
                val r = item.region
                val scale = cw / r.referenceWidth.coerceAtLeast(1f)
                for (a in r.anchors) {
                    val highlighted = r.id == flowHighlightRegionId && a.id == flowHighlightAnchorId
                    if (!showAllAnchors && !highlighted) continue
                    val ax = a.x * scale; val ay = a.y
                    flowDrawFill.color = (accentColor and 0x00FFFFFF) or 0x22000000
                    flowDrawFill.alpha = 210
                    flowDrawStroke.color = accentColor
                    flowDrawStroke.alpha = 255
                    val radius = if (highlighted) 9f * d else 6f * d
                    canvas.drawCircle(ax, ay, radius, flowDrawFill)
                    canvas.drawCircle(ax, ay, radius, flowDrawStroke)
                    if (highlighted) {
                        flowDrawStroke.alpha = 140
                        canvas.drawCircle(ax, ay, 14f * d, flowDrawStroke)
                    }
                    flowDiagText.color = accentColor
                    canvas.drawText(a.order.toString(), ax + 8f * d, ay + 4f * d, flowDiagText)
                }
            }
        }
        // 单点拾取模式提示（起点/终点/marker）：高亮目标区域
        val pickRid = flowPickRegionId
        if (pickRid != null && flowPickKind > 0) {
            regions.firstOrNull { it.region.id == pickRid }?.let { item ->
                if (!item.path.isEmpty) {
                    flowDrawStroke.color = accentColor
                    flowDrawStroke.alpha = 230
                    canvas.drawPath(item.path, flowDrawStroke)
                }
            }
        }
        canvas.restore()
    }

    private fun drawFlowDiagnostics(canvas: Canvas, p: PageLayoutResult) {
        val fp = editorSession?.flowPageFor(p) ?: return
        val errors = fp.flow.anchorErrors
        val hasPending = fp.flow.pending.isNotEmpty() || fp.flow.overflow
        val conflicts = fp.mediaConflicts
        if (errors.isEmpty() && !hasPending && conflicts.isEmpty()) return
        val cw = contentWidthPx()
        // 锚点错误区域红框
        val errIds = errors.mapNotNull { msg ->
            val prefix = msg.substringBefore(':', "")
            prefix.takeIf { id -> fp.regions.any { it.id == id } }
        }.toSet()
        val cached = editorSession?.let { flowOverlayRegionsFor(it) }.orEmpty()
        for (r in fp.regions) {
            if (r.id !in errIds) continue
            val cachedPath = cached.firstOrNull { it.region.id == r.id }?.path
            if (cachedPath != null && !cachedPath.isEmpty) {
                drawPathOn(canvas, cachedPath)
            } else {
                val scale = cw / r.referenceWidth.coerceAtLeast(1f)
                for (ring in r.rings) {
                    val path = buildPolylinePath(ring.points, scale, true)
                    drawPathOn(canvas, path)
                }
            }
        }
        for (c in conflicts) {
            val pm = p.media.firstOrNull { it.blockId == c.blockId } ?: continue
            val occ = MediaGeometry.occupancyBox(pm.placement)
            canvas.drawRect(occ.left - 1f, occ.top - 1f, occ.right + 1f, occ.bottom + 1f, flowDiagPaint)
        }
        val msg = buildString {
            if (errors.isNotEmpty()) append(errors.first())
            if (hasPending) {
                if (isNotEmpty()) append("；")
                val pendingChars = fp.flow.pending.sumOf { (it.end - it.start).coerceAtLeast(0) }
                if (pendingChars > 0) append("区域已满：${pendingChars} 字未显示（可缩小字号或放大区域）")
                else append("区域已满：有文字未显示（可缩小字号或放大区域）")
            }
            if (conflicts.isNotEmpty()) {
                if (isNotEmpty()) append("；")
                append("媒体与手画区域重叠（${conflicts.size} 处，文字不自动移动）")
            }
        }
        val top = fp.regions.minOfOrNull { it.bounds?.top ?: Float.MAX_VALUE }?.takeIf { it < Float.MAX_VALUE } ?: 0f
        canvas.drawText(msg.take(48), 8f * density, (top - 4f * density).coerceAtLeast(13f * density), flowDiagText)
    }

    private fun drawPathOn(canvas: Canvas, path: android.graphics.Path) {
        canvas.drawPath(path, flowDiagPaint)
    }

    /** 仅供 Robolectric/纯测试读取当前 View 实际排版结果（与绘制同一份）。 */
    internal fun debugPageForTest(): PageLayoutResult? = buildPageIfNeeded()

    private fun buildPageIfNeeded(): PageLayoutResult? {
        val s = editorSession ?: return null
        val w = contentWidthPx()
        if (w <= 1f) return null
        val cur = page
        if (cur != null && layoutWidth == w.toInt()) {
            if (layoutArticle === s.article) return cur
            if (previewMediaId != null) {
                // 拖动/缩放媒体时按 ~30fps 实时重排文字（见 updateMediaGesturePreview），
                // 同时每帧用 previewMediaPlacements 替换媒体矩形，保证实时视频/图片层不落后。
                val base = previewPage ?: cur
                return com.sideroca.shinian.core.layout.PageLayoutResult(
                    pageIndex = base.pageIndex,
                    config = base.config,
                    regions = base.regions,
                    streams = base.streams,
                    media = base.media.map { pm ->
                        val pv = previewMediaPlacements[pm.blockId]
                        if (pv != null) pm.copy(placement = pv) else pm
                    },
                    issues = base.issues,
                    baseMetrics = base.baseMetrics
                )
            }
        }
        val p = s.layout(configFor(w), measurer)
        try {
            val oldWidth = layoutWidth
            val oldPage = page?.pageIndex ?: -1
            val articleChanged = layoutArticle != null && layoutArticle !== s.article
            if (articleChanged && oldWidth == w.toInt() && oldPage == p.pageIndex) {
                val style = com.sideroca.shinian.Settings.regionGrowStyle()
                val flowNow = editorSession?.flowPageFor(p) != null ||
                    (page != null && editorSession?.flowPageFor(page) != null)
                if (style.enabled && !flowNow) {
                    val oldHoriz = prevRegionsSnapshot.filter {
                        com.sideroca.shinian.core.layout.RegionGrowHint.isHorizontalRegion(it, p.config.contentWidth)
                    }
                    val newHoriz = p.regions.filter {
                        com.sideroca.shinian.core.layout.RegionGrowHint.isHorizontalRegion(it, p.config.contentWidth)
                    }
                    val now = android.os.SystemClock.uptimeMillis()
                    for (r in newHoriz) {
                        val existed = oldHoriz.any { o ->
                            kotlin.math.abs(o.x0 - r.x0) < 1f && kotlin.math.abs(o.x1 - r.x1) < 1f &&
                                kotlin.math.abs(o.y0 - r.y0) < 1f &&
                                (kotlin.math.abs(o.y1 - r.y1) < 1f || (o.y1 > 1e7f && r.y1 > 1e7f))
                        }
                        if (!existed) {
                            val rect = com.sideroca.shinian.core.layout.RegionGrowHint.frameRect(
                                r, p.config.contentWidth, density, style
                            )
                            if (rect.width > 1f && rect.height > 1f) {
                                activeRegionHints.add(ActiveRegionHint(rect, style, now))
                            }
                        }
                    }
                    if (activeRegionHints.isNotEmpty()) postInvalidateOnAnimation()
                }
            }
            prevRegionsSnapshot = p.regions
        } catch (_: Throwable) {}
        page = p
        layoutWidth = w.toInt()
        layoutArticle = s.article
        return p
    }

    private fun pageContentHeight(p: PageLayoutResult): Float {
        var bottom = 0f
        for (s in p.streams) {
            for (l in s.lines) if (l.bottom > bottom) bottom = l.bottom
            s.pendingMinY?.let { if (it > bottom) bottom = it }
        }
        for (m in p.media) {
            val b = m.placement.y + m.placement.occupancyHeight
            if (b > bottom) bottom = b
        }
        // flow 页：空区域/ghost/延长段即使没有 LineBox 也要撑开页面高度，保证区域可点
        val fp = editorSession?.flowPageFor(p)
        if (fp != null) {
            for (l in fp.flow.lines) {
                val b = l.y + l.height
                if (b > bottom) bottom = b
            }
            for (r in fp.regions) {
                r.bounds?.let { rb ->
                    val eb = max(rb.bottom, fp.flow.extensions[r.id]?.extendedBottom ?: rb.bottom)
                    if (eb > bottom) bottom = eb
                }
            }
            if (fp.flow.anchorErrors.isNotEmpty() || fp.flow.pending.isNotEmpty() || fp.mediaConflicts.isNotEmpty()) {
                bottom += 22f * density
            }
        }
        return max(bottom, p.baseLineHeight)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val wMode = MeasureSpec.getMode(widthMeasureSpec)
        val finalW = if (wMode == MeasureSpec.UNSPECIFIED) resources.displayMetrics.widthPixels
        else MeasureSpec.getSize(widthMeasureSpec)
        val p = buildPageIfNeeded()
        val contentH = if (p != null) pageContentHeight(p) else baseFontPx * 1.4f
        val desiredH = (paddingTop + paddingBottom + contentH + 0.5f).toInt()
            .coerceAtLeast(minimumHeight).coerceAtLeast(1)
        val finalH = resolveSize(desiredH, heightMeasureSpec)
        setMeasuredDimension(finalW, finalH)
    }

    private fun theme(): EditorRenderTheme {
        val cached = cachedTheme
        val base = if (cached != null &&
            cached.baseFontPx == baseFontPx &&
            cached.lineSpacingMultiplier == lineSpacingMultiplier &&
            cached.lineSpacingExtraPx == lineSpacingExtraPx &&
            cached.textColor == textColor &&
            cached.paperColor == paperColor &&
            cached.caretColor == caretColor &&
            cached.accentColor == accentColor &&
            cached.mediaPlaceholderColor == mediaPlaceholderColor &&
            cached.baseTypeface === baseTypeface
        ) {
            cached
        } else buildTheme().also { cachedTheme = it }
        val ap = autoPaperRenderSpec()
        return if (ap === base.autoPaper) base else base.copy(autoPaper = ap)
    }

    private fun buildTheme() = EditorRenderTheme(
        baseFontPx = baseFontPx,
        lineSpacingMultiplier = lineSpacingMultiplier,
        lineSpacingExtraPx = lineSpacingExtraPx,
        density = density,
        textColor = textColor,
        paperColor = paperColor,
        caretColor = caretColor,
        accentColor = accentColor,
        mediaPlaceholderColor = mediaPlaceholderColor,
        baseTypeface = baseTypeface,
        typefaceProvider = { key -> typefaceFor(key) },
        caretDrawable = cursorDrawableNow(),
        caretHotspot = if (cursorStyleNow() == "torch") 0.5f else 0f,
        strikeWidthDp = try { Settings.strikeWidthDp() } catch (_: Throwable) { 1.1f },
        strikePosPct = try { Settings.strikePosPct() } catch (_: Throwable) { 0 },
        strikeColor = try { Settings.strikeColor() } catch (_: Throwable) { 0 },
        shadowRadiusDp = try { Settings.shadowRadiusDp() } catch (_: Throwable) { 5f },
        shadowDxDp = try { Settings.shadowDxDp() } catch (_: Throwable) { 0f },
        shadowDyDp = try { Settings.shadowDyDp() } catch (_: Throwable) { 2f },
        shadowColor = try { Settings.shadowColor() } catch (_: Throwable) { 0xFF000000.toInt() },
        shadowAlphaPct = try { Settings.shadowAlpha() } catch (_: Throwable) { 60 },
        audioBarColors = try {
            AudioBarColorResolver.resolve(Settings.audioBarSpec(), accentColor, paperColor, textColor)
        } catch (_: Throwable) {
            AudioBarColorResolver.resolve(UiAudioBarSpec.DEFAULT, accentColor, paperColor, textColor)
        },
        autoPaper = autoPaperRenderSpec(),
        quoteBarWidthDp = try { Settings.quoteBarWidthDp() } catch (_: Throwable) { 3f },
        quoteGapDp = try { Settings.quoteGapDp() } catch (_: Throwable) { 8f },
        quoteBarColor = try { Settings.quoteBarColor() } catch (_: Throwable) { 0 },
        quoteTextAlphaPct = try { Settings.quoteTextAlphaPct() } catch (_: Throwable) { 100 },
        foldChipAlphaPct = try { Settings.foldChipAlphaPct() } catch (_: Throwable) { 100 }
    )

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (drawPaperBackground) {
            canvas.drawColor(paperSurfaceFill ?: paperColor)
            val bmp = paperSurfaceBitmap
            if (bmp != null && !bmp.isRecycled && width > 0 && height > 0) {
                val paint = paperSurfacePaint ?: android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG).also { paperSurfacePaint = it }
                val k = maxOf(width.toFloat() / bmp.width.coerceAtLeast(1), height.toFloat() / bmp.height.coerceAtLeast(1))
                val dw = bmp.width * k
                val dh = bmp.height * k
                val left = (width - dw) / 2f
                val top = (height - dh) / 2f
                canvas.drawBitmap(bmp, null, android.graphics.RectF(left, top, left + dw, top + dh), paint)
            }
        }
        val p = buildPageIfNeeded() ?: return
        val s = editorSession ?: return
        var appearLayer = false
        if (appearStartMs > 0L) {
            val elapsed = android.os.SystemClock.uptimeMillis() - appearStartMs
            if (elapsed < 360L) {
                val t = (elapsed / 360f).coerceIn(0f, 1f)
                val eased = 1f - (1f - t) * (1f - t)
                val a = (eased * 255f).toInt().coerceIn(0, 255)
                if (a < 255) {
                    val save = canvas.saveLayerAlpha(0f, 0f, width.toFloat(), height.toFloat(), a)
                    appearLayer = true
                    postInvalidateOnAnimation()
                    canvas.save()
                    canvas.translate(paddingLeft.toFloat(), paddingTop.toFloat() + (1f - eased) * 6f * density)
                    // ... draw below uses common tail; use flag to restore layer
                    pageRenderer.draw(
                        canvas = canvas,
                        article = s.article,
                        page = p,
                        session = s,
                        theme = theme(),
                        composingText = composingText,
                        caretVisible = caretVisible,
                        isFocused = isFocused,
                        mediaBitmapProvider = mediaBitmapProvider,
                        inlineObjectBitmapProvider = inlineObjectBitmapProvider,
                        inlineObjectFillProvider = inlineObjectFillProvider,
                        skipMediaIds = run {
                            val id = previewMediaId
                            if (id != null) {
                                val blk = s.article.blocks[id]
                                if (blk is MediaBlock && (blk.kind == MediaKind.VIDEO || blk.kind == MediaKind.GIF)) setOf(id) else emptySet()
                            } else emptySet()
                        },
                        drawAssist = false,
                        searchHighlight = searchHighlightMatch,
                        searchHighlightColor = searchHighlightColor
                    )
                    canvas.restore()
                    canvas.restoreToCount(save)
                    return
                } else {
                    appearStartMs = 0L
                }
            } else {
                appearStartMs = 0L
            }
        }
        val th = theme()
        val skipIds = run {
            val id = previewMediaId
            if (id != null) {
                val blk = s.article.blocks[id]
                if (blk is MediaBlock && (blk.kind == MediaKind.VIDEO || blk.kind == MediaKind.GIF)) setOf(id) else emptySet()
            } else emptySet()
        }
        // 媒体拖动实时预览时直接绘制（避免每帧录制 Picture）；其余情况录制/复用全分辨率矢量静态层。
        val canCachePicture = !pictureCacheDisabled && previewMediaId == null && width > 0 && height > 0
        if (canCachePicture) {
            val selKey: Any? = if (s.hasSelection()) {
                Pair(s.selectionAnchor, s.caret)
            } else null
            val hit = pageContentPicture != null &&
                picturePage === p && pictureArticle === s.article &&
                pictureTheme == th && pictureSelectionKey == selKey &&
                pictureSearchMatch == searchHighlightMatch && pictureSearchColor == searchHighlightColor &&
                pictureSkipMediaIds == skipIds &&
                pictureWidth == width && pictureHeight == height
            if (!hit) {
                val pic = pageContentPicture ?: android.graphics.Picture()
                val rec = pic.beginRecording(width, height)
                rec.save()
                rec.translate(paddingLeft.toFloat(), paddingTop.toFloat())
                pageRenderer.draw(
                    canvas = rec,
                    article = s.article,
                    page = p,
                    session = s,
                    theme = th,
                    composingText = "",
                    caretVisible = false,
                    isFocused = false,
                    mediaBitmapProvider = mediaBitmapProvider,
                    inlineObjectBitmapProvider = inlineObjectBitmapProvider,
                    inlineObjectFillProvider = inlineObjectFillProvider,
                    skipMediaIds = skipIds,
                    drawAssist = false,
                    searchHighlight = searchHighlightMatch,
                    searchHighlightColor = searchHighlightColor
                )
                rec.restore()
                pic.endRecording()
                pageContentPicture = pic
                picturePage = p
                pictureArticle = s.article
                pictureTheme = th
                pictureSelectionKey = selKey
                pictureSearchMatch = searchHighlightMatch
                pictureSearchColor = searchHighlightColor
                pictureSkipMediaIds = skipIds
                pictureWidth = width
                pictureHeight = height
                if (EditorPerfCounters.enabled) EditorPerfCounters.pictureCacheMisses++
            } else if (EditorPerfCounters.enabled) {
                EditorPerfCounters.pictureCacheHits++
            }
            canvas.drawPicture(pageContentPicture!!)
            canvas.save()
            canvas.translate(paddingLeft.toFloat(), paddingTop.toFloat())
            drawRegionHints(canvas)
            drawFlowDiagnostics(canvas, p)
            canvas.restore()
        } else {
            canvas.save()
            canvas.translate(paddingLeft.toFloat(), paddingTop.toFloat())
            pageRenderer.draw(
                canvas = canvas,
                article = s.article,
                page = p,
                session = s,
                theme = th,
                composingText = composingText,
                caretVisible = caretVisible,
                isFocused = isFocused,
                mediaBitmapProvider = mediaBitmapProvider,
                inlineObjectBitmapProvider = inlineObjectBitmapProvider,
                inlineObjectFillProvider = inlineObjectFillProvider,
                skipMediaIds = skipIds,
                drawAssist = false,
                searchHighlight = searchHighlightMatch,
                searchHighlightColor = searchHighlightColor
            )
            drawRegionHints(canvas)
            drawFlowDiagnostics(canvas, p)
            canvas.restore()
        }
        drawFlowDrawOverlay(canvas)
    }

    /** 区域框“应用”时立刻在当前页所有文字区域上播放一次预览（含媒体旁侧区域），不再等下一次新区域诞生。 */
    fun previewRegionHints() {
        val p = buildPageIfNeeded() ?: return
        val style = com.sideroca.shinian.Settings.regionGrowStyle()
        if (!style.enabled) return
        activeRegionHints.clear()
        val now = android.os.SystemClock.uptimeMillis()
        var added = 0
        for (r in p.regions) {
            if (r.caretOnly || r.width <= 1f || r.height <= 1f) continue
            val rect = com.sideroca.shinian.core.layout.RegionGrowHint.frameRect(
                r, p.config.contentWidth, density, style
            )
            if (rect.width > 1f && rect.height > 1f) {
                activeRegionHints.add(ActiveRegionHint(rect, style, now))
                added++
                if (added >= 6) break
            }
        }
        if (activeRegionHints.isNotEmpty()) {
            postInvalidateOnAnimation()
        }
    }

    private fun drawRegionHints(canvas: Canvas) {
        if (activeRegionHints.isEmpty()) return
        val now = android.os.SystemClock.uptimeMillis()
        var needMore = false
        val it = activeRegionHints.iterator()
        while (it.hasNext()) {
            val h = it.next()
            val style = h.style
            val dur = style.durationMs.coerceAtLeast(1)
            val fade = style.fadeOutMs.coerceAtLeast(0)
            val elapsed = now - h.startMs
            if (elapsed >= dur + fade) {
                it.remove()
                continue
            }
            val raw = (elapsed.toFloat() / dur).coerceIn(0f, 1f)
            val eased = if (style.mode == "fade") raw else 1f - (1f - raw) * (1f - raw)
            val alpha = if (elapsed <= dur) 1f else {
                val ft = if (fade <= 0) 1f else ((elapsed - dur).toFloat() / fade).coerceIn(0f, 1f)
                1f - ft
            }
            val bmp = loadRegionHintImage(style.imagePath)
            regionGrowRenderer.draw(canvas, h.rect, style, eased, alpha, density, accentColor, bmp)
            needMore = true
        }
        if (needMore) postInvalidateOnAnimation()
    }

    private fun loadRegionHintImage(path: String): android.graphics.Bitmap? {
        if (path.isBlank()) return null
        if (path == regionHintImagePath) return regionHintImage
        regionHintImagePath = path
        regionHintImage = try {
            val f = java.io.File(path).let { if (it.isAbsolute) it else java.io.File(context.filesDir, path) }
            if (f.exists() && f.length() > 0) android.graphics.BitmapFactory.decodeFile(f.absolutePath) else null
        } catch (_: Throwable) { null }
        return regionHintImage
    }

    /** 进入媒体移动模式：下一次按住该媒体拖动可自由改位置（一次拖动一次撤销）。 */
    fun startMediaMove(blockId: BlockId) {
        val s = editorSession ?: return
        if (!s.article.mediaPlacements.containsKey(blockId)) return
        movingMediaBlock = blockId
        s.selectMedia(blockId)
        invalidate()
        onSelectionChanged?.invoke()
    }

    fun cancelMediaMoveMode() {
        if (movingMediaBlock != null) {
            movingMediaBlock = null
            invalidate()
        }
    }

    fun currentPage(): Int = editorSession?.pageIndex ?: 0
    fun pageCount(): Int = editorSession?.pageCount() ?: 1

    fun goToPage(index: Int): Boolean {
        val s = editorSession ?: return false
        if (!s.goToPage(index)) return false
        resetFlowInteractionModes()
        activeRegionHints.clear()
        clearComposition()
        invalidatePageCache()
        resetBlink()
        scrollPageToTop()
        requestLayout()
        invalidate()
        onCaretChanged?.invoke(s.caret)
        onSelectionChanged?.invoke()
        post { postLayoutChanged() }
        return true
    }

    fun newPageAndSwitch(): Int? {
        val s = editorSession ?: return null
        resetFlowInteractionModes()
        val p = s.newPage() ?: return null
        activeRegionHints.clear()
        clearComposition()
        invalidatePageCache()
        resetBlink()
        scrollPageToTop()
        requestLayout()
        invalidate()
        onArticleChanged?.invoke(s.article)
        onCaretChanged?.invoke(s.caret)
        onSelectionChanged?.invoke()
        post { postLayoutChanged() }
        return p
    }

    /** 翻到新的一页时从该页顶部开始（页可以多屏长，但翻页翻的是整页）。 */
    private fun scrollPageToTop() {
        var p: android.view.ViewParent? = parent
        while (p != null) {
            if (p is ScrollView) {
                p.scrollTo(0, 0)
                return
            }
            p = p.parent
        }
    }

    /** 取当前所有媒体的视图坐标规格（含编辑器自身 padding；外层 ScrollView 滚动自动一起走）。 */
    /** 当前文字选区在编辑器 View 本地坐标中的包围矩形（用于燃烧/黑洞吞噬选区删除动画）。 */
    fun selectionRectInView(): android.graphics.RectF? {
        val p = buildPageIfNeeded() ?: return null
        val s = editorSession ?: return null
        val ranges = s.selectedTextRanges()
        if (ranges.isEmpty()) return null
        var l = Float.MAX_VALUE; var t = Float.MAX_VALUE
        var r = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
        for (st in p.streams) for (line in st.lines) {
            val hit = ranges.any { rg ->
                rg.blockId == line.blockId && rg.start < line.endOffset && rg.end > line.startOffset
            }
            if (!hit) continue
            if (line.x0 < l) l = line.x0
            if (line.x1 > r) r = line.x1
            if (line.y < t) t = line.y
            if (line.bottom > b) b = line.bottom
        }
        if (l >= r || t >= b) return null
        return android.graphics.RectF(
            paddingLeft + l, paddingTop + t,
            paddingLeft + r, paddingTop + b
        )
    }

    fun mediaOverlaySpecs(): List<MediaOverlaySpec> {
        val p = buildPageIfNeeded() ?: return emptyList()
        val s = editorSession ?: return emptyList()
        val out = ArrayList<MediaOverlaySpec>()
        for (pm in p.media) {
            val block = s.article.blocks[pm.blockId] as? MediaBlock ?: continue
            val pl = pm.placement
            // 覆盖层是视觉层：用显示框（按显示形状裁切，等比不拉伸），占位框只给排版/命中。
            val disp = MediaGeometry.displayBox(pl)
            val r = RectF(
                paddingLeft + disp.left,
                paddingTop + disp.top,
                paddingLeft + disp.right,
                paddingTop + disp.bottom
            )
            out.add(MediaOverlaySpec(pm.blockId, block, pl, r))
        }
        return out
    }

    private fun postLayoutChanged() {
        if (layoutChangedScheduled) return
        layoutChangedScheduled = true
        // 绝不在 layout 回调里同步增删覆盖层子 View：统一下一帧执行并合并多次请求。
        post {
            layoutChangedScheduled = false
            onLayoutChanged?.invoke()
        }
    }

    /** 插入媒体时取光标当前所在页/高度；虚拟光标按虚拟行顶。 */
    fun insertionY(): Float {
        val p = buildPageIfNeeded()
        val s = editorSession
        val pos = s?.caret
        if (p != null && pos != null) {
            p.resolveCaret(pos)?.let { return it.top }
        }
        return 0f
    }

    data class MediaInsertPlacement(
        val x: Float,
        val y: Float,
        val width: Float,
        val height: Float
    )

    /**
     * 计算新插入媒体的位置与尺寸。
     * simpleFlow 使用单向几何模型 SimpleMediaAreaSolver（不读 hasTextBelow/ghost/行高）；
     * 旧模式仍走 MediaInsertionAnchorResolver + MediaPlacementSolver。
     * 没有光标/没有有效插入点 → null（调用方必须拒绝插入，不自动找位置）。
     */
    fun mediaInsertionPlacement(mediaWidth: Float, mediaHeight: Float): MediaInsertPlacement? {
        val cw = contentWidthForMedia()
        val p = buildPageIfNeeded() ?: return null
        val s = editorSession ?: return null
        val caret = s.caret ?: return null
        if (s.flowModeActive() && s.isCaretBetweenCharsInParagraph(caret.blockId?.let { s.article.blocks[it] as? com.sideroca.shinian.core.model.TextBlock }, caret.offsetInBlock)) return null
        val gap = 3f * density
        if (s.flowModeActive()) {
            // 手画区域 flow 页：媒体独立于文字区域，按整页内容宽度保持自然尺寸（不放大，不因小画区/小 span 缩成小块）
            val geo = p.resolveCaret(caret)
            val existing = s.article.mediaPlacements.values.filter { it.pageIndex == s.pageIndex }
            val startX = 0f
            val startY = (geo?.top ?: 0f).coerceAtLeast(0f)
            val fitted = com.sideroca.shinian.core.media.FlowMediaInsertFit.fit(
                naturalWidth = mediaWidth.coerceAtLeast(0.01f),
                naturalHeight = mediaHeight.coerceAtLeast(0.01f),
                contentWidth = cw,
                gap = gap,
                startX = startX,
                startY = startY,
                existing = existing
            ) ?: return null
            if (fitted.width <= 0.01f || fitted.height <= 0.01f) return null
            return MediaInsertPlacement(fitted.x, fitted.y, fitted.width, fitted.height)
        }
        if (p.config.simpleFlow) {
            val solved = com.sideroca.shinian.core.media.SimpleMediaAreaSolver.solve(
                page = p,
                caret = caret,
                naturalWidth = mediaWidth.coerceAtLeast(0.01f),
                naturalHeight = mediaHeight.coerceAtLeast(0.01f),
                contentWidth = cw,
                gap = gap,
                minShortSidePx = 2f * density,
                minLongSidePx = 4f * density
            ) ?: return null
            if (solved.width <= 0.01f || solved.height <= 0.01f) return null
            return MediaInsertPlacement(
                solved.x,
                solved.y.coerceAtLeast(0f),
                solved.width,
                solved.height
            )
        }
        val context = com.sideroca.shinian.core.media.MediaInsertionAnchorResolver.resolve(p, caret, cw)
            ?: return null
        val minW = (10f * density).coerceAtMost(cw.coerceAtLeast(1f))
        val solved = com.sideroca.shinian.core.media.MediaPlacementSolver.solve(
            context = context,
            naturalWidth = mediaWidth.coerceAtLeast(1f),
            naturalHeight = mediaHeight.coerceAtLeast(1f),
            contentWidth = cw,
            gap = gap,
            minWidth = minW,
            minHeight = 1f,
            allowPush = true
        ) ?: return null
        if (solved.width <= 0.5f || solved.height <= 0.5f) return null
        return MediaInsertPlacement(
            solved.x,
            solved.y.coerceAtLeast(0f),
            solved.width,
            solved.height
        )
    }

    fun mediaInsertionXY(mediaWidth: Float, mediaHeight: Float): Pair<Float, Float>? {
        val p = mediaInsertionPlacement(mediaWidth, mediaHeight) ?: return null
        return p.x to p.y
    }

    /** 兼容旧调用：仅返回媒体插入的 y（新代码优先用 mediaInsertionPlacement）。 */
    fun insertionYForMedia(): Float {
        val p = buildPageIfNeeded() ?: return insertionY()
        val s = editorSession
        val pos = s?.caret
        if (p != null && pos != null) {
            val geo = p.resolveCaret(pos)
            if (geo != null) {
                val block = geo.blockId?.let { s?.article?.blocks?.get(it) as? com.sideroca.shinian.core.model.TextBlock }
                if (block != null && block.text.isNotEmpty()) return geo.bottom + lineSpacingExtraPx
                if (geo.isVirtual) return geo.top
            }
        }
        return insertionY()
    }

    fun viewportHeightPx(): Float {
        // 编辑器的直接父容器是 FrameLayout（上面还叠着视频/GIF 层），要沿父链找真正的 ScrollView；
        // 之前只判断直接 parent 会拿不到视口高度，退化成编辑器自身 wrap_content 的内容高度。
        var p: android.view.ViewParent? = parent
        while (p != null) {
            if (p is ScrollView) return p.height.toFloat().coerceAtLeast(1f)
            p = p.parent
        }
        return height.toFloat().coerceAtLeast(1f)
    }

    /** 当前页内容底部（文字/媒体最大 y）。 */
    fun currentPageContentBottom(): Float {
        val p = buildPageIfNeeded() ?: return 0f
        var bottom = 0f
        for (st in p.streams) for (l in st.lines) if (l.bottom > bottom) bottom = l.bottom
        for (m in p.media) {
            val b = m.placement.y + m.placement.occupancyHeight
            if (b > bottom) bottom = b
        }
        return bottom
    }

    fun contentWidthForMedia(): Float = contentWidthPx()

    /**
     * 大空格按钮用：当前光标所在排右侧还能放几个全角/半角空格（不超过 requested）。
     * 保证插入后光标只在当前排向右移动，不会因为空格超宽把光标甩到下一排/多排。
     */
    fun bigSpaceMaxCount(halfWidth: Boolean, requested: Int): Int {
        if (requested <= 0) return 0
        val p = buildPageIfNeeded() ?: return 0
        val s = editorSession ?: return 0
        val pos = s.caret ?: return 0
        val geo = p.resolveCaret(pos) ?: return 0
        val region = p.stream(geo.streamId)?.region ?: return 0
        val spans = region.geometry.spansAt(geo.top + 0.01f).ifEmpty { region.geometry.spansAt(geo.top) }
        val span = spans.firstOrNull { geo.x >= it.x0 - 0.5f && geo.x <= it.x1 + 0.5f }
            ?: spans.minByOrNull { sp ->
                when {
                    geo.x < sp.x0 -> sp.x0 - geo.x
                    geo.x > sp.x1 -> geo.x - sp.x1
                    else -> 0f
                }
            }
        val right = span?.x1 ?: region.x1
        val cp = if (halfWidth) ' '.code else '\u3000'.code
        val w = try {
            measurer.measure(cp, baseFontPx, com.sideroca.shinian.core.model.TextStyle()).width
        } catch (_: Throwable) { baseFontPx }
        if (w <= 0.01f) return 0
        // 与 StreamLineShaper 的换行容差统一为 0.01f（旧 0.02 会少算一个临界空格）。
        val avail = (right - geo.x - 0.01f).coerceAtLeast(0f)
        return kotlin.math.floor(avail / w).toInt().coerceAtMost(requested).coerceAtLeast(0)
    }

    fun insertPlainText(text: String): Boolean {
        if (text.isEmpty()) return false
        val s = editorSession ?: return false
        val ok = s.insertText(text, buildPageIfNeeded())
        if (ok) afterDocumentChanged()
        return ok
    }

    fun deleteSelectionNow(): Boolean {
        val s = editorSession ?: return false
        val ok = s.deleteSelection()
        if (ok) afterDocumentChanged()
        return ok
    }

    fun selectAllNow(): Boolean {
        val s = editorSession ?: return false
        val ok = s.selectAllText()
        if (ok) {
            invalidate()
            onCaretChanged?.invoke(s.caret)
            onSelectionChanged?.invoke()
        }
        return ok
    }

    /** 选区扩选：词→句→段→整块。 */
    fun expandSelectionNow(): Boolean {
        val s = editorSession ?: return false
        val ok = s.expandSelection(wordSegmenter)
        if (ok) {
            invalidate()
            onCaretChanged?.invoke(s.caret)
            onSelectionChanged?.invoke()
        }
        return ok
    }

    fun clearSelectionNow() {
        val s = editorSession ?: return
        s.clearSelection()
        invalidate()
        onCaretChanged?.invoke(s.caret)
        onSelectionChanged?.invoke()
    }

    fun insertInlineObjectAtCaret(
        kind: String,
        payload: Map<String, String>,
        width: Float,
        ascent: Float,
        descent: Float,
        placeholder: Char
    ): Boolean {
        val s = editorSession ?: return false
        // 有选区时拦截媒体（音频）；折叠等非媒体对象不受限。
        if (!MediaInsertionRule.allowsInlineInsert(s.hasSelection(), kind)) return false
        val p = buildPageIfNeeded()
        val ok = s.insertInlineObject(kind, payload, width, ascent, descent, placeholder, p)
        if (ok) afterDocumentChanged()
        return ok
    }

    fun foldSelectionAtCaret(title: String, width: Float, ascent: Float, descent: Float): Boolean {
        val s = editorSession ?: return false
        val p = buildPageIfNeeded()
        val ok = s.foldSelection(title, width, ascent, descent, p)
        if (ok) afterDocumentChanged()
        return ok
    }

    /** 在光标处插入固定媒体（把当前文字块切成前后两段并分到独立文字流）。 */
    fun insertMediaAtCaret(media: MediaBlock, placement: MediaPlacement): Boolean {
        val s = editorSession ?: return false
        // 选中文字时禁止插入媒体；选区保持不动。
        if (!MediaInsertionRule.allowsMediaInsert(s.hasSelection())) return false
        val cw = contentWidthPx()
        // 插入位置/尺寸只由 core 的 MediaPlacementSolver（经 mediaInsertionPlacement）决定；
        // 这里不再调用旧 MediaFit.fit 二次改位置（它会在同高度带横向跳列）。
        val ok = s.insertMedia(
            media = media,
            placement = placement,
            contentWidth = cw,
            minTextWidth = baseFontPx * 0.7f,
            mediaGap = 3f * density
        )
        if (ok) {
            invalidatePageCache()
            // 新需求：插入图片/视频/GIF/AI 媒体后，光标自动移到该媒体的右边（右侧空区/右侧文字流）；
            // 优先用新布局里位于媒体右缘之后的文字区域（包括尾部窄缝/零宽 caretOnly 槽）。
            try {
                val pl = s.article.mediaPlacements[media.id]
                val np = buildPageIfNeeded()
                // simpleFlow：插入后的光标槽已由 core（EditorSession.insertMedia → SimpleMediaAreaSolver.caretAfterMedia）计算；
                // View 不再找 __empty 合成流或 hitTest 探坐标。
                if (pl != null && np != null && !np.config.simpleFlow) {
                    val mediaRight = pl.x + pl.occupancyWidth
                    val mediaBottom = pl.y + pl.occupancyHeight
                    if (np.config.layoutMode == LayoutMode.LEGACY_RECT) {
                        val rightRegion = np.regions
                            .filter { it.x0 >= mediaRight - 0.5f && it.y0 < mediaBottom - 0.5f && it.y1 > pl.y + 0.5f }
                            .minByOrNull { it.x0 }
                        if (rightRegion != null) {
                            val tx = maxOf(rightRegion.x0, mediaRight) + 0.5f
                            val lo = rightRegion.y0 + 0.5f
                            val hi = (rightRegion.y1 - 0.5f).coerceAtLeast(lo)
                            val ty = if (rightRegion.y1 > 1e6f) {
                                (pl.y + baseFontPx * 0.5f).coerceAtLeast(lo)
                            } else {
                                (pl.y + 1f).coerceIn(lo, hi)
                            }
                            s.placeCaretAt(np, tx, ty)
                        }
                    } else {
                        // 新几何：按媒体高度带内真实可用 span 找右缘之后的落点。
                        val probeY = (pl.y + minOf(pl.occupancyHeight * 0.5f, baseFontPx * 0.5f))
                            .coerceAtLeast(pl.y + 0.5f)
                        val candidate = np.regions.asSequence()
                            .filter { it.y0 < mediaBottom - 0.5f && it.y1 > pl.y + 0.5f }
                            .mapNotNull { r ->
                                val spans = r.geometry.spansForBand(probeY, probeY + baseFontPx)
                                val span = spans.filter { it.x0 >= mediaRight - 0.5f }.minByOrNull { it.x0 }
                                if (span == null) null else r to span
                            }
                            .minByOrNull { it.second.x0 }
                        if (candidate != null) {
                            val (r, span) = candidate
                            val tx = maxOf(span.x0, mediaRight) + 0.5f
                            val lo = maxOf(r.y0, pl.y) + 0.5f
                            val hi = (minOf(r.y1, mediaBottom).coerceAtLeast(lo + 1f) - 0.5f)
                            val ty = probeY.coerceIn(lo, hi.coerceAtLeast(lo))
                            s.placeCaretAt(np, tx, ty)
                        }
                    }
                }
            } catch (_: Throwable) {}
            invalidatePageCache()
            resetBlink()
            requestLayout()
            invalidate()
            onArticleChanged?.invoke(s.article)
            onCaretChanged?.invoke(s.caret)
            onSelectionChanged?.invoke()
        }
        return ok
    }

    /** 媒体拖动/缩放事务的轻量预览：只更新媒体几何，不每帧重排全篇文字。 */
    fun beginMediaGesturePreview(blockId: BlockId) {
        val s = editorSession ?: return
        previewReflowRunnable?.let { removeCallbacks(it) }
        previewReflowRunnable = null
        previewMediaId = blockId
        previewPage = null
        previewLayoutAtMs = 0L
        capturePreviewMediaPlacements()
    }

    private fun capturePreviewMediaPlacements() {
        previewMediaPlacements.clear()
        val s = editorSession ?: return
        val page = s.pageIndex
        for ((id, pl) in s.article.mediaPlacements) {
            if (pl.pageIndex == page) previewMediaPlacements[id] = pl
        }
    }

    fun updateMediaGesturePreview(blockId: BlockId) {
        val s = editorSession ?: return
        if (previewMediaId != blockId) return
        capturePreviewMediaPlacements()
        // 文字实时响应（节流 ~33ms/次）：不再等松手才重排；媒体覆盖层仍每帧同步。
        val now = android.os.SystemClock.uptimeMillis()
        val interval = 33L
        val since = now - previewLayoutAtMs
        if (since >= interval) {
            reflowPreviewNow()
        } else {
            previewReflowRunnable?.let { removeCallbacks(it) }
            val r = Runnable { if (previewMediaId != null) reflowPreviewNow() }
            previewReflowRunnable = r
            postDelayed(r, (interval - since).coerceAtLeast(8L))
        }
        onLayoutChanged?.invoke()
        invalidate()
    }

    private fun reflowPreviewNow() {
        previewReflowRunnable?.let { removeCallbacks(it) }
        previewReflowRunnable = null
        val s = editorSession ?: return
        if (previewMediaId == null) return
        val w = contentWidthPx()
        if (w <= 1f) return
        previewPage = s.layout(configFor(w), measurer)
        previewLayoutAtMs = android.os.SystemClock.uptimeMillis()
        requestLayout()
        invalidate()
    }

    fun endMediaGesturePreview() {
        previewReflowRunnable?.let { removeCallbacks(it) }
        previewReflowRunnable = null
        previewMediaId = null
        previewPage = null
        previewMediaPlacements.clear()
        invalidatePageCache()
        requestLayout()
        invalidate()
        postLayoutChanged()
    }

    private fun cancelSelectionLongPress() {
        longPressRunnable?.let { longPressHandler.removeCallbacks(it) }
        longPressRunnable = null
    }

    private fun localX(px: Float): Float = px - paddingLeft
    private fun localY(py: Float): Float = py - paddingTop

    /**
     * 拖选区手柄时取选区端点：手指在媒体上时，不允许把端点直接落在媒体上（长按媒体仍只出媒体卡片），
     * 而是吸附到该媒体在逻辑顺序里前/后的最近文字光标，让媒体被完整包含进选区。
     */
    private fun caretForSelectionDrag(
        p: PageLayoutResult,
        sx: Float,
        sy: Float,
        fixed: CaretPosition?,
        session: EditorSession
    ): CaretPosition? {
        val direct = p.caretForClick(sx, sy)
        if (direct != null) return direct
        val mediaHit = p.hitTest(sx, sy) as? PageHit.Media ?: return null
        val before = SelectionMath.caretBeforeBlock(session.article, mediaHit.blockId)
        val after = SelectionMath.caretAfterBlock(session.article, mediaHit.blockId)
        if (fixed == null) return after ?: before
        val fi = session.article.logicalOrder.indexOf(fixed.blockId)
        val mi = session.article.logicalOrder.indexOf(mediaHit.blockId)
        if (fi >= 0 && mi >= 0 && fi > mi) return before ?: after
        return after ?: before
    }

    private data class VisualLineInfo(val start: Int, val end: Int, val rowIndex: Int)

    /** 当前光标/长按位置所在视觉行的块内 offset 范围与行号（同一流优先）。 */
    private fun visualLineAt(p: PageLayoutResult, pos: CaretPosition, textLength: Int): VisualLineInfo? {
        val bid = pos.blockId ?: return null
        val all = p.streams.asSequence().flatMap { it.lines.asSequence() }.filter { it.blockId == bid }.toList()
        if (all.isEmpty()) return null
        val sameStream = all.filter { it.streamId == pos.streamId }
        val lines = if (sameStream.isNotEmpty()) sameStream else all
        val line = lines.firstOrNull {
            it.rowIndex == pos.rowHint && pos.offsetInBlock >= it.startOffset && pos.offsetInBlock <= it.endOffset
        } ?: lines.firstOrNull { pos.offsetInBlock >= it.startOffset && pos.offsetInBlock <= it.endOffset }
            ?: lines.firstOrNull { it.rowIndex == pos.rowHint }
            ?: return null
        val s = line.startOffset.coerceIn(0, textLength)
        val e = line.endOffset.coerceIn(s, textLength)
        return VisualLineInfo(s, e, line.rowIndex)
    }

    /** 仅当点击位置真的落在行内对象（音频条/折叠胶囊/公式等）的字形盒内才返回它，避免点右侧空白也触发。 */
    private fun inlineObjectAtTap(p: PageLayoutResult, blockId: BlockId, offset: Int, lx: Float, ly: Float): InlineObject? {
        val s = editorSession ?: return null
        val tb = s.article.blocks[blockId] as? com.sideroca.shinian.core.model.TextBlock ?: return null
        return tb.objects.firstOrNull { obj ->
            if (offset < obj.start || offset > obj.end) return@firstOrNull false
            p.streams.any { st ->
                st.lines.any { line ->
                    line.blockId == blockId &&
                        ly >= line.y - 0.5f && ly <= line.bottom + 0.5f &&
                        line.glyphs.any { g ->
                            g.inlineObjectId == obj.id &&
                                lx >= g.x - 0.5f && lx <= g.x + g.width + 0.5f
                        }
                }
            }
        }
    }

    private data class AudioTrackGeom(val left: Float, val right: Float, val y: Float)

    /** 音频条进度条几何（与 EditorPageRenderer.drawAudioBar 使用同一公式）；命中区上下放宽到 10dp。 */
    private fun audioTrackGeomAt(p: PageLayoutResult, blockId: BlockId, obj: InlineObject, lx: Float, ly: Float): AudioTrackGeom? {
        val d = density
        for (st in p.streams) for (line in st.lines) {
            if (line.blockId != blockId) continue
            for (g in line.glyphs) {
                if (g.inlineObjectId != obj.id) continue
                val top = line.baseline + g.ascent
                val bottom = line.baseline + g.descent
                val h = (bottom - top).coerceAtLeast(1f)
                val btnR = minOf(h * 0.30f, 12f * d).coerceAtLeast(7f * d)
                val bx = g.x + btnR + 8f * d
                val trackL = bx + btnR + 8f * d
                val trackR = g.x + g.width - 10f * d
                val trackY = bottom - 4.5f * d
                if (trackR <= trackL + 8f * d) continue
                if (lx >= trackL - 8f * d && lx <= trackR + 8f * d &&
                    ly >= trackY - 10f * d && ly <= trackY + 10f * d
                ) return AudioTrackGeom(trackL, trackR, trackY)
            }
        }
        return null
    }

    private fun startLongPressSelection(px: Float, py: Float) {
        val p = buildPageIfNeeded() ?: return
        val s = editorSession ?: return
        val lx = localX(px)
        val ly = localY(py)
        val hit = p.hitTest(lx, ly) as? PageHit.Caret ?: return
        val pos = hit.position
        val bid = pos.blockId ?: return
        val block = s.article.blocks[bid] as? com.sideroca.shinian.core.model.TextBlock ?: return
        if (block.text.isEmpty()) return
        // 智能选区：URL/邮箱/手机号 > ICU 词 > 旧单字回退（CJK 不再每次都只选一个字）。
        // 若结果跨多视觉行或超长（如无空格长 URL），退化到只选当前视觉行内、手指附近的一段。
        val raw = SmartSelection.rangeAt(block.text, pos.offsetInBlock, wordSegmenter) ?: return
        val lineInfo = visualLineAt(p, pos, block.text.length)
        val sel = if (lineInfo != null) {
            SmartSelection.clampToLine(block.text, raw, pos.offsetInBlock, lineInfo.start, lineInfo.end, wordSegmenter)
        } else raw
        val a = sel.start
        val b = sel.end
        if (b <= a) return
        // 长按退化后两端都在当前视觉行内：必须带行提示，否则软换行边界的 offset 会解析到上一行末尾/下一行行首。
        val rowHint = lineInfo?.rowIndex ?: pos.rowHint
        val start = pos.copy(offsetInBlock = a, affinity = com.sideroca.shinian.core.layout.CaretAffinity.UPSTREAM, rowHint = rowHint)
        val end = pos.copy(offsetInBlock = b, affinity = com.sideroca.shinian.core.layout.CaretAffinity.DOWNSTREAM, rowHint = rowHint)
        s.setSelection(start, end)
        longPressSelecting = true
        longPressAnchor = start
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        parent?.requestDisallowInterceptTouchEvent(true)
        invalidate()
        onCaretChanged?.invoke(s.caret)
        onSelectionChanged?.invoke()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (flowPickRegionId != null && flowPickKind > 0) {
            val lx = localX(event.x); val ly = localY(event.y)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    flowEditDownX = lx; flowEditDownY = ly
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    val moved = kotlin.math.hypot((lx - flowEditDownX).toDouble(), (ly - flowEditDownY).toDouble()) > touchSlop
                    if (!moved) performFlowPickAt(lx, ly)
                    else invalidate()
                    return true
                }
                MotionEvent.ACTION_CANCEL -> { cancelFlowPickMode(); return true }
            }
            return true
        }
        if (flowEditModeActive) {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    val lx = localX(event.x); val ly = localY(event.y)
                    flowEditDownMs = event.eventTime
                    flowEditMoved = false
                    flowEditRegionId = null; flowEditKind = 0
                    if (findFlowEditTarget(lx, ly)) {
                        flowEditDownX = lx; flowEditDownY = ly
                        parent?.requestDisallowInterceptTouchEvent(true)
                    }
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (flowEditRegionId != null) {
                        val lx = localX(event.x); val ly = localY(event.y)
                        if (kotlin.math.hypot((lx - flowEditDownX).toDouble(), (ly - flowEditDownY).toDouble()) > touchSlop) flowEditMoved = true
                        flowEditCurX = lx; flowEditCurY = ly
                        invalidate()
                    }
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    if (flowEditRegionId != null) {
                        val lx = localX(event.x); val ly = localY(event.y)
                        val held = event.eventTime - flowEditDownMs
                        val movedFar = kotlin.math.hypot((lx - flowEditDownX).toDouble(), (ly - flowEditDownY).toDouble()) > touchSlop
                        flowEditCurX = lx; flowEditCurY = ly
                        if (held >= 480L && !movedFar && (flowEditKind == 1 || flowEditKind == 2)) finishFlowEditGesture(deleteTarget = true)
                        else if (flowEditMoved || movedFar) finishFlowEditGesture(deleteTarget = false)
                    }
                    flowEditRegionId = null; flowEditKind = 0
                    parent?.requestDisallowInterceptTouchEvent(false)
                    invalidate()
                    return true
                }
                MotionEvent.ACTION_CANCEL -> {
                    flowEditRegionId = null; flowEditKind = 0
                    parent?.requestDisallowInterceptTouchEvent(false)
                    invalidate()
                    return true
                }
            }
            return true
        }
        if (flowPolygonDrawModeActive) {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                val lx = localX(event.x); val ly = localY(event.y)
                val now = event.eventTime
                val nearLast = flowPolyPoints.lastOrNull()?.let { kotlin.math.hypot((it.x - lx).toDouble(), (it.y - ly).toDouble()) < 24.0 * density } == true
                val nearFirst = flowPolyPoints.size >= 3 && flowPolyPoints.firstOrNull()?.let { kotlin.math.hypot((it.x - lx).toDouble(), (it.y - ly).toDouble()) < 22.0 * density } == true
                if ((nearLast && now - flowPolyLastTapMs <= 340L) || nearFirst) {
                    finishFlowPolygonDraw()
                } else {
                    flowPolyPoints.add(com.sideroca.shinian.core.flow.FlowPoint(lx, ly))
                    flowPolyPreviewPath = null
                    previewCorrectionKey = null
                    previewCorrectionPath = null
                    flowPolyLastTapMs = now
                }
                invalidate()
            }
            return true
        }
        if (flowAnchorPlaceModeActive) {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    flowAnchorDownX = event.x; flowAnchorDownY = event.y
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    val dx = event.x - flowAnchorDownX; val dy = event.y - flowAnchorDownY
                    flowAnchorPlaceModeActive = false
                    if (dx * dx + dy * dy <= touchSlop * touchSlop) {
                        val ok = placeFlowAnchorAtContent(localX(event.x), localY(event.y))
                        android.widget.Toast.makeText(
                            context,
                            if (ok) "已添加流动锚点" else "请点在已有手画区域内（且锚点需对齐行）",
                            android.widget.Toast.LENGTH_SHORT
                        ).show()
                    }
                    invalidate()
                    return true
                }
                MotionEvent.ACTION_CANCEL -> { flowAnchorPlaceModeActive = false; invalidate(); return true }
            }
            return true
        }
        if (flowDrawModeActive) {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    flowDrawStartX = localX(event.x); flowDrawStartY = localY(event.y)
                    flowDrawCurX = flowDrawStartX; flowDrawCurY = flowDrawStartY
                    parent?.requestDisallowInterceptTouchEvent(true)
                    invalidate()
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (flowDrawStartX >= 0f) {
                        flowDrawCurX = localX(event.x); flowDrawCurY = localY(event.y)
                        invalidate()
                    }
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    if (flowDrawStartX >= 0f) {
                        flowDrawCurX = localX(event.x); flowDrawCurY = localY(event.y)
                        finishFlowRegionDraw()
                    }
                    parent?.requestDisallowInterceptTouchEvent(false)
                    return true
                }
                MotionEvent.ACTION_CANCEL -> {
                    flowDrawModeActive = false
                    parent?.requestDisallowInterceptTouchEvent(false)
                    invalidate()
                    return true
                }
            }
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x; downY = event.y
                longPressSelecting = false
                pressedMediaId = null
                mediaLongFired = false
                objectLongFired = false
                mediaEdgeFlipped = false
                draggingHandle = 0
                fixedSelectionCaret = null
                longPressAnchor = null
                cancelSelectionLongPress()
                if (bookModeEnabled) {
                    val edge = 28f * density
                    // 右缘往左滑永远表示“下一页”，没有下一页时会自动新建空白页；左缘往右滑只在有上一页时生效
                    if (event.x >= width - edge) pageSwipeNext = true
                    else if (event.x <= edge && pageCount() > 1) pageSwipeNext = false
                    if (pageSwipeNext != null) {
                        requestFocus()
                        return true
                    }
                }
                val p = buildPageIfNeeded()
                val s = editorSession
                if (p != null && s != null) {
                    val lx = localX(event.x)
                    val ly = localY(event.y)
                    // 先判音频进度条：在轨道附近按下即进入拖拽预览，松手才真正 seek
                    val probeHit = p.hitTest(lx, ly)
                    if (probeHit is PageHit.Caret && probeHit.position.blockId != null) {
                        val pbId = probeHit.position.blockId!!
                        val pObj = inlineObjectAtTap(p, pbId, probeHit.position.offsetInBlock, lx, ly)
                        if (pObj != null && pObj.kind == "audio") {
                            val track = audioTrackGeomAt(p, pbId, pObj, lx, ly)
                            val path = pObj.payload["path"].orEmpty()
                            if (track != null && path.isNotEmpty()) {
                                var dur = pObj.payload["durationMs"]?.toIntOrNull() ?: 0
                                if (dur <= 0) dur = com.sideroca.shinian.AudioNotePlayer.durationMs(path)
                                if (dur > 0) {
                                    // 先只记下“按在进度条上”，不立刻 seek：
                                    // 单纯点击整条音频（包括进度条区域）应保持原来的播放/从头播放行为；
                                    // 只有按住后拖动超过 touchSlop 才进入进度条拖拽。
                                    audioTrackPending = true
                                    audioSeekDragging = false
                                    audioSeekPath = path
                                    audioSeekTitle = pObj.payload["title"]
                                    audioSeekTrackL = track.left
                                    audioSeekTrackR = track.right
                                    audioSeekDurationMs = dur
                                }
                            }
                        }
                    }
                    val moveId = movingMediaBlock
                    if (moveId != null) {
                        val hit0 = p.hitTest(lx, ly)
                        if (hit0 is PageHit.Media && hit0.blockId == moveId) {
                            val pl = s.article.mediaPlacements[moveId]
                            if (pl != null && s.beginMediaEdit(moveId)) {
                                draggingMedia = moveId
                                beginMediaGesturePreview(moveId)
                                mediaDragStartX = pl.x
                                mediaDragStartY = pl.y
                                parent?.requestDisallowInterceptTouchEvent(true)
                                return true
                            }
                        }
                    }
                    val mediaHit = p.hitTest(lx, ly) as? PageHit.Media
                    if (mediaHit != null) {
                        pressedMediaId = mediaHit.blockId
                        mediaLongFired = false
                        val med = mediaHit
                        val rr = Runnable {
                            if (pressedMediaId == med.blockId && draggingMedia == null) {
                                mediaLongFired = true
                                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                onMediaLongPress?.invoke(med.blockId, med.placement)
                            }
                        }
                        longPressRunnable = rr
                        longPressHandler.postDelayed(rr, mediaLongPressMs)
                    }
                    val handles = SelectionHandles.resolve(s.article, p, s.selectionAnchor, s.caret)
                    if (handles != null) {
                        val radius = 26f * density
                        val ordered = s.selectionAnchor?.let { a ->
                            s.caret?.let { f -> SelectionMath.ordered(s.article, a, f) }
                        }
                        val h1 = handles.first
                        val h2 = handles.second
                        val handleLy = ly + 4f * density
                        if (h1 != null && h1.hit(lx, handleLy, radius)) {
                            draggingHandle = 1
                            // 跨页时另一端可能不在当前页（h2 为 null），固定端直接从完整选区端点取
                            fixedSelectionCaret = ordered?.second ?: h2?.caret
                            parent?.requestDisallowInterceptTouchEvent(true)
                            return true
                        }
                        if (h2 != null && h2.hit(lx, handleLy, radius)) {
                            draggingHandle = 2
                            fixedSelectionCaret = ordered?.first ?: h1?.caret
                            parent?.requestDisallowInterceptTouchEvent(true)
                            return true
                        }
                    }
                    val hit = p.hitTest(lx, ly)
                    if (hit is PageHit.Caret && hit.position.blockId != null) {
                        val hp = hit.position
                        val foldObj = inlineObjectAtTap(p, hp.blockId!!, hp.offsetInBlock, lx, ly)
                            ?.takeIf { it.kind == "fold" }
                        val lxDown = downX
                        val lyDown = downY
                        val r = Runnable {
                            if (draggingHandle != 0) return@Runnable
                            if (foldObj != null) {
                                objectLongFired = true
                                onInlineObjectLongPress?.invoke(hp.blockId!!, foldObj)
                            } else {
                                startLongPressSelection(lxDown, lyDown)
                            }
                        }
                        longPressRunnable = r
                        // 长按选词约 300ms（与交互规则一致）
                        longPressHandler.postDelayed(r, 300L)
                    }
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (audioTrackPending && !audioSeekDragging) {
                    val dx = event.x - downX
                    val dy = event.y - downY
                    if (dx * dx + dy * dy > touchSlop * touchSlop) {
                        audioTrackPending = false
                        audioSeekDragging = true
                        cancelSelectionLongPress()
                        val path = audioSeekPath
                        if (path != null && audioSeekDurationMs > 0 && audioSeekTrackR > audioSeekTrackL) {
                            val frac = ((localX(event.x) - audioSeekTrackL) / (audioSeekTrackR - audioSeekTrackL)).coerceIn(0f, 1f)
                            com.sideroca.shinian.AudioNotePlayer.beginSeekPreview(path, (audioSeekDurationMs * frac).toInt())
                        }
                        parent?.requestDisallowInterceptTouchEvent(true)
                        return true
                    }
                }
                if (audioSeekDragging) {
                    val path = audioSeekPath
                    if (path != null && audioSeekDurationMs > 0 && audioSeekTrackR > audioSeekTrackL) {
                        val frac = ((localX(event.x) - audioSeekTrackL) / (audioSeekTrackR - audioSeekTrackL)).coerceIn(0f, 1f)
                        com.sideroca.shinian.AudioNotePlayer.updateSeekPreview(path, (audioSeekDurationMs * frac).toInt())
                    }
                    return true
                }
                val pdir = pageSwipeNext
                if (pdir != null) {
                    val dx = event.x - downX
                    val dy = event.y - downY
                    if (!pageSwipeFired) {
                        val trigger = 34f * density
                        if (pdir && dx <= -trigger && kotlin.math.abs(dx) > kotlin.math.abs(dy) * 1.15f) {
                            pageSwipeFired = true
                            onPageTurn?.invoke(true)
                            invalidate()
                        } else if (!pdir && dx >= trigger && kotlin.math.abs(dx) > kotlin.math.abs(dy) * 1.15f) {
                            pageSwipeFired = true
                            onPageTurn?.invoke(false)
                            invalidate()
                        } else if (kotlin.math.abs(dy) > touchSlop * 2 && kotlin.math.abs(dy) > kotlin.math.abs(dx) * 1.2f) {
                            pageSwipeNext = null
                            parent?.requestDisallowInterceptTouchEvent(false)
                        }
                    }
                    return true
                }
                val dm = draggingMedia
                if (dm != null) {
                    val s = editorSession
                    val pl = s?.article?.mediaPlacements?.get(dm)
                    if (s != null && pl != null) {
                        val cw = contentWidthPx()
                        val maxX = (cw - pl.occupancyWidth).coerceAtLeast(0f)
                        val nx = (mediaDragStartX + (event.x - downX)).coerceIn(0f, maxX)
                        val ny = (mediaDragStartY + (event.y - downY)).coerceAtLeast(0f)
                        // 书页模式下，把媒体拖到屏幕左缘并继续拖 → 自动翻到上一页，媒体跟着落到上一页
                        val edge = 26f * density
                        if (event.x > edge * 2.8f) mediaEdgeFlipped = false
                        if (bookModeEnabled && !mediaEdgeFlipped && s.pageIndex > 0 &&
                            downX > edge && event.x <= edge) {
                            mediaEdgeFlipped = true
                            onPageTurn?.invoke(false)
                            // 翻页后 session.pageIndex 已切到上一页；下一行立即把媒体归到新页
                        }
                        s.updateMediaPlacementDuringGesture(dm) { it.copy(x = nx, y = ny, pageIndex = s.pageIndex) }
                        updateMediaGesturePreview(dm)
                    }
                    return true
                }
                val p = buildPageIfNeeded()
                val s = editorSession
                if (p != null && s != null) {
                    if (draggingHandle != 0) {
                        val fixed = fixedSelectionCaret
                        val c = caretForSelectionDrag(p, localX(event.x), localY(event.y), fixed, s)
                        if (fixed != null && c != null && c.blockId != null) {
                            if (draggingHandle == 1) s.setSelection(c, fixed)
                            else s.setSelection(fixed, c)
                            invalidate()
                            onCaretChanged?.invoke(s.caret)
                            onSelectionChanged?.invoke()
                        }
                        return true
                    }
                    if (longPressSelecting) {
                        // 长按选词后手指的轻微抖动不能立刻把智能选区改回单点（否则选区/操作条会闪没）
                        if (kotlin.math.abs(event.x - downX) < touchSlop &&
                            kotlin.math.abs(event.y - downY) < touchSlop
                        ) return true
                        val anchor = longPressAnchor
                        val c = caretForSelectionDrag(p, localX(event.x), localY(event.y), anchor, s)
                        if (anchor != null && c != null && c.blockId != null) {
                            s.setSelection(anchor, c)
                            invalidate()
                            onCaretChanged?.invoke(s.caret)
                            onSelectionChanged?.invoke()
                        }
                        return true
                    }
                }
                // 已选中的媒体：不需要再次长按，直接按住拖动就能继续移动
                val pressedMedia = pressedMediaId
                if (draggingMedia == null && pressedMedia != null && editorSession != null) {
                    val sSel = editorSession!!
                    val dxSel = event.x - downX
                    val dySel = event.y - downY
                    if (dxSel * dxSel + dySel * dySel > touchSlop * touchSlop && sSel.selectedMedia == pressedMedia) {
                        val plSel = sSel.article.mediaPlacements[pressedMedia]
                        if (plSel != null && sSel.beginMediaEdit(pressedMedia)) {
                            cancelSelectionLongPress()
                            pressedMediaId = null
                            draggingMedia = pressedMedia
                            movingMediaBlock = pressedMedia
                            beginMediaGesturePreview(pressedMedia)
                            mediaDragStartX = plSel.x
                            mediaDragStartY = plSel.y
                            parent?.requestDisallowInterceptTouchEvent(true)
                            return true
                        }
                    }
                }
                val longPressSlop = 16f * density
                if (kotlin.math.abs(event.x - downX) > longPressSlop || kotlin.math.abs(event.y - downY) > longPressSlop) {
                    cancelSelectionLongPress()
                    pressedMediaId = null
                    parent?.requestDisallowInterceptTouchEvent(false)
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (audioTrackPending) {
                    audioTrackPending = false
                    audioSeekPath = null
                    audioSeekTitle = null
                    // 不 return：让这次单击走普通音频按钮点击（未播放时从头播放，播放中切换暂停/继续）
                }
                if (audioSeekDragging) {
                    val path = audioSeekPath
                    val title = audioSeekTitle
                    val dur = audioSeekDurationMs
                    val tl = audioSeekTrackL
                    val tr = audioSeekTrackR
                    audioSeekDragging = false
                    audioSeekPath = null
                    audioSeekTitle = null
                    parent?.requestDisallowInterceptTouchEvent(false)
                    if (path != null && dur > 0 && tr > tl) {
                        val frac = ((localX(event.x) - tl) / (tr - tl)).coerceIn(0f, 1f)
                        com.sideroca.shinian.AudioNotePlayer.finishSeekPreview(path, (dur * frac).toInt(), title)
                    }
                    invalidate()
                    return true
                }
                cancelSelectionLongPress()
                if (objectLongFired) {
                    objectLongFired = false
                    parent?.requestDisallowInterceptTouchEvent(false)
                    return true
                }
                if (pageSwipeNext != null || pageSwipeFired) {
                    pageSwipeNext = null
                    pageSwipeFired = false
                    parent?.requestDisallowInterceptTouchEvent(false)
                    return true
                }
                if (mediaLongFired) {
                    mediaLongFired = false
                    pressedMediaId = null
                    parent?.requestDisallowInterceptTouchEvent(false)
                    return true
                }
                val pressedIdAtUp = pressedMediaId
                val heldMsAtUp = event.eventTime - event.downTime
                pressedMediaId = null
                val dmUp = draggingMedia
                if (dmUp != null) {
                    draggingMedia = null
                    // 松手后保持“移动模式”：媒体仍选中，下一次直接按住拖动即可继续移动；点空白才结束
                    movingMediaBlock = dmUp
                    endMediaGesturePreview()
                    val s = editorSession
                    val changed = s?.endMediaEdit() == true
                    parent?.requestDisallowInterceptTouchEvent(false)
                    if (changed && s != null) {
                        invalidatePageCache()
                        invalidate()
                        onArticleChanged?.invoke(s.article)
                        onCaretChanged?.invoke(s.caret)
                        onSelectionChanged?.invoke()
                        post { postLayoutChanged() }
                    } else {
                        invalidate()
                    }
                    return true
                }
                if (draggingHandle != 0 || longPressSelecting) {
                    val wasLongPress = longPressSelecting
                    draggingHandle = 0
                    longPressSelecting = false
                    fixedSelectionCaret = null
                    longPressAnchor = null
                    parent?.requestDisallowInterceptTouchEvent(false)
                    invalidate()
                    onSelectionChanged?.invoke()
                    if (wasLongPress) onLongPressSelectionFinished?.invoke()
                    return true
                }
                val dx = event.x - downX
                val dy = event.y - downY
                if (dx * dx + dy * dy <= touchSlop * touchSlop) {
                    if (onOutsidePanelTap?.invoke() == true) return true
                    // 触摸改光标前先把正在组字的 composing 文本提交进正文，避免它留在旧光标处/被丢弃。
                    if (composingText.isNotEmpty()) imeFinishComposing()
                    val p = buildPageIfNeeded() ?: return true
                    val s = editorSession ?: return true
                    if (movingMediaBlock != null) movingMediaBlock = null
                    val hit = s.placeCaretAt(p, localX(event.x), localY(event.y))
                    when (hit) {
                        is PageHit.Caret -> {
                            clearComposition()
                            val wasFocused = isFocused
                            if (!wasFocused) requestFocus()
                            // 不在每次点击时强制 restartInput：它会重置输入连接，紧接 showSoftInput 时
                            // 在部分 ROM 上会被丢掉，表现就是点两三次才弹键盘。
                            post {
                                try {
                                    if (inputConnection == null) restartInput()
                                    showKeyboard()
                                } catch (_: Throwable) {}
                            }
                            val pos = hit.position
                            val bid = pos.blockId
                            val obj = if (bid != null) {
                                inlineObjectAtTap(p, bid, pos.offsetInBlock, localX(event.x), localY(event.y))
                            } else null
                            resetBlink()
                            invalidate()
                            onCaretChanged?.invoke(s.caret)
                            onSelectionChanged?.invoke()
                            if (obj != null && bid != null) {
                                onInlineObjectTap?.invoke(bid, obj)
                            } else {
                                post { bringCaretIntoView() }
                            }
                        }
                        is PageHit.Media -> {
                            val mediaBlock = s.article.blocks[hit.blockId] as? MediaBlock
                            // 保底：长按计时器因主线程卡顿/弹窗抢触摸没能先触发时，
                            // 松手只要按够久也应当召唤媒体卡片，绝不能误触发单击全屏。
                            if (pressedIdAtUp == hit.blockId && heldMsAtUp >= mediaLongPressMs) {
                                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                onMediaLongPress?.invoke(hit.blockId, hit.placement)
                                return true
                            }
                            var soundHandled = false
                            if (mediaBlock != null && mediaBlock.kind == MediaKind.VIDEO) {
                                val pl = hit.placement
                                val disp = MediaGeometry.displayBox(pl)
                                val lxTap = localX(event.x)
                                val lyTap = localY(event.y)
                                val hitSide = 44f * density
                                // 声音图标在显示形状右下/左下角，热区按显示框算。
                                // 视频太小时声音热区不能吃掉整个视频（否则单击全屏永远触发不了）
                                if (disp.width >= hitSide * 1.5f && disp.height >= hitSide * 1.5f) {
                                    val corner = try { Settings.videoSoundCorner() } catch (_: Throwable) { "br" }
                                    val left = if (corner == "bl" || corner == "tl") disp.left else disp.right - hitSide
                                    val top = if (corner == "tl" || corner == "tr") disp.top else disp.bottom - hitSide
                                    if (lxTap >= left && lxTap <= left + hitSide && lyTap >= top && lyTap <= top + hitSide) {
                                        onVideoSoundTap?.invoke(hit.blockId)
                                        soundHandled = true
                                    }
                                }
                            }
                            if (!soundHandled) {
                                requestFocus()
                                invalidate()
                                onSelectionChanged?.invoke()
                                onMediaTap?.invoke(hit.blockId, hit.placement)
                            }
                        }
                        PageHit.None -> Unit
                    }
                }
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                audioTrackPending = false
                if (audioSeekDragging) {
                    audioSeekPath?.let { com.sideroca.shinian.AudioNotePlayer.cancelSeekPreview(it) }
                    audioSeekDragging = false
                    audioSeekPath = null
                    audioSeekTitle = null
                } else {
                    audioSeekPath = null
                    audioSeekTitle = null
                }
                cancelSelectionLongPress()
                if (draggingMedia != null) {
                    editorSession?.cancelMediaEdit()
                    draggingMedia = null
                    movingMediaBlock = null
                    endMediaGesturePreview()
                }
                longPressSelecting = false
                pressedMediaId = null
                mediaLongFired = false
                pageSwipeNext = null
                pageSwipeFired = false
                draggingHandle = 0
                fixedSelectionCaret = null
                longPressAnchor = null
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun bringCaretIntoView() {
        val p = buildPageIfNeeded() ?: return
        val s = editorSession ?: return
        val geo = s.caret?.let { p.resolveCaret(it) } ?: return
        val scroll = parent as? ScrollView ?: return
        val top = paddingTop + geo.top
        val bottom = paddingTop + geo.bottom
        val visTop = scroll.scrollY.toFloat()
        val visBottom = visTop + scroll.height.toFloat()
        if (bottom > visBottom) {
            scroll.smoothScrollTo(0, (bottom - scroll.height + (24f * density).toInt()).toInt().coerceAtLeast(0))
        } else if (top < visTop) {
            scroll.smoothScrollTo(0, (top - (12f * density).toInt()).toInt().coerceAtLeast(0))
        }
    }

    private fun showKeyboard() {
        try {
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            val shown = imm.showSoftInput(this, InputMethodManager.SHOW_IMPLICIT)
            if (!shown) {
                // 首次请求偶尔发生在窗口/焦点尚未稳定时；补一次延迟请求，不 toggle 以免反把键盘收起
                postDelayed({
                    try {
                        if (isFocused) imm.showSoftInput(this, InputMethodManager.SHOW_IMPLICIT)
                    } catch (_: Throwable) {}
                }, 70L)
            }
        } catch (_: Throwable) {
        }
    }

    override fun onFocusChanged(gainedFocus: Boolean, direction: Int, previouslyFocusedRect: android.graphics.Rect?) {
        super.onFocusChanged(gainedFocus, direction, previouslyFocusedRect)
        removeCallbacks(blinkRunnable)
        if (gainedFocus && editorSession?.caret != null) {
            resetBlink()
            restartInput()
        } else if (inputConnection != null) {
            restartInput()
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
        val sel = editorSession?.imeCursorOffsets()
        outAttrs.initialSelStart = sel?.first ?: 0
        outAttrs.initialSelEnd = sel?.second ?: 0
        val ic = EditorInputConnection(this)
        inputConnection = ic
        return ic
    }

    // ─────────────── 输入法桥回调（internal，仅 EditorInputConnection 用） ───────────────

    internal fun imeCommit(text: String, newCursorPosition: Int = 1) {
        clearComposition()
        val s = editorSession ?: return
        val p = buildPageIfNeeded()
        if (s.insertAutoPairedText(text, p, newCursorPosition)) afterDocumentChanged()
    }

    internal fun imeSetComposing(text: String, newCursorPosition: Int = 1) {
        composingText = text
        composingNewCursorPosition = newCursorPosition
        resetBlink()
        invalidate()
    }

    internal fun imeFinishComposing() {
        if (composingText.isNotEmpty()) {
            val text = composingText
            val ncp = composingNewCursorPosition
            composingText = ""
            composingNewCursorPosition = 1
            val s = editorSession ?: return
            val p = buildPageIfNeeded()
            if (s.insertAutoPairedText(text, p, ncp)) afterDocumentChanged()
        } else {
            composingNewCursorPosition = 1
            invalidate()
        }
    }

    internal fun imeSetSelection(start: Int, end: Int): Boolean {
        val s = editorSession ?: return false
        if (s.applyImeSelection(start, end)) {
            resetBlink()
            invalidate()
            onCaretChanged?.invoke(s.caret)
            onSelectionChanged?.invoke()
        }
        // 输入连接本身仍有效：越界/跨块偏移忽略即可，不返回 false 让 IME 误以为连接失效。
        notifyImeSelection()
        return true
    }

    internal fun imeDelete(beforeIn: Int, after: Int, codePoints: Boolean = false) {
        val s = editorSession ?: return
        var before = beforeIn
        if (composingText.isNotEmpty() && before > 0) {
            before = dropComposingTail(before, codePoints)
            if (before <= 0 && after <= 0) {
                invalidate()
                return
            }
        }
        // 行首闭合标点：光标停在它左边按删除/退格时，不删字，改为把它手动挂回上一行末尾。
        if (before + after > 0 && !s.hasSelection()) {
            val pos = s.caret
            val bid = pos?.blockId
            if (pos != null && bid != null) {
                val block = s.article.blocks[bid] as? com.sideroca.shinian.core.model.TextBlock
                val at = pos.offsetInBlock.coerceIn(0, block?.text?.length ?: 0)
                if (block != null && at in block.text.indices) {
                    val cp = Character.codePointAt(block.text, at)
                    val cpLen = Character.charCount(cp)
                    val beforeCharIsNewline = at > 0 && block.text[at - 1] == '\n'
                    val p = buildPageIfNeeded()
                    val line = p?.streams?.asSequence()?.flatMap { it.lines.asSequence() }
                        ?.firstOrNull { it.blockId == bid && it.startOffset == at }
                    if (line != null && line.rowIndex > 0 && !beforeCharIsNewline &&
                        com.sideroca.shinian.core.layout.PunctuationRules.isHangable(cp)
                    ) {
                        if (s.setHangToPrevLine(bid, at, at + cpLen, true)) {
                            afterDocumentChanged()
                            invalidate()
                            return
                        }
                    }
                }
            }
        }
        // 删字即焚：删除前先算好要删字符的屏幕位置，交给 Activity 叠粒子层
        if (before > 0) notifyTextDeleteFx(s, before, backward = true, codePoints = codePoints)
        if (after > 0) notifyTextDeleteFx(s, after, backward = false, codePoints = codePoints)
        val beforeChanged = if (before > 0) {
            if (codePoints) s.deleteBackward(before) else s.deleteBackwardUtf16(before)
        } else false
        val afterChanged = if (after > 0) {
            if (codePoints) s.deleteForward(after) else s.deleteForwardUtf16(after)
        } else false
        if (beforeChanged || afterChanged) afterDocumentChanged()
    }

    private fun notifyTextDeleteFx(s: EditorSession, count: Int, backward: Boolean, codePoints: Boolean) {
        val cb = onTextDeleteFx ?: return
        val pos = s.caret ?: return
        val bid = pos.blockId ?: return
        val block = s.article.blocks[bid] as? com.sideroca.shinian.core.model.TextBlock ?: return
        val at = pos.offsetInBlock.coerceIn(0, block.text.length)
        var start = at
        var end = at
        if (backward) {
            start = at
            if (codePoints) {
                repeat(count) { if (start > 0) start = block.text.offsetByCodePoints(start, -1) }
            } else {
                start = (at - count).coerceAtLeast(0)
                if (start > 0 && start < block.text.length &&
                    Character.isLowSurrogate(block.text[start]) &&
                    Character.isHighSurrogate(block.text[start - 1])
                ) start--
            }
        } else {
            end = at
            if (codePoints) {
                repeat(count) { if (end < block.text.length) end = block.text.offsetByCodePoints(end, 1) }
            } else {
                end = (at + count).coerceAtMost(block.text.length)
                if (end in 1 until block.text.length &&
                    Character.isHighSurrogate(block.text[end - 1]) &&
                    Character.isLowSurrogate(block.text[end])
                ) end++
            }
        }
        if (start >= end) return
        // 行内对象在原文里是私用区占位字符（如 \uE004），直接拿去燃烧会画成豆腐块“[]”；
        // 换成可读的短标签（音频 ♪ / 折叠 折 / 公式 式…）保持每个 glyph 一个字符。
        val sb = StringBuilder()
        for (i in start until end) {
            val ch = block.text[i]
            if (ch == '\n' || ch == '\r') continue
            val obj = block.objects.firstOrNull { i >= it.start && i < it.end }
            if (obj != null) {
                sb.append(
                    when (obj.kind) {
                        "audio" -> "♪"
                        "fold" -> "折"
                        "math" -> "式"
                        "link" -> "链"
                        else -> "物"
                    }
                )
            } else sb.append(ch)
        }
        val snippet = sb.toString()
        if (snippet.isEmpty()) return
        val page = buildPageIfNeeded() ?: return
        val padL = paddingLeft.toFloat()
        val padT = paddingTop.toFloat()
        val items = ArrayList<com.sideroca.shinian.fx.BurnFx.GlyphPos>()
        for (st in page.streams) for (line in st.lines) {
            if (line.blockId != bid) continue
            for (g in line.glyphs) {
                val gs = maxOf(g.from, start)
                val ge = minOf(g.to, end)
                if (ge <= gs) continue
                val denom = (g.to - g.from).coerceAtLeast(1).toFloat()
                // 页面坐标从 View 的 padding 之后开始绘制；BurnFx 字符粒子按字形左边缘起笔
                val leftFrac = (gs - g.from) / denom
                val cx = padL + g.x + g.width * leftFrac
                val cy = padT + line.baseline + (g.ascent + g.descent) * 0.5f
                val size = (g.descent - g.ascent).coerceAtLeast(8f)
                items.add(com.sideroca.shinian.fx.BurnFx.GlyphPos(cx, cy, size))
            }
        }
        if (items.isNotEmpty()) cb(snippet, items)
    }

    internal fun imeNewline() {
        // 组合输入中按回车：先把未提交的 composing 文本落入正文，再换行；
        // 旧代码 clearComposition() 直接丢掉组合文本。
        if (composingText.isNotEmpty()) imeFinishComposing() else clearComposition()
        val s = editorSession ?: return
        val p = buildPageIfNeeded()
        if (s.insertNewline(p)) afterDocumentChanged()
    }

    internal fun imeTextBefore(max: Int): CharSequence {
        // IME 认为 composing 文本已经在缓冲区里：返回“光标前原文 + composing”，长度截到最后 max 个 UTF-16 单元。
        val base = editorSession?.textBeforeCursor(if (max > 0) max else (1 shl 20))?.toString().orEmpty()
        val total = base + composingText
        return if (max > 0 && total.length > max) total.substring(total.length - max) else total
    }

    internal fun imeTextAfter(max: Int): CharSequence =
        editorSession?.textAfterCursor(if (max > 0) max else (1 shl 20)) ?: ""

    internal fun imeSelectedText(): CharSequence? =
        editorSession?.selectedTextForCopy()?.takeIf { it.isNotEmpty() }

    /** 从 composing 尾部删掉 count 个 UTF-16 单元/码点；返回还需要从正文删的剩余数。 */
    private fun dropComposingTail(count: Int, codePoints: Boolean): Int {
        if (composingText.isEmpty() || count <= 0) return count
        if (codePoints) {
            var used = 0
            var i = composingText.length
            while (i > 0 && used < count) {
                i = composingText.offsetByCodePoints(i, -1)
                used++
            }
            composingText = composingText.substring(0, i)
            return count - used
        }
        val take = minOf(count, composingText.length)
        composingText = composingText.dropLast(take)
        return count - take
    }

    private fun clearComposition() {
        if (composingText.isNotEmpty()) composingText = ""
        composingNewCursorPosition = 1
    }

    /** 输入法维护的选区可能停在旧的块内偏移；文档/光标变化后同步过去，避免 IME 把光标摆错。 */
    private fun notifyImeSelection() {
        val s = editorSession ?: return
        val sel = s.imeCursorOffsets() ?: return
        try {
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.updateSelection(this, sel.first, sel.second, -1, -1)
        } catch (_: Throwable) {
        }
    }

    private fun afterDocumentChanged() {
        val s = editorSession ?: return
        // 不再按当前可见高度自动切页：页长本来就可以一屏到多屏不等，分页/翻页要作为独立开关状态机执行。
        // （旧的自动跨页会把内容随手切到新页，还会多出一层撤销；先恢复“写超一屏继续往下滚”的行为。）
        invalidatePageCache()
        resetBlink()
        // 页面高度未变（常见：同一行内输入/删字）不 requestLayout，避免每次按键整页 measure/layout。
        val p = buildPageIfNeeded()
        var desiredForDiag = -1
        val needLayout = if (p != null && width > 0) {
            val desired = (paddingTop + paddingBottom + pageContentHeight(p) + 0.5f).toInt()
                .coerceAtLeast(minimumHeight).coerceAtLeast(1)
            desiredForDiag = desired
            desired != measuredHeight
        } else true
        lastDocumentDesiredHeight = desiredForDiag
        if (needLayout) {
            requestLayout()
        } else if (EditorPerfCounters.enabled) {
            EditorPerfCounters.requestLayoutSkipped++
        }
        invalidate()
        notifyImeSelection()
        onArticleChanged?.invoke(s.article)
        onCaretChanged?.invoke(s.caret)
        onSelectionChanged?.invoke()
        post { postLayoutChanged() }
        post { bringCaretIntoView() }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        postLayoutChanged()
    }
}

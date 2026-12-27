package com.sideroca.shinian

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.util.AttributeSet
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import androidx.core.content.ContextCompat
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sqrt

/**
 * 无限缩放画布（MVP）：把每篇未删除笔记画成一个 FlowBlock 气泡。
 *
 * 交互：
 *  · 单指按在空白处拖动 → 平移视口（不夹纸边）
 *  · 单指按在块上拖动 → 移动块（位置写入独立 prefs，不碰 note.x/y/homepage）
 *  · 双指 → 捏合缩放（0.02~8x，保持捏合中心下的世界点不动）+ 同步平移
 *  · 单击/双击块 → 回调打开 FlowEditActivity
 *  · 双指旋转 → 可选（rotationGestureEnabled，默认关）
 *
 * LOD：
 *  · near (scale >= 0.55)：直接用 FlowLayout/FlowTextPainter 矢量绘制
 *  · mid  (0.18 ~ 0.55)：懒生成并缓存块位图
 *  · far  (< 0.18)：只画气泡/线框 + 标题 + 正文色块
 *  切换带迟滞（见 [CanvasLodPolicy]）。
 */
class InfiniteCanvasView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    /** 单击块（打开编辑器） */
    var onBlockTap: ((FlowBlockModel) -> Unit)? = null
    /** 双击块（同样打开编辑器；Activity 里两者都接） */
    var onBlockDoubleTap: ((FlowBlockModel) -> Unit)? = null
    /** 视口变化（平移/缩放/旋转/Fit） */
    var onViewportChanged: ((ViewportState) -> Unit)? = null
    /** 坐标已落盘 */
    var onPlacementsSaved: ((Int) -> Unit)? = null

    /** 块宽策略：默认固定 260dp；预留"按首行定宽"的替换点。 */
    var widthPolicy: BlockWidthPolicy = FixedBlockWidthPolicy()

    /** 可选旋转接口：默认关闭（2D 平面 MVP）。 */
    var rotationGestureEnabled: Boolean = false

    val viewport = ViewportState()

    private val density = resources.displayMetrics.density
    private fun dp(v: Float): Float = v * density

    private val blocks = ArrayList<FlowBlockModel>()
    private val placements = LinkedHashMap<Long, BlockPlacement>()

    val allBlocks: List<FlowBlockModel> get() = blocks
    fun blockCount(): Int = blocks.size

    // ───────────────────────── 颜色 / 画笔 ─────────────────────────

    private fun themeColor(attr: Int, fallback: Int): Int {
        return try {
            val tv = TypedValue()
            if (context.theme.resolveAttribute(attr, tv, true)) {
                if (tv.type >= TypedValue.TYPE_FIRST_COLOR_INT && tv.type <= TypedValue.TYPE_LAST_COLOR_INT) {
                    return tv.data
                }
                if (tv.resourceId != 0) return ContextCompat.getColor(context, tv.resourceId)
            }
            fallback
        } catch (_: Throwable) {
            fallback
        }
    }

    private val bgColor: Int = try { Settings.paperColor("page") } catch (_: Throwable) { 0xFFF6F2E8.toInt() }
    private val cardColor = themeColor(R.attr.cCard, 0xFFFFFFFF.toInt())
    private val inkColor = themeColor(R.attr.cInk, 0xFF2B2B2B.toInt())
    private val subColor = themeColor(R.attr.cSub, 0xFF8A8A8A.toInt())
    private val lineColor = themeColor(R.attr.cLine, 0x33000000)
    private val accentColor = themeColor(R.attr.cAccent, 0xFFB07A3A.toInt())

    private val padH = dp(CanvasBlockMetrics.PAD_H_DP)
    private val padV = dp(CanvasBlockMetrics.PAD_V_DP)
    private val corner = dp(CanvasBlockMetrics.CORNER_DP)
    private val titleGap = dp(CanvasBlockMetrics.TITLE_GAP_DP)
    private val pageGap = dp(CanvasBlockMetrics.PAGE_GAP_DP)
    private val bodyFontPx = dp(CanvasBlockMetrics.BODY_SIZE_DP)

    private val basePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { isSubpixelText = true }
    private lateinit var measurer: AndroidFlowMeasurer
    private lateinit var flowLayout: FlowLayout
    private lateinit var painter: FlowTextPainter
    private var paintersReady = false

    private val frameFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = cardColor
    }
    private val frameStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1f).coerceAtLeast(1f)
        color = lineColor
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0x16000000
    }
    private val farTintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(28, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
    }
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = subColor
        textSize = dp(14f)
        textAlign = Paint.Align.CENTER
    }
    private val dstRect = RectF()
    private val srcRect = android.graphics.Rect()

    // ───────────────────────── LOD / 缓存 ─────────────────────────

    private class MidEntry(val version: String, val bitmap: Bitmap)

    private val midBitmaps = HashMap<Long, MidEntry>()
    private var lodState: CanvasLod? = null
    private var frameMidBudget = 0

    /** 当前 LOD（带迟滞状态）。 */
    val lod: CanvasLod get() = CanvasLodPolicy.levelFor(viewport.scale, lodState)

    fun midCacheCount(): Int = midBitmaps.size

    fun clearCaches() {
        for (e in midBitmaps.values) {
            try { e.bitmap.recycle() } catch (_: Throwable) {}
        }
        midBitmaps.clear()
    }

    // ───────────────────────── 触摸状态 ─────────────────────────

    private enum class TouchMode { NONE, PRESS_BLOCK, PRESS_BLANK, DRAG_BLOCK, PAN, PINCH }

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val doubleTapTimeout = ViewConfiguration.getDoubleTapTimeout().toLong()
    private var mode = TouchMode.NONE
    private var activePointerId = MotionEvent.INVALID_POINTER_ID
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var slopPassed = false
    private var dragBlock: FlowBlockModel? = null
    private var dragGrabWorldX = 0f
    private var dragGrabWorldY = 0f
    private var lastTapTime = 0L
    private var lastTapBlockId = -1L

    private var pinchLastMidX = 0f
    private var pinchLastMidY = 0f
    private var pinchLastDist = 0f
    private var pinchLastAngle = 0f

    init {
        isClickable = true
        isFocusable = true
        rebuildPainters()
    }

    private fun rebuildPainters() {
        try {
            basePaint.textSize = bodyFontPx
            basePaint.color = inkColor
            basePaint.typeface = Fonts.typeface(context, Settings.editorFont())
            measurer = AndroidFlowMeasurer(basePaint, bodyFontPx)
            flowLayout = FlowLayout(measurer)
            painter = FlowTextPainter(basePaint, bodyFontPx)
            paintersReady = true
        } catch (t: Throwable) {
            Logs.e("InfiniteCanvasView", t, "初始化 Flow 画笔失败")
            paintersReady = false
        }
    }

    // ───────────────────────── 数据加载 / 测量 ─────────────────────────

    /**
     * 用一组未删除笔记刷新画布块。
     *  · 内容未变的块复用已有排版结果（避免重复解码图片）。
     *  · 坐标只读写 [BlockPlacementStore]；缺失坐标的块用默认 48/36dp 网格补齐并立即落盘。
     */
    fun setNotes(notes: List<Note>) {
        val loaded = BlockPlacementStore.load(context, density)
        placements.clear()
        placements.putAll(loaded)

        val oldById = blocks.associateBy { it.noteId }
        val next = ArrayList<FlowBlockModel>()
        for (n in notes) {
            if (n.deletedAt != 0L) continue
            val old = oldById[n.id]
            val reuse = old != null && old.updatedAt == n.updatedAt && old.title == n.title && old.contentJson == n.content
            val b = if (reuse) old!! else FlowBlockModel(n.id, n.title, n.content, BlockPlacement(), n.updatedAt)
            next.add(b)
        }
        blocks.clear()
        blocks.addAll(next)

        measureAllBlocks()

        // 缺失坐标 → 默认网格（间距 48/36dp）
        var assignedNew = false
        val missing = blocks.filter { !placements.containsKey(it.noteId) }
        if (missing.isNotEmpty()) {
            val grid = BlockAutoLayout.grid(
                blocks.map { BlockSize(it.noteId, it.widthPx, it.heightPx) }, density
            )
            for (b in blocks) {
                if (!placements.containsKey(b.noteId)) {
                    val p = grid[b.noteId] ?: BlockPlacement()
                    placements[b.noteId] = p
                    assignedNew = true
                }
            }
        }
        for (b in blocks) {
            val p = placements[b.noteId] ?: BlockPlacement().also { placements[b.noteId] = it }
            b.placement = p
        }
        if (assignedNew) persistPlacements()

        // 清理失效位图缓存
        val alive = blocks.associate { it.noteId to it.contentVersion }
        val it = midBitmaps.entries.iterator()
        while (it.hasNext()) {
            val e = it.next()
            if (alive[e.key] != e.value.version) {
                try { e.value.bitmap.recycle() } catch (_: Throwable) {}
                it.remove()
            }
        }
        syncLod()
        invalidate()
    }

    private fun measureAllBlocks() {
        for (b in blocks) measureBlock(b)
    }

    private fun firstContentLine(b: FlowBlockModel): String? {
        if (b.contentJson.isBlank()) return null
        val raw = try { RichText.rawText(b.contentJson) } catch (_: Throwable) { "" }
        return raw.lineSequence()
            .map { it.replace(Doc.PH.toString(), " ").trim() }
            .firstOrNull { it.isNotEmpty() }
    }

    private fun measureBlock(b: FlowBlockModel) {
        // 1) 块宽（首行定宽接口预留；固定 260dp 时不看 firstLine）
        val firstLine = firstContentLine(b) ?: b.title
        b.widthPx = widthPolicy.widthPx(firstLine, density).coerceAtLeast(dp(96f))

        // 2) 标题（1 行省略）
        val contentWidth = (b.widthPx - padH * 2f).coerceAtLeast(1f)
        val titleText = b.title.trim().ifEmpty { "（无标题）" }
        val titlePaint = TextPaint(basePaint).apply {
            textSize = dp(CanvasBlockMetrics.TITLE_SIZE_DP)
            typeface = try { Typeface.create(basePaint.typeface, Typeface.BOLD) } catch (_: Throwable) { Typeface.DEFAULT_BOLD }
            color = if (b.title.isBlank()) subColor else inkColor
        }
        val tl = try {
            StaticLayout.Builder.obtain(titleText, 0, titleText.length, titlePaint, contentWidth.toInt().coerceAtLeast(1))
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setMaxLines(1)
                .setEllipsize(TextUtils.TruncateAt.END)
                .setIncludePad(false)
                .setLineSpacing(0f, 1f)
                .build()
        } catch (t: Throwable) {
            Logs.e("InfiniteCanvasView", t, "标题排版失败 note=${b.noteId}")
            null
        }
        b.titleLayout = tl
        b.titleHeightPx = (tl?.height?.toFloat() ?: dp(CanvasBlockMetrics.TITLE_SIZE_DP + 4f))

        // 3) 正文（RichText → FlowLayout；图/GIF/视频静态首帧由现有 span 处理）
        var contentH = 0f
        var res: FlowLayout.Result? = null
        var spanned: Spanned? = null
        if (paintersReady && b.contentJson.isNotBlank()) {
            try {
                val ch = RichText.fromJsonOrNull(context, b.contentJson, density) ?: SpannableStringBuilder("")
                spanned = ch as? Spanned ?: SpannableStringBuilder(ch)
                if (spanned.isNotEmpty() && contentWidth > 1f && bodyFontPx > 0f) {
                    val cfg = FlowLayout.Config(
                        contentWidth = contentWidth,
                        baseFontPx = bodyFontPx,
                        lineSpacingMultiplier = 1.05f
                    )
                    res = flowLayout.layout(spanned, cfg)
                    val pages = res.pages
                    for (i in pages.indices) {
                        contentH += pages[i].height
                        if (i < pages.size - 1) contentH += pageGap
                    }
                }
            } catch (t: Throwable) {
                Logs.e("InfiniteCanvasView", t, "正文排版失败 note=${b.noteId}")
                res = null
                contentH = 0f
            }
        }
        b.spans = spanned
        b.layout = res
        b.contentHeightPx = contentH
        b.heightPx = padV * 2f + b.titleHeightPx + (if (contentH > 0f) titleGap else 0f) + contentH
        b.contentVersion = "${titleText.hashCode()}|${b.contentJson.hashCode()}|${b.widthPx.toInt()}|${b.heightPx.toInt()}|${bodyFontPx.toInt()}|$inkColor"
    }

    private fun persistPlacements() {
        for (b in blocks) placements[b.noteId] = b.placement
        if (BlockPlacementStore.save(context, placements, density)) {
            onPlacementsSaved?.invoke(placements.size)
        }
    }

    private fun syncLod() {
        lodState = CanvasLodPolicy.levelFor(viewport.scale, lodState)
    }

    private fun notifyViewport() {
        syncLod()
        onViewportChanged?.invoke(viewport)
        invalidate()
    }

    // ───────────────────────── 视口 API ─────────────────────────

    private var pendingFit = false

    /** Fit 全部块到视口（带 24dp 边距）。视图尚未测量时延后到 onSizeChanged。 */
    fun fitAll() {
        val vw = width.toFloat()
        val vh = height.toFloat()
        if (vw <= 0f || vh <= 0f) {
            pendingFit = true
            return
        }
        val bounds = CanvasBounds.union(blocks.map { it.toRect().rotatedBounds() })
        if (bounds == null) {
            viewport.reset()
        } else {
            viewport.fit(bounds, vw, vh, paddingPx = dp(CanvasBlockMetrics.FIT_PADDING_DP))
        }
        syncLod()
        onViewportChanged?.invoke(viewport)
        invalidate()
    }

    /** 重置 100%（保持当前视口中心）。 */
    fun resetZoom100() {
        viewport.setScale(1f)
        notifyViewport()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (pendingFit && w > 0 && h > 0) {
            pendingFit = false
            fitAll()
        }
    }

    /** 屏幕坐标命中块（最上层）。 */
    fun hitTestScreen(screenX: Float, screenY: Float): FlowBlockModel? {
        val rect = CanvasHitTest.hitScreen(viewport, width.toFloat(), height.toFloat(), blockRects(), screenX, screenY)
            ?: return null
        return blocks.firstOrNull { it.noteId == rect.id }
    }

    private fun blockRects(): List<BlockRect> = blocks.map { it.toRect() }

    // ───────────────────────── 绘制 ─────────────────────────

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val vw = width.toFloat()
        val vh = height.toFloat()
        canvas.drawColor(bgColor)
        syncLod()
        drawGrid(canvas, vw, vh)

        if (blocks.isEmpty()) {
            canvas.drawText("没有可显示的笔记", vw / 2f, vh / 2f, hintPaint)
            return
        }

        val visible = viewport.visibleWorldBounds(vw, vh, marginPx = 8f * density)
        val level = lod
        frameMidBudget = 3

        canvas.save()
        canvas.translate(vw / 2f, vh / 2f)
        canvas.rotate(viewport.rotationDeg)
        canvas.scale(viewport.scale, viewport.scale)
        canvas.translate(-viewport.centerX, -viewport.centerY)

        for (b in blocks) {
            if (!intersects(b.toRect().rotatedBounds(), visible)) continue
            when (level) {
                CanvasLod.NEAR -> drawBlockVector(canvas, b, withContent = true)
                CanvasLod.MID -> drawBlockMid(canvas, b)
                CanvasLod.FAR -> drawBlockFar(canvas, b)
            }
        }
        canvas.restore()
    }

    private fun intersects(a: CanvasBounds, b: CanvasBounds): Boolean =
        a.right >= b.left && a.left <= b.right && a.bottom >= b.top && a.top <= b.bottom

    private fun drawGrid(canvas: Canvas, vw: Float, vh: Float) {
        if (vw <= 0f || vh <= 0f) return
        val visible = viewport.visibleWorldBounds(vw, vh)
        var spacing = 48f * density
        // 屏幕上的格子间距保持在 [28dp, 160dp] 之间，避免过密/过疏
        var guard = 0
        while (spacing * viewport.scale < 28f * density && guard++ < 30) spacing *= 2f
        guard = 0
        while (spacing * viewport.scale > 160f * density && guard++ < 30) spacing /= 2f
        if (spacing <= 0f || !spacing.isFinite()) return

        val startX = kotlin.math.floor(visible.left / spacing) * spacing
        val startY = kotlin.math.floor(visible.top / spacing) * spacing
        val maxLines = 220
        var count = 0
        gridPaint.strokeWidth = 1f / viewport.scale.coerceAtLeast(0.0001f)

        canvas.save()
        canvas.translate(vw / 2f, vh / 2f)
        canvas.rotate(viewport.rotationDeg)
        canvas.scale(viewport.scale, viewport.scale)
        canvas.translate(-viewport.centerX, -viewport.centerY)

        var x = startX
        while (x <= visible.right && count < maxLines) {
            canvas.drawLine(x, visible.top, x, visible.bottom, gridPaint)
            x += spacing
            count++
        }
        var y = startY
        while (y <= visible.bottom && count < maxLines * 2) {
            canvas.drawLine(visible.left, y, visible.right, y, gridPaint)
            y += spacing
            count++
        }
        canvas.restore()
    }

    /** 矢量绘制（NEAR 直接绘制；MID 位图生成也复用它）。 */
    private fun drawBlockVector(canvas: Canvas, b: FlowBlockModel, withContent: Boolean) {
        val l = b.placement.x
        val t = b.placement.y
        val r = l + b.widthPx
        val bot = t + b.heightPx
        canvas.drawRoundRect(l, t, r, bot, corner, corner, frameFillPaint)
        canvas.drawRoundRect(l, t, r, bot, corner, corner, frameStrokePaint)

        if (b.titleHeightPx > 0f) {
            canvas.save()
            canvas.translate(l + padH, t + padV)
            b.titleLayout?.draw(canvas)
            canvas.restore()
        }

        val res = b.layout
        val spans = b.spans
        if (withContent && res != null && spans != null) {
            val contentTop = t + padV + b.titleHeightPx + titleGap
            canvas.save()
            canvas.clipRect(l, t, r, bot)
            canvas.translate(l + padH, contentTop)
            var y = 0f
            val pages = res.pages
            for (i in pages.indices) {
                val p = pages[i]
                canvas.save()
                canvas.translate(0f, y)
                painter.drawPage(canvas, res, p)
                canvas.restore()
                y += p.height + pageGap
            }
            canvas.restore()
        }
    }

    private fun midQualityFor(w: Float, h: Float): Float {
        if (w <= 0f || h <= 0f) return 0.5f
        var q = 0.5f
        val longSide = max(w, h)
        if (longSide * q > 1024f) q = 1024f / longSide
        val px = w * q * h * q
        if (px > 1_500_000f) q *= sqrt(1_500_000f / px)
        return q.coerceIn(0.04f, 0.5f)
    }

    /** mid LOD：按需生成块位图（带每帧预算，避免一次卡顿）。 */
    private fun midBitmapFor(b: FlowBlockModel): Bitmap? {
        val version = b.contentVersion
        val existing = midBitmaps[b.noteId]
        if (existing != null && existing.version == version) return existing.bitmap
        if (existing != null) {
            try { existing.bitmap.recycle() } catch (_: Throwable) {}
            midBitmaps.remove(b.noteId)
        }
        if (frameMidBudget <= 0) {
            postInvalidateOnAnimation()
            return null
        }
        if (b.widthPx <= 0f || b.heightPx <= 0f) return null
        try {
            val q = midQualityFor(b.widthPx, b.heightPx)
            val bw = ceil(b.widthPx * q).toInt().coerceAtLeast(1)
            val bh = ceil(b.heightPx * q).toInt().coerceAtLeast(1)
            val bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            c.scale(q, q)
            c.translate(-b.placement.x, -b.placement.y)
            drawBlockVector(c, b, withContent = true)
            midBitmaps[b.noteId] = MidEntry(version, bmp)
            frameMidBudget--
            return bmp
        } catch (t: Throwable) {
            Logs.e("InfiniteCanvasView", t, "生成 mid 位图失败 note=${b.noteId}")
            return null
        }
    }

    private fun drawBlockMid(canvas: Canvas, b: FlowBlockModel) {
        val bmp = midBitmapFor(b)
        if (bmp != null) {
            dstRect.set(b.placement.x, b.placement.y, b.placement.x + b.widthPx, b.placement.y + b.heightPx)
            srcRect.set(0, 0, bmp.width, bmp.height)
            canvas.drawBitmap(bmp, srcRect, dstRect, bitmapPaint)
        } else {
            // 预算用完/生成失败：本帧退回矢量绘制
            drawBlockVector(canvas, b, withContent = true)
        }
    }

    /** far LOD：只画气泡/线框 + 标题 + 正文色块。 */
    private fun drawBlockFar(canvas: Canvas, b: FlowBlockModel) {
        val l = b.placement.x
        val t = b.placement.y
        val r = l + b.widthPx
        val bot = t + b.heightPx
        canvas.drawRoundRect(l, t, r, bot, corner, corner, frameFillPaint)
        canvas.drawRoundRect(l, t, r, bot, corner, corner, frameStrokePaint)

        if (b.titleHeightPx > 0f) {
            canvas.save()
            canvas.translate(l + padH, t + padV)
            b.titleLayout?.draw(canvas)
            canvas.restore()
        }
        val contentTop = t + padV + b.titleHeightPx + titleGap
        val contentBottom = bot - padV
        if (contentBottom > contentTop + 1f) {
            canvas.drawRoundRect(l + padH, contentTop, r - padH, contentBottom, dp(4f), dp(4f), farTintPaint)
        }
    }

    // ───────────────────────── 触摸：平移 / 缩放 / 拖块 / 点击 ─────────────────────────

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> onDown(event)
            MotionEvent.ACTION_POINTER_DOWN -> onPointerDown(event)
            MotionEvent.ACTION_MOVE -> onMove(event)
            MotionEvent.ACTION_POINTER_UP -> onPointerUp(event)
            MotionEvent.ACTION_UP -> onUp(event)
            MotionEvent.ACTION_CANCEL -> onCancel()
            else -> {}
        }
        return true
    }

    private fun onDown(event: MotionEvent) {
        activePointerId = event.getPointerId(0)
        downX = event.x
        downY = event.y
        lastX = downX
        lastY = downY
        slopPassed = false
        pinchLastDist = 0f
        val hit = hitTestScreen(downX, downY)
        if (hit != null) {
            mode = TouchMode.PRESS_BLOCK
            dragBlock = hit
            val w = viewport.screenToWorld(downX, downY, width.toFloat(), height.toFloat())
            dragGrabWorldX = w[0] - hit.placement.x
            dragGrabWorldY = w[1] - hit.placement.y
        } else {
            mode = TouchMode.PRESS_BLANK
            dragBlock = null
        }
    }

    private fun onPointerDown(event: MotionEvent) {
        if (event.pointerCount < 2) return
        // 如果已经拖动过块，先落盘再切到双指手势
        if (mode == TouchMode.DRAG_BLOCK) persistPlacements()
        mode = TouchMode.PINCH
        dragBlock = null
        initPinch(event)
    }

    private fun initPinch(event: MotionEvent) {
        val x0 = event.getX(0); val y0 = event.getY(0)
        val x1 = event.getX(1); val y1 = event.getY(1)
        pinchLastMidX = (x0 + x1) / 2f
        pinchLastMidY = (y0 + y1) / 2f
        pinchLastDist = hypot(x1 - x0, y1 - y0)
        pinchLastAngle = Math.toDegrees(atan2((y1 - y0).toDouble(), (x1 - x0).toDouble())).toFloat()
    }

    private fun onMove(event: MotionEvent) {
        if (event.pointerCount >= 2) {
            if (mode != TouchMode.PINCH || pinchLastDist <= 0f) {
                mode = TouchMode.PINCH
                dragBlock = null
                initPinch(event)
                return
            }
            val x0 = event.getX(0); val y0 = event.getY(0)
            val x1 = event.getX(1); val y1 = event.getY(1)
            val midX = (x0 + x1) / 2f
            val midY = (y0 + y1) / 2f
            val dist = hypot(x1 - x0, y1 - y0)
            val angle = Math.toDegrees(atan2((y1 - y0).toDouble(), (x1 - x0).toDouble())).toFloat()
            val vw = width.toFloat()
            val vh = height.toFloat()

            // 先跟随双指中点平移，再以中点为不动点缩放
            viewport.panByScreen(midX - pinchLastMidX, midY - pinchLastMidY)
            if (dist > 0f && pinchLastDist > 0f) {
                viewport.zoomAt(midX, midY, dist / pinchLastDist, vw, vh)
            }
            if (rotationGestureEnabled) {
                var da = angle - pinchLastAngle
                while (da > 180f) da -= 360f
                while (da < -180f) da += 360f
                if (da.isFinite()) viewport.rotateBy(da)
            }
            pinchLastMidX = midX
            pinchLastMidY = midY
            pinchLastDist = dist
            pinchLastAngle = angle
            notifyViewport()
            return
        }

        // 单指
        val idx = event.findPointerIndex(activePointerId).let { if (it < 0) 0 else it }
        if (activePointerId == MotionEvent.INVALID_POINTER_ID || event.getPointerId(idx) != activePointerId) {
            activePointerId = event.getPointerId(idx)
            lastX = event.getX(idx)
            lastY = event.getY(idx)
        }
        val x = event.getX(idx)
        val y = event.getY(idx)
        val dx = x - lastX
        val dy = y - lastY
        lastX = x
        lastY = y
        if (!slopPassed && hypot((x - downX).toDouble(), (y - downY).toDouble()) > touchSlop) {
            slopPassed = true
        }

        when (mode) {
            TouchMode.PRESS_BLOCK -> {
                val b = dragBlock ?: return
                if (slopPassed) {
                    mode = TouchMode.DRAG_BLOCK
                    // 用当前点到按下点的整段位移，避免丢掉 slop 之前的一点位移
                    moveDraggedBlock(b, x - downX, y - downY)
                }
            }
            TouchMode.DRAG_BLOCK -> {
                val b = dragBlock ?: return
                moveDraggedBlock(b, x - downX, y - downY)
            }
            TouchMode.PRESS_BLANK, TouchMode.PAN -> {
                if (slopPassed) {
                    mode = TouchMode.PAN
                    viewport.panByScreen(dx, dy)
                    notifyViewport()
                }
            }
            TouchMode.PINCH -> {
                // 从双指退回单指：切成平移
                mode = TouchMode.PAN
                slopPassed = true
            }
            TouchMode.NONE -> {}
        }
    }

    /** 拖动块：世界位移 = 屏幕点（按下时抓取偏移）随视口换算。 */
    private fun moveDraggedBlock(b: FlowBlockModel, totalDxScreen: Float, totalDyScreen: Float) {
        val w = viewport.screenToWorld(downX + totalDxScreen, downY + totalDyScreen, width.toFloat(), height.toFloat())
        b.placement.x = w[0] - dragGrabWorldX
        b.placement.y = w[1] - dragGrabWorldY
        placements[b.noteId] = b.placement
        invalidate()
    }

    private fun onPointerUp(event: MotionEvent) {
        if (mode != TouchMode.PINCH) return
        if (event.pointerCount >= 2) {
            val upIdx = event.actionIndex
            val upId = event.getPointerId(upIdx)
            // 找剩下的那根手指
            var remainIdx = -1
            for (i in 0 until event.pointerCount) {
                if (i != upIdx) { remainIdx = i; break }
            }
            if (remainIdx >= 0 && event.getPointerId(remainIdx) != upId) {
                activePointerId = event.getPointerId(remainIdx)
                lastX = event.getX(remainIdx)
                lastY = event.getY(remainIdx)
                downX = lastX
                downY = lastY
                slopPassed = true
                mode = TouchMode.PAN
                pinchLastDist = 0f
            }
        }
    }

    private fun onUp(event: MotionEvent) {
        when (mode) {
            TouchMode.DRAG_BLOCK -> {
                persistPlacements()
            }
            TouchMode.PRESS_BLOCK -> {
                val b = dragBlock
                if (b != null) {
                    val now = System.currentTimeMillis()
                    if (lastTapBlockId == b.noteId && now - lastTapTime <= doubleTapTimeout) {
                        lastTapTime = 0L
                        lastTapBlockId = -1L
                        onBlockDoubleTap?.invoke(b)
                    } else {
                        lastTapTime = now
                        lastTapBlockId = b.noteId
                        onBlockTap?.invoke(b)
                    }
                    performClick()
                }
            }
            else -> {}
        }
        resetTouch()
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun onCancel() {
        if (mode == TouchMode.DRAG_BLOCK) persistPlacements()
        resetTouch()
    }

    private fun resetTouch() {
        mode = TouchMode.NONE
        dragBlock = null
        activePointerId = MotionEvent.INVALID_POINTER_ID
        slopPassed = false
        pinchLastDist = 0f
    }
}

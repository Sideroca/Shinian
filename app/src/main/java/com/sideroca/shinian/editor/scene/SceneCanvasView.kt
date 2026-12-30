package com.sideroca.shinian.editor.scene

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.HapticFeedbackConstants
import com.sideroca.shinian.core.ui.AudioBarColorResolver
import com.sideroca.shinian.core.ui.UiAudioBarSpec
import com.sideroca.shinian.core.layout.ArticleLayout
import com.sideroca.shinian.core.layout.PageLayoutResult
import com.sideroca.shinian.core.layout.StreamLayoutConfig
import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.InlineObject
import com.sideroca.shinian.core.model.MediaBlock
import com.sideroca.shinian.core.model.MediaPlacement
import com.sideroca.shinian.core.scene.PinchRotationGate
import com.sideroca.shinian.core.scene.SceneArticleBlock
import com.sideroca.shinian.core.scene.SceneMath
import com.sideroca.shinian.core.scene.SceneState
import com.sideroca.shinian.core.scene.ZoomEditPolicy
import com.sideroca.shinian.core.space.Affine2D
import com.sideroca.shinian.core.space.CameraState
import com.sideroca.shinian.core.space.Vec2
import com.sideroca.shinian.core.space.Viewport
import com.sideroca.shinian.core.edit.EditorSession
import com.sideroca.shinian.editor.EditorPageRenderer
import com.sideroca.shinian.editor.EditorRenderTheme
import com.sideroca.shinian.editor.AndroidTextMeasurer
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * 终局无限画布视图 MVP：
 * - 多篇文章只是 SceneArticleBlock，在相机/块变换下绘制；
 * - 文章内部仍用 ArticleLayout 本地排版，不随画布缩放改数据；
 * - 缩得太小时按 ZoomEditPolicy 禁用文字编辑/光标，只能选块、看、动镜头；
 * - 命中用屏幕→文章本地逆变换。
 */
class SceneCanvasView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val d = resources.displayMetrics.density
    private val renderer = EditorPageRenderer()
    private val basePaint = android.text.TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = com.sideroca.shinian.SpUtil.spToPx(resources.displayMetrics, 15f)
    }
    private val measurer = AndroidTextMeasurer(basePaint, basePaint.textSize)
    private val paperPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    var sceneBackgroundColor: Int = 0xFFEDE8DE.toInt()
    var paperColor: Int = 0xFFFBF8F0.toInt()
    var textColor: Int = 0xFF26231F.toInt()
    var accentColor: Int = 0xFF9C7A54.toInt()
    var baseFontPx: Float = com.sideroca.shinian.SpUtil.spToPx(resources.displayMetrics, 15f)
    var zoomPolicy: ZoomEditPolicy = ZoomEditPolicy()

    var mediaBitmapProvider: ((MediaBlock, MediaPlacement) -> Bitmap?)? = null
    var inlineObjectBitmapProvider: ((InlineObject, Int, Float) -> Bitmap?)? = null

    var scene: SceneState = SceneState()
        private set
    private var articles: Map<String, Article> = emptyMap()
    private data class Cached(val article: Article, val width: Int, val page: PageLayoutResult)
    private val pageCache = HashMap<String, Cached>()

    /** 点中文章块且当前缩放允许文字编辑时回调；太小只选中块，不进入编辑/不出光标。 */
    var onRequestEditArticle: ((String) -> Unit)? = null
    var onSelectedArticleChanged: ((String?) -> Unit)? = null
    var onBlockMoved: ((String, com.sideroca.shinian.core.space.ArticleBlockTransform) -> Unit)? = null
    var onCameraChanged: ((CameraState) -> Unit)? = null
    var onEmptyTap: ((Float, Float) -> Unit)? = null

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var moved = false
    private var pinching = false
    private var lastPinchDist = 0f
    private var lastPinchAngle = 0f
    private val pinchRotationGate = PinchRotationGate(12f)
    private var pressBlockId: String? = null
    private var draggingBlockId: String? = null
    private val longPressHandler = Handler(Looper.getMainLooper())
    private var blockLongPress: Runnable? = null

    init {
        isFocusable = true
        isClickable = true
        setWillNotDraw(false)
    }

    fun setContent(blocks: List<SceneArticleBlock>, articles: Map<String, Article>) {
        this.articles = articles
        this.scene = scene.copy(blocks = blocks)
        pageCache.clear()
        invalidate()
    }

    fun setCamera(camera: CameraState) {
        scene = scene.copy(camera = camera)
        invalidate()
    }

    fun selectedBlock(): SceneArticleBlock? =
        scene.selectedArticleId?.let { id -> scene.blocks.firstOrNull { it.articleId == id } }

    fun clearSelection() {
        if (scene.selectedArticleId != null) {
            scene = scene.copy(selectedArticleId = null)
            invalidate()
            onSelectedArticleChanged?.invoke(null)
        }
    }

    fun canEditSelected(): Boolean {
        val b = selectedBlock() ?: return false
        return SceneMath.canEditText(b, scene.camera, zoomPolicy)
    }

    private fun cachedFor(block: SceneArticleBlock): Cached? {
        val article = articles[block.articleId] ?: return null
        val width = block.width.toInt().coerceAtLeast(80)
        val cur = pageCache[block.articleId]
        if (cur != null && cur.article === article && cur.width == width) return cur
        val cfg = StreamLayoutConfig(
            contentWidth = width.toFloat(),
            baseFontPx = baseFontPx,
            lineSpacingExtra = 6f * d,
            textMediaGapPx = 3f * d,
            mediaVerticalPad = 6f * d
        )
        val page = ArticleLayout.layout(article, 0, cfg, measurer)
        val c = Cached(article, width, page)
        pageCache[block.articleId] = c
        return c
    }

    private fun effectiveBlocks(): List<SceneArticleBlock> =
        scene.blocks.map { b ->
            val p = cachedFor(b)
            val h = if (p != null) {
                var bottom = 0f
                for (s in p.page.streams) for (l in s.lines) if (l.bottom > bottom) bottom = l.bottom
                for (m in p.page.media) {
                    val b = m.placement.y + m.placement.occupancyHeight
                    if (b > bottom) bottom = b
                }
                bottom.coerceAtLeast(p.page.baseLineHeight)
            } else b.height
            b.copy(height = h)
        }

    private fun theme() = EditorRenderTheme(
        baseFontPx = baseFontPx,
        lineSpacingMultiplier = 1f,
        lineSpacingExtraPx = 6f * d,
        density = d,
        textColor = textColor,
        paperColor = paperColor,
        caretColor = accentColor,
        accentColor = accentColor,
        mediaPlaceholderColor = 0xFFE7E1D7.toInt(),
        baseTypeface = basePaint.typeface,
        strikeWidthDp = try { com.sideroca.shinian.Settings.strikeWidthDp() } catch (_: Throwable) { 1.1f },
        strikePosPct = try { com.sideroca.shinian.Settings.strikePosPct() } catch (_: Throwable) { 0 },
        strikeColor = try { com.sideroca.shinian.Settings.strikeColor() } catch (_: Throwable) { 0 },
        shadowRadiusDp = try { com.sideroca.shinian.Settings.shadowRadiusDp() } catch (_: Throwable) { 4f },
        shadowDxDp = try { com.sideroca.shinian.Settings.shadowDxDp() } catch (_: Throwable) { 0f },
        shadowDyDp = try { com.sideroca.shinian.Settings.shadowDyDp() } catch (_: Throwable) { 2f },
        shadowColor = try { com.sideroca.shinian.Settings.shadowColor() } catch (_: Throwable) { 0xFF000000.toInt() },
        shadowAlphaPct = try { com.sideroca.shinian.Settings.shadowAlpha() } catch (_: Throwable) { 40 },
        audioBarColors = try {
            AudioBarColorResolver.resolve(
                com.sideroca.shinian.Settings.audioBarSpec(), accentColor, paperColor, textColor
            )
        } catch (_: Throwable) {
            AudioBarColorResolver.resolve(UiAudioBarSpec.DEFAULT, accentColor, paperColor, textColor)
        },
        quoteBarWidthDp = try { com.sideroca.shinian.Settings.quoteBarWidthDp() } catch (_: Throwable) { 3f },
        quoteGapDp = try { com.sideroca.shinian.Settings.quoteGapDp() } catch (_: Throwable) { 8f },
        quoteBarColor = try { com.sideroca.shinian.Settings.quoteBarColor() } catch (_: Throwable) { 0 },
        quoteTextAlphaPct = try { com.sideroca.shinian.Settings.quoteTextAlphaPct() } catch (_: Throwable) { 100 },
        foldChipAlphaPct = try { com.sideroca.shinian.Settings.foldChipAlphaPct() } catch (_: Throwable) { 100 }
    )

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(sceneBackgroundColor)
        val vp = Viewport(width.toFloat(), height.toFloat())
        val blocks = effectiveBlocks().sortedWith(compareBy<SceneArticleBlock> { it.zIndex }.thenBy { it.transform.x })
        for (b in blocks) {
            val cache = cachedFor(b) ?: continue
            val toScreen = SceneMath.articleToScreen(b, scene.camera, vp)
            canvas.save()
            canvas.concat(toScreen.toAndroidMatrix())
            // 文章本地纸底
            paperPaint.color = paperColor
            canvas.drawRect(0f, 0f, b.width, b.height, paperPaint)
            val tempSession = EditorSession(cache.article)
            renderer.draw(
                canvas = canvas,
                article = cache.article,
                page = cache.page,
                session = tempSession,
                theme = theme(),
                composingText = "",
                caretVisible = false,
                isFocused = false,
                mediaBitmapProvider = mediaBitmapProvider,
                inlineObjectBitmapProvider = inlineObjectBitmapProvider
            )
            if (scene.selectedArticleId == b.articleId) {
                borderPaint.color = accentColor
                // 边框随缩放可能很细；用本地单位反算大约 2dp 的视觉宽度
                val eff = SceneMath.effectiveScale(b, scene.camera).coerceAtLeast(0.01f)
                borderPaint.strokeWidth = 2f * d / eff
                canvas.drawRect(0f, 0f, b.width, b.height, borderPaint)
            }
            canvas.restore()
        }
    }

    private fun affineToMatrix(a: Affine2D): Matrix = Matrix().apply {
        setValues(
            floatArrayOf(
                a.m00, a.m01, a.tx,
                a.m10, a.m11, a.ty,
                0f, 0f, 1f
            )
        )
    }

    private fun cancelBlockLongPress() {
        blockLongPress?.let { longPressHandler.removeCallbacks(it) }
        blockLongPress = null
    }

    private fun screenDeltaToWorld(dx: Float, dy: Float): Vec2 {
        val r = Math.toRadians(scene.camera.rotationDeg.toDouble())
        val c = cos(r).toFloat()
        val s = sin(r).toFloat()
        val zoom = scene.camera.zoom.coerceAtLeast(0.0001f)
        return Vec2((c * dx - s * dy) / zoom, (s * dx + c * dy) / zoom)
    }

    private fun hitAt(x: Float, y: Float): SceneArticleBlock? =
        SceneMath.hitArticle(effectiveBlocks(), scene.camera, Viewport(width.toFloat(), height.toFloat()), Vec2(x, y))

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val vp = Viewport(width.toFloat(), height.toFloat())
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x; downY = event.y
                lastX = event.x; lastY = event.y
                moved = false
                pinching = false
                draggingBlockId = null
                cancelBlockLongPress()
                val hit = hitAt(event.x, event.y)
                pressBlockId = hit?.articleId
                if (hit != null) {
                    val id = hit.articleId
                    val rr = Runnable {
                        if (!moved && draggingBlockId == null && pressBlockId == id) {
                            draggingBlockId = id
                            // 抬起来拖动：把被拖文章提到最高层（整块同 z，不会部分被盖/部分压过）
                            val maxZ = scene.blocks.maxOfOrNull { it.zIndex } ?: 0
                            val newZ = maxZ + 1
                            scene = scene.copy(
                                blocks = scene.blocks.map {
                                    if (it.articleId == id) it.copy(zIndex = newZ) else it
                                },
                                selectedArticleId = id
                            )
                            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                            onSelectedArticleChanged?.invoke(id)
                            invalidate()
                        }
                    }
                    blockLongPress = rr
                    longPressHandler.postDelayed(rr, 380L)
                }
                return true
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                cancelBlockLongPress()
                pressBlockId = null
                if (event.pointerCount >= 2) {
                    pinching = true
                    lastPinchDist = pointerDistance(event)
                    lastPinchAngle = pointerAngle(event)
                    pinchRotationGate.reset()
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dragId = draggingBlockId
                if (dragId != null) {
                    val dx = event.x - lastX
                    val dy = event.y - lastY
                    val wd = screenDeltaToWorld(dx, dy)
                    scene = scene.copy(blocks = scene.blocks.map { b ->
                        if (b.articleId == dragId) b.copy(transform = b.transform.copy(
                            x = b.transform.x + wd.x,
                            y = b.transform.y + wd.y
                        )) else b
                    })
                    lastX = event.x; lastY = event.y
                    moved = true
                    invalidate()
                    return true
                }
                if (event.pointerCount >= 2 && pinching) {
                    cancelBlockLongPress()
                    val dist = pointerDistance(event)
                    val angle = pointerAngle(event)
                    if (lastPinchDist > 0.5f) {
                        val ratio = dist / lastPinchDist
                        // 画布是“无限缩放”：上限放到 1024×，下限也放开到 0.001×（可缩到看全很多篇文章）。
                        val zoom = (scene.camera.zoom * ratio).coerceIn(0.001f, 1024f)
                        var da = angle - lastPinchAngle
                        while (da > 180f) da -= 360f
                        while (da < -180f) da += 360f
                        // 双指缩放时手指角度常有几度自然抖动：累计超过 12° 才激活旋转，避免轻轻缩放就带动画布朝向。
                        val appliedDa = pinchRotationGate.accept(da)
                        scene = scene.copy(camera = scene.camera.copy(
                            zoom = zoom,
                            rotationDeg = scene.camera.rotationDeg - appliedDa
                        ))
                        moved = true
                        onCameraChanged?.invoke(scene.camera)
                        invalidate()
                    }
                    lastPinchDist = dist
                    lastPinchAngle = angle
                    return true
                }
                if (event.pointerCount == 1) {
                    if (pinching) {
                        pinching = false
                        lastX = event.x; lastY = event.y
                        return true
                    }
                    val dx = event.x - lastX
                    val dy = event.y - lastY
                    if (hypot((event.x - downX).toDouble(), (event.y - downY).toDouble()) > touchSlop) {
                        moved = true
                        cancelBlockLongPress()
                        pressBlockId = null
                    }
                    if (dx != 0f || dy != 0f) {
                        val wd = screenDeltaToWorld(dx, dy)
                        scene = scene.copy(camera = scene.camera.copy(
                            centerX = scene.camera.centerX - wd.x,
                            centerY = scene.camera.centerY - wd.y
                        ))
                        onCameraChanged?.invoke(scene.camera)
                        invalidate()
                    }
                    lastX = event.x; lastY = event.y
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                cancelBlockLongPress()
                val dragId = draggingBlockId
                if (dragId != null) {
                    draggingBlockId = null
                    pressBlockId = null
                    val movedBlock = scene.blocks.firstOrNull { it.articleId == dragId }
                    if (movedBlock != null) onBlockMoved?.invoke(dragId, movedBlock.transform)
                    return true
                }
                if (!moved && !pinching) {
                    val hit = hitAt(event.x, event.y)
                    scene = scene.copy(selectedArticleId = hit?.articleId)
                    invalidate()
                    onSelectedArticleChanged?.invoke(hit?.articleId)
                    if (hit != null && SceneMath.canEditText(hit, scene.camera, zoomPolicy)) {
                        onRequestEditArticle?.invoke(hit.articleId)
                    } else if (hit == null) {
                        val inv = com.sideroca.shinian.core.space.SpaceChain.screenToArticle(
                            com.sideroca.shinian.core.space.ArticleBlockTransform(),
                            scene.camera,
                            vp
                        )
                        val world = inv?.map(Vec2(event.x, event.y))
                        if (world != null) onEmptyTap?.invoke(world.x, world.y)
                    }
                }
                pinching = false
                pinchRotationGate.reset()
                pressBlockId = null
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                cancelBlockLongPress()
                pinching = false
                pinchRotationGate.reset()
                draggingBlockId = null
                pressBlockId = null
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun pointerDistance(e: MotionEvent): Float {
        if (e.pointerCount < 2) return 0f
        return hypot((e.getX(0) - e.getX(1)).toDouble(), (e.getY(0) - e.getY(1)).toDouble()).toFloat()
    }

    private fun pointerAngle(e: MotionEvent): Float {
        if (e.pointerCount < 2) return 0f
        return Math.toDegrees(atan2((e.getY(1) - e.getY(0)).toDouble(), (e.getX(1) - e.getX(0)).toDouble())).toFloat()
    }
}

private fun Affine2D.toAndroidMatrix(): Matrix = Matrix().apply {
    setValues(
        floatArrayOf(
            m00, m01, tx,
            m10, m11, ty,
            0f, 0f, 1f
        )
    )
}

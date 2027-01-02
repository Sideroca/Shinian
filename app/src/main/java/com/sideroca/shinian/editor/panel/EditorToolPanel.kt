package com.sideroca.shinian.editor.panel

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.AttributeSet
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.sideroca.shinian.CenteredGlyphLabel
import com.sideroca.shinian.FormatRow
import com.sideroca.shinian.R
import com.sideroca.shinian.StrikeLabel
import com.sideroca.shinian.core.action.EditorActionState
import com.sideroca.shinian.editor.ui.SkinStore
import kotlin.math.abs
import kotlin.math.max

/**
 * 终局编辑器底部操作面板（沿用旧 FlowFormatPanel 视觉与分页抽屉实现）：
 *
 *   EditorToolPanel（垂直）
 *     ├─ drawer（4×5 键盘式上滑抽屉；GONE 时收起）
 *     │    ├─ 24dp 把手 grip（按住跟手下拉收起，松手过阈值才收）
 *     │    ├─ HorizontalScrollView 分页容器（第一页 5 列 20 个工具，第二页 3 列其余工具）
 *     │    └─ 页码圆点
 *     └─ barScroll（底部单行格式栏）
 *
 * 外观与 M4/M5 旧实现一致：底部整条面板、抽屉顶部 20dp 圆角并与底栏上下连通（打开时底栏隐藏，
 * 抽屉从底栏位置向上展开，无悬浮空隙）、bg_btn_line/bg_chip_on 卡片式按钮、页码圆点。
 * 业务仍走 EditorPanelController 与 EditorAction；长按拖拽排序/SkinStore 控件图片覆盖保留。
 */
/** 抽屉第二页的列数：保持与第一页相同的 4 行高度，列数随工具数在 1..5 之间自适应。 */
internal fun panelGridSecondColumns(count: Int, gridColumns: Int = 5, maxRows: Int = 4): Int {
    if (count <= 0) return 0
    return ((count + maxRows - 1) / maxRows).coerceIn(1, gridColumns)
}

class EditorToolPanel @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : LinearLayout(context, attrs) {

    private val density = resources.displayMetrics.density
    private fun dp(v: Float): Int = (v * density).toInt()

    private val buttons = HashMap<String, MutableList<TextView>>()
    private val allButtons = ArrayList<TextView>()
    private val pages = ArrayList<LinearLayout>()
    private val dots = ArrayList<TextView>()
    private var specs: List<PanelToolSpec> = emptyList()
    private var surfaceColor: Int = 0xFFF6F7F4.toInt()
    private var panelWallBitmap: android.graphics.Bitmap? = null
    private var inkColor: Int = 0xFF3B4634.toInt()
    private var accentColor: Int = 0xFF789262.toInt()
    private var panelSubColor: Int = 0xFF9E8368.toInt()
    private var barBgColor: Int = 0xFFF0C239.toInt()
    private var barTextColor: Int = 0xFF3B4634.toInt()
    private var onTap: ((PanelToolSpec) -> Unit)? = null
    private var onLong: ((PanelToolSpec) -> Unit)? = null
    private var onReorder: ((String, String) -> Unit)? = null
    private var lastStates: Map<String, EditorActionState?> = emptyMap()

    private lateinit var drawer: LinearLayout
    private lateinit var grip: FrameLayout
    private lateinit var pageScroll: HorizontalScrollView
    private lateinit var pageHost: LinearLayout
    private lateinit var pageDots: LinearLayout
    private lateinit var barScroll: HorizontalScrollView
    private lateinit var singleRow: FormatRow

    private var drawerOpen = false
    private var drawerAnimator: ValueAnimator? = null
    private var barHeight = 0
    private var currentPage = 0
    private var gripStartH = 0
    private var gripDownY = 0f

    private companion object {
        const val FIRST_PAGE_SIZE = 20
        const val GRID_COLUMNS = 5
        const val MAX_GRID_ROWS = 4
    }

    val isDrawerOpen: Boolean get() = drawerOpen

    init {
        orientation = VERTICAL
        isFocusable = false
        isFocusableInTouchMode = false
        setBackgroundColor(surfaceColor)
        buildShell()
    }

    private fun withAlpha(color: Int, alpha: Int): Int =
        (color and 0x00FFFFFF) or (alpha.coerceIn(0, 255) shl 24)

    fun setPanelWallpaper(bmp: android.graphics.Bitmap?) {
        panelWallBitmap = bmp
        updateSurface()
    }

    private fun updateSurface() {
        val wall = panelWallBitmap?.takeIf { !it.isRecycled }
        if (wall != null) {
            val scrimRoot = withAlpha(surfaceColor, (android.graphics.Color.alpha(surfaceColor) * 0.62f).toInt().coerceIn(40, 210))
            background = PanelWallDrawable(wall, scrimRoot, 0f, 0f)
            if (::drawer.isInitialized) {
                val scrimDrawer = withAlpha(surfaceColor, (android.graphics.Color.alpha(surfaceColor) * 0.70f).toInt().coerceIn(50, 220))
                drawer.background = PanelWallDrawable(wall, scrimDrawer, dp(20f).toFloat(), 0f)
            }
        } else {
            setBackgroundColor(surfaceColor)
            if (::drawer.isInitialized) {
                drawer.background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    setColor(surfaceColor)
                    val r = dp(20f).toFloat()
                    cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
                }
            }
        }
        if (::grip.isInitialized) {
            // 顶部把手=强调条（barBg）；没有单独 barBg 时回退 accent
            (grip.getChildAt(0)?.background as? GradientDrawable)?.setColor(withAlpha(barBgColor, 155))
        }
    }

    private fun buildShell() {
        // ── 展开的 4 行抽屉（上下与底栏连接：打开时隐藏底栏，抽屉从底栏位置向上展开） ──
        drawer = LinearLayout(context).apply {
            orientation = VERTICAL
            visibility = View.GONE
            // 不设 elevation：旧版顶部圆角 + elevation 会在圆角两端产生“夹角阴影”伪影；
            // 抽屉与底栏同色面板本来也不需要浮空投影。
            elevation = 0f
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                setColor(surfaceColor)
                val r = dp(20f).toFloat()
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            }
            clipChildren = false
            clipToPadding = false
        }
        grip = FrameLayout(context).apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dp(24f))
            isClickable = true
            isFocusable = false
        }
        val handle = View(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(2f).toFloat()
                setColor(withAlpha(barBgColor, 155))
            }
        }
        // 居中放在 24dp 把手区域（之前用 TOP+margin 导致偏上不居中）
        grip.addView(handle, FrameLayout.LayoutParams(dp(36f), dp(4f), Gravity.CENTER))
        grip.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    gripDownY = e.rawY
                    v.alpha = 0.7f
                    drawerAnimator?.cancel()
                    drawerAnimator = null
                    val measured = measureDrawerHeight()
                    gripStartH = if (measured > 0) measured else drawer.height.coerceAtLeast(dp(80f))
                    val lp = drawer.layoutParams
                    lp.height = gripStartH
                    drawer.layoutParams = lp
                    true
                }
                MotionEvent.ACTION_MOVE -> {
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
                    val dismissAt = max((gripStartH * 0.28f).toInt(), dp(56f))
                    if (e.actionMasked == MotionEvent.ACTION_UP && moved >= dismissAt) {
                        setDrawerOpen(false)
                    } else {
                        val anim = ValueAnimator.ofInt(curH, gripStartH).setDuration(150L).apply {
                            interpolator = DecelerateInterpolator()
                            addUpdateListener { a ->
                                val lp = drawer.layoutParams
                                lp.height = (a.animatedValue as Int).coerceAtLeast(dp(8f))
                                drawer.layoutParams = lp
                            }
                            addListener(object : AnimatorListenerAdapter() {
                                override fun onAnimationEnd(animation: Animator) {
                                    if (drawerAnimator === animation) drawerAnimator = null
                                    if (drawerOpen) {
                                        val lp = drawer.layoutParams
                                        lp.height = gripStartH
                                        drawer.layoutParams = lp
                                    }
                                }
                            })
                        }
                        drawerAnimator = anim
                        anim.start()
                    }
                    true
                }
                else -> false
            }
        }
        drawer.addView(grip)

        pageScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_NEVER
            clipChildren = false
            clipToPadding = false
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        }
        pageHost = LinearLayout(context).apply {
            orientation = HORIZONTAL
            clipChildren = false
            clipToPadding = false
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            )
        }
        pageScroll.addView(pageHost)
        drawer.addView(pageScroll)

        pageDots = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dp(18f))
            setPadding(0, 0, 0, dp(4f))
        }
        drawer.addView(pageDots)
        addView(drawer)

        // ── 收起态底部单行格式栏 ──
        barScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        }
        singleRow = FormatRow(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12f), dp(6f), dp(12f), dp(10f))
            isFocusable = false
            onPullUp = { setDrawerOpen(true) }
            // 收起态单行栏不拦截下滑：按钮自身用下滑召唤该按钮详情卡片
        }
        barScroll.addView(
            singleRow,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            )
        )
        addView(barScroll)
        updateSurface()
    }

    fun bind(
        tools: List<PanelToolSpec>,
        onTap: (PanelToolSpec) -> Unit,
        onLong: (PanelToolSpec) -> Unit,
        onReorder: ((String, String) -> Unit)? = null
    ) {
        this.specs = tools
        this.onTap = onTap
        this.onLong = onLong
        this.onReorder = onReorder
        rebuildUi()
    }

    private fun rebuildUi() {
        buttons.clear()
        allButtons.clear()
        pages.clear()
        dots.clear()
        pageHost.removeAllViews()
        pageDots.removeAllViews()
        singleRow.removeAllViews()
        currentPage = 0

        val pageWidth = resources.displayMetrics.widthPixels.coerceAtLeast(dp(200f))
        val first = specs.take(FIRST_PAGE_SIZE)
        val second = specs.drop(FIRST_PAGE_SIZE)
        addPage(first, GRID_COLUMNS, pageWidth)
        // 第二页列数按“最多 4 行”反推（12 个→3 列，14 个→4 列），
        // 避免固定 3 列时工具变多后长到 5 行、把第 1 页底部撑出一整行空白。
        if (second.isNotEmpty()) addPage(second, panelGridSecondColumns(second.size), pageWidth)
        updateDots()
        pageDots.visibility = if (pages.size > 1) View.VISIBLE else View.GONE

        // 底部单行：全部工具（与之前一致，横向可滑）
        val singleH = singleButtonHeight()
        for (spec in specs) {
            val btn = makeButton(spec, grid = false, cellHeight = singleH)
            val lp = (btn.layoutParams as? LinearLayout.LayoutParams) ?: LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, singleH
            )
            lp.marginEnd = dp(8f)
            singleRow.addView(btn, lp)
        }

        pageScroll.setOnScrollChangeListener { _, scrollX, _, _, _ ->
            val w = pageScroll.width.coerceAtLeast(1)
            val idx = if (pages.size <= 1) 0 else ((scrollX + w / 2) / w).coerceIn(0, pages.lastIndex)
            if (idx != currentPage) {
                currentPage = idx
                updateDots()
            }
        }
        refreshStates(lastStates)
        if (drawerOpen) {
            post {
                if (drawerOpen) {
                    val target = measureDrawerHeight().coerceAtLeast(dp(120f))
                    val lp = drawer.layoutParams
                    lp.height = target
                    drawer.layoutParams = lp
                }
            }
        }
    }

    fun setDrawerOpen(open: Boolean) {
        if (open) openDrawer() else closeDrawer()
    }

    fun openDrawer() {
        if (drawerOpen || specs.isEmpty()) return
        drawerOpen = true
        drawerAnimator?.cancel()
        val target = measureDrawerHeight().coerceAtLeast(dp(120f))
        if (barHeight <= 0 && barScroll.height > 0) barHeight = barScroll.height
        val barH = if (barHeight > 0) barHeight else dp(54f)
        val start = if (drawer.visibility == View.VISIBLE) drawer.height.coerceIn(barH, target) else barH
        barScroll.visibility = View.GONE
        val lp = drawer.layoutParams
        lp.height = start
        drawer.layoutParams = lp
        drawer.visibility = View.VISIBLE
        drawer.alpha = 1f
        val anim = ValueAnimator.ofInt(start, target).setDuration(230L)
        anim.interpolator = DecelerateInterpolator(1.6f)
        anim.addUpdateListener { a ->
            lp.height = (a.animatedValue as Int).coerceAtLeast(0)
            drawer.layoutParams = lp
        }
        anim.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                if (drawerAnimator === animation) drawerAnimator = null
                if (drawerOpen) {
                    lp.height = target
                    drawer.layoutParams = lp
                }
            }
        })
        drawerAnimator = anim
        anim.start()
    }

    fun closeDrawer(immediate: Boolean = false) {
        if (!drawerOpen && !immediate && drawerAnimator == null) return
        drawerOpen = false
        drawerAnimator?.cancel()
        drawerAnimator = null
        val lp = drawer.layoutParams
        fun restoreBar() {
            lp.height = LayoutParams.WRAP_CONTENT
            drawer.layoutParams = lp
            drawer.visibility = View.GONE
            barScroll.visibility = View.VISIBLE
        }
        if (immediate || drawer.visibility != View.VISIBLE) {
            restoreBar()
            return
        }
        val barH = if (barHeight > 0) barHeight
        else if (barScroll.height > 0) barScroll.height else dp(54f)
        val start = drawer.height.coerceAtLeast(1)
        val anim = ValueAnimator.ofInt(start, barH.coerceAtMost(start)).setDuration(180L)
        anim.interpolator = DecelerateInterpolator(1.3f)
        anim.addUpdateListener { a ->
            lp.height = (a.animatedValue as Int).coerceAtLeast(0)
            drawer.layoutParams = lp
        }
        anim.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                if (drawerAnimator === animation) drawerAnimator = null
                if (!drawerOpen) restoreBar()
            }
        })
        drawerAnimator = anim
        anim.start()
    }

    private fun singleButtonHeight(): Int {
        val small = resources.displayMetrics.heightPixels < dp(520f)
        return if (small) dp(34f) else dp(38f)
    }

    private fun gridCellHeight(): Int {
        val hPx = resources.displayMetrics.heightPixels
        val maxDrawer = (hPx * 0.62f).toInt()
        // grip + dots + 页面上下 padding + 4 行各自 10dp 上下 padding
        val fixed = dp(24f) + dp(18f) + dp(8f) + dp(40f)
        val cell = ((maxDrawer - fixed) / 4f).toInt()
        return cell.coerceIn(dp(30f), dp(44f))
    }

    private fun measureDrawerHeight(): Int {
        val oldH = drawer.layoutParams.height
        drawer.layoutParams.height = LayoutParams.WRAP_CONTENT
        val w = if (width > 0) width else resources.displayMetrics.widthPixels
        drawer.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val h = drawer.measuredHeight
        drawer.layoutParams.height = oldH
        return h
    }

    private fun addPage(list: List<PanelToolSpec>, columns: Int, pageWidth: Int) {
        val page = LinearLayout(context).apply {
            orientation = VERTICAL
            layoutParams = LinearLayout.LayoutParams(pageWidth, LinearLayout.LayoutParams.WRAP_CONTENT)
            setPadding(0, dp(2f), 0, dp(2f))
            clipChildren = false
            clipToPadding = false
        }
        val cellH = gridCellHeight()
        for (chunk in list.chunked(columns)) {
            val row = FormatRow(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12f), dp(5f), dp(12f), dp(5f))
                isFocusable = false
                clipChildren = false
                clipToPadding = false
                onPullDown = { setDrawerOpen(false) }
            }
            for ((i, spec) in chunk.withIndex()) {
                val btn = makeButton(spec, grid = true, cellHeight = cellH)
                val lp = LinearLayout.LayoutParams(0, cellH, 1f).apply {
                    marginEnd = if (i < chunk.lastIndex) dp(8f) else 0
                }
                row.addView(btn, lp)
            }
            if (chunk.size < columns) {
                for (i in chunk.size until columns) {
                    row.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f).apply {
                        marginEnd = if (i < columns - 1) dp(8f) else 0
                    })
                }
            }
            page.addView(row)
        }
        pages.add(page)
        pageHost.addView(page)
    }

    private fun buttonBg(spec: PanelToolSpec, selected: Boolean): Drawable? {
        val skin = SkinStore.component(context, "editor.tool.${spec.id}")
        if (skin != null) {
            val path = if (selected && skin.selectedImage.isNotEmpty()) skin.selectedImage else skin.normalImage
            if (path.isNotEmpty()) {
                try {
                    val f = java.io.File(path)
                    if (f.exists()) BitmapFactory.decodeFile(path)?.let { return BitmapDrawable(resources, it) }
                } catch (_: Throwable) {}
            }
            if (selected && skin.normalImage.isNotEmpty()) {
                try {
                    val f = java.io.File(skin.normalImage)
                    if (f.exists()) BitmapFactory.decodeFile(skin.normalImage)?.let { return BitmapDrawable(resources, it) }
                } catch (_: Throwable) {}
            }
        }
        return ContextCompat.getDrawable(context, if (selected) R.drawable.bg_btn_line_on else R.drawable.bg_btn_line)
    }

    private fun makeButton(spec: PanelToolSpec, grid: Boolean, cellHeight: Int): TextView {
        val single = spec.label.length == 1
        val b: TextView = when {
            spec.label == "S" -> StrikeLabel(context)
            single -> CenteredGlyphLabel(context)
            else -> TextView(context)
        }
        com.sideroca.shinian.ui.UiControlTags.tag(b, "editor.tool.${spec.id}")
        spec.actionId?.takeIf { it.isNotBlank() }?.let {
            com.sideroca.shinian.ui.UiControlTags.actionTag(b, it)
        }
        b.apply {
            text = spec.label
            textSize = if (single) 17f else 13f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
            setTextColor(inkColor)
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            if (single) setPadding(0, 0, 0, dp(2f))
            else if (grid) setPadding(dp(2f), 0, dp(2f), 0)
            else setPadding(dp(14f), 0, dp(14f), 0)
            background = buttonBg(spec, false)
            isClickable = true
            isFocusable = false
            isFocusableInTouchMode = false
            minimumHeight = 0
            minimumWidth = 0
            includeFontPadding = false
            when (spec.label) {
                "B" -> {
                    paint.style = android.graphics.Paint.Style.FILL_AND_STROKE
                    paint.strokeJoin = android.graphics.Paint.Join.ROUND
                    paint.strokeWidth = 0.9f * density
                }
                "I" -> {
                    setTypeface(typeface, Typeface.ITALIC)
                    paint.textSkewX = -0.22f
                    textSize = 18f
                }
                "U" -> paintFlags = paintFlags or android.graphics.Paint.UNDERLINE_TEXT_FLAG
                "阴影" -> setShadowLayer(dp(1.1f).toFloat(), 0f, dp(0.6f).toFloat(), 0x66000000)
            }
        }
        attachTouchHandler(b, spec, allowDownSwipeDetail = !grid)
        allButtons.add(b)
        buttons.getOrPut(spec.id) { ArrayList() }.add(b)
        if (!grid) {
            val h = singleButtonHeight()
            b.layoutParams = if (single) {
                LinearLayout.LayoutParams(h, h).apply { marginEnd = dp(8f) }
            } else {
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    h
                ).apply { marginEnd = dp(8f) }
            }
        }
        return b
    }

    private fun attachTouchHandler(v: TextView, spec: PanelToolSpec, allowDownSwipeDetail: Boolean = false) {
        val slop = android.view.ViewConfiguration.get(context).scaledTouchSlop
        v.setOnTouchListener(object : View.OnTouchListener {
            private var downRawX = 0f
            private var downRawY = 0f
            private var moved = false
            private var dragging = false
            private var detailSwipe = false
            private var targetId: String? = null
            private var targetView: TextView? = null
            private var dragMoved = false
            private var longRunnable: Runnable? = null
            private val handler = android.os.Handler(android.os.Looper.getMainLooper())

            private fun clearTarget() {
                targetView?.let { tv ->
                    tv.animate().cancel()
                    tv.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(110).start()
                }
                targetView = null
            }

            private fun findTarget(rawX: Float, rawY: Float): Pair<String, TextView>? {
                val rect = android.graphics.Rect()
                for (tv in allButtons) {
                    val s = tv.tag as? String ?: continue
                    if (s == spec.id || tv.visibility != View.VISIBLE || !tv.isShown || tv === v) continue
                    if (!tv.getGlobalVisibleRect(rect)) continue
                    val pad = 5f * density
                    if (rawX >= rect.left - pad && rawX <= rect.right + pad && rawY >= rect.top - pad && rawY <= rect.bottom + pad) {
                        return s to tv
                    }
                }
                return null
            }

            override fun onTouch(view: View, e: MotionEvent): Boolean {
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downRawX = e.rawX; downRawY = e.rawY
                        moved = false; dragging = false; detailSwipe = false; targetId = null; dragMoved = false
                        view.animate().scaleX(0.95f).scaleY(0.95f).setDuration(80).start()
                        val r = Runnable {
                            if (!moved && !dragging) {
                                dragging = true
                                // 拖拽排序开始：禁止父级 FormatRow 上拉/下拉抽屉与 HorizontalScrollView 横滑拦截触摸
                                view.parent?.requestDisallowInterceptTouchEvent(true)
                                view.alpha = 0.72f
                                view.translationZ = dp(10f).toFloat()
                                try { view.animate().scaleX(1.12f).scaleY(1.12f).setDuration(80).start() } catch (_: Throwable) {}
                                view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                            }
                        }
                        longRunnable = r
                        handler.postDelayed(r, 350L)
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = e.rawX - downRawX
                        val dy = e.rawY - downRawY
                        // 收起态单行栏：在按钮上明确向下滑 = 召唤该按钮详情（复用长按参数卡回调）
                        if (allowDownSwipeDetail && !dragging && !detailSwipe) {
                            val threshold = 20f * density
                            if (dy > threshold && dy > abs(dx) * 1.2f) {
                                detailSwipe = true
                                moved = true
                                longRunnable?.let { handler.removeCallbacks(it) }
                                longRunnable = null
                                view.parent?.requestDisallowInterceptTouchEvent(true)
                                view.animate().scaleX(1f).scaleY(1f).setDuration(60).start()
                                try {
                                    view.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                                } catch (_: Throwable) {}
                            }
                        }
                        if (!dragging && !detailSwipe && kotlin.math.hypot(dx.toDouble(), dy.toDouble()) > slop) {
                            moved = true
                            longRunnable?.let { handler.removeCallbacks(it) }
                            longRunnable = null
                            view.animate().scaleX(1f).scaleY(1f).setDuration(60).start()
                        }
                        if (dragging) {
                            if (!dragMoved && kotlin.math.hypot(dx.toDouble(), dy.toDouble()) > 4f * density) dragMoved = true
                            view.translationX = e.rawX - downRawX
                            view.translationY = e.rawY - downRawY
                            val hit = findTarget(e.rawX, e.rawY)
                            if (hit?.first != targetId) {
                                clearTarget()
                                targetId = hit?.first
                                if (hit != null) {
                                    targetView = hit.second
                                    // 挤压动画：目标按钮被拖拽按钮压到时轻微缩小+变淡，离开回弹
                                    hit.second.animate().cancel()
                                    hit.second.animate().scaleX(0.86f).scaleY(0.86f).alpha(0.45f)
                                        .setDuration(90).start()
                                }
                            }
                        }
                        return true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        longRunnable?.let { handler.removeCallbacks(it) }
                        longRunnable = null
                        val wasDragging = dragging
                        val wasDetailSwipe = detailSwipe
                        val tgt = targetId
                        dragging = false
                        detailSwipe = false
                        view.alpha = 1f
                        view.translationX = 0f
                        view.translationY = 0f
                        view.translationZ = 0f
                        view.parent?.requestDisallowInterceptTouchEvent(false)
                        view.animate().scaleX(1f).scaleY(1f).setDuration(60).start()
                        clearTarget()
                        if (e.actionMasked == MotionEvent.ACTION_UP) {
                            if (wasDetailSwipe) {
                                onLong?.invoke(spec)
                            } else if (wasDragging) {
                                if (tgt != null) {
                                    onReorder?.invoke(spec.id, tgt)
                                } else if (!dragMoved) {
                                    // 原地长按不移动松手 = 参数卡；一旦拖过（哪怕没落在目标上）松手只取消，不弹卡片
                                    onLong?.invoke(spec)
                                }
                            } else if (!moved) {
                                onTap?.invoke(spec)
                            }
                        }
                        targetId = null
                        return true
                    }
                }
                return false
            }
        })
        v.tag = spec.id
    }

    private var inputActive = true

    /** 键盘出现后才点亮/启用底部操作按钮；键盘收起时变暗且不响应点击。 */
    fun setInputActive(active: Boolean) {
        if (inputActive == active) return
        inputActive = active
        if (!active) {
            // 面板隐藏时抽屉必须同步收起：否则下一次点空白会被“关闭抽屉”吞掉一次点击
            try { closeDrawer(true) } catch (_: Throwable) {}
        }
        alpha = 1f
        visibility = if (active) View.VISIBLE else View.GONE
    }

    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        if (!inputActive) return false
        return super.dispatchTouchEvent(ev)
    }

    fun applyTheme(
        surface: Int, ink: Int, accent: Int,
        panelSub: Int = ink, barBg: Int = accent, barText: Int = ink
    ) {
        surfaceColor = surface
        inkColor = ink
        accentColor = accent
        panelSubColor = panelSub
        barBgColor = barBg
        barTextColor = barText
        updateSurface()
        refreshStates(lastStates)
    }

    fun refreshStates(states: Map<String, EditorActionState?>) {
        lastStates = states
        for (spec in specs) {
            val st = if (spec.actionId != null) states[spec.actionId] else null
            val enabled = st?.enabled ?: true
            val selected = st?.selected == true && enabled
            for (b in buttons[spec.id].orEmpty()) {
                b.isEnabled = enabled
                b.alpha = 1f
                b.setTextColor(if (selected) accentColor else inkColor)
                // 背景切换可能按 drawable padding 重置 TextView padding，先保存再恢复，保证选中不改变按钮大小
                val pl = b.paddingLeft; val pt = b.paddingTop; val pr = b.paddingRight; val pb = b.paddingBottom
                b.background = buttonBg(spec, selected)
                b.setPadding(pl, pt, pr, pb)
            }
        }
    }

    private fun updateDots() {
        pageDots.removeAllViews()
        dots.clear()
        if (pages.size <= 1) return
        for (i in pages.indices) {
            val on = i == currentPage
            val tv = TextView(context).apply {
                text = if (on) "●" else "○"
                textSize = 10f
                setTextColor(if (on) accentColor else withAlpha(panelSubColor, 160))
                setPadding(dp(8f), 0, dp(8f), 0)
                isClickable = true
                isFocusable = false
                setOnClickListener { scrollToPage(i) }
            }
            dots.add(tv)
            pageDots.addView(tv)
        }
    }

    fun scrollToPage(index: Int, smooth: Boolean = true) {
        val idx = index.coerceIn(0, (pages.size - 1).coerceAtLeast(0))
        if (pages.isEmpty()) return
        val x = idx * pageScroll.width.coerceAtLeast(1)
        if (smooth) pageScroll.smoothScrollTo(x, 0) else pageScroll.scrollTo(x, 0)
    }

    fun pageIndexOfTool(id: String): Int {
        val i = specs.indexOfFirst { it.id == id }
        return if (i < 0) -1 else if (i < FIRST_PAGE_SIZE) 0 else 1
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0) {
            val pageWidth = w.coerceAtLeast(dp(200f))
            for (p in pages) {
                val lp = p.layoutParams
                if (lp.width != pageWidth) {
                    lp.width = pageWidth
                    p.layoutParams = lp
                }
            }
            if (drawerOpen) {
                post {
                    if (drawerOpen) {
                        val target = measureDrawerHeight()
                        val lp = drawer.layoutParams
                        lp.height = target
                        drawer.layoutParams = lp
                    }
                }
            }
        }
    }

    override fun onDetachedFromWindow() {
        drawerAnimator?.cancel()
        drawerAnimator = null
        super.onDetachedFromWindow()
    }
}

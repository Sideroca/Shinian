package com.sideroca.shinian

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable as GD
import android.util.AttributeSet
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import kotlin.math.max

/**
 * Flow 编辑器底部旧式操作面板（独立 View）。
 *
 * 结构：
 *   FlowFormatPanel（垂直）
 *     ├─ drawer（4×5 键盘式第二层；GONE 时收起）
 *     │    ├─ 24dp 把手 grip（跟手拖拽收起）
 *     │    ├─ HorizontalScrollView 分页容器（每页 4 行；第一页 20 个旧工具，第二页放新工具）
 *     │    └─ 页码圆点
 *     └─ barScroll（底部单行横向格式栏，收起态）
 *
 * 交互沿用旧 EditActivity / FormatRow：
 *  - 按住底部按钮区上滑（20dp 竖直占优）→ 拉起面板；
 *  - 抽屉内按钮区下滑 → 收起；顶部灰色把手跟手下拉，松手超过 max(28%,56dp) 才收起；
 *  - 打开抽屉时通过 onRequestHideKeyboard 收起键盘（与键盘互斥）；
 *  - 单击正文/标题由宿主在 FlowEditorView.onContentTap / 标题触摸里调用 closeDrawer；
 *  - 所有按钮 isFocusable=false，不抢 FlowEditorView 的 Editable 选区；onAnyDown 供宿主做选区兜底；
 *  - 长按走 Touch.press（480/500ms）并回调宿主已有 show*Dialog；普通点击走既有 action；
 *  - refreshStates() 按 Tool.isSelected/enabled 更新背景、文字色、alpha 与禁用点击。
 */
class FlowFormatPanel @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : LinearLayout(context, attrs) {

    data class Tool(
        val id: String,
        val label: String,
        val onClick: () -> Unit,
        val onLongClick: ((TextView) -> Unit)? = null,
        val isSelected: (() -> Boolean)? = null,
        val isEnabled: (() -> Boolean)? = null,
        /** 选中时显示的替代文字（如旧编辑器「纸底✓」）；null = 不变 */
        val selectedLabel: String? = null,
        val longPressMs: Long = 350L
    )

    var onAnyDown: (() -> Unit)? = null
    var onRequestHideKeyboard: (() -> Unit)? = null
    var onDrawerStateChanged: ((Boolean) -> Unit)? = null

    val isDrawerOpen: Boolean get() = drawerOpen
    val toolCount: Int get() = tools.size
    val pageCount: Int get() = pages.size

    private val density = resources.displayMetrics.density
    private fun dp(v: Float): Int = (v * density).toInt()

    private val ink: Int = safeColor(R.attr.cInk, 0xFF23201A.toInt())
    private val accent: Int = safeColor(R.attr.cAccent, 0xFF2B6FD6.toInt())
    private val sub: Int = safeColor(R.attr.cSub, 0xFF888888.toInt())

    private val tools = ArrayList<Tool>()
    private val buttonsById = HashMap<String, MutableList<TextView>>()
    private val pages = ArrayList<LinearLayout>()
    private val dots = ArrayList<TextView>()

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
    private var drawerTargetH = 0
    private var dragToolId: String? = null
    private var dragTargetId: String? = null
    private var dragDownRawX = 0f
    private var dragDownRawY = 0f

    private companion object {
        const val FIRST_PAGE_SIZE = 20
        const val GRID_COLUMNS = 5
        const val SECOND_PAGE_COLUMNS = 3
    }

    private fun surfaceColor(): Int {
        val base = safeColor(R.attr.cCard, 0xFFF7F4EC.toInt())
        val pct = try {
            Settings.cardOpacity(Settings.pageTarget(Settings.currentPage())).coerceIn(0, 100)
        } catch (_: Throwable) { 100 }
        val a = (pct * 255 / 100).coerceIn(0, 255)
        return (base and 0x00FFFFFF) or (a shl 24)
    }

    fun refreshSurfaceColor() {
        val c = surfaceColor()
        setBackgroundColor(c)
        try { drawer.setBackgroundColor(c) } catch (_: Throwable) {}
    }

    init {
        orientation = VERTICAL
        setBackgroundColor(surfaceColor())
        isFocusable = false
        isFocusableInTouchMode = false
        buildShell()
    }

    private fun safeColor(attr: Int, fallback: Int): Int = try {
        Themes.color(context, attr)
    } catch (_: Throwable) {
        fallback
    }

    private fun buildShell() {
        // ── 展开的 4 行抽屉 ──
        drawer = LinearLayout(context).apply {
            orientation = VERTICAL
            visibility = View.GONE
            elevation = dp(8f).toFloat()
            background = GD().apply {
                shape = GD.RECTANGLE
                setColor(surfaceColor())
                val r = dp(20f).toFloat()
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            }
            clipChildren = false
            clipToPadding = false
        }
        // 顶部 24dp 把手：按住跟手往下拖，松手过阈值才收起
        grip = FrameLayout(context).apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dp(24f))
            isClickable = true
            isFocusable = false
            setPadding(0, dp(2f), 0, 0)
        }
        val handle = View(context).apply {
            background = GD().apply {
                shape = GD.RECTANGLE
                cornerRadius = dp(2f).toFloat()
                setColor(withAlpha(sub, 110))
            }
        }
        grip.addView(handle, FrameLayout.LayoutParams(dp(36f), dp(4f), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
            topMargin = dp(2f)
        })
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
                        closeDrawer()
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
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        }
        pageHost = LinearLayout(context).apply {
            orientation = HORIZONTAL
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

        // ── 收起态的底部单行格式栏 ──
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
            onAnyDown = { this@FlowFormatPanel.onAnyDown?.invoke() }
            onPullUp = { openDrawer() }
            onPullDown = { closeDrawer() }
        }
        barScroll.addView(
            singleRow,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            )
        )
        addView(barScroll)
    }

    /** 提供全部工具（顺序即单行顺序；前 20 个进第一页 4×5，其余进第二页）。 */
    fun setTools(list: List<Tool>) {
        tools.clear()
        val saved = try { Settings.flowToolOrder() } catch (_: Throwable) { emptyList() }
        if (saved.isEmpty()) {
            tools.addAll(list)
        } else {
            val savedIdx = HashMap<String, Int>()
            saved.forEachIndexed { i, id -> if (!savedIdx.containsKey(id)) savedIdx[id] = i }
            val originalIdx = HashMap<String, Int>()
            list.forEachIndexed { i, t -> if (!originalIdx.containsKey(t.id)) originalIdx[t.id] = i }
            tools.addAll(list.sortedWith(compareBy(
                { savedIdx[it.id] ?: (10000 + (originalIdx[it.id] ?: 0)) },
                { originalIdx[it.id] ?: 0 }
            )))
        }
        rebuildUi()
    }

    private fun rebuildUi() {
        buttonsById.clear()
        pages.clear()
        dots.clear()
        pageHost.removeAllViews()
        pageDots.removeAllViews()
        singleRow.removeAllViews()
        currentPage = 0

        val pageWidth = resources.displayMetrics.widthPixels.coerceAtLeast(dp(200f))
        val first = tools.take(FIRST_PAGE_SIZE)
        val second = tools.drop(FIRST_PAGE_SIZE)
        addPage(first, 0, GRID_COLUMNS, pageWidth)
        if (second.isNotEmpty()) addPage(second, 1, SECOND_PAGE_COLUMNS, pageWidth)
        updateDots()
        pageDots.visibility = if (pages.size > 1) View.VISIBLE else View.GONE

        // 底部单行：全部工具（包含新工具；横向可滑）
        val singleH = singleButtonHeight()
        for (t in tools) {
            val btn = makeButton(t, grid = false, cellHeight = singleH)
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
        refreshStates()
    }

    private fun enableDragOverflow(v: View) {
        try {
            if (v is android.view.ViewGroup) {
                v.clipChildren = false
                v.clipToPadding = false
                for (i in 0 until v.childCount) enableDragOverflow(v.getChildAt(i))
            }
        } catch (_: Throwable) {}
    }

    private fun startToolDrag(id: String, v: View, e: MotionEvent) {
        dragToolId = id
        dragTargetId = null
        dragDownRawX = e.rawX
        dragDownRawY = e.rawY
        enableDragOverflow(this)
        v.parent?.requestDisallowInterceptTouchEvent(true)
        try {
            v.animate().scaleX(1.08f).scaleY(1.08f).setDuration(80).start()
            v.translationZ = dp(10f).toFloat()
        } catch (_: Throwable) {}
    }

    private fun findToolTarget(rawX: Float, rawY: Float, excludeId: String): String? {
        var best: String? = null
        var bestDist = Float.MAX_VALUE
        val pad = dp(6f)
        for ((id, list) in buttonsById) {
            if (id == excludeId) continue
            for (b in list) {
                if (!b.isShown) continue
                val loc = IntArray(2)
                b.getLocationOnScreen(loc)
                val l = loc[0] - pad; val t = loc[1] - pad
                val r = loc[0] + b.width + pad; val bt = loc[1] + b.height + pad
                if (rawX < l || rawX > r || rawY < t || rawY > bt) continue
                val cx = loc[0] + b.width / 2f
                val cy = loc[1] + b.height / 2f
                val dist = (rawX - cx) * (rawX - cx) + (rawY - cy) * (rawY - cy)
                if (dist < bestDist) { bestDist = dist; best = id }
            }
        }
        return best
    }

    private fun moveToolDrag(id: String, v: View, e: MotionEvent) {
        v.translationX = e.rawX - dragDownRawX
        v.translationY = e.rawY - dragDownRawY
        val target = findToolTarget(e.rawX, e.rawY, id)
        if (target != dragTargetId) {
            dragTargetId = target
            refreshStates()
            if (target != null) {
                buttonsById[target]?.forEach { if (it.isShown) it.alpha = 0.45f }
            }
        }
    }

    private fun endToolDrag(id: String, v: View, e: MotionEvent, cancelled: Boolean) {
        val target = dragTargetId
        dragToolId = null
        dragTargetId = null
        v.translationX = 0f
        v.translationY = 0f
        v.translationZ = 0f
        v.parent?.requestDisallowInterceptTouchEvent(false)
        if (!cancelled && target != null && target != id) {
            val ia = tools.indexOfFirst { it.id == id }
            val ib = tools.indexOfFirst { it.id == target }
            if (ia >= 0 && ib >= 0 && ia != ib) {
                post {
                    val a = tools[ia]; tools[ia] = tools[ib]; tools[ib] = a
                    try { Settings.setFlowToolOrder(tools.map { it.id }) } catch (_: Throwable) {}
                    rebuildUi()
                    performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM)
                }
            }
        } else {
            refreshStates()
        }
    }

    fun refreshStates() {
        for (t in tools) {
            val selected = try { t.isSelected?.invoke() == true } catch (_: Throwable) { false }
            val enabled = try { t.isEnabled?.invoke() != false } catch (_: Throwable) { true }
            val buttons = buttonsById[t.id] ?: continue
            for (btn in buttons) {
                btn.isEnabled = enabled
                btn.isClickable = enabled
                btn.alpha = if (enabled) 1f else 0.32f
                btn.text = if (selected && t.selectedLabel != null) t.selectedLabel else t.label
                btn.setTextColor(if (selected) accent else ink)
                btn.setBackgroundResource(
                    if (selected) R.drawable.bg_chip_on else R.drawable.bg_btn_line
                )
            }
        }
    }

    fun openDrawer() {
        if (drawerOpen || tools.isEmpty()) return
        drawerOpen = true
        onRequestHideKeyboard?.invoke()
        onDrawerStateChanged?.invoke(true)
        drawerAnimator?.cancel()
        val target = measureDrawerHeight().coerceAtLeast(dp(120f))
        drawerTargetH = target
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
        onDrawerStateChanged?.invoke(false)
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

    /** 返回 true 表示消费了返回键（抽屉已收起）。 */
    fun onBackPressed(): Boolean {
        if (!drawerOpen) return false
        closeDrawer()
        return true
    }

    /** 页码（0-based）跳转；用于小屏/测试。 */
    fun scrollToPage(index: Int, smooth: Boolean = true) {
        val idx = index.coerceIn(0, (pages.size - 1).coerceAtLeast(0))
        if (pages.isEmpty()) return
        val x = idx * pageScroll.width.coerceAtLeast(1)
        if (smooth) pageScroll.smoothScrollTo(x, 0) else pageScroll.scrollTo(x, 0)
    }

    fun pageIndexOfTool(id: String): Int {
        val i = tools.indexOfFirst { it.id == id }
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
                        drawerTargetH = target
                    }
                }
            }
        }
    }

    private fun addPage(list: List<Tool>, pageIndex: Int, columns: Int, pageWidth: Int) {
        val page = LinearLayout(context).apply {
            orientation = VERTICAL
            layoutParams = LinearLayout.LayoutParams(pageWidth, LinearLayout.LayoutParams.WRAP_CONTENT)
            setPadding(0, dp(2f), 0, dp(2f))
        }
        val cellH = gridCellHeight()
        for (chunk in list.chunked(columns)) {
            val row = FormatRow(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12f), dp(5f), dp(12f), dp(5f))
                isFocusable = false
                onAnyDown = { this@FlowFormatPanel.onAnyDown?.invoke() }
                onPullDown = { closeDrawer() }
            }
            for ((i, t) in chunk.withIndex()) {
                val btn = makeButton(t, grid = true, cellHeight = cellH)
                val lp = LinearLayout.LayoutParams(0, cellH, 1f).apply {
                    marginEnd = if (i < chunk.lastIndex) dp(8f) else 0
                }
                row.addView(btn, lp)
            }
            // 不足整行时补空位，保持 5 列/3 列网格宽度一致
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

    private fun makeButton(t: Tool, grid: Boolean, cellHeight: Int): TextView {
        val single = t.label.length == 1
        val b: TextView = when {
            t.label == "S" -> StrikeLabel(context)
            single -> CenteredGlyphLabel(context)
            else -> TextView(context)
        }
        b.apply {
            text = t.label
            textSize = if (single) 17f else 13f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
            setTextColor(ink)
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            if (single) setPadding(0, 0, 0, dp(2f))
            else if (grid) setPadding(dp(2f), 0, dp(2f), 0)
            else setPadding(dp(14f), 0, dp(14f), 0)
            background = ContextCompat.getDrawable(context, R.drawable.bg_btn_line)
            isClickable = true
            isFocusable = false
            isFocusableInTouchMode = false
            minimumHeight = 0
            minimumWidth = 0
            includeFontPadding = false
            if (t.label == "B") {
                paint.style = android.graphics.Paint.Style.FILL_AND_STROKE
                paint.strokeJoin = android.graphics.Paint.Join.ROUND
                paint.strokeWidth = 0.9f * density
            } else if (t.label == "I") {
                setTypeface(typeface, Typeface.ITALIC)
                paint.textSkewX = -0.05f
            } else if (t.label == "U") {
                paintFlags = paintFlags or android.graphics.Paint.UNDERLINE_TEXT_FLAG
            } else if (t.label == "阴影") {
                setShadowLayer(dp(2.5f).toFloat(), 0f, dp(1.5f).toFloat(), 0x77000000)
            }
            setOnClickListener {
                if (t.isEnabled?.invoke() == false) return@setOnClickListener
                onAnyDown?.invoke()
                t.onClick()
                post { refreshStates() }
            }
        }
        Touch.press(
            b,
            0.95f,
            onDown = { onAnyDown?.invoke() },
            holdMs = t.longPressMs,
            onHold = if (t.onLongClick != null) {
                {
                    if (t.isEnabled?.invoke() != false) {
                        t.onLongClick.invoke(b)
                        post { refreshStates() }
                    }
                }
            } else null,
            onDragStart = { v, e -> startToolDrag(t.id, v, e) },
            onDrag = { v, e -> moveToolDrag(t.id, v, e) },
            onDragEnd = { v, e, cancelled -> endToolDrag(t.id, v, e, cancelled) }
        )
        // 单行栏条/网格尺寸由 addPage / singleRow 决定；这里只设置单个字符的方形约束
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
        buttonsById.getOrPut(t.id) { ArrayList() }.add(b)
        return b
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

    private fun updateDots() {
        pageDots.removeAllViews()
        dots.clear()
        if (pages.size <= 1) return
        for (i in pages.indices) {
            val on = i == currentPage
            val tv = TextView(context).apply {
                text = if (on) "●" else "○"
                textSize = 10f
                setTextColor(if (on) accent else sub)
                setPadding(dp(8f), 0, dp(8f), 0)
                isClickable = true
                isFocusable = false
                setOnClickListener { scrollToPage(i) }
            }
            dots.add(tv)
            pageDots.addView(tv)
        }
    }

    private fun withAlpha(color: Int, alpha: Int): Int =
        (color and 0x00FFFFFF) or (alpha.coerceIn(0, 255) shl 24)

    override fun onDetachedFromWindow() {
        drawerAnimator?.cancel()
        drawerAnimator = null
        super.onDetachedFromWindow()
    }
}

package com.sideroca.shinian.editor.ui

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.sideroca.shinian.R
import com.sideroca.shinian.Settings
import com.sideroca.shinian.TextPalette
import com.sideroca.shinian.Themes
import com.sideroca.shinian.Touch

/**
 * 终局编辑页的旧版 UI 套件：卡片、按钮、滑条、颜色盘、Popup 居中卡。
 * 所有积木只引用主题属性与公共 drawable（bg_card / bg_btn_line / bg_chip_on），
 * 后续复刻 AI 设计主题时不用改业务弹窗，只换主题/样式资源即可。
 */
object EditorUiKit {

    fun dp(ctx: Context, v: Float): Int = (v * ctx.resources.displayMetrics.density).toInt()

    fun color(ctx: Context, attr: Int, fallback: Int): Int =
        try { Themes.color(ctx, attr) } catch (_: Throwable) { fallback }

    fun ink(ctx: Context): Int = SkinStore.resolveColor(ctx, "text", color(ctx, R.attr.cInk, 0xFF23201A.toInt()))
    fun sub(ctx: Context): Int = SkinStore.resolveColor(ctx, "subText", color(ctx, R.attr.cSub, 0xFF888888.toInt()))
    fun accent(ctx: Context): Int = SkinStore.resolveColor(ctx, "accent", color(ctx, R.attr.cAccent, 0xFF2B6FD6.toInt()))
    fun panel(ctx: Context): Int = SkinStore.resolveColor(ctx, "panelBg", color(ctx, R.attr.cPanel, 0xFFF7F4EC.toInt()))
    fun cardStroke(ctx: Context): Int = SkinStore.resolveColor(ctx, "cardStroke", color(ctx, R.attr.cLine, 0xFFE6DDC6.toInt()))

    /** 旧版卡片内容容器（统一内边距與纵向排列）。 */
    fun box(ctx: Context): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(ctx, 20f), dp(ctx, 8f), dp(ctx, 20f), dp(ctx, 6f))
    }

    fun title(ctx: Context, text: String): TextView = TextView(ctx).apply {
        this.text = text
        textSize = 16f
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        setTextColor(ink(ctx))
        setPadding(0, dp(ctx, 4f), 0, dp(ctx, 8f))
    }

    fun sectionLabel(ctx: Context, text: String): TextView = TextView(ctx).apply {
        this.text = text
        textSize = 14f
        setTextColor(ink(ctx))
        setPadding(0, dp(ctx, 10f), 0, dp(ctx, 4f))
    }

    fun hint(ctx: Context, text: String): TextView = TextView(ctx).apply {
        this.text = text
        textSize = 12f
        setTextColor(sub(ctx))
        setPadding(0, dp(ctx, 6f), 0, dp(ctx, 4f))
    }

    /** 旧版 chip：未选中 bg_btn_line，选中 bg_chip_on；带按压反馈。 */
    fun chip(ctx: Context, label: String, selected: Boolean = false, onClick: (() -> Unit)? = null): TextView =
        TextView(ctx).apply {
            text = label
            textSize = 13f
            gravity = Gravity.CENTER
            isSingleLine = true
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(dp(ctx, 14f), dp(ctx, 9f), dp(ctx, 14f), dp(ctx, 9f))
            setTextColor(if (selected) accent(ctx) else ink(ctx))
            background = ContextCompat.getDrawable(ctx, if (selected) R.drawable.bg_chip_on else R.drawable.bg_btn_line)
            isClickable = true
            if (onClick != null) setOnClickListener { onClick() }
            Touch.press(this, 0.95f)
        }

    fun actionButton(ctx: Context, label: String, onClick: () -> Unit): TextView =
        TextView(ctx).apply {
            text = label
            textSize = 13.5f
            gravity = Gravity.CENTER
            minHeight = dp(ctx, 44f)
            setTextColor(ink(ctx))
            background = ContextCompat.getDrawable(ctx, R.drawable.bg_btn_line)
            isClickable = true
            setPadding(dp(ctx, 10f), dp(ctx, 10f), dp(ctx, 10f), dp(ctx, 10f))
            setOnClickListener { onClick() }
            Touch.press(this, 0.96f)
        }

    fun field(ctx: Context, initial: String = "", hintText: String = "", multiLine: Boolean = false): EditText =
        EditText(ctx).apply {
            setText(initial)
            hint = hintText
            textSize = 14.5f
            setTextColor(ink(ctx))
            setHintTextColor(sub(ctx))
            setPadding(dp(ctx, 10f), dp(ctx, 9f), dp(ctx, 10f), dp(ctx, 9f))
            background = ContextCompat.getDrawable(ctx, R.drawable.bg_btn_line)
            if (multiLine) {
                inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
                minLines = 3
            }
        }

    /** 旧版滑条行：标题：值 + SeekBar；带 Ratchet 粒度。 */
    fun sliderRow(
        ctx: Context,
        title: String,
        min: Int,
        max: Int,
        initial: Int,
        fmt: (Int) -> String,
        onChange: (Int) -> Unit
    ): LinearLayout = sliderRowWithTracking(ctx, title, min, max, initial, fmt, null, null, onChange)

    /** 带拖动开始/结束回调的滑条行（面积弹窗拖动时调卡片 alpha 用）。 */
    fun sliderRowWithTracking(
        ctx: Context,
        title: String,
        min: Int,
        max: Int,
        initial: Int,
        fmt: (Int) -> String,
        onStartTracking: (() -> Unit)?,
        onStopTracking: (() -> Unit)?,
        onChange: (Int) -> Unit
    ): LinearLayout {
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(ctx, 6f), 0, dp(ctx, 4f))
        }
        val label = TextView(ctx).apply {
            text = "$title：${fmt(initial)}"
            textSize = 14f
            setTextColor(ink(ctx))
        }
        val bar = SeekBar(ctx).apply {
            this.max = (max - min).coerceAtLeast(1)
            progress = (initial - min).coerceIn(0, this.max)
            setPadding(dp(ctx, 4f), dp(ctx, 4f), dp(ctx, 4f), dp(ctx, 4f))
        }
        fun cardRoot(): View? {
            var p: android.view.ViewParent? = bar.parent
            while (p != null) {
                if (p is com.sideroca.shinian.ui.ClickSoundFrameLayout) return p
                p = p.parent
            }
            return null
        }
        bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                val v = min + progress
                label.text = "$title：${fmt(v)}"
                onChange(v)
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {
                // 调控滑条时自动降低所在卡片透明度，尽量不遮住预览；只影响浮层卡片，不动整页设置页。
                cardRoot()?.alpha = 0.62f
                onStartTracking?.invoke()
            }
            override fun onStopTrackingTouch(sb: SeekBar?) {
                cardRoot()?.alpha = 1f
                onStopTracking?.invoke()
            }
        })
        row.addView(label)
        row.addView(bar)
        return row
    }

    /**
     * 旧版居中非焦点/输入卡：全屏透明 PopupWindow，内容用 bg_card 背景，始终在键盘上方可视区居中。
     * focusable=true 时里面可以正常弹键盘输入（公式/折叠/跳转等表单）。
     */
    fun showCard(
        activity: Activity,
        anchor: View?,
        content: LinearLayout,
        focusable: Boolean = false,
        onDismiss: (() -> Unit)? = null,
        backgroundAlpha: Int = 255
    ): PopupWindow? {
        val d = activity.resources.displayMetrics.density
        fun dp(v: Float) = (v * d).toInt()
        val root = com.sideroca.shinian.ui.ClickSoundFrameLayout(activity)
        val wrap = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = ContextCompat.getDrawable(activity, R.drawable.bg_card)?.mutate()?.also {
                it.alpha = backgroundAlpha.coerceIn(0, 255)
            }
            elevation = dp(12f).toFloat()
            setPadding(dp(8f), dp(6f), dp(8f), dp(8f))
            isClickable = true
            setOnClickListener { }
        }
        val cardScroll = ScrollView(activity).apply {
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
        root.isClickable = true
        var popup: PopupWindow? = null
        root.setOnClickListener { popup?.dismiss() }
        popup = PopupWindow(
            root,
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
            focusable
        ).apply {
            isOutsideTouchable = focusable
            isClippingEnabled = false
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setOnDismissListener { onDismiss?.invoke() }
        }
        val a = anchor ?: activity.window?.decorView
        if (a == null) { popup.dismiss(); return null }
        a.post {
            val sw = activity.resources.displayMetrics.widthPixels
            val sh = activity.resources.displayMetrics.heightPixels
            val margin = dp(8f)
            var topIn = 0; var bottomIn = 0; var leftIn = 0; var rightIn = 0
            try {
                val wi = ViewCompat.getRootWindowInsets(a)
                if (wi != null) {
                    // 卡片始终以整个屏幕（扣除系统栏，不扣键盘）为中心，避免键盘弹出时把卡片顶到屏幕顶端
                    val sys = wi.getInsets(WindowInsetsCompat.Type.systemBars())
                    topIn = sys.top; leftIn = sys.left; rightIn = sys.right
                    bottomIn = sys.bottom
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
            // 卡片最多占屏高 62%（留出足够的“点外面关闭”区域；内容多时内部滚动）。
            val maxH = (visH - margin * 2).coerceAtLeast(dp(100f)).coerceAtMost((sh * 0.62f).toInt())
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
            try { popup.showAtLocation(a, Gravity.NO_GRAVITY, 0, 0) } catch (_: Throwable) {}
            try { com.sideroca.shinian.ui.UiDialogControls.attachPopup(activity, popup) } catch (_: Throwable) {}
        }
        return popup
    }

    /** 设置弹窗整体内容 alpha（媒体面积滑条拖动时 0.8，松手 1.0）。 */
    fun setPopupAlpha(popup: PopupWindow?, alpha: Float) {
        try {
            popup?.contentView?.alpha = alpha.coerceIn(0f, 1f)
        } catch (_: Throwable) {}
    }

    /**
     * 两页参数卡（不依赖 UiCardSpecs/UiPageSpec，复用同一套 PopupWindow 样式与定位）：
     * 顶部两个等宽 tab 切换页面，内容区内部滚动、最多占屏高 62%，切页自动重测高度。
     * 页面 View 由调用方构建（建议用 box(ctx)），适合“操作页 / 参数页”这类避免长瀑布流的卡片。
     */
    fun showTwoPageCard(
        activity: Activity,
        anchor: View?,
        tabLabels: List<String>,
        pages: List<View>,
        initialPage: Int = 0,
        focusable: Boolean = false,
        onDismiss: (() -> Unit)? = null,
        onPageChanged: ((Int) -> Unit)? = null,
        backgroundAlpha: Int = 255
    ): PopupWindow? {
        if (tabLabels.isEmpty() || tabLabels.size != pages.size) return null
        val d = activity.resources.displayMetrics.density
        fun dp(v: Float) = (v * d).toInt()
        val root = com.sideroca.shinian.ui.ClickSoundFrameLayout(activity)
        val wrap = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = ContextCompat.getDrawable(activity, R.drawable.bg_card)?.mutate()?.also {
                it.alpha = backgroundAlpha.coerceIn(0, 255)
            }
            elevation = dp(12f).toFloat()
            setPadding(dp(8f), dp(6f), dp(8f), dp(8f))
            isClickable = true
            setOnClickListener { }
        }
        val tabRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10f), dp(6f), dp(10f), dp(4f))
        }
        val tabViews = ArrayList<TextView>()
        var currentPage = initialPage.coerceIn(0, pages.lastIndex)
        var selectPage: (Int) -> Unit = {}
        for (i in tabLabels.indices) {
            val tv = TextView(activity).apply {
                text = tabLabels[i]
                textSize = 13.5f
                gravity = Gravity.CENTER
                isSingleLine = true
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(dp(4f), dp(10f), dp(4f), dp(10f))
                isClickable = true
                setOnClickListener { selectPage(i) }
                Touch.press(this, 0.96f)
            }
            try {
                com.sideroca.shinian.ui.UiControlTags.tag(tv, "card.media.tab.$i")
                com.sideroca.shinian.ui.UiControlRuntime.discoverControl(
                    activity, "card.media",
                    com.sideroca.shinian.core.ui.UiControlDescriptor(
                        controlId = "card.media.tab.$i",
                        displayName = "媒体卡页签 ${tabLabels[i]}",
                        page = "card.media"
                    )
                )
            } catch (_: Throwable) {}
            tabRow.addView(tv, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (i > 0) marginStart = dp(6f)
            })
            tabViews.add(tv)
        }
        wrap.addView(tabRow, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))
        val cardScroll = ScrollView(activity).apply {
            isFillViewport = false
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        }
        val pageHost = FrameLayout(activity)
        for (i in pages.indices) {
            try {
                com.sideroca.shinian.ui.UiControlTags.tag(pages[i], "card.media.page.$i")
                com.sideroca.shinian.ui.UiControlRuntime.discoverControl(
                    activity, "card.media",
                    com.sideroca.shinian.core.ui.UiControlDescriptor(
                        controlId = "card.media.page.$i",
                        displayName = "媒体卡第 ${i + 1} 页",
                        page = "card.media"
                    )
                )
            } catch (_: Throwable) {}
            pageHost.addView(pages[i], FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT
            ))
            pages[i].visibility = if (i == currentPage) View.VISIBLE else View.GONE
        }
        cardScroll.addView(pageHost, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT
        ))
        wrap.addView(cardScroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))
        fun refreshTabs() {
            tabViews.forEachIndexed { idx, tv ->
                val sel = idx == currentPage
                tv.setTextColor(if (sel) accent(activity) else ink(activity))
                tv.background = ContextCompat.getDrawable(activity, if (sel) R.drawable.bg_chip_on else R.drawable.bg_btn_line)
            }
        }
        refreshTabs()
        val cardLp = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT
        )
        root.addView(wrap, cardLp)
        root.isClickable = true
        var popup: PopupWindow? = null
        root.setOnClickListener { popup?.dismiss() }
        popup = PopupWindow(
            root,
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
            focusable
        ).apply {
            isOutsideTouchable = focusable
            isClippingEnabled = false
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setOnDismissListener { onDismiss?.invoke() }
        }
        val a = anchor ?: activity.window?.decorView
        if (a == null) {
            popup?.dismiss()
            return null
        }
        fun layoutCard(show: Boolean) {
            val sw = activity.resources.displayMetrics.widthPixels
            val sh = activity.resources.displayMetrics.heightPixels
            val margin = dp(8f)
            var topIn = 0; var bottomIn = 0; var leftIn = 0; var rightIn = 0
            try {
                val wi = ViewCompat.getRootWindowInsets(a)
                if (wi != null) {
                    val sys = wi.getInsets(WindowInsetsCompat.Type.systemBars())
                    topIn = sys.top; leftIn = sys.left; rightIn = sys.right
                    bottomIn = sys.bottom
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
            val maxH = (visH - margin * 2).coerceAtLeast(dp(100f)).coerceAtMost((sh * 0.62f).toInt())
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
            if (show) {
                try { popup?.showAtLocation(a, Gravity.NO_GRAVITY, 0, 0) } catch (_: Throwable) {}
                try { popup?.let { com.sideroca.shinian.ui.UiDialogControls.attachPopup(activity, it) } } catch (_: Throwable) {}
            } else {
                wrap.requestLayout()
                root.requestLayout()
            }
        }
        selectPage = { index ->
            val i = index.coerceIn(0, pages.lastIndex)
            if (i != currentPage) {
                pages[currentPage].visibility = View.GONE
                pages[i].visibility = View.VISIBLE
                currentPage = i
                cardScroll.scrollTo(0, 0)
                refreshTabs()
                onPageChanged?.invoke(i)
                pageHost.requestLayout()
                root.post { layoutCard(false) }
            }
        }
        a.post {
            layoutCard(true)
        }
        return popup
    }

    /** 旧版颜色盘：TextPalette 色块网格；0 = 默认颜色。 */
    fun showColorPalette(activity: Activity, titleText: String, initialColor: Int? = null, onPick: (Int) -> Unit) {
        val box = box(activity)
        val d = activity.resources.displayMetrics.density
        var chosen = initialColor ?: 0xFF1F2329.toInt()

        // 顶部预览
        val preview = View(activity)
        val hexLabel = TextView(activity).apply {
            textSize = 12.5f
            setTextColor(sub(activity))
            setPadding(0, dp(activity, 6f), 0, 0)
        }
        fun refreshPreview() {
            preview.background = GradientDrawable().apply {
                cornerRadius = 10f * d
                setColor(chosen)
                setStroke((1f * d).toInt().coerceAtLeast(1), 0x55000000)
            }
            hexLabel.text = String.format("#%08X", chosen)
        }
        box.addView(preview, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(activity, 44f)))
        box.addView(hexLabel, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        // 色板
        val grid = android.widget.GridLayout(activity).apply {
            columnCount = 5
            setPadding(dp(activity, 4f), dp(activity, 8f), dp(activity, 4f), dp(activity, 4f))
        }
        var alphaBar: SeekBar? = null
        var alphaLabel: TextView? = null
        var input: EditText? = null
        fun setChosenColor(color: Int, syncInput: Boolean = true) {
            chosen = color
            val a = (color ushr 24) and 0xFF
            alphaBar?.let { if (it.progress != a) it.progress = a }
            alphaLabel?.text = "透明度 · $a / 255"
            if (syncInput) input?.setText(String.format("#%08X", color))
            refreshPreview()
        }
        fun addSwatch(c: Int, name: String) {
            val v = TextView(activity).apply {
                text = ""
                contentDescription = name
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(c)
                    setStroke(dp(activity, 1f), 0x55000000)
                }
                setOnClickListener { setChosenColor((c and 0x00FFFFFF) or (0xFF shl 24)) }
            }
            grid.addView(v, android.widget.GridLayout.LayoutParams().apply {
                width = dp(activity, 38f); height = dp(activity, 38f)
                marginEnd = dp(activity, 8f); bottomMargin = dp(activity, 8f)
            })
        }
        TextPalette.DISTINCT.forEach { name -> TextPalette.colorOf(name)?.let { addSwatch(it, name) } }
        TextPalette.COLORS.forEach { (name, c) -> addSwatch(c, name) }
        box.addView(android.widget.HorizontalScrollView(activity).apply { addView(grid) })

        // 夕汀 64 套配色预设（全部 11 个语义槽 + derived，去重后滚动选择）
        try {
            box.addView(TextView(activity).apply {
                text = "夕汀 64 套配色预设"
                textSize = 12f
                setTextColor(sub(activity))
                setPadding(0, dp(activity, 6f), 0, dp(activity, 2f))
            })
            val presetGrid = android.widget.GridLayout(activity).apply {
                columnCount = 8
                setPadding(dp(activity, 2f), dp(activity, 2f), dp(activity, 2f), dp(activity, 2f))
            }
            val seen = LinkedHashSet<Int>()
            val slots = listOf("bg", "card", "accent", "text", "subText", "panelBg", "panelText", "panelSub", "barBg", "barText", "cardStroke")
            for (p in com.sideroca.shinian.Themes.palettes(activity)) {
                for (slot in slots) seen.add(p.color(slot))
                for (v in p.derived.values) seen.add(v)
            }
            for (c in seen) {
                val sw = TextView(activity).apply {
                    text = ""
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(c)
                        setStroke(dp(activity, 1f), 0x55000000)
                    }
                    setOnClickListener { setChosenColor((c and 0x00FFFFFF) or (0xFF shl 24)) }
                }
                presetGrid.addView(sw, android.widget.GridLayout.LayoutParams().apply {
                    width = dp(activity, 28f); height = dp(activity, 28f)
                    marginEnd = dp(activity, 5f); bottomMargin = dp(activity, 5f)
                })
            }
            val presetScroll = android.widget.ScrollView(activity).apply {
                addView(presetGrid)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(activity, 170f)
                )
            }
            box.addView(presetScroll)
        } catch (_: Throwable) {
        }

        // 手动输入颜色（#RRGGBB / #AARRGGBB / 0x... / 整数 / R,G,B[,A]）
        val inputField = EditText(activity).apply {
            hint = "#RRGGBB / #AARRGGBB / 0xAARRGGBB / 4294198070"
            textSize = 13.5f
            isSingleLine = true
            setTextColor(ink(activity))
            setHintTextColor(sub(activity))
            setPadding(dp(activity, 10f), dp(activity, 8f), dp(activity, 10f), dp(activity, 8f))
            background = ContextCompat.getDrawable(activity, R.drawable.bg_btn_line)
        }
        input = inputField
        val inputRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        inputRow.addView(inputField, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        inputRow.addView(chip(activity, "填入", selected = true) {
            val parsed = parseColorText(inputField.text?.toString().orEmpty())
            if (parsed != null) setChosenColor(parsed) else android.widget.Toast.makeText(activity, "颜色格式不对", android.widget.Toast.LENGTH_SHORT).show()
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            .apply { marginStart = dp(activity, 8f) })
        box.addView(inputRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dp(activity, 8f) })

        // 透明度滑条（和字色放在一起）
        val alphaLbl = TextView(activity).apply {
            textSize = 13.5f
            setTextColor(ink(activity))
            setPadding(0, dp(activity, 10f), 0, 0)
        }
        alphaLabel = alphaLbl
        val alphaSeek = SeekBar(activity).apply {
            max = 255
            progress = (chosen ushr 24) and 0xFF
            setPadding(dp(activity, 4f), dp(activity, 4f), dp(activity, 4f), dp(activity, 4f))
        }
        alphaBar = alphaSeek
        alphaSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                chosen = (chosen and 0x00FFFFFF) or (progress.coerceIn(0, 255) shl 24)
                alphaLbl.text = "透明度 · $progress / 255"
                refreshPreview()
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })
        box.addView(alphaLbl, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        box.addView(alphaSeek, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        inputField.setText(String.format("#%08X", chosen))
        refreshPreview()
        alphaLbl.text = "透明度 · ${(chosen ushr 24) and 0xFF} / 255"

        com.sideroca.shinian.ui.PageSpecDialogs.shellDialog(
            activity, "dialog.color_palette", titleText,
            slots = listOf("body" to box),
            actions = listOf(
                com.sideroca.shinian.ui.PageSpecDialogs.ShellAction("默认颜色", "dialog.color_palette.default") {
                    onPick(0)
                },
                com.sideroca.shinian.ui.PageSpecDialogs.ShellAction("取消", "dialog.color_palette.cancel"),
                com.sideroca.shinian.ui.PageSpecDialogs.ShellAction("应用", "dialog.color_palette.confirm", style = "primary") {
                    val typed = inputField.text?.toString()?.trim().orEmpty()
                    // 输入框里是用户手改的数值就优先按输入解析；否则用滑条/色块当前色
                    val parsed = if (typed.isNotEmpty() && parseColorText(typed) != null) parseColorText(typed)!! else chosen
                    onPick(parsed)
                }
            ),
            paddingDp = 4f
        )
    }

    private fun parseColorText(raw: String): Int? {
        val t = raw.trim()
        if (t.isEmpty()) return null
        try {
            fun hexValue(h: String): Int? = when (h.length) {
                3 -> {
                    val r = h[0].digitToIntOrNull(16) ?: return null
                    val g = h[1].digitToIntOrNull(16) ?: return null
                    val b = h[2].digitToIntOrNull(16) ?: return null
                    (0xFF shl 24) or ((r * 17) shl 16) or ((g * 17) shl 8) or (b * 17)
                }
                4 -> {
                    val a = h[0].digitToIntOrNull(16) ?: return null
                    val r = h[1].digitToIntOrNull(16) ?: return null
                    val g = h[2].digitToIntOrNull(16) ?: return null
                    val b = h[3].digitToIntOrNull(16) ?: return null
                    ((a * 17) shl 24) or ((r * 17) shl 16) or ((g * 17) shl 8) or (b * 17)
                }
                6 -> (0xFF shl 24) or h.toLong(16).toInt()
                8 -> h.toLong(16).toInt()
                else -> null
            }
            if (t.startsWith("#")) return hexValue(t.substring(1))
            if (t.startsWith("0x", true)) {
                val h = t.substring(2)
                return when (h.length) {
                    3, 4, 6, 8 -> hexValue(h)
                    else -> h.toLongOrNull(16)?.toInt()
                }
            }
            if (t.contains(",")) {
                val p = t.split(',').mapNotNull { it.trim().toIntOrNull() }
                if (p.size == 3 && p.all { it in 0..255 }) return (0xFF shl 24) or (p[0] shl 16) or (p[1] shl 8) or p[2]
                if (p.size == 4 && p.all { it in 0..255 }) return (p[0] shl 24) or (p[1] shl 16) or (p[2] shl 8) or p[3]
                return null
            }
            return t.toLongOrNull()?.toInt()
        } catch (_: Throwable) {
            return null
        }
    }
}

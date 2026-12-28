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
        bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                val v = min + progress
                label.text = "$title：${fmt(v)}"
                onChange(v)
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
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
        onDismiss: (() -> Unit)? = null
    ): PopupWindow? {
        val d = activity.resources.displayMetrics.density
        fun dp(v: Float) = (v * d).toInt()
        val root = FrameLayout(activity)
        val wrap = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = ContextCompat.getDrawable(activity, R.drawable.bg_card)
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
                    val sys = wi.getInsets(WindowInsetsCompat.Type.systemBars())
                    val ime = wi.getInsets(WindowInsetsCompat.Type.ime())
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
            try { popup.showAtLocation(a, Gravity.NO_GRAVITY, 0, 0) } catch (_: Throwable) {}
        }
        return popup
    }

    /** 旧版颜色盘：TextPalette 色块网格；0 = 默认颜色。 */
    fun showColorPalette(activity: Activity, titleText: String, onPick: (Int) -> Unit) {
        val box = box(activity)
        val grid = android.widget.GridLayout(activity).apply {
            columnCount = 5
            setPadding(dp(activity, 8f), dp(activity, 8f), dp(activity, 8f), dp(activity, 8f))
        }
        val dlgHolder = arrayOfNulls<AlertDialog>(1)
        fun addSwatch(c: Int, name: String) {
            val v = TextView(activity).apply {
                text = ""
                contentDescription = name
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(c)
                    setStroke(dp(activity, 1f), 0x55000000)
                }
                setOnClickListener {
                    onPick(c)
                    dlgHolder[0]?.dismiss()
                }
            }
            grid.addView(v, android.widget.GridLayout.LayoutParams().apply {
                width = dp(activity, 38f); height = dp(activity, 38f)
                marginEnd = dp(activity, 8f); bottomMargin = dp(activity, 8f)
            })
        }
        TextPalette.DISTINCT.forEach { name -> TextPalette.colorOf(name)?.let { addSwatch(it, name) } }
        TextPalette.COLORS.forEach { (name, c) -> addSwatch(c, name) }
        box.addView(android.widget.HorizontalScrollView(activity).apply { addView(grid) })
        val dlg = AlertDialog.Builder(activity)
            .setTitle(titleText)
            .setView(box)
            .setNeutralButton("默认颜色", null)
            .setNegativeButton("取消", null)
            .create()
        dlgHolder[0] = dlg
        dlg.setOnShowListener {
            dlg.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                onPick(0)
                dlg.dismiss()
            }
        }
        dlg.show()
    }
}

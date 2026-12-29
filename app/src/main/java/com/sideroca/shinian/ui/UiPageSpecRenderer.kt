package com.sideroca.shinian.ui

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import com.sideroca.shinian.R
import com.sideroca.shinian.Themes
import com.sideroca.shinian.core.ui.UiActionRegistry
import com.sideroca.shinian.core.ui.UiNode
import com.sideroca.shinian.core.ui.UiPageSpec
import com.sideroca.shinian.core.ui.UiTabSpec

/**
 * PageSpec 的 Android 2D 渲染后端。它是“一个后端”，不是 UI 数据的归属；
 * 未来 3D/桌面可读同一份 PageSpec/ControlRef/ActionRef，不重写页面数据。
 */
class UiPageSpecRenderer(
    private val ctx: Context,
    private val actions: UiActionRegistry,
    private val slotProvider: ((String, String) -> View?)? = null,
    private val controlProvider: ((String) -> View?)? = null
) {
    private fun dp(v: Float): Int = (v * ctx.resources.displayMetrics.density).toInt()
    private fun ink() = Themes.color(ctx, R.attr.cInk)
    private fun sub() = Themes.color(ctx, R.attr.cSub)
    private fun accent() = Themes.color(ctx, R.attr.cAccent)
    private fun line() = Themes.color(ctx, R.attr.cLine)
    private fun danger() = try { Themes.color(ctx, R.attr.cRed) } catch (_: Throwable) { 0xFFB33A3A.toInt() }

    private var currentPageId: String = ""

    fun render(page: UiPageSpec): View {
        currentPageId = page.pageId
        val root = renderNode(page.root)
        root.tag = "ui_page_spec:${page.pageId}@${page.version}"
        return root
    }

    private fun renderNode(node: UiNode): View {
        return when (node) {
            is UiNode.Column -> renderColumn(node)
            is UiNode.Row -> renderRow(node)
            is UiNode.Grid -> renderGrid(node)
            is UiNode.Card -> renderCard(node)
            is UiNode.Section -> renderSection(node)
            is UiNode.Tabs -> renderTabs(node)
            is UiNode.Text -> renderText(node)
            is UiNode.ActionRef -> renderAction(node)
            is UiNode.ControlRef -> renderControlRef(node)
            is UiNode.NativeSlot -> renderNativeSlot(node)
            is UiNode.Repeat -> renderRepeat(node)
            is UiNode.Spacer -> View(ctx).apply {
                layoutParams = LinearLayout.LayoutParams(1, dp(node.heightDp))
            }
            is UiNode.Divider -> View(ctx).apply {
                setBackgroundColor(line())
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, 1
                ).apply { topMargin = dp(4f); bottomMargin = dp(4f) }
            }
        }
    }

    private fun renderColumn(node: UiNode.Column): View {
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(node.paddingDp), dp(node.paddingDp), dp(node.paddingDp), dp(node.paddingDp))
        }
        node.children.forEachIndexed { i, child ->
            val v = renderNode(child)
            box.addView(v, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { if (i > 0) topMargin = dp(node.spacingDp) })
        }
        return box
    }

    private fun renderRow(node: UiNode.Row): View {
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        node.children.forEachIndexed { i, child ->
            val v = renderNode(child)
            val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (i > 0) marginStart = dp(node.spacingDp)
            }
            row.addView(v, lp)
        }
        return row
    }

    private fun renderGrid(node: UiNode.Grid): View {
        val box = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val cols = node.columns.coerceAtLeast(1)
        var row: LinearLayout? = null
        node.children.forEachIndexed { i, child ->
            if (i % cols == 0) {
                row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
                box.addView(row, LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { if (i > 0) topMargin = dp(node.spacingDp) })
            }
            val v = renderNode(child)
            row?.addView(v, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (i % cols != 0) marginStart = dp(node.spacingDp)
            })
        }
        return box
    }

    private fun renderCard(node: UiNode.Card): View {
        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(node.paddingDp), dp(node.paddingDp), dp(node.paddingDp), dp(node.paddingDp))
            background = GradientDrawable().apply {
                cornerRadius = dp(14f).toFloat()
                setColor(Color.argb(18, 0, 0, 0))
            }
        }
        if (node.title.isNotBlank()) {
            card.addView(TextView(ctx).apply {
                text = node.title
                textSize = 15f
                setTextColor(ink())
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setPadding(0, 0, 0, dp(4f))
            })
        }
        for (child in node.children) {
            card.addView(renderNode(child), LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4f) })
        }
        return card
    }

    private fun renderSection(node: UiNode.Section): View {
        val box = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val content = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val header = TextView(ctx).apply {
            text = (if (node.collapsible && node.defaultOpen) "▾ " else if (node.collapsible) "▸ " else "") + node.title
            textSize = 13.5f
            setTextColor(accent())
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setPadding(0, dp(10f), 0, dp(4f))
            if (node.collapsible) {
                isClickable = true
                setOnClickListener {
                    val show = content.visibility != View.VISIBLE
                    content.visibility = if (show) View.VISIBLE else View.GONE
                    text = (if (show) "▾ " else "▸ ") + node.title
                }
            }
        }
        box.addView(header)
        for (child in node.children) {
            content.addView(renderNode(child), LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(2f) })
        }
        content.visibility = if (!node.collapsible || node.defaultOpen) View.VISIBLE else View.GONE
        box.addView(content)
        return box
    }

    private fun renderTabs(node: UiNode.Tabs): View {
        val box = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val tabRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        val tabScroll = HorizontalScrollView(ctx).apply {
            isHorizontalScrollBarEnabled = false
            addView(tabRow)
        }
        val content = FrameLayout(ctx)
        val tabs = node.tabs
        var selected = node.defaultTab.coerceIn(0, (tabs.size - 1).coerceAtLeast(0))
        val chips = ArrayList<TextView>()
        fun rebuildContent() {
            content.removeAllViews()
            val tab = tabs.getOrNull(selected) ?: return
            val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
            for (child in tab.children) {
                col.addView(renderNode(child), LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(4f) })
            }
            content.addView(col, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT
            ))
        }
        fun refreshChips() {
            chips.forEachIndexed { i, chip ->
                val active = i == selected
                chip.setTextColor(if (active) accent() else sub())
                chip.background = GradientDrawable().apply {
                    cornerRadius = dp(15f).toFloat()
                    setColor(if (active) Color.argb(34, Color.red(accent()), Color.green(accent()), Color.blue(accent())) else Color.TRANSPARENT)
                    if (active) setStroke(dp(1.2f), accent())
                }
            }
        }
        tabs.forEachIndexed { i, tab ->
            val chip = TextView(ctx).apply {
                text = tab.label
                textSize = 13f
                gravity = Gravity.CENTER
                setPadding(dp(13f), dp(8f), dp(13f), dp(8f))
                isClickable = true
                setOnClickListener {
                    if (selected != i) {
                        selected = i
                        refreshChips()
                        rebuildContent()
                    }
                }
            }
            chips.add(chip)
            tabRow.addView(chip, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(8f) })
        }
        box.addView(tabScroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(6f) })
        box.addView(content, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))
        refreshChips()
        rebuildContent()
        return box
    }

    private fun renderText(node: UiNode.Text): View {
        val tv = TextView(ctx).apply {
            text = node.text
            when (node.style) {
                "title" -> { textSize = 20f; setTextColor(ink()); typeface = Typeface.create("serif", Typeface.BOLD) }
                "subtitle" -> { textSize = 13f; setTextColor(sub()) }
                "hint" -> { textSize = 11.5f; setTextColor(sub()) }
                else -> { textSize = 13.5f; setTextColor(ink()) }
            }
            setPadding(0, dp(4f), 0, dp(4f))
        }
        return tv
    }

    private fun renderAction(node: UiNode.ActionRef): View {
        val state = if (node.actionId.isNotBlank()) actions.state(node.actionId) else null
        val label = state?.label?.takeIf { it.isNotBlank() } ?: node.label.ifBlank { node.actionId }
        val enabled = node.enabled && (state?.enabled ?: true)
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(6f), dp(10f), dp(6f), dp(10f))
            isClickable = enabled
            alpha = if (enabled) 1f else 0.4f
            setOnClickListener { if (enabled) actions.execute(node.actionId) }
            when (node.style) {
                "button", "primary" -> {
                    setPadding(dp(12f), dp(11f), dp(12f), dp(11f))
                    gravity = Gravity.CENTER
                    background = GradientDrawable().apply {
                        cornerRadius = dp(12f).toFloat()
                        setColor(if (node.style == "primary") accent() else Color.argb(24, 0, 0, 0))
                    }
                }
            }
        }
        if (node.controlId.isNotBlank()) {
            UiControlTags.tag(row, node.controlId)
            if (currentPageId.isNotBlank()) {
                UiControlRuntime.discoverControl(
                    ctx, currentPageId,
                    com.sideroca.shinian.core.ui.UiControlDescriptor(
                        controlId = node.controlId,
                        displayName = label,
                        page = currentPageId
                    )
                )
            }
        }
        val color = when (node.style) {
            "danger" -> danger()
            "primary" -> Color.WHITE
            else -> ink()
        }
        row.addView(TextView(ctx).apply {
            text = label
            textSize = if (node.style == "entry") 14f else 13.5f
            setTextColor(color)
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        })
        if (node.desc.isNotBlank()) {
            row.addView(TextView(ctx).apply {
                text = node.desc
                textSize = 11.5f
                setTextColor(sub())
                setPadding(0, dp(4f), 0, 0)
            })
        }
        return row
    }

    private fun renderControlRef(node: UiNode.ControlRef): View {
        val provided = controlProvider?.invoke(node.controlId)
        if (provided != null) return provided
        return TextView(ctx).apply {
            text = node.label.ifBlank { node.controlId }
            textSize = 13f
            setTextColor(sub())
            setPadding(dp(6f), dp(8f), dp(6f), dp(8f))
            if (node.controlId.isNotBlank()) UiControlTags.tag(this, node.controlId)
        }
    }

    private fun renderNativeSlot(node: UiNode.NativeSlot): View {
        val v = slotProvider?.invoke(node.slotId, node.kind)
        if (v != null) return v
        return TextView(ctx).apply {
            text = "［槽］${node.slotId}"
            textSize = 11.5f
            setTextColor(sub())
            setPadding(0, dp(6f), 0, dp(6f))
        }
    }

    private fun renderRepeat(node: UiNode.Repeat): View {
        val box = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val n = node.count.coerceAtLeast(1)
        repeat(n) {
            for (child in node.children) {
                box.addView(renderNode(child), LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(4f) })
            }
        }
        return box
    }
}

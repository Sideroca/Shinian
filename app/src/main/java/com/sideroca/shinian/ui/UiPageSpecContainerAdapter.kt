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
import android.media.MediaPlayer
import android.graphics.SurfaceTexture
import android.view.Surface
import android.view.TextureView
import com.sideroca.shinian.core.ui.UiNode
import com.sideroca.shinian.core.ui.UiThemeTokens

/**
 * PageSpec 容器/布局节点的 Android 适配渲染器：
 * Column/Row/Grid/Card/Section/Tabs/Stack/Free/Styled（含 weight/锚点/x/y/视频/lottie/sprite）。
 * 由 UiPageSpecRenderer 委托调用；子节点渲染仍回到宿主 renderNode，保证 slotProvider/controlTag/
 * RevealTag/主题/action 等行为与拆分前完全一致。布局参数与锚点计算走纯 JVM UiPageLayoutMath。
 */
internal class UiPageSpecContainerAdapter(
    private val ctx: Context,
    private val theme: UiThemeTokens,
    private val renderNode: (UiNode) -> View,
    private val ink: () -> Int,
    private val sub: () -> Int,
    private val accent: () -> Int,
    private val controlTag: ((View, String) -> Unit)? = null,
    private val controlDiscovered: ((String, String) -> Unit)? = null,
    private val currentPageId: () -> String = { "" }
) {
    private val density: Float = ctx.resources.displayMetrics.density
    private fun dp(v: Float): Int = UiPageLayoutMath.dp(v, density)

    private fun withAlpha(color: Int, alpha: Int): Int =
        (color and 0x00FFFFFF) or (alpha.coerceIn(0, 255) shl 24)

    private fun tagContainer(view: View, controlId: String, hidden: Boolean, label: String) {
        if (hidden) view.visibility = View.GONE
        if (controlId.isBlank()) return
        controlTag?.invoke(view, controlId)
        if (currentPageId().isNotBlank()) controlDiscovered?.invoke(controlId, label.ifBlank { controlId })
    }

    private fun linearParams(s: UiPageLayoutMath.ChildLayout): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(s.width, s.height, s.weight).apply {
            marginStart = s.marginStart
            topMargin = s.marginTop
        }

    fun renderStackish(
        children: List<UiNode>,
        controlId: String = "",
        hidden: Boolean = false,
        label: String = ""
    ): View {
        val box = FrameLayout(ctx)
        val anchored = ArrayList<Pair<View, Pair<Float?, Float?>>>()
        for (child in children) {
            val v = renderNode(child)
            val s = UiPageLayoutMath.stackChild(child, density)
            val lp = FrameLayout.LayoutParams(s.width, s.height).apply {
                leftMargin = s.leftMargin
                topMargin = s.topMargin
            }
            if (s.anchorX != null || s.anchorY != null) {
                anchored.add(v to (s.anchorX to s.anchorY))
            }
            box.addView(v, lp)
        }
        if (anchored.isNotEmpty()) {
            box.addOnLayoutChangeListener { parent, _, _, _, _, _, _, _, _ ->
                for ((child, anchors) in anchored) {
                    val lp = child.layoutParams as? FrameLayout.LayoutParams ?: continue
                    val nl = UiPageLayoutMath.anchorOffset(
                        parent.width, child.width, anchors.first, lp.leftMargin
                    )
                    val nt = UiPageLayoutMath.anchorOffset(
                        parent.height, child.height, anchors.second, lp.topMargin
                    )
                    if (lp.leftMargin != nl || lp.topMargin != nt) {
                        lp.leftMargin = nl
                        lp.topMargin = nt
                        child.layoutParams = lp
                    }
                }
            }
        }
        tagContainer(box, controlId, hidden, label)
        return box
    }

    fun renderStyled(node: UiNode.Styled): View {
        if (node.videoPath.isNotBlank()) {
            val root = FrameLayout(ctx)
            val texture = TextureView(ctx)
            root.addView(texture, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
            ))
            val content = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
            for (child in node.children) {
                content.addView(renderNode(child), LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                ))
            }
            root.addView(content, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT
            ))
            UiPageSpecMediaBinder.applyShapeStyle(content, node.shapeStyle)
            UiPageSpecMediaBinder.applySpriteSheetBackground(ctx, content, node.spriteSheet)
            node.lottie?.let { UiLottieSkin.apply(content, it) }
            UiPageSpecMediaBinder.attachVideo(ctx, texture, node.videoPath, node.videoLoop, node.videoMuted)
            tagStyled(node, root)
            return root
        }
        val box = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        for (child in node.children) {
            box.addView(renderNode(child), LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ))
        }
        UiPageSpecMediaBinder.applyShapeStyle(box, node.shapeStyle)
        UiPageSpecMediaBinder.applySpriteSheetBackground(ctx, box, node.spriteSheet)
        node.lottie?.let { UiLottieSkin.apply(box, it) }
        tagStyled(node, box)
        return box
    }

    private fun tagStyled(node: UiNode.Styled, view: View) {
        if (node.controlId.isBlank()) return
        controlTag?.invoke(view, node.controlId)
        if (currentPageId().isNotBlank()) {
            controlDiscovered?.invoke(node.controlId, node.id.ifBlank { node.controlId })
        }
    }

    fun renderColumn(node: UiNode.Column): View {
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(node.paddingDp), dp(node.paddingDp), dp(node.paddingDp), dp(node.paddingDp))
        }
        node.children.forEachIndexed { i, child ->
            val v = renderNode(child)
            val s = UiPageLayoutMath.columnChild(child, i, dp(node.spacingDp), density)
            box.addView(v, linearParams(s))
        }
        tagContainer(box, node.controlId, node.hidden, node.id)
        return box
    }

    fun renderRow(node: UiNode.Row): View {
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        node.children.forEachIndexed { i, child ->
            val v = renderNode(child)
            val s = UiPageLayoutMath.rowChild(child, i, dp(node.spacingDp), density)
            row.addView(v, linearParams(s))
        }
        tagContainer(row, node.controlId, node.hidden, node.id)
        return row
    }

    fun renderGrid(node: UiNode.Grid): View {
        val box = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val cols = UiPageLayoutMath.gridColumns(node.columns)
        var row: LinearLayout? = null
        node.children.forEachIndexed { i, child ->
            if (i % cols == 0) {
                row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
                box.addView(row, LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { if (i > 0) topMargin = dp(node.spacingDp) })
            }
            val v = renderNode(child)
            val s = UiPageLayoutMath.gridChild(child, i, cols, dp(node.spacingDp), density)
            row?.addView(v, linearParams(s))
        }
        tagContainer(box, node.controlId, node.hidden, node.id)
        return box
    }

    fun renderCard(node: UiNode.Card): View {
        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(node.paddingDp), dp(node.paddingDp), dp(node.paddingDp), dp(node.paddingDp))
            background = GradientDrawable().apply {
                cornerRadius = dp(theme.cardRadius).toFloat()
                setColor(theme.card)
                setStroke(dp(1f), theme.cardStroke)
            }
            elevation = dp(theme.elev).toFloat()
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
        tagContainer(card, node.controlId, node.hidden, node.title.ifBlank { node.id })
        return card
    }

    fun renderSection(node: UiNode.Section): View {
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
        content.tag = RevealTag("section", header)
        box.addView(content)
        tagContainer(box, node.controlId, node.hidden, node.title.ifBlank { node.id })
        return box
    }

    fun renderTabs(node: UiNode.Tabs): View {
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
        val tabContents = ArrayList<LinearLayout>()
        fun refreshTabs() {
            chips.forEachIndexed { i, chip ->
                val active = i == selected
                // 选中标签=强调条：底 barBg + 字 barText（11 语义槽之一）；未选中用次文字色
                chip.setTextColor(if (active) theme.barText else sub())
                chip.background = GradientDrawable().apply {
                    cornerRadius = dp(15f).toFloat()
                    setColor(if (active) theme.barBg else Color.TRANSPARENT)
                    if (active) setStroke(dp(1.2f), theme.barBg)
                }
            }
            tabContents.forEachIndexed { i, v -> v.visibility = if (i == selected) View.VISIBLE else View.GONE }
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
                        refreshTabs()
                    }
                }
            }
            chips.add(chip)
            tabRow.addView(chip, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(8f) })
            val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
            for (child in tab.children) {
                col.addView(renderNode(child), LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(4f) })
            }
            // 所有 tab 都保留在视图树中（隐藏），搜索 reveal 可以切到对应 tab；不再只渲染当前 tab
            col.tag = RevealTag("tab", chip)
            tabContents.add(col)
            content.addView(col, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT
            ))
        }
        box.addView(tabScroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(6f) })
        box.addView(content, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))
        refreshTabs()
        tagContainer(box, node.controlId, node.hidden, node.id)
        return box
    }
}

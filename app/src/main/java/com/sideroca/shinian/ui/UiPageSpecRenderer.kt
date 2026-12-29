package com.sideroca.shinian.ui

import android.content.Context
import android.graphics.Color
import android.graphics.SurfaceTexture
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.MediaPlayer
import android.text.TextUtils
import android.view.Surface
import android.view.TextureView
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import com.sideroca.shinian.core.ui.UiActionRegistry
import com.sideroca.shinian.core.ui.UiNode
import com.sideroca.shinian.core.ui.UiPageSpec
import com.sideroca.shinian.core.ui.UiRenderBackend
import com.sideroca.shinian.core.ui.UiRenderEnvironment
import com.sideroca.shinian.core.ui.UiShapeStyle
import com.sideroca.shinian.core.ui.UiSpriteSheetSpec
import com.sideroca.shinian.core.ui.UiTextStyle
import com.sideroca.shinian.core.ui.UiThemeTokens
import org.json.JSONObject

/**
 * PageSpec 的 Android 2D 渲染后端。它是“一个后端”，不是 UI 数据的归属；
 * 未来 3D/桌面可读同一份 PageSpec/ControlRef/ActionRef，不重写页面数据。
 */
class UiPageSpecRenderer(
    private val ctx: Context,
    private val actions: UiActionRegistry,
    private val slotProvider: ((String, String) -> View?)? = null,
    private val controlProvider: ((String) -> View?)? = null,
    private val repeatCountProvider: ((String) -> Int?)? = null,
    private val theme: UiThemeTokens = UiThemeTokens(),
    /** 宿主注入：给生成的 View 打 controlId tag；引擎自身不知道拾念的 UiControlTags。 */
    private val controlTag: ((View, String) -> Unit)? = null,
    /** 宿主注入：把新发现的控件登记到目录；引擎自身不知道 UiControlRuntime。 */
    private val controlDiscovered: ((String, String) -> Unit)? = null
) {
    private fun dp(v: Float): Int = (v * ctx.resources.displayMetrics.density).toInt()
    private fun ink() = theme.ink
    private fun sub() = theme.sub
    private fun accent() = theme.accent
    private fun line() = theme.line
    private fun danger() = theme.danger

    private var currentPageId: String = ""

    fun render(page: UiPageSpec): View {
        currentPageId = page.pageId
        val root = renderNode(page.root)
        root.tag = "ui_page_spec:${page.pageId}@${page.version}"
        page.enterMotion?.let { motion ->
            if (motion.type != "none" && motion.durationMs > 0) {
                root.post { UiMotionPlayer.playEnter(root, motion) }
            }
        }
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
            is UiNode.Slider -> renderSlider(node)
            is UiNode.Switch -> renderSwitch(node)
            is UiNode.SearchField -> renderSearchField(node)
            is UiNode.InputField -> renderInputField(node)
            is UiNode.ChoiceList -> renderChoiceList(node)
            is UiNode.Condition -> renderCondition(node)
            is UiNode.Stack -> renderStackish(node.children)
            is UiNode.Free -> renderStackish(node.children)
            is UiNode.Styled -> renderStyled(node)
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
            is UiNode.Unknown -> TextView(ctx).apply {
                text = "［未知页面节点：${node.type.ifBlank { "?" }}］"
                textSize = 12f
                setTextColor(danger())
                setPadding(dp(8f), dp(8f), dp(8f), dp(8f))
            }
        }
    }

    private fun renderSlider(node: UiNode.Slider): View {
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(6f), dp(8f), dp(6f), dp(8f))
        }
        val state = if (node.actionId.isNotBlank()) actions.state(node.actionId) else null
        val title = state?.label?.takeIf { it.isNotBlank() } ?: node.label
        val label = TextView(ctx).apply {
            text = "$title：${node.value}${node.unit}"
            textSize = 13.5f
            setTextColor(ink())
        }
        box.addView(label)
        if (node.desc.isNotBlank()) box.addView(TextView(ctx).apply {
            text = node.desc
            textSize = 11f
            setTextColor(sub())
        })
        val range = (node.max - node.min).coerceAtLeast(1)
        val seek = SeekBar(ctx).apply {
            max = range
            progress = (node.value - node.min).coerceIn(0, range)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                    val v = node.min + progress
                    label.text = "$title：$v${node.unit}"
                    if (fromUser) actions.execute(node.actionId, JSONObject().put("value", v))
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        box.addView(seek, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))
        if (node.controlId.isNotBlank()) {
            controlTag?.invoke(box, node.controlId)
            if (currentPageId.isNotBlank()) controlDiscovered?.invoke(node.controlId, title)
        }
        return box
    }

    private fun renderSwitch(node: UiNode.Switch): View {
        val sw = Switch(ctx).apply {
            text = node.label + if (node.desc.isNotBlank()) " · ${node.desc}" else ""
            textSize = 13.5f
            setTextColor(ink())
            isChecked = node.checked
            setOnCheckedChangeListener { _, checked ->
                actions.execute(node.actionId, JSONObject().put("checked", checked))
            }
        }
        if (node.controlId.isNotBlank()) {
            controlTag?.invoke(sw, node.controlId)
            if (currentPageId.isNotBlank()) controlDiscovered?.invoke(node.controlId, node.label)
        }
        return sw
    }

    private fun renderSearchField(node: UiNode.SearchField): View {
        val input = EditText(ctx).apply {
            hint = node.hint
            textSize = 13.5f
            isSingleLine = true
            setTextColor(ink())
            setHintTextColor(sub())
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                    actions.execute(node.actionId, JSONObject().put("query", text?.toString().orEmpty()))
                    true
                } else false
            }
        }
        if (node.controlId.isNotBlank()) controlTag?.invoke(input, node.controlId)
        return input
    }

    private fun renderInputField(node: UiNode.InputField): View {
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(6f), dp(8f), dp(6f), dp(8f))
        }
        if (node.label.isNotBlank()) box.addView(TextView(ctx).apply {
            text = node.label
            textSize = 12.5f
            setTextColor(sub())
        })
        val input = EditText(ctx).apply {
            setText(node.value)
            hint = node.hint
            textSize = 13.5f
            isSingleLine = node.singleLine
            setTextColor(ink())
            setHintTextColor(sub())
        }
        box.addView(input, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))
        if (node.controlId.isNotBlank()) {
            controlTag?.invoke(input, node.controlId)
            if (currentPageId.isNotBlank()) controlDiscovered?.invoke(node.controlId, node.label)
        }
        return box
    }

    private fun renderChoiceList(node: UiNode.ChoiceList): View {
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(6f), dp(8f), dp(6f), dp(8f))
        }
        if (node.label.isNotBlank()) box.addView(TextView(ctx).apply {
            text = node.label
            textSize = 13f
            setTextColor(sub())
            setPadding(0, 0, 0, dp(4f))
        })
        node.items.forEachIndexed { i, item ->
            val row = TextView(ctx).apply {
                text = item
                textSize = 14f
                setTextColor(if (i == node.selectedIndex) accent() else ink())
                setPadding(dp(10f), dp(10f), dp(10f), dp(10f))
                isClickable = true
                setOnClickListener {
                    UiClickSound.play(ctx)
                    actions.execute(node.actionId, JSONObject().put("index", i).put("item", item))
                }
            }
            box.addView(row, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ))
        }
        if (node.controlId.isNotBlank()) {
            controlTag?.invoke(box, node.controlId)
            if (currentPageId.isNotBlank()) controlDiscovered?.invoke(node.controlId, node.label)
        }
        return box
    }

    private fun renderCondition(node: UiNode.Condition): View {
        val state = if (node.actionId.isNotBlank()) actions.state(node.actionId) else null
        val show = (state?.selected ?: false) == node.whenSelected
        val box = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        if (show) for (child in node.children) {
            box.addView(renderNode(child), LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(2f) })
        }
        return box
    }

    private fun renderStackish(children: List<UiNode>): View {
        val box = FrameLayout(ctx)
        val anchored = ArrayList<Pair<View, Pair<Float?, Float?>>>()
        for (child in children) {
            val v = renderNode(child)
            val lp = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT
            )
            if (child is UiNode.Styled) {
                if (child.widthDp != null) lp.width = dp(child.widthDp)
                else if (child.anchorX != null) lp.width = FrameLayout.LayoutParams.WRAP_CONTENT
                if (child.heightDp != null) lp.height = dp(child.heightDp)
                child.xDp?.let { lp.leftMargin = dp(it) }
                child.yDp?.let { lp.topMargin = dp(it) }
                if (child.anchorX != null || child.anchorY != null) {
                    anchored.add(v to (child.anchorX to child.anchorY))
                }
            }
            box.addView(v, lp)
        }
        if (anchored.isNotEmpty()) {
            box.addOnLayoutChangeListener { parent, _, _, _, _, _, _, _, _ ->
                for ((child, anchors) in anchored) {
                    val lp = child.layoutParams as? FrameLayout.LayoutParams ?: continue
                    val ax = anchors.first
                    val ay = anchors.second
                    val nl = if (ax != null) ((parent.width - child.width).coerceAtLeast(0) * ax.coerceIn(0f, 1f)).toInt() else lp.leftMargin
                    val nt = if (ay != null) ((parent.height - child.height).coerceAtLeast(0) * ay.coerceIn(0f, 1f)).toInt() else lp.topMargin
                    if (lp.leftMargin != nl || lp.topMargin != nt) {
                        lp.leftMargin = nl
                        lp.topMargin = nt
                        child.layoutParams = lp
                    }
                }
            }
        }
        return box
    }

    private fun renderStyled(node: UiNode.Styled): View {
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
            applyShapeStyle(content, node.shapeStyle)
            applySpriteSheetBackground(content, node.spriteSheet)
            node.lottie?.let { UiLottieSkin.apply(content, it) }
            attachVideo(texture, node.videoPath, node.videoLoop, node.videoMuted)
            return root
        }
        val box = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        for (child in node.children) {
            box.addView(renderNode(child), LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ))
        }
        applyShapeStyle(box, node.shapeStyle)
        applySpriteSheetBackground(box, node.spriteSheet)
        node.lottie?.let { UiLottieSkin.apply(box, it) }
        return box
    }

    private fun applySpriteSheetBackground(view: View, spec: UiSpriteSheetSpec?) {
        if (spec == null || spec.image.isBlank()) return
        try {
            val f = java.io.File(spec.image).let { if (it.isAbsolute) it else java.io.File(ctx.filesDir, spec.image) }
            if (!f.exists() || f.length() <= 0L) return
            val bmp = android.graphics.BitmapFactory.decodeFile(f.absolutePath) ?: return
            view.background = UiSpriteSheetDrawable(bmp, spec)
        } catch (_: Throwable) {}
    }

    private fun attachVideo(texture: TextureView, rawPath: String, loop: Boolean, muted: Boolean) {
        val file = java.io.File(rawPath).let { if (it.isAbsolute) it else java.io.File(ctx.filesDir, rawPath) }
        if (!file.exists() || file.length() <= 0L) return
        var player: MediaPlayer? = null
        var surface: Surface? = null
        fun release() {
            try { player?.stop() } catch (_: Throwable) {}
            try { player?.release() } catch (_: Throwable) {}
            player = null
            try { surface?.release() } catch (_: Throwable) {}
            surface = null
        }
        fun start(st: SurfaceTexture) {
            release()
            try {
                val s = Surface(st)
                surface = s
                val mp = MediaPlayer()
                player = mp
                mp.setDataSource(file.absolutePath)
                mp.isLooping = loop
                if (muted) mp.setVolume(0f, 0f)
                mp.setSurface(s)
                mp.setOnPreparedListener { p -> try { p.start() } catch (_: Throwable) {} }
                mp.setOnErrorListener { _, _, _ -> true }
                mp.prepareAsync()
            } catch (_: Throwable) {
                release()
            }
        }
        texture.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) { start(st) }
            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {}
            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean { release(); return true }
            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
        }
        texture.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {}
            override fun onViewDetachedFromWindow(v: View) { release() }
        })
    }

    private fun applyShapeStyle(view: View, style: UiShapeStyle?) {
        UiShapeStyleApplier.apply(view, style)
    }

    private fun gradientOrientation(deg: Float): GradientDrawable.Orientation {
        val a = ((deg % 360f) + 360f) % 360f
        return when {
            a < 22.5f || a >= 337.5f -> GradientDrawable.Orientation.TOP_BOTTOM
            a < 67.5f -> GradientDrawable.Orientation.TL_BR
            a < 112.5f -> GradientDrawable.Orientation.LEFT_RIGHT
            a < 157.5f -> GradientDrawable.Orientation.BL_TR
            a < 202.5f -> GradientDrawable.Orientation.BOTTOM_TOP
            a < 247.5f -> GradientDrawable.Orientation.BR_TL
            a < 292.5f -> GradientDrawable.Orientation.RIGHT_LEFT
            else -> GradientDrawable.Orientation.TR_BL
        }
    }

    private fun renderColumn(node: UiNode.Column): View {
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(node.paddingDp), dp(node.paddingDp), dp(node.paddingDp), dp(node.paddingDp))
        }
        node.children.forEachIndexed { i, child ->
            val v = renderNode(child)
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { if (i > 0) topMargin = dp(node.spacingDp) }
            if (child is UiNode.Styled) {
                child.widthDp?.let { lp.width = dp(it) }
                child.heightDp?.let { lp.height = dp(it) }
                child.weight?.let { lp.height = 0; lp.weight = it.coerceAtLeast(0f) }
            }
            box.addView(v, lp)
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
            if (child is UiNode.Styled) {
                child.widthDp?.let { lp.width = dp(it); if (child.weight == null) lp.weight = 0f }
                child.heightDp?.let { lp.height = dp(it) }
                child.weight?.let { lp.width = 0; lp.weight = it.coerceAtLeast(0f) }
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
            val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (i % cols != 0) marginStart = dp(node.spacingDp)
            }
            if (child is UiNode.Styled) {
                child.widthDp?.let { lp.width = dp(it); if (child.weight == null) lp.weight = 0f }
                child.heightDp?.let { lp.height = dp(it) }
                child.weight?.let { lp.width = 0; lp.weight = it.coerceAtLeast(0f) }
            }
            row?.addView(v, lp)
        }
        return box
    }

    private fun renderCard(node: UiNode.Card): View {
        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(node.paddingDp), dp(node.paddingDp), dp(node.paddingDp), dp(node.paddingDp))
            background = GradientDrawable().apply {
                cornerRadius = dp(theme.cardRadius).toFloat()
                setColor(Color.argb(18, 0, 0, 0))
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
        content.tag = RevealTag("section", header)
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
        val tabContents = ArrayList<LinearLayout>()
        fun refreshTabs() {
            chips.forEachIndexed { i, chip ->
                val active = i == selected
                chip.setTextColor(if (active) accent() else sub())
                chip.background = GradientDrawable().apply {
                    cornerRadius = dp(15f).toFloat()
                    setColor(if (active) Color.argb(34, Color.red(accent()), Color.green(accent()), Color.blue(accent())) else Color.TRANSPARENT)
                    if (active) setStroke(dp(1.2f), accent())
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
        applyTextStyle(tv, node.textStyle)
        return tv
    }

    private fun applyTextStyle(tv: TextView, style: UiTextStyle?) {
        if (style == null) return
        try {
            val weight = (style.fontWeight ?: 400).coerceIn(100, 900)
            val italic = style.italic == true
            val wantStyle = when {
                italic && weight >= 600 -> Typeface.BOLD_ITALIC
                italic -> Typeface.ITALIC
                weight >= 600 -> Typeface.BOLD
                else -> Typeface.NORMAL
            }
            if (style.fontFamily.isNotBlank()) {
                tv.typeface = Typeface.create(style.fontFamily, wantStyle)
            } else if (style.italic != null || style.fontWeight != null) {
                tv.typeface = Typeface.create(tv.typeface ?: Typeface.DEFAULT, wantStyle)
            }
            style.fontSizeSp?.let { if (it > 0f) tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, it) }
            style.textColor?.let { tv.setTextColor(it) }
            style.letterSpacing?.let { tv.letterSpacing = it }
            if (style.lineSpacingMult != null || style.lineSpacingAddDp != null) {
                tv.setLineSpacing(
                    (style.lineSpacingAddDp ?: 0f) * ctx.resources.displayMetrics.density,
                    (style.lineSpacingMult ?: 1f).coerceAtLeast(0.1f)
                )
            }
            style.gravity?.let { g ->
                tv.gravity = when (g.lowercase()) {
                    "center" -> Gravity.CENTER
                    "right" -> Gravity.END
                    else -> Gravity.START
                }
            }
            style.maxLines?.let { tv.maxLines = it.coerceAtLeast(1) }
            style.ellipsize?.let { e ->
                tv.ellipsize = when (e.lowercase()) {
                    "start" -> TextUtils.TruncateAt.START
                    "middle" -> TextUtils.TruncateAt.MIDDLE
                    "marquee" -> TextUtils.TruncateAt.MARQUEE
                    "end" -> TextUtils.TruncateAt.END
                    else -> null
                }
            }
            style.skewXDeg?.let { deg ->
                // Android Paint.textSkewX 负值向右倾斜（斜体方向）
                tv.paint.textSkewX = -kotlin.math.tan(Math.toRadians(deg.toDouble())).toFloat()
            }
        } catch (_: Throwable) {
        }
    }

    private fun renderAction(node: UiNode.ActionRef): View {
        val state = if (node.actionId.isNotBlank()) actions.state(node.actionId) else null
        val label = state?.label?.takeIf { it.isNotBlank() } ?: node.label.ifBlank { node.actionId }
        val enabled = node.enabled && (state?.enabled ?: true)
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(6f), dp(10f), dp(6f), dp(10f))
            isClickable = enabled
            isSelected = state?.selected == true
            alpha = if (enabled) 1f else 0.4f
            setOnClickListener {
                if (enabled) {
                    UiClickSound.play(ctx)
                    actions.execute(node.actionId)
                    isSelected = actions.state(node.actionId)?.selected == true
                }
            }
            when (node.style) {
                "button", "primary", "danger" -> {
                    setPadding(dp(12f), dp(11f), dp(12f), dp(11f))
                    gravity = Gravity.CENTER
                    background = GradientDrawable().apply {
                        cornerRadius = dp(theme.btnRadius).toFloat()
                        if (node.style == "primary" && !theme.solidBtn) {
                            setColor(Color.TRANSPARENT)
                            setStroke(dp(1.5f), accent())
                        } else {
                            setColor(if (node.style == "primary") accent() else Color.argb(24, 0, 0, 0))
                        }
                    }
                }
                "card" -> {
                    setPadding(dp(14f), dp(12f), dp(14f), dp(12f))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(theme.cardRadius).toFloat()
                        setColor(Color.argb(20, 0, 0, 0))
                    }
                }
            }
        }
        if (node.controlId.isNotBlank()) {
            controlTag?.invoke(row, node.controlId)
            if (currentPageId.isNotBlank()) controlDiscovered?.invoke(node.controlId, label)
        }
        val color = when {
            node.style == "danger" -> danger()
            node.style == "primary" -> if (theme.solidBtn) Color.WHITE else accent()
            else -> ink()
        }
        val labelView = TextView(ctx).apply {
            text = label
            textSize = when (node.style) { "card" -> 16f; "entry" -> 14f; else -> 13.5f }
            setTextColor(if (node.style == "card") accent() else color)
            typeface = Typeface.create(
                if (node.style == "card") "sans-serif-medium" else "sans-serif",
                Typeface.NORMAL
            )
        }
        applyTextStyle(labelView, node.textStyle)
        row.addView(labelView)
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
            if (node.controlId.isNotBlank()) controlTag?.invoke(this, node.controlId)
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
        val n = (repeatCountProvider?.invoke(node.templateId) ?: node.count).coerceAtLeast(1)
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

private data class RevealTag(val kind: String, val header: TextView?)

/** 供设置搜索使用：在 PageSpec 渲染的页面里找到目标文字，并自动展开折叠 Section / 切到对应 Tab。 */
object UiPageReveal {
    fun revealText(root: View, keyword: String): TextView? {
        val target = findText(root, keyword) ?: return null
        var cur: View? = target
        while (cur != null && cur !== root) {
            val tag = cur.tag as? RevealTag
            if (cur.visibility != View.VISIBLE && tag != null) {
                if (tag.kind == "section") {
                    cur.visibility = View.VISIBLE
                    tag.header?.let { h ->
                        val title = h.text?.toString().orEmpty().removePrefix("▸ ").removePrefix("▾ ")
                        h.text = "▾ $title"
                    }
                } else if (tag.kind == "tab") {
                    (cur.parent as? ViewGroup)?.let { parent ->
                        for (i in 0 until parent.childCount) {
                            val sibling = parent.getChildAt(i)
                            val st = sibling.tag as? RevealTag
                            if (sibling !== cur && st?.kind == "tab") sibling.visibility = View.GONE
                        }
                    }
                    cur.visibility = View.VISIBLE
                }
            }
            val p = cur.parent
            cur = if (p is View) p else null
        }
        return target
    }

    private fun findText(root: View, keyword: String): TextView? {
        val q = keyword.trim().lowercase()
        if (q.isEmpty()) return null
        if (root is TextView && root.text?.toString()?.lowercase()?.contains(q) == true) return root
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                findText(root.getChildAt(i), q)?.let { return it }
            }
        }
        return null
    }
}

/** Android 2D 后端适配器：把 PageSpec 渲染成 Android View，核心层只依赖 UiRenderBackend 接口。 */
class UiAndroidPageBackend(
    private val ctx: Context,
    private val theme: UiThemeTokens = UiThemeTokens(),
    private val controlTag: ((View, String) -> Unit)? = null,
    private val controlDiscovered: ((String, String) -> Unit)? = null
) : UiRenderBackend<View> {
    override fun render(page: UiPageSpec, env: UiRenderEnvironment): View {
        return UiPageSpecRenderer(
            ctx,
            env.actions,
            slotProvider = { id, kind -> env.slotProvider?.invoke(id, kind) as? View },
            controlProvider = { id -> env.controlProvider?.invoke(id) as? View },
            repeatCountProvider = env.repeatCountProvider,
            theme = theme,
            controlTag = controlTag,
            controlDiscovered = controlDiscovered
        ).render(page)
    }
}

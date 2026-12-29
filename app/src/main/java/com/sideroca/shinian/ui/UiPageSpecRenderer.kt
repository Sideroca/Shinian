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

    private val containers: UiPageSpecContainerAdapter by lazy {
        UiPageSpecContainerAdapter(
            ctx = ctx,
            theme = theme,
            renderNode = { renderNode(it) },
            ink = { ink() },
            sub = { sub() },
            accent = { accent() }
        )
    }

    fun render(page: UiPageSpec): View {
        currentPageId = page.pageId
        val root = renderNode(page.root)
        root.tag = "ui_page_spec:${page.pageId}@${page.version}"
        page.enterMotion?.let { motion ->
            if (motion.type != "none" && motion.durationMs > 0) {
                root.post { UiMotionPlayer.playEnter(root, motion) }
            }
        }
        page.transition?.let { transition ->
            if (UiPageSpecTransition.isSupported(transition)) {
                UiPageSpecTransition.schedule(root, transition)
            }
        }
        return root
    }

    private fun renderNode(node: UiNode): View {
        return when (node) {
            is UiNode.Column -> containers.renderColumn(node)
            is UiNode.Row -> containers.renderRow(node)
            is UiNode.Grid -> containers.renderGrid(node)
            is UiNode.Card -> containers.renderCard(node)
            is UiNode.Section -> containers.renderSection(node)
            is UiNode.Tabs -> containers.renderTabs(node)
            is UiNode.Text -> renderText(node)
            is UiNode.Slider -> renderSlider(node)
            is UiNode.Switch -> renderSwitch(node)
            is UiNode.SearchField -> renderSearchField(node)
            is UiNode.InputField -> renderInputField(node)
            is UiNode.ChoiceList -> renderChoiceList(node)
            is UiNode.Condition -> renderCondition(node)
            is UiNode.Stack -> containers.renderStackish(node.children)
            is UiNode.Free -> containers.renderStackish(node.children)
            is UiNode.Styled -> containers.renderStyled(node)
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
        UiPageSpecTextStyleApplier.apply(ctx, tv, node.textStyle)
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
        UiPageSpecTextStyleApplier.apply(ctx, labelView, node.textStyle)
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

package com.sideroca.shinian.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import com.sideroca.shinian.core.ui.UiActionRegistry
import com.sideroca.shinian.core.ui.UiNode
import com.sideroca.shinian.core.ui.UiThemeTokens
import org.json.JSONObject

/**
 * PageSpec 非容器节点（Slider/Switch/SearchField/InputField/ChoiceList/Condition/Text/
 * ActionRef/ControlRef/NativeSlot/Repeat/Spacer/Divider/Unknown）的 Android 适配渲染器。
 * 由 UiPageSpecRenderer 委托调用；子节点仍回调 host.renderNode，slotProvider/controlProvider/
 * repeatCountProvider/controlTag/controlDiscovered/actions/主题/点击音效行为与拆分前一致。
 */
internal class UiPageSpecNodeAdapter(
    private val ctx: Context,
    private val actions: UiActionRegistry,
    private val theme: UiThemeTokens,
    private val slotProvider: ((String, String) -> View?)?,
    private val controlProvider: ((String) -> View?)?,
    private val repeatCountProvider: ((String) -> Int?)?,
    private val controlTag: ((View, String) -> Unit)?,
    private val controlDiscovered: ((String, String) -> Unit)?,
    private val currentPageId: () -> String,
    private val renderNode: (UiNode) -> View,
    private val ink: () -> Int,
    private val sub: () -> Int,
    private val accent: () -> Int,
    private val danger: () -> Int,
    private val line: () -> Int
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

    fun renderSlider(node: UiNode.Slider): View {
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(6f), dp(8f), dp(6f), dp(8f))
        }
        val state = if (node.actionId.isNotBlank()) actions.state(node.actionId) else null
        val title = state?.label?.takeIf { it.isNotBlank() } ?: node.label
        val initialValue = state?.value ?: node.value
        val label = TextView(ctx).apply {
            text = UiPageNodeMath.sliderLabel(title, initialValue, node.unit, node.valueScale, node.valueDecimals)
            textSize = 13.5f
            setTextColor(ink())
        }
        box.addView(label)
        if (node.desc.isNotBlank()) box.addView(TextView(ctx).apply {
            text = node.desc
            textSize = 11f
            setTextColor(sub())
        })
        val range = UiPageNodeMath.sliderRange(node.min, node.max)
        val seek = SeekBar(ctx).apply {
            max = range
            progress = UiPageNodeMath.sliderProgress(initialValue, node.min, node.max)
            setPadding(dp(4f), dp(4f), dp(4f), dp(4f))
            // 强调条：填充进度用 barBg；底轨用 cardStroke
            progressTintList = ColorStateList.valueOf(theme.barBg)
            progressBackgroundTintList = ColorStateList.valueOf(theme.cardStroke)
        }
        UiSeekRatchet.attach(
            sb = seek,
            step = UiSeekRatchet.defaultStep(range),
            inkColor = theme.barBg,
            onChanged = {
                val v = UiPageNodeMath.sliderValueAt(seek.progress, node.min, node.max)
                label.text = UiPageNodeMath.sliderLabel(title, v, node.unit, node.valueScale, node.valueDecimals)
            },
            onUserChanged = {
                val v = UiPageNodeMath.sliderValueAt(seek.progress, node.min, node.max)
                actions.execute(node.actionId, JSONObject().put("value", v))
            }
        )
        box.addView(seek, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))
        if (node.controlId.isNotBlank()) {
            controlTag?.invoke(box, node.controlId)
            if (currentPageId().isNotBlank()) controlDiscovered?.invoke(node.controlId, title)
        }
        return box
    }

    fun renderSwitch(node: UiNode.Switch): View {
        val state = if (node.actionId.isNotBlank()) actions.state(node.actionId) else null
        val title = state?.label?.takeIf { it.isNotBlank() } ?: node.label
        val checked = state?.checked ?: node.checked
        val sw = Switch(ctx).apply {
            text = title + if (node.desc.isNotBlank()) " · ${node.desc}" else ""
            textSize = 13.5f
            setTextColor(ink())
            isChecked = checked
            setOnCheckedChangeListener { _, now ->
                actions.execute(node.actionId, JSONObject().put("checked", now))
            }
        }
        if (node.controlId.isNotBlank()) {
            controlTag?.invoke(sw, node.controlId)
            if (currentPageId().isNotBlank()) controlDiscovered?.invoke(node.controlId, title)
        }
        return sw
    }

    fun renderSearchField(node: UiNode.SearchField): View {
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
        if (node.controlId.isNotBlank()) {
            controlTag?.invoke(input, node.controlId)
            if (currentPageId().isNotBlank()) controlDiscovered?.invoke(node.controlId, node.hint.ifBlank { node.controlId })
        }
        return input
    }

    fun renderInputField(node: UiNode.InputField): View {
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
            if (currentPageId().isNotBlank()) controlDiscovered?.invoke(node.controlId, node.label)
        }
        return box
    }

    fun renderChoiceList(node: UiNode.ChoiceList): View {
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
                    actions.execute(node.actionId, JSONObject().put("index", i).put("item", item))
                }
            }
            box.addView(row, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ))
        }
        if (node.controlId.isNotBlank()) {
            controlTag?.invoke(box, node.controlId)
            if (currentPageId().isNotBlank()) controlDiscovered?.invoke(node.controlId, node.label)
        }
        return box
    }

    fun renderCondition(node: UiNode.Condition): View {
        val state = if (node.actionId.isNotBlank()) actions.state(node.actionId) else null
        val show = UiPageNodeMath.conditionVisible(state?.selected, node.whenSelected)
        val box = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        if (show) for (child in node.children) {
            box.addView(renderNode(child), LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(2f) })
        }
        tagContainer(box, node.controlId, node.hidden, node.actionId.ifBlank { node.id })
        return box
    }

    fun renderText(node: UiNode.Text): View {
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
        if (node.controlId.isNotBlank()) {
            controlTag?.invoke(tv, node.controlId)
            if (currentPageId().isNotBlank()) controlDiscovered?.invoke(node.controlId, node.text.take(28))
        }
        return tv
    }

    fun renderAction(node: UiNode.ActionRef): View {
        val state = if (node.actionId.isNotBlank()) actions.state(node.actionId) else null
        val label = UiPageNodeMath.actionLabel(node.label, node.actionId, state?.label)
        val enabled = UiPageNodeMath.actionEnabled(node.enabled, state?.enabled)
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(6f), dp(10f), dp(6f), dp(10f))
            isClickable = enabled
            isSelected = state?.selected == true
            alpha = UiPageNodeMath.actionAlpha(enabled)
            setOnClickListener {
                if (enabled) {
                    actions.execute(node.actionId)
                    isSelected = actions.state(node.actionId)?.selected == true
                }
            }
            // setOnClickListener 会把 clickable 置 true；禁用态需恢复，避免无障碍/点击音误判
            isClickable = enabled
            when (node.style) {
                "button", "primary", "danger" -> {
                    setPadding(dp(12f), dp(12f), dp(12f), dp(12f))
                    gravity = Gravity.CENTER
                    minimumHeight = dp(46f)
                    background = GradientDrawable().apply {
                        cornerRadius = dp(theme.btnRadius).toFloat()
                        if (node.style == "primary" && !theme.solidBtn) {
                            setColor(Color.TRANSPARENT)
                            setStroke(dp(1.5f), accent())
                        } else if (node.style == "primary") {
                            setColor(accent())
                        } else {
                            setColor(theme.card)
                            setStroke(dp(1f), theme.cardStroke)
                        }
                    }
                }
                "pill", "bubble" -> {
                    // 气泡/胶囊按钮：内容宽度（见 UiPageLayoutMath.isWrapAction），浅底 + 圆角细描边
                    setPadding(dp(11f), dp(9f), dp(11f), dp(9f))
                    gravity = Gravity.CENTER
                    minimumHeight = dp(40f)
                    background = GradientDrawable().apply {
                        cornerRadius = dp(theme.btnRadius).toFloat()
                        setColor(theme.card)
                        setStroke(dp(1f), theme.line)
                    }
                }
                "dangerEntry" -> {
                    setPadding(dp(4f), dp(8f), dp(4f), dp(2f))
                    gravity = Gravity.CENTER_VERTICAL
                }
                "card" -> {
                    setPadding(dp(14f), dp(12f), dp(14f), dp(12f))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(theme.cardRadius).toFloat()
                        setColor(theme.card)
                        setStroke(dp(1f), theme.cardStroke)
                    }
                }
            }
        }
        if (node.controlId.isNotBlank()) {
            controlTag?.invoke(row, node.controlId)
            if (currentPageId().isNotBlank()) controlDiscovered?.invoke(node.controlId, label)
        }
        val color = when {
            node.style == "danger" || node.style == "dangerEntry" -> danger()
            node.style == "primary" -> if (theme.solidBtn) Color.WHITE else accent()
            else -> ink()
        }
        val labelView = TextView(ctx).apply {
            text = label
            gravity = Gravity.CENTER
            includeFontPadding = false
            textSize = when (node.style) {
                "card" -> 16f
                "entry" -> 14f
                "pill", "bubble", "dangerEntry" -> 13f
                else -> 13.5f
            }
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

    fun renderControlRef(node: UiNode.ControlRef): View {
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

    fun renderNativeSlot(node: UiNode.NativeSlot): View {
        val v = slotProvider?.invoke(node.slotId, node.kind)
        if (v != null) return v
        return TextView(ctx).apply {
            text = "［槽］${node.slotId}"
            textSize = 11.5f
            setTextColor(sub())
            setPadding(0, dp(6f), 0, dp(6f))
        }
    }

    fun renderRepeat(node: UiNode.Repeat): View {
        val box = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val n = UiPageNodeMath.repeatCount(repeatCountProvider?.invoke(node.templateId), node.count)
        repeat(n) {
            for (child in node.children) {
                box.addView(renderNode(child), LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(4f) })
            }
        }
        tagContainer(box, node.controlId, node.hidden, node.templateId.ifBlank { node.id })
        return box
    }

    fun renderSpacer(node: UiNode.Spacer): View =
        View(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(1, dp(node.heightDp))
        }

    fun renderDivider(node: UiNode.Divider): View =
        View(ctx).apply {
            setBackgroundColor(line())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 1
            ).apply { topMargin = dp(4f); bottomMargin = dp(4f) }
        }

    fun renderUnknown(node: UiNode.Unknown): View =
        TextView(ctx).apply {
            text = "［未知页面节点：${node.type.ifBlank { "?" }}］"
            textSize = 12f
            setTextColor(danger())
            setPadding(dp(8f), dp(8f), dp(8f), dp(8f))
        }
}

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
            accent = { accent() },
            controlTag = controlTag,
            controlDiscovered = controlDiscovered,
            currentPageId = { currentPageId }
        )
    }

    private val nodes: UiPageSpecNodeAdapter by lazy {
        UiPageSpecNodeAdapter(
            ctx = ctx,
            actions = actions,
            theme = theme,
            slotProvider = slotProvider,
            controlProvider = controlProvider,
            repeatCountProvider = repeatCountProvider,
            controlTag = controlTag,
            controlDiscovered = controlDiscovered,
            currentPageId = { currentPageId },
            renderNode = { renderNode(it) },
            ink = { ink() },
            sub = { sub() },
            accent = { accent() },
            danger = { danger() },
            line = { line() }
        )
    }

    fun render(page: UiPageSpec): View {
        currentPageId = page.pageId
        val root = try {
            UiControlCatalogStore.beginBatch()
            renderNode(page.root)
        } finally {
            try { UiControlCatalogStore.endBatch() } catch (_: Throwable) {}
        }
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
            is UiNode.Text -> nodes.renderText(node)
            is UiNode.Slider -> nodes.renderSlider(node)
            is UiNode.Switch -> nodes.renderSwitch(node)
            is UiNode.SearchField -> nodes.renderSearchField(node)
            is UiNode.InputField -> nodes.renderInputField(node)
            is UiNode.ChoiceList -> nodes.renderChoiceList(node)
            is UiNode.Condition -> nodes.renderCondition(node)
            is UiNode.Stack -> containers.renderStackish(node.children, node.controlId, node.hidden, node.id)
            is UiNode.Free -> containers.renderStackish(node.children, node.controlId, node.hidden, node.id)
            is UiNode.Styled -> containers.renderStyled(node)
            is UiNode.ActionRef -> nodes.renderAction(node)
            is UiNode.ControlRef -> nodes.renderControlRef(node)
            is UiNode.NativeSlot -> nodes.renderNativeSlot(node)
            is UiNode.Repeat -> nodes.renderRepeat(node)
            is UiNode.Spacer -> nodes.renderSpacer(node)
            is UiNode.Divider -> nodes.renderDivider(node)
            is UiNode.Unknown -> nodes.renderUnknown(node)
        }
    }
}

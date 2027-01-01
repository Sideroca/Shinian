package com.sideroca.shinian.ui

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.sideroca.shinian.R
import com.sideroca.shinian.core.ui.UiActionRegistry
import com.sideroca.shinian.core.ui.UiPageSpec

/**
 * 统一卡片宿主（#11）：把 `UiPageSpec(pageId = card.<id>)` 渲染进居中卡片浮层。
 *
 * 与旧 `EditorUiKit.showCard(content)` 的区别：
 * - 卡片内容是 PageSpec 节点树，`UiPack.pages["card.<id>"]` 可整卡重排/改文案；
 * - 卡片内控件通过稳定 controlId 接受 `UiPack.overrides`（shapeStyle/textStyle/图片/可见性/命中）；
 * - 只负责弹窗容器/尺寸/滚动与覆盖应用；具体业务动作仍通过 UiActionRegistry 回调宿主；
 * - 不迁移的旧卡继续走 EditorUiKit.showCard，二者可并存。
 */
object UiCardHost {
    fun show(
        activity: Activity,
        anchor: View?,
        pageId: String,
        defaultSpec: UiPageSpec,
        actions: UiActionRegistry,
        onDismiss: (() -> Unit)? = null,
        focusable: Boolean = false,
        slotProvider: ((String, String) -> View?)? = null,
        backgroundAlpha: Int = 255
    ): PopupWindow? {
        val d = activity.resources.displayMetrics.density
        fun dp(v: Float) = (v * d).toInt()
        val spec = try {
            UiControlRuntime.loadPageSpec(activity, pageId, defaultSpec)
        } catch (_: Throwable) {
            defaultSpec
        }
        val root = ClickSoundFrameLayout(activity).apply { clickSoundPageHint = pageId }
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
        val renderer = UiPageSpecRenderer(
            activity, actions,
            slotProvider = slotProvider,
            theme = activity.shinianUiThemeTokens(),
            controlTag = { v, id -> UiControlTags.tag(v, id) }
        )
        val content = renderer.render(spec)
        try {
            val registry = UiControlRuntime.registry(activity, pageId)
            UiControlApplier.apply(content, registry, activity.filesDir)
        } catch (_: Throwable) {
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
        // #7/#24 低视觉层级自定义内容区：每张 card.* 卡片底部都可进入逐控件编辑（素材图/动图/点击音/删文字）
        if (pageId.startsWith("card.") && pageId != "card.media") {
            wrap.addView(TextView(activity).apply {
                text = "＋ 自定义内容区（素材图 / 动态图 / 独立点击音 / 删除文字…）"
                textSize = 10.5f
                gravity = Gravity.CENTER
                alpha = 0.62f
                setTextColor(activity.shinianUiThemeTokens().sub)
                setPadding(dp(4f), dp(8f), dp(4f), dp(3f))
                isClickable = true
                setOnClickListener {
                    try {
                        activity.startActivity(android.content.Intent(activity, UiEditorActivity::class.java)
                            .putExtra("page", pageId)
                            .putExtra("mode", "edit"))
                    } catch (_: Throwable) {}
                }
            }, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ))
        }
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
            try { popup.showAtLocation(a, Gravity.NO_GRAVITY, 0, 0) } catch (_: Throwable) {}
            try {
                UiHitOverlay.install(root, pageId, actions)
            } catch (_: Throwable) {}
        }
        return popup
    }

    /**
     * 旧原生卡片内容兜底：用 PageSpec 外壳（card.<id> + Styled/controlId + NativeSlot）包裹原 content View。
     * 其它卡片可整卡被 UiPack.pages 覆盖、控件可写 overrides；兼容旧行为/焦点/IME。
     */
    fun showNativeCard(
        activity: Activity,
        anchor: View?,
        pageId: String,
        content: View,
        focusable: Boolean = false,
        onDismiss: (() -> Unit)? = null,
        backgroundAlpha: Int = 255
    ): PopupWindow? = show(
        activity, anchor, pageId,
        com.sideroca.shinian.core.ui.UiCardSpecs.nativeShell(pageId),
        UiActionRegistry(),
        onDismiss = onDismiss,
        focusable = focusable,
        slotProvider = { _, _ -> content },
        backgroundAlpha = backgroundAlpha
    )
}

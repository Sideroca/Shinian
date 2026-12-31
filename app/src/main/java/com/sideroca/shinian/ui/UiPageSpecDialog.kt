package com.sideroca.shinian.ui

import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ScrollView
import com.sideroca.shinian.R
import com.sideroca.shinian.Themes
import com.sideroca.shinian.core.ui.UiActionRegistry
import com.sideroca.shinian.core.ui.UiPageSpec

/** 用 PageSpec 构建弹窗内容；页 id 可被 UiPack.pages 覆盖，弹窗内部也可继续套 UiPack 控件覆盖。 */
object UiPageSpecDialog {
    fun show(
        activity: Activity,
        pageId: String,
        defaultSpec: UiPageSpec,
        actions: UiActionRegistry,
        onDismiss: () -> Unit = {},
        tagControls: Boolean = false,
        slotProvider: ((String, String) -> android.view.View?)? = null,
        windowWidth: Int? = null,
        windowHeight: Int? = null,
        scrollable: Boolean = true,
        cancelable: Boolean = true
    ): Dialog {
        val spec = UiControlRuntime.loadPageSpec(activity, pageId, defaultSpec)
        val dlg = Dialog(activity)
        dlg.setOnDismissListener { onDismiss() }
        if (!cancelable) {
            try { dlg.setCancelable(false) } catch (_: Throwable) {}
        }
        val renderer = UiPageSpecRenderer(
            activity, actions,
            slotProvider = slotProvider,
            theme = activity.shinianUiThemeTokens(),
            controlTag = if (tagControls) ({ v: android.view.View, id: String -> UiControlTags.tag(v, id) }) else null,
            controlDiscovered = if (tagControls) ({ id: String, label: String ->
                try {
                    UiControlRuntime.discoverControl(
                        activity, UiControlRuntime.DIALOG_PAGE,
                        com.sideroca.shinian.core.ui.UiControlDescriptor(
                            controlId = id, displayName = label, page = UiControlRuntime.DIALOG_PAGE
                        )
                    )
                } catch (_: Throwable) {}
            }) else null
        )
        val content = renderer.render(spec)
        val rootView: android.view.View
        if (scrollable) {
            val scroll = ScrollView(activity).apply {
                // 统一卡片外观：圆角卡片 + 描边，不再是一整块铺满屏宽/屏高的页面底色。
                setBackgroundResource(R.drawable.bg_card)
                addView(content, ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ))
            }
            rootView = scroll
            dlg.setContentView(scroll)
        } else {
            rootView = content
            dlg.setContentView(content)
        }
        try {
            val dm = activity.resources.displayMetrics
            val density = dm.density.coerceAtLeast(0.1f)
            // 默认卡片改成紧凑居中卡片（不再几乎铺满手机宽度/高度）；只有调用方显式指定时才用大窗。
            val compactW = minOf(
                (dm.widthPixels - (32f * density).toInt()).coerceAtLeast((180f * density).toInt()),
                (288f * density).toInt()
            )
            val w = windowWidth?.takeIf { it > 0 } ?: compactW
            val maxH = (dm.heightPixels * 0.72f).toInt().coerceAtLeast((120f * density).toInt())
            val measuredH = try {
                rootView.measure(
                    android.view.View.MeasureSpec.makeMeasureSpec(w, android.view.View.MeasureSpec.EXACTLY),
                    android.view.View.MeasureSpec.makeMeasureSpec(0, android.view.View.MeasureSpec.UNSPECIFIED)
                )
                rootView.measuredHeight
            } catch (_: Throwable) { 0 }
            val h = windowHeight?.takeIf { it > 0 }
                ?: if (measuredH > 0) measuredH.coerceAtMost(maxH) else WindowManager.LayoutParams.WRAP_CONTENT
            dlg.window?.apply {
                setBackgroundDrawableResource(android.R.color.transparent)
                setGravity(android.view.Gravity.CENTER)
                setLayout(w, h)
            }
            dlg.show()
            // 部分 ROM 在 show 后会重置窗口参数，再设一次
            dlg.window?.setLayout(w, h)
        } catch (_: Throwable) {
            try { dlg.show() } catch (_: Throwable) {}
        }
        try { UiDialogControls.attach(activity, dlg, page = pageId) } catch (_: Throwable) {}
        return dlg
    }

    /** 按 InputField 的 controlId 从弹窗视图树取输入框；找不到时返回 null。 */
    fun inputView(dialog: Dialog?, controlId: String): android.widget.EditText? {
        try {
            val root = dialog?.window?.decorView as? ViewGroup ?: return null
            fun find(v: android.view.View): android.widget.EditText? {
                if (v is android.widget.EditText && UiControlTags.idOf(v) == controlId) return v
                if (v is ViewGroup) {
                    for (i in 0 until v.childCount) {
                        find(v.getChildAt(i))?.let { return it }
                    }
                }
                return null
            }
            return find(root)
        } catch (_: Throwable) {
            return null
        }
    }

    /** 按 InputField 的 controlId 从弹窗视图树取当前输入文本；找不到时回退 fallback。 */
    fun inputText(dialog: Dialog?, controlId: String, fallback: String = ""): String =
        inputView(dialog, controlId)?.text?.toString() ?: fallback
}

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
        onDismiss: () -> Unit = {}
    ): Dialog {
        val spec = UiControlRuntime.loadPageSpec(activity, pageId, defaultSpec)
        val dlg = Dialog(activity)
        dlg.setOnDismissListener { onDismiss() }
        val renderer = UiPageSpecRenderer(
            activity, actions,
            theme = activity.shinianUiThemeTokens()
        )
        val content = renderer.render(spec)
        val scroll = ScrollView(activity).apply {
            setBackgroundColor(Themes.color(activity, R.attr.cBg))
            addView(content, ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ))
        }
        dlg.setContentView(scroll)
        dlg.show()
        try {
            dlg.window?.setLayout(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.WRAP_CONTENT
            )
            dlg.window?.setBackgroundDrawableResource(android.R.color.transparent)
        } catch (_: Throwable) {}
        try { UiDialogControls.attach(activity, dlg) } catch (_: Throwable) {}
        return dlg
    }
}

package com.sideroca.shinian.ui

import android.app.Activity
import android.app.Dialog
import android.view.ViewGroup
import com.sideroca.shinian.core.ui.UiActionRegistry

/**
 * 弹窗控件登记辅助：弹窗显示后对其 decor 根扫描按钮/文字并套用 dialog 页的 UiPack，
 * 同时安装命中旁路层（默认无 override 时完全不拦截，照常走原点击）。
 * 弹窗内部控件统一归到 dialog 页，可通过 UiPack.overrides 统一改样式/拆掉/命中区。
 */
object UiDialogControls {
    fun attach(
        activity: Activity,
        dialog: Dialog,
        actions: UiActionRegistry = UiActionRegistry(),
        page: String = UiControlRuntime.DIALOG_PAGE
    ) {
        try { ClickSoundRuntime.installDialog(activity, dialog, page) } catch (_: Throwable) {}
        try {
            val root = dialog.window?.decorView as? ViewGroup ?: return
            attachRoot(activity, root, actions)
        } catch (_: Throwable) {}
    }

    fun attachPopup(activity: Activity, popup: android.widget.PopupWindow, actions: UiActionRegistry = UiActionRegistry()) {
        try {
            val root = popup.contentView as? ViewGroup ?: return
            attachRoot(activity, root, actions)
        } catch (_: Throwable) {}
    }

    fun attachRoot(activity: Activity, root: ViewGroup, actions: UiActionRegistry = UiActionRegistry()) {
        root.post {
            try {
                UiControlRuntime.applyPage(activity, root, UiControlRuntime.DIALOG_PAGE)
                UiHitOverlay.install(root, UiControlRuntime.DIALOG_PAGE, actions)
            } catch (_: Throwable) {}
        }
    }
}

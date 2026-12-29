package com.sideroca.shinian.ui

import android.app.Activity
import android.widget.Toast
import com.sideroca.shinian.core.ui.UiActionRegistry

/** 恢复界面的统一选择框：页面结构由 PageSpec 生成（UiPack.pages["dialog.reset"] 可覆盖）。 */
object UiResetDialog {
    fun show(activity: Activity, onDone: () -> Unit = {}) {
        val actions = UiActionRegistry()
        var dlg: android.app.Dialog? = null
        fun finish(page: String?) {
            if (page == null) {
                UiControlRuntime.resetAll(activity)
                Toast.makeText(activity, "已恢复全部页面为初始界面", Toast.LENGTH_SHORT).show()
            } else {
                UiControlRuntime.resetPage(activity, page)
                val name = when (page) {
                    UiControlRuntime.HOME_PAGE -> "首页"
                    UiControlRuntime.NOTE_PAGE -> "笔记"
                    UiControlRuntime.CANVAS_PAGE -> "无限画布"
                    UiControlRuntime.LOOK_PAGE -> "设置页"
                    UiControlRuntime.DIALOG_PAGE -> "弹窗"
                    else -> page
                }
                Toast.makeText(activity, "已恢复${name}为初始界面", Toast.LENGTH_SHORT).show()
            }
            onDone()
            try { dlg?.dismiss() } catch (_: Throwable) {}
        }
        actions.register("dialog.reset.all") { finish(null); true }
        actions.register("dialog.reset.home") { finish(UiControlRuntime.HOME_PAGE); true }
        actions.register("dialog.reset.note") { finish(UiControlRuntime.NOTE_PAGE); true }
        actions.register("dialog.reset.canvas") { finish(UiControlRuntime.CANVAS_PAGE); true }
        actions.register("dialog.reset.look") { finish(UiControlRuntime.LOOK_PAGE); true }
        actions.register("dialog.reset.dialog") { finish(UiControlRuntime.DIALOG_PAGE); true }
        actions.register("dialog.reset.cancel") {
            try { dlg?.dismiss() } catch (_: Throwable) {}
            true
        }
        dlg = UiPageSpecDialog.show(
            activity, "dialog.reset", DialogPageSpecs.reset(), actions
        )
    }
}

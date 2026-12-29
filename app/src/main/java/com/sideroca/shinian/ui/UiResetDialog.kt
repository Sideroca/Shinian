package com.sideroca.shinian.ui

import android.app.Activity
import android.widget.Toast
import androidx.appcompat.app.AlertDialog

/** 恢复界面的统一选择框：全部 / 首页 / 笔记 / 无限画布 / 设置页。 */
object UiResetDialog {
    fun show(activity: Activity, onDone: () -> Unit = {}) {
        val labels = arrayOf(
            "恢复全部页面（清空所有自定义 / AI 导入）",
            "只恢复首页",
            "只恢复笔记页面",
            "只恢复无限画布",
            "只恢复设置页（外观页）",
            "只恢复弹窗控件"
        )
        val pages = arrayOf<String?>(
            null,
            UiControlRuntime.HOME_PAGE,
            UiControlRuntime.NOTE_PAGE,
            UiControlRuntime.CANVAS_PAGE,
            UiControlRuntime.LOOK_PAGE,
            UiControlRuntime.DIALOG_PAGE
        )
        val dlg = AlertDialog.Builder(activity)
            .setTitle("恢复初始界面")
            .setItems(labels) { _, which ->
                val page = pages[which]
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
            }
            .setNegativeButton("取消", null)
            .show()
        UiDialogControls.attach(activity, dlg)
    }
}

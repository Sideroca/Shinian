package com.sideroca.shinian.ui

import com.sideroca.shinian.core.ui.UiNode
import com.sideroca.shinian.core.ui.UiPageSpec

/** 第一批 PageSpec 弹窗：恢复初始界面。可被 UiPack.pages["dialog.reset"] 重排/改文案。 */
object DialogPageSpecs {
    fun reset(): UiPageSpec = UiPageSpec(
        pageId = "dialog.reset",
        title = "恢复初始界面",
        root = UiNode.Column(
            spacingDp = 8f, paddingDp = 18f,
            children = listOf(
                UiNode.Text(text = "恢复初始界面", style = "title"),
                UiNode.Text(text = "选择清空哪些页面的自定义 UI；会先备份当前状态，可用“撤销上一步”找回。", style = "subtitle"),
                UiNode.ActionRef(label = "恢复全部页面（清空所有自定义 / AI 导入）", actionId = "dialog.reset.all", controlId = "dialog.reset.all", style = "entry"),
                UiNode.ActionRef(label = "只恢复首页", actionId = "dialog.reset.home", controlId = "dialog.reset.home", style = "entry"),
                UiNode.ActionRef(label = "只恢复笔记页面", actionId = "dialog.reset.note", controlId = "dialog.reset.note", style = "entry"),
                UiNode.ActionRef(label = "只恢复无限画布", actionId = "dialog.reset.canvas", controlId = "dialog.reset.canvas", style = "entry"),
                UiNode.ActionRef(label = "只恢复设置页（外观页）", actionId = "dialog.reset.look", controlId = "dialog.reset.look", style = "entry"),
                UiNode.ActionRef(label = "只恢复弹窗控件", actionId = "dialog.reset.dialog", controlId = "dialog.reset.dialog", style = "entry"),
                UiNode.ActionRef(label = "取消", actionId = "dialog.reset.cancel", controlId = "dialog.reset.cancel", style = "button")
            )
        )
    )
}

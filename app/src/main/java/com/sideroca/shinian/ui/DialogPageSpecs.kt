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

    /**
     * 通用确认弹窗：标题 + 可选说明 + 取消/确认。
     * 动作 id 约定为 `$pageId.cancel` / `$pageId.confirm`，controlId 同名，便于 AI 按页改样式/文案。
     */
    fun confirm(
        pageId: String,
        title: String,
        message: String = "",
        confirmLabel: String = "确定",
        cancelLabel: String = "取消",
        danger: Boolean = false
    ): UiPageSpec {
        val children = ArrayList<UiNode>()
        children.add(UiNode.Text(id = "$pageId.title", text = title, style = "title"))
        if (message.isNotBlank()) {
            children.add(UiNode.Text(id = "$pageId.message", text = message, style = "subtitle"))
        }
        val buttons = ArrayList<UiNode>()
        if (cancelLabel.isNotBlank()) {
            buttons.add(UiNode.ActionRef(
                id = "$pageId.cancelLabel", label = cancelLabel,
                actionId = "$pageId.cancel", controlId = "$pageId.cancel", style = "button"
            ))
        }
        buttons.add(UiNode.ActionRef(
            id = "$pageId.confirmLabel", label = confirmLabel,
            actionId = "$pageId.confirm", controlId = "$pageId.confirm",
            style = if (danger) "danger" else "primary"
        ))
        children.add(UiNode.Row(id = "$pageId.buttons", spacingDp = 8f, children = buttons))
        return UiPageSpec(
            pageId = pageId,
            title = title,
            root = UiNode.Column(id = "$pageId.root", spacingDp = 10f, paddingDp = 18f, children = children)
        )
    }

    /**
     * 通用列表/单选弹窗：标题 + ChoiceList（点击回传 index/item）+ 可选取消。
     * 动作 id 约定为 `$pageId.pick` / `$pageId.cancel`。
     */
    fun choice(
        pageId: String,
        title: String,
        items: List<String>,
        selectedIndex: Int = -1,
        cancelLabel: String? = "取消"
    ): UiPageSpec {
        val children = ArrayList<UiNode>()
        children.add(UiNode.Text(id = "$pageId.title", text = title, style = "title"))
        children.add(UiNode.ChoiceList(
            id = "$pageId.list", label = "", items = items, selectedIndex = selectedIndex,
            actionId = "$pageId.pick", controlId = "$pageId.list"
        ))
        if (!cancelLabel.isNullOrBlank()) {
            children.add(UiNode.ActionRef(
                id = "$pageId.cancelLabel", label = cancelLabel,
                actionId = "$pageId.cancel", controlId = "$pageId.cancel", style = "button"
            ))
        }
        return UiPageSpec(
            pageId = pageId,
            title = title,
            root = UiNode.Column(id = "$pageId.root", spacingDp = 6f, paddingDp = 18f, children = children)
        )
    }

    /**
     * 通用输入弹窗：标题 + 可选说明 + InputField + 取消/确认。
     * 输入框 controlId 为 `$pageId.input`，确认时可从弹窗视图树按该 id 取回文本。
     */
    fun input(
        pageId: String,
        title: String,
        label: String = "",
        value: String = "",
        hint: String = "",
        confirmLabel: String = "确定",
        cancelLabel: String = "取消",
        message: String = "",
        singleLine: Boolean = true
    ): UiPageSpec {
        val children = ArrayList<UiNode>()
        children.add(UiNode.Text(id = "$pageId.title", text = title, style = "title"))
        if (message.isNotBlank()) {
            children.add(UiNode.Text(id = "$pageId.message", text = message, style = "subtitle"))
        }
        children.add(UiNode.InputField(
            id = "$pageId.input", label = label, value = value, hint = hint,
            controlId = "$pageId.input", singleLine = singleLine
        ))
        val buttons = ArrayList<UiNode>()
        if (cancelLabel.isNotBlank()) {
            buttons.add(UiNode.ActionRef(
                id = "$pageId.cancelLabel", label = cancelLabel,
                actionId = "$pageId.cancel", controlId = "$pageId.cancel", style = "button"
            ))
        }
        buttons.add(UiNode.ActionRef(
            id = "$pageId.confirmLabel", label = confirmLabel,
            actionId = "$pageId.confirm", controlId = "$pageId.confirm", style = "primary"
        ))
        children.add(UiNode.Row(id = "$pageId.buttons", spacingDp = 8f, children = buttons))
        return UiPageSpec(
            pageId = pageId,
            title = title,
            root = UiNode.Column(id = "$pageId.root", spacingDp = 10f, paddingDp = 18f, children = children)
        )
    }

    /** 滑条弹窗：标题 + Slider（拖动时回传 value）+ 取消/完成。动作 id：`$pageId.change` / `.cancel` / `.confirm`。 */
    fun slider(
        pageId: String,
        title: String,
        label: String,
        desc: String = "",
        min: Int,
        max: Int,
        value: Int,
        unit: String = "",
        confirmLabel: String = "完成",
        cancelLabel: String = "取消"
    ): UiPageSpec {
        val children = ArrayList<UiNode>()
        children.add(UiNode.Text(id = "$pageId.title", text = title, style = "title"))
        children.add(UiNode.Slider(
            id = "$pageId.slider", label = label, desc = desc,
            actionId = "$pageId.change", controlId = "$pageId.slider",
            min = min, max = max, value = value.coerceIn(min, max), unit = unit
        ))
        val buttons = ArrayList<UiNode>()
        if (cancelLabel.isNotBlank()) {
            buttons.add(UiNode.ActionRef(
                id = "$pageId.cancelLabel", label = cancelLabel,
                actionId = "$pageId.cancel", controlId = "$pageId.cancel", style = "button"
            ))
        }
        buttons.add(UiNode.ActionRef(
            id = "$pageId.confirmLabel", label = confirmLabel,
            actionId = "$pageId.confirm", controlId = "$pageId.confirm", style = "primary"
        ))
        children.add(UiNode.Row(id = "$pageId.buttons", spacingDp = 8f, children = buttons))
        return UiPageSpec(
            pageId = pageId,
            title = title,
            root = UiNode.Column(id = "$pageId.root", spacingDp = 10f, paddingDp = 18f, children = children)
        )
    }

    /**
     * 三按钮确认弹窗：标题 + 说明 + 额外动作/取消/确认。
     * 动作 id：`$pageId.extra` / `$pageId.cancel` / `$pageId.confirm`。
     */
    fun confirmWithExtra(
        pageId: String,
        title: String,
        message: String = "",
        confirmLabel: String = "确定",
        extraLabel: String = "",
        cancelLabel: String? = "取消",
        confirmDanger: Boolean = false,
        extraDanger: Boolean = true
    ): UiPageSpec {
        val children = ArrayList<UiNode>()
        children.add(UiNode.Text(id = "$pageId.title", text = title, style = "title"))
        if (message.isNotBlank()) {
            children.add(UiNode.Text(id = "$pageId.message", text = message, style = "subtitle"))
        }
        val buttons = ArrayList<UiNode>()
        if (extraLabel.isNotBlank()) {
            buttons.add(UiNode.ActionRef(
                id = "$pageId.extraLabel", label = extraLabel,
                actionId = "$pageId.extra", controlId = "$pageId.extra",
                style = if (extraDanger) "danger" else "button"
            ))
        }
        if (!cancelLabel.isNullOrBlank()) {
            buttons.add(UiNode.ActionRef(
                id = "$pageId.cancelLabel", label = cancelLabel,
                actionId = "$pageId.cancel", controlId = "$pageId.cancel", style = "button"
            ))
        }
        buttons.add(UiNode.ActionRef(
            id = "$pageId.confirmLabel", label = confirmLabel,
            actionId = "$pageId.confirm", controlId = "$pageId.confirm",
            style = if (confirmDanger) "danger" else "primary"
        ))
        children.add(UiNode.Row(id = "$pageId.buttons", spacingDp = 6f, children = buttons))
        return UiPageSpec(
            pageId = pageId,
            title = title,
            root = UiNode.Column(id = "$pageId.root", spacingDp = 10f, paddingDp = 18f, children = children)
        )
    }
}

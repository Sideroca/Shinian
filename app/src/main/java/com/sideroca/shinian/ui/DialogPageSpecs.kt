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

    /** 壁纸边缘平移手感弹窗：3 个 Slider + 预览槽 + 停留时间输入槽。动作 id 为 `.speed/.edge/.hold/.cancel/.confirm`。 */
    fun panSpeed(
        pageId: String, speed: Int, edgeDp: Int, holdTenths: Int,
        sliderMs: Int = 1000, uiMode: String = "hide"
    ): UiPageSpec {
        fun secText(ms: Int): String {
            val v = ms / 1000.0
            return if (kotlin.math.abs(v - v.toLong()) < 0.0001) v.toLong().toString()
            else String.format(java.util.Locale.CHINA, "%.2f", v)
        }
        val children = ArrayList<UiNode>()
        children.add(UiNode.Text(id = "$pageId.title", text = "壁纸边缘平移 · 手感", style = "title"))
        children.add(UiNode.Slider(
            id = "$pageId.speed", label = "平移速度",
            actionId = "$pageId.speed", controlId = "$pageId.speed",
            min = 0, max = 100, value = speed.coerceIn(0, 100), unit = "%"
        ))
        children.add(UiNode.Slider(
            id = "$pageId.edge", label = "屏幕边缘触发区（左右各 dp）",
            actionId = "$pageId.edge", controlId = "$pageId.edge",
            min = 12, max = 120, value = edgeDp.coerceIn(12, 120), unit = "dp"
        ))
        children.add(UiNode.NativeSlot(id = "$pageId.preview", slotId = "$pageId.preview", kind = "view"))
        children.add(UiNode.Slider(
            id = "$pageId.hold", label = "长按触发时间（单位 0.1 秒）",
            actionId = "$pageId.hold", controlId = "$pageId.hold",
            min = 5, max = 40, value = holdTenths.coerceIn(5, 40), unit = ""
        ))
        children.add(UiNode.InputField(
            id = "$pageId.ms_input",
            label = "滑条/声音按钮停留时间（秒）",
            value = secText(sliderMs),
            hint = "秒数，如 0.1 / 0.8 / 1 / 100",
            controlId = "$pageId.ms_input",
            singleLine = true
        ))
        children.add(UiNode.Text(
            id = "$pageId.ms_hint",
            text = "没有 6 秒上限：可输入 0.1 秒，也可输入 100 秒以上；填 0 表示立即消失。",
            style = "hint"
        ))
        children.add(UiNode.ChoiceList(
            id = "$pageId.ui_mode",
            label = "滑条显示期间：首页 UI / 笔记卡片",
            items = listOf("全部隐身（默认）", "临时提高透明度（半透明）"),
            selectedIndex = if (uiMode == "dim") 1 else 0,
            actionId = "$pageId.ui_mode",
            controlId = "$pageId.ui_mode"
        ))
        children.add(UiNode.Text(
            id = "$pageId.hint",
            text = "首页空白处单击屏幕：如果当前壁纸确实有横向可移动内容，底部会出现一条临时滑条，左右拖动可调整壁纸位置；有可见卡片视频时右侧同时出现声音按钮，点一下静音/恢复。滑条和声音按钮停留设定时间后自动消失。原边缘长按平移仍保留：按住屏幕左/右边缘达到触发时间后，壁纸会慢慢露出横图两侧。0 = 关闭边缘自动平移。",
            style = "hint"
        ))
        children.add(UiNode.Row(id = "$pageId.buttons", spacingDp = 8f, children = listOf(
            UiNode.ActionRef(
                id = "$pageId.cancelLabel", label = "取消",
                actionId = "$pageId.cancel", controlId = "$pageId.cancel", style = "button"
            ),
            UiNode.ActionRef(
                id = "$pageId.confirmLabel", label = "完成",
                actionId = "$pageId.confirm", controlId = "$pageId.confirm", style = "primary"
            )
        )))
        return UiPageSpec(
            pageId = pageId,
            title = "壁纸边缘平移 · 手感",
            root = UiNode.Column(id = "$pageId.root", spacingDp = 8f, paddingDp = 18f, children = children)
        )
    }

    /** 首页氛围音乐参数内容（PageSpec 版；status/toggleLabel 为初始文案，打开后动态同步）。 */
    fun lookHomeAmbient(pageId: String, volume: Int, status: String, toggleLabel: String): UiPageSpec {
        val children = ArrayList<UiNode>()
        children.add(UiNode.Text(id = "$pageId.title", text = "首页氛围音乐（当前页）", style = "title"))
        children.add(UiNode.Text(
            id = "$pageId.status", controlId = "$pageId.status",
            text = status, style = "subtitle"
        ))
        children.add(UiNode.Slider(
            id = "$pageId.volume", label = "音量",
            actionId = "$pageId.volume", controlId = "$pageId.volume",
            min = 0, max = 100, value = volume.coerceIn(0, 100), unit = "%"
        ))
        children.add(UiNode.Row(id = "$pageId.actions", spacingDp = 6f, children = listOf(
            UiNode.ActionRef(
                id = "$pageId.toggle", label = toggleLabel,
                actionId = "$pageId.toggle", controlId = "$pageId.toggle", style = "pill"
            ),
            UiNode.ActionRef(
                id = "$pageId.pick", label = "选择音频…",
                actionId = "$pageId.pick", controlId = "$pageId.pick", style = "pill"
            ),
            UiNode.ActionRef(
                id = "$pageId.remove", label = "移除",
                actionId = "$pageId.remove", controlId = "$pageId.remove", style = "dangerEntry"
            )
        )))
        children.add(UiNode.Text(
            id = "$pageId.hint",
            text = "首页每页可单独设置一条氛围音频；不占卡片、不显示媒体块，进入首页循环播放，离开暂停。",
            style = "hint"
        ))
        children.add(UiNode.Row(id = "$pageId.buttons", spacingDp = 8f, children = listOf(
            UiNode.ActionRef(
                id = "$pageId.confirm", label = "完成",
                actionId = "$pageId.confirm", controlId = "$pageId.confirm", style = "primary"
            )
        )))
        return UiPageSpec(
            pageId = pageId,
            title = "首页氛围音乐（当前页）",
            root = UiNode.Column(id = "$pageId.root", spacingDp = 8f, paddingDp = 18f, children = children)
        )
    }

    /** 首页声音按钮连线参数内容（PageSpec 版；JSON 输入框可在打开后设置多行/等宽）。 */
    fun lookAudioLink(
        pageId: String,
        paramsJson: String,
        widthDp: Float,
        alphaPct: Int,
        glowPct: Int,
        imageStatus: String
    ): UiPageSpec {
        val children = ArrayList<UiNode>()
        children.add(UiNode.Text(id = "$pageId.title", text = "首页声音按钮连线", style = "title"))
        children.add(UiNode.Text(
            id = "$pageId.hint",
            text = "默认是笔直的银白细线（不是曲线/粗光柱）。可调线宽/透明度/光晕，也可导入图片作为连线纹理，或直接编辑 JSON 参数。",
            style = "hint"
        ))
        children.add(UiNode.Slider(
            id = "$pageId.width", label = "线宽",
            actionId = "$pageId.width", controlId = "$pageId.width",
            min = 60, max = 600, value = (widthDp * 100f).toInt().coerceIn(60, 600),
            unit = "dp", valueScale = 0.01f, valueDecimals = 1
        ))
        children.add(UiNode.Slider(
            id = "$pageId.alpha", label = "不透明度",
            actionId = "$pageId.alpha", controlId = "$pageId.alpha",
            min = 10, max = 100, value = alphaPct.coerceIn(10, 100), unit = "%"
        ))
        children.add(UiNode.Slider(
            id = "$pageId.glow", label = "光晕",
            actionId = "$pageId.glow", controlId = "$pageId.glow",
            min = 0, max = 100, value = glowPct.coerceIn(0, 100), unit = "%"
        ))
        children.add(UiNode.Text(
            id = "$pageId.image_status", controlId = "$pageId.image_status",
            text = imageStatus, style = "hint"
        ))
        children.add(UiNode.Row(id = "$pageId.image_actions", spacingDp = 6f, children = listOf(
            UiNode.ActionRef(
                id = "$pageId.choose_image", label = "选择连线图片…",
                actionId = "$pageId.choose_image", controlId = "$pageId.choose_image", style = "pill"
            ),
            UiNode.ActionRef(
                id = "$pageId.clear_image", label = "清除图片",
                actionId = "$pageId.clear_image", controlId = "$pageId.clear_image", style = "dangerEntry"
            )
        )))
        children.add(UiNode.Text(
            id = "$pageId.json_label",
            text = "参数 JSON（可复制修改后点「应用 JSON」）",
            style = "hint"
        ))
        children.add(UiNode.InputField(
            id = "$pageId.json",
            label = "",
            value = paramsJson,
            hint = "自定义参数 JSON（可改 widthDp/alphaPct/glowPct/颜色/imageMode）",
            controlId = "$pageId.json",
            singleLine = false
        ))
        children.add(UiNode.Row(id = "$pageId.json_actions", spacingDp = 6f, children = listOf(
            UiNode.ActionRef(
                id = "$pageId.apply_json", label = "应用 JSON 参数",
                actionId = "$pageId.apply_json", controlId = "$pageId.apply_json", style = "pill"
            ),
            UiNode.ActionRef(
                id = "$pageId.reset_default", label = "恢复默认参数",
                actionId = "$pageId.reset_default", controlId = "$pageId.reset_default", style = "pill"
            )
        )))
        children.add(UiNode.Row(id = "$pageId.buttons", spacingDp = 8f, children = listOf(
            UiNode.ActionRef(
                id = "$pageId.confirm", label = "完成",
                actionId = "$pageId.confirm", controlId = "$pageId.confirm", style = "primary"
            )
        )))
        return UiPageSpec(
            pageId = pageId,
            title = "首页声音按钮连线",
            root = UiNode.Column(id = "$pageId.root", spacingDp = 8f, paddingDp = 18f, children = children)
        )
    }

    /** 纯 NativeSlot 根：整块原自定义 View 作为 PageSpec 根，用于全自绘弹窗的 PageSpec 外壳迁移。 */
    fun nativeRoot(pageId: String, slotId: String = "body"): UiPageSpec = UiPageSpec(
        pageId = pageId,
        title = "",
        root = UiNode.NativeSlot(id = "$pageId.slot", slotId = slotId, kind = "view")
    )

    data class ShellButton(val label: String, val actionId: String, val style: String = "button")

    /**
     * 通用 PageSpec 外壳：标题/说明 + 若干 NativeSlot（承载原复杂自定义控件/手势）+ 底部按钮。
     * slotId 由页面原样传入，slotProvider 按 slotId 返回原 View；动作 id 由按钮列表直接给出。
     */
    fun shell(
        pageId: String,
        title: String = "",
        message: String = "",
        slotIds: List<String> = emptyList(),
        buttons: List<ShellButton> = emptyList(),
        paddingDp: Float = 16f,
        spacingDp: Float = 10f
    ): UiPageSpec {
        val children = ArrayList<UiNode>()
        if (title.isNotBlank()) {
            children.add(UiNode.Text(id = "$pageId.title", text = title, style = "title"))
        }
        if (message.isNotBlank()) {
            children.add(UiNode.Text(id = "$pageId.message", text = message, style = "subtitle"))
        }
        for ((i, slotId) in slotIds.withIndex()) {
            children.add(UiNode.NativeSlot(
                id = "$pageId.slot$i", slotId = slotId, kind = "view"
            ))
        }
        if (buttons.isNotEmpty()) {
            children.add(UiNode.Row(
                id = "$pageId.buttons", spacingDp = 6f,
                children = buttons.mapIndexed { i, b ->
                    UiNode.ActionRef(
                        id = "$pageId.btn$i", label = b.label,
                        actionId = b.actionId, controlId = b.actionId, style = b.style
                    )
                }
            ))
        }
        return UiPageSpec(
            pageId = pageId,
            title = title,
            root = UiNode.Column(
                id = "$pageId.root", spacingDp = spacingDp, paddingDp = paddingDp,
                children = children
            )
        )
    }
}

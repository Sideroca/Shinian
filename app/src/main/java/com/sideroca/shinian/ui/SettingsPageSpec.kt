package com.sideroca.shinian.ui

import com.sideroca.shinian.core.ui.UiNode
import com.sideroca.shinian.core.ui.UiPageSpec

/** 设置页（外观页）的默认 PageSpec 数据：AI 可通过 UiPack.pages["look"] 改写这份层级树。 */
object SettingsPageSpec {
    private fun cid(label: String): String {
        val slug = label.replace(Regex("[^A-Za-z0-9\\u4e00-\\u9fff]"), "").take(28)
        return if (slug.isBlank()) "" else "look.entry.$slug"
    }

    fun default(): UiPageSpec = UiPageSpec(
        pageId = "look",
        title = "外观",
        version = 1,
        root = UiNode.Column(
            children = listOf(
                UiNode.Section(
                    title = "背景与声音",
                    collapsible = true,
                    defaultOpen = true,
                    children = listOf(
                        UiNode.NativeSlot(slotId = "look.lookbar"),
                        UiNode.NativeSlot(slotId = "look.settings_bg"),
                        UiNode.NativeSlot(slotId = "look.wall_pan"),
                        UiNode.NativeSlot(slotId = "look.home_ambient"),
                        UiNode.NativeSlot(slotId = "look.audio_link")
                    )
                ),
                UiNode.Section(
                    title = "主题与样式",
                    collapsible = true,
                    defaultOpen = true,
                    children = listOf(
                        UiNode.ActionRef(label = "配色主题 · 64 套", actionId = "look.theme", controlId = cid("配色主题 · 64 套")),
                        UiNode.ActionRef(label = "主题与 UI · 配色 / 各页面按钮 / 自定义", actionId = "look.theme_mix", controlId = cid("主题与 UI · 配色 / 各页面按钮 / 自定义")),
                        UiNode.ActionRef(label = "文件夹按钮 · 形状 / 大小 / 颜色", actionId = "look.folder_button", controlId = cid("文件夹按钮 · 形状 / 大小 / 颜色")),
                        UiNode.ActionRef(label = "自定义外观 · 光标 / 音效 / 黑洞配色 / 卡片翻转", actionId = "look.custom_style", controlId = cid("自定义外观 · 光标 / 音效 / 黑洞配色 / 卡片翻转")),
                        UiNode.NativeSlot(slotId = "look.font"),
                        UiNode.NativeSlot(slotId = "look.size"),
                        UiNode.NativeSlot(slotId = "look.stroke")
                    )
                ),
                UiNode.Section(
                    title = "数据与工具",
                    collapsible = true,
                    defaultOpen = true,
                    children = listOf(
                        UiNode.ActionRef(label = "备份与恢复", actionId = "look.backup", controlId = cid("备份与恢复")),
                        UiNode.ActionRef(label = "回收站", actionId = "look.trash", controlId = cid("回收站")),
                        UiNode.ActionRef(label = "运行日志 · 复制给 AI", actionId = "look.logs", controlId = cid("运行日志 · 复制给 AI"))
                    )
                ),
                UiNode.Section(
                    title = "界面与自定义模式",
                    collapsible = true,
                    defaultOpen = true,
                    children = listOf(
                        UiNode.ActionRef(label = "自定义模式 · 自由 UI 编辑（狙击镜）", actionId = "look.custom_mode", controlId = cid("自定义模式 · 自由 UI 编辑（狙击镜）")),
                        UiNode.ActionRef(label = "自定义模式 · 悬浮球", actionId = "look.ui_edit_ball", controlId = cid("自定义模式 · 悬浮球")),
                        UiNode.ActionRef(label = "布局方案", actionId = "look.layout_profiles", controlId = cid("布局方案")),
                        UiNode.ActionRef(label = "界面自定义数据 · 复制 JSON（发给 AI）", actionId = "look.ui_json_export", controlId = cid("界面自定义数据 · 复制 JSON（发给 AI）")),
                        UiNode.ActionRef(label = "界面自定义数据 · 导入 JSON", actionId = "look.ui_json_import", controlId = cid("界面自定义数据 · 导入 JSON")),
                        UiNode.ActionRef(label = "清空全部界面自定义", actionId = "look.ui_edit_clear", controlId = cid("清空全部界面自定义"), style = "danger"),
                        UiNode.ActionRef(label = "实验室 · 原型 / 效果预览", actionId = "look.lab", controlId = cid("实验室 · 原型 / 效果预览"))
                    )
                )
            )
        )
    )

    val actionIds: List<String> = listOf(
        "look.theme", "look.theme_mix", "look.folder_button", "look.custom_style",
        "look.backup", "look.trash", "look.logs", "look.custom_mode",
        "look.ui_edit_ball", "look.layout_profiles", "look.ui_json_export",
        "look.ui_json_import", "look.ui_edit_clear", "look.lab"
    )
}

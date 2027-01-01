package com.sideroca.shinian.ui

import com.sideroca.shinian.core.ui.UiMotionSpec
import com.sideroca.shinian.core.ui.UiNode
import com.sideroca.shinian.core.ui.UiPageSpec
import com.sideroca.shinian.core.ui.UiShapeStyle
import com.sideroca.shinian.core.ui.UiTextStyle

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
        meta = mapOf("hostChrome" to "look.topbar,look.search"),
        enterMotion = UiMotionSpec(type = "fade", durationMs = 160),
        root = UiNode.Column(
            children = listOf(
                UiNode.Section(
                    id = "look.section.bg",
                    title = "背景与声音",
                    collapsible = true,
                    defaultOpen = true,
                    controlId = "look.section.bg",
                    children = listOf(
                        lookBarNode(),
                        settingsBgNode(),
                        wallPanNode(),
                        homeAmbientNode(),
                        audioLinkNode()
                    )
                ),
                UiNode.Section(
                    id = "look.section.theme",
                    title = "主题与样式",
                    collapsible = true,
                    defaultOpen = true,
                    controlId = "look.section.theme",
                    children = listOf(
                        UiNode.ActionRef(label = "配色主题 · 64 套", actionId = "look.theme", controlId = cid("配色主题 · 64 套")),
                        UiNode.ActionRef(label = "主题与 UI · 配色 / 各页面按钮 / 自定义", actionId = "look.theme_mix", controlId = cid("主题与 UI · 配色 / 各页面按钮 / 自定义")),
                        UiNode.ActionRef(label = "文件夹按钮 · 形状 / 大小 / 颜色", actionId = "look.folder_button", controlId = cid("文件夹按钮 · 形状 / 大小 / 颜色")),
                        UiNode.ActionRef(label = "自定义外观 · 光标 / 音效 / 黑洞配色 / 卡片翻转", actionId = "look.custom_style", controlId = cid("自定义外观 · 光标 / 音效 / 黑洞配色 / 卡片翻转")),
                        UiNode.ActionRef(label = "正文字体", actionId = "look.font", controlId = cid("正文字体")),
                        UiNode.Slider(
                            label = "笔记默认字号", actionId = "look.note_font_size",
                            controlId = cid("笔记默认字号"), min = 12, max = 24,
                            value = runCatching { com.sideroca.shinian.Settings.noteFontSize().toInt() }.getOrDefault(15),
                            unit = "sp", desc = "只影响正文默认字号，单篇 A+/A- 不受影响"
                        ),
                        UiNode.Slider(
                            label = "正文笔画粗细", actionId = "look.body_stroke",
                            controlId = cid("正文笔画粗细"), min = 0, max = 8,
                            value = runCatching { com.sideroca.shinian.Settings.bodyStroke() }.getOrDefault(0),
                            unit = "%", desc = "0% 原样；2–4% 轻微重墨"
                        )
                    )
                ),
                UiNode.Section(
                    id = "look.section.data",
                    title = "数据与工具",
                    collapsible = true,
                    defaultOpen = true,
                    controlId = "look.section.data",
                    children = listOf(
                        UiNode.ActionRef(label = "备份与恢复", actionId = "look.backup", controlId = cid("备份与恢复")),
                        UiNode.ActionRef(label = "回收站", actionId = "look.trash", controlId = cid("回收站")),
                        UiNode.ActionRef(label = "运行日志 · 复制给 AI", actionId = "look.logs", controlId = cid("运行日志 · 复制给 AI"))
                    )
                ),
                UiNode.Section(
                    id = "look.section.custom",
                    title = "界面与自定义模式",
                    collapsible = true,
                    defaultOpen = true,
                    controlId = "look.section.custom",
                    children = listOf(
                        UiNode.ActionRef(label = "界面文字 / 卡片结构总入口（PageSpec 编辑）", actionId = "look.ui_page_spec", controlId = cid("界面文字 / 卡片结构总入口")),
                        UiNode.ActionRef(label = "自定义模式 · 自由 UI 编辑（狙击镜）", actionId = "look.custom_mode", controlId = cid("自定义模式 · 自由 UI 编辑（狙击镜）")),
                        UiNode.ActionRef(label = "自定义模式 · 悬浮球", actionId = "look.ui_edit_ball", controlId = cid("自定义模式 · 悬浮球")),
                        UiNode.ActionRef(label = "布局方案", actionId = "look.layout_profiles", controlId = cid("布局方案")),
                        UiNode.ActionRef(label = "界面自定义数据 · 复制 JSON（发给 AI）", actionId = "look.ui_json_export", controlId = cid("界面自定义数据 · 复制 JSON（发给 AI）")),
                        UiNode.ActionRef(label = "界面自定义数据 · 导入 JSON", actionId = "look.ui_json_import", controlId = cid("界面自定义数据 · 导入 JSON")),
                        UiNode.ActionRef(label = "恢复默认界面 / 主题", actionId = "look.ui_edit_clear", controlId = cid("清空全部界面自定义"), style = "danger"),
                        UiNode.ActionRef(label = "实验室 · 原型 / 效果预览", actionId = "look.lab", controlId = cid("实验室 · 原型 / 效果预览"))
                    )
                )
            )
        )
    )

    /**
     * 设置页背景区从 NativeSlot 迁到 PageSpec 节点后的默认结构：
     * 气泡按钮（ActionRef style=pill/dangerEntry）+ 两个复选框（Switch）+ 文本（Text）都带稳定 controlId，
     * 可通过 UiPack.overrides 改 shapeStyle/textStyle/可见性/命中区；动态选中态与状态文案由 LookActivity 的
     * UiActionRegistry 状态提供，旧 UiPack 里仍写 NativeSlot look.settings_bg 时走 slotProvider 原生兜底。
     */
    fun settingsBgNode(): UiNode = UiNode.Styled(
        id = "look.settings_bg.group",
        controlId = "look.settings_bg.surface",
        shapeStyle = UiShapeStyle(paddingVerticalDp = 12f),
        children = listOf(
            UiNode.Text(
                id = "look.settings_bg.title",
                controlId = "look.settings_bg.title",
                text = "设置页背景",
                style = "body",
                textStyle = UiTextStyle(fontSizeSp = 14f, fontWeight = 600)
            ),
            UiNode.Switch(
                id = "look.settings_bg.follow",
                label = "跟随首页壁纸",
                actionId = "look.settings_bg.follow",
                controlId = "look.settings_bg.follow",
                checked = false
            ),
            UiNode.Switch(
                id = "look.settings_bg.custom",
                label = "使用设置页自定义壁纸",
                actionId = "look.settings_bg.custom",
                controlId = "look.settings_bg.custom",
                checked = false
            ),
            UiNode.ActionRef(
                id = "look.settings_bg.choose",
                label = "选择 / 更换设置页自定义壁纸…",
                actionId = "look.settings_bg.choose",
                controlId = "look.settings_bg.choose",
                style = "pill"
            ),
            UiNode.Text(
                id = "look.settings_bg.status",
                controlId = "look.settings_bg.status",
                text = "当前：主题纸色",
                style = "hint",
                textStyle = UiTextStyle(fontSizeSp = 12f)
            ),
            UiNode.ActionRef(
                id = "look.settings_bg.clear",
                label = "清除设置页自定义壁纸",
                actionId = "look.settings_bg.clear",
                controlId = "look.settings_bg.clear",
                style = "dangerEntry"
            ),
            UiNode.Text(
                id = "look.settings_bg.panel_title",
                controlId = "look.settings_bg.panel_title",
                text = "操作面板壁纸（底部操作按钮背景）",
                style = "body",
                textStyle = UiTextStyle(fontSizeSp = 13.5f)
            ),
            UiNode.ActionRef(
                id = "look.settings_bg.panel_choose",
                label = "选择 / 更换操作面板壁纸…（手动缩放截取）",
                actionId = "look.settings_bg.panel_choose",
                controlId = "look.settings_bg.panel_choose",
                style = "pill"
            ),
            UiNode.ActionRef(
                id = "look.settings_bg.panel_clear",
                label = "清除操作面板壁纸",
                actionId = "look.settings_bg.panel_clear",
                controlId = "look.settings_bg.panel_clear",
                style = "dangerEntry"
            )
        )
    )

    /** 设置页顶部 LookBar（原生壁纸/遮罩/卡片浓度控件）的 PageSpec 外壳：稳定 controlId + NativeSlot 内容。 */
    fun lookBarNode(): UiNode = UiNode.Styled(
        id = "look.lookbar.frame",
        controlId = "look.lookbar",
        children = listOf(
            UiNode.NativeSlot(id = "look.lookbar.view", slotId = "look.lookbar.view", kind = "view")
        )
    )

    fun wallPanNode(): UiNode = UiNode.ActionRef(
        id = "look.wall_pan",
        label = "壁纸边缘平移（点此调整）",
        actionId = "look.wall_pan",
        controlId = "look.wall_pan",
        style = "entry"
    )

    fun homeAmbientNode(): UiNode = UiNode.ActionRef(
        id = "look.home_ambient",
        label = "首页氛围音乐（当前页）…",
        actionId = "look.home_ambient",
        controlId = "look.home_ambient",
        style = "entry"
    )

    fun audioLinkNode(): UiNode = UiNode.ActionRef(
        id = "look.audio_link",
        label = "首页声音按钮连线 · 粗细 / 图片 / 参数…",
        actionId = "look.audio_link",
        controlId = "look.audio_link",
        style = "entry"
    )

    /**
     * 旧 UiPack.pages.look 兼容迁移（加载时执行，不改磁盘原文）：
     * 把已 PageSpec 化的 NativeSlot（settings_bg / wall_pan / home_ambient / audio_link）
     * 原地替换成新节点，其余节点/顺序/Tab 结构原样保留；look.lookbar 仍保留 NativeSlot。
     */
    fun migrateLegacy(spec: UiPageSpec): UiPageSpec {
        val replacements = mapOf(
            "look.lookbar" to lookBarNode(),
            "look.settings_bg" to settingsBgNode(),
            "look.wall_pan" to wallPanNode(),
            "look.home_ambient" to homeAmbientNode(),
            "look.audio_link" to audioLinkNode()
        )
        if (replacements.keys.none { com.sideroca.shinian.core.ui.UiPageSpecMigrations.hasNativeSlot(spec, it) }) {
            return spec
        }
        return com.sideroca.shinian.core.ui.UiPageSpecMigrations.replaceNativeSlot(spec, replacements)
    }

    val actionIds: List<String> = listOf(
        "look.settings_bg.follow", "look.settings_bg.custom", "look.settings_bg.choose",
        "look.settings_bg.clear", "look.settings_bg.panel_choose", "look.settings_bg.panel_clear",
        "look.wall_pan", "look.home_ambient", "look.audio_link",
        "look.theme", "look.theme_mix", "look.folder_button", "look.custom_style",
        "look.font", "look.note_font_size", "look.body_stroke",
        "look.backup", "look.trash", "look.logs", "look.custom_mode",
        "look.ui_page_spec", "look.ui_edit_ball", "look.layout_profiles", "look.ui_json_export",
        "look.ui_json_import", "look.ui_edit_clear", "look.lab"
    )
}

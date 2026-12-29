package com.sideroca.shinian.ui

import com.sideroca.shinian.core.ui.UiMotionSpec
import com.sideroca.shinian.core.ui.UiNode
import com.sideroca.shinian.core.ui.UiPageSpec
import com.sideroca.shinian.core.ui.UiTabSpec

/** 主题混搭页默认 PageSpec（可被 UiPack.pages["theme_mix"] 覆盖标签顺序/高级入口）。 */
object ThemeMixPageSpec {
    val actionIds = listOf("theme.advanced")
    fun default(): UiPageSpec = UiPageSpec(
        pageId = "theme_mix",
        title = "主题混搭",
        enterMotion = UiMotionSpec(type = "fade", durationMs = 160),
        root = UiNode.Column(
            spacingDp = 0f, paddingDp = 0f,
            children = listOf(
                UiNode.Tabs(
                    defaultTab = 0,
                    tabs = listOf(
                        UiTabSpec("theme", "配色", listOf(UiNode.NativeSlot(slotId = "theme.colors"))),
                        UiTabSpec("home", "首页", listOf(UiNode.NativeSlot(slotId = "theme.home"))),
                        UiTabSpec("note", "笔记", listOf(UiNode.NativeSlot(slotId = "theme.note"))),
                        UiTabSpec("look", "设置页", listOf(UiNode.NativeSlot(slotId = "theme.look"))),
                        UiTabSpec("canvas", "无限画布", listOf(UiNode.NativeSlot(slotId = "theme.canvas")))
                    )
                ),
                UiNode.ActionRef(
                    label = "高级编辑 / 模板图 / ZIP 包 / AI 数据包",
                    actionId = "theme.advanced",
                    controlId = "theme.entry.advanced",
                    style = "button"
                )
            )
        )
    )
}

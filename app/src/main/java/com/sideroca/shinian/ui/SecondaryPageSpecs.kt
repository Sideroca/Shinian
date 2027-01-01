package com.sideroca.shinian.ui

import com.sideroca.shinian.core.ui.UiMotionSpec
import com.sideroca.shinian.core.ui.UiNode
import com.sideroca.shinian.core.ui.UiPageSpec

/** 实验室页默认 PageSpec（可被 UiPack.pages["lab"] 覆盖）。 */
object LabPageSpec {
    val actionIds = listOf("lab.entry.0", "lab.entry.1", "lab.entry.2", "lab.entry.3", "lab.entry.4", "lab.entry.5", "lab.entry.6")
    fun default(): UiPageSpec {
        val labs = listOf(
            Triple("版式预览 · 曲面实验", "内容 → 几何 → 排版 → 曲面渲染链路预览", "lab.entry.0"),
            Triple("发光实验室 · 正文效果预览", "正文发光/描边等效果实验", "lab.entry.1"),
            Triple("可读性实验室 · 壁纸文字自适应（四方案）", "壁纸背景上的文字可读性方案实验", "lab.entry.2"),
            Triple("试验田 · 物理实验", "物理交互实验", "lab.entry.3"),
            Triple("∞ 盒子阵列 · 莱茵档案盒原型", "∞ 盒子阵列 P2 隔离原型", "lab.entry.4"),
            Triple("M14 黑洞视频皮肤原型", "M14 视频动态黑洞皮肤隔离原型", "lab.entry.5"),
            Triple("v3 排版原型 · 左右段/回车/媒体", "纯 JVM 新架构原型试玩：点区域、回车、段中插媒体、面积/重叠", "lab.entry.6")
        )
        val children = ArrayList<UiNode>()
        children.add(UiNode.Text(text = "实验室", style = "title"))
        children.add(UiNode.Text(text = "原型、实验和预览页面集中放在这里；设置页不再从上到下铺一堆实验入口。", style = "subtitle"))
        labs.forEach { (title, desc, id) ->
            children.add(UiNode.ActionRef(label = title, desc = desc, actionId = id, controlId = id, style = "card"))
        }
        return UiPageSpec(
            pageId = "lab", title = "实验室",
            root = UiNode.Column(children = children, spacingDp = 10f, paddingDp = 16f),
            enterMotion = UiMotionSpec(type = "fadeScale", durationMs = 200)
        )
    }
}

/** 自定义主题总入口默认 PageSpec（可被 UiPack.pages["custom_home"] 覆盖）。 */
object CustomHomePageSpec {
    val actionIds = listOf(
        "custom.edit", "custom.page_spec", "custom.template",
        "custom.pack", "custom.ai", "custom.scheme.save", "custom.scheme.manage", "custom.reset"
    )
    fun default(): UiPageSpec = UiPageSpec(
        pageId = "custom_home",
        title = "自定义主题",
        enterMotion = UiMotionSpec(type = "fadeScale", durationMs = 200),
        root = UiNode.Column(
            spacingDp = 10f, paddingDp = 16f,
            children = listOf(
                UiNode.Text(text = "自定义主题", style = "title"),
                UiNode.Text(text = "把软件当橡皮泥：改按钮外观/位置/命中区、拆掉重放、换主题包；运行时生效，不用重新打包。", style = "subtitle"),
                UiNode.ActionRef(
                    label = "逐控件编辑（实时预览）",
                    desc = "页面真实截图 + 热点框选；点哪个改哪个，外观与命中区分开调",
                    actionId = "custom.edit", controlId = "custom.entry.edit", style = "card"
                ),
                UiNode.ActionRef(
                    label = "页面结构 / 界面文字总入口",
                    desc = "改设置页/卡片/弹窗等 PageSpec 页面的文字、重排分组/折叠/标签页、校验与预览；覆盖任意按钮文案",
                    actionId = "custom.page_spec", controlId = "custom.entry.page_spec", style = "card"
                ),
                UiNode.Text(text = "批量修改 · 三种方式", style = "subtitle"),
                UiNode.ActionRef(
                    label = "A · 模板图批量",
                    desc = "导出带短码格子的模板图 → 往内容区贴图 → 导回；不裁剪不强制形状，空白格跳过",
                    actionId = "custom.template", controlId = "custom.entry.template", style = "card"
                ),
                UiNode.ActionRef(
                    label = "B · 包导入导出（ZIP / JSON）",
                    desc = "整包导入导出 pack.zip / pack.json；素材、布局、命中区、拆装一起走，可撤销",
                    actionId = "custom.pack", controlId = "custom.entry.pack", style = "card"
                ),
                UiNode.ActionRef(
                    label = "C · AI 控件目录 / 数据包",
                    desc = "导出给 AI 的控件目录与数据包说明 → AI 写 pack.json → 导入；支持查看/导出说明",
                    actionId = "custom.ai", controlId = "custom.entry.ai", style = "card"
                ),
                UiNode.Text(text = "界面方案 · 多套并存", style = "subtitle"),
                UiNode.ActionRef(
                    label = "保存当前界面为方案…",
                    desc = "把当前覆盖/页面结构/主题/壁纸/音频存成命名方案，可随时切回或对比不同风格",
                    actionId = "custom.scheme.save", controlId = "custom.entry.scheme_save", style = "card"
                ),
                UiNode.ActionRef(
                    label = "界面方案（切换 / 重命名 / 删除）…",
                    desc = "应用方案前会自动备份当前状态，可用“撤销上一步”找回",
                    actionId = "custom.scheme.manage", controlId = "custom.entry.scheme_manage", style = "card"
                ),
                UiNode.ActionRef(
                    label = "一键恢复初始界面（清空所有自定义 / AI 导入）",
                    desc = "可先选恢复全部 / 首页 / 笔记 / 无限画布 / 设置页",
                    actionId = "custom.reset", controlId = "custom.entry.reset", style = "danger"
                )
            )
        )
    )
}

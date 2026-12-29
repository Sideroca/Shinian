package com.sideroca.shinian.ui

import android.content.Intent
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.appcompat.app.AppCompatActivity
import com.sideroca.shinian.R
import com.sideroca.shinian.Settings
import com.sideroca.shinian.Themes
import com.sideroca.shinian.core.ui.UiActionRegistry
import com.sideroca.shinian.core.ui.UiMotionSpec
import com.sideroca.shinian.core.ui.UiNode
import com.sideroca.shinian.core.ui.UiPageSpec
import com.sideroca.shinian.core.ui.UiRenderEnvironment

/** 「自定义主题」总入口：PageSpec 驱动，逐控件编辑 + 页面结构 + A/B/C 批量 + 恢复默认。 */
class UiCustomHomeActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        Themes.applyTheme(this)
        super.onCreate(savedInstanceState)
        Settings.init(this)
        val actions = UiActionRegistry()
        fun openMode(id: String, mode: String) {
            actions.register(id) {
                startActivity(Intent(this, UiEditorActivity::class.java).putExtra("mode", mode))
                true
            }
        }
        openMode("custom.edit", "edit")
        openMode("custom.template", "template")
        openMode("custom.pack", "pack")
        openMode("custom.ai", "ai")
        actions.register("custom.page_spec") {
            startActivity(Intent(this, UiPageSpecEditorActivity::class.java))
            true
        }
        actions.register("custom.reset") {
            UiResetDialog.show(this)
            true
        }
        val children = listOf(
            UiNode.Text(text = "自定义主题", style = "title"),
            UiNode.Text(text = "把软件当橡皮泥：改按钮外观/位置/命中区、拆掉重放、换主题包；运行时生效，不用重新打包。", style = "subtitle"),
            UiNode.ActionRef(
                label = "逐控件编辑（实时预览）",
                desc = "页面真实截图 + 热点框选；点哪个改哪个，外观与命中区分开调",
                actionId = "custom.edit", controlId = "custom.entry.edit", style = "card"
            ),
            UiNode.ActionRef(
                label = "页面结构编辑器（设置页层级）",
                desc = "重排分组/折叠/标签页、校验 PageSpec、预览布局；写进 UiPack.pages.look",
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
            UiNode.ActionRef(
                label = "一键恢复初始界面（清空所有自定义 / AI 导入）",
                desc = "可先选恢复全部 / 首页 / 笔记 / 无限画布 / 设置页",
                actionId = "custom.reset", controlId = "custom.entry.reset", style = "danger"
            )
        )
        val spec = UiPageSpec(
            pageId = "custom_home",
            title = "自定义主题",
            root = UiNode.Column(children = children, spacingDp = 10f, paddingDp = 16f),
            enterMotion = UiMotionSpec(type = "fadeScale", durationMs = 200)
        )
        val scroll = ScrollView(this)
        val content = UiAndroidPageBackend(
            this, shinianUiThemeTokens(),
            controlTag = { v, id -> UiControlTags.tag(v, id) },
            controlDiscovered = { id, label ->
                UiControlRuntime.discoverControl(
                    this, "custom_home",
                    com.sideroca.shinian.core.ui.UiControlDescriptor(controlId = id, displayName = label, page = "custom_home")
                )
            }
        ).render(spec, UiRenderEnvironment(actions))
        scroll.addView(content, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))
        scroll.setBackgroundColor(Settings.paperColor("note"))
        setContentView(scroll)
        try {
            UiControlRuntime.applyPage(this, content, "custom_home")
            UiHitOverlay.install(scroll, "custom_home", actions)
            scroll.post { try { UiControlRuntime.applyPage(this, content, "custom_home") } catch (_: Throwable) {} }
        } catch (_: Throwable) {}
    }
}

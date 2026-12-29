package com.sideroca.shinian

import android.content.Intent
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.appcompat.app.AppCompatActivity
import com.sideroca.shinian.core.ui.UiActionRegistry
import com.sideroca.shinian.core.ui.UiMotionSpec
import com.sideroca.shinian.core.ui.UiNode
import com.sideroca.shinian.core.ui.UiPageSpec
import com.sideroca.shinian.core.ui.UiRenderEnvironment
import com.sideroca.shinian.ui.UiAndroidPageBackend
import com.sideroca.shinian.ui.UiControlRuntime
import com.sideroca.shinian.ui.shinianUiThemeTokens

/**
 * 实验室总入口：也走 PageSpec 数据（Column + ActionRef），
 * 不再每个实验页在 Activity 里手写一行卡片；以后 AI 也能重排实验室层级。
 */
class LabActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        Themes.applyTheme(this)
        super.onCreate(savedInstanceState)
        Settings.init(this)
        val actions = UiActionRegistry()
        val labs = listOf(
            Triple("版式预览 · 曲面实验", "内容 → 几何 → 排版 → 曲面渲染链路预览", LayoutPreviewActivity::class.java),
            Triple("发光实验室 · 正文效果预览", "正文发光/描边等效果实验", GlowLabActivity::class.java),
            Triple("可读性实验室 · 壁纸文字自适应（四方案）", "壁纸背景上的文字可读性方案实验", ReadabilityLabActivity::class.java),
            Triple("试验田 · 物理实验", "物理交互实验", ExperimentActivity::class.java),
            Triple("∞ 盒子阵列 · 莱茵档案盒原型", "∞ 盒子阵列 P2 隔离原型", com.sideroca.shinian.infinity.InfinityProtoActivity::class.java),
            Triple("M14 黑洞视频皮肤原型", "M14 视频动态黑洞皮肤隔离原型", HoleVideoProtoActivity::class.java)
        )
        val nodes = ArrayList<UiNode>()
        nodes.add(UiNode.Text(text = "实验室", style = "title"))
        nodes.add(UiNode.Text(text = "原型、实验和预览页面集中放在这里；设置页不再从上到下铺一堆实验入口。", style = "subtitle"))
        labs.forEachIndexed { i, (title, desc, cls) ->
            val id = "lab.entry.$i"
            actions.register(id) { startActivity(Intent(this, cls)); true }
            nodes.add(UiNode.ActionRef(
                label = title, desc = desc, actionId = id,
                controlId = id, style = "card"
            ))
        }
        val spec = UiPageSpec(
            pageId = "lab",
            title = "实验室",
            root = UiNode.Column(children = nodes, spacingDp = 10f, paddingDp = 16f),
            enterMotion = UiMotionSpec(type = "fadeScale", durationMs = 200)
        )
        val scroll = ScrollView(this)
        val content = UiAndroidPageBackend(
            this, shinianUiThemeTokens(),
            controlTag = { v, id -> com.sideroca.shinian.ui.UiControlTags.tag(v, id) },
            controlDiscovered = { id, label ->
                UiControlRuntime.discoverControl(
                    this, "lab",
                    com.sideroca.shinian.core.ui.UiControlDescriptor(controlId = id, displayName = label, page = "lab")
                )
            }
        ).render(spec, UiRenderEnvironment(actions))
        scroll.addView(content, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))
        scroll.setBackgroundColor(Themes.color(this, R.attr.cBg))
        setContentView(scroll)
        try {
            UiControlRuntime.applyPage(this, content, "lab")
            com.sideroca.shinian.ui.UiHitOverlay.install(scroll, "lab", actions)
            scroll.post { try { UiControlRuntime.applyPage(this, content, "lab") } catch (_: Throwable) {} }
        } catch (_: Throwable) {}
    }
}

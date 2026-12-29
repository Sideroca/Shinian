package com.sideroca.shinian

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

/** 实验室总入口：设置页只保留一个「实验室」按钮，进来再看所有实验/原型页面。 */
class LabActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        Themes.applyTheme(this)
        super.onCreate(savedInstanceState)
        Settings.init(this)
        val scroll = ScrollView(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18f), dp(22f), dp(18f), dp(40f))
            setBackgroundColor(Settings.paperColor("note"))
        }
        scroll.addView(root)
        root.addView(TextView(this).apply {
            text = "实验室"
            textSize = 22f
            setTextColor(Themes.color(this@LabActivity, R.attr.cInk))
            typeface = android.graphics.Typeface.create("serif", android.graphics.Typeface.BOLD)
        })
        root.addView(TextView(this).apply {
            text = "原型、实验和预览页面集中放在这里；设置页不再从上到下铺一堆实验入口。"
            textSize = 13f
            setTextColor(Themes.color(this@LabActivity, R.attr.cSub))
            setPadding(0, dp(8f), 0, dp(14f))
        })

        addLab(root, "版式预览 · 曲面实验", "内容 → 几何 → 排版 → 曲面渲染链路预览", LayoutPreviewActivity::class.java)
        addLab(root, "发光实验室 · 正文效果预览", "正文发光/描边等效果实验", GlowLabActivity::class.java)
        addLab(root, "可读性实验室 · 壁纸文字自适应（四方案）", "壁纸背景上的文字可读性方案实验", ReadabilityLabActivity::class.java)
        addLab(root, "试验田 · 物理实验", "物理交互实验", ExperimentActivity::class.java)
        addLab(root, "∞ 盒子阵列 · 莱茵档案盒原型", "∞ 盒子阵列 P2 隔离原型", com.sideroca.shinian.infinity.InfinityProtoActivity::class.java)
        addLab(root, "M14 黑洞视频皮肤原型", "M14 视频动态黑洞皮肤隔离原型", HoleVideoProtoActivity::class.java)
        setContentView(scroll)
    }

    private fun addLab(root: LinearLayout, title: String, desc: String, cls: Class<*>) {
        root.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14f), dp(12f), dp(14f), dp(12f))
            setBackgroundColor(Color.argb(20, 0, 0, 0))
            isClickable = true
            setOnClickListener { startActivity(Intent(this@LabActivity, cls)) }
            addView(TextView(this@LabActivity).apply {
                text = title
                textSize = 16f
                setTextColor(Themes.color(this@LabActivity, R.attr.cAccent))
                typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            })
            addView(TextView(this@LabActivity).apply {
                text = desc
                textSize = 12f
                setTextColor(Themes.color(this@LabActivity, R.attr.cSub))
                setPadding(0, dp(4f), 0, 0)
            })
        }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(10f) })
    }

    private fun dp(v: Float): Int = (v * resources.displayMetrics.density).toInt()
}

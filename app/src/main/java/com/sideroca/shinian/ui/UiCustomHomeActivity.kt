package com.sideroca.shinian.ui

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.sideroca.shinian.R
import com.sideroca.shinian.Settings
import com.sideroca.shinian.Themes

/** 「自定义主题」入口：先一个入口，进来再分成逐控件编辑 + A/B/C 三种批量方式。 */
class UiCustomHomeActivity : AppCompatActivity() {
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
            text = "自定义主题"
            textSize = 22f
            setTextColor(Themes.color(this@UiCustomHomeActivity, R.attr.cInk))
            typeface = android.graphics.Typeface.create("serif", android.graphics.Typeface.BOLD)
        })
        root.addView(TextView(this).apply {
            text = "把软件当橡皮泥：改按钮外观/位置/命中区、拆掉重放、换主题包；运行时生效，不用重新打包。"
            textSize = 13f
            setTextColor(Themes.color(this@UiCustomHomeActivity, R.attr.cSub))
            setPadding(0, dp(8f), 0, dp(16f))
        })

        root.addView(bigCard(
            "逐控件编辑（实时预览）",
            "页面真实截图 + 热点框选；点哪个改哪个，外观与命中区分开调",
            "edit"
        ))
        root.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14f), dp(12f), dp(14f), dp(12f))
            setBackgroundColor(Color.argb(20, 0, 0, 0))
            isClickable = true
            setOnClickListener {
                startActivity(Intent(this@UiCustomHomeActivity, UiPageSpecEditorActivity::class.java))
            }
            addView(TextView(this@UiCustomHomeActivity).apply {
                text = "页面结构编辑器（设置页层级）"
                textSize = 16f
                setTextColor(Themes.color(this@UiCustomHomeActivity, R.attr.cInk))
                typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            })
            addView(TextView(this@UiCustomHomeActivity).apply {
                text = "重排分组/折叠/标签页、校验 PageSpec、预览布局；写进 UiPack.pages.look"
                textSize = 12f
                setTextColor(Themes.color(this@UiCustomHomeActivity, R.attr.cSub))
                setPadding(0, dp(5f), 0, 0)
            })
        }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(9f) })
        root.addView(section("批量修改 · 三种方式"))
        root.addView(bigCard(
            "A · 模板图批量",
            "导出带短码格子的模板图 → 往内容区贴图 → 导回；不裁剪不强制形状，空白格跳过",
            "template"
        ))
        root.addView(bigCard(
            "B · 包导入导出（ZIP / JSON）",
            "整包导入导出 pack.zip / pack.json；素材、布局、命中区、拆装一起走，可撤销",
            "pack"
        ))
        root.addView(bigCard(
            "C · AI 控件目录 / 数据包",
            "导出给 AI 的控件目录与数据包说明 → AI 写 pack.json → 导入；支持查看/导出说明",
            "ai"
        ))
        root.addView(TextView(this).apply {
            text = "一键恢复初始界面（清空所有自定义 / AI 导入）"
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(Themes.color(this@UiCustomHomeActivity, R.attr.cRed))
            setPadding(dp(12f), dp(14f), dp(12f), dp(14f))
            setBackgroundColor(Color.argb(18, 0, 0, 0))
            isClickable = true
            setOnClickListener { confirmResetDefault() }
        }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(24f) })
        setContentView(scroll)
    }

    private fun confirmResetDefault() {
        UiResetDialog.show(this)
    }

    private fun section(t: String): TextView = TextView(this).apply {
        text = t
        textSize = 12.5f
        setTextColor(Themes.color(this@UiCustomHomeActivity, R.attr.cSub))
        setPadding(0, dp(18f), 0, dp(6f))
    }

    private fun bigCard(title: String, desc: String, mode: String): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14f), dp(12f), dp(14f), dp(12f))
            setBackgroundColor(Color.argb(20, 0, 0, 0))
            isClickable = true
            setOnClickListener {
                startActivity(Intent(this@UiCustomHomeActivity, UiEditorActivity::class.java).putExtra("mode", mode))
            }
            addView(TextView(this@UiCustomHomeActivity).apply {
                text = title
                textSize = 16f
                gravity = Gravity.CENTER_VERTICAL
                setTextColor(Themes.color(this@UiCustomHomeActivity, R.attr.cInk))
                typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            })
            addView(TextView(this@UiCustomHomeActivity).apply {
                text = desc
                textSize = 12f
                setTextColor(Themes.color(this@UiCustomHomeActivity, R.attr.cSub))
                setPadding(0, dp(5f), 0, 0)
            })
        }.also { v ->
            v.layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(9f) }
        }

    private fun dp(v: Float): Int = (v * resources.displayMetrics.density).toInt()
}

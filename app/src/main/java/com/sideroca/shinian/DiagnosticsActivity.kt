package com.sideroca.shinian

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

/**
 * 运行监测：录制 8 秒真实窗口帧 + 事件，打包导出。
 * 入口：首页左上角版本号长按 → 运行监测。
 */
class DiagnosticsActivity : AppCompatActivity() {

    private val d by lazy { resources.displayMetrics.density }
    private fun dp(v: Float) = (v * d).toInt()
    private lateinit var status: TextView
    private lateinit var preview: ImageView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Settings.init(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Settings.paperColor("page"))
            setPadding(dp(20f), dp(16f), dp(20f), dp(28f))
        }

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        bar.addView(
            TextView(this).apply {
                text = "运行监测"
                textSize = 20f
                typeface = android.graphics.Typeface.create("serif", android.graphics.Typeface.BOLD)
                setTextColor(ContextCompat.getColor(this@DiagnosticsActivity, R.color.ink))
            },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        bar.addView(btn("返回") { finish() })
        root.addView(bar)

        root.addView(
            TextView(this).apply {
                text = "录制时只在本机保存：8fps 的真实窗口帧 + 触摸/生命周期/画布状态。" +
                    "不上传、不联网。\n\n" +
                    "复现步骤建议：\n" +
                    "1. 点「开始录制 12 秒」，会立刻回到首页；\n" +
                    "2. 打开一篇笔记 → 返回 → 立刻滑动；\n" +
                    "3. 或者删除一张笔记/文件夹 → 立刻滑动；\n" +
                    "4. 等 12 秒结束，回到这里点「导出诊断包」。"
                textSize = 12f
                setTextColor(ContextCompat.getColor(this@DiagnosticsActivity, R.color.sub))
                setLineSpacing(dp(2f).toFloat(), 1f)
                setPadding(0, dp(14f), 0, dp(12f))
            }
        )

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        row.addView(btn("开始录制 12 秒") {
            Diagnostics.start(this, 12, 8, 900L)
            finish()
        })
        row.addView(btn("导出诊断包") { Diagnostics.shareLast(this) })
        root.addView(row)

        val row2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8f), 0, 0)
        }
        row2.addView(btn("复制诊断文本") {
            val cm = getSystemService(android.content.Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("shinian-diag", Diagnostics.dump()))
            Toast.makeText(this, "已复制", Toast.LENGTH_SHORT).show()
        })
        row2.addView(btn("查看运行日志") {
            startActivity(Intent(this, LogActivity::class.java))
        })
        root.addView(row2)

        status = TextView(this).apply {
            textSize = 11f
            typeface = android.graphics.Typeface.MONOSPACE
            setTextColor(ContextCompat.getColor(this@DiagnosticsActivity, R.color.sub))
            setPadding(0, dp(16f), 0, dp(6f))
        }
        root.addView(status)

        preview = ImageView(this).apply {
            adjustViewBounds = true
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(0, dp(4f), 0, dp(8f))
        }
        root.addView(
            preview,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )

        val scroll = ScrollView(this)
        scroll.addView(root)
        setContentView(scroll)
    }

    override fun onResume() {
        super.onResume()
        val z = Diagnostics.latestZipFile(this)
        status.text = if (z == null) {
            "还没有诊断包。点「开始录制 12 秒」。"
        } else {
            "上次诊断包：" + z.name + " · " + (z.length() / 1024) + " KB\n" +
                "路径：cache/diag/" + z.name
        }
        preview.setImageBitmap(Diagnostics.lastFrame)
        preview.visibility = if (Diagnostics.lastFrame == null) View.GONE else View.VISIBLE
    }

    private fun btn(t: String, action: () -> Unit): TextView {
        val v = TextView(this).apply {
            text = t
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(ContextCompat.getColor(this@DiagnosticsActivity, R.color.ink))
            background = ContextCompat.getDrawable(this@DiagnosticsActivity, R.drawable.bg_btn_line)
            setPadding(dp(14f), dp(9f), dp(14f), dp(9f))
            isClickable = true
            setOnClickListener { action() }
        }
        Touch.press(v, 0.95f)
        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        lp.marginEnd = dp(8f)
        v.layoutParams = lp
        return v
    }
}

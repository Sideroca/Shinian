package com.sideroca.shinian

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

/**
 * 运行日志窗口：**看得到、复制得走、清得掉**。
 *
 * 入口：首页「备份与恢复」对话框里的「查看运行日志」；
 *      以及崩溃弹窗里的「看全部日志」。
 */
class LogActivity : AppCompatActivity() {

    private lateinit var box: TextView
    private val d by lazy { resources.displayMetrics.density }
    private fun dp(v: Float) = (v * d).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        Themes.applyTheme(this)
        super.onCreate(savedInstanceState)
        Settings.init(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Settings.paperColor("page"))
            setPadding(dp(10f), dp(10f), dp(10f), dp(10f))
        }

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(btn("复制全部") { copyAll() }, lp())
        row.addView(btn("清空") { confirmClear() }, lp())
        row.addView(btn("上次崩溃") { showCrash() }, lp())
        row.addView(btn("返回") { finish() }, lp())
        root.addView(row)

        val row2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row2.addView(btn("运行监测") {
            startActivity(android.content.Intent(this@LogActivity, DiagnosticsActivity::class.java))
        }, lp())
        root.addView(row2)

        // 环境头：粘出去时对方不用再问"你什么版本、什么机器"
        val head = TextView(this).apply {
            text = Logs.header(this@LogActivity)
            textSize = 10f
            setTextColor(Themes.color(this@LogActivity, R.attr.cSub))
            typeface = android.graphics.Typeface.MONOSPACE
            setPadding(dp(4f), dp(8f), dp(4f), dp(8f))
        }
        root.addView(head)

        box = TextView(this).apply {
            textSize = 10f
            setTextColor(Themes.color(this@LogActivity, R.attr.cInk))
            typeface = android.graphics.Typeface.MONOSPACE
            setTextIsSelectable(true)
            setPadding(dp(4f), dp(2f), dp(4f), dp(20f))
        }
        val sv = ScrollView(this).apply { addView(box) }
        root.addView(
            sv,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        )

        setContentView(root)
        refresh()
    }

    private fun lp(): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(0, dp(38f), 1f).apply { marginEnd = dp(6f) }

    private fun btn(label: String, action: () -> Unit): TextView = TextView(this).apply {
        text = label
        textSize = 12f
        gravity = Gravity.CENTER
        setTextColor(Themes.color(this@LogActivity, R.attr.cInk))
        background = ContextCompat.getDrawable(this@LogActivity, R.drawable.bg_btn_line)
        isClickable = true
        setOnClickListener { action() }
        Touch.press(this, 0.95f)
    }

    private fun refresh() {
        box.text = Logs.dumpNewestFirst()
    }

    private fun copyAll() {
        copy(Logs.header(this) + "\n\n" + Logs.dumpNewestFirst(), "日志已复制（" + Logs.count() + " 条）")
    }

    private fun copy(text: String, toast: String) {
        try {
            val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("拾念日志", text))
            Toast.makeText(this, toast, Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Logs.e("LogActivity", e, "复制失败")
            Toast.makeText(this, "复制失败", Toast.LENGTH_SHORT).show()
        }
    }

    private fun confirmClear() {
        AlertDialog.Builder(this)
            .setTitle("清空日志？")
            .setPositiveButton("清空") { _, _ ->
                Logs.clear()
                getSharedPreferences("crash", MODE_PRIVATE).edit().remove("lastLog").remove("last").apply()
                refresh()
            }
            .setNegativeButton("取消", null)
            .show().also { com.sideroca.shinian.ui.UiDialogControls.attach(this@LogActivity, it) }
    }

    private fun showCrash() {
        val txt = Logs.loadCrash(this)
        if (txt.isNullOrEmpty()) {
            Toast.makeText(this, "没有崩溃记录", Toast.LENGTH_SHORT).show()
            return
        }
        val tv = TextView(this).apply {
            text = txt
            textSize = 10f
            typeface = android.graphics.Typeface.MONOSPACE
            setTextIsSelectable(true)
            setPadding(dp(14f), dp(10f), dp(14f), dp(10f))
        }
        val sv = ScrollView(this).apply { addView(tv) }
        AlertDialog.Builder(this)
            .setTitle("上次崩溃现场")
            .setView(sv)
            .setPositiveButton("复制") { _, _ -> copy(txt, "崩溃现场已复制") }
            .setNegativeButton("关闭", null)
            .show().also { com.sideroca.shinian.ui.UiDialogControls.attach(this@LogActivity, it) }
    }
}

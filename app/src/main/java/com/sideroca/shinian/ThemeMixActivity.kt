package com.sideroca.shinian

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.sideroca.shinian.editor.panel.EditorPanelSpecs
import com.sideroca.shinian.editor.ui.SkinStore
import java.io.File

/** 主题混搭：选一套 64 配色作基础，再逐个色槽覆盖 / 给底部工具按钮上传图片。 */
class ThemeMixActivity : AppCompatActivity() {
    private val d by lazy { resources.displayMetrics.density }
    private fun dp(v: Float) = (v * d).toInt()
    private var pendingToolId: String? = null
    private lateinit var body: LinearLayout

    private val pickComponentImage = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        val id = pendingToolId
        pendingToolId = null
        if (uri != null && id != null) {
            try {
                val dir = File(filesDir, "skin_components").apply { mkdirs() }
                val safe = id.replace(Regex("[^A-Za-z0-9._-]"), "_")
                val dest = File(dir, "$safe.png")
                contentResolver.openInputStream(uri)?.use { i -> dest.outputStream().use { o -> i.copyTo(o) } }
                    ?: throw java.io.IOException("read failed")
                val ov = SkinStore.load(this)
                val old = ov.components[id] ?: SkinStore.ComponentSkin()
                val comps = HashMap(ov.components)
                comps[id] = old.copy(normalImage = dest.absolutePath)
                SkinStore.save(this, ov.copy(components = comps))
                buildUi()
                Toast.makeText(this, "已应用按钮图片", Toast.LENGTH_SHORT).show()
            } catch (_: Throwable) {
                Toast.makeText(this, "图片读取失败", Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        Themes.applyTheme(this)
        super.onCreate(savedInstanceState)
        Settings.init(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Themes.color(this@ThemeMixActivity, R.attr.cBg))
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14f), dp(10f), dp(14f), dp(6f))
        }
        top.addView(TextView(this).apply {
            text = "‹ 返回"
            textSize = 15f
            setTextColor(Themes.color(this@ThemeMixActivity, R.attr.cInk))
            setPadding(dp(6f), dp(8f), dp(12f), dp(8f))
            setOnClickListener { finish() }
        })
        top.addView(TextView(this).apply {
            text = "主题混搭"
            textSize = 18f
            setTextColor(Themes.color(this@ThemeMixActivity, R.attr.cInk))
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(top)
        body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18f), dp(6f), dp(18f), dp(40f))
        }
        root.addView(ScrollView(this).apply { addView(body) }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        ))
        setContentView(root)
        buildUi()
    }

    private fun label(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 12f
        setTextColor(Themes.color(this@ThemeMixActivity, R.attr.cSub))
        setPadding(0, dp(12f), 0, dp(4f))
    }

    private fun primaryText(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 14f
        setTextColor(Themes.color(this@ThemeMixActivity, R.attr.cInk))
    }

    private fun buildUi() {
        body.removeAllViews()
        val baseId = Settings.themeId()
        val base = if (baseId.isEmpty()) "拾念默认纸色" else (Themes.byId(this, baseId)?.name ?: baseId)
        body.addView(label("当前基础配色：$base（可在「配色主题 · 64 套」切换）"))
        body.addView(TextView(this).apply {
            text = "64 套配色里的 11 个语义色槽都可以在这里单独覆盖；未覆盖的继续跟随基础配色。修改会保存到本机皮肤覆盖层。"
            textSize = 12.5f
            setTextColor(Themes.color(this@ThemeMixActivity, R.attr.cSub))
        })
        val ov = SkinStore.load(this)
        fun fallback(token: String): Int = when (token) {
            "bg" -> Themes.color(this@ThemeMixActivity, R.attr.cBg)
            "card" -> Themes.color(this@ThemeMixActivity, R.attr.cCard)
            "accent" -> Themes.color(this@ThemeMixActivity, R.attr.cAccent)
            "text" -> Themes.color(this@ThemeMixActivity, R.attr.cInk)
            "subText" -> Themes.color(this@ThemeMixActivity, R.attr.cSub)
            "panelBg" -> Themes.color(this@ThemeMixActivity, R.attr.cPanel)
            "panelText" -> Themes.color(this@ThemeMixActivity, R.attr.cInk)
            "panelSub" -> Themes.color(this@ThemeMixActivity, R.attr.cSub)
            "barBg" -> Themes.color(this@ThemeMixActivity, R.attr.cPanel)
            "barText" -> Themes.color(this@ThemeMixActivity, R.attr.cInk)
            "cardStroke" -> Themes.color(this@ThemeMixActivity, R.attr.cLine)
            else -> 0xFF808080.toInt()
        }
        val tokens = listOf(
            "bg" to "页面底", "card" to "卡片底", "accent" to "强调色", "text" to "正文",
            "subText" to "次要文字", "panelBg" to "面板底", "panelText" to "面板文字",
            "panelSub" to "面板次字", "barBg" to "底栏底", "barText" to "底栏字", "cardStroke" to "描边"
        )
        for ((token, name) in tokens) {
            val override = ov.colors[token]
            val resolved = override ?: try { if (baseId.isNotEmpty()) Settings.themeColor(token, fallback(token)) else fallback(token) } catch (_: Throwable) { fallback(token) }
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(6f), 0, dp(6f))
                isClickable = true
                setOnClickListener { editColor(token, name, resolved) }
            }
            val sw = View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(6f).toFloat()
                    setColor(resolved)
                    setStroke(dp(1f), Themes.color(this@ThemeMixActivity, R.attr.cLine))
                }
            }
            row.addView(sw, LinearLayout.LayoutParams(dp(28f), dp(28f)).apply { marginEnd = dp(10f) })
            row.addView(primaryText("$name · $token"), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(TextView(this).apply {
                text = String.format("#%08X", resolved) + if (override != null) "（已覆盖）" else "（跟随）"
                textSize = 12f
                setTextColor(Themes.color(this@ThemeMixActivity, R.attr.cSub))
            })
            body.addView(row)
        }
        body.addView(TextView(this).apply {
            text = "清空所有色槽覆盖"
            textSize = 13.5f
            gravity = Gravity.CENTER
            setTextColor(Themes.color(this@ThemeMixActivity, R.attr.cRed))
            setPadding(dp(10f), dp(11f), dp(10f), dp(11f))
            background = ContextCompat.getDrawable(this@ThemeMixActivity, R.drawable.bg_btn_line)
            setOnClickListener {
                val cur = SkinStore.load(this@ThemeMixActivity)
                SkinStore.save(this@ThemeMixActivity, cur.copy(colors = emptyMap()))
                buildUi()
            }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10f) })

        body.addView(TextView(this).apply {
            text = "控件级图片 · 底部工具按钮"
            textSize = 15f
            setTextColor(Themes.color(this@ThemeMixActivity, R.attr.cInk))
            setPadding(0, dp(24f), 0, dp(4f))
        })
        body.addView(TextView(this).apply {
            text = "给单个工具按钮上传自己的背景图片（PNG/JPG/动态图取首帧）；未设置的继续用旧版按钮样式。"
            textSize = 12.5f
            setTextColor(Themes.color(this@ThemeMixActivity, R.attr.cSub))
        })
        for (spec in EditorPanelSpecs.defaultTools()) {
            val id = "editor.tool.${spec.id}"
            val cs = ov.components[id]
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(4f), 0, dp(4f))
            }
            row.addView(primaryText("${spec.label} · ${spec.id}"), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            fun smallBtn(label: String, run: () -> Unit) = TextView(this).apply {
                text = label
                textSize = 12f
                gravity = Gravity.CENTER
                setPadding(dp(10f), dp(7f), dp(10f), dp(7f))
                setTextColor(Themes.color(this@ThemeMixActivity, R.attr.cInk))
                background = ContextCompat.getDrawable(this@ThemeMixActivity, R.drawable.bg_btn_line)
                setOnClickListener { run() }
            }
            row.addView(smallBtn(if (cs?.normalImage?.isNotEmpty() == true) "更换" else "上传") {
                pendingToolId = id
                pickComponentImage.launch("image/*")
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(6f) })
            if (cs?.normalImage?.isNotEmpty() == true) {
                row.addView(smallBtn("清除") {
                    val cur = SkinStore.load(this@ThemeMixActivity)
                    val comps = HashMap(cur.components)
                    comps.remove(id)
                    SkinStore.save(this@ThemeMixActivity, cur.copy(components = comps))
                    buildUi()
                }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(6f) })
            }
            body.addView(row)
        }
    }

    private fun editColor(token: String, name: String, current: Int) {
        val input = EditText(this).apply {
            setText(String.format("#%08X", current))
            hint = "#AARRGGBB 或 #RRGGBB"
            textSize = 14f
        }
        AlertDialog.Builder(this)
            .setTitle("覆盖色槽 · $name")
            .setView(input)
            .setPositiveButton("保存") { _, _ ->
                val raw = input.text?.toString()?.trim().orEmpty()
                val color = try {
                    val h = raw.removePrefix("#")
                    val full = if (h.length == 6) "FF$h" else h
                    full.toLong(16).toInt()
                } catch (_: Throwable) { null }
                if (color != null) {
                    val ov = SkinStore.load(this)
                    val m = HashMap(ov.colors)
                    m[token] = color
                    SkinStore.save(this, ov.copy(colors = m))
                    buildUi()
                }
            }
            .setNeutralButton("跟随基础主题") { _, _ ->
                val ov = SkinStore.load(this)
                val m = HashMap(ov.colors)
                m.remove(token)
                SkinStore.save(this, ov.copy(colors = m))
                buildUi()
            }
            .setNegativeButton("取消", null)
            .show()
    }
}

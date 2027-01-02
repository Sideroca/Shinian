package com.sideroca.shinian

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

/** 配色主题：默认茶文化·竹青 + 接入《夕汀前端规范》的 64 套色板（assets/palettes.json）。 */
class ThemeActivity : AppCompatActivity() {

    private val d by lazy { resources.displayMetrics.density }
    private fun dp(v: Float) = (v * d).toInt()
    private var scroll: ScrollView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        Themes.applyTheme(this)
        super.onCreate(savedInstanceState)
        Settings.init(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Themes.color(this@ThemeActivity, R.attr.cBg))
        }

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18f), dp(22f), dp(16f), dp(12f))
        }
        bar.addView(TextView(this).apply {
            text = "‹ 返回"
            textSize = 14f
            setTextColor(Themes.color(this@ThemeActivity, R.attr.cInk))
            setPadding(dp(4f), dp(8f), dp(8f), dp(8f))
            isClickable = true
            setOnClickListener { finish() }
        })
        bar.addView(TextView(this).apply {
            text = "配色主题"
            textSize = 20f
            typeface = android.graphics.Typeface.create("serif", android.graphics.Typeface.BOLD)
            setTextColor(Themes.color(this@ThemeActivity, R.attr.cInk))
            setPadding(dp(8f), 0, 0, 0)
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val curId = Settings.themeId()
        val curName = if (curId.isEmpty()) "原纸色" else (Themes.byId(this, curId)?.name ?: curId)
        bar.addView(TextView(this).apply {
            text = curName
            textSize = 11.5f
            setTextColor(Themes.color(this@ThemeActivity, R.attr.cSub))
        })
        root.addView(bar)

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18f), dp(4f), dp(18f), dp(36f))
        }

        body.addView(sectionLabel("茶文化 · 竹青（默认）"))
        body.addView(themeRow(
            name = "茶文化 · 竹青（默认）",
            meta = "默认主题 · 茶文化竹青",
            colors = intArrayOf(0xFFEFF3EA.toInt(), 0xFFF6F7F4.toInt(), 0xFF789262.toInt(), 0xFF3B4634.toInt()),
            selected = curId.isEmpty()
        ) {
            Themes.select(this, "")
            Toast.makeText(this, "已恢复：茶文化·竹青", Toast.LENGTH_SHORT).show()
            reloadKeepingScroll()
        })

        val all = Themes.palettes(this)
        var lastSection = ""
        for (p in all) {
            if (p.sectionLabel.isNotEmpty() && p.sectionLabel != lastSection) {
                lastSection = p.sectionLabel
                body.addView(sectionLabel(lastSection))
            }
            val sw = intArrayOf(
                p.color("bg"), p.color("card"), p.color("accent"),
                p.color("text"), p.color("subText")
            )
            body.addView(themeRow(p.name, p.id + (if (p.isDark) " · 暗色" else ""), sw, curId == p.id) {
                Themes.select(this, p.id)
                Toast.makeText(this, "已切换：${p.name}", Toast.LENGTH_SHORT).show()
                reloadKeepingScroll()
            })
        }

        val sv = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(body)
        }
        scroll = sv
        root.addView(sv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        Settings.applyStatusBarFlat(this, "page")
        sv.post {
            if (pendingScrollY >= 0) {
                sv.scrollTo(0, pendingScrollY)
                pendingScrollY = -1
            }
        }
    }

    private fun reloadKeepingScroll() {
        pendingScrollY = scroll?.scrollY ?: 0
        recreate()
    }

    private fun sectionLabel(t: String) = TextView(this).apply {
        text = t
        textSize = 11f
        letterSpacing = 0.1f
        setTextColor(Themes.color(this@ThemeActivity, R.attr.cSub))
        setPadding(0, dp(20f), 0, dp(8f))
    }

    private fun swatch(color: Int, w: Int, h: Int): View = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(dp(w.toFloat()), dp(h.toFloat())).apply {
            marginEnd = dp(4f)
        }
        background = GradientDrawable().apply {
            cornerRadius = dp(4f).toFloat()
            setColor(color)
            setStroke(dp(1f), 0x22000000)
        }
    }

    private fun themeRow(
        name: String,
        meta: String,
        colors: IntArray,
        selected: Boolean,
        onClick: () -> Unit
    ): LinearLayout {
        val accent = Themes.color(this, R.attr.cAccent)
        val line = Themes.color(this, R.attr.cLine)
        val card = Themes.color(this, R.attr.cCard)
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
            background = GradientDrawable().apply {
                cornerRadius = dp(12f).toFloat()
                setColor(card)
                setStroke(if (selected) dp(2f) else dp(1f), if (selected) accent else line)
            }
            isClickable = true
            setOnClickListener { onClick() }
        }
        val strip = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (c in colors) strip.addView(swatch(c, 18, 34))
        row.addView(strip, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { marginEnd = dp(12f) })

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        col.addView(TextView(this).apply {
            text = name
            textSize = 14f
            setTextColor(Themes.color(this@ThemeActivity, R.attr.cInk))
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        col.addView(TextView(this).apply {
            text = meta
            textSize = 10.5f
            setTextColor(Themes.color(this@ThemeActivity, R.attr.cSub))
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        row.addView(col, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        if (selected) {
            row.addView(TextView(this).apply {
                text = "✓"
                textSize = 16f
                setTextColor(accent)
                setPadding(dp(8f), 0, 0, 0)
            })
        }
        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        lp.bottomMargin = dp(8f)
        row.layoutParams = lp
        Touch.press(row, 0.97f)
        return row
    }

    companion object {
        private var pendingScrollY = -1
    }
}

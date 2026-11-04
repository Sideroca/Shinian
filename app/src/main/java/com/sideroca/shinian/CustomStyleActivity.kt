package com.sideroca.shinian

import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import java.util.Locale

/**
 * 自定义外观：光标样式 / 删除音效 / **黑洞配色**
 *
 * 黑洞配色是**先定色、后做效果** —— 这样等到真的写黑洞时，
 * 颜色已经是你挑好的，不用边做边猜（也符合夕汀规范里"先预览后定稿"那条）。
 */
class CustomStyleActivity : AppCompatActivity() {

    private val d by lazy { resources.displayMetrics.density }
    private fun dp(v: Float) = (v * d).toInt()

    private val bhSwatch = HashMap<String, View>()
    private val bhValue = HashMap<String, TextView>()

    private val pickCursor = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            if (Cursors.saveImported(this, uri)) {
                Toast.makeText(this, "已应用自定义光标", Toast.LENGTH_SHORT).show()
                updateCursor()
            } else {
                Toast.makeText(this, "图片读取失败", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private val pickSound = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            if (BurnSound.saveImported(this, uri)) {
                Toast.makeText(this, "已应用自定义音效", Toast.LENGTH_SHORT).show()
                updateSound()
                BurnSound.play(this, true)
            } else {
                Toast.makeText(this, "音频读取失败（支持 mp3 / ogg / wav / m4a）", Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Settings.init(this)
        setContentView(R.layout.activity_custom_style)
        Settings.applyStatusBar(this, "page")
        findViewById<TextView>(R.id.tvBackCS).setOnClickListener { finish() }

        findViewById<TextView>(R.id.btnCursorImport).setOnClickListener { pickCursor.launch("image/*") }
        findViewById<TextView>(R.id.btnCursorTorch).setOnClickListener {
            Settings.setCursorStyle("torch")
            updateCursor()
        }
        findViewById<TextView>(R.id.btnCursorDefault).setOnClickListener {
            Settings.setCursorStyle("default")
            updateCursor()
        }
        findViewById<TextView>(R.id.btnSoundPreview).setOnClickListener { BurnSound.play(this, true) }
        findViewById<TextView>(R.id.btnSoundImport).setOnClickListener { pickSound.launch("audio/*") }
        findViewById<TextView>(R.id.btnSoundDefault).setOnClickListener {
            Settings.setBurnSound("default")
            updateSound()
            BurnSound.play(this, true)
        }
        updateCursor()
        updateSound()

        // 第三节：黑洞配色
        buildBlackHoleSection(findViewById(R.id.csBody))
    }

    // ───────────────────────── 光标 ─────────────────────────

    private fun updateCursor() {
        val big = findViewById<ImageView>(R.id.ivCursor)
        val d = Cursors.previewDrawable(this)
        big.setImageDrawable(d)
        big.alpha = if (d == null) 0.25f else 1f
        val base = when (Settings.cursorStyle()) {
            "custom" ->
                if (Cursors.customFile(this).exists()) "当前：自定义（导入图片）"
                else "当前：自定义图片缺失，已回退系统默认"
            "torch" -> "当前：火把（内置）"
            else -> "当前：系统默认"
        }
        // Android 9 及以下不支持 setTextCursorDrawable：如实说明，别让用户以为设置没生效
        findViewById<TextView>(R.id.tvCursorState).text =
            if (android.os.Build.VERSION.SDK_INT < 29) base + "（本机系统版本过低，自定义光标不生效）"
            else base
    }

    private fun updateSound() {
        findViewById<TextView>(R.id.tvSoundState).text = when {
            Settings.burnSound() == "custom" && BurnSound.customFile(this) != null -> "当前：自定义（导入音频）"
            Settings.burnSound() == "custom" -> "当前：自定义文件缺失，已回退内置"
            else -> "当前：内置 · 篝火噼啪"
        }
    }

    // ───────────────────────── 黑洞配色 ─────────────────────────

    private fun buildBlackHoleSection(body: LinearLayout) {
        body.addView(sectionLabel("黑洞样式"))

        val styleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8f), 0, dp(4f))
        }
        val styleChips = LinkedHashMap<String, TextView>()
        fun refreshStyle() {
            for ((id, tv) in styleChips) {
                val on = Settings.bhStyle() == id
                tv.background = ContextCompat.getDrawable(
                    this@CustomStyleActivity,
                    if (on) R.drawable.bg_chip_on else R.drawable.bg_btn_line
                )
                tv.setTextColor(
                    ContextCompat.getColor(
                        this@CustomStyleActivity,
                        if (on) R.color.accent else R.color.ink
                    )
                )
            }
        }
        listOf("星环（默认）" to "cosmic", "莲华（不旋转）" to "lotus").forEach { (label, id) ->
            val chip = TextView(this).apply {
                text = label
                textSize = 13f
                gravity = Gravity.CENTER
                setPadding(dp(16f), dp(9f), dp(16f), dp(9f))
                isClickable = true
                setOnClickListener {
                    Settings.setBhStyle(id)
                    refreshStyle()
                }
            }
            Touch.press(chip, 0.95f)
            styleChips[id] = chip
            styleRow.addView(
                chip,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp(8f) }
            )
        }
        body.addView(styleRow)
        refreshStyle()
        body.addView(hint("星环 = 第 2 张（星尘/光环，默认，会缓慢自转）；莲华 = 第 1 张（水彩莲花，不旋转）。都是原图等比缩放，不重画。"))

        body.addView(sectionLabel("黑洞形态"))

        // 方向：外扩 / 内拉
        val modeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8f), 0, dp(4f))
        }
        val modeChips = LinkedHashMap<Int, TextView>()
        fun refreshMode() {
            for ((m, tv) in modeChips) {
                val on = Settings.bhLensMode() == m
                tv.background = ContextCompat.getDrawable(
                    this@CustomStyleActivity,
                    if (on) R.drawable.bg_chip_on else R.drawable.bg_btn_line
                )
                tv.setTextColor(
                    ContextCompat.getColor(
                        this@CustomStyleActivity,
                        if (on) R.color.accent else R.color.ink
                    )
                )
            }
        }
        listOf("外扩 · 透镜" to 0, "内拉 · 吸引" to 1).forEach { (label, mode) ->
            val chip = TextView(this).apply {
                text = label
                textSize = 13f
                gravity = Gravity.CENTER
                setPadding(dp(16f), dp(9f), dp(16f), dp(9f))
                isClickable = true
                setOnClickListener {
                    Settings.setBhLensMode(mode)
                    refreshMode()
                }
            }
            Touch.press(chip, 0.95f)
            modeChips[mode] = chip
            modeRow.addView(
                chip,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp(8f) }
            )
        }
        body.addView(modeRow)
        refreshMode()

        // 影响范围滑条：只改透镜半径，不改洞本身大小
        val scaleLabel = TextView(this).apply {
            text = "影响范围 ×" + String.format(Locale.CHINA, "%.2f", Settings.bhLensScale())
            textSize = 14f
            setTextColor(ContextCompat.getColor(this@CustomStyleActivity, R.color.ink))
            setPadding(0, dp(10f), 0, dp(2f))
        }
        body.addView(scaleLabel)
        val sb = android.widget.SeekBar(this).apply {
            max = 20
            progress = Math.round((Settings.bhLensScale() - 0.5f) / 0.05f).coerceIn(0, 20)
            setPadding(dp(4f), dp(4f), dp(4f), dp(4f))
        }
        Ratchet.attach(sb, 1, {
            val v = 0.5f + sb.progress * 0.05f
            scaleLabel.text = "影响范围 ×" + String.format(Locale.CHINA, "%.2f", v)
            Settings.setBhLensScale(v)
        })
        body.addView(
            sb,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(2f) }
        )
        body.addView(hint(
            "拖动黑洞时生效。外扩 = 内容被推离洞；内拉 = 内容向洞心收。\n" +
                "影响范围只改透镜半径，不改洞本身；0.50×–1.50×，默认 1.00×。"
        ))

        addEatTuning(body)

        body.addView(sectionLabel("黑洞配色"))

        // 预设
        // 5 个预设名字较长，窄屏横排会挤出屏幕；按 3 + 2 分成两行，全部可见。
        val presetWrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8f), 0, dp(6f))
        }
        Palette.PRESETS.chunked(3).forEach { chunk ->
            val presetRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            chunk.forEach { p ->
                val chip = TextView(this).apply {
                    text = p.name
                    textSize = 13f
                    gravity = Gravity.CENTER
                    setTextColor(ContextCompat.getColor(this@CustomStyleActivity, R.color.ink))
                    background = ContextCompat.getDrawable(this@CustomStyleActivity, R.drawable.bg_btn_line)
                    isClickable = true
                    setPadding(dp(14f), dp(8f), dp(14f), dp(8f))
                    setOnClickListener {
                        Settings.applyBhPreset(p)
                        refreshBh()
                        Toast.makeText(this@CustomStyleActivity, "已套用：" + p.name, Toast.LENGTH_SHORT).show()
                    }
                }
                Touch.press(chip, 0.95f)
                presetRow.addView(chip, LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp(8f); bottomMargin = dp(6f) })
            }
            presetWrap.addView(presetRow)
        }
        body.addView(presetWrap)

        // 5 个槽
        Palette.SLOTS.forEach { def ->
            val row = slotRow(def)
            body.addView(row, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6f) })
        }

        body.addView(hint(
            "黑洞由 5 个部件组成。物理上颜色来自「温度」，但你不该去调温度 —— " +
                "直接换这 5 个槽就行：默认那套是物理正确的黑体色，「我们的九色」直接用你自己的颜色。\n" +
                "点任意一行换色。以后所有特效（燃烧 / 黑洞 / 粒子）都可以共用这套槽。"
        ))

        refreshBh()
    }

    /**
     * 首页吞噬动画的可调参数：总时长、基础/后段/末段圈数、末段起点、半径收紧指数。
     */
    private fun addEatTuning(body: LinearLayout) {
        body.addView(sectionLabel("首页吞噬动画"))
        body.addView(hint(
            "基础圈数决定整体绕多少圈；后段/末段追加圈数让文件变小时多转；\n" +
                "末段起点越早，最后加速来得越早；半径指数越大，越早往洞心收。"
        ))

        fun add(
            title: String,
            min: Float,
            max: Float,
            quantum: Float,
            step: Int,
            get: () -> Float,
            set: (Float) -> Unit,
            fmt: (Float) -> String
        ) {
            val maxProgress = ((max - min) / quantum).toInt().coerceAtLeast(1)
            val label = TextView(this).apply {
                text = title + "：" + fmt(get())
                textSize = 13.5f
                setTextColor(ContextCompat.getColor(this@CustomStyleActivity, R.color.ink))
                setPadding(0, dp(10f), 0, dp(1f))
            }
            val sb = android.widget.SeekBar(this).apply {
                this.max = maxProgress
                progress = ((get() - min) / quantum).toInt().coerceIn(0, maxProgress)
                setPadding(dp(4f), dp(4f), dp(4f), dp(4f))
            }
            Ratchet.attach(sb, step, {
                val v = (min + sb.progress * quantum).coerceIn(min, max)
                label.text = title + "：" + fmt(v)
                set(v)
            })
            body.addView(label)
            body.addView(sb, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ))
        }

        add("总时长", 3f, 10f, 0.1f, 2,
            { Settings.bhEatDuration() }, { Settings.setBhEatDuration(it) },
            { String.format(Locale.CHINA, "%.1f 秒", it) })
        add("基础圈数", 0.5f, 8f, 0.1f, 2,
            { Settings.bhEatBaseTurns() }, { Settings.setBhEatBaseTurns(it) },
            { String.format(Locale.CHINA, "%.1f 圈", it) })
        add("后段追加圈数", 0f, 6f, 0.1f, 2,
            { Settings.bhEatExtraTurns() }, { Settings.setBhEatExtraTurns(it) },
            { String.format(Locale.CHINA, "%.1f 圈", it) })
        add("末段追加圈数", 0f, 6f, 0.1f, 2,
            { Settings.bhEatFinalTurns() }, { Settings.setBhEatFinalTurns(it) },
            { String.format(Locale.CHINA, "%.1f 圈", it) })
        add("末段开始", 60f, 95f, 1f, 1,
            { Settings.bhEatFinalStart() * 100f }, { Settings.setBhEatFinalStart(it / 100f) },
            { String.format(Locale.CHINA, "%.0f%%", it) })
        add("半径收紧指数", 0.30f, 1.20f, 0.05f, 1,
            { Settings.bhEatRadiusPow() }, { Settings.setBhEatRadiusPow(it) },
            { String.format(Locale.CHINA, "%.2f", it) })
    }

    private fun slotRow(def: Palette.SlotDef): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = ContextCompat.getDrawable(this@CustomStyleActivity, R.drawable.bg_card)
            setPadding(dp(14f), dp(12f), dp(14f), dp(12f))
            isClickable = true
            setOnClickListener { pickBhColor(def) }
            Touch.press(this, 0.98f)
        }

        val sw = swatch(Settings.bhColor(def.key), 30f)
        bhSwatch[def.key] = sw
        row.addView(sw)

        row.addView(TextView(this).apply {
            text = def.label
            textSize = 14f
            setTextColor(ContextCompat.getColor(this@CustomStyleActivity, R.color.ink))
            setPadding(dp(12f), 0, 0, 0)
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val tv = TextView(this).apply {
            text = hex(Settings.bhColor(def.key))
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setTextColor(ContextCompat.getColor(this@CustomStyleActivity, R.color.sub))
        }
        bhValue[def.key] = tv
        row.addView(tv)
        return row
    }

    private fun refreshBh() {
        Palette.SLOTS.forEach { def ->
            val c = Settings.bhColor(def.key)
            bhSwatch[def.key]?.let { v -> v.background = roundRect(c, dp(8f).toFloat()) }
            bhValue[def.key]?.text = hex(c)
        }
    }

    private fun pickBhColor(def: Palette.SlotDef) {
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14f), dp(6f), dp(14f), dp(6f))
        }
        // 先把 dlg 建出来，再往里塞格子（这样格子的点击能引用到 dlg）
        val dlg = AlertDialog.Builder(this)
            .setTitle(def.label + " · 选色")
            .setMessage(def.hint)
            .setView(android.widget.ScrollView(this).apply { addView(wrap) })
            .setNeutralButton("恢复整套默认") { _, _ ->
                Settings.applyBhPreset(Palette.PRESETS[0])
                refreshBh()
            }
            .setNegativeButton("取消", null)
            .create()

        val perRow = 5
        var row: LinearLayout? = null
        Palette.PICKER.forEachIndexed { i, n ->
            if (i % perRow == 0) {
                row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, dp(4f), 0, dp(4f))
                }
                wrap.addView(row)
            }
            val cell = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                isClickable = true
                setPadding(dp(2f), dp(4f), dp(2f), dp(4f))
                setOnClickListener {
                    Settings.setBhColor(def.key, n.color)
                    refreshBh()
                    dlg.dismiss()
                    Toast.makeText(
                        this@CustomStyleActivity, def.label + " → " + n.name, Toast.LENGTH_SHORT
                    ).show()
                }
                addView(swatch(n.color, 34f))
                addView(TextView(this@CustomStyleActivity).apply {
                    text = n.name
                    textSize = 9f
                    maxLines = 1
                    gravity = Gravity.CENTER
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    setTextColor(ContextCompat.getColor(this@CustomStyleActivity, R.color.sub))
                })
            }
            row!!.addView(
                cell,
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            )
        }
        dlg.show()
    }

    // ───────────────────────── 小工具 ─────────────────────────

    private fun sectionLabel(t: String) = TextView(this).apply {
        text = t
        textSize = 11f
        letterSpacing = 0.1f
        setTextColor(ContextCompat.getColor(this@CustomStyleActivity, R.color.sub))
        setPadding(0, dp(24f), 0, 0)
    }

    private fun hint(t: String) = TextView(this).apply {
        text = t
        textSize = 11f
        // ⚠️ 不能写 `lineSpacingExtra = ...` —— TextView 只有 getter，Kotlin 里它是只读 val
        setLineSpacing(dp(3f).toFloat(), 1f)
        setTextColor(ContextCompat.getColor(this@CustomStyleActivity, R.color.sub))
        setPadding(0, dp(10f), 0, 0)
    }

    private fun swatch(color: Int, sizeDp: Float): View = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
        background = roundRect(color, dp(8f).toFloat())
    }

    private fun roundRect(color: Int, radiusPx: Float): GradientDrawable = GradientDrawable().apply {
        cornerRadius = radiusPx
        setColor(color)
        setStroke(dp(1f), 0x33000000)
    }

    private fun hex(c: Int) = String.format(Locale.US, "#%06X", c and 0xFFFFFF)
}

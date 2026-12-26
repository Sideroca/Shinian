package com.sideroca.shinian

import android.graphics.Bitmap
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import java.io.File
import java.util.Locale

/** 可读性实验室：试四种“壁纸文字自适应”方案，不改正式笔记数据 */
class ReadabilityLabActivity : AppCompatActivity() {

    private lateinit var labView: ReadabilityLabView
    private var statsTv: TextView? = null
    private var bgTv: TextView? = null
    private val modeButtons = ArrayList<TextView>()
    private var bgIndex = 0
    private var bgLoadToken = 0
    private val builtins = intArrayOf(10, 11, 0, 1).filter { it in Settings.openNames.indices }

    private val d by lazy { resources.displayMetrics.density }
    private fun dp(v: Float): Int = (v * d).toInt()
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private val pickBg = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) loadPickedImage(uri)
    }

    /** 相册图：复制 + 解码全部放后台线程，避免点完“相册选图”界面卡住很久 */
    private fun loadPickedImage(uri: android.net.Uri) {
        val token = ++bgLoadToken
        bgTv?.text = "背景：加载中…"
        val appCtx = applicationContext
        val cacheDir = cacheDir
        Thread {
            var bmp: Bitmap? = null
            var err: String? = null
            try {
                val tmp = File(cacheDir, "readability_bg_src")
                appCtx.contentResolver.openInputStream(uri)?.use { input ->
                    tmp.outputStream().use { out -> input.copyTo(out) }
                }
                bmp = Settings.decodeUpright(tmp.absolutePath, 4096)
                if (bmp == null) err = "图片读取失败"
                try {
                    tmp.delete()
                } catch (_: Throwable) {
                }
            } catch (t: Throwable) {
                err = t.message ?: "图片读取失败"
            }
            runOnUiThread {
                if (token != bgLoadToken || isFinishing || isDestroyed) return@runOnUiThread
                if (bmp == null) {
                    toast("图片读取失败：" + (err ?: ""))
                    bgTv?.text = "背景：加载失败"
                } else {
                    labView.bitmap = bmp
                    bgTv?.text = "背景：相册图片"
                }
            }
        }.start()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        Themes.applyTheme(this)
        super.onCreate(savedInstanceState)
        Settings.init(this)

        val cBg = Themes.color(this, R.attr.cBg)
        val cInk = Themes.color(this, R.attr.cInk)
        val cSub = Themes.color(this, R.attr.cSub)
        val cLine = Themes.color(this, R.attr.cLine)
        val cCard = Themes.color(this, R.attr.cCard)
        val cAccent = Themes.color(this, R.attr.cAccent)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(cBg)
        }

        // 顶部栏
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12f), dp(20f), dp(14f), dp(8f))
        }
        bar.addView(TextView(this).apply {
            text = "‹ 返回"
            textSize = 14f
            setTextColor(cInk)
            setPadding(dp(6f), dp(8f), dp(10f), dp(8f))
            isClickable = true
            setOnClickListener { finish() }
        })
        bar.addView(TextView(this).apply {
            text = "可读性实验室"
            textSize = 20f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(cInk)
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(bar)

        // 预览
        val previewWrap = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                cornerRadius = dp(14f).toFloat()
                setColor(cCard)
                setStroke(dp(1f), cLine)
            }
            setPadding(dp(2f), dp(2f), dp(2f), dp(2f))
        }
        labView = ReadabilityLabView(this).apply {
            mode = 0
            strength = Settings.paperVeilStrength()
            threshold = Settings.paperVeilThresholdX10() / 10f
            clipToOutline = true
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(view: View, outline: android.graphics.Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, dp(12f).toFloat())
                }
            }
        }
        previewWrap.addView(labView, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ))
        root.addView(previewWrap, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        ).apply {
            leftMargin = dp(14f); rightMargin = dp(14f); topMargin = dp(4f); bottomMargin = dp(8f)
        })

        // 底部控制区
        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18f), dp(4f), dp(18f), dp(22f))
        }
        controls.addView(TextView(this).apply {
            text = "处理方式（四种都试一下）"
            textSize = 12f
            setTextColor(cSub)
        })
        val modes = arrayOf("① 局部纸底", "② 自动明度", "③ 字影描边", "④ 组合")
        val modeScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setPadding(0, dp(6f), 0, dp(4f))
        }
        val modeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        for (i in modes.indices) {
            val b = pill(modes[i], i == 0, cInk, cCard, cLine, cAccent)
            b.setOnClickListener {
                labView.mode = i
                for (j in modeButtons.indices) {
                    val on = j == i
                    modeButtons[j].apply {
                        setTextColor(if (on) textOn(cAccent) else cInk)
                        background = pillBg(if (on) cAccent else cCard, cLine, 100f)
                    }
                }
            }
            modeButtons.add(b)
            modeRow.addView(b, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { rightMargin = dp(8f) })
        }
        modeScroll.addView(modeRow)
        controls.addView(modeScroll)

        // 强度滑杆
        val strength0 = Settings.paperVeilStrength()
        val strengthLabel = TextView(this).apply {
            text = "效果强度 · $strength0%"
            textSize = 12f
            setTextColor(cInk)
        }
        controls.addView(strengthLabel, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(6f) })
        val strengthSeek = SeekBar(this).apply {
            max = 100
            progress = strength0
            setPadding(dp(4f), dp(4f), dp(4f), dp(4f))
        }
        Ratchet.attach(strengthSeek, 5, {
            val v = strengthSeek.progress
            strengthLabel.text = "效果强度 · $v%"
            labView.strength = v
            Settings.setPaperVeilStrength(v)
        })
        controls.addView(strengthSeek)

        // 触发阈值滑杆（2.5–7.5，对应 WCAG 对比度）
        val threshold0 = Settings.paperVeilThresholdX10() / 10f
        val thresholdLabel = TextView(this).apply {
            text = "触发阈值 · " + String.format(Locale.US, "%.1f", threshold0) + ":1"
            textSize = 12f
            setTextColor(cInk)
        }
        controls.addView(thresholdLabel, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(4f) })
        val thresholdSeek = SeekBar(this).apply {
            max = 50
            progress = (Settings.paperVeilThresholdX10() - 25).coerceIn(0, 50)
            setPadding(dp(4f), dp(4f), dp(4f), dp(4f))
        }
        Ratchet.attach(thresholdSeek, 2, {
            val v = 2.5f + thresholdSeek.progress * 0.1f
            thresholdLabel.text = "触发阈值 · " + String.format(Locale.US, "%.1f", v) + ":1"
            labView.threshold = v
            Settings.setPaperVeilThresholdX10((v * 10f + 0.5f).toInt())
        })
        controls.addView(thresholdSeek)

        // 纸底高度
        val veilHeight0 = Settings.paperVeilHeight()
        val veilHeightLabel = TextView(this).apply {
            text = "纸底高度 · $veilHeight0%"
            textSize = 12f
            setTextColor(cInk)
        }
        controls.addView(veilHeightLabel, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(4f) })
        val veilHeightSeek = SeekBar(this).apply {
            max = 100
            progress = veilHeight0
            setPadding(dp(4f), dp(4f), dp(4f), dp(4f))
        }
        Ratchet.attach(veilHeightSeek, 5, {
            val v = veilHeightSeek.progress
            veilHeightLabel.text = "纸底高度 · $v%"
            labView.veilHeight = v
            Settings.setPaperVeilHeight(v)
        })
        controls.addView(veilHeightSeek)

        // 纸底颜色
        controls.addView(TextView(this).apply {
            text = "纸底颜色（仅影响局部纸底/组合模式）"
            textSize = 12f
            setTextColor(cInk)
            setPadding(0, dp(4f), 0, dp(4f))
        })
        val swatchScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val swatchRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val veilPresets = intArrayOf(
            Settings.paperColor("note"),
            0xFFFFFFFF.toInt(),
            0xFFFBF8F0.toInt(),
            0xFFE8EEF5.toInt(),
            0xFFDCEBFA.toInt(),
            0xFFE3F0DC.toInt(),
            0xFFF7E8B8.toInt(),
            0xFF1E1E1E.toInt()
        )
        for (color in veilPresets) {
            val chip = View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(color)
                    setStroke(dp(1f), 0x66000000)
                }
                isClickable = true
                contentDescription = String.format("#%06X", color and 0xFFFFFF)
                setOnClickListener {
                    labView.veilColor = color
                    Settings.setPaperVeilColor(color)
                }
            }
            swatchRow.addView(chip, LinearLayout.LayoutParams(dp(30f), dp(30f)).apply {
                leftMargin = dp(3f); rightMargin = dp(3f)
            })
        }
        val customColor = pill("自选颜色", false, cInk, cCard, cLine, cAccent)
        customColor.setOnClickListener { showCustomVeilColorDialog() }
        swatchRow.addView(customColor, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { leftMargin = dp(6f) })
        swatchScroll.addView(swatchRow)
        controls.addView(swatchScroll)

        // 背景
        val bgRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8f), 0, 0)
        }
        val btnNext = pill("换内置背景", false, cInk, cCard, cLine, cAccent)
        btnNext.setOnClickListener { loadNextBuiltin() }
        bgRow.addView(btnNext, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { rightMargin = dp(8f) })
        val btnPick = pill("相册选图", false, cInk, cCard, cLine, cAccent)
        btnPick.setOnClickListener { pickBg.launch("image/*") }
        bgRow.addView(btnPick, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { rightMargin = dp(8f) })
        bgTv = TextView(this).apply {
            text = "背景："
            textSize = 11.5f
            setTextColor(cSub)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        bgRow.addView(bgTv, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        controls.addView(bgRow)

        statsTv = TextView(this).apply {
            text = "自动检测：正在分析…"
            textSize = 11.5f
            setTextColor(cSub)
            setPadding(0, dp(8f), 0, 0)
        }
        controls.addView(statsTv)
        controls.addView(TextView(this).apply {
            text = "实验室只影响这个预览，不会改动任何笔记数据。确认喜欢哪种后再加入正式版。"
            textSize = 11f
            setTextColor(cSub)
            setPadding(0, dp(4f), 0, 0)
        })
        root.addView(ScrollView(this).apply { addView(controls) }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        setContentView(root)
        labView.onStats = { total, flagged ->
            statsTv?.text = "自动检测：" + total + " 行 · " + flagged + " 行对比度不足（阈值 " +
                String.format(Locale.US, "%.1f", labView.threshold) + ":1）"
        }
        loadNextBuiltin()
    }

    private fun loadNextBuiltin() {
        if (builtins.isEmpty()) return
        val idx = builtins[bgIndex % builtins.size]
        bgIndex++
        val token = ++bgLoadToken
        bgTv?.text = "背景：加载中…"
        val appCtx = applicationContext
        val name = Settings.openNames.getOrElse(idx) { "内置" }
        Thread {
            val bmp = try {
                Settings.assetBitmap(appCtx, idx, 0)
            } catch (_: Throwable) {
                null
            }
            runOnUiThread {
                if (token != bgLoadToken || isFinishing || isDestroyed) return@runOnUiThread
                if (bmp == null) {
                    bgTv?.text = "背景：加载失败"
                    toast("背景加载失败")
                } else {
                    labView.bitmap = bmp
                    bgTv?.text = "背景：$name（内置）"
                }
            }
        }.start()
    }

    private fun showCustomVeilColorDialog() {
        val input = android.widget.EditText(this).apply {
            hint = "#RRGGBB（如 #F4F6F9）"
            setText(String.format("#%06X", labView.veilColor and 0xFFFFFF))
            setSelection(text.length)
            isSingleLine = true
            textSize = 14f
            setTextColor(Themes.color(this@ReadabilityLabActivity, R.attr.cInk))
            setHintTextColor(Themes.color(this@ReadabilityLabActivity, R.attr.cSub))
        }
        val wrap = LinearLayout(this).apply {
            setPadding(dp(20f), dp(10f), dp(20f), 0)
            addView(input, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ))
        }
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("纸底颜色")
            .setView(wrap)
            .setPositiveButton("应用") { _, _ ->
                val raw = input.text.toString().trim().removePrefix("#").removePrefix("＃")
                val hex = when (raw.length) {
                    3 -> raw.map { "$it$it" }.joinToString("")
                    6 -> raw
                    else -> ""
                }
                if (hex.length != 6) {
                    toast("请输入 #RRGGBB")
                } else {
                    try {
                        val c = android.graphics.Color.parseColor("#$hex")
                        labView.veilColor = c
                        Settings.setPaperVeilColor(c)
                    } catch (_: Throwable) {
                        toast("颜色格式不对")
                    }
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun textOn(c: Int): Int {
        val lum = (((c shr 16) and 0xFF) * 299 + ((c shr 8) and 0xFF) * 587 + (c and 0xFF) * 114) / 1000
        return if (lum > 150) 0xFF1A1A1A.toInt() else 0xFFFFFFFF.toInt()
    }

    private fun pillBg(fill: Int, stroke: Int, radiusDp: Float): GradientDrawable =
        GradientDrawable().apply {
            cornerRadius = radiusDp * d
            setColor(fill)
            setStroke(dp(1f), stroke)
        }

    private fun pill(label: String, selected: Boolean, cInk: Int, cCard: Int, cLine: Int, cAccent: Int): TextView =
        TextView(this).apply {
            text = label
            textSize = 12.5f
            gravity = Gravity.CENTER
            setPadding(dp(14f), dp(8f), dp(14f), dp(8f))
            setTextColor(if (selected) textOn(cAccent) else cInk)
            background = pillBg(if (selected) cAccent else cCard, cLine, 100f)
            isClickable = true
        }
}

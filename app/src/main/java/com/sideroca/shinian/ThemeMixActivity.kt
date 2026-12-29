package com.sideroca.shinian

import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.sideroca.shinian.core.ui.UiControlOverride
import com.sideroca.shinian.core.ui.UiControlRuntime as _Unused
import com.sideroca.shinian.core.ui.UiImageFit
import com.sideroca.shinian.editor.panel.EditorPanelSpecs
import com.sideroca.shinian.editor.ui.SkinStore
import com.sideroca.shinian.ui.UiAssetDrawable
import com.sideroca.shinian.ui.UiControlRuntime
import com.sideroca.shinian.ui.UiEditorActivity
import java.io.File

/**
 * 主题混搭：按页面分标签，不再一长条瀑布。
 * 配色：语义色槽网格；笔记页：底部工具真实图标预览网格；其他页面：已登记控件的真实皮肤预览/跳转编辑器。
 */
class ThemeMixActivity : AppCompatActivity() {
    private val d by lazy { resources.displayMetrics.density }
    private fun dp(v: Float) = (v * d).toInt()
    private var pendingToolId: String? = null
    private lateinit var body: LinearLayout
    private lateinit var tabRow: LinearLayout
    private var currentTab = "theme"
    private val tabs = listOf(
        "theme" to "配色",
        "home" to "首页",
        "note" to "笔记",
        "look" to "设置页",
        "canvas" to "无限画布"
    )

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
                val pack = UiControlRuntime.loadPack(this)
                val old = pack.overrides[id] ?: UiControlOverride(controlId = id)
                UiControlRuntime.backupPack(this)
                UiControlRuntime.savePack(
                    this,
                    pack.copy(overrides = pack.overrides + (id to old.copy(visual = old.visual.copy(normalImage = dest.absolutePath, fit = UiImageFit.FIT_CENTER))))
                )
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
            setPadding(dp(10f), dp(8f), dp(14f), dp(2f))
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
        tabRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val tabScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(tabRow)
        }
        root.addView(tabScroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { setPadding(dp(14f), 0, dp(14f), dp(4f)) })
        body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16f), dp(4f), dp(16f), dp(40f))
        }
        root.addView(ScrollView(this).apply { addView(body) }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        ))
        setContentView(root)
        buildTabs()
        buildUi()
    }

    private fun buildTabs() {
        tabRow.removeAllViews()
        val accent = Themes.color(this@ThemeMixActivity, R.attr.cAccent)
        val ink = Themes.color(this@ThemeMixActivity, R.attr.cInk)
        for ((key, label) in tabs) {
            val active = key == currentTab
            val chip = TextView(this).apply {
                text = label
                textSize = 13.5f
                gravity = Gravity.CENTER
                setTextColor(if (active) accent else Themes.color(this@ThemeMixActivity, R.attr.cSub))
                setPadding(dp(14f), dp(8f), dp(14f), dp(8f))
                background = GradientDrawable().apply {
                    cornerRadius = dp(16f).toFloat()
                    setColor(if (active) Color.argb(34, Color.red(accent), Color.green(accent), Color.blue(accent)) else Color.TRANSPARENT)
                    if (active) setStroke(dp(1.2f), accent)
                }
                isClickable = true
                setOnClickListener {
                    if (currentTab != key) {
                        currentTab = key
                        buildTabs()
                        buildUi()
                    }
                }
            }
            tabRow.addView(chip, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(8f) })
        }
    }

    private fun buildUi() {
        body.removeAllViews()
        when (currentTab) {
            "theme" -> buildThemeColors()
            "home", "note", "look", "canvas" -> buildPageControls(currentTab)
        }
        body.addView(TextButton("高级编辑 / 模板图 / ZIP 包 / AI 数据包") {
            startActivity(android.content.Intent(this, com.sideroca.shinian.ui.UiCustomHomeActivity::class.java))
        })
    }

    private fun label(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 12f
        setTextColor(Themes.color(this@ThemeMixActivity, R.attr.cSub))
        setPadding(0, dp(8f), 0, dp(6f))
    }

    private fun primaryText(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 14f
        setTextColor(Themes.color(this@ThemeMixActivity, R.attr.cInk))
    }

    private fun buildThemeColors() {
        val baseId = Settings.themeId()
        val base = if (baseId.isEmpty()) "拾念默认纸色" else (Themes.byId(this, baseId)?.name ?: baseId)
        body.addView(TextView(this).apply {
            text = "基础配色：$base · 点击色块单独覆盖，未覆盖跟随基础"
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
        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        var row: LinearLayout? = null
        tokens.forEachIndexed { index, (token, name) ->
            if (index % 2 == 0) {
                row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                grid.addView(row, LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(6f) })
            }
            val override = ov.colors[token]
            val resolved = override ?: try {
                if (baseId.isNotEmpty()) Settings.themeColor(token, fallback(token)) else fallback(token)
            } catch (_: Throwable) { fallback(token) }
            val cell = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(8f), dp(8f), dp(8f), dp(8f))
                background = GradientDrawable().apply {
                    cornerRadius = dp(10f).toFloat()
                    setColor(Color.argb(14, 0, 0, 0))
                }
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
            cell.addView(sw, LinearLayout.LayoutParams(dp(30f), dp(30f)).apply { marginEnd = dp(8f) })
            val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            texts.addView(TextView(this).apply {
                text = name
                textSize = 12.5f
                setTextColor(Themes.color(this@ThemeMixActivity, R.attr.cInk))
            })
            texts.addView(TextView(this).apply {
                text = String.format("#%08X", resolved).takeLast(6) + if (override != null) " · 已覆盖" else ""
                textSize = 10f
                setTextColor(Themes.color(this@ThemeMixActivity, R.attr.cSub))
            })
            cell.addView(texts, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            row?.addView(cell, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = if (index % 2 == 0) dp(6f) else 0
            })
        }
        body.addView(grid)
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
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(12f)
        })
    }

    private fun buildNoteTools() {
        body.addView(TextView(this).apply {
            text = "笔记 · 底部工具按钮（点按钮上传/清除图片，显示的是真实图标预览）"
            textSize = 12.5f
            setTextColor(Themes.color(this@ThemeMixActivity, R.attr.cSub))
        })
        val ov = SkinStore.load(this)
        val specs = EditorPanelSpecs.defaultTools()
        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        var row: LinearLayout? = null
        specs.forEachIndexed { i, spec ->
            if (i % 5 == 0) {
                row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                grid.addView(row, LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(8f) })
            }
            val id = "editor.tool.${spec.id}"
            val cs = ov.components[id]
            val preview = FrameLayout(this).apply {
                background = ContextCompat.getDrawable(this@ThemeMixActivity, R.drawable.bg_btn_line)
            }
            val custom = cs?.normalImage?.isNotEmpty() == true
            if (custom) {
                try {
                    val bmp = BitmapFactory.decodeFile(cs!!.normalImage)
                    if (bmp != null) {
                        preview.background = UiAssetDrawable(bmp, UiImageFit.FIT_CENTER)
                    }
                } catch (_: Throwable) {}
            } else {
                preview.addView(TextView(this@ThemeMixActivity).apply {
                    text = spec.label
                    textSize = if (spec.label.length == 1) 17f else 12f
                    gravity = Gravity.CENTER
                    setTextColor(Themes.color(this@ThemeMixActivity, R.attr.cInk))
                }, FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
                ))
            }
            val cell = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                isClickable = true
                setOnClickListener { showToolOptions(spec, id, custom) }
            }
            cell.addView(preview, LinearLayout.LayoutParams(dp(48f), dp(48f)))
            cell.addView(TextView(this@ThemeMixActivity).apply {
                text = if (spec.label.length == 1) spec.label else spec.label.take(4)
                textSize = 9.5f
                gravity = Gravity.CENTER
                setPadding(0, dp(2f), 0, 0)
                setTextColor(Themes.color(this@ThemeMixActivity, R.attr.cSub))
            })
            row?.addView(cell, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        body.addView(grid)
        body.addView(TextButton("打开自定义主题（逐控件编辑/命中区/拆掉）") {
            startActivity(android.content.Intent(this, UiEditorActivity::class.java).putExtra("mode", "edit").putExtra("page", "note"))
        })
    }

    private fun showToolOptions(spec: com.sideroca.shinian.editor.panel.PanelToolSpec, id: String, hasImage: Boolean) {
        val items = ArrayList<String>()
        items.add(if (hasImage) "更换按钮图片" else "上传按钮图片")
        if (hasImage) items.add("清除按钮图片")
        AlertDialog.Builder(this)
            .setTitle("${spec.label} · ${spec.id}")
            .setItems(items.toTypedArray()) { _, which ->
                if (which == 0) {
                    pendingToolId = id
                    pickComponentImage.launch("image/*")
                } else {
                    val cur = SkinStore.load(this)
                    val comps = HashMap(cur.components)
                    comps.remove(id)
                    SkinStore.save(this, cur.copy(components = comps))
                    buildUi()
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun buildPageControls(page: String) {
        val pageName = when (page) {
            "home" -> "首页"
            "note" -> "笔记"
            "look" -> "设置页"
            "canvas" -> "无限画布"
            else -> page
        }
        body.addView(TextView(this).apply {
            text = "$pageName · 全部已登记控件真实预览（点开改外观/命中区/拆掉；长按快速换图）"
            textSize = 12.5f
            setTextColor(Themes.color(this@ThemeMixActivity, R.attr.cSub))
        })
        val descs = UiControlRuntime.descriptors(this, page)
        val pack = UiControlRuntime.loadPack(this)
        if (descs.isEmpty()) {
            body.addView(TextView(this).apply {
                text = "这个页面还没有登记到可预览控件；进入对应页面再回来，会自动发现可点击文本/图标按钮。"
                textSize = 12.5f
                setTextColor(Themes.color(this@ThemeMixActivity, R.attr.cSub))
                setPadding(0, dp(16f), 0, dp(8f))
            })
        } else {
            val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            var row: LinearLayout? = null
            descs.forEachIndexed { i, d ->
                if (i % 4 == 0) {
                    row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                    grid.addView(row, LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = dp(8f) })
                }
                val ov = pack.overrides[d.controlId]
                val preview = FrameLayout(this).apply {
                    background = ContextCompat.getDrawable(this@ThemeMixActivity, R.drawable.bg_btn_line)
                }
                val p = ov?.visual?.normalImage?.orEmpty()
                val bmp = if (p.isNotBlank()) try { BitmapFactory.decodeFile(p) } catch (_: Throwable) { null } else null
                if (bmp != null) {
                    preview.background = UiAssetDrawable(bmp, ov?.visual?.fit ?: UiImageFit.FIT_CENTER)
                } else {
                    preview.addView(TextView(this@ThemeMixActivity).apply {
                        text = d.displayName.ifBlank { d.shortCode.ifBlank { d.controlId.takeLast(6) } }.take(4)
                        textSize = 10.5f
                        gravity = Gravity.CENTER
                        setTextColor(Themes.color(this@ThemeMixActivity, R.attr.cInk))
                        maxLines = 1
                    }, FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
                    ))
                }
                val cell = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    isClickable = true
                    setOnClickListener {
                        startActivity(android.content.Intent(this@ThemeMixActivity, UiEditorActivity::class.java)
                            .putExtra("mode", "edit").putExtra("page", page).putExtra("controlId", d.controlId))
                    }
                    setOnLongClickListener {
                        pendingToolId = d.controlId
                        pickComponentImage.launch("image/*")
                        true
                    }
                }
                cell.addView(preview, LinearLayout.LayoutParams(dp(56f), dp(46f)))
                cell.addView(TextView(this@ThemeMixActivity).apply {
                    text = d.shortCode.ifBlank { "—" }
                    textSize = 9.5f
                    setPadding(0, dp(2f), 0, 0)
                    setTextColor(Themes.color(this@ThemeMixActivity, R.attr.cSub))
                })
                row?.addView(cell, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            }
            body.addView(grid)
        }
        body.addView(TextButton("打开自定义主题编辑该页") {
            startActivity(android.content.Intent(this, UiEditorActivity::class.java).putExtra("mode", "edit").putExtra("page", page))
        })
        body.addView(TextButton("打开自定义主题总入口") {
            startActivity(android.content.Intent(this, com.sideroca.shinian.ui.UiCustomHomeActivity::class.java))
        })
    }

    private fun TextButton(label: String, onClick: () -> Unit): TextView = TextView(this).apply {
        text = label
        textSize = 13.5f
        gravity = Gravity.CENTER
        setTextColor(Themes.color(this@ThemeMixActivity, R.attr.cInk))
        setPadding(dp(10f), dp(12f), dp(10f), dp(12f))
        background = ContextCompat.getDrawable(this@ThemeMixActivity, R.drawable.bg_btn_line)
        setOnClickListener { onClick() }
    }.also {
        it.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(12f) }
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

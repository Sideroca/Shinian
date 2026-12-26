package com.sideroca.shinian

import android.graphics.Bitmap
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import java.io.File

/** 文件夹按钮 · 外观设置页：形状 / 大小 / 颜色（色库点选），实时预览。 */
class ButtonStyleActivity : AppCompatActivity() {

    private val d by lazy { resources.displayMetrics.density }
    private fun dp(v: Float) = (v * d).toInt()

    private val shapes = arrayOf(
        "" to "长条",
        "circle" to "圆形", "roundrect" to "圆角方", "cut" to "切角",
        "triangle" to "三角", "rect" to "竖长方", "pill" to "胶囊",
        "diamond" to "菱形", "hexagon" to "六边形", "trapezoid" to "梯形",
        "parallelogram" to "平行四边", "arch" to "拱形", "bookmark" to "书签",
        "dogear" to "折角", "bubble" to "气泡", "stack" to "双卡叠", "stamp" to "邮票",
        "image" to "自定义图片"
    )

    private lateinit var previewBox: FrameLayout

    /** 选一张图 → 居中裁成正方形 512 → folder_icon.png，并启用自定义文件夹图标 */
    private val pickFolderIcon =
        registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
            if (uri != null) saveFolderIcon(uri)
        }

    private fun launchFolderIconPicker() {
        try {
            pickFolderIcon.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        } catch (t: Throwable) {
            Logs.e("ButtonStyleActivity", t, "打开相册失败")
            Toast.makeText(this, "打开相册失败", Toast.LENGTH_SHORT).show()
        }
    }

    private fun saveFolderIcon(uri: Uri) {
        try {
            val src = File(cacheDir, "folder_icon_src")
            contentResolver.openInputStream(uri)?.use { input ->
                src.outputStream().use { out -> input.copyTo(out) }
            } ?: throw IllegalStateException("无法读取图片")
            val bmp = Settings.decode(src.absolutePath, 1024) ?: throw IllegalStateException("图片解码失败")
            val side = minOf(bmp.width, bmp.height).coerceAtLeast(1)
            val sx = (bmp.width - side) / 2
            val sy = (bmp.height - side) / 2
            val sq = Bitmap.createBitmap(bmp, sx, sy, side, side)
            val out = Bitmap.createScaledBitmap(sq, 512, 512, true)
            Settings.folderIconFile(this).outputStream().use { os ->
                out.compress(Bitmap.CompressFormat.PNG, 100, os)
            }
            Settings.setFolderShape("image")
            buildShapeGrid()
            refreshPreview()
            Toast.makeText(this, "已应用自定义文件夹图标", Toast.LENGTH_SHORT).show()
        } catch (t: Throwable) {
            Logs.e("ButtonStyleActivity", t, "保存文件夹图标失败")
            Toast.makeText(this, "图片读取失败", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        Themes.applyTheme(this)
        super.onCreate(savedInstanceState)
        Settings.init(this)
        setContentView(R.layout.activity_button_style)
        Settings.applyStatusBar(this, "page")
        previewBox = findViewById(R.id.previewBox)
        findViewById<TextView>(R.id.tvBackS).setOnClickListener { finish() }
        buildShapeGrid()
        buildSizeRow()
        buildColorGrid()
        refreshPreview()
    }

    private fun cellBg(selected: Boolean): GradientDrawable = GradientDrawable().apply {
        cornerRadius = dp(10f).toFloat()
        if (selected) {
            setColor(Themes.color(this@ButtonStyleActivity, R.attr.cBg))
            setStroke(dp(2f), Themes.color(this@ButtonStyleActivity, R.attr.cAccent))
        } else {
            setColor(Themes.color(this@ButtonStyleActivity, R.attr.cCard))
            setStroke(dp(1f), Themes.color(this@ButtonStyleActivity, R.attr.cLine))
        }
    }

    private fun buildShapeGrid() {
        val grid = findViewById<GridLayout>(R.id.shapeGrid)
        grid.removeAllViews()
        val sel = Settings.folderShape()
        val color = Settings.folderColor()
        for (pair in shapes) {
            val value = pair.first
            val label = pair.second
            val cell = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(2f), dp(8f), dp(2f), dp(4f))
                background = cellBg(value == sel)
                isClickable = true
                setOnClickListener {
                    if (value == "image") {
                        val f = Settings.folderIconFile(this@ButtonStyleActivity)
                        if (f.exists() && f.length() > 100 && Settings.folderShape() != "image") {
                            Settings.setFolderShape("image")
                            buildShapeGrid()
                            refreshPreview()
                        } else {
                            launchFolderIconPicker()
                        }
                    } else {
                        Settings.setFolderShape(value)
                        buildShapeGrid()
                        refreshPreview()
                    }
                }
            }
            val iconSize = dp(32f)
            val ilp = LinearLayout.LayoutParams(iconSize, iconSize)
            ilp.gravity = Gravity.CENTER_HORIZONTAL
            val icon: android.view.View = if (value == "image") {
                val f = Settings.folderIconFile(this@ButtonStyleActivity)
                val bmp = if (f.exists()) Settings.decode(f.absolutePath, 160) else null
                if (bmp != null) {
                    ImageView(this).apply {
                        scaleType = ImageView.ScaleType.CENTER_CROP
                        setImageBitmap(bmp)
                        clipToOutline = true
                        outlineProvider = object : android.view.ViewOutlineProvider() {
                            override fun getOutline(v: android.view.View, o: android.graphics.Outline) {
                                o.setRoundRect(0, 0, v.width, v.height, 0.22f * v.width)
                            }
                        }
                    }
                } else {
                    TextView(this).apply {
                        text = "＋"
                        textSize = 17f
                        gravity = Gravity.CENTER
                        setTextColor(Themes.color(this@ButtonStyleActivity, R.attr.cSub))
                        background = GradientDrawable().apply {
                            cornerRadius = dp(8f).toFloat()
                            setColor(Themes.color(this@ButtonStyleActivity, R.attr.cCard))
                            setStroke(dp(1f), Themes.color(this@ButtonStyleActivity, R.attr.cLine))
                        }
                    }
                }
            } else {
                android.view.View(this).apply {
                    background = if (value.isEmpty()) {
                        FolderShapeDrawable("bar", color, dp(1f).toFloat())
                    } else {
                        FolderShapeDrawable(value, color, dp(1f).toFloat())
                    }
                }
            }
            icon.layoutParams = ilp
            val tv = TextView(this).apply {
                text = label
                textSize = 9f
                setTextColor(Themes.color(this@ButtonStyleActivity, R.attr.cSub))
                gravity = Gravity.CENTER
                maxLines = 1
            }
            cell.addView(icon)
            cell.addView(tv)
            val glp = GridLayout.LayoutParams()
            glp.width = 0
            glp.height = dp(64f)
            glp.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
            glp.setMargins(dp(3f), dp(3f), dp(3f), dp(3f))
            cell.layoutParams = glp
            grid.addView(cell)
        }
    }

    private fun buildSizeRow() {
        val row = findViewById<LinearLayout>(R.id.sizeRow)
        row.removeAllViews()
        val cur = Settings.folderSizeDp()
        for (pair in arrayOf(44 to "小", 52 to "标准", 60 to "大")) {
            val tv = TextView(this).apply {
                text = pair.second + " " + pair.first
                textSize = 13f
                setTextColor(Themes.color(this@ButtonStyleActivity, R.attr.cInk))
                gravity = Gravity.CENTER
                setPadding(dp(18f), dp(8f), dp(18f), dp(8f))
                background = cellBg(pair.first == cur)
                isClickable = true
                setOnClickListener {
                    Settings.setFolderSizeDp(pair.first)
                    buildSizeRow()
                    buildShapeGrid()
                    refreshPreview()
                }
            }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            lp.marginEnd = dp(10f)
            row.addView(tv, lp)
        }
    }

    private fun buildColorGrid() {
        val grid = findViewById<GridLayout>(R.id.colorGrid)
        grid.removeAllViews()
        val cur = Settings.folderColor()
        val items = ArrayList<Pair<String, Int>>()
        items.add("素笺 · 默认" to 0)
        items.addAll(FolderPalette.COLORS)
        for (pair in items) {
            val name = pair.first
            val color = pair.second
            val cell = FrameLayout(this)
            cell.isClickable = true
            val sw = android.view.View(this)
            val sz = dp(30f)
            val lp = FrameLayout.LayoutParams(sz, sz)
            lp.gravity = Gravity.CENTER
            sw.layoutParams = lp
            sw.background = GradientDrawable().apply {
                cornerRadius = dp(9f).toFloat()
                if (color == 0) {
                    setColor(Themes.color(this@ButtonStyleActivity, R.attr.cCard))
                    setStroke(dp(1f), Themes.color(this@ButtonStyleActivity, R.attr.cLine))
                } else {
                    setColor(color)
                }
            }
            cell.addView(sw)
            cell.background = cellBg(color == cur)
            cell.setOnClickListener {
                Settings.setFolderColor(color)
                buildColorGrid()
                buildShapeGrid()
                refreshPreview()
                Toast.makeText(this, name, Toast.LENGTH_SHORT).show()
            }
            val glp = GridLayout.LayoutParams()
            glp.width = 0
            glp.height = dp(44f)
            glp.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
            glp.setMargins(dp(2f), dp(2f), dp(2f), dp(2f))
            cell.layoutParams = glp
            grid.addView(cell)
        }
    }

    private fun refreshPreview() {
        previewBox.removeAllViews()
        val shape = Settings.folderShape()
        val S = Settings.folderSizeDp()
        val color = Settings.folderColor()
        val name = "剧情"
        val basePx = dp(S.toFloat()).toFloat()

        val v = LinearLayout(this)
        if (shape == "image") {
            // 自定义图片图标预览
            v.orientation = LinearLayout.VERTICAL
            v.gravity = Gravity.CENTER
            val iconSide = dp(S.toFloat()).coerceAtLeast(1)
            val iv = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                clipToOutline = true
                outlineProvider = object : android.view.ViewOutlineProvider() {
                    override fun getOutline(vv: android.view.View, o: android.graphics.Outline) {
                        o.setRoundRect(0, 0, vv.width, vv.height, 0.22f * vv.width)
                    }
                }
                val f = Settings.folderIconFile(this@ButtonStyleActivity)
                val bmp = if (f.exists()) Settings.decode(f.absolutePath, 512) else null
                if (bmp != null) setImageBitmap(bmp)
                else background = FolderShapeDrawable("roundrect", color, dp(1f).toFloat())
            }
            v.addView(iv, LinearLayout.LayoutParams(iconSide, iconSide))
            val tv = TextView(this).apply {
                text = name
                gravity = Gravity.CENTER
                maxLines = 1
                typeface = android.graphics.Typeface.create("serif", android.graphics.Typeface.NORMAL)
                setTextColor(Themes.color(this@ButtonStyleActivity, R.attr.cInk))
                setTextSize(TypedValue.COMPLEX_UNIT_PX, (basePx * 0.24f).coerceAtLeast(10f))
            }
            v.addView(tv)
            val fp = FolderStyle.iconFootprint(basePx, "image", name)
            val lp = FrameLayout.LayoutParams(fp[0], fp[1])
            lp.gravity = Gravity.CENTER
            previewBox.addView(v, lp)
            return
        }
        if (shape.isEmpty()) {
            // 长条（吃颜色与大小；默认 = 素笺观感；不显示数字计数）
            val basePx = dp(S.toFloat()).toFloat()
            v.orientation = LinearLayout.HORIZONTAL
            v.gravity = Gravity.CENTER_VERTICAL
            v.background = FolderShapeDrawable("bar", color, dp(1f).toFloat())
            v.setPadding(dp(S * 0.42f), 0, dp(S * 0.30f), 0)
            val nameColor = FolderStyle.textColor(color)
            val nm = TextView(this).apply {
                text = name
                setTextSize(TypedValue.COMPLEX_UNIT_PX, FolderStyle.fontPx(basePx, "bar", name))
                setTextColor(nameColor)
                maxLines = 1
                setTypeface(android.graphics.Typeface.create("serif", android.graphics.Typeface.NORMAL))
            }
            v.addView(nm, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            val fp = FolderStyle.barFootprint(basePx, name)
            val lp = FrameLayout.LayoutParams(fp[0], fp[1])
            lp.gravity = Gravity.CENTER
            previewBox.addView(v, lp)
            return
        }

        v.orientation = LinearLayout.VERTICAL
        v.gravity = Gravity.CENTER
        v.background = FolderShapeDrawable(shape, color, dp(1f).toFloat())
        if (shape == "triangle") {
            v.setPadding(0, dp(S * 0.30f), 0, 0)
        }
        val tv = TextView(this).apply {
            text = name
            gravity = Gravity.CENTER
            maxLines = 1
            setTypeface(android.graphics.Typeface.create("serif", android.graphics.Typeface.NORMAL))
            setTextColor(FolderStyle.textColor(color))
            setTextSize(TypedValue.COMPLEX_UNIT_PX, FolderStyle.fontPx(basePx, shape, name))
        }
        v.addView(tv)
        val fp = FolderStyle.footprint(shape, basePx, dp(34f))
        val lp = FrameLayout.LayoutParams(fp[0], fp[1])
        lp.gravity = Gravity.CENTER
        previewBox.addView(v, lp)
    }
}

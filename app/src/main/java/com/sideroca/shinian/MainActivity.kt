package com.sideroca.shinian

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import java.io.File

class MainActivity : AppCompatActivity() {

    private val d by lazy { resources.displayMetrics.density }
    private fun dp(v: Float) = (v * d).toInt()

    private var firstRows = true
    private var animIndex = 0

    private lateinit var lookBar: LookBar
    private val pickWall = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) startCropFor(uri)
    }
    private val cropResult = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == RESULT_OK) {
            Settings.setWall("page", "custom")
            lookBar.rebuild()
            applyLook()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Settings.init(this)
        Repo.init(this)
        setContentView(R.layout.activity_main)

        lookBar = LookBar(this, "page", { applyLook() }, { pickWall.launch("image/*") })
        lookBar.attach(findViewById(R.id.lookInner))
        findViewById<TextView>(R.id.btnAppear).setOnClickListener { toggleLook() }
        Touch.pressLift(findViewById(R.id.btnAppear), 0.95f, 1.5f)
        findViewById<TextView>(R.id.lookClose).setOnClickListener { toggleLook() }

        val box = findViewById<LinearLayout>(R.id.rowsBox)
        val lpBox = box.layoutParams as LinearLayout.LayoutParams
        lpBox.topMargin = (resources.displayMetrics.heightPixels * 0.16f).toInt() + dp(28f)
        box.layoutParams = lpBox

        applyLook()
        fillRows()
    }

    override fun onResume() {
        super.onResume()
        applyLook()
        fillRows()
    }

    // ===== 文件夹行：动态打包（首行 3 个，之后每行 4 个；放不下自动另起行） =====
    private fun fillRows() {
        val names = Repo.folderNames()
        val counts = HashMap<String, Int>()
        Repo.counts().forEach { counts[it.folder] = it.cnt }
        val total = counts.values.sum()
        findViewById<TextView>(R.id.tvInfo).text =
            "v" + BuildConfig.VERSION_NAME + " · 共 " + total + " 条 · 本机存储"

        val box = findViewById<LinearLayout>(R.id.rowsBox)
        box.removeAllViews()
        animIndex = 0

        val avail = resources.displayMetrics.widthPixels - dp(24f)
        val caps = intArrayOf(3, 4, 4, 4, 4, 4, 4, 4, 4)
        var capI = 0
        var row: LinearLayout? = null
        var inRow = 0
        var rowUse = 0f

        fun startRow() {
            val r = LinearLayout(this)
            r.orientation = LinearLayout.HORIZONTAL
            r.gravity = Gravity.CENTER
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            lp.topMargin = if (box.childCount == 0) 0 else dp(12f)
            r.layoutParams = lp
            box.addView(r)
            row = r
            inRow = 0
            rowUse = 0f
        }

        for (name in names) {
            val w = blockWidth(name)
            val cap = caps[minOf(capI, caps.size - 1)]
            if (row == null || inRow >= cap || rowUse + w + dp(9f) > avail) {
                if (row != null) capI = minOf(capI + 1, caps.size - 1)
                startRow()
            }
            val blk = makeFolderBlock(name, counts[name] ?: 0)
            val lp = LinearLayout.LayoutParams(w, dp(46f))
            lp.marginStart = dp(4.5f)
            lp.marginEnd = dp(4.5f)
            blk.layoutParams = lp
            row?.addView(blk)
            inRow++
            rowUse += w + dp(9f)
        }

        val addW = dp(56f)
        val cap = caps[minOf(capI, caps.size - 1)]
        if (row == null || inRow >= cap || rowUse + addW + dp(9f) > avail) {
            startRow()
        }
        val add = makeAddBlock()
        val lpA = LinearLayout.LayoutParams(addW, dp(46f))
        lpA.marginStart = dp(4.5f)
        lpA.marginEnd = dp(4.5f)
        add.layoutParams = lpA
        row?.addView(add)

        firstRows = false
    }

    private fun blockWidth(name: String): Int {
        val tp = android.graphics.Paint()
        tp.typeface = android.graphics.Typeface.create("serif", android.graphics.Typeface.NORMAL)
        tp.textSize = 15f * resources.displayMetrics.scaledDensity
        val w = tp.measureText(name) + dp(48f)
        return w.toInt().coerceIn(dp(64f), dp(132f))
    }

    private fun makeFolderBlock(name: String, count: Int): LinearLayout {
        val block = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_block)
            setPadding(dp(12f), 0, dp(12f), 0)
            isClickable = true
            isFocusable = true
        }
        val nameView = TextView(this).apply {
            text = name
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.ink))
            textSize = 15f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setTypeface(android.graphics.Typeface.create("serif", android.graphics.Typeface.NORMAL))
        }
        val countView = TextView(this).apply {
            text = String.format("%02d", count)
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.sub))
            textSize = 10.5f
            letterSpacing = 0.1f
        }
        block.addView(nameView, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        block.addView(countView)
        block.setOnClickListener {
            startActivity(Intent(this, FolderActivity::class.java).putExtra("name", name))
        }
        block.translationZ = dp(1f).toFloat()
        Touch.pressLift(block, 0.96f, 1f)
        if (firstRows) {
            block.alpha = 0f
            block.translationY = dp(14f).toFloat()
            block.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(280)
                .setStartDelay((animIndex * 46).toLong())
                .setInterpolator(android.view.animation.DecelerateInterpolator())
                .start()
        }
        animIndex++
        return block
    }

    private fun makeAddBlock(): TextView {
        val v = TextView(this).apply {
            text = "＋"
            textSize = 17f
            gravity = Gravity.CENTER
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.ink))
            background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_btn_line)
            isClickable = true
            setOnClickListener { askNewFolder() }
        }
        v.translationZ = dp(1.5f).toFloat()
        Touch.pressLift(v, 0.94f, 1.5f)
        return v
    }

    private fun askNewFolder() {
        val input = EditText(this).apply {
            hint = "文件夹名（最多 6 个字）"
            isSingleLine = true
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.ink))
            setHintTextColor(ContextCompat.getColor(this@MainActivity, R.color.sub))
        }
        val wrap = LinearLayout(this)
        wrap.setPadding(dp(20f), dp(10f), dp(20f), 0)
        wrap.addView(
            input,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )
        AlertDialog.Builder(this)
            .setTitle("新建文件夹")
            .setView(wrap)
            .setPositiveButton("创建") { _, _ ->
                if (Repo.addFolder(input.text.toString())) {
                    fillRows()
                } else {
                    Toast.makeText(this, "名字不行（空 / 重复 / 超过 6 字）", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun applyLook() {
        Settings.applyLook(
            this, "page",
            findViewById<ImageView>(R.id.bgImage),
            findViewById<View>(R.id.bgBase),
            findViewById<View>(R.id.bgScrim)
        )
        val w = Settings.wall("page")
        val deco = w == "none" || w == "0"
        findViewById<View>(R.id.markView).visibility = if (deco) View.VISIBLE else View.GONE
        findViewById<View>(R.id.hairLine).visibility = if (deco) View.VISIBLE else View.GONE
    }

    private fun toggleLook() {
        val p = findViewById<LinearLayout>(R.id.lookPanel)
        p.visibility = if (p.visibility == View.VISIBLE) View.GONE else View.VISIBLE
    }

    private fun startCropFor(uri: Uri) {
        try {
            val src = File(cacheDir, "crop_src_page.jpg")
            contentResolver.openInputStream(uri)?.use { input ->
                src.outputStream().use { out -> input.copyTo(out) }
            }
            cropResult.launch(
                Intent(this, CropActivity::class.java)
                    .putExtra("src", src.absolutePath)
                    .putExtra("target", "page")
            )
        } catch (e: Exception) {
            Toast.makeText(this, "图片读取失败", Toast.LENGTH_SHORT).show()
        }
    }
}

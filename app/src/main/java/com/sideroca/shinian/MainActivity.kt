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

        lookBar = LookBar(this, { Settings.wall("page") }, { Settings.setWall("page", it) }, "page", { Settings.customFile(this, "page") }, { applyLook() }, { pickWall.launch("image/*") })
        lookBar.attach(findViewById(R.id.lookInner))
        findViewById<TextView>(R.id.btnAppear).setOnClickListener { toggleLook() }
        Touch.press(findViewById(R.id.btnAppear), 0.95f)
        findViewById<TextView>(R.id.lookClose).setOnClickListener { toggleLook() }
        val fab = findViewById<TextView>(R.id.fabAdd)
        fab.setOnClickListener { askNewFolder() }
        Touch.press(fab, 0.92f)

        val box = findViewById<LinearLayout>(R.id.rowsBox)
        val lpBox = box.layoutParams as LinearLayout.LayoutParams
        lpBox.topMargin = (resources.displayMetrics.heightPixels * 0.16f).toInt() + dp(28f)
        box.layoutParams = lpBox

        applyLook()
        fillRows()

        val crash = getSharedPreferences("crash", MODE_PRIVATE).getString("last", null)
        if (!crash.isNullOrEmpty()) {
            showCrashDialog(crash)
        }
    }

    private fun showCrashDialog(trace: String) {
        val tv = TextView(this).apply {
            text = trace
            textSize = 10f
            typeface = android.graphics.Typeface.MONOSPACE
            setTextIsSelectable(true)
            setPadding(dp(16f), dp(12f), dp(16f), dp(12f))
        }
        val sv = android.widget.ScrollView(this)
        sv.addView(tv)
        com.sideroca.shinian.App::class.java // 引用保住，避免未用警告（无实际作用）
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("上次崩溃日志（请截图发我）")
            .setView(sv)
            .setPositiveButton("复制") { _, _ ->
                val cm = getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                cm.setPrimaryClip(android.content.ClipData.newPlainText("crash", trace))
                Toast.makeText(this, "已复制，粘贴发我即可", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("清除") { _, _ ->
                getSharedPreferences("crash", MODE_PRIVATE).edit().remove("last").apply()
            }
            .setCancelable(false)
            .show()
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

        // 「＋」搬到右下角（悬浮按钮）：首次入场给个弹入
        val fab = findViewById<TextView>(R.id.fabAdd)
        if (firstRows) {
            fab.alpha = 0f
            fab.scaleX = 0.9f
            fab.scaleY = 0.9f
            fab.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(280)
                .setStartDelay((animIndex * 46 + 120).toLong())
                .setInterpolator(android.view.animation.DecelerateInterpolator())
                .start()
        }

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
        block.setOnLongClickListener {
            confirmDeleteFolder(name)
            true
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

    private fun confirmDeleteFolder(name: String) {
        val n = Repo.inFolder(name).size
        val msg = if (n > 0) "其中的 " + n + " 条笔记会一起删除。" else "这个文件夹是空的。"
        AlertDialog.Builder(this)
            .setTitle("删除文件夹「" + name + "」？")
            .setMessage(msg)
            .setPositiveButton("删除") { _, _ ->
                Repo.deleteFolder(name)
                Toast.makeText(this, "已删除「" + name + "」", Toast.LENGTH_SHORT).show()
                fillRows()
            }
            .setNegativeButton("取消", null)
            .show()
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
        val show = p.visibility != View.VISIBLE
        p.visibility = if (show) View.VISIBLE else View.GONE
        findViewById<View>(R.id.fabAdd).visibility = if (show) View.GONE else View.VISIBLE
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

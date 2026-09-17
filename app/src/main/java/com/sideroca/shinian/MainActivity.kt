package com.sideroca.shinian

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import android.view.View
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import java.io.File

class MainActivity : AppCompatActivity() {

    private data class Folder(val name: String, val w: Int)

    private val row1 = listOf(
        Folder("剧情", 106), Folder("角色", 88), Folder("系统", 112)
    )
    private val row2 = listOf(
        Folder("素材", 74), Folder("待遴选", 92), Folder("闪译", 78), Folder("杂想", 80)
    )

    private val d by lazy { resources.displayMetrics.density }
    private fun dp(v: Float) = (v * d).toInt()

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
        findViewById<TextView>(R.id.lookClose).setOnClickListener { toggleLook() }
        applyLook()
        fillRows()
        // 文件夹块整体下移：屏幕高度的 16%
        val row1v = findViewById<LinearLayout>(R.id.row1)
        val lpRow1 = row1v.layoutParams as LinearLayout.LayoutParams
        lpRow1.topMargin = (resources.displayMetrics.heightPixels * 0.16f).toInt() + dp(28f)
        row1v.layoutParams = lpRow1
    }

    override fun onResume() {
        super.onResume()
        applyLook()
        fillRows()
    }

    private fun fillRows() {
        val counts = HashMap<String, Int>()
        Repo.counts().forEach { counts[it.folder] = it.cnt }
        fillRow(findViewById(R.id.row1), row1, counts)
        fillRow(findViewById(R.id.row2), row2, counts)
    }

    private fun fillRow(row: LinearLayout, items: List<Folder>, counts: Map<String, Int>) {
        row.removeAllViews()
        for (f in items) {
            val block = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_block)
                setPadding(dp(12f), 0, dp(12f), 0)
                isClickable = true
                isFocusable = true
            }
            val lp = LinearLayout.LayoutParams(dp(f.w.toFloat()), dp(44f))
            lp.marginStart = dp(4.5f)
            lp.marginEnd = dp(4.5f)
            block.layoutParams = lp

            val name = TextView(this).apply {
                text = f.name
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.ink))
                textSize = 14.5f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
            }
            val count = TextView(this).apply {
                text = String.format("%02d", counts[f.name] ?: 0)
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.sub))
                textSize = 10.5f
            }
            block.addView(name)
            block.addView(TextView(this), LinearLayout.LayoutParams(0, 0, 1f))
            block.addView(count)
            block.setOnClickListener {
                startActivity(
                    Intent(this, FolderActivity::class.java).putExtra("name", f.name)
                )
            }
            row.addView(block)
        }
    }

    private fun applyLook() {
        Settings.applyLook(
            this, "page",
            findViewById<ImageView>(R.id.bgImage),
            findViewById<View>(R.id.bgBase),
            findViewById<View>(R.id.bgScrim)
        )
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

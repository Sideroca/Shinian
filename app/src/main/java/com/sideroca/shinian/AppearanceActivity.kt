package com.sideroca.shinian

import android.content.Intent
import android.graphics.Outline
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import java.io.File

class AppearanceActivity : AppCompatActivity() {

    private var target = "page"
    private var pickTarget = "page"

    private val pickWall = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) saveCustom(pickTarget, uri)
    }

    private val cropResult = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == RESULT_OK) {
            Settings.setWall(pickTarget, "custom")
            toast("壁纸已设置")
            refresh()
        }
    }

    private val d by lazy { resources.displayMetrics.density }
    private fun dp(v: Float) = (v * d).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Settings.init(this)
        target = intent.getStringExtra("target") ?: "page"
        setContentView(R.layout.activity_appearance)
        Settings.applyStatusBar(this, "page")

        findViewById<TextView>(R.id.tvBackA).setOnClickListener { finish() }
        findViewById<TextView>(R.id.chipPage).setOnClickListener {
            target = "page"
            refresh()
        }
        findViewById<TextView>(R.id.chipNote).setOnClickListener {
            target = "note"
            refresh()
        }

        val slider = findViewById<SeekBar>(R.id.scrimBar)
        slider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                findViewById<TextView>(R.id.scrimVal).text = p.toString() + "%"
                Settings.setScrim(target, p)
            }

            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })

        refresh()
    }

    private fun saveCustom(t: String, uri: Uri) {
        try {
            val src = File(cacheDir, "crop_src.jpg")
            contentResolver.openInputStream(uri)?.use { input ->
                src.outputStream().use { out -> input.copyTo(out) }
            }
            pickTarget = t
            cropResult.launch(
                Intent(this, CropActivity::class.java)
                    .putExtra("src", src.absolutePath)
                    .putExtra("target", t)
            )
        } catch (e: Exception) {
            toast("图片读取失败，换一张试试")
        }
    }

    private fun refresh() {
        findViewById<TextView>(R.id.chipPage).background =
            ContextCompat.getDrawable(this, if (target == "page") R.drawable.bg_chip_on else R.drawable.bg_badge)
        findViewById<TextView>(R.id.chipNote).background =
            ContextCompat.getDrawable(this, if (target == "note") R.drawable.bg_chip_on else R.drawable.bg_badge)

        val row = findViewById<LinearLayout>(R.id.swRow)
        // ★ 保住横向位置（诊断出自子窗：症状与 LookBar 同源）。
        //   refresh() 会 removeAllViews 重建整条 → 内容一短，滚动就被夹回 0 → 弹回最左。
        val hsv = row.parent as? android.widget.HorizontalScrollView
        val keep = hsv?.scrollX ?: 0
        row.removeAllViews()
        Settings.presetNames.forEachIndexed { i, nm ->
            row.addView(buildSwatch(i, nm))
        }
        row.addView(buildCustomSwatch())
        hsv?.post { hsv.scrollTo(keep, 0) }

        val slider = findViewById<SeekBar>(R.id.scrimBar)
        val p = Settings.scrim(target)
        slider.progress = p
        findViewById<TextView>(R.id.scrimVal).text = p.toString() + "%"
    }

    private fun label(text: String) = TextView(this).apply {
        this.text = text
        textSize = 10.5f
        setTextColor(ContextCompat.getColor(this@AppearanceActivity, R.color.ink))
        gravity = Gravity.CENTER
    }

    private fun buildSwatch(i: Int, name: String): LinearLayout {
        val sel = Settings.wall(target) == i.toString()
        val cell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            isClickable = true
            setOnClickListener {
                Settings.setWall(target, i.toString())
                refresh()
            }
        }
        val box = View(this)
        box.layoutParams = LinearLayout.LayoutParams(dp(46f), dp(58f))
        box.background = Settings.boxDrawable(i, sel, d)
        val lab = label(name)
        lab.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).also { it.topMargin = dp(4f) }
        cell.addView(box)
        cell.addView(lab)
        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        lp.marginEnd = dp(8f)
        cell.layoutParams = lp
        return cell
    }

    private fun buildCustomSwatch(): LinearLayout {
        val sel = Settings.wall(target) == "custom"
        val cell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            isClickable = true
            setOnClickListener {
                pickTarget = target
                pickWall.launch("image/*")
            }
        }
        val holder = FrameLayout(this)
        holder.layoutParams = LinearLayout.LayoutParams(dp(46f), dp(58f))
        holder.background = Settings.boxDrawable(0, sel, d)
        holder.clipToOutline = true
        holder.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, o: Outline) {
                o.setRoundRect(0, 0, v.width, v.height, 10 * d)
            }
        }
        val f = Settings.customFile(this, target)
        if (f.exists()) {
            val img = ImageView(this)
            img.scaleType = ImageView.ScaleType.CENTER_CROP
            img.setImageBitmap(Settings.decode(f.absolutePath, 512))
            holder.addView(img, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            ))
        } else {
            val plus = TextView(this).apply {
                this.text = "＋"
                textSize = 18f
                setTextColor(ContextCompat.getColor(this@AppearanceActivity, R.color.sub))
                gravity = Gravity.CENTER
            }
            holder.addView(plus, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            ))
        }
        val lab = label("相册")
        lab.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).also { it.topMargin = dp(4f) }
        cell.addView(holder)
        cell.addView(lab)
        return cell
    }

    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_SHORT).show()
}

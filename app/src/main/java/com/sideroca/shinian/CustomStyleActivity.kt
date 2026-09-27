package com.sideroca.shinian

import android.net.Uri
import android.os.Bundle
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity

/** 自定义外观：光标样式 / 删除音效（都支持从文件导入） */
class CustomStyleActivity : AppCompatActivity() {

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
    }

    private fun updateCursor() {
        val big = findViewById<ImageView>(R.id.ivCursor)
        val d = Cursors.previewDrawable(this)
        big.setImageDrawable(d)
        big.alpha = if (d == null) 0.25f else 1f
        findViewById<TextView>(R.id.tvCursorState).text = when (Settings.cursorStyle()) {
            "custom" ->
                if (Cursors.customFile(this).exists()) "当前：自定义（导入图片）"
                else "当前：自定义图片缺失，已回退系统默认"
            "torch" -> "当前：火把（内置）"
            else -> "当前：系统默认"
        }
    }

    private fun updateSound() {
        findViewById<TextView>(R.id.tvSoundState).text = when {
            Settings.burnSound() == "custom" && BurnSound.customFile(this) != null -> "当前：自定义（导入音频）"
            Settings.burnSound() == "custom" -> "当前：自定义文件缺失，已回退内置"
            else -> "当前：内置 · 篝火噼啪"
        }
    }
}

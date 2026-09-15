package com.sideroca.shinian

import android.os.Bundle
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

class NoteActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_note)

        findViewById<TextView>(R.id.tvBack2).setOnClickListener { finish() }
        findViewById<TextView>(R.id.tvTitle2).text = intent.getStringExtra("title") ?: ""
        findViewById<TextView>(R.id.tvTag2).text = intent.getStringExtra("tag") ?: ""
        findViewById<TextView>(R.id.tvBody2).text = intent.getStringExtra("body") ?: ""
        Toast.makeText(this, "全屏阅读 · 编辑器下一版见", Toast.LENGTH_SHORT).show()
    }
}

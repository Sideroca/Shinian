package com.sideroca.shinian

import android.content.Intent
import android.os.Bundle
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class NoteActivity : AppCompatActivity() {

    private var index = -1

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_note)
        index = intent.getIntExtra("index", -1)
        if (index < 0 || index >= Data.notes.size) {
            finish()
            return
        }
        findViewById<TextView>(R.id.tvBack2).setOnClickListener { finish() }
        findViewById<TextView>(R.id.tvEdit).setOnClickListener {
            startActivity(Intent(this, EditActivity::class.java).putExtra("index", index))
        }
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    private fun render() {
        val n = Data.notes.getOrNull(index) ?: return
        findViewById<TextView>(R.id.tvTitle2).text = n.title
        findViewById<TextView>(R.id.tvTag2).text = n.tag
        findViewById<TextView>(R.id.tvBody2).text = n.content
    }
}

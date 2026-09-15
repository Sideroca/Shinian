package com.sideroca.shinian

import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

class FolderActivity : AppCompatActivity() {

    private val notes = listOf(
        "主角失忆的第二种处理", "开场十分钟", "第二章 · 雨夜", "动机藏三层",
        "对白节奏笔记", "道具与伞", "主题词：雨", "下章待办"
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_folder)

        val name = intent.getStringExtra("name") ?: "文件夹"
        val count = intent.getIntExtra("count", notes.size)
        findViewById<TextView>(R.id.tvFolderName).text = name
        findViewById<TextView>(R.id.tvBack).setOnClickListener { finish() }

        val d = resources.displayMetrics.density
        val col = findViewById<LinearLayout>(R.id.stackCol)
        notes.take(count.coerceAtMost(notes.size)).forEachIndexed { i, title ->
            val card = TextView(this).apply {
                text = title
                setTextColor(ContextCompat.getColor(this@FolderActivity, R.color.ink))
                textSize = 13f
                gravity = Gravity.TOP
                setPadding((14 * d).toInt(), (9 * d).toInt(), (14 * d).toInt(), 0)
                background = ContextCompat.getDrawable(this@FolderActivity, R.drawable.bg_card)
                isClickable = true
                setOnClickListener {
                    Toast.makeText(this@FolderActivity, "「" + title + "」编辑器 · 下一版见", Toast.LENGTH_SHORT).show()
                }
            }
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (92 * d).toInt())
            if (i > 0) lp.topMargin = -(60 * d).toInt()
            card.layoutParams = lp
            col.addView(card)
        }
    }
}

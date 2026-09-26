package com.sideroca.shinian

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.SpannableString
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

/** 全文搜索：标题 + 正文；结果带命中高亮，点进直达。 */
class SearchActivity : AppCompatActivity() {

    private val d by lazy { resources.displayMetrics.density }
    private fun dp(v: Float) = (v * d).toInt()

    private lateinit var etSearch: EditText
    private lateinit var box: LinearLayout
    private val handler = Handler(Looper.getMainLooper())
    private var pending: Runnable? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Settings.init(this)
        Repo.init(this)
        setContentView(R.layout.activity_search)
        etSearch = findViewById(R.id.etSearch)
        box = findViewById(R.id.searchBox)
        findViewById<TextView>(R.id.tvBackSearch).setOnClickListener { finish() }

        etSearch.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                pending?.let { handler.removeCallbacks(it) }
                val r = Runnable { runSearch(etSearch.text.toString().trim()) }
                pending = r
                handler.postDelayed(r, 220)
            }
        })
        etSearch.requestFocus()
        etSearch.post {
            val imm = getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
            imm.showSoftInput(etSearch, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
        }
        renderHint("输入关键词，搜标题和正文")
    }

    private fun renderHint(t: String) {
        box.removeAllViews()
        val tv = TextView(this).apply {
            text = t
            setTextColor(ContextCompat.getColor(this@SearchActivity, R.color.sub))
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding(dp(20f), dp(40f), dp(20f), dp(20f))
        }
        box.addView(tv)
    }

    private fun runSearch(q: String) {
        if (q.isEmpty()) {
            renderHint("输入关键词，搜标题和正文")
            return
        }
        val results = Repo.search(q)
        box.removeAllViews()
        if (results.isEmpty()) {
            renderHint("没找到「" + q + "」相关的笔记")
            return
        }
        val head = TextView(this).apply {
            text = "找到 " + results.size + " 条"
            setTextColor(ContextCompat.getColor(this@SearchActivity, R.color.sub))
            textSize = 11f
            setPadding(0, dp(6f), 0, dp(8f))
        }
        box.addView(head)
        for (n in results) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = ContextCompat.getDrawable(this@SearchActivity, R.drawable.bg_card)
                setPadding(dp(14f), dp(11f), dp(14f), dp(11f))
                isClickable = true
                setOnClickListener {
                    startActivity(Intent(this@SearchActivity, EditActivity::class.java).putExtra("id", n.id))
                }
            }
            val title = TextView(this).apply {
                text = n.title.ifBlank { "无标题" }
                setTextColor(ContextCompat.getColor(this@SearchActivity, R.color.ink))
                textSize = 14f
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setTypeface(android.graphics.Typeface.create("serif", android.graphics.Typeface.NORMAL))
            }
            val snip = TextView(this).apply {
                setText(buildSnippet(n, q), TextView.BufferType.SPANNABLE)
                setTextColor(ContextCompat.getColor(this@SearchActivity, R.color.sub))
                textSize = 11.5f
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
                setLineSpacing(dp(1.5f).toFloat(), 1f)
            }
            val meta = TextView(this).apply {
                text = n.folder
                setTextColor(ContextCompat.getColor(this@SearchActivity, R.color.sub))
                textSize = 9f
                letterSpacing = 0.08f
            }
            card.addView(title)
            val lp1 = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp1.topMargin = dp(3f)
            card.addView(snip, lp1)
            val lp2 = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp2.topMargin = dp(6f)
            card.addView(meta, lp2)
            val lpc = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lpc.bottomMargin = dp(8f)
            box.addView(card, lpc)
            Touch.pressLift(card, 0.975f, 1.2f)
        }
    }

    /** 摘要：在正文明文里定位关键词，截窗口并高亮 */
    private fun buildSnippet(n: Note, q: String): CharSequence {
        val plain = RichText.plain(n.content)
        val idx = plain.indexOf(q, ignoreCase = true)
        if (idx < 0) {
            return if (plain.length > 64) plain.substring(0, 64) + "…" else plain
        }
        val start = (idx - 14).coerceAtLeast(0)
        val end = (idx + q.length + 40).coerceAtMost(plain.length)
        val seg = plain.substring(start, end)
        val sp = SpannableString(seg)
        val rel = idx - start
        sp.setSpan(BackgroundColorSpan(0x33B08D4F), rel, rel + q.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        sp.setSpan(ForegroundColorSpan(0xFF8A6A2F.toInt()), rel, rel + q.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val prefix = if (start > 0) "…" else ""
        val suffix = if (end < plain.length) "…" else ""
        return android.text.TextUtils.concat(prefix, sp, suffix)
    }
}

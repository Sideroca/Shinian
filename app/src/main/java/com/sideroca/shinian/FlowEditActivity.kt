package com.sideroca.shinian

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.inputmethod.InputMethodManager
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

/**
 * B 方案新编辑页第一版：加载真实笔记 + FlowEditorView 编辑 + 自动保存。
 * 目前先用简单顶栏与基础编辑；格式栏/外观/纸底/公式/折叠/插入媒体等逐步接回。
 */
class FlowEditActivity : AppCompatActivity() {

    private lateinit var editor: FlowEditorView
    private lateinit var titleView: TextView
    private var noteId = -1L
    private var extraJson: org.json.JSONObject? = null
    private lateinit var note: Note
    private val d by lazy { resources.displayMetrics.density }
    private fun dp(v: Float) = (v * d).toInt()
    private val saveHandler = Handler(Looper.getMainLooper())
    private var pendingSave: Runnable? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        Themes.applyTheme(this)
        super.onCreate(savedInstanceState)
        Settings.init(this)
        Repo.init(this)

        noteId = intent.getLongExtra("id", -1L)
        val n = Repo.byId(noteId)
        if (n == null) {
            finish()
            return
        }
        note = n
        extraJson = RichText.extractExtra(n.content)

        val ink = Themes.color(this, R.attr.cInk)
        val sub = Themes.color(this, R.attr.cSub)
        val bg = try { Settings.paperColor("note") } catch (_: Throwable) { 0xFFFBF8F0.toInt() }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
        }

        // 顶栏
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16f), dp(12f), dp(16f), dp(8f))
        }
        val back = TextView(this).apply {
            text = "‹"
            textSize = 26f
            setTextColor(ink)
            setPadding(dp(4f), 0, dp(16f), dp(4f))
            setOnClickListener { saveNow(); finish() }
        }
        bar.addView(back)
        titleView = TextView(this).apply {
            text = n.title
            textSize = 17f
            setTextColor(ink)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
        }
        bar.addView(titleView, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val done = TextView(this).apply {
            text = "完成"
            textSize = 15f
            setTextColor(Themes.color(this@FlowEditActivity, R.attr.cAccent))
            setPadding(dp(12f), dp(4f), dp(4f), dp(4f))
            setOnClickListener { saveNow(); finish() }
        }
        bar.addView(done)
        root.addView(bar)

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            overScrollMode = android.view.View.OVER_SCROLL_IF_CONTENT_SCROLLS
        }
        editor = FlowEditorView(this).apply {
            setPadding(dp(18f), dp(14f), dp(18f), dp(80f))
            baseFontPx = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_SP, resolveBaseSize(n.content), resources.displayMetrics
            )
            setTextColor(ink)
            // 旧正文解析；解析失败回退原文，绝不打开成空
            val parsed = RichText.fromJsonOrNull(this@FlowEditActivity, n.content, d)
            val loaded: CharSequence = parsed ?: run {
                if (n.content.isNotBlank()) {
                    Toast.makeText(
                        this@FlowEditActivity,
                        "正文格式解析失败，已按纯文本打开（正文未丢）",
                        Toast.LENGTH_LONG
                    ).show()
                }
                SpannableStringBuilder(RichText.rawText(n.content))
            }
            setText(loaded)
            setSelection(loaded.length)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    scheduleSave()
                }
            })
        }
        scroll.addView(editor, android.widget.FrameLayout.LayoutParams(
            android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
            android.widget.FrameLayout.LayoutParams.WRAP_CONTENT
        ))
        root.addView(scroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        ))
        setContentView(root)
    }

    private fun hasManualFontSize(t: CharSequence?): Boolean {
        if (t !is Spanned || t.isEmpty()) return false
        return t.getSpans(0, t.length, android.text.style.RelativeSizeSpan::class.java).isNotEmpty() ||
            t.getSpans(0, t.length, ParagraphSizeHintSpan::class.java).isNotEmpty()
    }

    private fun resolveBaseSize(contentJson: String): Float {
        val parsed = RichText.fromJsonOrNull(this, contentJson, d)
        return if (!hasManualFontSize(parsed)) {
            Settings.noteFontSize()
        } else {
            val stored = Settings.noteFontBase(noteId)
            if (stored > 0f) stored else 15f
        }
    }

    private fun scheduleSave() {
        pendingSave?.let { saveHandler.removeCallbacks(it) }
        val r = Runnable { saveNow() }
        pendingSave = r
        saveHandler.postDelayed(r, 600L)
    }

    private fun saveNow() {
        pendingSave?.let { saveHandler.removeCallbacks(it) }
        pendingSave = null
        if (!::editor.isInitialized) return
        try {
            val cur = Repo.byId(noteId) ?: return
            val content = RichText.toJsonKeeping(editor.text ?: "", d, extraJson)
            Repo.update(cur.copy(content = content, updatedAt = System.currentTimeMillis()))
        } catch (t: Throwable) {
            Logs.e("FlowEditActivity", t, "自动保存失败")
        }
    }

    override fun onPause() {
        saveNow()
        super.onPause()
    }

    override fun onDestroy() {
        saveHandler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
}

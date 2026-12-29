package com.sideroca.shinian

import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import android.widget.Toast

/** 回收站：最近删除的笔记，可还原 / 彻底删除；超过 30 天自动清理。 */
class TrashActivity : AppCompatActivity() {

    private val d by lazy { resources.displayMetrics.density }
    private fun dp(v: Float) = (v * d).toInt()
    private lateinit var box: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        Themes.applyTheme(this)
        super.onCreate(savedInstanceState)
        Settings.init(this)
        Repo.init(this)
        setContentView(R.layout.activity_trash)
        box = findViewById(R.id.trashBox)
        findViewById<TextView>(R.id.tvBackTrash).setOnClickListener { finish() }
        findViewById<TextView>(R.id.tvEmptyTrash).setOnClickListener { confirmEmpty() }
        Repo.purgeOlder(System.currentTimeMillis() - 30L * 24 * 3600 * 1000)
        Sweep.images(this)
        render()
    }

    private fun render() {
        box.removeAllViews()
        val list = Repo.trashList()
        if (list.isEmpty()) {
            val tv = TextView(this).apply {
                text = "回收站是空的"
                setTextColor(Themes.color(this@TrashActivity, R.attr.cSub))
                textSize = 13f
                gravity = Gravity.CENTER
                setPadding(dp(20f), dp(40f), dp(20f), dp(20f))
            }
            box.addView(tv)
            return
        }
        val df = java.text.SimpleDateFormat("M月d日", java.util.Locale.CHINA)
        for (n in list) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = ContextCompat.getDrawable(this@TrashActivity, R.drawable.bg_card)
                setPadding(dp(14f), dp(11f), dp(14f), dp(11f))
                isClickable = true
                setOnClickListener { itemDialog(n) }
            }
            val title = TextView(this).apply {
                text = n.title.ifBlank { "无标题" }
                setTextColor(Themes.color(this@TrashActivity, R.attr.cInk))
                textSize = 14f
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setTypeface(android.graphics.Typeface.create("serif", android.graphics.Typeface.NORMAL))
            }
            val meta = TextView(this).apply {
                text = "于 " + df.format(java.util.Date(n.deletedAt)) + " 删除 · 原在「" + n.folder + "」"
                setTextColor(Themes.color(this@TrashActivity, R.attr.cSub))
                textSize = 9.5f
                setPadding(0, dp(4f), 0, 0)
            }
            card.addView(title)
            card.addView(meta)
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.bottomMargin = dp(8f)
            box.addView(card, lp)
            Touch.pressLift(card, 0.975f, 1.2f)
        }
    }

    private fun itemDialog(n: Note) {
        AlertDialog.Builder(this)
            .setTitle(n.title.ifBlank { "无标题" })
            .setItems(arrayOf("还原", "彻底删除")) { _, w ->
                if (w == 0) {
                    Repo.restoreFromTrash(listOf(n.id))
                    render()
                } else {
                    confirmPurge(listOf(n.id))
                }
            }
            .setNegativeButton("取消", null)
            .show().also { com.sideroca.shinian.ui.UiDialogControls.attach(this@TrashActivity, it) }
    }

    /** 只在「彻底删除」之后清理无主插图（软删除不清理，笔记还要能还原） */
    private fun sweepAndToast() {
        val n = Sweep.images(this)
        if (n > 0) Toast.makeText(this, "已清理 " + n + " 张无主图片", Toast.LENGTH_SHORT).show()
    }

    private fun confirmPurge(ids: List<Long>) {
        AlertDialog.Builder(this)
            .setTitle("彻底删除 " + ids.size + " 项？不可恢复。")
            .setPositiveButton("删除") { _, _ ->
                Repo.purge(ids)
                sweepAndToast()
                render()
            }
            .setNegativeButton("取消", null)
            .show().also { com.sideroca.shinian.ui.UiDialogControls.attach(this@TrashActivity, it) }
    }

    private fun confirmEmpty() {
        if (Repo.trashList().isEmpty()) return
        AlertDialog.Builder(this)
            .setTitle("清空回收站？不可恢复。")
            .setPositiveButton("清空") { _, _ ->
                Repo.emptyTrash()
                sweepAndToast()
                render()
            }
            .setNegativeButton("取消", null)
            .show().also { com.sideroca.shinian.ui.UiDialogControls.attach(this@TrashActivity, it) }
    }
}

package com.sideroca.shinian

import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

/** 内联外观条：色板 + 遮罩浓度（改一下就实时生效，所见即所得） */
class LookBar(
    private val activity: AppCompatActivity,
    private val target: String,
    private val onChange: () -> Unit,
    private val onPick: () -> Unit
) {

    private var root: LinearLayout? = null

    fun attach(container: LinearLayout) {
        root = container
        rebuild()
    }

    fun rebuild() {
        val c = root ?: return
        c.removeAllViews()
        val d = activity.resources.displayMetrics.density
        fun dp(v: Float) = (v * d).toInt()

        // 色板行
        val row = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        Settings.presetNames.forEachIndexed { i, nm ->
            val sel = Settings.wall(target) == i.toString()
            val cell = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                isClickable = true
                setOnClickListener {
                    Settings.setWall(target, i.toString())
                    rebuild()
                    onChange()
                }
            }
            Touch.press(cell, 0.95f)
            val box = View(activity)
            box.layoutParams = LinearLayout.LayoutParams(dp(42f), dp(48f))
            box.background = Settings.boxDrawable(i, sel, d)
            val lab = TextView(activity).apply {
                text = nm
                textSize = 9.5f
                setTextColor(ContextCompat.getColor(activity, R.color.ink))
            }
            lab.layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).also { it.topMargin = dp(2f) }
            cell.addView(box)
            cell.addView(lab)
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            lp.marginEnd = dp(7f)
            cell.layoutParams = lp
            row.addView(cell)
        }

        // 相册格
        val cell = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            isClickable = true
            setOnClickListener { onPick() }
        }
        Touch.press(cell, 0.95f)
        val holder = FrameLayout(activity)
        holder.layoutParams = LinearLayout.LayoutParams(dp(42f), dp(48f))
        holder.background = Settings.boxDrawable(0, Settings.wall(target) == "custom", d)
        val f = Settings.customFile(activity, target)
        if (f.exists()) {
            val im = ImageView(activity)
            im.scaleType = ImageView.ScaleType.CENTER_CROP
            im.setImageBitmap(Settings.decode(f.absolutePath, 256))
            holder.addView(im, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            ))
        } else {
            val plus = TextView(activity).apply {
                text = "＋"
                textSize = 16f
                gravity = Gravity.CENTER
                setTextColor(ContextCompat.getColor(activity, R.color.sub))
            }
            holder.addView(plus, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            ))
        }
        val lab2 = TextView(activity).apply {
            text = "相册"
            textSize = 9.5f
            setTextColor(ContextCompat.getColor(activity, R.color.ink))
        }
        lab2.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).also { it.topMargin = dp(2f) }
        cell.addView(holder)
        cell.addView(lab2)
        row.addView(cell)

        c.addView(row)

        // 遮罩浓度行
        val sr = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val t1 = TextView(activity).apply {
            text = "遮罩"
            textSize = 11f
            setTextColor(ContextCompat.getColor(activity, R.color.sub))
        }
        sr.addView(t1)
        val sb = SeekBar(activity)
        sb.max = 100
        sb.progress = Settings.scrim(target)
        val lpSb = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        lpSb.marginStart = dp(6f)
        sr.addView(sb, lpSb)
        val tv = TextView(activity).apply {
            text = Settings.scrim(target).toString() + "%"
            textSize = 11f
            setTextColor(ContextCompat.getColor(activity, R.color.ink))
            minWidth = dp(40f)
            gravity = Gravity.CENTER
        }
        sr.addView(tv)
        sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                tv.text = p.toString() + "%"
                Settings.setScrim(target, p)
                onChange()
            }

            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        c.addView(sr)
    }
}

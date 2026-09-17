package com.sideroca.shinian

import android.graphics.Outline
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

/** 壁纸浮层：大缩略图条（照小米规格）+ 遮罩浓度（我们的加项），改一下实时生效 */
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

        // ===== 壁纸大图条 =====
        val row = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        Settings.presetNames.forEachIndexed { i, nm ->
            row.addView(buildTile(i, nm, d))
        }
        Settings.openNames.forEachIndexed { i, nm ->
            row.addView(buildOpenTile(i, nm, d))
        }
        row.addView(buildCustomTile(d))
        val hsv = HorizontalScrollView(activity)
        hsv.isHorizontalScrollBarEnabled = false
        hsv.addView(row)
        c.addView(hsv)

        // ===== 遮罩浓度 =====
        val sr = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10f), 0, 0)
        }
        val t1 = TextView(activity).apply {
            text = "遮罩"
            textSize = 12f
            setTextColor(ContextCompat.getColor(activity, R.color.sub))
        }
        sr.addView(t1)
        val sb = SeekBar(activity)
        sb.max = 100
        sb.progress = Settings.scrim(target)
        val lpSb = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        lpSb.marginStart = dp(8f)
        sr.addView(sb, lpSb)
        val tv = TextView(activity).apply {
            text = Settings.scrim(target).toString() + "%"
            textSize = 12f
            setTextColor(ContextCompat.getColor(activity, R.color.ink))
            minWidth = dp(42f)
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

        val credit = TextView(activity).apply {
            text = "精选壁纸：开放版权（维基共享资源）· 作者：D. Rabich / Tournasol7 / Wellcome Collection 等"
            textSize = 9f
            setTextColor(ContextCompat.getColor(activity, R.color.sub))
            setPadding(0, dp(8f), 0, 0)
        }
        c.addView(credit)
    }

    private fun buildTile(i: Int, name: String, d: Float): LinearLayout {
        val sel = Settings.wall(target) == i.toString()
        fun dp(v: Float) = (v * d).toInt()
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
        val box = View(activity)
        box.layoutParams = LinearLayout.LayoutParams(dp(82f), dp(146f))
        box.background = Settings.boxDrawable(i, sel, d)
        val lab = TextView(activity).apply {
            text = name
            textSize = 10f
            setTextColor(ContextCompat.getColor(activity, if (sel) R.color.accent else R.color.ink))
        }
        lab.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).also { it.topMargin = dp(6f) }
        cell.addView(box)
        cell.addView(lab)
        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        lp.marginEnd = dp(10f)
        cell.layoutParams = lp
        Touch.press(cell, 0.96f)
        return cell
    }

    private fun buildOpenTile(i: Int, name: String, d: Float): LinearLayout {
        val sel = Settings.wall(target) == "open:" + i
        fun dp(v: Float) = (v * d).toInt()
        val cell = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            isClickable = true
            setOnClickListener {
                Settings.setWall(target, "open:" + i)
                rebuild()
                onChange()
            }
        }
        val holder = FrameLayout(activity)
        holder.layoutParams = LinearLayout.LayoutParams(dp(82f), dp(146f))
        holder.clipToOutline = true
        holder.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, o: Outline) {
                o.setRoundRect(0, 0, v.width, v.height, 16 * d)
            }
        }
        val bmp = Settings.assetBitmap(activity, i, 360)
        if (bmp != null) {
            val im = ImageView(activity)
            im.scaleType = ImageView.ScaleType.CENTER_CROP
            im.setImageBitmap(bmp)
            holder.addView(im, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            ))
        } else {
            holder.background = Settings.boxDrawable(0, false, d)
        }
        val rim = View(activity)
        val rd = android.graphics.drawable.GradientDrawable()
        rd.cornerRadius = 16 * d
        rd.setColor(0x00000000)
        val rw = if (sel) (2.5f * d).toInt() else (1 * d).toInt()
        rd.setStroke(rw, if (sel) 0xFFB08D4F.toInt() else 0xFFE6DDC6.toInt())
        rim.background = rd
        holder.addView(rim, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ))
        val lab = TextView(activity).apply {
            text = name
            textSize = 10f
            setTextColor(ContextCompat.getColor(activity, if (sel) R.color.accent else R.color.ink))
        }
        lab.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).also { it.topMargin = dp(6f) }
        cell.addView(holder)
        cell.addView(lab)
        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        lp.marginEnd = dp(10f)
        cell.layoutParams = lp
        Touch.press(cell, 0.96f)
        return cell
    }

    private fun buildCustomTile(d: Float): LinearLayout {
        val sel = Settings.wall(target) == "custom"
        fun dp(v: Float) = (v * d).toInt()
        val cell = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            isClickable = true
            setOnClickListener { onPick() }
        }
        val holder = FrameLayout(activity)
        holder.layoutParams = LinearLayout.LayoutParams(dp(82f), dp(146f))
        val f = Settings.customFile(activity, target)
        if (f.exists()) {
            holder.clipToOutline = true
            holder.outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, o: Outline) {
                    o.setRoundRect(0, 0, v.width, v.height, 16 * d)
                }
            }
            val im = ImageView(activity)
            im.scaleType = ImageView.ScaleType.CENTER_CROP
            im.setImageBitmap(Settings.decode(f.absolutePath, 512))
            holder.addView(im, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            ))
            val rim = View(activity)
            val rd = android.graphics.drawable.GradientDrawable()
            rd.cornerRadius = 16 * d
            rd.setColor(0x00000000)
            val rw = if (sel) (2.5f * d).toInt() else (1 * d).toInt()
            rd.setStroke(rw, if (sel) 0xFFB08D4F.toInt() else 0xFFE6DDC6.toInt())
            rim.background = rd
            holder.addView(rim, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            ))
        } else {
            holder.background = Settings.boxDrawable(0, sel, d)
            val plus = TextView(activity).apply {
                text = "＋"
                textSize = 26f
                gravity = Gravity.CENTER
                setTextColor(ContextCompat.getColor(activity, R.color.sub))
            }
            holder.addView(plus, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            ))
        }
        val lab = TextView(activity).apply {
            text = "相册"
            textSize = 10f
            setTextColor(ContextCompat.getColor(activity, if (sel) R.color.accent else R.color.ink))
        }
        lab.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).also { it.topMargin = dp(6f) }
        cell.addView(holder)
        cell.addView(lab)
        Touch.press(cell, 0.96f)
        return cell
    }
}

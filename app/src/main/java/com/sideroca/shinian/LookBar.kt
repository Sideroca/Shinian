package com.sideroca.shinian

import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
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
import com.sideroca.shinian.core.ui.UiControlDescriptor
import com.sideroca.shinian.ui.UiControlRuntime
import com.sideroca.shinian.ui.UiControlTags
import java.io.File

/** 壁纸浮层：大缩略图条 + 遮罩浓度；壁纸目标由外部读写（页面/堆叠页/单条笔记均可） */
class LookBar(
    private val activity: AppCompatActivity,
    private val wallGet: () -> String,
    private val wallSet: (String) -> Unit,
    private val scrimTarget: String,
    private val customProvider: () -> File,
    private val onChange: () -> Unit,
    private val onPick: () -> Unit,
    private val cardOpTarget: String? = null,
    /** 卡片蒙层（有壁纸的卡片上，壁纸与文字之间那一层）—— 不传就不显示这个滑杆 */
    private val cardScrimTarget: String? = null,
    /** 是否显示顶部那张「预览」卡片（笔记内的外观条不需要它） */
    private val showPreview: Boolean = true,
    /** 可选：遮罩读写的自定义入口（单篇笔记用它存到自己的 scrim_note_<id>） */
    private val scrimGet: (() -> Int)? = null,
    private val scrimSet: ((Int) -> Unit)? = null,
    /** 可选：单篇笔记内部「文字透明度」0..100（不传就不显示这个滑杆） */
    private val textAlphaGet: (() -> Int)? = null,
    private val textAlphaSet: ((Int) -> Unit)? = null,
    /** 可选：单篇笔记卡片缩略图的取景焦点（0..100，50 居中；仅图片壁纸显示） */
    private val cropXGet: (() -> Int)? = null,
    private val cropXSet: ((Int) -> Unit)? = null,
    private val cropYGet: (() -> Int)? = null,
    private val cropYSet: ((Int) -> Unit)? = null,
    /** 可选：单篇笔记卡片缩略图自己的遮罩（0..100；不传就不显示） */
    private val thumbScrimGet: (() -> Int)? = null,
    private val thumbScrimSet: ((Int) -> Unit)? = null,
    /** 可选：笔记独立封面视频入口（摘要文字 + 点击） */
    private val coverSummary: (() -> String)? = null,
    private val onCoverClick: (() -> Unit)? = null
) {

    private fun tagStable(v: View, id: String, name: String) {
        UiControlTags.tag(v, id)
        try {
            UiControlRuntime.discoverControl(
                activity, UiControlRuntime.LOOK_PAGE,
                UiControlDescriptor(controlId = id, displayName = name, page = UiControlRuntime.LOOK_PAGE)
            )
        } catch (_: Throwable) {
        }
    }

    private fun currentScrim(): Int = scrimGet?.invoke() ?: Settings.scrim(scrimTarget)
    private fun writeScrim(v: Int) {
        scrimSet?.invoke(v) ?: Settings.setScrim(scrimTarget, v)
    }

    private var root: LinearLayout? = null

    /** 壁纸条的横向位置。**每次 rebuild 都会重建整条 → 不记住的话，用户挑完一张就弹回最左边** */
    private var wallScrollX = 0

    /**
     * ★ 壁纸条本体（HorizontalScrollView）。
     *   原来靠 `c.getChildAt(0)` 去拿它 ✗ —— 但自从我加了**预览面板**（先 addView），
     *   第 0 个孩子就变成预览了 → **强转永远失败 → wallScrollX 永远是 0 → 永远弹回最左**。
     *   教训：**别用"孩子的序号"去认孩子**，它会因为别处插了一个而全部错位。
     */
    private var wallRow: HorizontalScrollView? = null

    /** 预览块的控件：滑杆要实时更新它们（否则整屏面板里看不到遮罩/透明的效果） */
    private var pvScrim: View? = null
    private val pvCards = ArrayList<View>()

    /**
     * 面板顶部的**实时预览**：壁纸 + 遮罩 + 卡片透明度。
     *
     * 为什么需要它：外观面板从"贴底半屏"改成"整屏"之后，画布被完全挡住了 ——
     * 那「遮罩」「透明」两个滑杆就成了瞎调。所以把预览搬进面板里。
     */
    private fun buildPreview(d: Float): LinearLayout {
        fun dp(v: Float) = (v * d).toInt()
        val box = FrameLayout(activity).apply {
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, o: Outline) {
                    o.setRoundRect(0, 0, v.width, v.height, 14 * d)
                }
            }
        }
        val mp = FrameLayout.LayoutParams.MATCH_PARENT

        val bg = ImageView(activity).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setImageDrawable(
                Settings.drawableFor(activity, wallGet(), customProvider(), scrimTarget, maxDim = 1200)
            )
        }
        box.addView(bg, FrameLayout.LayoutParams(mp, mp))

        val sc = View(activity).apply {
            setBackgroundColor(Settings.paperColor(scrimTarget))
            alpha = currentScrim() / 100f
        }
        box.addView(sc, FrameLayout.LayoutParams(mp, mp))
        pvScrim = sc

        // 两张"卡片" + 一行"文字"：用来判断「透明」到底调了什么
        pvCards.clear()
        val op = (Settings.cardOpacity(cardOpTarget ?: scrimTarget) * 255 / 100).coerceIn(26, 255)
        for (i in 0..1) {
            val card = View(activity).apply {
                background = GradientDrawable().apply {
                    cornerRadius = 9 * d
                    setColor(Themes.color(activity, R.attr.cCard))
                }
                alpha = op / 255f
            }
            val lp = FrameLayout.LayoutParams(dp(104f), dp(36f))
            lp.leftMargin = dp(18f)
            lp.topMargin = dp(20f + i * 46f)
            box.addView(card, lp)
            pvCards.add(card)
        }
        val lab = TextView(activity).apply {
            text = "预览"
            textSize = 10f
            setTextColor(0xFFF6F7F4.toInt())
            alpha = 0.85f
            setShadowLayer(3f, 0f, 1f, 0x88000000.toInt())
        }
        val llp = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT
        )
        llp.leftMargin = dp(18f)
        llp.topMargin = dp(18f)
        box.addView(lab, llp)

        val wrap = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        wrap.addView(box, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(124f)))
        return wrap
    }

    fun attach(container: LinearLayout) {
        root = container
        rebuild()
    }

    fun rebuild() {
        val c = root ?: return
        // ★ 先记住当前位置（**直接问那个字段**，不靠孩子序号），重建完无条件滚回去
        wallRow?.let { wallScrollX = it.scrollX }
        c.removeAllViews()
        val d = activity.resources.displayMetrics.density
        fun dp(v: Float) = (v * d).toInt()

        val row = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        // ① 预览（整屏面板看不到画布，所以预览必须在这里）
        //    → 笔记内的外观条不显示：用户明确说那张占位卡没用，要删掉。
        if (showPreview) {
            c.addView(
                buildPreview(d),
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(16f) }
            )
        }
        // 「相册」放整排最左：点它进入系统相册页，里面同时有图片和视频（GIF/视频可当动态壁纸）
        row.addView(buildCustomTile(d))
        // 展示顺序：冷白（索引 9）放到米白后面，首页外观不用横滑到最后才看见
        val order = ArrayList<Int>()
        val last = Settings.presetNames.lastIndex
        order.add(0)
        if (last >= 1) order.add(1)
        if (last >= 9) order.add(9)
        for (i in 2..last) if (i != 9) order.add(i)
        for (i in order) {
            if (i in Settings.presetNames.indices) row.addView(buildTile(i, Settings.presetNames[i], d))
        }
        Settings.openNames.forEachIndexed { i, nm ->
            row.addView(buildOpenTile(i, nm, d))
        }
        val hsv = HorizontalScrollView(activity)
        hsv.isHorizontalScrollBarEnabled = false
        hsv.addView(row)
        c.addView(hsv)
        wallRow = hsv
        // ★ **无条件**滚回去（原来写在 `if (wallScrollX != 0)` 里 → 一旦记住的是 0 就永不生效）
        hsv.post { hsv.scrollTo(wallScrollX, 0) }

        val sr = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8f), 0, 0)
        }
        val t1 = TextView(activity).apply {
            text = "遮罩"
            textSize = 12f
            minWidth = dp(72f)
            setTextColor(Themes.color(activity, R.attr.cSub))
        }
        sr.addView(t1)
        val sb = SeekBar(activity).apply {
            setPadding(dp(4f), dp(8f), dp(4f), dp(8f))
        }
        sb.max = 100
        sb.progress = currentScrim()
        tagStable(sb, "look.lookbar.scrim", "遮罩浓度")
        val lpSb = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        lpSb.marginStart = dp(8f)
        sr.addView(sb, lpSb)
        val tv = TextView(activity).apply {
            text = currentScrim().toString() + "%"
            textSize = 12f
            setTextColor(Themes.color(activity, R.attr.cInk))
            minWidth = dp(42f)
            gravity = Gravity.CENTER
        }
        sr.addView(tv)
        Ratchet.attach(sb, 5, {
            val p = sb.progress
            tv.text = p.toString() + "%"
            writeScrim(p)
            pvScrim?.alpha = p / 100f
            onChange()
        })
        c.addView(sr)

        if (textAlphaGet != null && textAlphaSet != null) {
            val ar = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(8f), 0, 0)
            }
            val at = TextView(activity).apply {
                text = "文字透明"
                textSize = 12f
                minWidth = dp(72f)
                setTextColor(Themes.color(activity, R.attr.cSub))
            }
            ar.addView(at)
            val ab = SeekBar(activity).apply {
                setPadding(dp(4f), dp(8f), dp(4f), dp(8f))
            }
            ab.max = 100
            ab.progress = textAlphaGet().coerceIn(0, 100)
            tagStable(ab, "look.lookbar.text_alpha", "文字透明")
            val alp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            alp.marginStart = dp(8f)
            ar.addView(ab, alp)
            val atv = TextView(activity).apply {
                text = ab.progress.toString() + "%"
                textSize = 12f
                setTextColor(Themes.color(activity, R.attr.cInk))
                minWidth = dp(42f)
                gravity = Gravity.CENTER
            }
            ar.addView(atv)
            Ratchet.attach(ab, 5, {
                val p = ab.progress
                atv.text = p.toString() + "%"
                textAlphaSet(p)
                onChange()
            })
            c.addView(ar)
        }

        fun isImageWall(): Boolean {
            val w = wallGet()
            if (w == "custom") return customProvider().exists()
            return Settings.openIndex(w) >= 0
        }
        fun addCropRow(label: String, get: () -> Int, set: (Int) -> Unit) {
            val r = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(8f), 0, 0)
            }
            val lt = TextView(activity).apply {
                text = label
                textSize = 12f
                maxLines = 1
                minWidth = dp(72f)
                setTextColor(Themes.color(activity, R.attr.cSub))
            }
            r.addView(lt)
            val bar = SeekBar(activity).apply {
                setPadding(dp(4f), dp(8f), dp(4f), dp(8f))
            }
            bar.max = 100
            bar.progress = get().coerceIn(0, 100)
            val slug = label.replace(Regex("[^A-Za-z0-9\\u4e00-\\u9fff]"), "")
            if (slug.isNotBlank()) tagStable(bar, "look.lookbar.crop_$slug", label)
            val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            lp.marginStart = dp(8f)
            r.addView(bar, lp)
            val vt = TextView(activity).apply {
                text = bar.progress.toString() + "%"
                textSize = 12f
                setTextColor(Themes.color(activity, R.attr.cInk))
                minWidth = dp(42f)
                gravity = Gravity.CENTER
            }
            r.addView(vt)
            Ratchet.attach(bar, 5, {
                val p = bar.progress
                vt.text = p.toString() + "%"
                set(p)
                onChange()
            })
            c.addView(r)
        }
        if (isImageWall()) {
            if (thumbScrimGet != null && thumbScrimSet != null)
                addCropRow("缩略图遮罩", thumbScrimGet, thumbScrimSet)
            if (cropXGet != null && cropXSet != null) addCropRow("缩略图左右", cropXGet, cropXSet)
            if (cropYGet != null && cropYSet != null) addCropRow("缩略图上下", cropYGet, cropYSet)
        }

        if (cardOpTarget != null) {
            val cr = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(8f), 0, 0)
            }
            val ct1 = TextView(activity).apply {
                text = "卡片浓度"
                textSize = 12f
                minWidth = dp(72f)
                setTextColor(Themes.color(activity, R.attr.cSub))
            }
            cr.addView(ct1)
            val cb = SeekBar(activity).apply {
                setPadding(dp(4f), dp(8f), dp(4f), dp(8f))
            }
            cb.max = 100
            cb.progress = Settings.cardOpacity(cardOpTarget)
            tagStable(cb, "look.lookbar.card_opacity", "卡片浓度")
            val lpCb = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            lpCb.marginStart = dp(8f)
            cr.addView(cb, lpCb)
            val ctv = TextView(activity).apply {
                text = Settings.cardOpacity(cardOpTarget).toString() + "%"
                textSize = 12f
                setTextColor(Themes.color(activity, R.attr.cInk))
                minWidth = dp(42f)
                gravity = Gravity.CENTER
            }
            cr.addView(ctv)
            Ratchet.attach(cb, 5, {
                val p = cb.progress
                ctv.text = p.toString() + "%"
                Settings.setCardOpacity(cardOpTarget, p)
                val a = (p * 255 / 100).coerceIn(26, 255) / 255f
                pvCards.forEach { v -> v.alpha = a }
                onChange()
            })
            c.addView(cr)
        }

        if (cardScrimTarget != null) {
            val mr = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(6f), 0, 0)
            }
            val mt = TextView(activity).apply {
                text = "蒙层"
                textSize = 12f
                minWidth = dp(40f)
                setTextColor(Themes.color(activity, R.attr.cSub))
            }
            mr.addView(mt)
            val mb = SeekBar(activity)
            mb.max = 100
            mb.progress = Settings.cardScrim(cardScrimTarget)
            tagStable(mb, "look.lookbar.card_scrim", "卡片蒙层")
            val mlp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            mlp.marginStart = dp(8f)
            mr.addView(mb, mlp)
            val mtv = TextView(activity).apply {
                text = Settings.cardScrim(cardScrimTarget).toString() + "%"
                textSize = 12f
                setTextColor(Themes.color(activity, R.attr.cInk))
                minWidth = dp(42f)
                gravity = Gravity.CENTER
            }
            mr.addView(mtv)
            Ratchet.attach(mb, 5, {
                val p = mb.progress
                mtv.text = p.toString() + "%"
                Settings.setCardScrim(cardScrimTarget, p)
                onChange()
            })
            c.addView(mr)
        }

        if (coverSummary != null && onCoverClick != null) {
            val coverBtn = TextView(activity).apply {
                text = "封面视频 · " + coverSummary()
                textSize = 12.5f
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12f), dp(11f), dp(12f), dp(11f))
                setTextColor(Themes.color(activity, R.attr.cInk))
                background = androidx.core.content.ContextCompat.getDrawable(
                    activity, R.drawable.bg_btn_line
                )
                isClickable = true
                setOnClickListener { onCoverClick() }
            }
            tagStable(coverBtn, "look.lookbar.cover_video", "封面视频")
            c.addView(coverBtn, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12f) })
        }
    }

    private fun buildTile(i: Int, name: String, d: Float): LinearLayout {
        val sel = wallGet() == i.toString()
        fun dp(v: Float) = (v * d).toInt()
        val cell = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            isClickable = true
            setOnClickListener {
                wallSet(i.toString())
                rebuild()
                onChange()
            }
        }
        val box = View(activity)
        box.layoutParams = LinearLayout.LayoutParams(dp(92f), dp(164f))
        box.background = Settings.boxDrawable(
            i, sel, d, scrimTarget,
            lineColor = Themes.color(activity, R.attr.cLine),
            accentColor = Themes.color(activity, R.attr.cAccent)
        )
        val lab = TextView(activity).apply {
            text = name
            textSize = 10f
            setTextColor(Themes.color(activity, if (sel) R.attr.cAccent else R.attr.cInk))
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
        tagStable(cell, "look.lookbar.wall_preset_$i", "壁纸预设 $name")
        return cell
    }

    private fun ringView(sel: Boolean, d: Float): View {
        val rim = View(activity)
        val rd = android.graphics.drawable.GradientDrawable()
        rd.cornerRadius = 16 * d
        rd.setColor(0x00000000)
        val rw = if (sel) (2.5f * d).toInt() else (1 * d).toInt()
        rd.setStroke(rw, if (sel) 0xFF789262.toInt() else 0xFFC5D1BC.toInt())
        rim.background = rd
        return rim
    }

    private fun buildOpenTile(i: Int, name: String, d: Float): LinearLayout {
        val sel = wallGet() == "open:" + i
        fun dp(v: Float) = (v * d).toInt()
        val cell = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            isClickable = true
            setOnClickListener {
                wallSet("open:" + i)
                rebuild()
                onChange()
            }
        }
        val holder = FrameLayout(activity)
        holder.layoutParams = LinearLayout.LayoutParams(dp(92f), dp(164f))
        holder.clipToOutline = true
        holder.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, o: Outline) {
                o.setRoundRect(0, 0, v.width, v.height, 16 * d)
            }
        }
        val bmp = Settings.assetBitmap(activity, i, 800)
        if (bmp != null) {
            val im = ImageView(activity)
            im.scaleType = ImageView.ScaleType.CENTER_CROP
            im.setImageBitmap(bmp)
            holder.addView(im, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            ))
        } else {
            holder.background = Settings.boxDrawable(0, false, d, scrimTarget)
        }
        holder.addView(ringView(sel, d), FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ))
        val lab = TextView(activity).apply {
            text = name
            textSize = 10f
            setTextColor(Themes.color(activity, if (sel) R.attr.cAccent else R.attr.cInk))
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
        tagStable(cell, "look.lookbar.wall_open_$i", name)
        return cell
    }

    private fun buildCustomTile(d: Float): LinearLayout {
        val sel = wallGet() == "custom"
        fun dp(v: Float) = (v * d).toInt()
        val cell = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            isClickable = true
            setOnClickListener { onPick() }
        }
        val holder = FrameLayout(activity)
        holder.layoutParams = LinearLayout.LayoutParams(dp(92f), dp(164f))
        val f = customProvider()
        if (f.exists()) {
            // 相册入口显示上一次使用的自定义图；没有自定义图时才显示「＋」
            holder.clipToOutline = true
            holder.outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, o: Outline) {
                    o.setRoundRect(0, 0, v.width, v.height, 16 * d)
                }
            }
            val im = ImageView(activity)
            im.scaleType = ImageView.ScaleType.CENTER_CROP
            im.setImageBitmap(Settings.decode(f.absolutePath, 800))
            holder.addView(im, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            ))
            holder.addView(ringView(sel, d), FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            ))
        } else {
            holder.background = Settings.boxDrawable(0, sel, d, scrimTarget)
            val plus = TextView(activity).apply {
                text = "＋"
                textSize = 26f
                gravity = Gravity.CENTER
                setTextColor(Themes.color(activity, R.attr.cSub))
            }
            holder.addView(plus, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            ))
        }
        val lab = TextView(activity).apply {
            text = "相册"
            textSize = 10f
            setTextColor(Themes.color(activity, if (sel) R.attr.cAccent else R.attr.cInk))
        }
        lab.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).also { it.topMargin = dp(6f) }
        cell.addView(holder)
        cell.addView(lab)
        Touch.press(cell, 0.96f)
        tagStable(cell, "look.lookbar.wall_custom", "相册")
        return cell
    }
}

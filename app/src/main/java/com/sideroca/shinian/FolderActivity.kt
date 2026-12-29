package com.sideroca.shinian

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import java.io.File
import kotlin.math.abs

class FolderActivity : AppCompatActivity() {

    private lateinit var colBox: FrameLayout
    private lateinit var colL: FrameLayout
    private lateinit var colR: FrameLayout
    private val leftCards = mutableListOf<FrameLayout>()
    private val rightCards = mutableListOf<FrameLayout>()
    private val cards = mutableListOf<FrameLayout>()
    private val circles = mutableMapOf<FrameLayout, TextView>()
    private val selected = mutableSetOf<FrameLayout>()
    private val revealMap = mutableMapOf<FrameLayout, Float>()
    private val heightMap = mutableMapOf<FrameLayout, Int>()
    private var maxCardH = 0
    private var selecting = false
    private var step = 0f
    private var folder = "剧情"

    // ===== 长按拾起 / 拖动落位 =====
    private var pickCard: FrameLayout? = null
    private var pickMoved = false
    private var pickStartRawX = 0f
    private var pickStartRawY = 0f
    private var pickStartSx = 0f
    private var pickStartSy = 0f
    private var pickStartTx = 0f
    private var pickStartTy = 0f
    private val pickHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var pickRunnable: Runnable? = null
    private val holdMs = 330L
    private var spreadHost: SpreadHost? = null

    private val wallKey get() = "stack:" + folder
    private var firstBuild = true
    private var topOffset = 0

    private lateinit var lookBar: LookBar
    private val pickWall = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) startCropFor(uri)
    }
    private val cropResult = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == RESULT_OK) {
            Settings.setWall(wallKey, "custom")
            lookBar.rebuild()
            applyLook()
        }
    }
    private var notes: List<Note> = emptyList()

    private val d by lazy { resources.displayMetrics.density }
    private fun dp(v: Float) = (v * d).toInt()

    private fun hashOf(s: String): Int {
        var h = 7
        for (c in s) h = h * 31 + c.code
        return h and 0x7fffffff
    }

    private fun minStep() = dp(28f).toFloat()

    override fun onCreate(savedInstanceState: Bundle?) {
        Themes.applyTheme(this)
        super.onCreate(savedInstanceState)
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        Settings.init(this)
        Repo.init(this)
        setContentView(R.layout.activity_folder)
        applyEdgeInsets()

        folder = intent.getStringExtra("name") ?: "剧情"
        findViewById<TextView>(R.id.tvFolderName).text = folder
        findViewById<TextView>(R.id.tvBack).setOnClickListener { finish() }
        findViewById<TextView>(R.id.tvSelClose).setOnClickListener { exitSelection() }
        topOffset = (resources.displayMetrics.heightPixels * 0.08f).toInt()
        findViewById<TextView>(R.id.fabAddNote).setOnClickListener {
            val id = Repo.create(folder)
            startActivity(Intent(this, com.sideroca.shinian.editor.FinalEditActivity::class.java).putExtra("id", id))
        }
        Touch.press(findViewById(R.id.fabAddNote), 0.92f)

        findViewById<TextView>(R.id.tvLookF).setOnClickListener {
            val now = android.os.SystemClock.uptimeMillis()
            if (now - lastLookTap < 420L) return@setOnClickListener
            lastLookTap = now
            toggleLookF()
        }
        findViewById<TextView>(R.id.lookCloseF).setOnClickListener { toggleLookF() }
        // 首次进入某文件夹：把现有通用配置当作起点继承，之后各文件夹独立
        if (!Settings.prefHas("wall_$wallKey")) Settings.setWall(wallKey, Settings.wall("stack"))
        if (!Settings.prefHas("scrim_$wallKey")) Settings.setScrim(wallKey, Settings.scrim("stack"))
        if (!Settings.prefHas("cardop_$wallKey")) Settings.setCardOpacity(wallKey, Settings.cardOpacity("stack"))

        lookBar = LookBar(
            this,
            { Settings.wall(wallKey) },
            { Settings.setWall(wallKey, it) },
            wallKey,
            { Settings.customFile(this, wallKey) },
            { applyLook(); updateCardAlpha() },
            { pickWall.launch("image/*") },
            cardOpTarget = wallKey
        )
        lookBar.attach(findViewById(R.id.lookInnerF))

        colBox = findViewById(R.id.colBox)
        colL = FrameLayout(this)
        colR = FrameLayout(this)
        colL.layoutParams = FrameLayout.LayoutParams(0, 0)
        colR.layoutParams = FrameLayout.LayoutParams(0, 0)
        val spread = SpreadHost(this)
        spreadHost = spread
        colL.clipChildren = false
        colR.clipChildren = false
        colBox.clipChildren = false
        spread.clipChildren = false
        spread.addView(colL)
        spread.addView(colR)
        colBox.addView(spread, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ))

        findViewById<LinearLayout>(R.id.actPrivate).setOnClickListener { actPrivate() }
        findViewById<LinearLayout>(R.id.actPin).setOnClickListener { actPin() }
        findViewById<LinearLayout>(R.id.actMove).setOnClickListener { actMove() }
        findViewById<LinearLayout>(R.id.actDel).setOnClickListener { actDel() }

        reload()
    }

    override fun onResume() {
        super.onResume()
        applyLook()
        reloadKeepStep()
    }

    override fun onBackPressed() {
        if (selecting) exitSelection() else super.onBackPressed()
    }

    private fun reload() {
        notes = Repo.inFolder(folder)
        rebuild()
    }

    private fun reloadKeepStep() {
        notes = Repo.inFolder(folder)
        val s = step
        rebuild()
        step = s
        colBox.post { if (colBox.height > 0) setSpread(Math.min(s, maxStep())) else setSpread(s) }
    }

    private fun rebuild() {
        colL.removeAllViews()
        colR.removeAllViews()
        leftCards.clear()
        rightCards.clear()
        cards.clear()
        circles.clear()
        selected.clear()
        revealMap.clear()
        heightMap.clear()
        selecting = false
        if (notes.isEmpty()) {
            val hint = TextView(this).apply {
                text = "这里还空着 · 点右下角「＋」写第一条"
                setTextColor(Themes.color(this@FolderActivity, R.attr.cSub))
                textSize = 13f
                gravity = Gravity.CENTER
                setPadding(dp(20f), dp(34f), dp(20f), dp(20f))
            }
            colL.addView(hint)
        }
        notes.forEachIndexed { i, n ->
            val c = makeCard(n)
            val toLeft = if (n.col == 0) true else if (n.col == 1) false else i % 2 == 0
            if (toLeft) leftCards.add(c) else rightCards.add(c)
            cards.add(c)
        }
        // 反序入列：越新编辑的越晚加入 → 画在最外层（最下面那张完全可见）
        for (c in leftCards.asReversed()) colL.addView(c)
        for (c in rightCards.asReversed()) colR.addView(c)
        if (firstBuild) {
            cards.forEachIndexed { i, c ->
                c.alpha = 0f
                c.translationY = dp(16f).toFloat()
                c.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setDuration(300)
                    .setStartDelay((i * 44).toLong())
                    .setInterpolator(android.view.animation.DecelerateInterpolator())
                    .start()
            }
        }
        firstBuild = false
        maxCardH = heightMap.values.maxOrNull() ?: dp(150f)
        step = dp(92f).toFloat()
        colBox.post { if (colBox.height > 0) setSpread(Math.min(step, maxStep())) else setSpread(step) }
        updateSelectionUi()
    }

    fun setSpread(ns: Float) {
        step = ns
        layoutColumn(leftCards, ns)
        layoutColumn(rightCards, ns)
    }

    private fun layoutColumn(list: List<FrameLayout>, ns: Float) {
        // 反序摆放：列表第一个（最新编辑）在最下面、最外层；越旧越靠上
        var top = topOffset.toFloat()
        for (i in list.indices.reversed()) {
            val c = list[i]
            setTop(c, top)
            top += ns * (revealMap[c] ?: 1f)
        }
    }

    private fun setTop(c: FrameLayout, top: Float) {
        val lp = c.layoutParams as FrameLayout.LayoutParams
        lp.topMargin = top.toInt()
        c.layoutParams = lp
    }

    fun maxStep(): Float {
        val hostH = colBox.height
        val n = (maxOf(leftCards.size, rightCards.size) - 1).coerceAtLeast(1)
        val avail = (hostH - topOffset - maxCardH - dp(14f)).toFloat()
        return (avail / (n * 1.12f)).coerceAtLeast(minStep())
    }

    private fun makeCard(n: Note): FrameLayout {
        val titleText = n.title.ifBlank { "无标题" }
        val h = hashOf(titleText)
        val cardH = dp(138f + (h % 4) * 11f)
        val card = FrameLayout(this)
        card.layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, cardH)
        val look = cardLook(n)
        // 文字色随「壁纸 + 蒙层」的明度自动选：深底 → 纸白；浅底 → 墨
        val inkC = if (look.dark) 0xFFFFFDF7.toInt() else Themes.color(this@FolderActivity, R.attr.cInk)
        val subC = if (look.dark) 0xCCFFFDF7.toInt() else Themes.color(this@FolderActivity, R.attr.cSub)
        val bg = look.bg ?: ContextCompat.getDrawable(this, R.drawable.bg_card)
        if (bg != null) {
            bg.mutate()
            bg.alpha = (Settings.cardOpacity(wallKey) * 255 / 100).coerceIn(26, 255)
            card.background = bg
        }
        card.tag = n

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12f), dp(9f), dp(10f), dp(6f))
        }
        val titleRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val title = TextView(this).apply {
            text = titleText
            setTextColor(inkC)
            textSize = 14f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setTypeface(android.graphics.Typeface.create("serif", android.graphics.Typeface.NORMAL))
        }
        titleRow.addView(title, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val date = TextView(this).apply {
            val df = java.text.SimpleDateFormat("M月d日", java.util.Locale.CHINA)
            text = df.format(java.util.Date(n.updatedAt))
            setTextColor(subC)
            textSize = 9f
            letterSpacing = 0.08f
        }
        val excerpt = TextView(this).apply {
            text = RichText.plain(n.content)
            setTextColor(subC)
            textSize = 11.5f
            maxLines = 4
            ellipsize = android.text.TextUtils.TruncateAt.END
            setLineSpacing(dp(2f).toFloat(), 1f)
        }
        val lpEx = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        lpEx.topMargin = dp(3f)
        content.addView(titleRow)
        content.addView(excerpt, lpEx)
        card.addView(content, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        val dateLp = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.START
        )
        dateLp.marginStart = dp(12f)
        dateLp.bottomMargin = dp(7f)
        card.addView(date, dateLp)

        val circle = TextView(this).apply {
            gravity = Gravity.CENTER
            textSize = 12f
            setTextColor(0xFFFFFFFF.toInt())
            background = ContextCompat.getDrawable(this@FolderActivity, R.drawable.circle_off)
            visibility = View.GONE
        }
        val clp = FrameLayout.LayoutParams(dp(20f), dp(20f), Gravity.TOP or Gravity.END)
        clp.topMargin = dp(6f)
        clp.marginEnd = dp(8f)
        card.addView(circle, clp)
        circles[card] = circle

        if (n.isPrivate) card.addView(badge("私", R.attr.cRed))
        if (n.pinned) card.addView(badge("钉", R.attr.cAccent))

        card.translationZ = dp(1.2f).toFloat()
        card.setOnClickListener { if (selecting) toggle(card) else openEditor(n) }
        // 长按拾起（330ms ≈ 系统 500ms 的 2/3）：跟手拖动；松手按左右半屏落位；原位松手 = 多选
        card.setOnTouchListener { v, e ->
            val c = v as FrameLayout
            if (selecting) {
                false
            } else {
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        pickStartRawX = e.rawX
                        pickStartRawY = e.rawY
                        pickMoved = false
                        c.animate().scaleX(0.975f).scaleY(0.975f).setDuration(90).start()
                        pickRunnable?.let { pickHandler.removeCallbacks(it) }
                        val r = Runnable { pickUp(c) }
                        pickRunnable = r
                        pickHandler.postDelayed(r, holdMs)
                        false
                    }
                    MotionEvent.ACTION_MOVE -> {
                        if (pickCard === c) {
                            val dx = e.rawX - pickStartRawX
                            val dy = e.rawY - pickStartRawY
                            if (!pickMoved && abs(dx) + abs(dy) > dp(6f)) pickMoved = true
                            if (pickMoved) {
                                val sw = resources.displayMetrics.widthPixels.toFloat()
                                val sh = resources.displayMetrics.heightPixels.toFloat()
                                val sx = pickStartSx + dx
                                val sy = pickStartSy + dy
                                val cx = sx.coerceIn(-c.width * 0.6f, sw - c.width * 0.4f)
                                val cy = sy.coerceIn(-c.height * 0.6f, sh - c.height * 0.4f)
                                c.translationX = pickStartTx + (cx - pickStartSx)
                                c.translationY = pickStartTy + (cy - pickStartSy)
                            }
                            true
                        } else {
                            if (abs(e.rawX - pickStartRawX) + abs(e.rawY - pickStartRawY) > dp(24f)) {
                                pickRunnable?.let { pickHandler.removeCallbacks(it) }
                            }
                            false
                        }
                    }
                    MotionEvent.ACTION_UP -> {
                        pickRunnable?.let { pickHandler.removeCallbacks(it) }
                        val wasPick = pickCard === c
                        if (wasPick) {
                            finishPick(e.rawX, e.rawY, false)
                        } else {
                            c.animate().scaleX(1f).scaleY(1f).setDuration(120).start()
                        }
                        wasPick
                    }
                    MotionEvent.ACTION_CANCEL -> {
                        pickRunnable?.let { pickHandler.removeCallbacks(it) }
                        val wasPick = pickCard === c
                        if (wasPick) {
                            finishPick(0f, 0f, true)
                        } else {
                            c.animate().scaleX(1f).scaleY(1f).setDuration(120).start()
                        }
                        wasPick
                    }
                    else -> false
                }
            }
        }
        revealMap[card] = 0.88f + ((h / 7) % 3) * 0.12f
        heightMap[card] = cardH
        return card
    }

    private fun updateCardAlpha() {
        val a = (Settings.cardOpacity(wallKey) * 255 / 100).coerceIn(26, 255)
        cards.forEach { c2 -> c2.background?.alpha = a }
    }

    private class CardLook(val bg: android.graphics.drawable.Drawable?, val dark: Boolean)

    /**
     * 卡片的「外观」+「该用什么颜色的字」。
     *
     * 有壁纸的卡片：**先算「壁纸 + 蒙层」合成之后的明度**，再决定用墨色还是纸白 ——
     * 这就是夕汀规范里的「**自动明度适配**」，顺手解决"深色壁纸上的字看不清"。
     * 没有壁纸（纸底）→ 墨色。
     */
    private fun cardLook(n: Note): CardLook {
        val w = n.wall
        if (w.isEmpty()) return CardLook(null, false)

        // 蒙层浓度可调（默认 35%，与 v0.35 的写死值一致 → 观感没变）
        val a = (Settings.cardScrim(wallKey) * 255 / 100).coerceIn(0, 255)
        val scrim = (a shl 24) or 0xFBF8F0
        val oi = Settings.openIndex(w)
        val custom = File(filesDir, "wallnote_" + n.id + ".jpg")

        val bmp: android.graphics.Bitmap? = when {
            w == "custom" && custom.exists() -> Settings.decode(custom.absolutePath, 720)
            oi >= 0 -> Settings.assetBitmap(this, oi, 720)
            else -> null
        }

        if (bmp == null) {
            // 预设纸色之类：浅底 → 墨字
            val d = Settings.presetDrawable(w.toIntOrNull() ?: 0, "page")
            d.cornerRadius = dp(9f).toFloat()
            d.setStroke(dp(1f), Themes.color(this@FolderActivity, R.attr.cLine))
            return CardLook(d, false)
        }

        val dark = CardWallDrawable.blendedIsDark(w + "@" + n.id, bmp, scrim)
        return CardLook(
            CardWallDrawable(bmp, dp(9f).toFloat(), scrim, Themes.color(this@FolderActivity, R.attr.cLine), dp(1f).toFloat()),
            dark
        )
    }

    private fun badge(text: String, colorAttr: Int): TextView {
        val b = TextView(this).apply {
            this.text = text
            textSize = 9f
            setTextColor(Themes.color(this@FolderActivity, colorAttr))
            setPadding(dp(5f), dp(1f), dp(5f), dp(1f))
            background = ContextCompat.getDrawable(this@FolderActivity, R.drawable.bg_badge)
        }
        val lp = FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.START)
        lp.marginStart = dp(12f)
        lp.bottomMargin = dp(6f)
        b.layoutParams = lp
        return b
    }

    // ===== 长按拾起 / 拖动落位 =====
    private fun pickUp(card: FrameLayout) {
        if (selecting || pickCard != null) return
        pickCard = card
        pickMoved = false
        val loc = IntArray(2)
        card.getLocationOnScreen(loc)
        pickStartSx = loc[0].toFloat()
        pickStartSy = loc[1].toFloat()
        pickStartTx = card.translationX
        pickStartTy = card.translationY
        card.translationZ = dp(30f).toFloat()
        card.animate().scaleX(1.05f).scaleY(1.05f).setDuration(110).start()
        card.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        spreadHost?.holdOff = true
    }

    private fun finishPick(rawX: Float, rawY: Float, cancel: Boolean) {
        val card = pickCard ?: return
        pickCard = null
        spreadHost?.holdOff = false
        card.translationZ = dp(1.2f).toFloat()
        card.animate().scaleX(1f).scaleY(1f).setDuration(110).start()
        if (cancel) {
            card.animate().translationX(pickStartTx).translationY(pickStartTy).setDuration(150)
                .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
            return
        }
        if (!pickMoved) {
            enterSelection(card)
            return
        }
        val note = card.tag as? Note ?: return
        val sw = resources.displayMetrics.widthPixels
        val col = if (rawX < sw / 2f) 0 else 1
        Repo.setNoteCol(note.id, col)
        reloadKeepStep()
    }

    private fun enterSelection(card: FrameLayout) {
        selecting = true
        toggle(card)
    }

    private fun toggle(card: FrameLayout) {
        if (selected.contains(card)) selected.remove(card) else selected.add(card)
        if (selected.isEmpty()) exitSelection() else updateSelectionUi()
    }

    private fun updateSelectionUi() {
        findViewById<TextView>(R.id.tvSelTitle).text = "已选择 " + selected.size + " 项"
        cards.forEach { c ->
            val on = selected.contains(c)
            val circle = circles[c]
            circle?.visibility = if (selecting) View.VISIBLE else View.GONE
            circle?.text = if (on) "✓" else ""
            circle?.background = ContextCompat.getDrawable(this, if (on) R.drawable.circle_on else R.drawable.circle_off)
        }
        val vis = if (selecting) View.VISIBLE else View.GONE
        val normal = if (selecting) View.GONE else View.VISIBLE
        findViewById<TextView>(R.id.tvBack).visibility = normal
        findViewById<TextView>(R.id.tvFolderName).visibility = normal
        findViewById<TextView>(R.id.fabAddNote).visibility = normal
        findViewById<TextView>(R.id.tvLookF).visibility = normal
        findViewById<TextView>(R.id.tvSelClose).visibility = vis
        findViewById<TextView>(R.id.tvSelTitle).visibility = vis
        findViewById<LinearLayout>(R.id.selBar).visibility = vis
    }

    private fun exitSelection() {
        selecting = false
        selected.clear()
        updateSelectionUi()
    }

    private fun selectedNotes(): List<Note> = selected.mapNotNull { it.tag as? Note }

    private fun actPrivate() {
        val ids = selectedNotes().map { it.id }
        Repo.privatize(ids)
        toast("已设为隐私")
        reloadKeepStep()
    }

    private fun actPin() {
        val ids = selectedNotes().map { it.id }
        Repo.pin(ids)
        toast("已置顶")
        reloadKeepStep()
    }

    private fun actMove() {
        val names = Repo.folderNames()
        AlertDialog.Builder(this)
            .setTitle("移动到：")
            .setItems(names.toTypedArray()) { _, i ->
                val ids = selectedNotes().map { it.id }
                Repo.moveTo(ids, names[i])
                toast("已移动到「" + names[i] + "」（" + ids.size + " 项）")
                reloadKeepStep()
            }
            .setNegativeButton("取消", null)
            .show().also { com.sideroca.shinian.ui.UiDialogControls.attach(this@FolderActivity, it) }
    }

    private fun actDel() {
        val ids = selectedNotes().map { it.id }
        val dlg = AlertDialog.Builder(this)
            .setTitle("把 " + ids.size + " 项移入回收站？")
            .setMessage("移入回收站可还原；直接删除不可恢复。")
            .setPositiveButton("移入") { _, _ ->
                Repo.softDelete(ids)
                toast("已移入回收站（可在回收站还原）")
                reloadKeepStep()
            }
            .setNeutralButton("直接删除") { _, _ ->
                Repo.purge(ids)
                toast("已永久删除 " + ids.size + " 项")
                reloadKeepStep()
            }
            .setNegativeButton("取消", null)
            .show().also { com.sideroca.shinian.ui.UiDialogControls.attach(this@FolderActivity, it) }
        // 「直接删除」放最左边，红色；其余保持原有语义色
        dlg.getButton(android.content.DialogInterface.BUTTON_NEUTRAL)
            ?.setTextColor(Themes.color(this, R.attr.cRed))
        try {
            val w = (resources.displayMetrics.widthPixels - dp(48f)).coerceAtLeast(dp(240f))
            dlg.window?.setLayout(w, android.view.WindowManager.LayoutParams.WRAP_CONTENT)
        } catch (t: Throwable) {
        }
    }

    private fun openEditor(n: Note) {
        startActivity(Intent(this, com.sideroca.shinian.editor.FinalEditActivity::class.java).putExtra("id", n.id))
    }

    private var lastLookTap = 0L

    private fun toggleLookF() {
        val p = findViewById<LinearLayout>(R.id.lookPanelF)
        val show = p.visibility != View.VISIBLE
        p.visibility = if (show) View.VISIBLE else View.GONE
        findViewById<View>(R.id.fabAddNote).visibility = if (show) View.GONE else View.VISIBLE
    }

    private fun startCropFor(uri: Uri) {
        try {
            val src = File(cacheDir, "crop_src_stack.jpg")
            contentResolver.openInputStream(uri)?.use { input ->
                src.outputStream().use { out -> input.copyTo(out) }
            }
            cropResult.launch(
                Intent(this, CropActivity::class.java)
                    .putExtra("src", src.absolutePath)
                    .putExtra("target", wallKey)
            )
        } catch (e: Exception) {
            Toast.makeText(this, "图片读取失败", Toast.LENGTH_SHORT).show()
        }
    }

    /** 和首页同一套 edge-to-edge：壁纸铺到状态栏，内容让开系统栏 */
    private fun applyEdgeInsets() {
        val content = findViewById<View>(R.id.folderContent)
        val baseTop = content.paddingTop
        val baseBottom = content.paddingBottom
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(content) { v, insets ->
            val sys = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            v.setPadding(v.paddingLeft, baseTop + sys.top, v.paddingRight, baseBottom + sys.bottom)
            insets
        }
        content.requestApplyInsets()
    }

    private fun applyLook() {
        Settings.applyLook(
            this, wallKey,
            findViewById<ImageView>(R.id.bgImage),
            findViewById<View>(R.id.bgBase),
            findViewById<View>(R.id.bgScrim)
        )
        Settings.applyStatusBarFlat(this, wallKey)
    }

    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_SHORT).show()

    inner class SpreadHost(context: Context) : FrameLayout(context) {

        var holdOff = false
        private var downY = 0f
        private var startStep = 0f
        private var dragging = false
        private var blankDown = false
        private val slop = ViewConfiguration.get(context).scaledTouchSlop

        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
            val gap = dp(10f)
            val colW = ((w - gap) / 2).coerceAtLeast(1)
            val lpL = colL.layoutParams as LayoutParams
            lpL.width = colW
            lpL.height = h
            lpL.leftMargin = 0
            lpL.topMargin = 0
            colL.layoutParams = lpL
            val lpR = colR.layoutParams as LayoutParams
            lpR.width = colW
            lpR.height = h
            lpR.leftMargin = colW + gap
            lpR.topMargin = 0
            colR.layoutParams = lpR
        }

        private fun delta(dy: Float): Float {
            val dd = dy.toDouble()
            return if (dd >= 0) {
                (dp(110f) * (1 - Math.exp(-dd / dp(260f)))).toFloat()
            } else {
                (-(dp(90f) * (1 - Math.exp(dd / dp(200f))))).toFloat()
            }
        }

        override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
            if (holdOff) return false
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downY = ev.y
                    startStep = step
                    dragging = false
                    blankDown = false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!dragging && abs(ev.y - downY) > slop) dragging = true
                }
            }
            return dragging
        }

        override fun onTouchEvent(ev: MotionEvent): Boolean {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downY = ev.y
                    startStep = step
                    dragging = false
                    blankDown = true
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dy = ev.y - downY
                    if (abs(dy) > slop) dragging = true
                    if (dragging) {
                        setSpread((startStep + delta(dy)).coerceIn(minStep(), maxStep()))
                    }
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (!dragging && blankDown && selecting) exitSelection()
                    dragging = false
                    blankDown = false
                    return true
                }
            }
            return true
        }
    }
}

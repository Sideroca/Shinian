package com.sideroca.shinian

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.EditText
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

class MainActivity : AppCompatActivity() {

    private val d by lazy { resources.displayMetrics.density }
    private fun dp(v: Float) = (v * d).toInt()

    private var firstRows = true
    private var curPage = 1L

    private lateinit var lookBar: LookBar
    private val pickWall = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) startCropFor(uri)
    }
    private val cropResult = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == RESULT_OK) {
            Settings.setWall("page", "custom")
            lookBar.rebuild()
            applyLook()
        }
    }

    private val pickZip = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            Toast.makeText(this, "导入中…", Toast.LENGTH_SHORT).show()
            Thread {
                try {
                    val n = Backup.importAll(this, uri)
                    runOnUiThread {
                        Toast.makeText(this, "已导入 " + n + " 条笔记", Toast.LENGTH_LONG).show()
                        fillRows()
                    }
                } catch (t: Throwable) {
                    runOnUiThread {
                        Toast.makeText(this, "导入失败：" + t.message, Toast.LENGTH_LONG).show()
                    }
                }
            }.start()
        }
    }

    // ===== 拖拽状态（自由摆放：幽灵层 + 落点即定）=====
    private val blockViews = LinkedHashMap<String, View>()
    private var dragGhost: View? = null
    private var dragOriginal: View? = null
    private var dragFolder: FolderEntity? = null
    private val hostLoc = IntArray(2)
    private var grabDX = 0f
    private var grabDY = 0f
    private var trashHot = false
    private var dragNote: Note? = null
    private val noteViews = mutableListOf<View>()

    // ===== 画布（缩放/拖动）=====
    /** 画布缩放的上下限。「无限变小」是用户明确要的 —— 0.1 已经足够把整张纸收进视野 */
    private val minZoom = 0.1f
    private val maxZoom = 4f

    private var canvasScale = 1f
    private var canvasTx = 0f
    private var canvasTy = 0f

    /**
     * 「纸」有多大（局部坐标允许的范围 = 这个倍数 × 一屏）。
     *
     * ⚠️ **不要改回 1** —— 那正是用户实测到的"松手时位移"的来源：
     *   纸只有一屏大时，把块往屏幕边缘拖会被 `coerceIn` **硬夹回来**；
     *   缩放之后更明显（scale=2 时屏幕右半边的局部坐标必然超界 → 拖到右半屏必被夹）。
     */
    private val paperSpan = 2f
    private lateinit var scaleDetector: android.view.ScaleGestureDetector

    // ===== 首页内搜索模式 =====
    private var searchMode = false
    private val sHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var sPending: Runnable? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Settings.init(this)
        Repo.init(this)
        Logs.i("App", "拾念启动 v" + BuildConfig.VERSION_NAME + " · 笔记 " + Repo.allNotes().size + " 条")
        setContentView(R.layout.activity_main)

        lookBar = LookBar(
            this,
            { Settings.wall("page") },
            { Settings.setWall("page", it) },
            "page",
            { Settings.customFile(this, "page") },
            { applyLook(); updateBlockAlpha() },
            { pickWall.launch("image/*") },
            "page",
            "page"
        )
        lookBar.attach(findViewById(R.id.lookInner))
        findViewById<TextView>(R.id.btnAppear).setOnClickListener { toggleLook() }
        Touch.press(findViewById(R.id.btnAppear), 0.95f)
        findViewById<TextView>(R.id.lookClose).setOnClickListener { toggleLook() }
        val fab = findViewById<TextView>(R.id.fabAdd)
        fab.setOnClickListener { askNewFolder() }
        Touch.press(fab, 0.92f)
        // 试验田入口 A：外观面板底部按钮；入口 B（备用）：长按左上角版本号
        findViewById<TextView>(R.id.btnLab).setOnClickListener { openLab() }
        findViewById<TextView>(R.id.tvInfo).setOnLongClickListener {
            openLab()
            Toast.makeText(this, "试验田已打开", Toast.LENGTH_SHORT).show()
            true
        }
        // 文件夹按钮外观设置页
        findViewById<TextView>(R.id.btnShapeStyle).setOnClickListener {
            startActivity(Intent(this, ButtonStyleActivity::class.java))
        }
        Touch.press(findViewById(R.id.btnShapeStyle), 0.95f)
        findViewById<TextView>(R.id.btnCustomStyle).setOnClickListener {
            startActivity(Intent(this, CustomStyleActivity::class.java))
        }
        Touch.press(findViewById(R.id.btnCustomStyle), 0.95f)
        curPage = Settings.currentPage()

        // 底部搜索条（留在本页：搜索模式）/ 正文字体 / 备份与恢复 / 回收站
        findViewById<TextView>(R.id.btnSearchBar).setOnClickListener { enterSearch() }
        Touch.press(findViewById(R.id.btnSearchBar), 0.97f)
        // 退出搜索：点空白处（不再有「取消」按钮，搜索框长度固定）；返回键同样有效
        findViewById<View>(R.id.searchLayer).setOnClickListener { exitSearch() }
        findViewById<View>(R.id.searchScroll).setOnClickListener { exitSearch() }
        findViewById<View>(R.id.searchResults).setOnClickListener { exitSearch() }
        findViewById<TextView>(R.id.fabAdd2).setOnClickListener { askNewFolder() }
        Touch.press(findViewById(R.id.fabAdd2), 0.92f)
        findViewById<EditText>(R.id.etSearchBox).addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                sPending?.let { sHandler.removeCallbacks(it) }
                val r = Runnable { runSearchNow(findViewById<EditText>(R.id.etSearchBox).text.toString().trim()) }
                sPending = r
                sHandler.postDelayed(r, 220)
            }
        })
        findViewById<TextView>(R.id.btnFont).setOnClickListener { fontDialog() }
        Touch.press(findViewById(R.id.btnFont), 0.95f)
        findViewById<TextView>(R.id.btnBackup).setOnClickListener { backupDialog() }
        Touch.press(findViewById(R.id.btnBackup), 0.95f)
        findViewById<TextView>(R.id.btnTrash).setOnClickListener {
            startActivity(Intent(this, TrashActivity::class.java))
        }
        Touch.press(findViewById(R.id.btnTrash), 0.95f)
        updateFontLabel()
        // 整理：一键归位（清除自定义坐标，动画回网格）
        findViewById<TextView>(R.id.btnTidy).setOnClickListener { tidyUp() }
        // 长按「整理」→ 版式预览（架构阶段 3 的验证入口：只读，不写任何数据）
        findViewById<TextView>(R.id.btnTidy).setOnLongClickListener {
            startActivity(Intent(this, LayoutPreviewActivity::class.java))
            true
        }
        Touch.press(findViewById(R.id.btnTidy), 0.95f)

        val box = findViewById<FrameLayout>(R.id.rowsBox)

        // 画布：恢复上次的缩放/位移
        val cp = getSharedPreferences("canvas", MODE_PRIVATE)
        canvasScale = cp.getFloat("s", 1f)
        canvasTx = cp.getFloat("x", 0f)
        canvasTy = cp.getFloat("y", 0f)

        // 双指缩放（以手指焦点为中心，0.5x ~ 4x）
        scaleDetector = android.view.ScaleGestureDetector(this, object : android.view.ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(d: android.view.ScaleGestureDetector): Boolean {
                val old = canvasScale
                val ns = (old * d.scaleFactor).coerceIn(minZoom, maxZoom)
                if (abs(ns - old) < 0.001f) return true
                val px = d.focusX - box.left
                val py = d.focusY - box.top
                val flX = (px - canvasTx) / old
                val flY = (py - canvasTy) / old
                canvasScale = ns
                canvasTx = px - ns * flX
                canvasTy = py - ns * flY
                applyCanvas()
                return true
            }
        })

        // 单指拖动（在网格空白处平移画布，松手不归位）
        var panLX = 0f
        var panLY = 0f
        box.isClickable = true
        box.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    panLX = e.rawX
                    panLY = e.rawY
                    false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (e.pointerCount == 1) {
                        canvasTx += e.rawX - panLX
                        canvasTy += e.rawY - panLY
                        panLX = e.rawX
                        panLY = e.rawY
                        applyCanvas()
                        true
                    } else {
                        false
                    }
                }
                else -> false
            }
        }

        applyLook()
        fillRows()
        applyCanvas()
        box.post { applyCanvas() }

        val crash = getSharedPreferences("crash", MODE_PRIVATE).getString("last", null)
        if (!crash.isNullOrEmpty()) {
            showCrashDialog(crash)
        }
    }

    override fun onResume() {
        super.onResume()
        applyLook()
        fillRows()
    }

    override fun onBackPressed() {
        if (searchMode) {
            exitSearch()
            return
        }
        super.onBackPressed()
    }

    override fun onPause() {
        if (dragGhost != null) endDrag(0f, 0f, true)
        getSharedPreferences("canvas", MODE_PRIVATE).edit()
            .putFloat("s", canvasScale)
            .putFloat("x", canvasTx)
            .putFloat("y", canvasTy)
            .apply()
        super.onPause()
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        try {
            if (this::scaleDetector.isInitialized) {
                val pv = findViewById<View>(R.id.rowsBox)?.parent as? View
                if (pv != null) {
                    val pl = IntArray(2)
                    pv.getLocationOnScreen(pl)
                    val dl = IntArray(2)
                    window.decorView.getLocationOnScreen(dl)
                    val copy = MotionEvent.obtain(ev)
                    copy.offsetLocation((dl[0] - pl[0]).toFloat(), (dl[1] - pl[1]).toFloat())
                    scaleDetector.onTouchEvent(copy)
                    copy.recycle()
                }
            }
        } catch (t: Throwable) {
        }
        return super.dispatchTouchEvent(ev)
    }

    private fun applyCanvas() {
        val box = findViewById<FrameLayout>(R.id.rowsBox)
        box.pivotX = 0f
        box.pivotY = 0f
        box.scaleX = canvasScale
        box.scaleY = canvasScale
        box.translationX = canvasTx
        box.translationY = canvasTy
    }

    // ===== 文件夹摆放（网格位 + 自定义坐标）=====
    private fun fillRows() {
        val pages = Repo.pages()
        if (pages.isNotEmpty() && pages.none { it.id == curPage }) {
            curPage = pages.first().id
            Settings.setCurrentPage(curPage)
        }
        buildPageBar()
        renderFolders(Repo.folders().filter { it.pageId == curPage })
    }

    // ===== 首页分页标签栏（照小米笔记：可横滑白色胶囊，选中浅灰） =====
    private fun buildPageBar() {
        val row = findViewById<LinearLayout>(R.id.pageRow)
        row.removeAllViews()
        val pages = Repo.pages()
        for (p in pages) {
            val active = p.id == curPage
            val chip = TextView(this).apply {
                text = p.name
                textSize = 13.5f
                setPadding(dp(16f), dp(9f), dp(16f), dp(9f))
                isClickable = true
                setTextColor(ContextCompat.getColor(this@MainActivity, if (active) R.color.ink else R.color.sub))
                background = ContextCompat.getDrawable(
                    this@MainActivity,
                    if (active) R.drawable.bg_page_chip_on else R.drawable.bg_page_chip
                )
                elevation = dp(1.5f).toFloat()
                if (active) setTypeface(typeface, android.graphics.Typeface.BOLD)
            }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            lp.marginEnd = dp(8f)
            chip.setOnClickListener {
                if (p.id != curPage) {
                    curPage = p.id
                    Settings.setCurrentPage(curPage)
                    val box = findViewById<FrameLayout>(R.id.rowsBox)
                    box.animate().alpha(0f).setDuration(90).withEndAction {
                        renderFolders(Repo.folders().filter { it.pageId == curPage })
                        buildPageBar()
                        box.animate().alpha(1f).setDuration(170).start()
                    }.start()
                }
            }
            chip.setOnLongClickListener {
                pageMenu(p)
                true
            }
            row.addView(chip, lp)
        }
        val add = TextView(this).apply {
            text = "＋"
            textSize = 15f
            setPadding(dp(13f), dp(8f), dp(13f), dp(8f))
            isClickable = true
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.sub))
        }
        val alp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        alp.marginEnd = dp(8f)
        add.setOnClickListener { askNewPage() }
        row.addView(add, alp)
        row.post {
            val idx = pages.indexOfFirst { it.id == curPage }
            if (idx >= 0 && idx < row.childCount) {
                val c = row.getChildAt(idx)
                findViewById<android.widget.HorizontalScrollView>(R.id.pageBar)
                    .smoothScrollTo((c.left - dp(40f)).coerceAtLeast(0), 0)
            }
        }
    }

    private fun askNewPage() {
        val input = EditText(this).apply {
            hint = "页面名（最多 8 个字）"
            isSingleLine = true
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.ink))
            setHintTextColor(ContextCompat.getColor(this@MainActivity, R.color.sub))
        }
        val wrap = LinearLayout(this)
        wrap.setPadding(dp(20f), dp(10f), dp(20f), 0)
        wrap.addView(
            input,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )
        AlertDialog.Builder(this)
            .setTitle("新建页面")
            .setView(wrap)
            .setPositiveButton("创建") { _, _ ->
                val id = Repo.addPage(input.text.toString())
                if (id != null && id > 0) {
                    curPage = id
                    Settings.setCurrentPage(id)
                    fillRows()
                } else {
                    Toast.makeText(this, "名字不行（空 / 重复 / 超过 8 字）", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun pageMenu(p: PageEntity) {
        AlertDialog.Builder(this)
            .setTitle("页面「" + p.name + "」")
            .setItems(arrayOf("重命名", "删除")) { _, which ->
                if (which == 0) {
                    val et = EditText(this).apply {
                        setText(p.name)
                        isSingleLine = true
                        setTextColor(ContextCompat.getColor(this@MainActivity, R.color.ink))
                    }
                    AlertDialog.Builder(this)
                        .setTitle("重命名页面")
                        .setView(et)
                        .setPositiveButton("确定") { _, _ ->
                            if (!Repo.renamePage(p.id, et.text.toString())) {
                                Toast.makeText(this, "名字不行（空 / 重复 / 超过 8 字）", Toast.LENGTH_SHORT).show()
                            }
                            buildPageBar()
                        }
                        .setNegativeButton("取消", null)
                        .show()
                } else {
                    AlertDialog.Builder(this)
                        .setTitle("删除页面「" + p.name + "」？")
                        .setMessage("页面里的标签和笔记会移动到其他页面。")
                        .setPositiveButton("删除") { _, _ ->
                            Repo.deletePage(p.id)
                            if (Repo.pages().none { it.id == curPage }) {
                                curPage = Repo.pages().firstOrNull()?.id ?: 1L
                                Settings.setCurrentPage(curPage)
                            }
                            fillRows()
                        }
                        .setNegativeButton("取消", null)
                        .show()
                }
            }
            .show()
    }

    private fun renderFolders(list: List<FolderEntity> = Repo.folders()) {
        val counts = HashMap<String, Int>()
        Repo.counts().forEach { counts[it.folder] = it.cnt }
        val total = counts.values.sum()
        findViewById<TextView>(R.id.tvInfo).text =
            "v" + BuildConfig.VERSION_NAME + " · 共 " + total + " 条 · 本机存储"

        val box = findViewById<FrameLayout>(R.id.rowsBox)
        box.removeAllViews()
        blockViews.clear()
        noteViews.clear()

        if (box.width == 0) {
            box.post { if (box.width > 0) renderFolders(list) }
            return
        }
        layoutNotes(box, Repo.homeNotes().filter { it.pageId == curPage })
        layoutBlocks(box, list, counts)
    }

    /** 自由摆放渲染：没拖过的用网格位；拖动过的固定在自定义坐标 */
    private fun layoutBlocks(box: FrameLayout, list: List<FolderEntity>, counts: Map<String, Int>) {
        val grid = computeGrid(list, box.width, box.height)

        for ((i, f) in list.withIndex()) {
            val sz = blockSizeOf(f.name)
            val w = sz[0]
            val h = sz[1]
            val b = makeFolderBlock(f.name, counts[f.name] ?: 0)
            blockViews[f.name] = b
            attachBlockTouch(b, f)
            box.addView(b, FrameLayout.LayoutParams(w, h))

            val g = grid[f.name]
            val custom = f.fx >= 0f && f.fy >= 0f
            val tx = if (custom) f.fx else (if (g != null) g[0].toFloat() else dp(6f).toFloat())
            val ty = if (custom) f.fy else (if (g != null) g[1].toFloat() else dp(6f).toFloat())
            val nx = tx.coerceIn(0f, (box.width * paperSpan - w).coerceAtLeast(0f))
            val ny = ty.coerceIn(0f, (box.height * paperSpan - h).coerceAtLeast(0f))

            b.translationZ = dp(6f).toFloat()
            if (firstRows) {
                b.alpha = 0f
                b.x = nx
                b.y = ny + dp(14f)
                b.animate()
                    .alpha(1f)
                    .y(ny)
                    .setDuration(280)
                    .setStartDelay((i * 46).toLong())
                    .setInterpolator(android.view.animation.DecelerateInterpolator())
                    .start()
            } else {
                b.alpha = 1f
                b.x = nx
                b.y = ny
            }
        }
        if (firstRows) {
            firstRows = false
            val fab = findViewById<TextView>(R.id.fabAdd)
            fab.alpha = 0f
            fab.scaleX = 0.9f
            fab.scaleY = 0.9f
            fab.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(280)
                .setStartDelay((list.size * 46 + 120).toLong())
                .setInterpolator(android.view.animation.DecelerateInterpolator())
                .start()
        }
    }

    /** 网格排布（每行最多 4 个、宽度自适应、行内居中）：没拖过的和「整理」都用它 */
    // ===== 首页笔记块：渲染 / 触摸 / 拖拽 =====
    private fun viewLabel(n: Note) = n.title.ifBlank { "无标题" }

    private fun layoutNotes(box: FrameLayout, list: List<Note>) {
        for ((i, n) in list.withIndex()) {
            val w = dp(150f)
            val h = dp(138f)
            val b = makeNoteBlock(n)
            noteViews.add(b)
            attachNoteTouch(b, n)
            box.addView(b, FrameLayout.LayoutParams(w, h))
            val nx = n.hx.coerceIn(0f, (box.width * paperSpan - w).coerceAtLeast(0f))
            val ny = n.hy.coerceIn(0f, (box.height * paperSpan - h).coerceAtLeast(0f))
            b.translationZ = dp(6f).toFloat()
            if (firstRows) {
                b.alpha = 0f
                b.x = nx
                b.y = ny + dp(14f)
                b.animate()
                    .alpha(1f)
                    .y(ny)
                    .setDuration(280)
                    .setStartDelay((i * 46).toLong())
                    .setInterpolator(android.view.animation.DecelerateInterpolator())
                    .start()
            } else {
                b.alpha = 1f
                b.x = nx
                b.y = ny
            }
        }
    }

    private fun makeNoteBlock(n: Note): FrameLayout {
        val block = FrameLayout(this).apply {
            background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_home_note_card)
            isClickable = true
            isFocusable = true
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14f), dp(12f), dp(12f), 0)
        }
        val nameView = TextView(this).apply {
            text = viewLabel(n)
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.ink))
            textSize = 16f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setTypeface(android.graphics.Typeface.create("serif", android.graphics.Typeface.NORMAL))
        }
        content.addView(nameView)
        val plain = RichText.plain(n.content).trim()
        if (plain.isNotEmpty()) {
            val excerpt = TextView(this).apply {
                text = plain
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.sub))
                textSize = 11f
                maxLines = 4
                ellipsize = android.text.TextUtils.TruncateAt.END
                setLineSpacing(dp(1.5f).toFloat(), 1f)
            }
            val lpEx = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            lpEx.topMargin = dp(4f)
            content.addView(excerpt, lpEx)
        }
        block.addView(
            content,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT)
        )
        val date = TextView(this).apply {
            val df = java.text.SimpleDateFormat("M月d日", java.util.Locale.CHINA)
            text = df.format(java.util.Date(n.updatedAt))
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.sub))
            textSize = 11f
            letterSpacing = 0.08f
        }
        val lp2 = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.START
        )
        lp2.leftMargin = dp(14f)
        lp2.bottomMargin = dp(10f)
        block.addView(date, lp2)
        block.setOnClickListener {
            startActivity(Intent(this, EditActivity::class.java).putExtra("id", n.id))
        }
        block.background?.let {
            it.mutate()
            it.alpha = (Settings.cardOpacity("page") * 255 / 100).coerceIn(26, 255)
        }
        return block
    }

    private fun attachNoteTouch(block: View, note: Note) {
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        var downX = 0f
        var downY = 0f
        var lastX = 0f
        var lastY = 0f
        val startDrag = Runnable {
            if (dragGhost == null) {
                beginDragNote(block, note, lastX, lastY)
            }
        }
        block.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX
                    downY = e.rawY
                    lastX = downX
                    lastY = downY
                    v.animate().scaleX(0.96f).scaleY(0.96f).setDuration(80).start()
                    handler.postDelayed(startDrag, 380)
                    false
                }
                MotionEvent.ACTION_MOVE -> {
                    lastX = e.rawX
                    lastY = e.rawY
                    if (dragGhost != null) {
                        moveDrag(e.rawX, e.rawY)
                        true
                    } else {
                        if (abs(e.rawX - downX) > slop || abs(e.rawY - downY) > slop) {
                            handler.removeCallbacks(startDrag)
                        }
                        false
                    }
                }
                MotionEvent.ACTION_UP -> {
                    handler.removeCallbacks(startDrag)
                    if (dragGhost != null) {
                        endDrag(e.rawX, e.rawY, false)
                        true
                    } else {
                        v.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
                        false
                    }
                }
                MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(startDrag)
                    if (dragGhost != null) {
                        endDrag(lastX, lastY, true)
                    } else {
                        v.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
                    }
                    false
                }
                else -> false
            }
        }
    }

    private fun beginDragNote(view: View, note: Note, rawX: Float, rawY: Float) {
        val host = findViewById<ViewGroup>(android.R.id.content) ?: return
        host.getLocationOnScreen(hostLoc)
        val desk = findViewById<FrameLayout>(R.id.rowsBox)
        val parent = desk.parent as? View ?: return
        val pl = IntArray(2)
        parent.getLocationOnScreen(pl)
        val deskScreenX = pl[0] + desk.left + canvasTx
        val deskScreenY = pl[1] + desk.top + canvasTy
        val viewScreenX = deskScreenX + canvasScale * view.x
        val viewScreenY = deskScreenY + canvasScale * view.y
        grabDX = rawX - viewScreenX
        grabDY = rawY - viewScreenY
        dragOriginal = view
        dragNote = note

        val ghost = makeNoteBlock(note)
        host.addView(ghost, FrameLayout.LayoutParams(view.width, view.height))
        ghost.x = viewScreenX - hostLoc[0]
        ghost.y = viewScreenY - hostLoc[1]
        ghost.scaleX = 1.06f
        ghost.scaleY = 1.06f
        ghost.translationZ = dp(12f).toFloat()
        dragGhost = ghost

        view.visibility = View.INVISIBLE
        val chipV = findViewById<View>(R.id.trashChip)
        chipV.visibility = View.VISIBLE
        chipV.alpha = 0f
        chipV.scaleX = 0.86f
        chipV.scaleY = 0.86f
        chipV.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(200)
            .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
        findViewById<View>(R.id.btnSearchBar).visibility = View.INVISIBLE
        findViewById<View>(R.id.pageBar).visibility = View.INVISIBLE
        trashHot = false
        applyTrashColors()
        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    }

    private fun confirmDeleteNote(n: Note) {
        AlertDialog.Builder(this)
            .setTitle("删除「" + viewLabel(n) + "」？")
            .setMessage("会移入回收站（可从「外观 → 回收站」找回）。")
            .setPositiveButton("删除") { _, _ ->
                Repo.softDelete(listOf(n.id))
                renderFolders(Repo.folders().filter { it.pageId == curPage })
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun computeGrid(list: List<FolderEntity>, deskW: Int, deskH: Int): HashMap<String, IntArray> {
        val res = HashMap<String, IntArray>()
        if (deskW <= 0 || deskH <= 0) return res
        val gap = dp(9f)
        val rowGap = dp(12f)
        val blockH = if (Settings.folderShape().isEmpty()) dp(46f) else dp(62f)
        val startY = (deskH * 0.20f).toInt().coerceAtLeast(dp(24f))
        val rows = ArrayList<ArrayList<Pair<String, Int>>>()
        var cur = ArrayList<Pair<String, Int>>()
        var use = 0
        for (f in list) {
            val w = blockSizeOf(f.name)[0]
            if (cur.size >= 4 || (cur.isNotEmpty() && use + w + gap > deskW)) {
                rows.add(cur)
                cur = ArrayList()
                use = 0
            }
            cur.add(f.name to w)
            use += w + gap
        }
        if (cur.isNotEmpty()) rows.add(cur)
        var ry = startY
        for (row in rows) {
            var total = 0
            for (it in row) total += it.second
            total += gap * (row.size - 1)
            var rx = ((deskW - total) / 2).coerceAtLeast(dp(4f))
            for ((nm, w) in row) {
                res[nm] = intArrayOf(rx, ry)
                rx += w + gap
            }
            ry += blockH + rowGap
        }
        return res
    }

    /** 整理：清除全部自定义坐标，动画回到网格 */
    private fun tidyUp() {
        Repo.resetFolderXYsInPage(curPage)
        val box = findViewById<FrameLayout>(R.id.rowsBox)
        if (box.width == 0) return
        val list = Repo.folders().filter { it.pageId == curPage }
        val grid = computeGrid(list, box.width, box.height)
        var i = 0
        for (f in list) {
            val v = blockViews[f.name] ?: continue
            val g = grid[f.name] ?: continue
            v.animate()
                .x(g[0].toFloat())
                .y(g[1].toFloat())
                .setDuration(240)
                .setStartDelay((i * 20).toLong())
                .setInterpolator(android.view.animation.DecelerateInterpolator())
                .start()
            i++
        }
        // ★ 顺手把**视角**也收回来 —— 否则"整理"之后东西还是可能在你视野外。
        //   （用户原话："有时候这种位移会导致他们全部跑到屏幕外面去，我找都找不到"）
        box.postDelayed({ fitCanvas(box) }, 420)
        Toast.makeText(this, "已整理 · 视角已归位", Toast.LENGTH_SHORT).show()
    }

    /**
     * 视角「适应内容」：把所有块都收进视野里。
     * 这是"找不到东西"的**救命键** —— 缩放/平移走远了，一键回来。
     */
    private fun fitCanvas(box: FrameLayout) {
        if (box.width <= 0 || box.height <= 0) return
        val vs = ArrayList<View>()
        vs.addAll(blockViews.values)
        vs.addAll(noteViews)
        var minX = Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        for (v in vs) {
            if (v === dragGhost) continue
            minX = minOf(minX, v.x)
            minY = minOf(minY, v.y)
            maxX = maxOf(maxX, v.x + v.width)
            maxY = maxOf(maxY, v.y + v.height)
        }
        if (minX > maxX || minY > maxY) {
            setCanvas(1f, 0f, 0f)
            return
        }
        val pad = dp(18f).toFloat()
        minX -= pad
        minY -= pad
        maxX += pad
        maxY += pad
        val cw = (maxX - minX).coerceAtLeast(1f)
        val ch = (maxY - minY).coerceAtLeast(1f)
        // 只缩小不放大（放大会让人失去空间感）；下限与捏合缩放一致，免得下次一捏就跳
        val s = minOf(box.width / cw, box.height / ch).coerceIn(minZoom, 1f)
        val tx = (box.width - cw * s) / 2f - minX * s
        val ty = (box.height - ch * s) / 2f - minY * s
        setCanvas(s, tx, ty)
    }

    /** 设置视角并落盘 */
    private fun setCanvas(s: Float, tx: Float, ty: Float) {
        canvasScale = s
        canvasTx = tx
        canvasTy = ty
        applyCanvas()
        getSharedPreferences("canvas", MODE_PRIVATE).edit()
            .putFloat("s", s).putFloat("x", tx).putFloat("y", ty).apply()
    }

    private fun updateBlockAlpha() {
        val a = (Settings.cardOpacity("page") * 255 / 100).coerceIn(26, 255)
        for (v in blockViews.values) v.background?.alpha = a
        for (v in noteViews) v.background?.alpha = a
    }

    private fun blockWidth(name: String): Int {
        val tp = android.graphics.Paint()
        tp.typeface = android.graphics.Typeface.create("serif", android.graphics.Typeface.NORMAL)
        tp.textSize = 15f * resources.displayMetrics.scaledDensity
        val w = tp.measureText(name) + dp(40f)
        return w.toInt().coerceIn(dp(64f), dp(300f))
    }

    /** 当前风格下每个块的占位（宽,高），单位 px */
    private fun blockSizeOf(name: String): IntArray {
        val shape = Settings.folderShape()
        val base = dp(Settings.folderSizeDp().toFloat()).toFloat()
        if (shape.isEmpty()) return FolderStyle.barFootprint(base, name)
        return FolderStyle.footprint(
            shape, base,
            FolderStyle.measureText(name, FolderStyle.fontPx(base, shape, name))
        )
    }

    private fun makeFolderBlock(name: String, count: Int): LinearLayout {
        val shape = Settings.folderShape()
        val block = LinearLayout(this).apply {
            isClickable = true
            isFocusable = true
        }
        if (shape.isEmpty()) {
            // 长条（吃颜色与大小；默认 = 原来的素笺观感）
            val S = Settings.folderSizeDp()
            val basePx = dp(S.toFloat()).toFloat()
            val fill = Settings.folderColor()
            block.orientation = LinearLayout.HORIZONTAL
            block.gravity = Gravity.CENTER_VERTICAL
            block.background = FolderShapeDrawable("bar", fill, dp(1f).toFloat())
            block.setPadding(dp(S * 0.42f), 0, dp(S * 0.30f), 0)
            val nameColor = FolderStyle.textColor(fill)
            val countColor =
                if (fill == 0) ContextCompat.getColor(this@MainActivity, R.color.sub)
                else (nameColor and 0x00FFFFFF) or (0xC8 shl 24)
            val nameView = TextView(this).apply {
                text = name
                setTextColor(nameColor)
                setTextSize(
                    android.util.TypedValue.COMPLEX_UNIT_PX,
                    FolderStyle.fontPx(basePx, "bar", name)
                )
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setTypeface(android.graphics.Typeface.create("serif", android.graphics.Typeface.NORMAL))
            }
            val countView = TextView(this).apply {
                text = String.format("%02d", count)
                setTextColor(countColor)
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, basePx * 0.19f)
                letterSpacing = 0.1f
            }
            block.addView(nameView, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            block.addView(countView)
        } else {
            // 自定义形状：名字居中（计数不显示，与预览一致）
            block.orientation = LinearLayout.VERTICAL
            block.gravity = Gravity.CENTER
            val S = Settings.folderSizeDp()
            block.background = FolderShapeDrawable(shape, Settings.folderColor(), dp(1f).toFloat())
            if (shape == "triangle") block.setPadding(0, dp(S * 0.30f), 0, 0)
            val nameView = TextView(this).apply {
                text = name
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setTypeface(android.graphics.Typeface.create("serif", android.graphics.Typeface.NORMAL))
                setTextColor(FolderStyle.textColor(Settings.folderColor()))
                setTextSize(
                    android.util.TypedValue.COMPLEX_UNIT_PX,
                    FolderStyle.fontPx(dp(S.toFloat()).toFloat(), shape, name)
                )
            }
            block.addView(nameView)
        }
        block.setOnClickListener {
            startActivity(Intent(this, FolderActivity::class.java).putExtra("name", name))
        }
        block.background?.let {
            it.mutate()
            it.alpha = (Settings.cardOpacity("page") * 255 / 100).coerceIn(26, 255)
        }
        return block
    }

    // ===== 拖拽交互（安全版）=====
    private fun attachBlockTouch(block: View, folder: FolderEntity) {
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        var downX = 0f
        var downY = 0f
        var lastX = 0f
        var lastY = 0f
        val startDrag = Runnable {
            if (dragGhost == null) {
                beginDrag(block, folder, lastX, lastY)
            }
        }
        block.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX
                    downY = e.rawY
                    lastX = downX
                    lastY = downY
                    v.animate().scaleX(0.96f).scaleY(0.96f).setDuration(80).start()
                    handler.postDelayed(startDrag, 380)
                    false
                }
                MotionEvent.ACTION_MOVE -> {
                    lastX = e.rawX
                    lastY = e.rawY
                    if (dragGhost != null) {
                        moveDrag(e.rawX, e.rawY)
                        true
                    } else {
                        if (abs(e.rawX - downX) > slop || abs(e.rawY - downY) > slop) {
                            handler.removeCallbacks(startDrag)
                        }
                        false
                    }
                }
                MotionEvent.ACTION_UP -> {
                    handler.removeCallbacks(startDrag)
                    if (dragGhost != null) {
                        endDrag(e.rawX, e.rawY, false)
                        true
                    } else {
                        v.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
                        false
                    }
                }
                MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(startDrag)
                    if (dragGhost != null) {
                        endDrag(lastX, lastY, true)
                    } else {
                        v.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
                    }
                    false
                }
                else -> false
            }
        }
    }

    private fun buildGhost(name: String, count: Int): LinearLayout {
        val g = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_block)
            setPadding(dp(12f), 0, dp(12f), 0)
        }
        g.background?.let {
            it.mutate()
            it.alpha = (Settings.cardOpacity("page") * 255 / 100).coerceIn(26, 255)
        }
        val nameView = TextView(this).apply {
            text = name
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.ink))
            textSize = 15f
            maxLines = 1
            typeface = android.graphics.Typeface.create("serif", android.graphics.Typeface.NORMAL)
        }
        val countView = TextView(this).apply {
            text = String.format("%02d", count)
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.sub))
            textSize = 10.5f
            letterSpacing = 0.1f
        }
        g.addView(nameView, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        g.addView(countView)
        return g
    }

    private fun beginDrag(view: View, folder: FolderEntity, rawX: Float, rawY: Float) {
        val host = findViewById<ViewGroup>(android.R.id.content) ?: return
        host.getLocationOnScreen(hostLoc)
        val desk = findViewById<FrameLayout>(R.id.rowsBox)
        val parent = desk.parent as? View ?: return
        val pl = IntArray(2)
        parent.getLocationOnScreen(pl)
        // 正向公式算块的屏幕位置（画布坐标 → 屏幕）：不再向系统「问位」，避免测量口径不一致
        val deskScreenX = pl[0] + desk.left + canvasTx
        val deskScreenY = pl[1] + desk.top + canvasTy
        val viewScreenX = deskScreenX + canvasScale * view.x
        val viewScreenY = deskScreenY + canvasScale * view.y
        grabDX = rawX - viewScreenX
        grabDY = rawY - viewScreenY
        dragOriginal = view
        dragFolder = folder

        val ghost = buildGhost(folder.name, Repo.inFolder(folder.name).size)
        val lp = FrameLayout.LayoutParams(view.width, view.height)
        host.addView(ghost, lp)
        ghost.x = viewScreenX - hostLoc[0]
        ghost.y = viewScreenY - hostLoc[1]
        ghost.scaleX = 1.06f
        ghost.scaleY = 1.06f
        ghost.translationZ = dp(12f).toFloat()
        dragGhost = ghost

        view.visibility = View.INVISIBLE
        val chipV = findViewById<View>(R.id.trashChip)
        chipV.visibility = View.VISIBLE
        chipV.alpha = 0f
        chipV.scaleX = 0.86f
        chipV.scaleY = 0.86f
        chipV.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(200)
            .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
        findViewById<View>(R.id.btnSearchBar).visibility = View.INVISIBLE
        findViewById<View>(R.id.pageBar).visibility = View.INVISIBLE
        trashHot = false
        applyTrashColors()
        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    }

    private fun loc2(v: View, hostLoc: IntArray, idx: Int): Int {
        val l = IntArray(2)
        v.getLocationOnScreen(l)
        return l[idx] - hostLoc[idx]
    }

    private fun moveDrag(rawX: Float, rawY: Float) {
        val g = dragGhost ?: return
        g.x = rawX - hostLoc[0] - grabDX
        g.y = rawY - hostLoc[1] - grabDY
        updateTrashHot(rawX, rawY)
    }

    /** 靠近垃圾桶 → 「热」：放大 + 变红 + 轻震动（行业做法：磁性吸附、接近即高亮） */
    private fun updateTrashHot(rawX: Float, rawY: Float) {
        val disc = findViewById<View>(R.id.trashDisc)
        val loc = IntArray(2)
        disc.getLocationOnScreen(loc)
        val cx = loc[0] + disc.width / 2f
        val cy = loc[1] + disc.height / 2f
        val dx = (rawX - cx).toDouble()
        val dy = (rawY - cy).toDouble()
        val r = dp(150f).toDouble()
        val hot = (dx * dx + dy * dy) < r * r
        if (hot != trashHot) {
            trashHot = hot
            applyTrashScale()
            applyTrashColors()
            if (hot) findViewById<View>(R.id.trashChip).performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        }
    }

    private fun applyTrashScale() {
        val chip = findViewById<View>(R.id.trashChip)
        val s = if (trashHot) 1.12f else 1f
        chip.animate().scaleX(s).scaleY(s).setDuration(150)
            .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
    }

    private fun applyTrashColors() {
        val x = findViewById<TextView>(R.id.trashX)
        x.animate().alpha(if (trashHot) 1f else 0.55f).setDuration(140).start()
        val can = findViewById<android.widget.ImageView>(R.id.trashCan)
        can.imageTintList = android.content.res.ColorStateList.valueOf(
            if (trashHot) 0xFFE0523F.toInt() else 0xFF23201A.toInt()
        )
        findViewById<View>(R.id.trashDisc).setBackgroundResource(
            if (trashHot) R.drawable.bg_trash_disc_hot else R.drawable.bg_trash_disc
        )
    }

    private fun endDrag(rawX: Float, rawY: Float, cancel: Boolean) {
        val folder = dragFolder
        val note = dragNote
        val orig = dragOriginal
        var droppedOnTrash = false
        val chip = findViewById<View>(R.id.trashChip)
        if (!cancel && chip.visibility == View.VISIBLE && trashHot) {
            droppedOnTrash = true
        }
        dragGhost?.let {
            try {
                (it.parent as? ViewGroup)?.removeView(it)
            } catch (t: Throwable) {
            }
        }
        dragGhost = null
        chip.visibility = View.GONE
        findViewById<View>(R.id.btnSearchBar).visibility = View.VISIBLE
        findViewById<View>(R.id.pageBar).visibility = View.VISIBLE
        trashHot = false
        applyTrashColors()
        dragOriginal = null
        dragFolder = null
        dragNote = null

        if (orig == null || (folder == null && note == null)) return
        orig.animate().scaleX(1f).scaleY(1f).setDuration(140).start()

        if (cancel) {
            orig.visibility = View.VISIBLE
            return
        }
        if (droppedOnTrash) {
            orig.visibility = View.VISIBLE
            if (note != null) {
                confirmDeleteNote(note)
            } else if (folder != null) {
                confirmDeleteFolder(folder.name)
            }
            return
        }

        // 松手即定：落点 = 拿起时位置 + 手指位移（÷画布缩放）→ 画布坐标写库
        val box = findViewById<FrameLayout>(R.id.rowsBox)
        val parent = box.parent as? View ?: run {
            orig.visibility = View.VISIBLE
            return
        }
        val pl = IntArray(2)
        parent.getLocationOnScreen(pl)
        val deskScreenX = pl[0] + box.left + canvasTx
        val deskScreenY = pl[1] + box.top + canvasTy
        val deskX = (rawX - grabDX - deskScreenX) / canvasScale
        val deskY = (rawY - grabDY - deskScreenY) / canvasScale
        val w = orig.width
        val h = orig.height
        val nx = deskX.coerceIn(0f, (box.width * paperSpan - w).coerceAtLeast(0f))
        val ny = deskY.coerceIn(0f, (box.height * paperSpan - h).coerceAtLeast(0f))
        orig.bringToFront()
        orig.x = nx
        orig.y = ny
        orig.visibility = View.VISIBLE
        if (note != null) {
            Repo.setNoteXY(note.id, nx, ny)
        } else if (folder != null) {
            Repo.setFolderXY(folder.name, nx, ny)
        }
    }

    // ===== 首页内搜索（不切页）=====
    private fun enterSearch() {
        searchMode = true
        findViewById<View>(R.id.searchLayer).visibility = View.VISIBLE
        findViewById<View>(R.id.bottomBar).visibility = View.GONE
        findViewById<View>(R.id.pageBar).visibility = View.GONE
        val et = findViewById<EditText>(R.id.etSearchBox)
        et.setText("")
        findViewById<LinearLayout>(R.id.searchResults).removeAllViews()
        et.requestFocus()
        et.post {
            val imm = getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
            imm.showSoftInput(et, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
        }
    }

    private fun exitSearch() {
        searchMode = false
        val et = findViewById<EditText>(R.id.etSearchBox)
        val imm = getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
        imm.hideSoftInputFromWindow(et.windowToken, 0)
        findViewById<View>(R.id.searchLayer).visibility = View.GONE
        findViewById<View>(R.id.bottomBar).visibility = View.VISIBLE
        findViewById<View>(R.id.pageBar).visibility = View.VISIBLE
        sPending?.let { sHandler.removeCallbacks(it) }
    }

    private fun renderSearchHint(t: String) {
        val box = findViewById<LinearLayout>(R.id.searchResults)
        box.removeAllViews()
        val tv = TextView(this).apply {
            text = t
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.sub))
            textSize = 12.5f
            gravity = Gravity.CENTER
            setPadding(dp(16f), dp(9f), dp(16f), dp(9f))
            background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_search_pill)
        }
        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        lp.gravity = Gravity.CENTER_HORIZONTAL
        lp.topMargin = dp(120f)
        box.addView(tv, lp)
    }

    private fun runSearchNow(q: String) {
        if (!searchMode) return
        val box = findViewById<LinearLayout>(R.id.searchResults)
        if (q.isEmpty()) {
            box.removeAllViews()
            return
        }
        val results = Repo.search(q)
        box.removeAllViews()
        if (results.isEmpty()) {
            renderSearchHint("没找到「" + q + "」相关的笔记")
            return
        }
        val head = TextView(this).apply {
            text = "找到 " + results.size + " 条"
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.sub))
            textSize = 11f
            setPadding(0, dp(6f), 0, dp(8f))
        }
        box.addView(head)
        for (n in results) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_card)
                setPadding(dp(14f), dp(11f), dp(14f), dp(11f))
                isClickable = true
                setOnClickListener {
                    startActivity(Intent(this@MainActivity, EditActivity::class.java).putExtra("id", n.id))
                }
            }
            val title = TextView(this).apply {
                text = n.title.ifBlank { "无标题" }
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.ink))
                textSize = 14f
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setTypeface(android.graphics.Typeface.create("serif", android.graphics.Typeface.NORMAL))
            }
            val snip = TextView(this).apply {
                setText(buildSearchSnippet(n, q), TextView.BufferType.SPANNABLE)
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.sub))
                textSize = 11.5f
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
                setLineSpacing(dp(1.5f).toFloat(), 1f)
            }
            val meta = TextView(this).apply {
                text = n.folder
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.sub))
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

    private fun buildSearchSnippet(n: Note, q: String): CharSequence {
        val plain = RichText.plain(n.content)
        val idx = plain.indexOf(q, ignoreCase = true)
        if (idx < 0) {
            return if (plain.length > 64) plain.substring(0, 64) + "…" else plain
        }
        val start = (idx - 14).coerceAtLeast(0)
        val end = (idx + q.length + 40).coerceAtMost(plain.length)
        val seg = plain.substring(start, end)
        val sp = android.text.SpannableString(seg)
        val rel = idx - start
        sp.setSpan(
            android.text.style.BackgroundColorSpan(0x33B08D4F),
            rel, rel + q.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        sp.setSpan(
            android.text.style.ForegroundColorSpan(0xFF8A6A2F.toInt()),
            rel, rel + q.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        val prefix = if (start > 0) "…" else ""
        val suffix = if (end < plain.length) "…" else ""
        return android.text.TextUtils.concat(prefix, sp, suffix)
    }

    // ===== 其它 =====
    private fun fontDialog() {
        val values = arrayOf("serif", "sans", "wenkai", "xingshu", "xiaowei", "mono")
        val options = values.map { Fonts.label(it) }.toTypedArray()
        val cur = values.indexOf(Settings.editorFont()).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle("正文字体（编辑器标题与正文）")
            .setSingleChoiceItems(options, cur) { dlg, which ->
                Settings.setEditorFont(values[which])
                updateFontLabel()
                dlg.dismiss()
                Toast.makeText(this, "已切换：" + options[which], Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun updateFontLabel() {
        findViewById<TextView>(R.id.btnFont).text = "正文字体 · " + Fonts.label(Settings.editorFont())
    }

    private fun backupDialog() {
        AlertDialog.Builder(this)
            .setTitle("备份与恢复")
            .setItems(arrayOf("导出全部（zip 存到「下载」）", "导入备份（选择一个 zip）", "查看运行日志")) { _, which ->
                if (which == 0) {
                    Toast.makeText(this, "正在打包…", Toast.LENGTH_SHORT).show()
                    Thread {
                        try {
                            val where = Backup.exportAll(this)
                            runOnUiThread { Toast.makeText(this, "已导出：" + where, Toast.LENGTH_LONG).show() }
                        } catch (t: Throwable) {
                            runOnUiThread { Toast.makeText(this, "导出失败：" + t.message, Toast.LENGTH_LONG).show() }
                        }
                    }.start()
                } else if (which == 2) {
                    startActivity(Intent(this, LogActivity::class.java))
                } else {
                    pickZip.launch("*/*")
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun openLab() {
        startActivity(Intent(this, ExperimentActivity::class.java))
    }

    private fun askNewFolder() {
        var mode = 0 // 0 = 新建文件夹；1 = 新建笔记
        val input = EditText(this).apply {
            isSingleLine = true
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.ink))
            setHintTextColor(ContextCompat.getColor(this@MainActivity, R.color.sub))
        }
        val wrap = LinearLayout(this)
        wrap.setPadding(dp(20f), dp(10f), dp(20f), 0)
        wrap.addView(
            input,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )

        // 标题行：标题 + 很精致的小灰三角（点击可切换：文件夹 / 笔记）
        val titleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleTv = TextView(this).apply {
            textSize = 18f
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.ink))
            setTypeface(android.graphics.Typeface.create("serif", android.graphics.Typeface.BOLD))
        }
        val caret = android.widget.ImageView(this).apply {
            setImageResource(R.drawable.ic_caret_down)
            setPadding(dp(5f), dp(6f), dp(5f), dp(6f))
        }
        titleRow.addView(titleTv)
        val clp = LinearLayout.LayoutParams(dp(20f), dp(20f))
        clp.marginStart = dp(3f)
        clp.topMargin = dp(3f)
        titleRow.addView(caret, clp)

        fun applyMode() {
            if (mode == 0) {
                titleTv.text = "新建文件夹"
                input.hint = "文件夹名（最多 16 个字）"
                input.filters = arrayOf<android.text.InputFilter>(android.text.InputFilter.LengthFilter(16))
            } else {
                titleTv.text = "新建笔记"
                input.hint = "笔记标题（可留空）"
                input.filters = arrayOf<android.text.InputFilter>(android.text.InputFilter.LengthFilter(40))
            }
        }
        applyMode()

        val dlg = AlertDialog.Builder(this)
            .setCustomTitle(titleRow)
            .setView(wrap)
            .setPositiveButton("创建", null)
            .setNegativeButton("取消", null)
            .create()
        dlg.show()

        val showMenu = {
            val pm = androidx.appcompat.widget.PopupMenu(this, titleRow)
            pm.menu.add(0, 1, 0, "新建文件夹")
            pm.menu.add(0, 2, 1, "新建笔记")
            pm.setOnMenuItemClickListener { item ->
                mode = if (item.itemId == 2) 1 else 0
                applyMode()
                true
            }
            pm.show()
        }
        caret.setOnClickListener { showMenu() }
        titleRow.setOnClickListener { showMenu() }

        dlg.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener {
            if (mode == 0) {
                if (Repo.addFolder(input.text.toString(), curPage)) {
                    dlg.dismiss()
                    fillRows()
                } else {
                    Toast.makeText(this, "名字不行（空 / 重复 / 超过 16 字）", Toast.LENGTH_SHORT).show()
                }
            } else {
                val folder = Repo.folders().firstOrNull()?.name ?: "剧情"
                val box = findViewById<FrameLayout>(R.id.rowsBox)
                val x = if (box.width > 0) box.width * 0.22f else dp(40f).toFloat()
                val y = if (box.height > 0) box.height * 0.30f else dp(60f).toFloat()
                val id = Repo.createHomeNote(folder, input.text.toString().trim(), x, y, curPage)
                dlg.dismiss()
                fillRows()
                startActivity(Intent(this, EditActivity::class.java).putExtra("id", id))
            }
        }
    }

    private fun confirmDeleteFolder(name: String) {
        val n = Repo.inFolder(name).size
        val msg = if (n > 0) "其中的 " + n + " 条笔记会移入回收站。" else "这个文件夹是空的。"
        AlertDialog.Builder(this)
            .setTitle("删除文件夹「" + name + "」？")
            .setMessage(msg)
            .setPositiveButton("删除") { _, _ ->
                Repo.deleteFolder(name)
                Toast.makeText(this, "已删除「" + name + "」", Toast.LENGTH_SHORT).show()
                fillRows()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun applyLook() {
        Settings.applyLook(
            this, "page",
            findViewById<ImageView>(R.id.bgImage),
            findViewById<View>(R.id.bgBase),
            findViewById<View>(R.id.bgScrim)
        )
        val w = Settings.wall("page")
        val deco = w == "none" || w == "0"
        findViewById<View>(R.id.markView).visibility = if (deco) View.VISIBLE else View.GONE
        findViewById<View>(R.id.hairLine).visibility = if (deco) View.VISIBLE else View.GONE
    }

    private fun toggleLook() {
        val p = findViewById<LinearLayout>(R.id.lookPanel)
        val show = p.visibility != View.VISIBLE
        p.visibility = if (show) View.VISIBLE else View.GONE
        findViewById<View>(R.id.bottomBar).visibility = if (show) View.GONE else View.VISIBLE
    }

    private fun startCropFor(uri: Uri) {
        try {
            val src = File(cacheDir, "crop_src_page.jpg")
            contentResolver.openInputStream(uri)?.use { input ->
                src.outputStream().use { out -> input.copyTo(out) }
            }
            cropResult.launch(
                Intent(this, CropActivity::class.java)
                    .putExtra("src", src.absolutePath)
                    .putExtra("target", "page")
            )
        } catch (e: Exception) {
            Toast.makeText(this, "图片读取失败", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showCrashDialog(trace: String) {
        val tv = TextView(this).apply {
            text = trace
            textSize = 10f
            typeface = android.graphics.Typeface.MONOSPACE
            setTextIsSelectable(true)
            setPadding(dp(16f), dp(12f), dp(16f), dp(12f))
        }
        val sv = android.widget.ScrollView(this)
        sv.addView(tv)
        AlertDialog.Builder(this)
            .setTitle("上次崩溃日志（请截图发我）")
            .setView(sv)
            .setPositiveButton("复制") { _, _ ->
                val cm = getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                cm.setPrimaryClip(android.content.ClipData.newPlainText("crash", trace))
                Toast.makeText(this, "已复制，粘贴发我即可", Toast.LENGTH_SHORT).show()
            }
            .setNeutralButton("看全部日志") { _, _ ->
                startActivity(Intent(this, LogActivity::class.java))
            }
            .setNegativeButton("清除") { _, _ ->
                getSharedPreferences("crash", MODE_PRIVATE).edit().remove("last").apply()
            }
            .setCancelable(false)
            .show()
    }
}

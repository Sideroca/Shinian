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
    private var animIndex = 0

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

    // ===== 拖拽排序状态（全程不改视图树：只做位移 + 幽灵层）=====
    private val blockViews = LinkedHashMap<String, View>()
    private val snap = HashMap<String, FloatArray>()
    private var dragGhost: View? = null
    private var dragOriginal: View? = null
    private var dragFolder: FolderEntity? = null
    private var dragOrder: List<FolderEntity> = emptyList()
    private var targetIndex = -1
    private val hostLoc = IntArray(2)
    private var grabDX = 0f
    private var grabDY = 0f
    private var ghostW = 0

    // ===== 画布（缩放/拖动）=====
    private var canvasScale = 1f
    private var canvasTx = 0f
    private var canvasTy = 0f
    private lateinit var scaleDetector: android.view.ScaleGestureDetector

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Settings.init(this)
        Repo.init(this)
        setContentView(R.layout.activity_main)

        lookBar = LookBar(
            this,
            { Settings.wall("page") },
            { Settings.setWall("page", it) },
            "page",
            { Settings.customFile(this, "page") },
            { applyLook(); updateBlockAlpha() },
            { pickWall.launch("image/*") },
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

        val box = findViewById<LinearLayout>(R.id.rowsBox)
        val lpBox = box.layoutParams as LinearLayout.LayoutParams
        lpBox.topMargin = (resources.displayMetrics.heightPixels * 0.16f).toInt() + dp(28f)
        box.layoutParams = lpBox

        // 画布：恢复上次的缩放/位移
        val cp = getSharedPreferences("canvas", MODE_PRIVATE)
        canvasScale = cp.getFloat("s", 1f)
        canvasTx = cp.getFloat("x", 0f)
        canvasTy = cp.getFloat("y", 0f)

        // 双指缩放（以手指焦点为中心，0.5x ~ 4x）
        scaleDetector = android.view.ScaleGestureDetector(this, object : android.view.ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(d: android.view.ScaleGestureDetector): Boolean {
                val old = canvasScale
                val ns = (old * d.scaleFactor).coerceIn(0.5f, 4f)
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
        val box = findViewById<LinearLayout>(R.id.rowsBox)
        box.pivotX = 0f
        box.pivotY = 0f
        box.scaleX = canvasScale
        box.scaleY = canvasScale
        box.translationX = canvasTx
        box.translationY = canvasTy
    }

    // ===== 文件夹网格（宽度自适应，每行最多 4 个）=====
    private fun fillRows() {
        renderFolders(Repo.folders())
    }

    private fun renderFolders(list: List<FolderEntity>, placeholderAt: Int = -1, phWidth: Int = 0) {
        val counts = HashMap<String, Int>()
        Repo.counts().forEach { counts[it.folder] = it.cnt }
        val total = counts.values.sum()
        findViewById<TextView>(R.id.tvInfo).text =
            "v" + BuildConfig.VERSION_NAME + " · 共 " + total + " 条 · 本机存储"

        val box = findViewById<LinearLayout>(R.id.rowsBox)
        box.removeAllViews()
        blockViews.clear()
        animIndex = 0

        val avail = resources.displayMetrics.widthPixels - dp(24f)
        var row: LinearLayout? = null
        var inRow = 0
        var rowUse = 0f

        fun startRow() {
            val r = LinearLayout(this)
            r.orientation = LinearLayout.HORIZONTAL
            r.gravity = Gravity.CENTER
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            lp.topMargin = if (box.childCount == 0) 0 else dp(12f)
            r.layoutParams = lp
            box.addView(r)
            row = r
            inRow = 0
            rowUse = 0f
        }

        fun place(v: View, w: Int) {
            val lp = LinearLayout.LayoutParams(w, dp(46f))
            lp.marginStart = dp(4.5f)
            lp.marginEnd = dp(4.5f)
            v.layoutParams = lp
            row?.addView(v)
            inRow++
            rowUse += w + dp(9f)
        }

        fun phantom(): View {
            val ph = View(this)
            ph.background = ContextCompat.getDrawable(this, R.drawable.bg_block)
            ph.alpha = 0.22f
            return ph
        }

        for ((i, f) in list.withIndex()) {
            val w = blockWidth(f.name)
            if (row == null || inRow >= 4 || rowUse + w + dp(9f) > avail) {
                startRow()
            }
            if (i == placeholderAt) {
                place(phantom(), phWidth.coerceAtLeast(dp(56f)))
            }
            val b = makeFolderBlock(f.name, counts[f.name] ?: 0)
            blockViews[f.name] = b
            attachBlockTouch(b, f)
            place(b, w)
        }
        if (placeholderAt == list.size) {
            if (row == null || inRow >= 4 || rowUse + phWidth + dp(9f) > avail) {
                startRow()
            }
            place(phantom(), phWidth.coerceAtLeast(dp(56f)))
        }

        if (firstRows) {
            val fab = findViewById<TextView>(R.id.fabAdd)
            fab.alpha = 0f
            fab.scaleX = 0.9f
            fab.scaleY = 0.9f
            fab.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(280)
                .setStartDelay((animIndex * 46 + 120).toLong())
                .setInterpolator(android.view.animation.DecelerateInterpolator())
                .start()
            firstRows = false
        }
    }

    private fun updateBlockAlpha() {
        val a = (Settings.cardOpacity("page") * 255 / 100).coerceIn(26, 255)
        for (v in blockViews.values) v.background?.alpha = a
    }

    private fun blockWidth(name: String): Int {
        val tp = android.graphics.Paint()
        tp.typeface = android.graphics.Typeface.create("serif", android.graphics.Typeface.NORMAL)
        tp.textSize = 15f * resources.displayMetrics.scaledDensity
        val w = tp.measureText(name) + dp(48f)
        return w.toInt().coerceIn(dp(64f), dp(132f))
    }

    private fun makeFolderBlock(name: String, count: Int): LinearLayout {
        val block = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_block)
            setPadding(dp(12f), 0, dp(12f), 0)
            isClickable = true
            isFocusable = true
        }
        val nameView = TextView(this).apply {
            text = name
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.ink))
            textSize = 15f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setTypeface(android.graphics.Typeface.create("serif", android.graphics.Typeface.NORMAL))
        }
        val countView = TextView(this).apply {
            text = String.format("%02d", count)
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.sub))
            textSize = 10.5f
            letterSpacing = 0.1f
        }
        block.addView(nameView, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        block.addView(countView)
        block.setOnClickListener {
            startActivity(Intent(this, FolderActivity::class.java).putExtra("name", name))
        }
        block.background?.let {
            it.mutate()
            it.alpha = (Settings.cardOpacity("page") * 255 / 100).coerceIn(26, 255)
        }
        block.translationZ = dp(1f).toFloat()
        if (firstRows) {
            block.alpha = 0f
            block.translationY = dp(14f).toFloat()
            block.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(280)
                .setStartDelay((animIndex * 46).toLong())
                .setInterpolator(android.view.animation.DecelerateInterpolator())
                .start()
        }
        animIndex++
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
            }
            false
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
        val loc = IntArray(2)
        view.getLocationOnScreen(loc)
        grabDX = rawX - loc[0]
        grabDY = rawY - loc[1]
        ghostW = view.width
        dragOriginal = view
        dragFolder = folder
        dragOrder = Repo.folders()
        targetIndex = -1

        snap.clear()
        for ((nm, v) in blockViews) {
            if (nm == folder.name) continue
            if (v.width == 0) continue
            v.getLocationOnScreen(loc)
            snap[nm] = floatArrayOf(
                loc[0].toFloat(), loc[1].toFloat(),
                loc[0] + v.width / 2f, loc[1] + v.height / 2f
            )
        }

        val ghost = buildGhost(folder.name, Repo.inFolder(folder.name).size)
        val lp = FrameLayout.LayoutParams(view.width, view.height)
        host.addView(ghost, lp)
        ghost.x = (loc2(view, hostLoc, 0)).toFloat()
        ghost.y = (loc2(view, hostLoc, 1)).toFloat()
        ghost.scaleX = 1.06f
        ghost.scaleY = 1.06f
        ghost.translationZ = dp(12f).toFloat()
        dragGhost = ghost

        view.visibility = View.INVISIBLE
        findViewById<TextView>(R.id.trashChip).visibility = View.VISIBLE
        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)

        updateDragTarget(rawX, rawY, true)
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
        updateDragTarget(rawX, rawY, false)
    }

    private fun updateDragTarget(rawX: Float, rawY: Float, force: Boolean) {
        val folder = dragFolder ?: return
        val others = dragOrder.filter { it.name != folder.name }
        var bestI = -1
        var bestD = Float.MAX_VALUE
        var bestCx = 0f
        var bestCy = 0f
        for (i in others.indices) {
            val sp = snap[others[i].name] ?: continue
            val dx = rawX - sp[2]
            val dy = rawY - sp[3]
            val dist = dx * dx + dy * dy
            if (dist < bestD) {
                bestD = dist
                bestI = i
                bestCx = sp[2]
                bestCy = sp[3]
            }
        }
        val target: Int
        if (bestI == -1) {
            target = others.size
        } else {
            val before = if (abs(rawY - bestCy) < dp(26f)) rawX < bestCx else rawY < bestCy
            target = if (before) bestI else bestI + 1
        }
        if (force || target != targetIndex) {
            targetIndex = target
            applyArrangement(others, target)
        }
    }

    /** 按"插入空位后"的最终排布算出每个文件夹的目标位置，用平移让位（零视图树手术） */
    private fun applyArrangement(others: List<FolderEntity>, target: Int) {
        val box = findViewById<LinearLayout>(R.id.rowsBox)
        val boxLoc = IntArray(2)
        box.getLocationOnScreen(boxLoc)
        val screenW = resources.displayMetrics.widthPixels
        val avail = screenW - dp(24f)

        val list = ArrayList<Pair<String, Int>>()
        for ((i, f) in others.withIndex()) {
            if (i == target) list.add("__gap__" to ghostW)
            list.add(f.name to blockWidth(f.name))
        }
        if (target == others.size) list.add("__gap__" to ghostW)

        val targets = HashMap<String, FloatArray>()
        var rowIndex = 0
        var inRow = 0
        var rowUse = 0f
        var rowItems = ArrayList<Pair<String, Int>>()
        fun flushRow() {
            var total = 0
            for (it in rowItems) total += it.second
            total += dp(9f) * rowItems.size
            var x = (screenW - total) / 2f + dp(4.5f)
            val y = boxLoc[1].toFloat() + rowIndex * (dp(46f) + dp(12f))
            for ((nm, w) in rowItems) {
                if (nm != "__gap__") targets[nm] = floatArrayOf(x, y)
                x += (w + dp(9f)).toFloat()
            }
            rowItems = ArrayList()
        }
        for ((nm, w) in list) {
            if (inRow >= 4 || rowUse + w + dp(9f) > avail) {
                flushRow()
                rowIndex++
                inRow = 0
                rowUse = 0f
            }
            rowItems.add(nm to w)
            inRow++
            rowUse += w + dp(9f)
        }
        flushRow()

        for ((nm, v) in blockViews) {
            val sp = snap[nm] ?: continue
            val tt = targets[nm] ?: continue
            val dx = tt[0] - sp[0]
            val dy = tt[1] - sp[1]
            v.animate().translationX(dx).translationY(dy).setDuration(110).start()
        }
    }

    private fun endDrag(rawX: Float, rawY: Float, cancel: Boolean) {
        val folder = dragFolder
        var droppedOnTrash = false
        val chip = findViewById<TextView>(R.id.trashChip)
        if (!cancel && chip.visibility == View.VISIBLE) {
            val loc = IntArray(2)
            chip.getLocationOnScreen(loc)
            if (rawX >= loc[0] && rawX <= loc[0] + chip.width &&
                rawY >= loc[1] && rawY <= loc[1] + chip.height
            ) {
                droppedOnTrash = true
            }
        }
        dragGhost?.let {
            try {
                (it.parent as? ViewGroup)?.removeView(it)
            } catch (t: Throwable) {
            }
        }
        dragGhost = null
        chip.visibility = View.GONE

        if (cancel) {
            dragOriginal?.visibility = View.VISIBLE
            for ((nm, v) in blockViews) {
                if (nm == folder?.name) continue
                v.animate().translationX(0f).translationY(0f).setDuration(120).start()
            }
            dragOriginal = null
            dragFolder = null
            targetIndex = -1
            return
        }

        if (!droppedOnTrash && folder != null) {
            val others = dragOrder.filter { it.name != folder.name }.toMutableList()
            val at = targetIndex.coerceIn(0, others.size)
            others.add(at, folder)
            Repo.reorderFolders(others.map { it.name })
        }
        val deleteName = if (droppedOnTrash) folder?.name else null
        dragOriginal = null
        dragFolder = null
        targetIndex = -1
        fillRows()
        if (deleteName != null) confirmDeleteFolder(deleteName)
    }

    // ===== 其它 =====
    private fun openLab() {
        startActivity(Intent(this, ExperimentActivity::class.java))
    }

    private fun askNewFolder() {
        val input = EditText(this).apply {
            hint = "文件夹名（最多 6 个字）"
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
            .setTitle("新建文件夹")
            .setView(wrap)
            .setPositiveButton("创建") { _, _ ->
                if (Repo.addFolder(input.text.toString())) {
                    fillRows()
                } else {
                    Toast.makeText(this, "名字不行（空 / 重复 / 超过 6 字）", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun confirmDeleteFolder(name: String) {
        val n = Repo.inFolder(name).size
        val msg = if (n > 0) "其中的 " + n + " 条笔记会一起删除。" else "这个文件夹是空的。"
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
        findViewById<View>(R.id.fabAdd).visibility = if (show) View.GONE else View.VISIBLE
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
            .setNegativeButton("清除") { _, _ ->
                getSharedPreferences("crash", MODE_PRIVATE).edit().remove("last").apply()
            }
            .setCancelable(false)
            .show()
    }
}

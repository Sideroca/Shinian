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

    // ===== 拖拽排序状态 =====
    private val blockViews = LinkedHashMap<String, View>()
    private var dragBlock: View? = null
    private var dragFolder: FolderEntity? = null
    private var dragOrder: List<FolderEntity> = emptyList()
    private var targetIndex = -1
    private var trashView: TextView? = null
    private val hostLoc = IntArray(2)
    private var grabDX = 0f
    private var grabDY = 0f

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
            { applyLook() },
            { pickWall.launch("image/*") }
        )
        lookBar.attach(findViewById(R.id.lookInner))
        findViewById<TextView>(R.id.btnAppear).setOnClickListener { toggleLook() }
        Touch.press(findViewById(R.id.btnAppear), 0.95f)
        findViewById<TextView>(R.id.lookClose).setOnClickListener { toggleLook() }
        val fab = findViewById<TextView>(R.id.fabAdd)
        fab.setOnClickListener { askNewFolder() }
        Touch.press(fab, 0.92f)

        val box = findViewById<LinearLayout>(R.id.rowsBox)
        val lpBox = box.layoutParams as LinearLayout.LayoutParams
        lpBox.topMargin = (resources.displayMetrics.heightPixels * 0.16f).toInt() + dp(28f)
        box.layoutParams = lpBox

        applyLook()
        fillRows()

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
        if (dragBlock != null) endDrag(0f, 0f, true)
        super.onPause()
    }

    // ===== 文件夹网格（宽度自适应，最多每行 4 个）=====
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

    // ===== 拖拽交互 =====
    private fun attachBlockTouch(block: View, folder: FolderEntity) {
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        var downX = 0f
        var downY = 0f
        var lastX = 0f
        var lastY = 0f
        val startDrag = Runnable {
            if (dragBlock == null) {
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
                    if (dragBlock === v) {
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
                    if (dragBlock === v) {
                        endDrag(e.rawX, e.rawY, false)
                        true
                    } else {
                        v.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
                        false
                    }
                }
                MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(startDrag)
                    if (dragBlock === v) {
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

    private fun beginDrag(view: View, folder: FolderEntity, rawX: Float, rawY: Float) {
        val host = findViewById<ViewGroup>(android.R.id.content) ?: return
        host.getLocationOnScreen(hostLoc)
        val loc = IntArray(2)
        view.getLocationOnScreen(loc)
        grabDX = rawX - loc[0]
        grabDY = rawY - loc[1]
        dragBlock = view
        dragFolder = folder
        dragOrder = Repo.folders()
        (view.parent as? ViewGroup)?.removeView(view)
        val lp = FrameLayout.LayoutParams(view.width, view.height)
        host.addView(view, lp)
        view.x = (loc[0] - hostLoc[0]).toFloat()
        view.y = (loc[1] - hostLoc[1]).toFloat()
        view.animate().scaleX(1.06f).scaleY(1.06f).setDuration(140).start()
        view.translationZ = dp(12f).toFloat()
        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)

        val t = TextView(this).apply {
            text = "拖到这里删除"
            textSize = 12f
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.ink))
            background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_btn_line)
            setPadding(dp(14f), dp(8f), dp(14f), dp(8f))
        }
        val tlp = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.CENTER_HORIZONTAL
        )
        tlp.topMargin = dp(16f)
        host.addView(t, tlp)
        trashView = t

        updateDragTarget(rawX, rawY, true)
    }

    private fun moveDrag(rawX: Float, rawY: Float) {
        val b = dragBlock ?: return
        b.x = rawX - hostLoc[0] - grabDX
        b.y = rawY - hostLoc[1] - grabDY
        updateDragTarget(rawX, rawY, false)
    }

    private fun updateDragTarget(rawX: Float, rawY: Float, force: Boolean) {
        val folder = dragFolder ?: return
        val b = dragBlock ?: return
        val others = dragOrder.filter { it.name != folder.name }
        val fx = rawX - hostLoc[0]
        val fy = rawY - hostLoc[1]
        var bestI = -1
        var bestD = Float.MAX_VALUE
        var bestCx = 0f
        var bestCy = 0f
        val loc = IntArray(2)
        for (i in others.indices) {
            val v = blockViews[others[i].name] ?: continue
            if (v.width == 0) continue
            v.getLocationOnScreen(loc)
            val cx = loc[0] - hostLoc[0] + v.width / 2f
            val cy = loc[1] - hostLoc[1] + v.height / 2f
            val dx = fx - cx
            val dy = fy - cy
            val dist = dx * dx + dy * dy
            if (dist < bestD) {
                bestD = dist
                bestI = i
                bestCx = cx
                bestCy = cy
            }
        }
        val target: Int
        if (bestI == -1) {
            target = others.size
        } else {
            val before = if (abs(fy - bestCy) < dp(26f)) fx < bestCx else fy < bestCy
            target = if (before) bestI else bestI + 1
        }
        if (force || target != targetIndex) {
            targetIndex = target
            renderFolders(others, target, b.width.coerceAtLeast(dp(56f)))
        }
    }

    private fun endDrag(rawX: Float, rawY: Float, cancel: Boolean) {
        val b = dragBlock ?: return
        val folder = dragFolder
        val trash = trashView
        var droppedOnTrash = false
        if (!cancel && trash != null) {
            val loc = IntArray(2)
            trash.getLocationOnScreen(loc)
            if (rawX >= loc[0] && rawX <= loc[0] + trash.width &&
                rawY >= loc[1] && rawY <= loc[1] + trash.height
            ) {
                droppedOnTrash = true
            }
        }
        (b.parent as? ViewGroup)?.removeView(b)
        trash?.let { (it.parent as? ViewGroup)?.removeView(it) }
        dragBlock = null
        dragFolder = null
        trashView = null
        if (!cancel && !droppedOnTrash && folder != null) {
            val others = dragOrder.filter { it.name != folder.name }.toMutableList()
            val at = targetIndex.coerceIn(0, others.size)
            others.add(at, folder)
            Repo.reorderFolders(others.map { it.name })
        }
        val deleteName = if (droppedOnTrash) folder?.name else null
        targetIndex = -1
        fillRows()
        if (deleteName != null) confirmDeleteFolder(deleteName)
    }

    // ===== 其它 =====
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

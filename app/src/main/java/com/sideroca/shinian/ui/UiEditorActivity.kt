package com.sideroca.shinian.ui

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.sideroca.shinian.R
import com.sideroca.shinian.Settings
import com.sideroca.shinian.Themes
import com.sideroca.shinian.core.ui.UiControlOverride
import com.sideroca.shinian.core.ui.UiHitKind
import com.sideroca.shinian.core.ui.UiHitRegion
import com.sideroca.shinian.core.ui.UiPack
import com.sideroca.shinian.core.ui.UiVisualSpec
import java.io.File

/**
 * 第一阶段首页试点用的最小自由 UI 编辑器：
 * 能对首页已登记的控件选任意图片（不裁剪）、改外观变换、改独立命中区、拆掉/恢复、重置，
 * 并能导出/导入模板图（A）与 pack ZIP（B）。后续所有页面复用同一套运行时。
 */
class UiEditorActivity : AppCompatActivity() {

    private var pack: UiPack = UiPack()
    private var body: LinearLayout? = null
    private var pendingControlId: String? = null
    private var pendingExportFile: File? = null
    private var currentPage: String = UiControlRuntime.HOME_PAGE
    private var fixedChildCount = 0

    private val createDocument = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val f = pendingExportFile
        pendingExportFile = null
        val uri = res.data?.data
        if (res.resultCode == RESULT_OK && f != null && uri != null && f.exists()) {
            try {
                contentResolver.openOutputStream(uri)?.use { out -> f.inputStream().use { it.copyTo(out) } }
                toast("已导出到所选位置")
            } catch (t: Throwable) {
                toast("保存失败：${t.message}")
            }
        }
    }

    private val imagePicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val id = pendingControlId
        pendingControlId = null
        if (uri != null && id != null) applyImage(id, uri)
    }

    private val templatePicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@registerForActivityResult
        val sheet = UiTemplateImage.loadSheet(this, currentPage)
        if (sheet == null) {
            toast("请先导出一次模板图")
            return@registerForActivityResult
        }
        val p = UiTemplateImage.importUri(this, uri, sheet)
        if (p == null) {
            toast("模板图片读取失败")
            return@registerForActivityResult
        }
        UiControlRuntime.backupPack(this)
        pack = p
        UiControlRuntime.savePack(this, pack)
        rebuild()
        toast("已导入模板：${p.overrides.size} 个控件")
    }

    private val zipPicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@registerForActivityResult
        UiControlRuntime.backupPack(this)
        val ok = UiPackZip.importUri(this, uri)
        if (ok) {
            pack = UiControlRuntime.loadPack(this)
            rebuild()
            toast("已导入 UiPack ZIP")
        } else toast("ZIP 包读取失败（需要 manifest.json + images/）")
    }

    private val jsonPicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@registerForActivityResult
        try {
            val raw = contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: return@registerForActivityResult
            UiControlRuntime.backupPack(this)
            if (UiControlRuntime.importPackJson(this, raw)) {
                pack = UiControlRuntime.loadPack(this)
                rebuild()
                toast("已导入 pack.json")
            } else toast("JSON 格式不对")
        } catch (t: Throwable) {
            toast("JSON 读取失败：${t.message}")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        Themes.applyTheme(this)
        super.onCreate(savedInstanceState)
        Settings.init(this)
        pack = UiControlRuntime.loadPack(this)

        val scroll = ScrollView(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16f), dp(18f), dp(16f), dp(40f))
            setBackgroundColor(Settings.paperColor("note"))
        }
        scroll.addView(root)
        body = root

        root.addView(TextView(this).apply {
            text = "UI 自由化 · 首页试点"
            textSize = 20f
            setTextColor(Themes.color(this@UiEditorActivity, R.attr.cInk))
        })
        root.addView(TextView(this).apply {
            text = "换图不裁剪；外观与判定区可以各调各的；拆掉后原动作仍在，可重置恢复。"
            textSize = 12.5f
            setTextColor(Themes.color(this@UiEditorActivity, R.attr.cSub))
            setPadding(0, dp(6f), 0, dp(12f))
        })

        val pageRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        pageRow.addView(action("首页控件") { currentPage = UiControlRuntime.HOME_PAGE; rebuild() }, weight())
        pageRow.addView(action("笔记控件") { currentPage = UiControlRuntime.NOTE_PAGE; rebuild() }, weight())
        pageRow.addView(action("外观页控件") { currentPage = UiControlRuntime.LOOK_PAGE; rebuild() }, weight())
        root.addView(pageRow)

        val tools = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        tools.addView(action("导出模板图") {
            val r = UiTemplateImage.export(this, currentPage)
            if (r != null) saveViaPicker(r.png, "image/png", "${currentPage}_template.png") else toast("导出失败")
        }, weight())
        tools.addView(action("导入模板图") { templatePicker.launch("image/*") }, weight())
        root.addView(tools)
        val tools2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        tools2.addView(action("导出 pack.zip") {
            val f = UiPackZip.export(this)
            if (f != null) saveViaPicker(f, "application/zip", "ui_pack.zip") else toast("导出失败")
        }, weight())
        tools2.addView(action("导入 pack.zip") { zipPicker.launch("*/*") }, weight())
        root.addView(tools2)
        val tools3 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        tools3.addView(action("重置全部 UI 覆盖") {
            UiControlRuntime.backupPack(this)
            pack = UiPack()
            UiControlRuntime.savePack(this, pack)
            rebuild()
            toast("已恢复默认")
        }, weight())
        tools3.addView(action("导出 AI 控件目录") {
            try {
                val dir = File(filesDir, "ui_packs").apply { mkdirs() }
                val f = File(dir, "catalog_${currentPage}.json")
                f.writeText(UiControlRuntime.catalogJson(this, currentPage))
                saveViaPicker(f, "application/json", "catalog_${currentPage}.json")
            } catch (t: Throwable) {
                toast("目录导出失败：${t.message}")
            }
        }, weight())
        root.addView(tools3)
        val tools4 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        tools4.addView(action("导入 pack.json") { jsonPicker.launch("*/*") }, weight())
        tools4.addView(action("导出 pack.json") {
            try {
                val dir = File(filesDir, "ui_packs").apply { mkdirs() }
                val f = File(dir, "pack.json")
                f.writeText(UiControlRuntime.exportPackJson(this))
                saveViaPicker(f, "application/json", "pack.json")
            } catch (t: Throwable) {
                toast("导出失败：${t.message}")
            }
        }, weight())
        tools4.addView(action("撤销上一步") {
            if (UiControlRuntime.restoreBackup(this)) {
                pack = UiControlRuntime.loadPack(this)
                rebuild()
                toast("已撤销上一步 UI 修改")
            } else toast("没有可撤销的修改")
        }, weight())
        root.addView(tools4)
        fixedChildCount = root.childCount

        rebuild()
        setContentView(scroll)
    }

    private fun rebuild() {
        val root = body ?: return
        while (root.childCount > fixedChildCount) root.removeViewAt(root.childCount - 1)
        for (d in UiControlRuntime.descriptors(this, currentPage)) {
            val ov = pack.overrides[d.controlId]
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
                setBackgroundColor(Color.argb(18, 0, 0, 0))
            }
            card.addView(TextView(this).apply {
                text = "${d.shortCode}  ${d.displayName}  ·  ${d.controlId}" +
                    if (d.kind == com.sideroca.shinian.core.ui.UiControlKind.SURFACE) "  [背景表面]" else ""
                textSize = 14.5f
                setTextColor(Themes.color(this@UiEditorActivity, R.attr.cInk))
            })
            val state = when {
                ov?.removed == true -> "已拆掉"
                ov?.hidden == true -> "已隐藏"
                ov?.visual?.normalImage?.isNotBlank() == true -> "已换图"
                ov?.visual?.fillColor != null -> "已改底色"
                else -> "默认"
            }
            card.addView(TextView(this).apply {
                text = state + " · 命中 " + (ov?.hit?.kind?.name ?: "默认") +
                    " (" + (ov?.hit?.width?.toInt() ?: 0) + "×" + (ov?.hit?.height?.toInt() ?: 0) + ")"
                textSize = 11.5f
                setTextColor(Themes.color(this@UiEditorActivity, R.attr.cSub))
            })
            val preview = UiControlPreviewView(this)
            preview.setData("${d.shortCode} ${d.displayName}", ov?.visual, ov?.hit, ov?.removed == true)
            preview.onHitMoved = { nx, ny ->
                val old = pack.overrides[d.controlId] ?: UiControlOverride(d.controlId)
                val h = old.hit
                val w = if (h.width > 0f) h.width else preview.width.toFloat().coerceAtLeast(1f)
                val hh = if (h.height > 0f) h.height else preview.height.toFloat().coerceAtLeast(1f)
                val next = h.copy(
                    kind = if (h.kind == UiHitKind.NONE) UiHitKind.RECT else h.kind,
                    x = nx, y = ny, width = w, height = hh, enabled = true
                )
                updateOverride(old.copy(removed = false, hidden = false, hit = next))
            }
            card.addView(preview, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(96f)
            ).apply { topMargin = dp(6f) })
            val row1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            row1.addView(action(if (ov?.removed == true) "恢复" else "拆掉") {
                val old = pack.overrides[d.controlId] ?: UiControlOverride(d.controlId)
                val next = old.copy(removed = old.removed != true)
                updateOverride(next)
            }, weight())
            row1.addView(action("选图片") {
                pendingControlId = d.controlId
                imagePicker.launch("image/*")
            }, weight())
            row1.addView(action("重置") {
                UiControlRuntime.backupPack(this)
                pack = pack.copy(overrides = pack.overrides - d.controlId)
                UiControlRuntime.savePack(this, pack)
                rebuild()
            }, weight())
            card.addView(row1)
            val row2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            row2.addView(action("位置/缩放/颜色") { editVisual(d) }, weight())
            row2.addView(action("命中区") { editHit(d) }, weight())
            card.addView(row2)
            root.addView(card, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10f) })
        }
    }

    private fun action(label: String, onClick: () -> Unit): TextView = TextView(this).apply {
        text = label
        gravity = Gravity.CENTER
        textSize = 13f
        setTextColor(Themes.color(this@UiEditorActivity, R.attr.cInk))
        setPadding(dp(8f), dp(10f), dp(8f), dp(10f))
        setBackgroundColor(Color.argb(26, 0, 0, 0))
        isClickable = true
        setOnClickListener { onClick() }
    }

    private fun weight() = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
        marginEnd = dp(6f)
    }

    private fun applyImage(id: String, uri: Uri) {
        try {
            val dir = File(filesDir, "ui_assets").apply { mkdirs() }
            val safe = id.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val out = File(dir, "${safe}.img")
            contentResolver.openInputStream(uri)?.use { ins -> out.outputStream().use { ins.copyTo(it) } }
                ?: return
            val old = pack.overrides[id] ?: UiControlOverride(id)
            updateOverride(old.copy(removed = false, visual = old.visual.copy(normalImage = out.absolutePath)))
        } catch (t: Throwable) {
            toast("图片读取失败：${t.message}")
        }
    }

    private fun editVisual(d: com.sideroca.shinian.core.ui.UiControlDescriptor) {
        val old = pack.overrides[d.controlId] ?: UiControlOverride(d.controlId)
        val v = old.visual
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16f), dp(12f), dp(16f), dp(4f))
        }
        fun field(hint: String, value: String): EditText = EditText(this).apply {
            this.hint = hint
            setText(value)
            isSingleLine = true
        }
        val ox = field("横向偏移 px（0=默认）", v.offsetX.toString())
        val oy = field("纵向偏移 px", v.offsetY.toString())
        val sx = field("横向缩放（1=默认）", v.scaleX.toString())
        val sy = field("纵向缩放", v.scaleY.toString())
        val rot = field("旋转角度", v.rotationDeg.toString())
        val color = field("填充色 #AARRGGBB（背景表面用，留空不改）", v.fillColor?.let { String.format("#%08X", it) } ?: "")
        listOf(ox, oy, sx, sy, rot, color).forEach { box.addView(it) }
        AlertDialog.Builder(this)
            .setTitle("${d.shortCode} ${d.displayName} · 外观")
            .setView(box)
            .setPositiveButton("应用") { _, _ ->
                val next = v.copy(
                    offsetX = ox.text.toString().toFloatOrNull() ?: v.offsetX,
                    offsetY = oy.text.toString().toFloatOrNull() ?: v.offsetY,
                    scaleX = (sx.text.toString().toFloatOrNull() ?: v.scaleX).coerceAtLeast(0.05f),
                    scaleY = (sy.text.toString().toFloatOrNull() ?: v.scaleY).coerceAtLeast(0.05f),
                    rotationDeg = rot.text.toString().toFloatOrNull() ?: v.rotationDeg,
                    fillColor = parseColor(color.text.toString()) ?: v.fillColor
                )
                updateOverride(old.copy(removed = false, visual = next))
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun editHit(d: com.sideroca.shinian.core.ui.UiControlDescriptor) {
        val old = pack.overrides[d.controlId] ?: UiControlOverride(d.controlId)
        val h = old.hit
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16f), dp(12f), dp(16f), dp(4f))
        }
        fun field(hint: String, value: String): EditText = EditText(this).apply {
            this.hint = hint
            setText(value)
            isSingleLine = true
        }
        val kind = field("形状 RECT / OVAL / POLYGON / NONE", h.kind.name)
        val x = field("x（相对控件原左上的像素，可负数放大）", h.x.toString())
        val y = field("y", h.y.toString())
        val w = field("宽（0=沿用原控件大小）", h.width.toString())
        val hh = field("高（0=沿用原控件大小）", h.height.toString())
        val r = field("旋转角度", h.rotationDeg.toString())
        listOf(kind, x, y, w, hh, r).forEach { box.addView(it) }
        AlertDialog.Builder(this)
            .setTitle("${d.shortCode} ${d.displayName} · 真实判定区")
            .setView(box)
            .setPositiveButton("应用") { _, _ ->
                val k = runCatching { UiHitKind.valueOf(kind.text.toString().trim().uppercase()) }.getOrDefault(h.kind)
                val next = UiHitRegion(
                    kind = k,
                    x = x.text.toString().toFloatOrNull() ?: h.x,
                    y = y.text.toString().toFloatOrNull() ?: h.y,
                    width = w.text.toString().toFloatOrNull() ?: h.width,
                    height = hh.text.toString().toFloatOrNull() ?: h.height,
                    rotationDeg = r.text.toString().toFloatOrNull() ?: h.rotationDeg,
                    points = h.points,
                    enabled = k != UiHitKind.NONE
                )
                updateOverride(old.copy(removed = false, hidden = false, hit = next))
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun parseColor(raw: String): Int? {
        val t = raw.trim()
        if (t.isEmpty()) return null
        return try {
            if (t.startsWith("#")) {
                val h = t.substring(1)
                when (h.length) {
                    6 -> (0xFF000000L or h.toLong(16)).toInt()
                    8 -> h.toLong(16).toInt()
                    else -> null
                }
            } else t.toLong().toInt()
        } catch (_: Throwable) { null }
    }

    private fun updateOverride(ov: UiControlOverride) {
        UiControlRuntime.backupPack(this)
        pack = pack.copy(overrides = pack.overrides + (ov.controlId to ov))
        UiControlRuntime.savePack(this, pack)
        rebuild()
    }

    private fun saveViaPicker(file: File, mime: String, name: String) {
        try {
            pendingExportFile = file
            val i = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = mime
                putExtra(Intent.EXTRA_TITLE, name)
            }
            createDocument.launch(i)
        } catch (t: Throwable) {
            pendingExportFile = null
            toast("无法打开保存位置：${t.message}")
        }
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
    }

    private fun dp(v: Float): Int = (v * resources.displayMetrics.density).toInt()
}

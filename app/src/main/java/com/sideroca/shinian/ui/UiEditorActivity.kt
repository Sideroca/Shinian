package com.sideroca.shinian.ui

import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.sideroca.shinian.R
import com.sideroca.shinian.Settings
import com.sideroca.shinian.Themes
import com.sideroca.shinian.core.ui.UiControlDescriptor
import com.sideroca.shinian.core.ui.UiControlOverride
import com.sideroca.shinian.core.ui.UiHitKind
import com.sideroca.shinian.core.ui.UiHitRegion
import com.sideroca.shinian.core.ui.UiPack
import com.sideroca.shinian.ui.UiClickSound
import java.io.File

/**
 * 第一阶段 UI 自由化编辑器：
 * - 逐控件编辑（main/edit）：真实页面截图 + 热点框选控件 + 只显示当前选中控件，拒绝长瀑布流；
 * - A 模板图批量 / B 包（ZIP/JSON）批量 / C AI 控件目录，三种批量方式分别三个入口；
 * - 所有修改前备份，可“撤销上一步”；运行时改完不用重打包。
 */
class UiEditorActivity : AppCompatActivity() {

    private var pack: UiPack = UiPack()
    private var body: LinearLayout? = null
    private var root: LinearLayout? = null
    private var pendingControlId: String? = null
    private var pendingClickSoundControlId: String? = null
    private var pendingExportFile: File? = null
    private var currentPage: String = UiControlRuntime.HOME_PAGE
    private var selectedId: String? = null
    private var mode: String = "edit"
    private var spinnerBusy = false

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

    private val clickSoundPicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val id = pendingClickSoundControlId
        pendingClickSoundControlId = null
        if (uri == null || id == null) return@registerForActivityResult
        val safe = id.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val out = UiClickSound.importFile(this, "control_$safe", uri)
        if (out != null) {
            val old = pack.overrides[id] ?: UiControlOverride(id)
            updateOverride(old.copy(clickSound = out.absolutePath))
            toast("已设置该按钮的点击音效")
        } else {
            toast("音频读取失败（支持 mp3 / ogg / wav / m4a）")
        }
    }

    private val pagePackPicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@registerForActivityResult
        try {
            val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: return@registerForActivityResult
            val isZip = bytes.size >= 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte()
            val declaredPage: String
            val previewPack: com.sideroca.shinian.core.ui.UiPack?
            if (isZip) {
                val manifest = UiPackZip.readManifestObject(this, uri)
                declaredPage = manifest?.optString("page", "") ?: ""
                previewPack = manifest?.let { com.sideroca.shinian.core.ui.UiPack.fromJson(it) }
            } else {
                val raw = bytes.toString(Charsets.UTF_8)
                declaredPage = UiPagePack.declaredPageJson(raw)
                previewPack = UiPagePack.parseJson(raw)
            }
            if (previewPack == null) {
                toast("页面包读取失败（需要有效的 ZIP 或 JSON）")
                return@registerForActivityResult
            }
            if (declaredPage.isNotBlank() && declaredPage != currentPage) {
                toast("这是${UiPagePack.pageLabel(declaredPage)}（$declaredPage）的页面包，请先切到对应页面再导入")
                return@registerForActivityResult
            }
            val old = UiControlRuntime.loadPack(this)
            confirmPagePackImport(old, previewPack) {
                if (isZip) UiPackZip.importUriToPack(this, uri) else previewPack
            }
        } catch (t: Throwable) {
            toast("页面包读取失败：${t.message}")
        }
    }

    private val templatePicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@registerForActivityResult
        val sheet = UiTemplateImage.loadSheet(this, currentPage)
        if (sheet == null) {
            toast("请先在 A 模板入口导出一次模板图")
            return@registerForActivityResult
        }
        val p = UiTemplateImage.importUri(this, uri, sheet)
        if (p == null) {
            toast("模板图片读取失败")
            return@registerForActivityResult
        }
        // 模板 A 只更新被填的格子：与现有 UiPack 合并，不清空其它控件/页面/主题/壁纸/音频
        val old = UiControlRuntime.loadPack(this)
        val merged = old.copy(
            name = p.name.ifBlank { old.name },
            overrides = old.overrides + p.overrides
        )
        confirmPackImport("导入模板图（合并到当前 UiPack）", merged) { _, _, _ ->
            UiControlRuntime.backupPack(this)
            pack = merged
            UiControlRuntime.savePack(this, pack)
            rebuild()
            toast("已导入模板：${p.overrides.size} 个控件（合并）")
        }
    }

    private val zipPicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@registerForActivityResult
        val incoming = UiPackZip.readManifest(this, uri)
        if (incoming == null) {
            toast("ZIP 包读取失败（需要 manifest.json + images/）")
            return@registerForActivityResult
        }
        confirmPackImport("导入 UiPack ZIP", incoming) { applyWallpapers, applyTheme, applyAudio ->
            UiControlRuntime.backupPack(this)
            val ok = UiPackZip.importUri(this, uri)
            if (ok) {
                pack = UiControlRuntime.loadPack(this)
                rebuild()
                var msg = "已导入 UiPack ZIP"
                if (applyTheme && UiThemePackBridge.applyTheme(this, pack.theme)) msg += "，已应用主题配色"
                if (applyAudio) {
                    val applied = UiThemeAudio.apply(this, pack)
                    if (applied.isNotEmpty()) msg += "，音频：${applied.joinToString("/")}"
                }
                if (applyWallpapers) {
                    val applied = UiThemeWallpapers.apply(this, pack)
                    msg += if (applied.isEmpty()) "（壁纸未找到可应用文件）" else "，壁纸：${applied.joinToString("/")}"
                }
                toast(msg)
            } else toast("ZIP 包读取失败（需要 manifest.json + images/）")
        }
    }

    private val jsonPicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@registerForActivityResult
        try {
            val raw = contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
                ?: return@registerForActivityResult
            val incoming = try {
                UiPack.fromJson(org.json.JSONObject(raw))
            } catch (_: Throwable) { null }
            if (incoming == null) {
                toast("JSON 格式不对")
                return@registerForActivityResult
            }
            confirmPackImport("导入 pack.json", incoming) { applyWallpapers, applyTheme, applyAudio ->
                UiControlRuntime.backupPack(this)
                if (UiControlRuntime.importPackJson(this, raw)) {
                    pack = UiControlRuntime.loadPack(this)
                    rebuild()
                    var msg = "已导入 pack.json"
                    if (applyTheme && UiThemePackBridge.applyTheme(this, pack.theme)) msg += "，已应用主题配色"
                    if (applyAudio) {
                        val applied = UiThemeAudio.apply(this, pack)
                        if (applied.isNotEmpty()) msg += "，音频：${applied.joinToString("/")}"
                    }
                    if (applyWallpapers) {
                        val applied = UiThemeWallpapers.apply(this, pack)
                        msg += if (applied.isEmpty()) "（壁纸未找到可应用文件）" else "，壁纸：${applied.joinToString("/")}"
                    }
                    toast(msg)
                } else toast("JSON 格式不对")
            }
        } catch (t: Throwable) {
            toast("JSON 读取失败：${t.message}")
        }
    }

    private fun confirmPackImport(title: String, incoming: UiPack, onApply: (Boolean, Boolean, Boolean) -> Unit) {
        val old = UiControlRuntime.loadPack(this)
        val oldOv = old.overrides
        val newOv = incoming.overrides
        val added = newOv.keys.count { it !in oldOv }
        val removed = oldOv.keys.count { it !in newOv }
        val changed = newOv.keys.count { id ->
            id in oldOv && oldOv[id]?.toJson()?.toString() != newOv[id]?.toJson()?.toString()
        }
        val pagesChanged = (old.pages.keys + incoming.pages.keys).distinct().count { key ->
            old.pages[key]?.toJson()?.toString() != incoming.pages[key]?.toJson()?.toString()
        }
        val wallpaperCount = incoming.wallpapers.size
        val audioCount = incoming.audio.size
        val theme = incoming.theme
        val summary = buildString {
            append("控件覆盖：新增 $added / 改动 $changed / 清除 $removed\n页面结构：$pagesChanged 页有变化")
            if (wallpaperCount > 0) append("\n壁纸数据：$wallpaperCount 张")
            if (audioCount > 0) append("\n音频数据：$audioCount 项")
            if (theme != null) append("\n主题配色：${theme.paletteId.ifBlank { "（无指定基础主题）" }}，色槽 ${theme.colors.size} 项")
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20f), dp(8f), dp(20f), dp(4f))
        }
        box.addView(TextView(this).apply {
            text = summary + "\n\n应用前会备份当前状态，可撤销上一步。"
            textSize = 13f
            setTextColor(Themes.color(this@UiEditorActivity, R.attr.cInk))
        })
        val themeBox = if (theme != null) android.widget.CheckBox(this).apply {
            text = "同时应用包内主题配色/色槽（${theme.paletteId.ifBlank { "当前基础主题" }}）"
            isChecked = true
            setTextColor(Themes.color(this@UiEditorActivity, R.attr.cInk))
        } else null
        themeBox?.let { box.addView(it) }
        val wallpaperBox = if (wallpaperCount > 0) android.widget.CheckBox(this).apply {
            text = "同时导入/应用包内壁纸（$wallpaperCount 张）"
            isChecked = true
            setTextColor(Themes.color(this@UiEditorActivity, R.attr.cInk))
        } else null
        wallpaperBox?.let { box.addView(it) }
        val audioBox = if (audioCount > 0) android.widget.CheckBox(this).apply {
            text = "同时导入/应用包内音频（$audioCount 项）"
            isChecked = true
            setTextColor(Themes.color(this@UiEditorActivity, R.attr.cInk))
        } else null
        audioBox?.let { box.addView(it) }
        PageSpecDialogs.shellDialog(
            this, "dialog.ui_import_preview", "导入预览 · $title",
            slots = listOf("body" to box),
            actions = listOf(
                PageSpecDialogs.ShellAction("取消", "dialog.ui_import_preview.cancel"),
                PageSpecDialogs.ShellAction("应用", "dialog.ui_import_preview.confirm", style = "primary") {
                    onApply(wallpaperBox?.isChecked == true, themeBox?.isChecked == true, audioBox?.isChecked == true)
                }
            ),
            paddingDp = 4f
        )
    }

    private fun confirmPagePackImport(
        old: UiPack,
        previewIncoming: UiPack,
        resolveIncoming: () -> UiPack?
    ) {
        val page = currentPage
        val label = UiPagePack.pageLabel(page)
        val previewMerge = UiPagePack.merge(this, old, previewIncoming, page, replacePage = false)
        val previewReplace = UiPagePack.merge(this, old, previewIncoming, page, replacePage = true)
        val s = previewMerge.stats
        val summary = buildString {
            append("仅影响当前页面：$label（$page）；其它页面保持不变。\n")
            append("控件覆盖（按页合并）：新增 ${s.added} / 改动 ${s.changed} / 清除 ${s.removed}\n")
            append("页面结构：${s.pagesChanged} 页有变化")
            if (s.skippedOutOfPage > 0) append("\n非本页控件覆盖：${s.skippedOutOfPage} 项会被忽略")
            if (previewReplace.stats.removed > 0) {
                append("\n若勾选整页替换，会额外清除本页旧覆盖 ${previewReplace.stats.removed} 项")
            }
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20f), dp(8f), dp(20f), dp(4f))
        }
        box.addView(TextView(this).apply {
            text = summary + "\n\n应用前会备份当前状态，可撤销上一步。"
            textSize = 13f
            setTextColor(Themes.color(this@UiEditorActivity, R.attr.cInk))
        })
        val replaceBox = android.widget.CheckBox(this).apply {
            text = "整页替换当前页（清除本页包内没写的旧覆盖/旧页面结构；其它页面不变）"
            isChecked = false
            setTextColor(Themes.color(this@UiEditorActivity, R.attr.cInk))
        }
        box.addView(replaceBox)
        PageSpecDialogs.shellDialog(
            this, "dialog.ui_page_import_preview", "导入预览 · $label 页面包",
            slots = listOf("body" to box),
            actions = listOf(
                PageSpecDialogs.ShellAction("取消", "dialog.ui_page_import_preview.cancel"),
                PageSpecDialogs.ShellAction("应用", "dialog.ui_page_import_preview.confirm", style = "primary") {
                    val incoming = resolveIncoming()
                    if (incoming == null) {
                        toast("页面包读取失败")
                    } else {
                        val replace = replaceBox.isChecked
                        val result = UiPagePack.merge(this, old, incoming, page, replacePage = replace)
                        UiControlRuntime.backupPack(this)
                        pack = result.pack
                        UiControlRuntime.savePack(this, pack)
                        rebuild()
                        toast("已导入${label}页面包（" + (if (replace) "整页替换" else "按页合并") + "）")
                    }
                }
            ),
            paddingDp = 4f
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        Themes.applyTheme(this)
        super.onCreate(savedInstanceState)
        Settings.init(this)
        mode = intent.getStringExtra("mode") ?: "edit"
        val initPage = intent.getStringExtra("page")
        if (!initPage.isNullOrBlank()) currentPage = initPage
        selectedId = intent.getStringExtra("controlId")
        pack = UiControlRuntime.loadPack(this)

        val scroll = ScrollView(this)
        val r = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14f), dp(16f), dp(14f), dp(40f))
            setBackgroundColor(Settings.paperColor("note"))
        }
        root = r
        scroll.addView(r)
        val titleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        titleRow.addView(TextView(this).apply {
            text = when (mode) {
                "template" -> "A 模板图批量"
                "pack" -> "B 包导入导出（ZIP / JSON）"
                "ai" -> "C 单页面 AI 数据包"
                else -> "逐控件编辑"
            }
            textSize = 20f
            setTextColor(Themes.color(this@UiEditorActivity, R.attr.cInk))
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        titleRow.addView(action("恢复默认") { confirmResetDefault() },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        r.addView(titleRow)
        r.addView(TextView(this).apply {
            text = when (mode) {
                "template" -> "导出模板图 → 往格子内容区贴图 → 导回。格子只是打包容器，图片不裁剪、不强制形状；空白格自动跳过。"
                "pack" -> "整个 UiPack 导出/导入；素材和布局/命中/外观一起走。修改前自动备份，可撤销上一步。"
                "ai" -> "按当前选中的单个页面导出 AI 包（目录+说明+当前页数据+素材）；AI 改完导回只更新这一页。"
                else -> "上方是当前页面的真实截图，点图里的按钮选中要改的控件；只显示当前选中控件，不再铺长列表。"
            }
            textSize = 12.5f
            setTextColor(Themes.color(this@UiEditorActivity, R.attr.cSub))
            setPadding(0, dp(6f), 0, dp(10f))
        })

        val pageRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        pageRow.addView(action("首页") { switchPage(UiControlRuntime.HOME_PAGE) }, weight())
        pageRow.addView(action("笔记") { switchPage(UiControlRuntime.NOTE_PAGE) }, weight())
        pageRow.addView(action("外观页") { switchPage(UiControlRuntime.LOOK_PAGE) }, weight())
        pageRow.addView(action("弹窗") { switchPage(UiControlRuntime.DIALOG_PAGE) }, weight())
        r.addView(pageRow)

        val b = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body = b
        r.addView(b)

        setContentView(scroll)
        rebuild()
    }

    private fun confirmResetDefault() {
        UiResetDialog.show(this) {
            pack = UiControlRuntime.loadPack(this)
            rebuild()
        }
    }

    private fun switchPage(page: String) {
        currentPage = page
        selectedId = null
        rebuild()
    }

    private fun rebuild() {
        val b = body ?: return
        b.removeAllViews()
        val descs = UiControlRuntime.descriptors(this, currentPage)
        if (selectedId == null || descs.none { it.controlId == selectedId }) {
            selectedId = descs.firstOrNull()?.controlId
        }

        // 实时页面截图 + 热点
        var bmp: android.graphics.Bitmap? = null
        try {
            val pf = UiControlRuntime.previewFile(this, currentPage)
            if (pf.exists() && pf.length() > 0) bmp = BitmapFactory.decodeFile(pf.absolutePath)
        } catch (_: Throwable) {}
        val items = ArrayList<UiControlHotspotView.Item>()
        for (d in descs) {
            val r = UiControlRuntime.boundsRect(this, currentPage, d.controlId) ?: continue
            items.add(UiControlHotspotView.Item(d.controlId, "${d.shortCode} ${d.displayName}", r))
        }
        val hotspot = UiControlHotspotView(this)
        val ps = UiControlRuntime.pageSize(this, currentPage)
        hotspot.setData(bmp, items, selectedId, ps?.getOrNull(0) ?: 0, ps?.getOrNull(1) ?: 0)
        hotspot.onSelect = { id ->
            if (id != selectedId) {
                selectedId = id
                rebuild()
            }
        }
        b.addView(hotspot, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(10f) })
        if (bmp != null) {
            b.addView(TextView(this).apply {
                text = "▲ 真实页面截图，点按钮框选要改的控件（页面滚动/弹窗中的控件可在下方列表选择）"
                textSize = 11f
                setTextColor(Themes.color(this@UiEditorActivity, R.attr.cSub))
                setPadding(0, dp(4f), 0, dp(6f))
            })
        }

        // 紧凑下拉选择（替代长瀑布流）
        if (descs.isNotEmpty()) {
            val spinner = Spinner(this)
            val labels = descs.map { "${it.shortCode.ifBlank { "—" }} ${it.displayName.ifBlank { it.controlId }}" }
            spinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, labels).apply {
                setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
            }
            val idx = descs.indexOfFirst { it.controlId == selectedId }.coerceAtLeast(0)
            spinnerBusy = true
            spinner.setSelection(idx, false)
            spinnerBusy = false
            spinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: android.view.View?, position: Int, id: Long) {
                    if (spinnerBusy) return
                    val cid = descs.getOrNull(position)?.controlId ?: return
                    if (cid != selectedId) {
                        selectedId = cid
                        rebuild()
                    }
                }
                override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
            }
            b.addView(spinner, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6f) })
        }

        when (mode) {
            "template" -> addTemplateTools(b)
            "pack" -> addPackTools(b)
            "ai" -> addAiTools(b)
            else -> {
                val d = descs.firstOrNull { it.controlId == selectedId }
                if (d != null) addSelectedControlEditor(b, d)
                else b.addView(hintText("这个页面还没有登记到控件"))
            }
        }
    }

    private fun addTemplateTools(b: LinearLayout) {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(action("导出模板图") {
            val r = UiTemplateImage.export(this, currentPage)
            if (r != null) saveViaPicker(r.png, "image/png", "${currentPage}_template.png") else toast("导出失败")
        }, weight())
        row.addView(action("导入填好的模板图") { templatePicker.launch("image/*") }, weight())
        b.addView(row, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(10f) })
        b.addView(hintText("当前模板：短码条在上方，内容区透明；把按钮图贴进内容区即可。模板格子只是打包容器，不是最终按钮框。"))
    }

    private fun addPackTools(b: LinearLayout) {
        val row1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row1.addView(action("导出 pack.zip") {
            val f = UiPackZip.export(this)
            if (f != null) saveViaPicker(f, "application/zip", "ui_pack.zip") else toast("导出失败")
        }, weight())
        row1.addView(action("导入 pack.zip") { zipPicker.launch("*/*") }, weight())
        b.addView(row1, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(10f) })
        val row2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row2.addView(action("导出 pack.json") {
            try {
                val dir = File(filesDir, "ui_packs").apply { mkdirs() }
                val f = File(dir, "pack.json")
                f.writeText(UiThemePackBridge.exportPackJsonWithTheme(this))
                saveViaPicker(f, "application/json", "pack.json")
            } catch (t: Throwable) { toast("导出失败：${t.message}") }
        }, weight())
        row2.addView(action("导入 pack.json") { jsonPicker.launch("*/*") }, weight())
        b.addView(row2)
        val row3 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row3.addView(action("重置全部 UI 覆盖") {
            UiControlRuntime.backupPack(this)
            pack = UiPack()
            UiControlRuntime.savePack(this, pack)
            rebuild()
            toast("已恢复默认")
        }, weight())
        row3.addView(action("撤销上一步") {
            if (UiControlRuntime.restoreBackup(this)) {
                pack = UiControlRuntime.loadPack(this)
                UiThemePackBridge.applyTheme(this, pack.theme)
                if (pack.wallpapers.isNotEmpty()) UiThemeWallpapers.apply(this, pack)
                if (pack.audio.isNotEmpty()) UiThemeAudio.apply(this, pack)
                rebuild()
                toast("已撤销上一步")
            } else toast("没有可撤销的修改")
        }, weight())
        b.addView(row3)
        b.addView(hintText("UiPack 里包含外观、命中区、位置/缩放、拆掉/隐藏、动作绑定等；导回后返回对应页面即生效。"))
    }

    private fun addAiTools(b: LinearLayout) {
        val pageLabel = UiPagePack.pageLabel(currentPage)
        val pageBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10f), dp(8f), dp(10f), dp(8f))
            setBackgroundColor(Color.argb(14, 0, 0, 0))
        }
        pageBox.addView(action("导出当前页面 AI 包（仅${pageLabel} · .zip）") {
            try {
                val f = UiPagePack.export(this, currentPage)
                if (f != null) saveViaPicker(f, "application/zip", UiPagePack.zipName(currentPage))
                else toast("页面包导出失败")
            } catch (t: Throwable) { toast("页面包导出失败：${t.message}") }
        })
        pageBox.addView(hintText("只打包当前页面（$currentPage）：控件目录 catalog.json、说明 guide.md、当前页数据 manifest.json 和它引用的图片/音频等素材。不会导出其它页面或全局主题。"))
        pageBox.addView(action("导入当前页面包（仅更新${pageLabel}）") { pagePackPicker.launch("*/*") })
        pageBox.addView(hintText("支持本页导出的 .zip，或 AI 返回的 .json；默认按页合并，也可在预览里选整页替换。其它页面不会被覆盖。"))
        b.addView(pageBox, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(10f) })

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(action("导出控件目录 JSON") {
            try {
                val dir = File(filesDir, "ui_packs").apply { mkdirs() }
                val f = File(dir, "catalog_${currentPage}.json")
                f.writeText(UiControlRuntime.catalogJson(this, currentPage))
                saveViaPicker(f, "application/json", "catalog_${currentPage}.json")
            } catch (t: Throwable) { toast("目录导出失败：${t.message}") }
        }, weight())
        row.addView(action("查看数据包说明") { showGuideDialog() }, weight())
        b.addView(row, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(8f) })
        val row2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row2.addView(action("导出说明 .md") {
            try {
                val dir = File(filesDir, "ui_packs").apply { mkdirs() }
                val f = File(dir, "ui_pack_guide.md")
                f.writeText(UiPackGuide.text(this, currentPage))
                saveViaPicker(f, "text/markdown", "ui_pack_guide.md")
            } catch (t: Throwable) { toast("导出失败：${t.message}") }
        }, weight())
        row2.addView(action("导入整包 pack.json（B 路线）") { jsonPicker.launch("*/*") }, weight())
        b.addView(row2)
        b.addView(hintText("C 是单页面数据包：每次只处理当前页。需要整套主题/全 App 数据时用 B 路线；需要贴图批量用 A 路线。"))
    }

    private fun showGuideDialog() {
        val text = UiPackGuide.text(this, currentPage)
        PageSpecDialogs.confirmWithExtra(
            this, "dialog.ui_guide", "UI 数据包说明 · $currentPage",
            message = text,
            confirmLabel = "关闭", extraLabel = "导出 .md", cancelLabel = null,
            confirmDanger = false, extraDanger = false,
            onExtra = {
                try {
                    val f = File(File(filesDir, "ui_packs").apply { mkdirs() }, "ui_pack_guide.md")
                    f.writeText(text)
                    saveViaPicker(f, "text/markdown", "ui_pack_guide.md")
                } catch (_: Throwable) {}
            }
        ) {}
    }

    private fun addSelectedControlEditor(b: LinearLayout, d: UiControlDescriptor) {
        val ov = pack.overrides[d.controlId]
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
            setBackgroundColor(Color.argb(18, 0, 0, 0))
        }
        card.addView(TextView(this).apply {
            text = "当前选中：${d.shortCode} ${d.displayName} · ${d.controlId}" +
                if (d.kind == com.sideroca.shinian.core.ui.UiControlKind.SURFACE) " [背景表面]" else ""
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
        val clickSoundLabel = ov?.clickSound?.takeIf { it.isNotBlank() }?.let { "点击音:" + File(it).name } ?: "点击音:跟随全局"
        card.addView(TextView(this).apply {
            text = state + " · 命中 " + (ov?.hit?.kind?.name ?: "默认") +
                " (" + (ov?.hit?.width?.toInt() ?: 0) + "×" + (ov?.hit?.height?.toInt() ?: 0) + ") · " + clickSoundLabel
            textSize = 11.5f
            setTextColor(Themes.color(this@UiEditorActivity, R.attr.cSub))
        })
        val preview = UiControlPreviewView(this)
        val ab = UiControlRuntime.bounds(this, currentPage, d.controlId)
        preview.setData(
            "${d.shortCode} ${d.displayName}", ov?.visual, ov?.hit, ov?.removed == true,
            ab?.getOrNull(0) ?: 0, ab?.getOrNull(1) ?: 0
        )
        preview.onHitMoved = { nx, ny, nw, nh ->
            val old = pack.overrides[d.controlId] ?: UiControlOverride(d.controlId)
            val h = old.hit
            val next = h.copy(
                kind = if (h.kind == UiHitKind.NONE) UiHitKind.RECT else h.kind,
                x = nx, y = ny, width = nw, height = nh, enabled = true
            )
            updateOverride(old.copy(removed = false, hidden = false, hit = next))
        }
        card.addView(preview, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(118f)
        ).apply { topMargin = dp(6f) })
        card.addView(hintText("红虚线是真实命中区，可以直接拖动；白框是原控件尺寸参考。"))

        val row1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row1.addView(action(if (ov?.removed == true) "恢复" else "拆掉") {
            val old = pack.overrides[d.controlId] ?: UiControlOverride(d.controlId)
            updateOverride(old.copy(removed = old.removed != true))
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
        row2.addView(action("命中区数值") { editHit(d) }, weight())
        card.addView(row2)

        val row3 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row3.addView(action(if (ov?.clickSound.isNullOrBlank()) "按钮点击音" else "更换点击音") {
            pendingClickSoundControlId = d.controlId
            clickSoundPicker.launch("audio/*")
        }, weight())
        if (!ov?.clickSound.isNullOrBlank()) {
            row3.addView(action("清除点击音") { clearClickSoundOverride(d) }, weight())
        }
        card.addView(row3)
        b.addView(card, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(10f) })
    }

    private fun hintText(msg: String): TextView = TextView(this).apply {
        text = msg
        textSize = 11.5f
        setTextColor(Themes.color(this@UiEditorActivity, R.attr.cSub))
        setPadding(0, dp(6f), 0, dp(4f))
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
            val out = File(dir, "${safe}.${UiMediaSkin.guessExtension(this, uri)}")
            contentResolver.openInputStream(uri)?.use { ins -> out.outputStream().use { ins.copyTo(it) } }
                ?: return
            val old = pack.overrides[id] ?: UiControlOverride(id)
            updateOverride(old.copy(removed = false, visual = old.visual.copy(normalImage = out.absolutePath)))
        } catch (t: Throwable) {
            toast("图片读取失败：${t.message}")
        }
    }

    private fun editVisual(d: UiControlDescriptor) {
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
        val alpha = field("透明度 0–1（默认 1）", v.alpha.toString())
        val tint = field("tintColor 着色 #RRGGBB（留空不改）", v.tintColor?.let { String.format("#%08X", it) } ?: "")
        val fit = field("fit: FIT_CENTER / STRETCH / TILE / NINE_PATCH", v.fit.name)
        val bgOnly = android.widget.CheckBox(this).apply {
            text = "只做背景纹理，保留文字/图标（backgroundOnly）"
            isChecked = v.backgroundOnly
            setTextColor(Themes.color(this@UiEditorActivity, R.attr.cInk))
        }
        val visibleBox = android.widget.CheckBox(this).apply {
            text = "可见（visible）"
            isChecked = v.visible
            setTextColor(Themes.color(this@UiEditorActivity, R.attr.cInk))
        }
        listOf(ox, oy, sx, sy, rot, color, alpha, tint, fit).forEach { box.addView(it) }
        box.addView(bgOnly)
        box.addView(visibleBox)
        PageSpecDialogs.shellDialog(
            this, "dialog.ui_visual", "${d.shortCode} ${d.displayName} · 外观",
            slots = listOf("body" to box),
            actions = listOf(
                PageSpecDialogs.ShellAction("取消", "dialog.ui_visual.cancel"),
                PageSpecDialogs.ShellAction("应用", "dialog.ui_visual.confirm", style = "primary") {
                    val next = v.copy(
                        offsetX = ox.text.toString().toFloatOrNull() ?: v.offsetX,
                        offsetY = oy.text.toString().toFloatOrNull() ?: v.offsetY,
                        scaleX = (sx.text.toString().toFloatOrNull() ?: v.scaleX).coerceAtLeast(0.05f),
                        scaleY = (sy.text.toString().toFloatOrNull() ?: v.scaleY).coerceAtLeast(0.05f),
                        rotationDeg = rot.text.toString().toFloatOrNull() ?: v.rotationDeg,
                        fillColor = parseColor(color.text.toString()) ?: v.fillColor,
                        alpha = (alpha.text.toString().toFloatOrNull() ?: v.alpha).coerceIn(0f, 1f),
                        tintColor = if (tint.text.toString().isBlank()) null else (parseColor(tint.text.toString()) ?: v.tintColor),
                        fit = runCatching {
                            com.sideroca.shinian.core.ui.UiImageFit.valueOf(fit.text.toString().trim().uppercase())
                        }.getOrDefault(v.fit),
                        backgroundOnly = bgOnly.isChecked,
                        visible = visibleBox.isChecked
                    )
                    updateOverride(old.copy(removed = false, visual = next))
                }
            ),
            paddingDp = 4f
        )
    }

    private fun editHit(d: UiControlDescriptor) {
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
        val x = field("x（相对原控件左上，可负数放大）", h.x.toString())
        val y = field("y", h.y.toString())
        val w = field("宽（0=原控件大小）", h.width.toString())
        val hh = field("高（0=原控件大小）", h.height.toString())
        val r = field("旋转角度", h.rotationDeg.toString())
        listOf(kind, x, y, w, hh, r).forEach { box.addView(it) }
        PageSpecDialogs.shellDialog(
            this, "dialog.ui_hit", "${d.shortCode} ${d.displayName} · 真实判定区",
            slots = listOf("body" to box),
            actions = listOf(
                PageSpecDialogs.ShellAction("取消", "dialog.ui_hit.cancel"),
                PageSpecDialogs.ShellAction("应用", "dialog.ui_hit.confirm", style = "primary") {
                    val kk = runCatching { UiHitKind.valueOf(kind.text.toString().trim().uppercase()) }.getOrDefault(h.kind)
                    val next = UiHitRegion(
                        kind = kk,
                        x = x.text.toString().toFloatOrNull() ?: h.x,
                        y = y.text.toString().toFloatOrNull() ?: h.y,
                        width = w.text.toString().toFloatOrNull() ?: h.width,
                        height = hh.text.toString().toFloatOrNull() ?: h.height,
                        rotationDeg = r.text.toString().toFloatOrNull() ?: h.rotationDeg,
                        points = h.points,
                        enabled = kk != UiHitKind.NONE
                    )
                    updateOverride(old.copy(removed = false, hidden = false, hit = next))
                }
            ),
            paddingDp = 4f
        )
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

    private fun clearClickSoundOverride(d: UiControlDescriptor) {
        val old = pack.overrides[d.controlId] ?: UiControlOverride(d.controlId)
        val next = old.copy(clickSound = "")
        if (next == UiControlOverride(d.controlId)) {
            // 只设置过点击音的覆盖清空后整条移除，避免留下默认空覆盖把控件原有默认外观盖掉。
            UiControlRuntime.backupPack(this)
            pack = pack.copy(overrides = pack.overrides - d.controlId)
            UiControlRuntime.savePack(this, pack)
            rebuild()
        } else {
            updateOverride(next)
        }
        toast("已恢复跟随全局/页面点击音")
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

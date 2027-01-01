package com.sideroca.shinian

import android.content.Intent
import com.sideroca.shinian.ui.PageSpecDialogs
import com.sideroca.shinian.ui.UiControlRuntime
import com.sideroca.shinian.ui.UiFullReset
import com.sideroca.shinian.ui.UiPageSpecViewQuery
import com.sideroca.shinian.ui.shinianUiThemeTokens
import com.sideroca.shinian.core.ui.UiNode
import com.sideroca.shinian.core.ui.UiPageSpec
import com.sideroca.shinian.ui.UiControlTags
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.sideroca.shinian.editor.audio.AmbientAudioController
import com.sideroca.shinian.editor.audio.AmbientAudioStore
import com.sideroca.shinian.editor.audio.AmbientConfig
import java.io.File
import java.io.FileOutputStream

/**
 * **外观页**（独立整页）。
 *
 * 原来它是首页上"贴底的半屏面板" —— 又挤、又像被裁了一半。
 * 现在是一个真正的页面：点「外观」整页切过去，**返回键自然回到画布**。
 *
 * 面板里原来那 6 个入口（文件夹按钮 / 自定义外观 / 正文字体 / 备份与恢复 / 回收站 / 试验田）
 * 跟着一起搬到这里 —— 它们本来就属于"设置"，不该挂在首页的浮层上。
 */
class LookActivity : AppCompatActivity() {

    private lateinit var lookBar: LookBar
    private var themeVersion = -1
    private var panSpeedLabel: TextView? = null
    private var pageId: Long = -1L
    private var pageTarget = "page"
    private var homeAmbientState: TextView? = null
    private var homeAmbientDialogRefresh: (() -> Unit)? = null
    private var audioLinkSummary: TextView? = null
    private var audioLinkDialogRefresh: (() -> Unit)? = null
    private var loadedPageSpecJson: String? = null
    private lateinit var settingsRoot: LinearLayout
    private var settingsBgFollowBox: CheckBox? = null
    private var settingsBgCustomBox: CheckBox? = null
    private var settingsBgStatus: TextView? = null
    private var settingsBgRefreshing = false
    private var settingsBgRefresh: (() -> Unit)? = null
    private var syncingSettingsBgSpec = false
    private val pickSettingsWallpaper = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) importSettingsWallpaper(uri)
    }
    private val panelCropResult = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == RESULT_OK) {
            toast("操作面板壁纸已设置")
            refreshSettingsBgAll()
        }
    }
    private val pickPanelWallpaper = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) startPanelWallpaperCrop(uri)
    }
    private val pickAudioLinkImage = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            if (Settings.importHomeAudioLinkImage(this, uri)) {
                toast("声音连线图片已设置")
                updateAudioLinkSummary()
                audioLinkDialogRefresh?.invoke()
            } else toast("图片读取失败")
        }
    }
    private val pickHomeAmbient = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null && pageId > 0) {
            val key = AmbientAudioStore.homeKey(pageId)
            val oldPath = AmbientAudioStore.loadKey(this, key).path
            val cfg = AmbientAudioStore.importAudioKey(this, key, uri)
            if (cfg != null) {
                if (oldPath.isNotEmpty() && oldPath != cfg.path) AmbientAudioController.stopIfPath(oldPath)
                if (cfg.enabled) AmbientAudioController.play(cfg.path, cfg.volumePct)
                else AmbientAudioController.stopIfPath(cfg.path)
                toast("首页氛围音乐已设置")
                updateHomeAmbientState()
                homeAmbientDialogRefresh?.invoke()
            } else toast("音频读取失败")
        }
    }

    private val d by lazy { resources.displayMetrics.density }
    private fun dp(v: Float) = (v * d).toInt()
    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_SHORT).show()

    /** 系统相册选择页：同时展示图片和视频；图片走裁剪，GIF/动态图/视频走动态壁纸 */
    private val pickMedia = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) handlePickedMedia(uri)
    }

    private fun looksAnimated(uri: Uri): Boolean {
        val mime = contentResolver.getType(uri) ?: ""
        if (mime.contains("gif", ignoreCase = true)) return true
        return try {
            contentResolver.openInputStream(uri)?.use { ins ->
                val buf = ByteArray(64 * 1024)
                val n = ins.read(buf)
                if (n <= 0) return@use false
                val head = String(buf, 0, minOf(n, 12), Charsets.ISO_8859_1)
                if (head.startsWith("GIF8")) return@use true
                val body = String(buf, 0, n, Charsets.ISO_8859_1)
                if (body.contains("WEBP") && (body.contains("ANIM") || body.contains("ANMF"))) return@use true
                if (body.contains("PNG") && body.contains("acTL")) return@use true
                false
            } ?: false
        } catch (_: Throwable) {
            false
        }
    }

    private fun handlePickedMedia(uri: Uri) {
        val mime = contentResolver.getType(uri) ?: ""
        when {
            mime.startsWith("video/") -> setDynamicFromUri(uri, "video")
            looksAnimated(uri) -> setDynamicFromUri(uri, "gif")
            else -> startCropFor(uri)
        }
    }

    private val dynPageCropResult = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == RESULT_OK) {
            val i = res.data
            Settings.setDynPageCrop(
                i?.getFloatExtra("focusX", 0.5f) ?: 0.5f,
                i?.getFloatExtra("focusY", 0.5f) ?: 0.5f,
                i?.getFloatExtra("zoom", 1f) ?: 1f,
                pageTarget
            )
            applySettingsPageBackground()
            lookBar.rebuild()
            toast(if (DynamicWall.kind(Settings.wall(pageTarget)) == "gif") "已更新动态图取景" else "已更新视频取景")
        }
    }

    private fun setDynamicFromUri(uri: Uri, kind: String) {
        val w = DynamicWall.wallValue(kind)
        val dest = DynamicWall.pageFile(filesDir, w, pageTarget)
        if (!DynamicWall.copyUri(this, uri, dest)) {
            toast("壁纸读取失败")
            return
        }
        Settings.setWall(pageTarget, w)
        if (kind == "video") Settings.setVideoWallSoundEnabled(pageTarget, true)
        applySettingsPageBackground()
        lookBar.rebuild()
        toast(if (kind == "video") "已设置视频壁纸（静音循环）" else "已设置动态图壁纸")
        // 动态图（GIF/动态 WebP/APNG）与视频一样必须进取景框；VideoCropActivity 取首帧预览、只存 focus/zoom，原动画保留。
        dynPageCropResult.launch(
            Intent(this, VideoCropActivity::class.java)
                .putExtra("video", dest.absolutePath)
                .putExtra("aspect", DynamicWall.windowAspect(this))
                .putExtra("focusX", Settings.dynPageCropX(pageTarget))
                .putExtra("focusY", Settings.dynPageCropY(pageTarget))
                .putExtra("zoom", Settings.dynPageCropZ(pageTarget))
        )
    }

    private val cropResult =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
            if (res.resultCode == RESULT_OK) {
                val fx = res.data?.getFloatExtra("focusX", 0.5f) ?: 0.5f
                Settings.setWall(pageTarget, "custom")
                // 取景框中心在整张图上的位置 → 该页面初始 pan 位置（滑条/边缘平移从这里开始）
                Settings.setWallPanPos(fx.coerceIn(0f, 1f), pageTarget)
                applySettingsPageBackground()
                lookBar.rebuild()
            }
        }

    private val pickZip = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            toast("导入中…")
            Thread {
                try {
                    val n = Backup.importAll(this, uri)
                    runOnUiThread { toast("已导入 " + n + " 条笔记") }
                } catch (t: Throwable) {
                    Logs.e("LookActivity", t, "导入备份失败")
                    runOnUiThread { toast("导入失败：" + t.message) }
                }
            }.start()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        Themes.applyTheme(this)
        themeVersion = Themes.version
        super.onCreate(savedInstanceState)
        Settings.init(this)
        Repo.init(this)
        pageId = intent.getLongExtra("pageId", -1L)
        Settings.ensurePageProfile(this, pageId)
        pageTarget = Settings.pageTarget(pageId)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Settings.paperColor(pageTarget))
        }
        settingsRoot = root

        // ── 标题栏 ──
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(22f), dp(24f), dp(14f), dp(14f))
        }
        val titleView = TextView(this).apply {
            text = "外观"
            textSize = 20f
            typeface = android.graphics.Typeface.create("serif", android.graphics.Typeface.BOLD)
            setTextColor(Themes.color(this@LookActivity, R.attr.cInk))
            UiControlTags.tag(this, "look.chrome.title")
        }
        bar.addView(
            titleView,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        bar.addView(
            TextView(this).apply {
                text = "完成"
                textSize = 15f
                setTextColor(Themes.color(this@LookActivity, R.attr.cAccent))
                setPadding(dp(16f), dp(8f), dp(8f), dp(8f))
                isClickable = true
                setOnClickListener { finish() }
                UiControlTags.tag(this, "look.chrome.done")
            }
        )
        root.addView(bar)
        root.addView(divider())

        // ── 设置项搜索 ──
        val searchInput = EditText(this).apply {
            hint = "搜索设置项，如：卡片浓度 / 字体 / 主题"
            textSize = 14f
            isSingleLine = true
            gravity = Gravity.CENTER_VERTICAL
            setTextColor(Themes.color(this@LookActivity, R.attr.cInk))
            setHintTextColor(Themes.color(this@LookActivity, R.attr.cSub))
            background = ContextCompat.getDrawable(this@LookActivity, R.drawable.bg_search_pill)
            setPadding(dp(16f), 0, dp(16f), 0)
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            UiControlTags.tag(this, "look.chrome.search")
        }
        root.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22f), dp(4f), dp(22f), dp(8f))
            addView(searchInput, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(44f)
            ))
        })

        // ── 内容（可滚）──
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22f), dp(18f), dp(22f), dp(40f))
        }

        // 壁纸条 + 遮罩 / 卡片浓度（LookBar 自己会建，含顶部实时预览）
        val inner = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        lookBar = LookBar(
            this,
            { Settings.wall(pageTarget) },
            { Settings.setWall(pageTarget, it) },
            pageTarget,
            { Settings.customFile(this, pageTarget) },
            { applySettingsPageBackground() },
            {
                pickMedia.launch(
                    androidx.activity.result.PickVisualMediaRequest(
                        ActivityResultContracts.PickVisualMedia.ImageAndVideo
                    )
                )
            },
            cardOpTarget = pageTarget
        )
        lookBar.attach(inner)

        // ── 设置页主体改为 PageSpec 驱动：AI 可改这份树来重排层级，不再写死长瀑布 ──
        val pageActions = com.sideroca.shinian.core.ui.UiActionRegistry()
        pageActions.register("look.theme") { startActivity(Intent(this, ThemeActivity::class.java)); true }
        pageActions.register("look.theme_mix") { startActivity(Intent(this, ThemeMixActivity::class.java)); true }
        pageActions.register("look.folder_button") { startActivity(Intent(this, ButtonStyleActivity::class.java)); true }
        pageActions.register("look.custom_style") { startActivity(Intent(this, CustomStyleActivity::class.java)); true }
        pageActions.register(
            "look.font",
            state = {
                com.sideroca.shinian.core.ui.UiActionState(
                    label = "正文字体 · " + Fonts.label(Settings.editorFont())
                )
            }
        ) { fontDialog(); true }
        pageActions.register("look.note_font_size") { args ->
            val v = args?.optInt("value", Settings.noteFontSize().toInt()) ?: Settings.noteFontSize().toInt()
            Settings.setNoteFontSize(v.coerceIn(12, 24).toFloat())
            updateSizeLabel()
            true
        }
        pageActions.register("look.body_stroke") { args ->
            val v = args?.optInt("value", Settings.bodyStroke()) ?: Settings.bodyStroke()
            Settings.setBodyStroke(v.coerceIn(0, 8))
            updateStrokeLabel()
            true
        }
        pageActions.register("look.backup") { backupDialog(); true }
        pageActions.register("look.trash") { startActivity(Intent(this, TrashActivity::class.java)); true }
        pageActions.register("look.logs") { startActivity(Intent(this, LogActivity::class.java)); true }
        pageActions.register("look.custom_mode") { UiEditHost.startScope(this); true }
        pageActions.register("look.ui_page_spec") {
            startActivity(Intent(this, com.sideroca.shinian.ui.UiPageSpecEditorActivity::class.java))
            true
        }
        pageActions.register(
            "look.ui_edit_ball",
            state = {
                com.sideroca.shinian.core.ui.UiActionState(
                    label = if (Settings.uiEditEntryBall()) "自定义模式 · 已开启（显示悬浮球，点击关闭）"
                    else "自定义模式 · 已关闭（点击开启后显示悬浮球）"
                )
            }
        ) {
            Settings.setUiEditEntryBall(!Settings.uiEditEntryBall())
            UiEditHost.syncBall(this)
            recreate()
            true
        }
        pageActions.register(
            "look.layout_profiles",
            state = {
                com.sideroca.shinian.core.ui.UiActionState(
                    label = "布局方案 · " + Settings.uiLayoutProfile() + "（点击切换 / 新建）"
                )
            }
        ) { layoutProfilesDialog(); true }
        pageActions.register("look.ui_json_export") { exportUiEditJson(); true }
        pageActions.register("look.ui_json_import") { importUiEditDialog(); true }
        pageActions.register("look.ui_edit_clear") { confirmClearUiEdit(); true }
        pageActions.register("look.lab") { startActivity(Intent(this, LabActivity::class.java)); true }

        // ── 设置页背景区（PageSpec 节点版）：稳定 actionId 与动态状态；旧 UiPack 的 NativeSlot 仍走 slotView 兜底 ──
        pageActions.register(
            "look.settings_bg.follow",
            state = { com.sideroca.shinian.core.ui.UiActionState(checked = Settings.settingsWallMode() == "follow") }
        ) { args ->
            if (!syncingSettingsBgSpec) {
                val mode = Settings.settingsWallMode()
                val want = args?.optBoolean("checked", mode != "follow") ?: (mode != "follow")
                if (want) Settings.setSettingsWallMode("follow")
                else if (Settings.settingsWallMode() == "follow") Settings.setSettingsWallMode("theme")
                applySettingsPageBackground()
                refreshSettingsBgAll()
            }
            true
        }
        pageActions.register(
            "look.settings_bg.custom",
            state = { com.sideroca.shinian.core.ui.UiActionState(checked = Settings.settingsWallMode() == "custom") }
        ) { args ->
            if (!syncingSettingsBgSpec) {
                val mode = Settings.settingsWallMode()
                val want = args?.optBoolean("checked", mode != "custom") ?: (mode != "custom")
                if (want) {
                    if (Settings.hasSettingsWall(this)) {
                        Settings.setSettingsWallMode("custom")
                        applySettingsPageBackground()
                    } else {
                        // 还没有自定义图片：取消勾选并直接打开选图
                        pickSettingsWallpaper.launch("image/*")
                    }
                } else {
                    if (Settings.settingsWallMode() == "custom") Settings.setSettingsWallMode("theme")
                    applySettingsPageBackground()
                }
                refreshSettingsBgAll()
            }
            true
        }
        pageActions.register("look.settings_bg.choose") { pickSettingsWallpaper.launch("image/*"); true }
        pageActions.register("look.settings_bg.clear") {
            try { Settings.settingsWallFile(this).delete() } catch (_: Throwable) {}
            if (Settings.settingsWallMode() == "custom") Settings.setSettingsWallMode("theme")
            applySettingsPageBackground()
            refreshSettingsBgAll()
            toast("已清除设置页自定义壁纸")
            true
        }
        pageActions.register("look.settings_bg.panel_choose") { pickPanelWallpaper.launch("image/*"); true }
        pageActions.register("look.settings_bg.panel_clear") {
            try { Settings.panelWallpaperFile(this).delete() } catch (_: Throwable) {}
            refreshSettingsBgAll()
            toast("已清除操作面板壁纸")
            true
        }

        // 其余可安全拆的 NativeSlot：单行入口 → ActionRef，状态文案由动作状态/刷新函数同步
        pageActions.register(
            "look.wall_pan",
            state = { com.sideroca.shinian.core.ui.UiActionState(label = panSpeedText()) }
        ) { panSpeedDialog(); true }
        pageActions.register(
            "look.home_ambient",
            state = { com.sideroca.shinian.core.ui.UiActionState(label = homeAmbientLabel()) }
        ) { showHomeAmbientDialog(); true }
        pageActions.register(
            "look.audio_link",
            state = { com.sideroca.shinian.core.ui.UiActionState(label = audioLinkLabel()) }
        ) { showAudioLinkDialog(); true }

        val slotCache = HashMap<String, View>()
        fun slotView(id: String): View? = when (id) {
            "look.lookbar", "look.lookbar.view" -> inner
            "look.settings_bg" -> slotCache.getOrPut(id) { settingsBgSection() }
            "look.wall_pan" -> slotCache.getOrPut(id) { wallPanSpeedEntry() }
            "look.home_ambient" -> slotCache.getOrPut(id) { homeAmbientEntry() }
            "look.audio_link" -> slotCache.getOrPut(id) { audioLinkEntry() }
            "look.font" -> slotCache.getOrPut(id) { fontEntry() }
            "look.size" -> slotCache.getOrPut(id) { sizeEntry() }
            "look.stroke" -> slotCache.getOrPut(id) { strokeEntry() }
            else -> null
        }

        val spec = UiControlRuntime.loadPageSpec(
            this, "look", com.sideroca.shinian.ui.SettingsPageSpec.default()
        )
        loadedPageSpecJson = spec.toJson().toString()
        val pageRenderer = com.sideroca.shinian.ui.UiPageSpecRenderer(
            this, pageActions,
            slotProvider = { id, _ -> slotView(id) },
            theme = this@LookActivity.shinianUiThemeTokens(),
            controlTag = { v, id -> UiControlTags.tag(v, id) },
            controlDiscovered = { id, label ->
                UiControlRuntime.discoverControl(
                    this, "look",
                    com.sideroca.shinian.core.ui.UiControlDescriptor(
                        controlId = id, displayName = label, page = "look"
                    )
                )
            }
        )
        body.addView(pageRenderer.render(spec))

        val resultsBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22f), dp(8f), dp(22f), dp(32f))
        }
        val resultsScroll = ScrollView(this).apply {
            visibility = View.GONE
            addView(resultsBox)
        }
        val bodyScroll = ScrollView(this).apply { addView(body) }
        root.addView(resultsScroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(bodyScroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        fun runSettingsSearch(raw: String) {
            val q = raw.trim()
            resultsBox.removeAllViews()
            if (q.isEmpty()) {
                resultsScroll.visibility = View.GONE
                bodyScroll.visibility = View.VISIBLE
                return
            }
            bodyScroll.visibility = View.GONE
            resultsScroll.visibility = View.VISIBLE
            val hits = SettingsSearchIndex.search(q)
            if (hits.isEmpty()) {
                resultsBox.addView(TextView(this@LookActivity).apply {
                    text = "没有找到匹配的设置项"
                    textSize = 13.5f
                    setTextColor(Themes.color(this@LookActivity, R.attr.cSub))
                    setPadding(dp(4f), dp(18f), dp(4f), dp(18f))
                })
                return
            }
            val ink = Themes.color(this@LookActivity, R.attr.cInk)
            val accent = Themes.color(this@LookActivity, R.attr.cAccent)
            for (entry in hits) {
                val row = LinearLayout(this@LookActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    isClickable = true
                    setPadding(dp(14f), dp(10f), dp(14f), dp(10f))
                    background = ContextCompat.getDrawable(this@LookActivity, R.drawable.bg_btn_line)
                    setOnClickListener {
                        val queryNow = searchInput.text?.toString()?.trim().orEmpty()
                        try {
                            val imm = getSystemService(android.content.Context.INPUT_METHOD_SERVICE)
                                as android.view.inputmethod.InputMethodManager
                            imm.hideSoftInputFromWindow(searchInput.windowToken, 0)
                        } catch (_: Throwable) {}
                        val cls = entry.activityClass
                        if (cls != null) {
                            startActivity(Intent(this@LookActivity, cls)
                                .putExtra("settings_search_query", queryNow))
                        } else {
                            val targetText = entry.scrollText
                            searchInput.setText("")
                            if (!targetText.isNullOrBlank()) {
                                bodyScroll.postDelayed({
                                    SettingsSearchUi.scrollToText(this@LookActivity, bodyScroll, body, targetText)
                                }, 120L)
                            }
                        }
                    }
                }
                row.addView(TextView(this@LookActivity).apply {
                    text = entry.title
                    textSize = 14f
                    setTextColor(ink)
                    typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
                })
                row.addView(TextView(this@LookActivity).apply {
                    text = entry.category
                    textSize = 11.5f
                    setTextColor(accent)
                    setPadding(0, dp(3f), 0, 0)
                })
                resultsBox.addView(row, LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(8f) })
            }
        }
        searchInput.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                runSettingsSearch(s?.toString().orEmpty())
            }
        })
        setContentView(root)
        try {
            for ((id, label) in listOf(
                "look.chrome.title" to "外观标题",
                "look.chrome.done" to "完成",
                "look.chrome.search" to "搜索设置项"
            )) {
                UiControlRuntime.discoverControl(
                    this, "look",
                    com.sideroca.shinian.core.ui.UiControlDescriptor(controlId = id, displayName = label, page = "look")
                )
            }
        } catch (_: Throwable) {}
        applySettingsPageBackground()
        refreshSettingsBgAll()
        findViewById<View>(android.R.id.content)?.let { UiEdit.applyAll(it) }
        try {
            UiControlRuntime.migrateLegacySkinIfNeeded(this)
            UiControlRuntime.applyPage(this, findViewById(android.R.id.content), UiControlRuntime.LOOK_PAGE)
            com.sideroca.shinian.ui.UiHitOverlay.install(
                findViewById(android.R.id.content),
                UiControlRuntime.LOOK_PAGE,
                pageActions
            )
        } catch (_: Throwable) {}
        try {
            root.post {
                UiControlRuntime.applyPage(this, findViewById(android.R.id.content), UiControlRuntime.LOOK_PAGE)
                refreshSettingsBgAll()
            }
        } catch (_: Throwable) {}
    }

    override fun onPause() {
        try { UiControlRuntime.capturePreview(this, UiControlRuntime.LOOK_PAGE, findViewById(android.R.id.content)) } catch (_: Throwable) {}
        super.onPause()
    }

    override fun onBackPressed() {
        if (UiEditHost.finishIfEditing(this)) return
        super.onBackPressed()
    }

    override fun onResume() {
        super.onResume()
        try {
            val latest = UiControlRuntime.loadPageSpec(
                this, "look", com.sideroca.shinian.ui.SettingsPageSpec.default()
            ).toJson().toString()
            if (loadedPageSpecJson != null && latest != loadedPageSpecJson) {
                recreate()
                return
            }
        } catch (_: Throwable) {}
        try { UiControlRuntime.applyPage(this, findViewById(android.R.id.content), UiControlRuntime.LOOK_PAGE) } catch (_: Throwable) {}
        refreshSettingsBgAll()
        if (themeVersion != Themes.version) {
            themeVersion = Themes.version
            recreate()
            return
        }
        applySettingsPageBackground()
        updateFontLabel()          // 从字体对话框回来时刷新标签
        updateSizeLabel()
        updatePanSpeedLabel()
        updateAudioLinkSummary()
        findViewById<View>(android.R.id.content)?.let { UiEdit.applyAll(it) }
    }

    // ───────────────────────── 小工具 ─────────────────────────

    /** 设置页背景：主题纸色 / 跟随当前首页壁纸 / 设置页独立自定义壁纸。系统栏始终用纯纸色，避免首页壁纸漏到状态栏/导航栏。 */
    private fun applySettingsPageBackground() {
        try {
            Settings.applyStatusBarFlat(this, pageTarget)
            val root = settingsRoot
            val mode = Settings.settingsWallMode()
            val paper = Settings.paperColor(pageTarget)
            val scrimPct = try { Settings.scrim(pageTarget).coerceIn(0, 100) } catch (_: Throwable) { 0 }
            fun withScrim(bmp: Bitmap): Drawable {
                val base = WallDrawable(bmp)
                val sc = ColorDrawable(paper)
                sc.alpha = (scrimPct * 255 / 100).coerceIn(0, 255)
                return LayerDrawable(arrayOf(base, sc))
            }
            root.background = when (mode) {
                "custom" -> {
                    val f = Settings.settingsWallFile(this)
                    val bmp = if (f.exists() && f.length() > 0L) Settings.decode(f.absolutePath, 2048) else null
                    if (bmp != null) withScrim(bmp) else ColorDrawable(paper)
                }
                "follow" -> {
                    val w = Settings.wall(pageTarget)
                    val kind = DynamicWall.kind(w)
                    if (kind.isNotEmpty()) {
                        val f = DynamicWall.pageFile(filesDir, w, pageTarget)
                        val bmp = if (f.exists()) DynamicWall.firstFrame(f, kind) else null
                        if (bmp != null) withScrim(bmp) else ColorDrawable(paper)
                    } else {
                        // 静态预设/相册壁纸：直接复用首页壁纸+遮罩的合成 drawable
                        Settings.windowDrawable(this, pageTarget)
                    }
                }
                else -> ColorDrawable(paper)
            }
        } catch (t: Throwable) {
            Logs.e("LookActivity", t, "应用设置页背景失败")
        }
    }

    private fun settingsBgStatusText(): String {
        val mode = Settings.settingsWallMode()
        val has = Settings.hasSettingsWall(this)
        return when {
            mode == "follow" -> "当前：跟随首页壁纸（首页换了壁纸会自动同步）"
            mode == "custom" && has -> "当前：设置页自定义壁纸"
            has -> "当前：主题纸色（自定义壁纸已保存，勾选「使用设置页自定义壁纸」可启用）"
            else -> "当前：主题纸色"
        }
    }

    /** 同步 PageSpec 渲染出的设置页背景区控件（旧 NativeSlot 版走 settingsBgRefresh 另同步）。 */
    private fun syncSettingsBgSpecViews() {
        if (!::settingsRoot.isInitialized) return
        val root = settingsRoot
        syncingSettingsBgSpec = true
        try {
            val mode = Settings.settingsWallMode()
            UiPageSpecViewQuery.setSwitchChecked(root, "look.settings_bg.follow", mode == "follow")
            UiPageSpecViewQuery.setSwitchChecked(root, "look.settings_bg.custom", mode == "custom")
            UiPageSpecViewQuery.setText(root, "look.settings_bg.status", settingsBgStatusText())
            val registry = try { UiControlRuntime.registry(this, "look") } catch (_: Throwable) { null }
            fun hideable(id: String): Boolean {
                val ov = registry?.overrides?.get(id) ?: return true
                return !(ov.removed || ov.hidden || ov.visual.visible == false)
            }
            val has = Settings.hasSettingsWall(this)
            if (hideable("look.settings_bg.clear")) {
                UiPageSpecViewQuery.find(root, "look.settings_bg.clear")?.visibility = if (has) View.VISIBLE else View.GONE
            }
            if (hideable("look.settings_bg.panel_clear")) {
                UiPageSpecViewQuery.find(root, "look.settings_bg.panel_clear")?.visibility =
                    if (Settings.hasPanelWallpaper(this)) View.VISIBLE else View.GONE
            }
        } catch (_: Throwable) {
        } finally {
            syncingSettingsBgSpec = false
        }
    }

    private fun refreshSettingsBgAll() {
        try { settingsBgRefresh?.invoke() } catch (_: Throwable) {}
        syncSettingsBgSpecViews()
    }

    private fun settingsBgSection(): LinearLayout {
        val ink = Themes.color(this, R.attr.cInk)
        val sub = Themes.color(this, R.attr.cSub)
        val accent = Themes.color(this, R.attr.cAccent)
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(14f), 0, dp(4f))
        }
        wrap.addView(TextView(this).apply {
            text = "设置页背景"
            textSize = 14f
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            setTextColor(ink)
            setPadding(0, 0, 0, dp(4f))
        })
        val tint = android.content.res.ColorStateList.valueOf(accent)
        val follow = CheckBox(this).apply {
            text = "跟随首页壁纸"
            textSize = 13.5f
            setTextColor(ink)
            buttonTintList = tint
            setPadding(0, dp(1f), 0, dp(1f))
        }
        val custom = CheckBox(this).apply {
            text = "使用设置页自定义壁纸"
            textSize = 13.5f
            setTextColor(ink)
            buttonTintList = tint
            setPadding(0, dp(1f), 0, dp(1f))
        }
        settingsBgFollowBox = follow
        settingsBgCustomBox = custom
        val status = TextView(this).apply {
            textSize = 12f
            setTextColor(sub)
            setPadding(dp(4f), dp(4f), 0, dp(4f))
        }
        settingsBgStatus = status
        val choose = TextView(this).apply {
            text = "选择 / 更换设置页自定义壁纸…"
            textSize = 13f
            setTextColor(ink)
            background = ContextCompat.getDrawable(this@LookActivity, R.drawable.bg_btn_line)
            setPadding(dp(12f), dp(8f), dp(12f), dp(8f))
            isClickable = true
            setOnClickListener { pickSettingsWallpaper.launch("image/*") }
            Touch.press(this, 0.96f)
        }
        val clear = TextView(this).apply {
            text = "清除设置页自定义壁纸"
            textSize = 12.5f
            setTextColor(Themes.color(this@LookActivity, R.attr.cRed))
            setPadding(dp(4f), dp(8f), 0, dp(2f))
            isClickable = true
            setOnClickListener {
                try { Settings.settingsWallFile(this@LookActivity).delete() } catch (_: Throwable) {}
                if (Settings.settingsWallMode() == "custom") Settings.setSettingsWallMode("theme")
                applySettingsPageBackground()
                refreshSettingsBgAll()
                toast("已清除设置页自定义壁纸")
            }
        }
        val panelTitle = TextView(this).apply {
            text = "操作面板壁纸（底部操作按钮背景）"
            textSize = 13.5f
            setTextColor(ink)
            setPadding(0, dp(14f), 0, dp(2f))
        }
        val panelChoose = TextView(this).apply {
            text = "选择 / 更换操作面板壁纸…（手动缩放截取）"
            textSize = 13f
            setTextColor(ink)
            background = ContextCompat.getDrawable(this@LookActivity, R.drawable.bg_btn_line)
            setPadding(dp(12f), dp(8f), dp(12f), dp(8f))
            isClickable = true
            setOnClickListener { pickPanelWallpaper.launch("image/*") }
            Touch.press(this, 0.96f)
        }
        val panelClear = TextView(this).apply {
            text = "清除操作面板壁纸"
            textSize = 12.5f
            setTextColor(Themes.color(this@LookActivity, R.attr.cRed))
            setPadding(dp(4f), dp(8f), 0, dp(2f))
            isClickable = true
            setOnClickListener {
                try { Settings.panelWallpaperFile(this@LookActivity).delete() } catch (_: Throwable) {}
                refreshSettingsBgAll()
                toast("已清除操作面板壁纸")
            }
        }
        wrap.addView(panelTitle)
        wrap.addView(panelChoose, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(4f) })
        wrap.addView(panelClear)
        fun refresh() {
            settingsBgRefreshing = true
            val mode = Settings.settingsWallMode()
            follow.isChecked = mode == "follow"
            custom.isChecked = mode == "custom"
            val has = Settings.hasSettingsWall(this)
            status.text = when {
                mode == "follow" -> "当前：跟随首页壁纸（首页换了壁纸会自动同步）"
                mode == "custom" && has -> "当前：设置页自定义壁纸"
                has -> "当前：主题纸色（自定义壁纸已保存，勾选「使用设置页自定义壁纸」可启用）"
                else -> "当前：主题纸色"
            }
            clear.visibility = if (has) View.VISIBLE else View.GONE
            panelClear.visibility = if (Settings.hasPanelWallpaper(this)) View.VISIBLE else View.GONE
            settingsBgRefreshing = false
        }
        settingsBgRefresh = { refresh() }
        follow.setOnCheckedChangeListener { _, checked ->
            if (settingsBgRefreshing) return@setOnCheckedChangeListener
            if (checked) Settings.setSettingsWallMode("follow")
            else if (Settings.settingsWallMode() == "follow") Settings.setSettingsWallMode("theme")
            applySettingsPageBackground()
            refresh()
        }
        custom.setOnCheckedChangeListener { _, checked ->
            if (settingsBgRefreshing) return@setOnCheckedChangeListener
            if (checked) {
                if (Settings.hasSettingsWall(this)) {
                    Settings.setSettingsWallMode("custom")
                    applySettingsPageBackground()
                    refresh()
                } else {
                    // 还没有自定义图片：取消勾选并直接打开选图
                    settingsBgRefreshing = true
                    custom.isChecked = false
                    settingsBgRefreshing = false
                    pickSettingsWallpaper.launch("image/*")
                }
            } else {
                if (Settings.settingsWallMode() == "custom") Settings.setSettingsWallMode("theme")
                applySettingsPageBackground()
                refresh()
            }
        }
        wrap.addView(follow)
        wrap.addView(custom)
        wrap.addView(choose, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(4f) })
        wrap.addView(status)
        wrap.addView(clear)
        refresh()
        return wrap
    }

    private fun startPanelWallpaperCrop(uri: Uri) {
        try {
            val src = File(cacheDir, "panel_wall_src.img")
            contentResolver.openInputStream(uri)?.use { input ->
                src.outputStream().use { out -> input.copyTo(out) }
            } ?: return
            panelCropResult.launch(
                Intent(this, CropActivity::class.java)
                    .putExtra("src", src.absolutePath)
                    .putExtra("target", "panel")
                    .putExtra("outPath", Settings.panelWallpaperFile(this).absolutePath)
            )
        } catch (t: Throwable) {
            Logs.e("LookActivity", t, "面板壁纸读取失败")
            toast("面板壁纸读取失败")
        }
    }

    private fun importSettingsWallpaper(uri: Uri) {
        toast("正在保存设置页壁纸…")
        Thread {
            try {
                val tmp = File(cacheDir, "settings_wall_tmp.img")
                if (!DynamicWall.copyUri(this, uri, tmp)) {
                    runOnUiThread { toast("设置页壁纸读取失败") }
                    return@Thread
                }
                val bmp = Settings.decodeUpright(tmp.absolutePath, 2048)
                try { tmp.delete() } catch (_: Throwable) {}
                if (bmp == null) {
                    runOnUiThread { toast("设置页壁纸图片无法解析") }
                    return@Thread
                }
                val dest = Settings.settingsWallFile(this)
                FileOutputStream(dest).use { out ->
                    bmp.compress(Bitmap.CompressFormat.JPEG, 92, out)
                }
                try { bmp.recycle() } catch (_: Throwable) {}
                runOnUiThread {
                    Settings.setSettingsWallMode("custom")
                    applySettingsPageBackground()
                    refreshSettingsBgAll()
                    toast("设置页壁纸已设置")
                }
            } catch (t: Throwable) {
                Logs.e("LookActivity", t, "保存设置页壁纸失败")
                runOnUiThread { toast("设置页壁纸保存失败：${t.message}") }
            }
        }.start()
    }

    private fun divider() = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1f))
        setBackgroundColor(Themes.color(this@LookActivity, R.attr.cLine))
    }

    private fun entry(label: String, colorAttr: Int, action: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            textSize = 14f
            setTextColor(Themes.color(this@LookActivity, colorAttr))
            setPadding(0, dp(14f), 0, dp(14f))
            isClickable = true
            setOnClickListener { action() }
            val slug = label.replace(Regex("[^A-Za-z0-9\\u4e00-\\u9fff]"), "").take(28)
            if (slug.isNotBlank()) {
                val id = "look.entry.$slug"
                UiControlTags.tag(this, id)
                UiControlRuntime.discoverControl(
                    this@LookActivity,
                    UiControlRuntime.LOOK_PAGE,
                    com.sideroca.shinian.core.ui.UiControlDescriptor(
                        controlId = id,
                        displayName = label,
                        page = UiControlRuntime.LOOK_PAGE
                    )
                )
            }
        }

    // ───────────────────────── 布局方案 / 界面自定义数据 ─────────────────────────

    private fun layoutProfilesDialog() {
        val profiles = Settings.uiLayoutProfiles()
        val cur = Settings.uiLayoutProfile()
        val items = ArrayList<String>()
        for (p in profiles) items.add(if (p == cur) "✓ $p（当前）" else p)
        items.add("＋ 新建布局…")
        if (cur != "默认") items.add("删除当前布局「$cur」")
        PageSpecDialogs.choice(
            this, "dialog.look.layout_profiles", "布局方案 · 独立于 64 配色",
            items, cancelLabel = "关闭"
        ) { which ->
            when {
                which < profiles.size -> {
                    val p = profiles[which]
                    if (p != cur) {
                        Settings.setUiLayoutProfile(p)
                        recreate()
                    }
                }
                which == profiles.size -> newLayoutProfileDialog()
                else -> confirmDeleteLayoutProfile(cur)
            }
        }
    }

    private fun newLayoutProfileDialog() {
        PageSpecDialogs.input(
            this, "dialog.look.layout_new", "新建布局方案",
            hint = "布局名称（如：AI主题·雪山）",
            confirmLabel = "创建"
        ) { raw ->
            val n = raw.trim()
            if (!Settings.addUiLayoutProfile(n)) {
                toast("布局名不能为空/重复/超过24字")
            } else {
                Settings.setUiLayoutProfile(n)
                recreate()
            }
        }
    }

    private fun confirmDeleteLayoutProfile(name: String) {
        PageSpecDialogs.confirm(
            this, "dialog.look.layout_delete", "删除布局「$name」？",
            message = "会删除这个布局方案下的所有界面自定义（位置/文字/透明度等），不影响默认布局与其它布局。",
            confirmLabel = "删除", danger = true
        ) {
            UiEdit.removeProfile(this, name)
            Settings.deleteUiLayoutProfile(name)
            Settings.setUiLayoutProfile("默认")
            recreate()
        }
    }

    private fun exportUiEditJson() {
        try {
            val json = UiEdit.exportJson(this)
            val cm = getSystemService(android.content.ClipboardManager::class.java)
            cm.setPrimaryClip(android.content.ClipData.newPlainText("拾念界面自定义", json))
            toast("已复制界面自定义 JSON（" + json.length + " 字符），可直接发给 AI")
        } catch (t: Throwable) {
            toast("导出失败：" + t.message)
        }
    }

    private fun importUiEditDialog() {
        // 如果剪贴板里已经有 JSON，自动填入
        val initial = try {
            val cm = getSystemService(android.content.ClipboardManager::class.java)
            val clip = cm.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString()?.trim()
            if (!clip.isNullOrEmpty() && clip.startsWith("{")) clip else ""
        } catch (_: Throwable) { "" }
        PageSpecDialogs.input(
            this, "dialog.look.uiedit_import", "导入界面自定义 JSON",
            value = initial, hint = "粘贴界面自定义 JSON",
            confirmLabel = "导入",
            singleLine = false, minLines = 8, monospace = true
        ) { raw ->
            val n = UiEdit.importJson(this, raw)
            if (n < 0) {
                toast("导入失败：JSON 格式不对")
            } else {
                toast("已导入 " + n + " 项界面自定义")
                recreate()
            }
        }
    }

    private fun confirmClearUiEdit() {
        PageSpecDialogs.confirm(
            this, "dialog.look.uiedit_clear", "恢复默认界面 / 主题？",
            message = "会恢复默认外观：清空 AI 导入包与控件覆盖、页面结构、主题配色/字体、首页/设置页/面板壁纸、音频条配色和旧版布局自定义；不影响笔记内容。",
            confirmLabel = "恢复默认", danger = true
        ) {
            UiFullReset.resetAll(this)
            toast("已恢复默认界面/主题")
            recreate()
        }
    }

    private fun homeAmbientLabel(): String {
        if (pageId <= 0) return "首页氛围音乐（当前页）…"
        val cfg = AmbientAudioStore.loadKey(this, AmbientAudioStore.homeKey(pageId))
        val label = when {
            cfg.path.isBlank() -> "未设置"
            !File(cfg.path).exists() -> "文件缺失"
            !cfg.enabled -> "已暂停 · ${File(cfg.path).name}"
            else -> "播放中 · ${File(cfg.path).name}"
        }
        return "首页氛围音乐（当前页）· $label"
    }

    private fun updateHomeAmbientState() {
        if (pageId <= 0) return
        val text = homeAmbientLabel()
        homeAmbientState?.text = text
        if (::settingsRoot.isInitialized) {
            UiPageSpecViewQuery.setActionLabel(settingsRoot, "look.home_ambient", text)
        }
    }

    private fun homeAmbientEntry(): LinearLayout {
        val tv = entry("首页氛围音乐（当前页）…", R.attr.cInk) { showHomeAmbientDialog() }
        homeAmbientState = TextView(this).apply {
            textSize = 12f
            setTextColor(Themes.color(this@LookActivity, R.attr.cSub))
            setPadding(0, 0, 0, dp(2f))
        }
        val wrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        wrap.addView(tv); wrap.addView(homeAmbientState)
        updateHomeAmbientState()
        return wrap
    }

    private fun homeAmbientStatusText(cfg: AmbientConfig): String {
        val exists = cfg.path.isNotBlank() && File(cfg.path).exists()
        return when {
            cfg.path.isBlank() -> "当前：未设置（不在首页显示任何媒体块，只播放声音）"
            !exists -> "当前：文件缺失 · ${File(cfg.path).name}"
            else -> "当前：${File(cfg.path).name} · ${if (cfg.enabled) "开启" else "关闭"} · 音量 ${cfg.volumePct}%"
        }
    }

    private fun homeAmbientToggleLabel(cfg: AmbientConfig): String = if (cfg.enabled) "暂停" else "启用"

    /** 首页氛围音乐：PageSpec 节点版内容；旧 UiPack.pages[dialog.look.home_ambient] 若仍含 NativeSlot body 则走旧逻辑兜底。 */
    private fun showHomeAmbientDialog() {
        if (pageId <= 0) return
        val pageKey = "dialog.look.home_ambient"
        val key = AmbientAudioStore.homeKey(pageId)
        var cfg = AmbientAudioStore.loadKey(this, key)
        val baseSpec = com.sideroca.shinian.ui.DialogPageSpecs.lookHomeAmbient(
            pageKey, cfg.volumePct, homeAmbientStatusText(cfg), homeAmbientToggleLabel(cfg)
        )
        val loaded = UiControlRuntime.loadPageSpec(this, pageKey, baseSpec)
        if (com.sideroca.shinian.core.ui.UiPageSpecMigrations.hasNativeSlot(loaded, "body")) {
            showHomeAmbientDialogLegacy()
            return
        }
        var dlg: android.app.Dialog? = null
        val actions = com.sideroca.shinian.core.ui.UiActionRegistry()
        fun rootView(): View? = try { dlg?.window?.decorView } catch (_: Throwable) { null }
        fun updateViews() {
            val root = rootView() ?: return
            UiPageSpecViewQuery.setText(root, "$pageKey.status", homeAmbientStatusText(cfg))
            UiPageSpecViewQuery.setActionLabel(root, "$pageKey.toggle", homeAmbientToggleLabel(cfg))
            UiPageSpecViewQuery.find(root, "$pageKey.toggle")?.let { v ->
                val exists = cfg.path.isNotBlank() && File(cfg.path).exists()
                v.isEnabled = exists
                v.alpha = if (exists) 1f else 0.45f
            }
            UiPageSpecViewQuery.setSliderProgress(root, "$pageKey.volume", 0, 100, cfg.volumePct)
        }
        actions.register(
            "$pageKey.volume",
            state = { com.sideroca.shinian.core.ui.UiActionState(value = cfg.volumePct) }
        ) { args ->
            val p = (args?.optInt("value", cfg.volumePct) ?: cfg.volumePct).coerceIn(0, 100)
            cfg = cfg.copy(volumePct = p)
            AmbientAudioStore.saveKey(this, key, cfg)
            if (AmbientAudioController.currentPath() == cfg.path) AmbientAudioController.setVolume(p)
            updateViews()
            true
        }
        actions.register(
            "$pageKey.toggle",
            state = {
                com.sideroca.shinian.core.ui.UiActionState(
                    label = homeAmbientToggleLabel(cfg),
                    enabled = cfg.path.isNotBlank() && File(cfg.path).exists()
                )
            }
        ) {
            val exists = cfg.path.isNotBlank() && File(cfg.path).exists()
            if (exists) {
                cfg = cfg.copy(enabled = !cfg.enabled)
                AmbientAudioStore.saveKey(this, key, cfg)
                if (cfg.enabled) AmbientAudioController.play(cfg.path, cfg.volumePct)
                else if (AmbientAudioController.currentPath() == cfg.path) AmbientAudioController.pause()
                updateViews()
                updateHomeAmbientState()
            }
            true
        }
        actions.register("$pageKey.pick") { pickHomeAmbient.launch("audio/*"); true }
        actions.register("$pageKey.remove") {
            val oldPath = cfg.path
            AmbientAudioStore.clearKey(this, key)
            if (oldPath.isNotEmpty()) AmbientAudioController.stopIfPath(oldPath)
            cfg = AmbientConfig()
            updateViews()
            updateHomeAmbientState()
            true
        }
        actions.register("$pageKey.confirm") { try { dlg?.dismiss() } catch (_: Throwable) {}; true }
        homeAmbientDialogRefresh = {
            cfg = AmbientAudioStore.loadKey(this, key)
            updateViews()
        }
        dlg = com.sideroca.shinian.ui.UiPageSpecDialog.show(
            this, pageKey, loaded, actions,
            onDismiss = {
                homeAmbientDialogRefresh = null
                updateHomeAmbientState()
            },
            tagControls = true
        )
        updateViews()
        try { dlg.window?.decorView?.post { updateViews() } } catch (_: Throwable) {}
    }

    /** 旧原生内容兜底（旧 UiPack.pages[dialog.look.home_ambient] 仍含 NativeSlot body 时使用）。 */
    private fun showHomeAmbientDialogLegacy() {
        if (pageId <= 0) return
        val key = AmbientAudioStore.homeKey(pageId)
        var cfg = AmbientAudioStore.loadKey(this, key)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20f), dp(8f), dp(20f), dp(4f))
        }
        val status = TextView(this).apply {
            textSize = 13f
            setTextColor(Themes.color(this@LookActivity, R.attr.cSub))
        }
        val volLabel = TextView(this).apply {
            textSize = 13f
            setTextColor(Themes.color(this@LookActivity, R.attr.cInk))
            text = "音量 · ${cfg.volumePct}%"
        }
        val volBar = android.widget.SeekBar(this).apply {
            max = 100; progress = cfg.volumePct
        }
        lateinit var toggleBtn: TextView
        fun refresh() {
            val exists = cfg.path.isNotBlank() && File(cfg.path).exists()
            status.text = when {
                cfg.path.isBlank() -> "当前：未设置（不在首页显示任何媒体块，只播放声音）"
                !exists -> "当前：文件缺失 · ${File(cfg.path).name}"
                else -> "当前：${File(cfg.path).name} · ${if (cfg.enabled) "开启" else "关闭"} · 音量 ${cfg.volumePct}%"
            }
            toggleBtn.text = if (cfg.enabled) "暂停" else "启用"
            toggleBtn.isEnabled = exists
            toggleBtn.alpha = if (exists) 1f else 0.45f
        }
        fun reload() {
            cfg = AmbientAudioStore.loadKey(this, key)
            volBar.progress = cfg.volumePct
            volLabel.text = "音量 · ${cfg.volumePct}%"
            refresh()
            updateHomeAmbientState()
        }
        volBar.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: android.widget.SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                cfg = cfg.copy(volumePct = progress)
                volLabel.text = "音量 · $progress%"
                AmbientAudioStore.saveKey(this@LookActivity, key, cfg)
                if (AmbientAudioController.currentPath() == cfg.path) AmbientAudioController.setVolume(progress)
                refresh()
            }
            override fun onStartTrackingTouch(sb: android.widget.SeekBar?) {}
            override fun onStopTrackingTouch(sb: android.widget.SeekBar?) {}
        })
        box.addView(status)
        box.addView(volLabel)
        box.addView(volBar)
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun b(label: String, run: () -> Unit): TextView = TextView(this).apply {
            text = label; textSize = 12.5f; gravity = Gravity.CENTER
            setPadding(dp(12f), dp(8f), dp(12f), dp(8f))
            setTextColor(Themes.color(this@LookActivity, R.attr.cInk))
            background = ContextCompat.getDrawable(this@LookActivity, R.drawable.bg_btn_line)
            isClickable = true
            setOnClickListener { run() }
        }
        toggleBtn = b(if (cfg.enabled) "暂停" else "启用") {
            val exists = cfg.path.isNotBlank() && File(cfg.path).exists()
            if (!exists) return@b
            cfg = cfg.copy(enabled = !cfg.enabled)
            AmbientAudioStore.saveKey(this@LookActivity, key, cfg)
            if (cfg.enabled) {
                AmbientAudioController.play(cfg.path, cfg.volumePct)
            } else if (AmbientAudioController.currentPath() == cfg.path) {
                AmbientAudioController.pause()
            }
            refresh()
            updateHomeAmbientState()
        }
        row.addView(toggleBtn)
        row.addView(b("选择音频…") {
            pickHomeAmbient.launch("audio/*")
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(6f) })
        row.addView(b("移除") {
            val oldPath = cfg.path
            AmbientAudioStore.clearKey(this@LookActivity, key)
            if (oldPath.isNotEmpty()) AmbientAudioController.stopIfPath(oldPath)
            cfg = AmbientConfig()
            reload()
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(6f) })
        box.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8f) })
        box.addView(TextView(this).apply {
            text = "首页每页可单独设置一条氛围音频；不占卡片、不显示媒体块，进入首页循环播放，离开暂停。"
            textSize = 11.5f
            setTextColor(Themes.color(this@LookActivity, R.attr.cSub))
            setPadding(0, dp(8f), 0, 0)
        })
        refresh()
        homeAmbientDialogRefresh = { reload() }
        PageSpecDialogs.shellDialog(
            this, "dialog.look.home_ambient", "首页氛围音乐（当前页）",
            slots = listOf("body" to box),
            actions = listOf(PageSpecDialogs.ShellAction("完成", "dialog.look.home_ambient.confirm")),
            paddingDp = 4f,
            onDismiss = {
                homeAmbientDialogRefresh = null
                updateHomeAmbientState()
            }
        )
    }

    private fun testDummyHomeAmbientEntryUnused() {}

    private fun audioLinkSummaryText(): String {
        val p = HomeAudioLinkParams.fromJson(Settings.homeAudioLinkParamsJson())
        val hasImg = Settings.hasHomeAudioLinkImage(this)
        return String.format(
            java.util.Locale.US, "线宽 %.1fdp · 光晕 %d%% · %s",
            p.widthDp, p.glowPct, if (hasImg) "自定义连线图片" else "默认银白细线"
        )
    }

    private fun audioLinkLabel(): String = "首页声音按钮连线 · ${audioLinkSummaryText()}（点此调整）"

    private fun updateAudioLinkSummary() {
        val summary = audioLinkSummaryText()
        audioLinkSummary?.text = summary
        if (::settingsRoot.isInitialized) {
            UiPageSpecViewQuery.setActionLabel(settingsRoot, "look.audio_link", audioLinkLabel())
        }
    }

    private fun audioLinkEntry(): LinearLayout {
        val tv = entry("首页声音按钮连线 · 粗细 / 图片 / 参数…", R.attr.cInk) { showAudioLinkDialog() }
        audioLinkSummary = TextView(this).apply {
            textSize = 12f
            setTextColor(Themes.color(this@LookActivity, R.attr.cSub))
            setPadding(0, 0, 0, dp(2f))
        }
        val wrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        wrap.addView(tv)
        wrap.addView(audioLinkSummary)
        updateAudioLinkSummary()
        return wrap
    }

    /** 首页声音按钮连线：PageSpec 节点版内容；旧 UiPack.pages[dialog.look.audio_link] 仍含 NativeSlot body 时走旧逻辑兜底。 */
    private fun showAudioLinkDialog() {
        val pageKey = "dialog.look.audio_link"
        var params = HomeAudioLinkParams.fromJson(Settings.homeAudioLinkParamsJson())
        fun imageStatusText(): String = if (Settings.hasHomeAudioLinkImage(this)) {
            "当前：自定义连线图片 · 模式 ${params.imageMode} · 缩放 ${params.imageScalePct}%"
        } else "当前：默认银白细线（未导入图片）"
        val baseSpec = com.sideroca.shinian.ui.DialogPageSpecs.lookAudioLink(
            pageKey, params.toJson(), params.widthDp, params.alphaPct, params.glowPct, imageStatusText()
        )
        val loaded = UiControlRuntime.loadPageSpec(this, pageKey, baseSpec)
        if (com.sideroca.shinian.core.ui.UiPageSpecMigrations.hasNativeSlot(loaded, "body")) {
            showAudioLinkDialogLegacy()
            return
        }
        var dlg: android.app.Dialog? = null
        var syncing = false
        val actions = com.sideroca.shinian.core.ui.UiActionRegistry()
        fun rootView(): View? = try { dlg?.window?.decorView } catch (_: Throwable) { null }
        fun jsonView(): android.widget.EditText? = com.sideroca.shinian.ui.UiPageSpecDialog.inputView(dlg, "$pageKey.json")
        fun saveParams() {
            Settings.setHomeAudioLinkParamsJson(params.toJson())
            updateAudioLinkSummary()
        }
        fun syncUi() {
            syncing = true
            try {
                rootView()?.let { root ->
                    UiPageSpecViewQuery.setSliderProgress(root, "$pageKey.width", 60, 600, (params.widthDp * 100f).toInt().coerceIn(60, 600))
                    UiPageSpecViewQuery.setSliderProgress(root, "$pageKey.alpha", 10, 100, params.alphaPct)
                    UiPageSpecViewQuery.setSliderProgress(root, "$pageKey.glow", 0, 100, params.glowPct)
                    UiPageSpecViewQuery.setText(root, "$pageKey.image_status", imageStatusText())
                }
                jsonView()?.let { et ->
                    if (et.text?.toString() != params.toJson()) et.setText(params.toJson())
                }
            } finally {
                syncing = false
            }
        }
        actions.register(
            "$pageKey.width",
            state = { com.sideroca.shinian.core.ui.UiActionState(value = (params.widthDp * 100f).toInt().coerceIn(60, 600)) }
        ) { args ->
            if (!syncing) {
                val v = (args?.optInt("value", (params.widthDp * 100f).toInt()) ?: (params.widthDp * 100f).toInt()).coerceIn(60, 600)
                params = params.copy(widthDp = v / 100f).clamped()
                saveParams()
                syncUi()
            }
            true
        }
        actions.register(
            "$pageKey.alpha",
            state = { com.sideroca.shinian.core.ui.UiActionState(value = params.alphaPct.coerceIn(10, 100)) }
        ) { args ->
            if (!syncing) {
                val v = (args?.optInt("value", params.alphaPct) ?: params.alphaPct).coerceIn(10, 100)
                params = params.copy(alphaPct = v).clamped()
                saveParams()
                syncUi()
            }
            true
        }
        actions.register(
            "$pageKey.glow",
            state = { com.sideroca.shinian.core.ui.UiActionState(value = params.glowPct.coerceIn(0, 100)) }
        ) { args ->
            if (!syncing) {
                val v = (args?.optInt("value", params.glowPct) ?: params.glowPct).coerceIn(0, 100)
                params = params.copy(glowPct = v).clamped()
                saveParams()
                syncUi()
            }
            true
        }
        actions.register("$pageKey.choose_image") { pickAudioLinkImage.launch("image/*"); true }
        actions.register("$pageKey.clear_image") {
            Settings.clearHomeAudioLinkImage(this)
            updateAudioLinkSummary()
            syncUi()
            toast("已清除自定义连线图片")
            true
        }
        actions.register("$pageKey.apply_json") {
            val parsed = HomeAudioLinkParams.parseOrNull(jsonView()?.text?.toString())
            if (parsed == null) {
                toast("JSON 格式不正确")
            } else {
                params = parsed
                saveParams()
                syncUi()
                toast("已应用连线参数")
            }
            true
        }
        actions.register("$pageKey.reset_default") {
            params = HomeAudioLinkParams()
            saveParams()
            syncUi()
            toast("已恢复默认银白细线参数")
            true
        }
        actions.register("$pageKey.confirm") { try { dlg?.dismiss() } catch (_: Throwable) {}; true }
        audioLinkDialogRefresh = {
            params = HomeAudioLinkParams.fromJson(Settings.homeAudioLinkParamsJson())
            syncUi()
            updateAudioLinkSummary()
        }
        dlg = com.sideroca.shinian.ui.UiPageSpecDialog.show(
            this, pageKey, loaded, actions,
            onDismiss = {
                audioLinkDialogRefresh = null
                updateAudioLinkSummary()
            },
            tagControls = true
        )
        try {
            com.sideroca.shinian.ui.UiPageSpecDialog.inputView(dlg, "$pageKey.json")?.let { et ->
                et.textSize = 11f
                et.typeface = android.graphics.Typeface.MONOSPACE
                et.gravity = Gravity.TOP or Gravity.START
                et.minLines = 3
                et.setPadding(dp(10f), dp(8f), dp(10f), dp(8f))
            }
        } catch (_: Throwable) {}
        syncUi()
        try { dlg.window?.decorView?.post { syncUi() } } catch (_: Throwable) {}
    }

    /** 旧原生内容兜底（旧 UiPack.pages[dialog.look.audio_link] 仍含 NativeSlot body 时使用）。 */
    private fun showAudioLinkDialogLegacy() {
        var params = HomeAudioLinkParams.fromJson(Settings.homeAudioLinkParamsJson())
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20f), dp(8f), dp(20f), dp(4f))
        }
        val hint = TextView(this).apply {
            text = "默认是笔直的银白细线（不是曲线/粗光柱）。可调线宽/透明度/光晕，也可导入图片作为连线纹理，或直接编辑 JSON 参数。"
            textSize = 12f
            setTextColor(Themes.color(this@LookActivity, R.attr.cSub))
        }
        box.addView(hint)
        val widthLabel = TextView(this).apply {
            textSize = 13f; setTextColor(Themes.color(this@LookActivity, R.attr.cInk)); setPadding(0, dp(10f), 0, 0)
        }
        val widthBar = android.widget.SeekBar(this).apply { max = 600 }
        val alphaLabel = TextView(this).apply {
            textSize = 13f; setTextColor(Themes.color(this@LookActivity, R.attr.cInk)); setPadding(0, dp(8f), 0, 0)
        }
        val alphaBar = android.widget.SeekBar(this).apply { max = 100 }
        val glowLabel = TextView(this).apply {
            textSize = 13f; setTextColor(Themes.color(this@LookActivity, R.attr.cInk)); setPadding(0, dp(8f), 0, 0)
        }
        val glowBar = android.widget.SeekBar(this).apply { max = 100 }
        val imageStatus = TextView(this).apply {
            textSize = 12f; setTextColor(Themes.color(this@LookActivity, R.attr.cSub)); setPadding(0, dp(8f), 0, 0)
        }
        val jsonInput = EditText(this).apply {
            textSize = 11f
            typeface = android.graphics.Typeface.MONOSPACE
            gravity = Gravity.TOP or Gravity.START
            minLines = 3
            setTextColor(Themes.color(this@LookActivity, R.attr.cInk))
            setHintTextColor(Themes.color(this@LookActivity, R.attr.cSub))
            this.hint = "自定义参数 JSON（可改 widthDp/alphaPct/glowPct/颜色/imageMode）"
            background = ContextCompat.getDrawable(this@LookActivity, R.drawable.bg_btn_line)
            setPadding(dp(10f), dp(8f), dp(10f), dp(8f))
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        }
        var syncing = false
        fun saveParams() {
            Settings.setHomeAudioLinkParamsJson(params.toJson())
            updateAudioLinkSummary()
        }
        fun refreshLabels() {
            widthLabel.text = String.format(java.util.Locale.US, "线宽 · %.1fdp", params.widthDp)
            alphaLabel.text = "不透明度 · ${params.alphaPct}%"
            glowLabel.text = "光晕 · ${params.glowPct}%"
            imageStatus.text = if (Settings.hasHomeAudioLinkImage(this@LookActivity)) {
                "当前：自定义连线图片 · 模式 ${params.imageMode} · 缩放 ${params.imageScalePct}%"
            } else "当前：默认银白细线（未导入图片）"
        }
        fun syncUi() {
            syncing = true
            widthBar.progress = (params.widthDp * 100f).toInt().coerceIn(60, 600)
            alphaBar.progress = params.alphaPct.coerceIn(10, 100)
            glowBar.progress = params.glowPct.coerceIn(0, 100)
            jsonInput.setText(params.toJson())
            refreshLabels()
            syncing = false
        }
        widthBar.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: android.widget.SeekBar?, progress: Int, fromUser: Boolean) {
                if (syncing || !fromUser) return
                params = params.copy(widthDp = progress / 100f).clamped()
                saveParams(); refreshLabels(); jsonInput.setText(params.toJson())
            }
            override fun onStartTrackingTouch(sb: android.widget.SeekBar?) {}
            override fun onStopTrackingTouch(sb: android.widget.SeekBar?) {}
        })
        alphaBar.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: android.widget.SeekBar?, progress: Int, fromUser: Boolean) {
                if (syncing || !fromUser) return
                params = params.copy(alphaPct = progress.coerceIn(10, 100)).clamped()
                saveParams(); refreshLabels(); jsonInput.setText(params.toJson())
            }
            override fun onStartTrackingTouch(sb: android.widget.SeekBar?) {}
            override fun onStopTrackingTouch(sb: android.widget.SeekBar?) {}
        })
        glowBar.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: android.widget.SeekBar?, progress: Int, fromUser: Boolean) {
                if (syncing || !fromUser) return
                params = params.copy(glowPct = progress.coerceIn(0, 100)).clamped()
                saveParams(); refreshLabels(); jsonInput.setText(params.toJson())
            }
            override fun onStartTrackingTouch(sb: android.widget.SeekBar?) {}
            override fun onStopTrackingTouch(sb: android.widget.SeekBar?) {}
        })
        box.addView(widthLabel); box.addView(widthBar)
        box.addView(alphaLabel); box.addView(alphaBar)
        box.addView(glowLabel); box.addView(glowBar)
        box.addView(imageStatus)
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun b(label: String, run: () -> Unit): TextView = TextView(this).apply {
            text = label; textSize = 12f; gravity = Gravity.CENTER
            setPadding(dp(10f), dp(8f), dp(10f), dp(8f))
            setTextColor(Themes.color(this@LookActivity, R.attr.cInk))
            background = ContextCompat.getDrawable(this@LookActivity, R.drawable.bg_btn_line)
            isClickable = true
            setOnClickListener { run() }
        }
        row.addView(b("选择连线图片…") { pickAudioLinkImage.launch("image/*") })
        row.addView(b("清除图片") {
            Settings.clearHomeAudioLinkImage(this@LookActivity)
            updateAudioLinkSummary(); refreshLabels(); toast("已清除自定义连线图片")
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(6f) })
        box.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8f) })
        box.addView(TextView(this).apply {
            text = "参数 JSON（可复制修改后点「应用 JSON」）"
            textSize = 12f; setTextColor(Themes.color(this@LookActivity, R.attr.cSub)); setPadding(0, dp(10f), 0, dp(4f))
        })
        box.addView(jsonInput)
        val applyRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        applyRow.addView(b("应用 JSON 参数") {
            val parsed = HomeAudioLinkParams.parseOrNull(jsonInput.text?.toString())
            if (parsed == null) {
                toast("JSON 格式不正确")
            } else {
                params = parsed
                saveParams()
                syncUi()
                toast("已应用连线参数")
            }
        })
        applyRow.addView(b("恢复默认参数") {
            params = HomeAudioLinkParams()
            saveParams()
            syncUi()
            toast("已恢复默认银白细线参数")
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(6f) })
        box.addView(applyRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8f) })
        syncUi()
        audioLinkDialogRefresh = { syncUi(); updateAudioLinkSummary() }
        PageSpecDialogs.shellDialog(
            this, "dialog.look.audio_link", "首页声音按钮连线",
            slots = listOf("body" to box),
            actions = listOf(PageSpecDialogs.ShellAction("完成", "dialog.look.audio_link.confirm")),
            paddingDp = 4f,
            onDismiss = {
                audioLinkDialogRefresh = null
                updateAudioLinkSummary()
            }
        )
    }
    // ───────────────────────── 壁纸边缘慢速平移 ─────────────────────────

    private fun wallPanSpeedEntry(): TextView {
        val tv = entry("", R.attr.cInk) { panSpeedDialog() }
        panSpeedLabel = tv
        updatePanSpeedLabel()
        return tv
    }

    private fun fmtSec(ms: Int): String =
        String.format(java.util.Locale.US, "%.1f", ms / 1000f)

    private fun panSpeedText(): String {
        val v = Settings.wallPanSpeed()
        return if (v <= 0) {
            "壁纸边缘平移 · 已关闭（点此调整）"
        } else {
            "壁纸边缘平移 · ${v}% · 边缘${Settings.wallPanEdgeDp()}dp · 长按${fmtSec(Settings.wallPanHoldMs())}s · 滑条${fmtSec(Settings.wallPanSliderMs())}s · 滑条时${if (Settings.wallPanSliderUiMode() == "dim") "半透明" else "隐身"}（点此调整）"
        }
    }

    private fun updatePanSpeedLabel() {
        val text = panSpeedText()
        panSpeedLabel?.text = text
        if (::settingsRoot.isInitialized) {
            UiPageSpecViewQuery.setActionLabel(settingsRoot, "look.wall_pan", text)
        }
    }

    private fun panSpeedDialog() {
        val ink = Themes.color(this, R.attr.cInk)
        val sub = Themes.color(this, R.attr.cSub)
        val speed0 = Settings.wallPanSpeed()
        val edge0 = Settings.wallPanEdgeDp()
        val hold0 = Settings.wallPanHoldMs()
        val preview = WallEdgePreviewView(this).apply {
            edgeDp = edge0
            minimumHeight = dp(150f)
        }
        fun secText(ms: Int): String {
            val v = ms / 1000.0
            return if (kotlin.math.abs(v - v.toLong()) < 0.0001) v.toLong().toString()
            else String.format(java.util.Locale.CHINA, "%.2f", v)
        }
        val sliderLabel = TextView(this).apply {
            text = "滑条/声音按钮停留时间：${secText(Settings.wallPanSliderMs())} 秒"
            textSize = 12.5f
            setTextColor(ink)
            setPadding(0, dp(8f), 0, 0)
        }
        val sliderInput = EditText(this).apply {
            setText(secText(Settings.wallPanSliderMs()))
            hint = "秒数，如 0.1 / 0.8 / 1 / 100"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
            textSize = 14f
            setTextColor(Themes.color(this@LookActivity, R.attr.cInk))
            setHintTextColor(Themes.color(this@LookActivity, R.attr.cSub))
        }
        fun applySliderSeconds(raw: CharSequence?) {
            val sec = raw?.toString()?.trim()?.toDoubleOrNull() ?: return
            if (sec < 0.0) return
            val ms = (sec * 1000.0).coerceAtMost(Int.MAX_VALUE.toDouble()).toInt()
            Settings.setWallPanSliderMs(ms)
            sliderLabel.text = "滑条/声音按钮停留时间：${secText(ms)} 秒"
            updatePanSpeedLabel()
        }
        sliderInput.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) { applySliderSeconds(s) }
        })
        val msRow = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(sliderLabel, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ))
            addView(sliderInput, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4f) })
            addView(TextView(this@LookActivity).apply {
                text = "没有 6 秒上限：可输入 0.1 秒，也可输入 100 秒以上；填 0 表示立即消失。"
                textSize = 11.5f
                setTextColor(sub)
                setPadding(0, dp(4f), 0, 0)
            })
        }
        var dlg: android.app.Dialog? = null
        val actions = com.sideroca.shinian.core.ui.UiActionRegistry()
        actions.register("dialog.look.pan_speed.speed") { args ->
            val v = (args?.optInt("value", speed0) ?: speed0).coerceIn(0, 100)
            Settings.setWallPanSpeed(v)
            true
        }
        actions.register("dialog.look.pan_speed.edge") { args ->
            val p = (args?.optInt("value", edge0) ?: edge0).coerceIn(12, 120)
            Settings.setWallPanEdgeDp(p)
            preview.edgeDp = p
            preview.invalidate()
            updatePanSpeedLabel()
            true
        }
        actions.register("dialog.look.pan_speed.hold") { args ->
            val tenths = (args?.optInt("value", hold0 / 100) ?: (hold0 / 100)).coerceIn(5, 40)
            Settings.setWallPanHoldMs(tenths * 100)
            updatePanSpeedLabel()
            true
        }
        actions.register("dialog.look.pan_speed.ui_mode") { args ->
            val idx = args?.optInt("index", 0) ?: 0
            Settings.setWallPanSliderUiMode(if (idx == 1) "dim" else "hide")
            updatePanSpeedLabel()
            true
        }
        actions.register("dialog.look.pan_speed.confirm") {
            try { dlg?.dismiss() } catch (_: Throwable) {}
            updatePanSpeedLabel()
            true
        }
        actions.register("dialog.look.pan_speed.cancel") {
            try { dlg?.dismiss() } catch (_: Throwable) {}
            true
        }
        dlg = com.sideroca.shinian.ui.UiPageSpecDialog.show(
            this, "dialog.look.pan_speed",
            com.sideroca.shinian.ui.DialogPageSpecs.panSpeed(
                "dialog.look.pan_speed", speed0, edge0, (hold0 / 100).coerceIn(5, 40),
                sliderMs = Settings.wallPanSliderMs(),
                uiMode = Settings.wallPanSliderUiMode()
            ),
            actions,
            tagControls = true,
            slotProvider = { id, _ ->
                when (id) {
                    "dialog.look.pan_speed.preview" -> preview
                    "dialog.look.pan_speed.ms_row" -> msRow
                    else -> null
                }
            }
        )
        // 新版 PageSpec 内容用 InputField 承接停留秒数（旧 UiPack 仍用 ms_row 原生槽时保持旧监听）
        try {
            com.sideroca.shinian.ui.UiPageSpecDialog.inputView(dlg, "dialog.look.pan_speed.ms_input")?.let { et ->
                val initialText = et.text?.toString()
                et.inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
                if (et.text.isNullOrEmpty() && !initialText.isNullOrEmpty()) et.setText(initialText)
                et.textSize = 14f
                et.addTextChangedListener(object : android.text.TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                    override fun afterTextChanged(s: android.text.Editable?) { applySliderSeconds(s) }
                })
            }
        } catch (_: Throwable) {}
    }

    private inner class WallEdgePreviewView(context: android.content.Context) : View(context) {
        var edgeDp: Int = 40

        override fun onDraw(canvas: android.graphics.Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            val d = resources.displayMetrics.density
            val pad = 5f * d
            val rect = android.graphics.RectF(pad, pad, w - pad, h - pad)
            val r = 12f * d
            val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
            p.style = android.graphics.Paint.Style.FILL
            p.color = Themes.color(this@LookActivity, R.attr.cCard)
            canvas.drawRoundRect(rect, r, r, p)
            val screenDp = resources.displayMetrics.widthPixels / d
            val frac = (edgeDp / screenDp).coerceIn(0f, 0.5f)
            val strip = rect.width() * frac
            val path = android.graphics.Path()
            path.addRoundRect(rect, r, r, android.graphics.Path.Direction.CW)
            canvas.save()
            canvas.clipPath(path)
            val acc = Themes.color(this@LookActivity, R.attr.cAccent)
            p.color = (acc and 0x00FFFFFF) or (0x55 shl 24)
            canvas.drawRect(rect.left, rect.top, rect.left + strip, rect.bottom, p)
            canvas.drawRect(rect.right - strip, rect.top, rect.right, rect.bottom, p)
            canvas.restore()
            p.style = android.graphics.Paint.Style.STROKE
            p.strokeWidth = 1.3f * d
            p.color = Themes.color(this@LookActivity, R.attr.cLine)
            canvas.drawRoundRect(rect, r, r, p)
        }
    }

    // ───────────────────────── 壁纸裁切 ─────────────────────────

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
                    .putExtra("outPath", Settings.customFile(this, pageTarget).absolutePath)
            )
        } catch (e: Exception) {
            Logs.e("LookActivity", e, "壁纸图片读取失败")
            toast("图片读取失败")
        }
    }

    // ───────────────────────── 正文字体 ─────────────────────────

    private fun fontEntry(): TextView {
        val tv = entry("", R.attr.cInk) { fontDialog() }
        fontLabel = tv
        updateFontLabel()
        return tv
    }

    private var fontLabel: TextView? = null

    private fun fontDialog() {
        val values = arrayOf("serif", "sans", "wenkai", "xingshu", "xiaowei", "smiley", "mono")
        val options = values.map { Fonts.label(it) }
        val cur = values.indexOf(Settings.editorFont()).coerceAtLeast(0)
        PageSpecDialogs.choice(
            this, "dialog.look.font", "正文字体（得意黑偏展示，正文短句更合适）",
            options, selectedIndex = cur
        ) { which ->
            if (which in values.indices) {
                Settings.setEditorFont(values[which])
                updateFontLabel()
                toast("已切换：" + options[which])
                recreate()
            }
        }
    }

    private fun updateFontLabel() {
        fontLabel?.text = "正文字体 · " + Fonts.label(Settings.editorFont())
    }

    // ───────────────────────── 笔记默认字号 ─────────────────────────

    private var sizeLabel: TextView? = null

    private fun sizeEntry(): TextView {
        val tv = entry("", R.attr.cInk) { sizeDialog() }
        sizeLabel = tv
        updateSizeLabel()
        return tv
    }

    private fun updateSizeLabel() {
        sizeLabel?.text = "笔记默认字号 · " + Settings.noteFontSize().toInt() + "sp"
    }

    private fun sizeDialog() {
        PageSpecDialogs.slider(
            this, "dialog.look.font_size", "笔记默认字号", "默认字号",
            desc = "只影响笔记正文的默认大小（12–24sp，默认 15sp）。单篇里用 A+/A- 局部调整不受影响。",
            min = 12, max = 24, value = Settings.noteFontSize().toInt().coerceIn(12, 24), unit = "sp",
            onValue = { v ->
                Settings.setNoteFontSize(v.toFloat())
                updateSizeLabel()
            },
            onConfirm = { updateSizeLabel() }
        )
    }

    // ───────────────────────── 正文笔画粗细 ─────────────────────────

    private var strokeLabel: TextView? = null

    private fun strokeEntry(): TextView {
        val tv = entry("", R.attr.cInk) { strokeDialog() }
        strokeLabel = tv
        updateStrokeLabel()
        return tv
    }

    private fun updateStrokeLabel() {
        strokeLabel?.text = "正文笔画粗细 · " + Settings.bodyStroke() + "%"
    }

    private fun strokeDialog() {
        PageSpecDialogs.slider(
            this, "dialog.look.font_stroke", "正文笔画粗细", "笔画粗细",
            desc = "0% = 字体原样；2–4% 有轻微重墨感；过高会糊住小字。",
            min = 0, max = 8, value = Settings.bodyStroke().coerceIn(0, 8), unit = "%",
            onValue = { v ->
                Settings.setBodyStroke(v)
                updateStrokeLabel()
            },
            onConfirm = { updateStrokeLabel() }
        )
    }

    // ───────────────────────── 备份与恢复 ─────────────────────────

    private fun backupSizeText(bytes: Long): String = when {
        bytes >= 1024L * 1024 * 1024 -> String.format(java.util.Locale.CHINA, "%.2f GB", bytes / 1024.0 / 1024.0 / 1024.0)
        bytes >= 1024L * 1024 -> String.format(java.util.Locale.CHINA, "%.1f MB", bytes / 1024.0 / 1024.0)
        else -> (bytes / 1024).toString() + " KB"
    }

    private fun backupDialog() {
        val autoCount = Backup.listAuto(this).size
        val autoSize = Backup.autoBackupTotalBytes(this)
        PageSpecDialogs.choice(
            this, "dialog.look.backup", "备份与恢复",
            listOf(
                "导出全部（zip 存到「下载」）",
                "导入备份（选择一个 zip）",
                "自动备份（最近 $autoCount 份 · ${backupSizeText(autoSize)}）",
                "立即创建一份自动备份（仅文本）",
                "清理存储（旧自动备份 + 无主媒体）",
                "查看运行日志"
            )
        ) { which ->
            when (which) {
                0 -> {
                    toast("正在打包…")
                    Thread {
                        try {
                            val where = Backup.exportAll(this)
                            runOnUiThread { toast("已导出：" + where) }
                        } catch (t: Throwable) {
                            Logs.e("LookActivity", t, "导出备份失败")
                            runOnUiThread { toast("导出失败：" + t.message) }
                        }
                    }.start()
                }
                1 -> pickZip.launch("*/*")
                2 -> autoBackupList()
                3 -> {
                    toast("正在备份（仅文本）…")
                    Thread {
                        val f = Backup.autoNow(this)
                        runOnUiThread {
                            toast(if (f != null) "已备份：" + f.name else "备份失败，请查看运行日志")
                        }
                    }.start()
                }
                4 -> {
                    PageSpecDialogs.confirm(
                        this, "dialog.look.cleanup_storage", "清理存储空间？",
                        message = "会删除：\n· 超过保留策略的旧自动备份（最新一份保留）\n· files/media 中没有任何笔记引用的图片/视频/音频\n不会删除当前笔记引用的媒体、壁纸或用户导出到下载的备份。",
                        confirmLabel = "清理"
                    ) {
                        toast("正在清理…")
                        Thread {
                            val freedBackup = Backup.cleanupAuto(this)
                            val media = Sweep.media(this)
                            val total = freedBackup + media.freedBytes
                            runOnUiThread {
                                if (media.skipped) {
                                    toast("旧备份释放 ${backupSizeText(freedBackup)}；无主媒体扫描因内容解析失败已安全跳过")
                                } else {
                                    toast("已释放约 ${backupSizeText(total)}（旧备份 ${backupSizeText(freedBackup)}，无主媒体 ${media.deletedCount} 个）")
                                }
                            }
                        }.start()
                    }
                }
                else -> startActivity(Intent(this, LogActivity::class.java))
            }
        }
    }

    /** 自动快照列表：点一份 → 确认恢复（只覆盖同 ID，不删除现有笔记） */
    private fun autoBackupList() {
        val files = Backup.listAuto(this)
        if (files.isEmpty()) {
            toast("还没有自动备份")
            return
        }
        val df = java.text.SimpleDateFormat("M月d日 HH:mm", java.util.Locale.CHINA)
        val labels = files.map { f ->
            val whenText = try {
                df.format(java.util.Date(f.lastModified()))
            } catch (t: Throwable) {
                f.name
            }
            whenText + " · " + backupSizeText(f.length())
        }
        PageSpecDialogs.choice(
            this, "dialog.look.autobackup", "自动备份",
            labels, cancelLabel = "关闭"
        ) { i ->
            if (i in files.indices) {
                val f = files[i]
                PageSpecDialogs.confirm(
                    this, "dialog.look.autobackup_restore", "恢复这份备份？",
                    message = "同 ID 笔记会被覆盖，其它笔记保留。\n" + f.name,
                    confirmLabel = "恢复"
                ) {
                    toast("正在恢复…")
                    Thread {
                        val n = Backup.importAuto(this, f)
                        runOnUiThread {
                            toast(if (n > 0) "已恢复 " + n + " 条笔记" else "恢复失败：备份可能已损坏")
                        }
                    }.start()
                }
            }
        }
    }
}

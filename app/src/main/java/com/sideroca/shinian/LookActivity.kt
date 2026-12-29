package com.sideroca.shinian

import android.content.Intent
import com.sideroca.shinian.ui.UiControlRuntime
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
    private lateinit var settingsRoot: LinearLayout
    private var settingsBgFollowBox: CheckBox? = null
    private var settingsBgCustomBox: CheckBox? = null
    private var settingsBgStatus: TextView? = null
    private var settingsBgRefreshing = false
    private var settingsBgRefresh: (() -> Unit)? = null
    private val pickSettingsWallpaper = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) importSettingsWallpaper(uri)
    }
    private val panelCropResult = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == RESULT_OK) {
            toast("操作面板壁纸已设置")
            settingsBgRefresh?.invoke()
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
            toast("已更新视频取景")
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
        applySettingsPageBackground()
        lookBar.rebuild()
        toast(if (kind == "video") "已设置视频壁纸（静音循环）" else "已设置动态图壁纸")
        if (kind == "video") {
            dynPageCropResult.launch(
                Intent(this, VideoCropActivity::class.java)
                    .putExtra("video", dest.absolutePath)
                    .putExtra("aspect", DynamicWall.windowAspect(this))
                    .putExtra("focusX", Settings.dynPageCropX(pageTarget))
                    .putExtra("focusY", Settings.dynPageCropY(pageTarget))
                    .putExtra("zoom", Settings.dynPageCropZ(pageTarget))
            )
        }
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
        pageActions.register("look.backup") { backupDialog(); true }
        pageActions.register("look.trash") { startActivity(Intent(this, TrashActivity::class.java)); true }
        pageActions.register("look.logs") { startActivity(Intent(this, LogActivity::class.java)); true }
        pageActions.register("look.custom_mode") { UiEditHost.startScope(this); true }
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

        fun lookCid(label: String): String {
            val slug = label.replace(Regex("[^A-Za-z0-9\\u4e00-\\u9fff]"), "").take(28)
            return if (slug.isBlank()) "" else "look.entry.$slug"
        }

        val slotCache = HashMap<String, View>()
        fun slotView(id: String): View? = when (id) {
            "look.lookbar" -> inner
            "look.settings_bg" -> slotCache.getOrPut(id) { settingsBgSection() }
            "look.wall_pan" -> slotCache.getOrPut(id) { wallPanSpeedEntry() }
            "look.home_ambient" -> slotCache.getOrPut(id) { homeAmbientEntry() }
            "look.audio_link" -> slotCache.getOrPut(id) { audioLinkEntry() }
            "look.font" -> slotCache.getOrPut(id) { fontEntry() }
            "look.size" -> slotCache.getOrPut(id) { sizeEntry() }
            "look.stroke" -> slotCache.getOrPut(id) { strokeEntry() }
            else -> null
        }

        val U = com.sideroca.shinian.core.ui
        val spec = U.UiPageSpec(
            pageId = "look",
            title = "外观",
            version = 1,
            root = U.UiNode.Column(
                children = listOf(
                    U.UiNode.Section(
                        title = "背景与声音",
                        collapsible = true,
                        defaultOpen = true,
                        children = listOf(
                            U.UiNode.NativeSlot(slotId = "look.lookbar"),
                            U.UiNode.NativeSlot(slotId = "look.settings_bg"),
                            U.UiNode.NativeSlot(slotId = "look.wall_pan"),
                            U.UiNode.NativeSlot(slotId = "look.home_ambient"),
                            U.UiNode.NativeSlot(slotId = "look.audio_link")
                        )
                    ),
                    U.UiNode.Section(
                        title = "主题与样式",
                        collapsible = true,
                        defaultOpen = true,
                        children = listOf(
                            U.UiNode.ActionRef(label = "配色主题 · 64 套", actionId = "look.theme", controlId = lookCid("配色主题 · 64 套")),
                            U.UiNode.ActionRef(label = "主题与 UI · 配色 / 各页面按钮 / 自定义", actionId = "look.theme_mix", controlId = lookCid("主题与 UI · 配色 / 各页面按钮 / 自定义")),
                            U.UiNode.ActionRef(label = "文件夹按钮 · 形状 / 大小 / 颜色", actionId = "look.folder_button", controlId = lookCid("文件夹按钮 · 形状 / 大小 / 颜色")),
                            U.UiNode.ActionRef(label = "自定义外观 · 光标 / 音效 / 黑洞配色 / 卡片翻转", actionId = "look.custom_style", controlId = lookCid("自定义外观 · 光标 / 音效 / 黑洞配色 / 卡片翻转")),
                            U.UiNode.NativeSlot(slotId = "look.font"),
                            U.UiNode.NativeSlot(slotId = "look.size"),
                            U.UiNode.NativeSlot(slotId = "look.stroke")
                        )
                    ),
                    U.UiNode.Section(
                        title = "数据与工具",
                        collapsible = true,
                        defaultOpen = true,
                        children = listOf(
                            U.UiNode.ActionRef(label = "备份与恢复", actionId = "look.backup", controlId = lookCid("备份与恢复")),
                            U.UiNode.ActionRef(label = "回收站", actionId = "look.trash", controlId = lookCid("回收站")),
                            U.UiNode.ActionRef(label = "运行日志 · 复制给 AI", actionId = "look.logs", controlId = lookCid("运行日志 · 复制给 AI"))
                        )
                    ),
                    U.UiNode.Section(
                        title = "界面与自定义模式",
                        collapsible = true,
                        defaultOpen = true,
                        children = listOf(
                            U.UiNode.ActionRef(label = "自定义模式 · 自由 UI 编辑（狙击镜）", actionId = "look.custom_mode", controlId = lookCid("自定义模式 · 自由 UI 编辑（狙击镜）")),
                            U.UiNode.ActionRef(label = "自定义模式 · 悬浮球", actionId = "look.ui_edit_ball", controlId = lookCid("自定义模式 · 悬浮球")),
                            U.UiNode.ActionRef(label = "布局方案", actionId = "look.layout_profiles", controlId = lookCid("布局方案")),
                            U.UiNode.ActionRef(label = "界面自定义数据 · 复制 JSON（发给 AI）", actionId = "look.ui_json_export", controlId = lookCid("界面自定义数据 · 复制 JSON（发给 AI）")),
                            U.UiNode.ActionRef(label = "界面自定义数据 · 导入 JSON", actionId = "look.ui_json_import", controlId = lookCid("界面自定义数据 · 导入 JSON")),
                            U.UiNode.ActionRef(label = "清空全部界面自定义", actionId = "look.ui_edit_clear", controlId = lookCid("清空全部界面自定义"), style = "danger"),
                            U.UiNode.ActionRef(label = "实验室 · 原型 / 效果预览", actionId = "look.lab", controlId = lookCid("实验室 · 原型 / 效果预览"))
                        )
                    )
                )
            )
        )
        val pageRenderer = com.sideroca.shinian.ui.UiPageSpecRenderer(
            this, pageActions,
            slotProvider = { id, _ -> slotView(id) }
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
        applySettingsPageBackground()
        settingsBgRefresh?.invoke()
        findViewById<View>(android.R.id.content)?.let { UiEdit.applyAll(it) }
        try {
            UiControlRuntime.migrateLegacySkinIfNeeded(this)
            UiControlRuntime.applyPage(this, findViewById(android.R.id.content), UiControlRuntime.LOOK_PAGE)
            com.sideroca.shinian.ui.UiHitOverlay.install(
                findViewById(android.R.id.content),
                UiControlRuntime.LOOK_PAGE,
                com.sideroca.shinian.core.ui.UiActionRegistry()
            )
        } catch (_: Throwable) {}
        try {
            root.post { UiControlRuntime.applyPage(this, findViewById(android.R.id.content), UiControlRuntime.LOOK_PAGE) }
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
        try { UiControlRuntime.applyPage(this, findViewById(android.R.id.content), UiControlRuntime.LOOK_PAGE) } catch (_: Throwable) {}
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
                settingsBgRefresh?.invoke()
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
                settingsBgRefresh?.invoke()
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
                    settingsBgRefresh?.invoke()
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
        AlertDialog.Builder(this)
            .setTitle("布局方案 · 独立于 64 配色")
            .setItems(items.toTypedArray()) { _, which ->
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
            .setNegativeButton("关闭", null)
            .show()
    }

    private fun newLayoutProfileDialog() {
        val input = EditText(this).apply {
            hint = "布局名称（如：AI主题·雪山）"
            isSingleLine = true
            setTextColor(Themes.color(this@LookActivity, R.attr.cInk))
            setHintTextColor(Themes.color(this@LookActivity, R.attr.cSub))
        }
        val wrap = LinearLayout(this).apply {
            setPadding(dp(20f), dp(10f), dp(20f), 0)
            addView(input, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ))
        }
        AlertDialog.Builder(this)
            .setTitle("新建布局方案")
            .setView(wrap)
            .setPositiveButton("创建") { _, _ ->
                val n = input.text.toString().trim()
                if (!Settings.addUiLayoutProfile(n)) {
                    toast("布局名不能为空/重复/超过24字")
                } else {
                    Settings.setUiLayoutProfile(n)
                    recreate()
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun confirmDeleteLayoutProfile(name: String) {
        AlertDialog.Builder(this)
            .setTitle("删除布局「$name」？")
            .setMessage("会删除这个布局方案下的所有界面自定义（位置/文字/透明度等），不影响默认布局与其它布局。")
            .setPositiveButton("删除") { _, _ ->
                UiEdit.removeProfile(this, name)
                Settings.deleteUiLayoutProfile(name)
                Settings.setUiLayoutProfile("默认")
                recreate()
            }
            .setNegativeButton("取消", null)
            .show()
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
        val input = EditText(this).apply {
            hint = "粘贴界面自定义 JSON"
            textSize = 11.5f
            setTextColor(Themes.color(this@LookActivity, R.attr.cInk))
            setHintTextColor(Themes.color(this@LookActivity, R.attr.cSub))
            minLines = 6
            maxLines = 12
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
            setTextIsSelectable(true)
        }
        // 如果剪贴板里已经有 JSON，自动填入
        try {
            val cm = getSystemService(android.content.ClipboardManager::class.java)
            val clip = cm.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString()?.trim()
            if (!clip.isNullOrEmpty() && clip.startsWith("{")) input.setText(clip)
        } catch (_: Throwable) {
        }
        val wrap = LinearLayout(this).apply {
            setPadding(dp(20f), dp(8f), dp(20f), 0)
            addView(input, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(180f)
            ))
        }
        AlertDialog.Builder(this)
            .setTitle("导入界面自定义 JSON")
            .setView(wrap)
            .setPositiveButton("导入") { _, _ ->
                val n = UiEdit.importJson(this, input.text.toString())
                if (n < 0) {
                    toast("导入失败：JSON 格式不对")
                } else {
                    toast("已导入 " + n + " 项界面自定义")
                    recreate()
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun confirmClearUiEdit() {
        AlertDialog.Builder(this)
            .setTitle("清空全部界面自定义？")
            .setMessage("会清除所有布局方案里的位置/文字/透明度/缩放/旋转/字号/字色/隐藏设置；不影响笔记数据与 64 配色。")
            .setPositiveButton("清空") { _, _ ->
                UiEdit.clearAll(this)
                toast("已清空界面自定义")
                recreate()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun updateHomeAmbientState() {
        if (pageId <= 0) return
        val cfg = AmbientAudioStore.loadKey(this, AmbientAudioStore.homeKey(pageId))
        val label = when {
            cfg.path.isBlank() -> "未设置"
            !File(cfg.path).exists() -> "文件缺失"
            !cfg.enabled -> "已暂停 · ${File(cfg.path).name}"
            else -> "播放中 · ${File(cfg.path).name}"
        }
        homeAmbientState?.text = "首页氛围音乐（当前页）· $label"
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

    private fun showHomeAmbientDialog() {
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
        val dlg = AlertDialog.Builder(this)
            .setTitle("首页氛围音乐（当前页）")
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("完成") { _, _ -> updateHomeAmbientState() }
            .create()
        dlg.setOnDismissListener {
            homeAmbientDialogRefresh = null
            updateHomeAmbientState()
        }
        homeAmbientDialogRefresh = { reload() }
        dlg.show()
    }

    private fun testDummyHomeAmbientEntryUnused() {}

    private fun updateAudioLinkSummary() {
        val p = HomeAudioLinkParams.fromJson(Settings.homeAudioLinkParamsJson())
        val hasImg = Settings.hasHomeAudioLinkImage(this)
        audioLinkSummary?.text = String.format(
            java.util.Locale.US, "线宽 %.1fdp · 光晕 %d%% · %s",
            p.widthDp, p.glowPct, if (hasImg) "自定义连线图片" else "默认银白细线"
        )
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

    private fun showAudioLinkDialog() {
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
        val dlg = AlertDialog.Builder(this)
            .setTitle("首页声音按钮连线")
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("完成") { _, _ -> updateAudioLinkSummary() }
            .create()
        dlg.setOnDismissListener {
            audioLinkDialogRefresh = null
            updateAudioLinkSummary()
        }
        audioLinkDialogRefresh = { syncUi(); updateAudioLinkSummary() }
        dlg.show()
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

    private fun updatePanSpeedLabel() {
        val v = Settings.wallPanSpeed()
        if (v <= 0) {
            panSpeedLabel?.text = "壁纸边缘平移 · 已关闭（点此调整）"
        } else {
            panSpeedLabel?.text = "壁纸边缘平移 · ${v}% · 边缘${Settings.wallPanEdgeDp()}dp · 长按${fmtSec(Settings.wallPanHoldMs())}s · 滑条${fmtSec(Settings.wallPanSliderMs())}s（点此调整）"
        }
    }

    private fun panSpeedDialog() {
        val ink = Themes.color(this, R.attr.cInk)
        val sub = Themes.color(this, R.attr.cSub)
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20f), dp(8f), dp(20f), dp(4f))
        }
        fun makeLabel(t: String): TextView = TextView(this).apply {
            text = t
            textSize = 12.5f
            setTextColor(ink)
        }
        fun makeSeek(maxV: Int, prog: Int): android.widget.SeekBar =
            android.widget.SeekBar(this).apply {
                max = maxV
                progress = prog
                setPadding(dp(2f), dp(2f), dp(2f), dp(2f))
            }

        // 速度
        val speed0 = Settings.wallPanSpeed()
        val speedLabel = makeLabel(if (speed0 <= 0) "平移速度：关闭" else "平移速度：$speed0%")
        val speedSeek = makeSeek(100, speed0)
        wrap.addView(speedLabel, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(4f) })
        wrap.addView(speedSeek)
        Ratchet.attach(speedSeek, 5, {
            val v = speedSeek.progress.coerceIn(0, 100)
            Settings.setWallPanSpeed(v)
            speedLabel.text = if (v <= 0) "平移速度：关闭" else "平移速度：$v%"
        })

        // 边缘区域大小 + 预览
        val edge0 = Settings.wallPanEdgeDp()
        val edgeLabel = makeLabel("")
        val preview = WallEdgePreviewView(this).apply { edgeDp = edge0 }
        wrap.addView(edgeLabel, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(10f) })
        wrap.addView(preview, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(150f)
        ).apply { topMargin = dp(4f) })
        val edgeSeek = makeSeek(120 - 12, edge0 - 12)
        wrap.addView(edgeSeek)
        fun updateEdgeUi() {
            val p = 12 + edgeSeek.progress.coerceIn(0, 108)
            Settings.setWallPanEdgeDp(p)
            preview.edgeDp = p
            preview.invalidate()
            val screenDp = resources.displayMetrics.widthPixels / resources.displayMetrics.density
            val pct = (p / screenDp * 100f).toInt()
            edgeLabel.text = "屏幕边缘触发区：左右各 ${p}dp（约占屏宽 ${pct}%）"
        }
        updateEdgeUi()
        Ratchet.attach(edgeSeek, 1, { updateEdgeUi() }) { updatePanSpeedLabel() }

        // 长按触发时间
        val hold0 = Settings.wallPanHoldMs()
        val holdLabel = makeLabel("长按触发时间：${fmtSec(hold0)} 秒")
        val holdSeek = makeSeek((4000 - 500) / 100, (hold0 - 500) / 100)
        wrap.addView(holdLabel, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(8f) })
        wrap.addView(holdSeek)
        Ratchet.attach(holdSeek, 1, {
            val ms = 500 + holdSeek.progress.coerceIn(0, 35) * 100
            Settings.setWallPanHoldMs(ms)
            holdLabel.text = "长按触发时间：${fmtSec(ms)} 秒"
        }) { updatePanSpeedLabel() }

        // 滑条/声音按钮停留时间：不限制在 0.5–6 秒，允许 0.1 秒、100 秒以上，直接输入秒数
        fun secText(ms: Int): String {
            val v = ms / 1000.0
            return if (kotlin.math.abs(v - v.toLong()) < 0.0001) v.toLong().toString() else String.format(java.util.Locale.CHINA, "%.2f", v)
        }
        val sliderLabel = makeLabel("滑条/声音按钮停留时间：${secText(Settings.wallPanSliderMs())} 秒")
        wrap.addView(sliderLabel, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(8f) })
        val sliderInput = EditText(this).apply {
            setText(secText(Settings.wallPanSliderMs()))
            hint = "秒数，如 0.1 / 0.8 / 1 / 100"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
            textSize = 14f
            setTextColor(Themes.color(this@LookActivity, R.attr.cInk))
            setHintTextColor(Themes.color(this@LookActivity, R.attr.cSub))
        }
        sliderInput.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                val sec = s?.toString()?.trim()?.toDoubleOrNull() ?: return
                if (sec < 0.0) return
                val ms = (sec * 1000.0).coerceAtMost(Int.MAX_VALUE.toDouble()).toInt()
                Settings.setWallPanSliderMs(ms)
                sliderLabel.text = "滑条/声音按钮停留时间：${secText(ms)} 秒"
                updatePanSpeedLabel()
            }
        })
        wrap.addView(sliderInput, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(4f) })
        wrap.addView(TextView(this).apply {
            text = "没有 6 秒上限：可输入 0.1 秒，也可输入 100 秒以上；填 0 表示立即消失。"
            textSize = 11.5f
            setTextColor(sub)
            setPadding(0, dp(4f), 0, 0)
        })

        wrap.addView(TextView(this).apply {
            text = "首页空白处单击屏幕：如果当前壁纸确实有横向可移动内容，底部会出现一条临时滑条，左右拖动可调整壁纸位置；有可见卡片视频时右侧同时出现声音按钮，点一下静音/恢复。滑条和声音按钮停留设定时间后自动消失。原边缘长按平移仍保留：按住屏幕左/右边缘达到触发时间后，壁纸会慢慢露出横图两侧。0 = 关闭边缘自动平移。"
            textSize = 11.5f
            setTextColor(sub)
            setPadding(0, dp(8f), 0, dp(4f))
        })
        AlertDialog.Builder(this)
            .setTitle("壁纸边缘平移 · 手感")
            .setView(ScrollView(this).apply { addView(wrap) })
            .setPositiveButton("完成") { _, _ -> updatePanSpeedLabel() }
            .setNegativeButton("取消", null)
            .create()
            .show()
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
        val options = values.map { Fonts.label(it) }.toTypedArray()
        val cur = values.indexOf(Settings.editorFont()).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle("正文字体（得意黑偏展示，正文短句更合适）")
            .setSingleChoiceItems(options, cur) { dlg, which ->
                Settings.setEditorFont(values[which])
                updateFontLabel()
                dlg.dismiss()
                toast("已切换：" + options[which])
            }
            .setNegativeButton("取消", null)
            .show()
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
        val minSp = 12
        val maxSp = 24
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22f), dp(10f), dp(22f), 0)
        }
        val label = TextView(this).apply {
            text = "默认字号：" + Settings.noteFontSize().toInt() + "sp"
            textSize = 14f
            setTextColor(Themes.color(this@LookActivity, R.attr.cInk))
        }
        val seek = android.widget.SeekBar(this).apply {
            max = maxSp - minSp
            progress = (Settings.noteFontSize().toInt() - minSp).coerceIn(0, maxSp - minSp)
        }
        wrap.addView(label)
        wrap.addView(seek)
        wrap.addView(TextView(this).apply {
            text = "只影响笔记正文的默认大小（12–24sp，默认 15sp）。单篇里用 A+/A- 局部调整不受影响。"
            textSize = 11.5f
            setTextColor(Themes.color(this@LookActivity, R.attr.cSub))
            setPadding(0, dp(2f), 0, 0)
        })
        Ratchet.attach(seek, 1, {
            val v = minSp + seek.progress.coerceIn(0, maxSp - minSp)
            Settings.setNoteFontSize(v.toFloat())
            label.text = "默认字号：" + v + "sp"
        }) {
            updateSizeLabel()
        }
        AlertDialog.Builder(this)
            .setTitle("笔记默认字号")
            .setView(wrap)
            .setPositiveButton("完成") { _, _ -> updateSizeLabel() }
            .setNegativeButton("取消", null)
            .create()
            .show()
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
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22f), dp(10f), dp(22f), 0)
        }
        val label = TextView(this).apply {
            text = "笔画粗细：" + Settings.bodyStroke() + "%"
            textSize = 14f
            setTextColor(Themes.color(this@LookActivity, R.attr.cInk))
        }
        val seek = android.widget.SeekBar(this).apply {
            max = 8
            progress = Settings.bodyStroke()
        }
        wrap.addView(label)
        wrap.addView(seek)
        wrap.addView(TextView(this).apply {
            text = "0% = 字体原样；2–4% 有轻微重墨感；过高会糊住小字。"
            textSize = 11.5f
            setTextColor(Themes.color(this@LookActivity, R.attr.cSub))
            setPadding(0, dp(2f), 0, 0)
        })
        Ratchet.attach(seek, 1, {
            val v = seek.progress.coerceIn(0, 8)
            Settings.setBodyStroke(v)
            label.text = "笔画粗细：" + v + "%"
        }) {
            updateStrokeLabel()
        }
        AlertDialog.Builder(this)
            .setTitle("正文笔画粗细")
            .setView(wrap)
            .setPositiveButton("完成") { _, _ -> updateStrokeLabel() }
            .setNegativeButton("取消", null)
            .create()
            .show()
    }

    // ───────────────────────── 备份与恢复 ─────────────────────────

    private fun backupDialog() {
        AlertDialog.Builder(this)
            .setTitle("备份与恢复")
            .setItems(
                arrayOf(
                    "导出全部（zip 存到「下载」）",
                    "导入备份（选择一个 zip）",
                    "自动备份（最近 " + Backup.listAuto(this).size + " 份）",
                    "立即创建一份自动备份",
                    "查看运行日志"
                )
            ) { _, which ->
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
                        toast("正在备份…")
                        Thread {
                            val f = Backup.autoNow(this)
                            runOnUiThread {
                                toast(if (f != null) "已备份：" + f.name else "备份失败，请查看运行日志")
                            }
                        }.start()
                    }
                    else -> startActivity(Intent(this, LogActivity::class.java))
                }
            }
            .setNegativeButton("取消", null)
            .show()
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
            whenText + " · " + (f.length() / 1024) + " KB"
        }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("自动备份")
            .setItems(labels) { _, i ->
                val f = files[i]
                AlertDialog.Builder(this)
                    .setTitle("恢复这份备份？")
                    .setMessage("同 ID 笔记会被覆盖，其它笔记保留。\n" + f.name)
                    .setPositiveButton("恢复") { _, _ ->
                        toast("正在恢复…")
                        Thread {
                            val n = Backup.importAuto(this, f)
                            runOnUiThread {
                                toast(if (n > 0) "已恢复 " + n + " 条笔记" else "恢复失败：备份可能已损坏")
                            }
                        }.start()
                    }
                    .setNegativeButton("取消", null)
                    .show()
            }
            .setNegativeButton("关闭", null)
            .show()
    }
}

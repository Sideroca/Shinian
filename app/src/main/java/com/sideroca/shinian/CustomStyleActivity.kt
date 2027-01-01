package com.sideroca.shinian

import com.sideroca.shinian.fx.BurnEffect
import com.sideroca.shinian.fx.BurnSound

import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.sideroca.shinian.ui.PageSpecDialogs
import java.util.Locale

/**
 * 自定义外观：光标样式 / 删除音效 / **黑洞配色**
 *
 * 黑洞配色是**先定色、后做效果** —— 这样等到真的写黑洞时，
 * 颜色已经是你挑好的，不用边做边猜（也符合夕汀规范里"先预览后定稿"那条）。
 */
class CustomStyleActivity : AppCompatActivity() {

    private val d by lazy { resources.displayMetrics.density }
    private fun dp(v: Float) = (v * d).toInt()

    private val bhSwatch = HashMap<String, View>()
    private val bhValue = HashMap<String, TextView>()
    private var bhStyleRefresh: (() -> Unit)? = null
    private var bhCustomState: TextView? = null
    private var burnState: TextView? = null
    private var videoSoundState: TextView? = null
    private var homeAudioState: TextView? = null
    private var fullscreenRotateState: TextView? = null

    private val pickFullscreenRotateIcon = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            try {
                val dest = Settings.fullscreenRotateIconFile(this)
                contentResolver.openInputStream(uri)?.use { ins ->
                    dest.outputStream().use { out -> ins.copyTo(out) }
                } ?: throw java.io.IOException("无法读取图片")
                Settings.setFullscreenRotateIconPath(dest.absolutePath)
                refreshFullscreenRotateState()
                Toast.makeText(this, "已应用全屏旋转按钮图片", Toast.LENGTH_SHORT).show()
            } catch (_: Throwable) {
                Toast.makeText(this, "图片读取失败", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private val pickVideoSoundIcon = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            try {
                val dest = Settings.videoSoundIconFile(this)
                contentResolver.openInputStream(uri)?.use { ins ->
                    dest.outputStream().use { out -> ins.copyTo(out) }
                } ?: throw java.io.IOException("无法读取图片")
                Settings.setVideoSoundIconPath(dest.absolutePath)
                updateVideoSoundState()
                Toast.makeText(this, "已应用自定义视频声音图标", Toast.LENGTH_SHORT).show()
            } catch (_: Throwable) {
                Toast.makeText(this, "图片读取失败", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private val pickHomeAudioIcon = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            try {
                val dest = Settings.homeAudioIconFile(this)
                contentResolver.openInputStream(uri)?.use { ins ->
                    dest.outputStream().use { out -> ins.copyTo(out) }
                } ?: throw java.io.IOException("无法读取图片")
                Settings.setHomeAudioIconPath(dest.absolutePath)
                Settings.setHomeAudioIconStyle("custom")
                updateHomeAudioState()
                Toast.makeText(this, "已应用自定义声音图标（支持动态图）", Toast.LENGTH_SHORT).show()
            } catch (_: Throwable) {
                Toast.makeText(this, "图片读取失败", Toast.LENGTH_SHORT).show()
            }
        }
    }

    /** 选一张图 → 1:1 圆形取景 → bh_custom.png（PNG 带透明羽化） */
    private val pickBhCircle = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) importBhOriginal(uri, circle = true)
    }
    private val pickBhOriginal = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) importBhOriginal(uri, circle = false)
    }
    private val bhCropResult = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == RESULT_OK) {
            Settings.setBhStyle("custom")
            bhStyleRefresh?.invoke()
            updateBhCustomState()
            Toast.makeText(this, "已应用自定义黑洞", Toast.LENGTH_SHORT).show()
        }
    }

    private val pickCursor = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            if (Cursors.saveImported(this, uri)) {
                Toast.makeText(this, "已应用自定义光标", Toast.LENGTH_SHORT).show()
                updateCursor()
            } else {
                Toast.makeText(this, "图片读取失败", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private var selectionHandleRefresh: (() -> Unit)? = null
    private var clickSoundRefresh: (() -> Unit)? = null
    private var clickSoundTarget: String? = null

    private val pickClickSound = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        val slot = clickSoundTarget
        clickSoundTarget = null
        if (uri == null || slot == null) return@registerForActivityResult
        val out = com.sideroca.shinian.ui.UiClickSound.importFile(this, slot, uri)
        if (out != null) {
            when (slot) {
                "global" -> Settings.setClickSoundPath(out.absolutePath)
                "tap" -> Settings.setBlankClickSoundPath(out.absolutePath)
                "cursor" -> Settings.setCursorClickSoundPath(out.absolutePath)
            }
            com.sideroca.shinian.ui.UiClickSound.reset()
            com.sideroca.shinian.ui.UiClickSound.warmUp(this)
            clickSoundRefresh?.invoke()
            Toast.makeText(this, "已应用点击音效", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(this, "音频读取失败（支持 mp3 / ogg / wav / m4a）", Toast.LENGTH_LONG).show()
        }
    }

    private val pickSelectionHandle = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            try {
                val dest = Settings.selectionHandleFile(this)
                contentResolver.openInputStream(uri)?.use { ins ->
                    dest.outputStream().use { out -> ins.copyTo(out) }
                } ?: throw java.io.IOException("无法读取图片")
                Settings.setSelectionHandlePath(dest.absolutePath)
                Settings.setSelectionHandleStyle("image")
                selectionHandleRefresh?.invoke()
                Toast.makeText(this, "已应用自定义选区手柄", Toast.LENGTH_SHORT).show()
            } catch (t: Throwable) {
                Logs.e("CustomStyleActivity", t, "导入选区手柄失败")
                Toast.makeText(this, "图片读取失败", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private val pickSound = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            if (BurnSound.saveImported(this, uri)) {
                Toast.makeText(this, "已应用自定义音效", Toast.LENGTH_SHORT).show()
                updateSound()
                BurnSound.play(this, true)
            } else {
                Toast.makeText(this, "音频读取失败（支持 mp3 / ogg / wav / m4a）", Toast.LENGTH_LONG).show()
            }
        }
    }

    private val pickBurnEffect = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            if (BurnEffect.saveImported(this, uri)) {
                Toast.makeText(this, "已应用自定义燃烧特效（GIF/动态图取首帧）", Toast.LENGTH_SHORT).show()
                updateBurnState()
                burnSectionRefresh?.invoke()
            } else {
                Toast.makeText(this, "无法解码这张图片；请换 PNG / JPG / WebP / GIF / APNG / BMP 等常见图片", Toast.LENGTH_LONG).show()
            }
        }
    }
    private var burnSectionRefresh: (() -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        Themes.applyTheme(this)
        super.onCreate(savedInstanceState)
        Settings.init(this)
        setContentView(R.layout.activity_custom_style)
        Settings.applyStatusBar(this, "page")
        findViewById<TextView>(R.id.tvBackCS).setOnClickListener { finish() }

        findViewById<TextView>(R.id.btnCursorImport).setOnClickListener { pickCursor.launch("image/*") }
        findViewById<TextView>(R.id.btnCursorTorch).setOnClickListener {
            Settings.setCursorStyle("torch")
            updateCursor()
        }
        findViewById<TextView>(R.id.btnCursorDefault).setOnClickListener {
            Settings.setCursorStyle("default")
            updateCursor()
        }
        // #2 光标策略：默认开启火把；可跟随系统（系统移除动画时退回系统默认光标）或关闭
        try {
            val btnRow = findViewById<View>(R.id.btnCursorDefault).parent as? ViewGroup
            val host = btnRow?.parent as? ViewGroup
            if (btnRow != null && host != null) {
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, dp(8f), 0, 0)
                }
                val cInk2 = Themes.color(this, R.attr.cInk)
                val cAccent2 = Themes.color(this, R.attr.cAccent)
                val chips = LinkedHashMap<String, TextView>()
                fun refresh() {
                    val cur = Settings.cursorPolicy()
                    for ((k, tv) in chips) {
                        val on = k == cur
                        tv.background = ContextCompat.getDrawable(this, if (on) R.drawable.bg_chip_on else R.drawable.bg_btn_line)
                        tv.setTextColor(if (on) cAccent2 else cInk2)
                    }
                }
                for ((k, label) in listOf("on" to "火把：开启（默认）", "system" to "跟随系统", "off" to "关闭")) {
                    val tv = TextView(this).apply {
                        text = label
                        textSize = 12.5f
                        gravity = Gravity.CENTER
                        setPadding(dp(10f), dp(8f), dp(10f), dp(8f))
                        isClickable = true
                        setOnClickListener { Settings.setCursorPolicy(k); refresh(); updateCursor() }
                    }
                    Touch.press(tv)
                    chips[k] = tv
                    row.addView(tv, LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { marginEnd = dp(6f) })
                }
                host.addView(row, host.indexOfChild(btnRow) + 1)
                refresh()
            }
        } catch (_: Throwable) {}
        findViewById<TextView>(R.id.btnSoundPreview).setOnClickListener { BurnSound.play(this, true) }
        findViewById<TextView>(R.id.btnSoundImport).setOnClickListener { pickSound.launch("audio/*") }
        findViewById<TextView>(R.id.btnSoundDefault).setOnClickListener {
            Settings.setBurnSound("default")
            updateSound()
            BurnSound.play(this, true)
        }
        updateCursor()
        updateSound()

        buildCardFlipSection(findViewById(R.id.csBody))
        buildBurnSection(findViewById(R.id.csBody))
        buildVideoSoundSection(findViewById(R.id.csBody))
        buildFullscreenRotateSection(findViewById(R.id.csBody))
        buildHomeAudioIconSection(findViewById(R.id.csBody))
        buildAmbientAutoPlaySection(findViewById(R.id.csBody))
        buildMediaTextGapSection(findViewById(R.id.csBody))
        buildFlowPanelBottomSection(findViewById(R.id.csBody))
        buildLineSpacingSection(findViewById(R.id.csBody))
        buildSelectionHandleSection(findViewById(R.id.csBody))
        buildClickSoundSection(findViewById(R.id.csBody))

        // 第三节：黑洞配色
        buildBlackHoleSection(findViewById(R.id.csBody))

        // 从设置搜索跳进来：滚动到对应设置区
        val query = intent.getStringExtra("settings_search_query").orEmpty()
        if (query.isNotBlank()) {
            val target = when {
                query.contains("燃烧") || query.contains("删除") || query.contains("文本删除") -> "文本删除特效"
                query.contains("光标") -> "编辑器光标"
                query.contains("手柄") -> "选区手柄"
                query.contains("点击音") || query.contains("点击声") || query.contains("音效") -> "点击音效"
                else -> ""
            }
            if (target.isNotEmpty()) {
                val body = findViewById<LinearLayout>(R.id.csBody)
                val scroll = body.parent as? android.widget.ScrollView
                if (scroll != null) {
                    body.postDelayed({
                        SettingsSearchUi.scrollToText(this, scroll, body, target)
                    }, 150L)
                }
            }
        }
    }

    // ───────────────────────── 首页卡片翻转惯性 ─────────────────────────

    private fun buildCardFlipSection(body: LinearLayout) {
        body.addView(sectionLabel("首页卡片翻转"))
        val cInk = Themes.color(this, R.attr.cInk)
        val cSub = Themes.color(this, R.attr.cSub)
        val cAccent = Themes.color(this, R.attr.cAccent)

        val switchRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8f), 0, dp(4f))
        }
        val chips = LinkedHashMap<Boolean, TextView>()
        fun refreshSwitch() {
            for ((enabled, tv) in chips) {
                val on = Settings.cardFlipInertia() == enabled
                tv.background = ContextCompat.getDrawable(
                    this,
                    if (on) R.drawable.bg_chip_on else R.drawable.bg_btn_line
                )
                tv.setTextColor(if (on) cAccent else cInk)
            }
        }
        listOf("开启 · 甩动惯性（默认）" to true, "关闭 · 旧吸附行为" to false).forEach { (label, enabled) ->
            val chip = TextView(this).apply {
                text = label
                textSize = 13f
                gravity = Gravity.CENTER
                setPadding(dp(14f), dp(9f), dp(14f), dp(9f))
                isClickable = true
                setOnClickListener {
                    Settings.setCardFlipInertia(enabled)
                    refreshSwitch()
                }
            }
            Touch.press(chip, 0.95f)
            chips[enabled] = chip
            switchRow.addView(
                chip,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp(8f) }
            )
        }
        body.addView(switchRow)
        refreshSwitch()

        val strengthLabel = TextView(this).apply {
            val v = Settings.cardFlipInertiaStrength()
            text = "惯性强度 / 灵敏度 · $v" + if (v == 0) "（等效关闭）" else ""
            textSize = 14f
            setTextColor(cInk)
            setPadding(0, dp(10f), 0, dp(2f))
        }
        body.addView(strengthLabel)
        val seek = android.widget.SeekBar(this).apply {
            max = 100
            progress = Settings.cardFlipInertiaStrength().coerceIn(0, 100)
            setPadding(dp(4f), dp(4f), dp(4f), dp(4f))
        }
        Ratchet.attach(seek, 5, {
            val v = seek.progress.coerceIn(0, 100)
            Settings.setCardFlipInertiaStrength(v)
            strengthLabel.text = "惯性强度 / 灵敏度 · $v" + if (v == 0) "（等效关闭）" else ""
        })
        body.addView(seek, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(2f) })

        body.addView(hint(
            "手指快速划过笔记卡片松手后，会沿当前翻转轴继续转：速度越快、强度越高，越容易连续翻过 180° 甚至多圈，再逐渐减速并吸附到最近的正/反面。\n" +
                "慢拖不受影响：仍由手指控制角度，松手只看是否拖过一半（0.5 阈值）。\n" +
                "关闭或强度调到 0 = 恢复旧行为，不会甩动多圈。\n" +
                "默认：开启 · 强度 50（中等）。设置即时生效，不需要重开 App。"
        ))
    }

    // ───────────────────────── 删除燃烧特效 ─────────────────────────

    private fun updateBurnState() {
        val style = Settings.burnEffectStyle()
        val f = BurnEffect.customFile(this)
        val s1 = when (style) {
            "cold" -> "冷焰"
            "crimson" -> "赤焰"
            "custom" -> if (f != null) "自定义贴图（${f.length() / 1024} KB）" else "自定义贴图（文件缺失，回退经典）"
            else -> "经典火焰"
        }
        val ms = Settings.burnEffectDurationMs()
        burnState?.text = "当前：$s1 · 媒体/折叠燃烧 ${String.format(Locale.US, "%.2f", ms / 1000f)} 秒"
    }

    private fun buildBurnSection(body: LinearLayout) {
        body.addView(sectionLabel("文本删除特效"))
        val cInk = Themes.color(this, R.attr.cInk)
        val cAccent = Themes.color(this, R.attr.cAccent)

        // #2 燃烧特效/音效策略：默认开启；可切换“跟随系统”（系统移除动画/系统音效开关）或关闭
        fun addPolicyRow(title: String, opts: List<Pair<String, String>>, get: () -> String, set: (String) -> Unit) {
            body.addView(TextView(this).apply {
                text = title
                textSize = 13f
                setTextColor(cInk)
                setPadding(0, dp(8f), 0, dp(2f))
            })
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            val chips = LinkedHashMap<String, TextView>()
            fun refresh() {
                val cur = get()
                for ((k, tv) in chips) {
                    val on = k == cur
                    tv.background = ContextCompat.getDrawable(this, if (on) R.drawable.bg_chip_on else R.drawable.bg_btn_line)
                    tv.setTextColor(if (on) cAccent else cInk)
                }
            }
            for ((k, label) in opts) {
                val tv = TextView(this).apply {
                    text = label
                    textSize = 12.5f
                    gravity = Gravity.CENTER
                    setPadding(dp(10f), dp(8f), dp(10f), dp(8f))
                    isClickable = true
                    setOnClickListener { set(k); refresh() }
                }
                Touch.press(tv)
                chips[k] = tv
                row.addView(tv, LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp(6f) })
            }
            body.addView(row)
            refresh()
        }
        val policyOpts = listOf("on" to "开启（默认）", "system" to "跟随系统", "off" to "关闭")
        addPolicyRow("燃烧特效", policyOpts, { Settings.burnEffectPolicy() }, { Settings.setBurnEffectPolicy(it) })
        addPolicyRow("燃烧音效", policyOpts, { Settings.burnSoundPolicy() }, { Settings.setBurnSoundPolicy(it) })

        val styleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8f), 0, dp(4f))
        }
        val styleMap = LinkedHashMap<String, TextView>()
        fun refreshChips() {
            val cur = Settings.burnEffectStyle()
            for ((key, tv) in styleMap) {
                val on = key == cur
                tv.background = ContextCompat.getDrawable(this, if (on) R.drawable.bg_chip_on else R.drawable.bg_btn_line)
                tv.setTextColor(if (on) cAccent else cInk)
            }
        }
        val styles = listOf(
            "classic" to "经典",
            "cold" to "冷焰",
            "crimson" to "赤焰",
            "custom" to "自定义贴图"
        )
        for ((key, label) in styles) {
            val chip = TextView(this).apply {
                text = label
                textSize = 12.5f
                gravity = Gravity.CENTER
                setPadding(dp(10f), dp(8f), dp(10f), dp(8f))
                isClickable = true
                setOnClickListener {
                    if (key == "custom" && BurnEffect.customFile(this@CustomStyleActivity) == null) {
                        pickBurnEffect.launch("image/*")
                    } else {
                        Settings.setBurnEffectStyle(key)
                        refreshChips()
                        updateBurnState()
                    }
                }
            }
            Touch.press(chip)
            styleMap[key] = chip
            styleRow.addView(chip, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(6f) })
        }
        body.addView(styleRow)
        refreshChips()

        val durLabel = TextView(this).apply {
            val ms = Settings.burnEffectDurationMs()
            text = "媒体/折叠燃烧时长 · ${String.format(Locale.US, "%.2f", ms / 1000f)} 秒"
            textSize = 14f
            setTextColor(cInk)
            setPadding(0, dp(10f), 0, dp(2f))
        }
        body.addView(durLabel)
        val durSeek = android.widget.SeekBar(this).apply {
            max = 44 // 600..5000 step 100
            progress = ((Settings.burnEffectDurationMs() - 600) / 100).coerceIn(0, 44)
            setPadding(dp(4f), dp(4f), dp(4f), dp(4f))
        }
        Ratchet.attach(durSeek, 1, {
            val ms = 600 + durSeek.progress * 100
            Settings.setBurnEffectDurationMs(ms)
            durLabel.text = "媒体/折叠燃烧时长 · ${String.format(Locale.US, "%.2f", ms / 1000f)} 秒"
            updateBurnState()
        })
        body.addView(durSeek, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(6f), 0, 0)
        }
        fun btn(label: String, run: () -> Unit): TextView = TextView(this).apply {
            text = label
            textSize = 13f
            setTextColor(cInk)
            setPadding(dp(12f), dp(8f), dp(12f), dp(8f))
            background = ContextCompat.getDrawable(this@CustomStyleActivity, R.drawable.bg_btn_line)
            setOnClickListener { run() }
        }
        row.addView(btn("导入自定义特效…") { pickBurnEffect.launch("image/*") })
        row.addView(btn("恢复默认") {
            Settings.setBurnEffectStyle("classic")
            Settings.setBurnEffectDurationMs(2000)
            durSeek.progress = 14
            durLabel.text = "媒体/折叠燃烧时长 · 2.00 秒"
            refreshChips()
            updateBurnState()
            Toast.makeText(this, "已恢复经典燃烧 · 2 秒", Toast.LENGTH_SHORT).show()
        }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { marginStart = dp(8f) })

        body.addView(row)
        burnState = TextView(this).apply {
            textSize = 11.5f
            setTextColor(Themes.color(this@CustomStyleActivity, R.attr.cSub))
            setPadding(0, dp(8f), 0, 0)
        }
        body.addView(burnState)
        burnSectionRefresh = { refreshChips(); updateBurnState() }
        updateBurnState()

        body.addView(hint(
            "适用范围：删除图片 / 视频 / 动态图 / 折叠气泡 / 公式时，保留原画面并让火焰从下往上烧掉；删除文字仍用字身燃烧。\n" +
                "默认媒体/折叠燃烧 2.00 秒，可调 0.60–5.00 秒。\n\n" +
                "自定义燃烧特效 · 导入标准（尽量宽泛）：\n" +
                "• 支持 PNG / JPG / WebP / GIF / APNG / BMP / HEIF 等系统能解码的常见图片，文件 ≤ 32MB；解码失败才拒绝。\n" +
                "• 建议透明背景、正方形（256×256 / 512×512 最省心），主体居中、四周留透明边；不强制尺寸/颜色/帧数。\n" +
                "• GIF / 动态 WebP / APNG 当前取第一帧作为火焰/火星粒子贴图；以后会支持动态图与 MP4/WebM 视频特效（黑洞现在支持导入图片，以后也可以做视频/动态图黑洞）。\n" +
                "• 自定义贴图用于燃烧线、火焰舌和火星；文字字身颜色仍按当前特效色系走。"
        ))
    }

    // ───────────────────────── 光标 ─────────────────────────

    private fun updateCursor() {
        val big = findViewById<ImageView>(R.id.ivCursor)
        val d = Cursors.previewDrawable(this)
        big.setImageDrawable(d)
        big.alpha = if (d == null) 0.25f else 1f
        val base = when (Settings.cursorStyle()) {
            "custom" ->
                if (Cursors.customFile(this).exists()) "当前：自定义（导入图片）"
                else "当前：自定义图片缺失，已回退系统默认"
            "torch" -> "当前：火把（内置）"
            else -> "当前：系统默认"
        }
        // Android 9 及以下不支持 setTextCursorDrawable：如实说明，别让用户以为设置没生效
        findViewById<TextView>(R.id.tvCursorState).text =
            if (android.os.Build.VERSION.SDK_INT < 29) base + "（本机系统版本过低，自定义光标不生效）"
            else base
    }

    private fun buildSelectionHandleSection(body: LinearLayout) {
        body.addView(sectionLabel("选区手柄"))
        val state = TextView(this).apply {
            textSize = 13f
            setTextColor(Themes.color(this@CustomStyleActivity, R.attr.cInk))
            setPadding(0, dp(6f), 0, dp(4f))
        }
        body.addView(state)
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val items = listOf(
            "bar" to "竖条",
            "circle" to "圆点",
            "teardrop" to "水滴",
            "image" to "自定义图片"
        )
        fun refresh() {
            val cur = Settings.selectionHandleStyle()
            val f = Settings.selectionHandleFile(this)
            state.text = when (cur) {
                "image" -> if (f.exists() && f.length() > 0) "当前：自定义图片" else "当前：自定义图片缺失，已回退竖条"
                "circle" -> "当前：圆点"
                "teardrop" -> "当前：水滴"
                "bar" -> "当前：竖条（默认）"
                else -> "当前：竖条（默认）"
            }
        }
        for ((key, label) in items) {
            row.addView(
                com.sideroca.shinian.editor.ui.EditorUiKit.chip(
                    this, label, selected = Settings.selectionHandleStyle() == key
                ) {
                    Settings.setSelectionHandleStyle(key)
                    if (key == "image" && !Settings.selectionHandleFile(this).exists()) {
                        pickSelectionHandle.launch("image/*")
                    }
                    refresh()
                    Toast.makeText(this, "选区手柄：$label", Toast.LENGTH_SHORT).show()
                },
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp(6f) }
            )
        }
        body.addView(row)
        body.addView(
            com.sideroca.shinian.editor.ui.EditorUiKit.actionButton(this, "导入手柄图片…") {
                pickSelectionHandle.launch("image/*")
            },
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6f) }
        )
        body.addView(hint("长按选字后两端出现的手柄。默认简洁竖条，可选圆点/水滴，或导入一张 PNG/WebP 图片（透明背景最好）；命中范围仍是 26dp 以上，不受图片大小影响。"))
        selectionHandleRefresh = { refresh() }
        refresh()
    }

    private fun updateSound() {
        findViewById<TextView>(R.id.tvSoundState).text = when {
            Settings.burnSound() == "custom" && BurnSound.customFile(this) != null -> "当前：自定义（导入音频）"
            Settings.burnSound() == "custom" -> "当前：自定义文件缺失，已回退内置"
            else -> "当前：内置 · 篝火噼啪"
        }
    }

    // ───────────────────────── 点击音效 ─────────────────────────

    private fun clickSoundName(path: String): String =
        if (path.isBlank()) "默认短音" else java.io.File(path).name

    private fun buildClickSoundSection(body: LinearLayout) {
        body.addView(sectionLabel("点击音效"))
        val cInk = Themes.color(this, R.attr.cInk)
        val cSub = Themes.color(this, R.attr.cSub)
        val cAccent = Themes.color(this, R.attr.cAccent)
        val state = TextView(this).apply {
            textSize = 12.5f
            setTextColor(cInk)
            setPadding(0, dp(4f), 0, dp(2f))
        }
        fun refreshClickSoundState() {
            val on = Settings.clickSoundEnabled()
            state.text = if (!on) "当前：点击音已关闭" else
                "全局：${clickSoundName(Settings.clickSoundPath())} · 空白：${clickSoundName(Settings.blankClickSoundPath())} · 光标：${clickSoundName(Settings.cursorClickSoundPath())}"
            state.setTextColor(if (on) cSub else cAccent)
        }
        val master = android.widget.Switch(this).apply {
            text = "点击屏幕/按钮时播放音效（总开关）"
            textSize = 14f
            setTextColor(cInk)
            isChecked = Settings.clickSoundEnabled()
            setOnCheckedChangeListener { _, checked ->
                Settings.setClickSoundEnabled(checked)
                refreshClickSoundState()
            }
        }
        body.addView(master)

        fun btn(label: String, run: () -> Unit): TextView = TextView(this).apply {
            text = label
            textSize = 12.5f
            gravity = Gravity.CENTER
            setTextColor(cInk)
            setPadding(dp(10f), dp(8f), dp(10f), dp(8f))
            background = ContextCompat.getDrawable(this@CustomStyleActivity, R.drawable.bg_btn_line)
            isClickable = true
            setOnClickListener { run() }
        }

        val row1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8f), 0, 0)
        }
        row1.addView(btn("选择全局点击音…") {
            clickSoundTarget = "global"
            pickClickSound.launch("audio/*")
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row1.addView(btn("试听") {
            com.sideroca.shinian.ui.UiClickSound.play(this@CustomStyleActivity, Settings.clickSoundPath())
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(6f) })
        row1.addView(btn("恢复默认") {
            Settings.setClickSoundPath("")
            com.sideroca.shinian.ui.UiClickSound.reset()
            com.sideroca.shinian.ui.UiClickSound.warmUp(this@CustomStyleActivity)
            refreshClickSoundState()
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(6f) })
        body.addView(row1)

        val row2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(6f), 0, 0)
        }
        row2.addView(btn("选择空白点击音…") {
            clickSoundTarget = "tap"
            pickClickSound.launch("audio/*")
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row2.addView(btn("试听") {
            com.sideroca.shinian.ui.UiClickSound.play(
                this@CustomStyleActivity,
                Settings.blankClickSoundPath().ifBlank { Settings.clickSoundPath() }
            )
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(6f) })
        row2.addView(btn("跟随全局") {
            Settings.setBlankClickSoundPath("")
            com.sideroca.shinian.ui.UiClickSound.reset()
            com.sideroca.shinian.ui.UiClickSound.warmUp(this@CustomStyleActivity)
            refreshClickSoundState()
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(6f) })
        body.addView(row2)

        val row3 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(6f), 0, 0)
        }
        row3.addView(btn("选择光标点击音…") {
            clickSoundTarget = "cursor"
            pickClickSound.launch("audio/*")
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row3.addView(btn("试听") {
            com.sideroca.shinian.ui.UiClickSound.play(
                this@CustomStyleActivity,
                Settings.cursorClickSoundPath().ifBlank {
                    Settings.blankClickSoundPath().ifBlank { Settings.clickSoundPath() }
                }
            )
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(6f) })
        row3.addView(btn("跟随空白") {
            Settings.setCursorClickSoundPath("")
            com.sideroca.shinian.ui.UiClickSound.reset()
            com.sideroca.shinian.ui.UiClickSound.warmUp(this@CustomStyleActivity)
            refreshClickSoundState()
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(6f) })
        body.addView(row3)

        val volLabel = TextView(this).apply {
            textSize = 13f
            setTextColor(cInk)
            setPadding(0, dp(8f), 0, 0)
        }
        val volBar = android.widget.SeekBar(this).apply {
            max = 100
            progress = Settings.clickSoundVolumePct()
            setPadding(dp(4f), dp(4f), dp(4f), dp(4f))
        }
        volBar.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: android.widget.SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                Settings.setClickSoundVolumePct(progress)
                volLabel.text = "点击音音量 · $progress%"
            }
            override fun onStartTrackingTouch(sb: android.widget.SeekBar?) {}
            override fun onStopTrackingTouch(sb: android.widget.SeekBar?) {}
        })
        volLabel.text = "点击音音量 · ${Settings.clickSoundVolumePct()}%"
        body.addView(volLabel)
        body.addView(volBar, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))
        body.addView(state)
        clickSoundRefresh = { refreshClickSoundState() }
        refreshClickSoundState()
        body.addView(hint(
            "默认使用内置短音（首次加载前用系统点击音兜底）；可分别给全局按钮、空白区域、编辑器光标指定自定义音效。\n" +
                "只对真正点击生效：滚动、拖动、滑条拖动、双指、长按不会连续误响；一次点击只响一次。\n" +
                "单个按钮的专属音效：自定义主题 → 逐控件编辑 → 选中控件 → 「按钮点击音」。"
        ))
    }

    // ───────────────────────── 黑洞配色 ─────────────────────────

    private fun bhCustomFile() = java.io.File(filesDir, "bh_custom.png")
    private fun bhOriginalFile() = java.io.File(filesDir, "bh_custom_orig.png")

    private fun importBhOriginal(uri: Uri, circle: Boolean) {
        try {
            val orig = bhOriginalFile()
            contentResolver.openInputStream(uri)?.use { input ->
                orig.outputStream().use { out -> input.copyTo(out) }
            } ?: throw IllegalStateException("无法读取图片")
            if (circle) {
                // 非破坏性：原图保留在 bh_custom_orig，之后可以重新取景
                bhCropResult.launch(
                    android.content.Intent(this, CropActivity::class.java)
                        .putExtra("src", orig.absolutePath)
                        .putExtra("target", "bh")
                        .putExtra("shape", "circle")
                        .putExtra("outPath", bhCustomFile().absolutePath)
                        .putExtra("deleteSrc", false)
                )
            } else {
                // 不裁切：直接用原图；若原图不是正方形，显示时会按正方形拉伸
                orig.copyTo(bhCustomFile(), overwrite = true)
                Settings.setBhStyle("custom")
                bhStyleRefresh?.invoke()
                updateBhCustomState()
                Toast.makeText(this, "已应用原图（未裁切）", Toast.LENGTH_SHORT).show()
            }
        } catch (t: Throwable) {
            Logs.e("CustomStyleActivity", t, "导入自定义黑洞失败")
            Toast.makeText(this, "图片读取失败", Toast.LENGTH_SHORT).show()
        }
    }

    private fun updateBhCustomState() {
        val tv = bhCustomState ?: return
        val f = bhCustomFile()
        tv.text = when {
            Settings.bhStyle() != "custom" -> "当前：内置样式（想用自己的图，点下面的导入）"
            f.exists() && f.length() > 200 -> "当前：自定义图片 · " + (f.length() / 1024) + " KB"
            else -> "当前：自定义文件缺失，已回退星环"
        }
    }

    /** 点“自定义图片”但还没有图时：直接让用户选导入方式，保证这一点有反馈 */
    private fun chooseCustomBhImage() {
        PageSpecDialogs.choice(
            this, "dialog.custom_style.bh_image", "自定义黑洞图片",
            listOf("圆形截取并导入", "原图不裁切")
        ) { which ->
            if (which == 0) pickBhCircle.launch("image/*") else pickBhOriginal.launch("image/*")
        }
    }

    private fun buildBlackHoleSection(body: LinearLayout) {
        body.addView(sectionLabel("主页黑洞"))

        // 主页黑洞开关：显示 / 关闭（完全隐藏）
        val showRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8f), 0, dp(4f))
        }
        val showChips = LinkedHashMap<Boolean, TextView>()
        fun refreshShow() {
            for ((hidden, tv) in showChips) {
                val on = Settings.bhHidden() == hidden
                tv.background = ContextCompat.getDrawable(
                    this@CustomStyleActivity,
                    if (on) R.drawable.bg_chip_on else R.drawable.bg_btn_line
                )
                tv.setTextColor(
                    Themes.color(this@CustomStyleActivity, if (on) R.attr.cAccent else R.attr.cInk)
                )
            }
        }
        listOf("显示（默认）" to false, "关闭 · 完全隐藏" to true).forEach { (label, hidden) ->
            val chip = TextView(this).apply {
                text = label
                textSize = 13f
                gravity = Gravity.CENTER
                setPadding(dp(16f), dp(9f), dp(16f), dp(9f))
                isClickable = true
                setOnClickListener {
                    Settings.setBhHidden(hidden)
                    refreshShow()
                }
            }
            Touch.press(chip, 0.95f)
            showChips[hidden] = chip
            showRow.addView(
                chip,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp(8f) }
            )
        }
        body.addView(showRow)
        refreshShow()
        body.addView(hint(
            "关闭后首页完全不显示黑洞，也不能把笔记 / 文件夹拖进黑洞删除。\n" +
                "编辑器里的黑洞预览不受影响。"
        ))

        // 隐藏状态下长按拖拽时，临时黑洞的起始位置（相对底部居中的偏移，可左右/上下调）
        val tempXLabel = TextView(this).apply {
            text = "隐藏时临时黑洞 · 左右 " + Settings.bhHiddenOffsetXDp() + "dp（负数偏左 / 正数偏右）"
            textSize = 14f
            setTextColor(Themes.color(this@CustomStyleActivity, R.attr.cInk))
            setPadding(0, dp(12f), 0, dp(2f))
        }
        body.addView(tempXLabel)
        val tempXBar = android.widget.SeekBar(this).apply {
            max = 400
            progress = (Settings.bhHiddenOffsetXDp() + 200).coerceIn(0, 400)
            setPadding(dp(4f), dp(4f), dp(4f), dp(4f))
        }
        Ratchet.attach(tempXBar, 1, {
            val v = tempXBar.progress - 200
            tempXLabel.text = "隐藏时临时黑洞 · 左右 " + v + "dp（负数偏左 / 正数偏右）"
            Settings.setBhHiddenOffsetXDp(v)
        })
        body.addView(tempXBar, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ))
        val tempYLabel = TextView(this).apply {
            text = "隐藏时临时黑洞 · 上下 " + Settings.bhHiddenOffsetYDp() + "dp（负数上移，默认 -80dp）"
            textSize = 14f
            setTextColor(Themes.color(this@CustomStyleActivity, R.attr.cInk))
            setPadding(0, dp(8f), 0, dp(2f))
        }
        body.addView(tempYLabel)
        val tempYBar = android.widget.SeekBar(this).apply {
            max = 500
            progress = (Settings.bhHiddenOffsetYDp() + 400).coerceIn(0, 500)
            setPadding(dp(4f), dp(4f), dp(4f), dp(4f))
        }
        Ratchet.attach(tempYBar, 4, {
            val v = tempYBar.progress - 400
            tempYLabel.text = "隐藏时临时黑洞 · 上下 " + v + "dp（负数上移，默认 -80dp）"
            Settings.setBhHiddenOffsetYDp(v)
        })
        body.addView(tempYBar, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ))
        body.addView(hint(
            "这两个滑条只控制「黑洞已隐藏、长按开始删除拖拽」时临时冒出的黑洞起始位置。\n" +
                "默认比原来底部位置高 80dp；左右 -200~200dp，上下 -400~100dp，松手后会按位置限制在屏幕内。"
        ))

        body.addView(sectionLabel("黑洞样式"))

        // 三枚样式芯片按 2 + 1 两行摆放：原来的单行会被挤到“自定义图片”折成两行
        val styleWrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8f), 0, dp(4f))
        }
        val styleChips = LinkedHashMap<String, TextView>()
        fun refreshStyle() {
            for ((id, tv) in styleChips) {
                val on = Settings.bhStyle() == id
                tv.background = ContextCompat.getDrawable(
                    this@CustomStyleActivity,
                    if (on) R.drawable.bg_chip_on else R.drawable.bg_btn_line
                )
                tv.setTextColor(
                    Themes.color(this@CustomStyleActivity, if (on) R.attr.cAccent else R.attr.cInk)
                )
            }
        }
        listOf(
            "星环 · 蓝色星尘" to "cosmic",
            "莲华 · 水彩莲花" to "lotus",
            "自定义图片" to "custom"
        ).chunked(2).forEach { chunk ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, 0, 0, dp(6f))
            }
            chunk.forEach { (label, id) ->
                val chip = TextView(this).apply {
                    text = label
                    textSize = 12.5f
                    gravity = Gravity.CENTER
                    isSingleLine = true
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    setPadding(dp(14f), dp(9f), dp(14f), dp(9f))
                    isClickable = true
                    setOnClickListener {
                        if (id == "custom") {
                            val f = bhCustomFile()
                            if (f.exists() && f.length() > 200) {
                                Settings.setBhStyle("custom")
                                refreshStyle()
                                updateBhCustomState()
                                Toast.makeText(this@CustomStyleActivity, "已应用自定义黑洞", Toast.LENGTH_SHORT).show()
                            } else {
                                // 没有自定义图时点“自定义图片”= 直接进入选图流程，而不是静默改成不可见状态
                                chooseCustomBhImage()
                            }
                        } else {
                            Settings.setBhStyle(id)
                            refreshStyle()
                        }
                    }
                }
                Touch.press(chip, 0.95f)
                styleChips[id] = chip
                row.addView(
                    chip,
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { marginEnd = dp(8f) }
                )
            }
            styleWrap.addView(row)
        }
        body.addView(styleWrap)
        bhStyleRefresh = { refreshStyle() }
        refreshStyle()
        body.addView(hint(
            "只换外观，不影响笔记内容。\n" +
                "星环：深色底上有蓝色星尘光环，会慢慢转，默认。\n" +
                "莲华：水彩莲花，中心没有黑核，不旋转；适合浅色纸。\n" +
                "自定义：用你自己的图片。圆形截取会做透明羽化，不会露出方形底图。"
        ))
        bhCustomState = TextView(this).apply {
            textSize = 12f
            setTextColor(Themes.color(this@CustomStyleActivity, R.attr.cSub))
            setPadding(0, dp(8f), 0, dp(2f))
        }
        body.addView(bhCustomState)
        val customRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(2f), 0, dp(2f))
        }
        fun customButton(label: String, run: () -> Unit): TextView {
            val b = TextView(this).apply {
                text = label
                textSize = 12f
                gravity = Gravity.CENTER
                isSingleLine = true
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(dp(8f), dp(9f), dp(8f), dp(9f))
                setTextColor(Themes.color(this@CustomStyleActivity, R.attr.cInk))
                background = ContextCompat.getDrawable(this@CustomStyleActivity, R.drawable.bg_btn_line)
                isClickable = true
                setOnClickListener { run() }
            }
            Touch.press(b, 0.95f)
            return b
        }
        customRow.addView(
            customButton("圆形截取并导入") { pickBhCircle.launch("image/*") },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6f) }
        )
        customRow.addView(
            customButton("原图不裁切") { pickBhOriginal.launch("image/*") },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        body.addView(customRow)
        body.addView(customButton("恢复内置黑洞（星环）") {
            Settings.setBhStyle("cosmic")
            bhStyleRefresh?.invoke()
            updateBhCustomState()
        }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(6f) })
        updateBhCustomState()

        body.addView(sectionLabel("黑洞大小 / 拖动时的效果"))

        // 方向：外扩 / 内拉
        val modeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8f), 0, dp(4f))
        }
        val modeChips = LinkedHashMap<Int, TextView>()
        fun refreshMode() {
            for ((m, tv) in modeChips) {
                val on = Settings.bhLensMode() == m
                tv.background = ContextCompat.getDrawable(
                    this@CustomStyleActivity,
                    if (on) R.drawable.bg_chip_on else R.drawable.bg_btn_line
                )
                tv.setTextColor(
                    Themes.color(this@CustomStyleActivity, if (on) R.attr.cAccent else R.attr.cInk)
                )
            }
        }
        listOf("向外推开 · 凸透镜" to 0, "向内吸引 · 漩涡" to 1).forEach { (label, mode) ->
            val chip = TextView(this).apply {
                text = label
                textSize = 13f
                gravity = Gravity.CENTER
                setPadding(dp(16f), dp(9f), dp(16f), dp(9f))
                isClickable = true
                setOnClickListener {
                    Settings.setBhLensMode(mode)
                    refreshMode()
                }
            }
            Touch.press(chip, 0.95f)
            modeChips[mode] = chip
            modeRow.addView(
                chip,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp(8f) }
            )
        }
        body.addView(modeRow)
        refreshMode()

        // 影响范围滑条：只改透镜半径，不改洞本身大小
        val scaleLabel = TextView(this).apply {
            text = "影响范围 ×" + String.format(Locale.CHINA, "%.2f", Settings.bhLensScale())
            textSize = 14f
            setTextColor(Themes.color(this@CustomStyleActivity, R.attr.cInk))
            setPadding(0, dp(10f), 0, dp(2f))
        }
        body.addView(scaleLabel)
        val sb = android.widget.SeekBar(this).apply {
            max = 20
            progress = Math.round((Settings.bhLensScale() - 0.5f) / 0.05f).coerceIn(0, 20)
            setPadding(dp(4f), dp(4f), dp(4f), dp(4f))
        }
        Ratchet.attach(sb, 1, {
            val v = 0.5f + sb.progress * 0.05f
            scaleLabel.text = "影响范围 ×" + String.format(Locale.CHINA, "%.2f", v)
            Settings.setBhLensScale(v)
        })
        body.addView(
            sb,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(2f) }
        )
        body.addView(hint(
            "拖动黑洞时，周围文字怎么弯：\n" +
                "向外推开 = 文字被洞推远（像凸透镜）；向内吸引 = 文字朝洞心收（像漩涡）。\n" +
                "影响范围 = 半径多大；下面还有影响强度 = 同一半径内力度多大。"
        ))

        // 黑洞大小：只改核半径，不改影响范围
        val sizeLabel = TextView(this).apply {
            text = "首页黑洞大小 · 核半径 " + String.format(Locale.CHINA, "%.1f", Settings.bhSizePct()) + "% 屏高"
            textSize = 14f
            setTextColor(Themes.color(this@CustomStyleActivity, R.attr.cInk))
            setPadding(0, dp(14f), 0, dp(2f))
        }
        body.addView(sizeLabel)
        val sizeBar = android.widget.SeekBar(this).apply {
            max = 35
            progress = Math.round((Settings.bhSizePct() - 2.5f) / 0.1f).coerceIn(0, 35)
            setPadding(dp(4f), dp(4f), dp(4f), dp(4f))
        }
        Ratchet.attach(sizeBar, 1, {
            val v = 2.5f + sizeBar.progress * 0.1f
            sizeLabel.text = "首页黑洞大小 · 核半径 " + String.format(Locale.CHINA, "%.1f", v) + "% 屏高"
            Settings.setBhSizePct(v)
        })
        body.addView(sizeBar, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(2f) })
        body.addView(hint("只改首页那颗洞本身大小；2.5%–6.0%，默认 4.0%（和旧版一样）。不影响周围文字的影响范围。"))

        // 影响强度：只改同一半径内的力度
        val strengthLabel = TextView(this).apply {
            text = "影响强度 ×" + String.format(Locale.CHINA, "%.2f", Settings.bhLensStrength())
            textSize = 14f
            setTextColor(Themes.color(this@CustomStyleActivity, R.attr.cInk))
            setPadding(0, dp(14f), 0, dp(2f))
        }
        body.addView(strengthLabel)
        val strengthBar = android.widget.SeekBar(this).apply {
            max = 20
            progress = Math.round(Settings.bhLensStrength() / 0.1f).coerceIn(0, 20)
            setPadding(dp(4f), dp(4f), dp(4f), dp(4f))
        }
        Ratchet.attach(strengthBar, 1, {
            val v = strengthBar.progress * 0.1f
            strengthLabel.text = "影响强度 ×" + String.format(Locale.CHINA, "%.2f", v)
            Settings.setBhLensStrength(v)
        })
        body.addView(strengthBar, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(2f) })
        body.addView(hint("0 = 几乎看不出，1 = 默认，2 = 强烈。只改力度，不改半径、不改洞大小。"))

        addEatTuning(body)

        body.addView(sectionLabel("黑洞配色"))

        // 预设
        // 5 个预设名字较长，窄屏横排会挤出屏幕；按 3 + 2 分成两行，全部可见。
        val presetWrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8f), 0, dp(6f))
        }
        Palette.PRESETS.chunked(3).forEach { chunk ->
            val presetRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            chunk.forEach { p ->
                val chip = TextView(this).apply {
                    text = p.name
                    textSize = 13f
                    gravity = Gravity.CENTER
                    setTextColor(Themes.color(this@CustomStyleActivity, R.attr.cInk))
                    background = ContextCompat.getDrawable(this@CustomStyleActivity, R.drawable.bg_btn_line)
                    isClickable = true
                    setPadding(dp(14f), dp(8f), dp(14f), dp(8f))
                    setOnClickListener {
                        Settings.applyBhPreset(p)
                        refreshBh()
                        Toast.makeText(this@CustomStyleActivity, "已套用：" + p.name, Toast.LENGTH_SHORT).show()
                    }
                }
                Touch.press(chip, 0.95f)
                presetRow.addView(chip, LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp(8f); bottomMargin = dp(6f) })
            }
            presetWrap.addView(presetRow)
        }
        body.addView(presetWrap)

        // 5 个槽
        Palette.SLOTS.forEach { def ->
            val row = slotRow(def)
            body.addView(row, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6f) })
        }

        body.addView(hint(
            "黑洞由 5 层颜色组成：中心黑圆、紧贴它的亮环、内圈光、外圈光、最外光晕。\n" +
                "点上面对应的预设可以一键换整套；也可以点下面任意一行，只改那一层。\n" +
                "默认「冰蓝」就是现在看到的观感，不改也不会变。"
        ))

        refreshBh()
    }

    /**
     * 首页吞噬动画的可调参数：总时长、基础/后段/末段圈数、末段起点、半径收紧指数。
     */
    private fun addEatTuning(body: LinearLayout) {
        body.addView(sectionLabel("首页吞噬动画 · 高级"))
        body.addView(hint(
            "这些只影响首页把文件/文件夹拖进黑洞时的动画，不影响笔记内容。\n" +
                "一般不用改；想更慢、更戏剧化再动。默认值就是现在的观感。"
        ))

        fun add(
            title: String,
            min: Float,
            max: Float,
            quantum: Float,
            step: Int,
            get: () -> Float,
            set: (Float) -> Unit,
            fmt: (Float) -> String
        ) {
            val maxProgress = ((max - min) / quantum).toInt().coerceAtLeast(1)
            val label = TextView(this).apply {
                text = title + "：" + fmt(get())
                textSize = 13.5f
                setTextColor(Themes.color(this@CustomStyleActivity, R.attr.cInk))
                setPadding(0, dp(10f), 0, dp(1f))
            }
            val sb = android.widget.SeekBar(this).apply {
                this.max = maxProgress
                progress = ((get() - min) / quantum).toInt().coerceIn(0, maxProgress)
                setPadding(dp(4f), dp(4f), dp(4f), dp(4f))
            }
            Ratchet.attach(sb, step, {
                val v = (min + sb.progress * quantum).coerceIn(min, max)
                label.text = title + "：" + fmt(v)
                set(v)
            })
            body.addView(label)
            body.addView(sb, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ))
        }

        add("动画总时长", 1f, 15f, 0.1f, 2,
            { Settings.bhEatDuration() }, { Settings.setBhEatDuration(it) },
            { String.format(Locale.CHINA, "%.1f 秒", it) })
        add("基础绕圈数", 0.5f, 8f, 0.1f, 2,
            { Settings.bhEatBaseTurns() }, { Settings.setBhEatBaseTurns(it) },
            { String.format(Locale.CHINA, "%.1f 圈", it) })
        add("后半段多转", 0f, 6f, 0.1f, 2,
            { Settings.bhEatExtraTurns() }, { Settings.setBhEatExtraTurns(it) },
            { String.format(Locale.CHINA, "%.1f 圈", it) })
        add("最后阶段多转", 0f, 6f, 0.1f, 2,
            { Settings.bhEatFinalTurns() }, { Settings.setBhEatFinalTurns(it) },
            { String.format(Locale.CHINA, "%.1f 圈", it) })
        add("最后加速从哪开始", 60f, 95f, 1f, 1,
            { Settings.bhEatFinalStart() * 100f }, { Settings.setBhEatFinalStart(it / 100f) },
            { String.format(Locale.CHINA, "%.0f%%", it) })
        add("往洞心收紧的快慢", 0.30f, 1.20f, 0.05f, 1,
            { Settings.bhEatRadiusPow() }, { Settings.setBhEatRadiusPow(it) },
            { String.format(Locale.CHINA, "%.2f", it) })
    }

    private fun slotRow(def: Palette.SlotDef): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = ContextCompat.getDrawable(this@CustomStyleActivity, R.drawable.bg_card)
            setPadding(dp(14f), dp(12f), dp(14f), dp(12f))
            isClickable = true
            setOnClickListener { pickBhColor(def) }
            Touch.press(this, 0.98f)
        }

        val sw = swatch(Settings.bhColor(def.key), 30f)
        bhSwatch[def.key] = sw
        row.addView(sw)

        row.addView(TextView(this).apply {
            text = def.label
            textSize = 14f
            setTextColor(Themes.color(this@CustomStyleActivity, R.attr.cInk))
            setPadding(dp(12f), 0, 0, 0)
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val tv = TextView(this).apply {
            text = hex(Settings.bhColor(def.key))
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setTextColor(Themes.color(this@CustomStyleActivity, R.attr.cSub))
        }
        bhValue[def.key] = tv
        row.addView(tv)
        return row
    }

    private fun refreshBh() {
        Palette.SLOTS.forEach { def ->
            val c = Settings.bhColor(def.key)
            bhSwatch[def.key]?.let { v -> v.background = roundRect(c, dp(8f).toFloat()) }
            bhValue[def.key]?.text = hex(c)
        }
    }

    private fun pickBhColor(def: Palette.SlotDef) {
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14f), dp(6f), dp(14f), dp(6f))
        }
        // 格子点击时引用 dlg（外壳由 PageSpec + NativeSlot 生成）
        var dlg: android.app.Dialog? = null

        val perRow = 5
        var row: LinearLayout? = null
        Palette.PICKER.forEachIndexed { i, n ->
            if (i % perRow == 0) {
                row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, dp(4f), 0, dp(4f))
                }
                wrap.addView(row)
            }
            val cell = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                isClickable = true
                setPadding(dp(2f), dp(4f), dp(2f), dp(4f))
                setOnClickListener {
                    Settings.setBhColor(def.key, n.color)
                    refreshBh()
                    dlg?.dismiss()
                    Toast.makeText(
                        this@CustomStyleActivity, def.label + " → " + n.name, Toast.LENGTH_SHORT
                    ).show()
                }
                addView(swatch(n.color, 34f))
                addView(TextView(this@CustomStyleActivity).apply {
                    text = n.name
                    textSize = 9f
                    maxLines = 1
                    gravity = Gravity.CENTER
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    setTextColor(Themes.color(this@CustomStyleActivity, R.attr.cSub))
                })
            }
            row!!.addView(
                cell,
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            )
        }
        dlg = com.sideroca.shinian.ui.PageSpecDialogs.shellDialog(
            this, "dialog.custom_style.bh_color", def.label + " · 选色",
            message = def.hint,
            slots = listOf("body" to wrap),
            actions = listOf(
                com.sideroca.shinian.ui.PageSpecDialogs.ShellAction("恢复整套默认", "dialog.custom_style.bh_color.reset") {
                    Settings.applyBhPreset(Palette.PRESETS[0])
                    refreshBh()
                },
                com.sideroca.shinian.ui.PageSpecDialogs.ShellAction("取消", "dialog.custom_style.bh_color.cancel")
            ),
            paddingDp = 4f
        )
    }

    // ───────────────────────── 小工具 ─────────────────────────

    private fun buildMediaTextGapSection(body: LinearLayout) {
        fun dp(v: Float) = (v * d).toInt()
        body.addView(sectionLabel("正文排版 · 文字与媒体距离"))
        val label = TextView(this).apply {
            text = "文字距图片/视频边缘 · ${Settings.mediaTextGapDp()} dp"
            textSize = 13f
            setTextColor(Themes.color(this@CustomStyleActivity, R.attr.cInk))
        }
        val seek = android.widget.SeekBar(this).apply {
            max = 24
            progress = Settings.mediaTextGapDp()
        }
        seek.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: android.widget.SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                Settings.setMediaTextGapDp(progress)
                label.text = "文字距图片/视频边缘 · ${progress} dp"
            }
            override fun onStartTrackingTouch(sb: android.widget.SeekBar?) {}
            override fun onStopTrackingTouch(sb: android.widget.SeekBar?) {}
        })
        body.addView(label)
        body.addView(seek)
        val hint = TextView(this).apply {
            text = "控制文字靠近图片/视频边缘时保留的距离；0=紧贴边缘，默认 3dp。窄缝里写字时可配合缩小字号。修改后返回笔记即重排生效。"
            textSize = 12f
            setTextColor(Themes.color(this@CustomStyleActivity, R.attr.cSub))
            setPadding(0, dp(2f), 0, dp(10f))
        }
        body.addView(hint)
    }

    private fun buildLineSpacingSection(body: LinearLayout) {
        fun dp(v: Float) = (v * d).toInt()
        body.addView(sectionLabel("正文排版 · 行距 / 媒体上下距离"))
        val label = TextView(this).apply {
            textSize = 13f
            setTextColor(Themes.color(this@CustomStyleActivity, R.attr.cInk))
            text = "行距额外量 · ${Settings.flowLineSpacingExtraDp()} dp（默认 6dp）"
        }
        val seek = android.widget.SeekBar(this).apply {
            max = 24
            progress = Settings.flowLineSpacingExtraDp()
        }
        seek.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: android.widget.SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                Settings.setFlowLineSpacingExtraDp(progress)
                label.text = "行距额外量 · ${progress} dp" + if (progress == 6) "（默认 6dp）" else ""
            }
            override fun onStartTrackingTouch(sb: android.widget.SeekBar?) {}
            override fun onStopTrackingTouch(sb: android.widget.SeekBar?) {}
        })
        body.addView(label)
        body.addView(seek)
        val hint = TextView(this).apply {
            text = "调整正文每行额外行距，同时也是图片/视频上下方文字的统一留白（上下对称）；默认 6dp，可调 0–24dp。修改后返回笔记即重排。"
            textSize = 12f
            setTextColor(Themes.color(this@CustomStyleActivity, R.attr.cSub))
            setPadding(0, dp(2f), 0, dp(12f))
        }
        body.addView(hint)
    }

    private fun buildFlowPanelBottomSection(body: LinearLayout) {
        fun dp(v: Float) = (v * d).toInt()
        body.addView(sectionLabel("笔记编辑页 · 底部操作栏位置"))
        val label = TextView(this).apply {
            textSize = 13f
            setTextColor(Themes.color(this@CustomStyleActivity, R.attr.cInk))
            text = "底部操作栏离底边 · ${Settings.flowPanelBottomMarginDp()} dp"
        }
        val seek = android.widget.SeekBar(this).apply {
            max = 160
            progress = Settings.flowPanelBottomMarginDp()
        }
        seek.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: android.widget.SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                Settings.setFlowPanelBottomMarginDp(progress)
                label.text = "底部操作栏离底边 · ${progress} dp" + if (progress == 50) "（默认）" else ""
            }
            override fun onStartTrackingTouch(sb: android.widget.SeekBar?) {}
            override fun onStopTrackingTouch(sb: android.widget.SeekBar?) {}
        })
        body.addView(label)
        body.addView(seek)
        val hint = TextView(this).apply {
            text = "控制笔记编辑页底部整排按钮与抽屉离底边的距离：默认 50dp，可自由上调或下调（0–160dp）。键盘弹出时操作栏会自动紧贴键盘上沿、不保留这段空隙；此项只在键盘收起时生效。"
            textSize = 12f
            setTextColor(Themes.color(this@CustomStyleActivity, R.attr.cSub))
            setPadding(0, dp(2f), 0, dp(12f))
        }
        body.addView(hint)
    }

    private fun updateVideoSoundState() {
        val custom = Settings.videoSoundIconPath().isNotEmpty()
        videoSoundState?.text = "正文视频右下角声音按钮 · 透明度 ${Settings.videoSoundButtonAlpha()}% · ${if (custom) "自定义图标" else "内置浅白听筒图标"}"
    }

    private fun buildAmbientAutoPlaySection(body: LinearLayout) {
        fun dp(v: Float) = (v * d).toInt()
        body.addView(sectionLabel("氛围音乐 · 重新打开时"))
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(4f), 0, dp(4f))
        }
        val chips = LinkedHashMap<Boolean, TextView>()
        fun refresh() {
            val cur = Settings.ambientAutoPlayOnOpen()
            for ((auto, tv) in chips) {
                val on = cur == auto
                tv.background = ContextCompat.getDrawable(this@CustomStyleActivity, if (on) R.drawable.bg_chip_on else R.drawable.bg_btn_line)
                tv.setTextColor(Themes.color(this@CustomStyleActivity, if (on) R.attr.cAccent else R.attr.cInk))
            }
        }
        listOf("保持上次开关状态（默认）" to false, "每次打开自动播放" to true).forEach { (label, auto) ->
            val tv = TextView(this).apply {
                text = label
                textSize = 13f
                gravity = Gravity.CENTER
                setPadding(dp(14f), dp(9f), dp(14f), dp(9f))
                isClickable = true
                setOnClickListener {
                    Settings.setAmbientAutoPlayOnOpen(auto)
                    refresh()
                }
            }
            Touch.press(tv, 0.95f)
            chips[auto] = tv
            row.addView(tv, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(8f) })
        }
        body.addView(row)
        refresh()
        body.addView(hint("默认保持上次的播放/关闭状态：如果上次关掉了声音，重新打开仍保持关闭。选“每次打开自动播放”则每次进入笔记或首页时强制开启。"))
    }

    private fun updateHomeAudioState() {
        val st = Settings.homeAudioIconStyle()
        val label = when (st) {
            "m2" -> "m2 耳机音波"
            "m3" -> "m3 钢琴音符"
            "custom" -> "自定义上传（支持 GIF/动态图）"
            else -> "A4 扩音器（默认）"
        }
        homeAudioState?.text = "首页声音按钮图标 · 当前：$label"
    }

    private fun buildHomeAudioIconSection(body: LinearLayout) {
        fun dp(v: Float) = (v * d).toInt()
        body.addView(sectionLabel("首页声音按钮图标"))
        val state = TextView(this).apply {
            textSize = 13f
            setTextColor(Themes.color(this@CustomStyleActivity, R.attr.cSub))
            setPadding(0, dp(4f), 0, dp(6f))
        }
        homeAudioState = state
        body.addView(state)
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun chip(label: String, style: String) {
            val tv = TextView(this).apply {
                text = label
                textSize = 13f
                gravity = Gravity.CENTER
                setPadding(dp(14f), dp(9f), dp(14f), dp(9f))
                isClickable = true
                setOnClickListener {
                    if (style == "custom" && !Settings.homeAudioIconFile(this@CustomStyleActivity).exists() && !java.io.File(Settings.homeAudioIconPath()).exists()) {
                        pickHomeAudioIcon.launch("image/*")
                    } else {
                        Settings.setHomeAudioIconStyle(style)
                        if (style == "custom" && Settings.homeAudioIconPath().isBlank()) {
                            Settings.setHomeAudioIconPath(Settings.homeAudioIconFile(this@CustomStyleActivity).absolutePath)
                        }
                    }
                    refreshHomeAudioChips()
                    updateHomeAudioState()
                }
            }
            Touch.press(tv, 0.95f)
            homeAudioChips[style] = tv
            row.addView(tv, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(8f) })
        }
        chip("A4 扩音器", "a4"); chip("m2 耳机", "m2"); chip("m3 钢琴", "m3"); chip("自定义", "custom")
        body.addView(row)
        val row2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8f), 0, 0)
        }
        fun btn(label: String, run: () -> Unit): TextView = TextView(this).apply {
            text = label
            textSize = 12f
            gravity = Gravity.CENTER
            setPadding(dp(8f), dp(9f), dp(8f), dp(9f))
            setTextColor(Themes.color(this@CustomStyleActivity, R.attr.cInk))
            background = ContextCompat.getDrawable(this@CustomStyleActivity, R.drawable.bg_btn_line)
            isClickable = true
            setOnClickListener { run() }
        }
        row2.addView(btn("上传图标（支持动态图）…") { pickHomeAudioIcon.launch("image/*") },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6f) })
        row2.addView(btn("恢复默认 A4") {
            Settings.setHomeAudioIconStyle("a4")
            refreshHomeAudioChips()
            updateHomeAudioState()
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        body.addView(row2)
        // 位置自由度：左右/上下偏移（dp，负数向左/上）
        val offsetWrap = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10f), 0, 0)
        }
        fun offsetEdit(label: String, value: Int, setter: (Int) -> Unit): LinearLayout {
            val box = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            box.addView(TextView(this).apply {
                text = label
                textSize = 12.5f
                setTextColor(Themes.color(this@CustomStyleActivity, R.attr.cInk))
                setPadding(0, 0, dp(4f), 0)
            })
            val ed = EditText(this).apply {
                setText(value.toString())
                inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_SIGNED
                textSize = 14f
                setTextColor(Themes.color(this@CustomStyleActivity, R.attr.cInk))
                setPadding(dp(6f), dp(4f), dp(6f), dp(4f))
            }
            ed.addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: android.text.Editable?) {
                    val v = s?.toString()?.trim()?.toIntOrNull() ?: return
                    setter(v)
                }
            })
            box.addView(ed, LinearLayout.LayoutParams(dp(70f), LinearLayout.LayoutParams.WRAP_CONTENT))
            return box
        }
        offsetWrap.addView(offsetEdit("左右偏移 ", Settings.homeAudioIconOffsetXDp()) { Settings.setHomeAudioIconOffsetXDp(it) },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(14f) })
        offsetWrap.addView(offsetEdit("上下偏移 ", Settings.homeAudioIconOffsetYDp()) { Settings.setHomeAudioIconOffsetYDp(it) })
        body.addView(offsetWrap)
        body.addView(hint("位置偏移单位 dp：负数向左/向上，正数向右/向下。默认左右 -15、上下 -15（首页默认位置另外左移 20px、上移 30px）。无硬性小范围限制。"))
        body.addView(hint("首页单击屏幕后右侧出现的声音按钮使用这个图标；A4/m2/m3 为内置可选，自定义支持 PNG/JPG/GIF/动态 WebP/APNG。已抠掉原图圆圈底，保留音波。"))
        refreshHomeAudioChips()
        updateHomeAudioState()
    }

    private val homeAudioChips = LinkedHashMap<String, TextView>()
    private fun refreshHomeAudioChips() {
        val cur = Settings.homeAudioIconStyle()
        for ((id, tv) in homeAudioChips) {
            val on = cur == id
            tv.background = ContextCompat.getDrawable(this, if (on) R.drawable.bg_chip_on else R.drawable.bg_btn_line)
            tv.setTextColor(Themes.color(this, if (on) R.attr.cAccent else R.attr.cInk))
        }
    }

    private fun buildVideoSoundSection(body: LinearLayout) {
        fun dp(v: Float) = (v * d).toInt()
        body.addView(sectionLabel("正文视频声音按钮"))
        val state = TextView(this).apply {
            textSize = 13f
            setTextColor(Themes.color(this@CustomStyleActivity, R.attr.cSub))
            setPadding(0, dp(4f), 0, dp(6f))
        }
        videoSoundState = state
        body.addView(state)
        val alphaLabel = TextView(this).apply {
            textSize = 13f
            setTextColor(Themes.color(this@CustomStyleActivity, R.attr.cInk))
            text = "图标透明度 · ${Settings.videoSoundButtonAlpha()}%"
        }
        val seek = android.widget.SeekBar(this).apply {
            max = 100
            progress = Settings.videoSoundButtonAlpha()
        }
        seek.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: android.widget.SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                Settings.setVideoSoundButtonAlpha(progress)
                alphaLabel.text = "图标透明度 · ${progress}%"
                updateVideoSoundState()
            }
            override fun onStartTrackingTouch(sb: android.widget.SeekBar?) {}
            override fun onStopTrackingTouch(sb: android.widget.SeekBar?) {}
        })
        body.addView(alphaLabel)
        body.addView(seek)
        // 图标停留时间：默认 1.2 秒后自动隐藏；0 = 常驻
        val showMs0 = Settings.videoSoundIconShowMs()
        val showLabel = TextView(this).apply {
            textSize = 13f
            setTextColor(Themes.color(this@CustomStyleActivity, R.attr.cInk))
            setPadding(0, dp(8f), 0, 0)
            text = "图标显示停留时间 · " + (if (showMs0 <= 0) "常驻" else String.format(java.util.Locale.US, "%.1f 秒", showMs0 / 1000f))
        }
        val showSeek = android.widget.SeekBar(this).apply {
            max = 100
            progress = (showMs0 / 100).coerceIn(0, 100)
        }
        showSeek.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: android.widget.SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                val ms = progress * 100
                Settings.setVideoSoundIconShowMs(ms)
                showLabel.text = "图标显示停留时间 · " + (if (ms <= 0) "常驻" else String.format(java.util.Locale.US, "%.1f 秒", ms / 1000f))
            }
            override fun onStartTrackingTouch(sb: android.widget.SeekBar?) {}
            override fun onStopTrackingTouch(sb: android.widget.SeekBar?) {}
        })
        body.addView(showLabel)
        body.addView(showSeek)
        body.addView(hint("默认 1.2 秒后自动隐藏声音图标（隐藏后右下角/所选角落的 44dp 隐形热区仍可点）；调到 0 = 常驻显示。"))
        // 隐形热区/图标位置：四角可选
        val cornerLabel = TextView(this).apply {
            text = "声音热区/图标位置"
            textSize = 13f
            setTextColor(Themes.color(this@CustomStyleActivity, R.attr.cInk))
            setPadding(0, dp(8f), 0, dp(4f))
        }
        body.addView(cornerLabel)
        val cornerRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val cornerChips = LinkedHashMap<String, TextView>()
        fun refreshCorner() {
            val cur = Settings.videoSoundCorner()
            for ((id, tv) in cornerChips) {
                val on = id == cur
                tv.background = ContextCompat.getDrawable(this@CustomStyleActivity, if (on) R.drawable.bg_chip_on else R.drawable.bg_btn_line)
                tv.setTextColor(Themes.color(this@CustomStyleActivity, if (on) R.attr.cAccent else R.attr.cInk))
            }
        }
        listOf("右下（默认）" to "br", "左下" to "bl", "右上" to "tr", "左上" to "tl").forEach { (label, id) ->
            val chip = TextView(this).apply {
                text = label
                textSize = 12.5f
                gravity = Gravity.CENTER
                setPadding(dp(12f), dp(8f), dp(12f), dp(8f))
                isClickable = true
                setOnClickListener {
                    Settings.setVideoSoundCorner(id)
                    refreshCorner()
                }
            }
            Touch.press(chip, 0.95f)
            cornerChips[id] = chip
            cornerRow.addView(chip, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(6f) })
        }
        body.addView(cornerRow)
        refreshCorner()
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun btn2(label: String, run: () -> Unit): TextView = TextView(this).apply {
            text = label
            textSize = 13f
            setTextColor(Themes.color(this@CustomStyleActivity, R.attr.cInk))
            setPadding(dp(12f), dp(8f), dp(12f), dp(8f))
            background = ContextCompat.getDrawable(this@CustomStyleActivity, R.drawable.bg_btn_line)
            setOnClickListener { run() }
        }
        row.addView(btn2("导入自定义图标…") { pickVideoSoundIcon.launch("image/*") })
        row.addView(btn2("恢复默认图标") {
            Settings.setVideoSoundIconPath("")
            try { Settings.videoSoundIconFile(this).delete() } catch (_: Throwable) {}
            updateVideoSoundState()
            Toast.makeText(this, "已恢复内置图标", Toast.LENGTH_SHORT).show()
        })
        body.addView(row)
        val hint = TextView(this).apply {
            textSize = 12f
            setTextColor(Themes.color(this@CustomStyleActivity, R.attr.cSub))
            text = "视频对应角的 44dp 正方形区域是隐形声音热区：点它只切换静音/开启，不会全屏。静音时显示斜杠，开启时显示声波；透明度调到 0 即完全不显示图标，但热区仍可点击。图标可用自定义图片，位置可选四角。"
            setPadding(0, dp(4f), 0, dp(10f))
        }
        body.addView(hint)
        // 单篇笔记视频同时播放 / 同时有声上限
        val playLabel = TextView(this).apply {
            textSize = 13f
            setTextColor(Themes.color(this@CustomStyleActivity, R.attr.cInk))
            text = "同时播放上限 · ${Settings.videoPlayLimit()} 个视频"
            setPadding(0, dp(10f), 0, dp(2f))
        }
        val playBar = android.widget.SeekBar(this).apply {
            max = 7
            progress = Settings.videoPlayLimit() - 1
        }
        playBar.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: android.widget.SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                Settings.setVideoPlayLimit(progress + 1)
                playLabel.text = "同时播放上限 · ${progress + 1} 个视频"
            }
            override fun onStartTrackingTouch(sb: android.widget.SeekBar?) {}
            override fun onStopTrackingTouch(sb: android.widget.SeekBar?) {}
        })
        body.addView(playLabel)
        body.addView(playBar)
        val soundLimitLabel = TextView(this).apply {
            textSize = 13f
            setTextColor(Themes.color(this@CustomStyleActivity, R.attr.cInk))
            text = "同时有声上限 · ${Settings.videoSoundLimit()} 个视频（0 = 全部静音）"
            setPadding(0, dp(10f), 0, dp(2f))
        }
        val soundLimitBar = android.widget.SeekBar(this).apply {
            max = 8
            progress = Settings.videoSoundLimit()
        }
        soundLimitBar.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: android.widget.SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                Settings.setVideoSoundLimit(progress)
                soundLimitLabel.text = "同时有声上限 · $progress 个视频（0 = 全部静音）"
            }
            override fun onStartTrackingTouch(sb: android.widget.SeekBar?) {}
            override fun onStopTrackingTouch(sb: android.widget.SeekBar?) {}
        })
        body.addView(soundLimitLabel)
        body.addView(soundLimitBar)
        body.addView(hint("同一篇笔记里视频超过播放上限时，排在后面的视频显示静态帧不播放；超过有声上限的视频照常播放但自动静音。默认同时播放 8 个、同时有声 8 个（均允许自动多路同时播放声音）。"))
        updateVideoSoundState()
    }

    private fun refreshFullscreenRotateState() {
        val tv = fullscreenRotateState ?: return
        val p = Settings.fullscreenRotateIconPath()
        tv.text = if (p.isNotBlank() && java.io.File(p).exists()) "当前：自定义图片" else "当前：内置旋转图标"
    }

    private fun buildFullscreenRotateSection(body: LinearLayout) {
        body.addView(sectionLabel("全屏媒体 · 横屏按钮"))
        val state = TextView(this).apply {
            textSize = 13f
            setTextColor(Themes.color(this@CustomStyleActivity, R.attr.cInk))
            setPadding(0, dp(10f), 0, 0)
        }
        fullscreenRotateState = state
        refreshFullscreenRotateState()
        body.addView(state)

        val alphaLabel = TextView(this).apply {
            textSize = 13.5f
            setTextColor(Themes.color(this@CustomStyleActivity, R.attr.cInk))
            setPadding(0, dp(10f), 0, dp(1f))
        }
        val seek = android.widget.SeekBar(this).apply {
            max = 95
            progress = (Math.round(Settings.fullscreenRotateAlpha() * 100f) - 5).coerceIn(0, 95)
            setPadding(dp(4f), dp(4f), dp(4f), dp(4f))
        }
        fun syncAlpha(p: Int) {
            val pct = (5 + p.coerceIn(0, 95)).coerceIn(5, 100)
            alphaLabel.text = "按钮透明度：$pct%"
            Settings.setFullscreenRotateAlpha(pct / 100f)
        }
        syncAlpha(seek.progress)
        Ratchet.attach(seek, Math.max(1, 95 / 10), { syncAlpha(seek.progress) })
        body.addView(alphaLabel)
        body.addView(seek, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        fun btn(label: String, run: () -> Unit): TextView = TextView(this).apply {
            text = label
            textSize = 13.5f
            gravity = Gravity.CENTER
            setTextColor(Themes.color(this@CustomStyleActivity, R.attr.cInk))
            setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
            background = ContextCompat.getDrawable(this@CustomStyleActivity, R.drawable.bg_btn_line)
            setOnClickListener { run() }
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(10f), 0, 0)
        }
        row.addView(btn("导入自定义图片…") { pickFullscreenRotateIcon.launch("image/*") },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8f) })
        row.addView(btn("恢复默认图标") {
            Settings.setFullscreenRotateIconPath("")
            refreshFullscreenRotateState()
            Toast.makeText(this, "已恢复默认旋转图标", Toast.LENGTH_SHORT).show()
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        body.addView(row)
        body.addView(hint("全屏查看图片/动态图/视频时，右下角出现低透明度旋转按钮，点按在竖屏/横屏之间切换（内容转 90° 铺满横屏视角，再点恢复）。按钮透明度可调（默认 35%）。自定义图片建议用透明背景 PNG；点击热区固定 46dp，不受图片大小影响。"))
    }

    private fun sectionLabel(t: String) = TextView(this).apply {
        text = t
        textSize = 11f
        letterSpacing = 0.1f
        setTextColor(Themes.color(this@CustomStyleActivity, R.attr.cSub))
        setPadding(0, dp(24f), 0, 0)
    }

    private fun hint(t: String) = TextView(this).apply {
        text = t
        textSize = 11f
        // ⚠️ 不能写 `lineSpacingExtra = ...` —— TextView 只有 getter，Kotlin 里它是只读 val
        setLineSpacing(dp(3f).toFloat(), 1f)
        setTextColor(Themes.color(this@CustomStyleActivity, R.attr.cSub))
        setPadding(0, dp(10f), 0, 0)
    }

    private fun swatch(color: Int, sizeDp: Float): View = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
        background = roundRect(color, dp(8f).toFloat())
    }

    private fun roundRect(color: Int, radiusPx: Float): GradientDrawable = GradientDrawable().apply {
        cornerRadius = radiusPx
        setColor(color)
        setStroke(dp(1f), 0x33000000)
    }

    private fun hex(c: Int) = String.format(Locale.US, "#%06X", c and 0xFFFFFF)
}

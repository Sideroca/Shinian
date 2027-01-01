package com.sideroca.shinian.editor.ai

import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.sideroca.shinian.R
import com.sideroca.shinian.core.ai.AiHttpClient
import com.sideroca.shinian.core.ai.AiProviderConfig
import com.sideroca.shinian.core.ai.ProviderPreset
import com.sideroca.shinian.core.ai.ProviderPresets
import com.sideroca.shinian.editor.ui.EditorUiKit

/** 多厂商 AI 配置：气泡式厂商选择页 + 分组表单 + 模型候选芯片 + 连接测试。 */
object AiProviderSettingsDialog {

    private fun withAlpha(color: Int, pct: Int): Int {
        val a = (Color.alpha(color) * pct.coerceIn(0, 100) / 100f).toInt().coerceIn(0, 255)
        return (color and 0x00FFFFFF) or (a shl 24)
    }

    private fun roundBg(fill: Int, radiusDp: Float, stroke: Int? = null, strokeDp: Float = 1f, density: Float): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusDp * density
            setColor(fill)
            if (stroke != null) setStroke((strokeDp * density).toInt().coerceAtLeast(1), stroke)
        }

    private fun chipButton(
        activity: Activity, label: String, primary: Boolean = false, onClick: () -> Unit
    ): TextView {
        val ink = EditorUiKit.ink(activity)
        val accent = EditorUiKit.accent(activity)
        val stroke = EditorUiKit.cardStroke(activity)
        val d = activity.resources.displayMetrics.density
        return TextView(activity).apply {
            text = label
            textSize = 13f
            gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(if (primary) Color.WHITE else ink)
            background = if (primary) roundBg(accent, 13f, density = d)
            else roundBg(withAlpha(ink, 7), 13f, withAlpha(stroke, 90), 1f, d)
            isClickable = true
            setPadding((14f * d).toInt(), (9f * d).toInt(), (14f * d).toInt(), (9f * d).toInt())
            setOnClickListener { onClick() }
            com.sideroca.shinian.Touch.press(this, 0.95f)
        }
    }

    fun show(activity: Activity, current: AiProviderConfig, onSaved: (AiProviderConfig) -> Unit) {
        val d = activity.resources.displayMetrics.density
        fun dp(v: Float) = (v * d).toInt()
        val ink = EditorUiKit.ink(activity)
        val sub = EditorUiKit.sub(activity)
        val accent = EditorUiKit.accent(activity)
        val cardBg = EditorUiKit.color(activity, R.attr.cCard, 0xFFF7F4EC.toInt())
        val surface = EditorUiKit.panel(activity)
        val stroke = EditorUiKit.cardStroke(activity)

        lateinit var dlg: Dialog
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = roundBg(surface, 20f, withAlpha(stroke, 85), 1f, d)
            setPadding(dp(14f), dp(12f), dp(14f), dp(10f))
        }
        root.addView(TextView(activity).apply {
            text = "选择 AI 厂商"
            textSize = 18f
            typeface = Typeface.create("serif", Typeface.BOLD)
            setTextColor(ink)
            includeFontPadding = false
        })
        root.addView(TextView(activity).apply {
            text = "只含官方直连与自定义，不内置中转站 / API 网关。当前：${
                ProviderPresets.byId(current.providerId ?: "custom")?.label ?: "自定义"
            }"
            textSize = 11.5f
            setTextColor(withAlpha(sub, 90))
            setPadding(0, dp(5f), 0, dp(8f))
        })
        // ── 配置档案（多厂商/多 Key/多模型 profile） ──
        val profileRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(1f), 0, dp(8f))
        }
        val profilesNow = AiSettingsStore.profiles(activity)
        val activeId = AiSettingsStore.activeProfileId(activity)
        for (p in profilesNow) {
            val selected = p.id == activeId
            val chip = chipButton(activity, (if (selected) "✓ " else "") + p.name, primary = selected) {
                AiSettingsStore.selectProfile(activity, p.id)
                onSaved(p.config)
                dlg.dismiss()
            }
            chip.setOnLongClickListener {
                if (profilesNow.size > 1) {
                    com.sideroca.shinian.ui.PageSpecDialogs.confirm(
                        activity, "dialog.ai_profile_delete", "删除配置档案？",
                        message = "「${p.name}」${if (p.id == activeId) "（当前使用）" else ""}",
                        confirmLabel = "删除", danger = true
                    ) {
                        if (AiSettingsStore.deleteProfile(activity, p.id)) {
                            dlg.dismiss()
                            show(activity, AiSettingsStore.load(activity), onSaved)
                        }
                    }
                    true
                } else {
                    android.widget.Toast.makeText(activity, "至少保留一个配置档案", android.widget.Toast.LENGTH_SHORT).show()
                    true
                }
            }
            profileRow.addView(chip, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(6f) })
        }
        profileRow.addView(chipButton(activity, "＋ 新建") {
            com.sideroca.shinian.ui.PageSpecDialogs.input(
                activity, "dialog.ai_profile_new", "新建 AI 配置档案",
                hint = "新档案名称，如 DeepSeek 主力",
                confirmLabel = "创建"
            ) { raw ->
                val name = raw.ifBlank { "配置 ${profilesNow.size + 1}" }
                val id = AiSettingsStore.addProfile(activity, name, current)
                AiSettingsStore.selectProfile(activity, id)
                dlg.dismiss()
                show(activity, AiSettingsStore.load(activity), onSaved)
            }
        })
        val profileScroll = HorizontalScrollView(activity).apply {
            isHorizontalScrollBarEnabled = false
            addView(profileRow)
        }
        root.addView(profileScroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(6f) })

        val search = EditText(activity).apply {
            hint = "搜索厂商，如 deepseek / ds / 千问 / qwen"
            textSize = 13.5f
            setSingleLine(true)
            setTextColor(ink)
            setHintTextColor(withAlpha(sub, 70))
            background = roundBg(cardBg, 14f, withAlpha(stroke, 85), 1f, d)
            setPadding(dp(12f), dp(9f), dp(12f), dp(9f))
            importantForAutofill = android.view.View.IMPORTANT_FOR_AUTOFILL_NO
        }
        root.addView(search, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(8f) })

        val list = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(2f), 0, dp(6f))
        }
        val scroll = ScrollView(activity).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = android.view.View.OVER_SCROLL_IF_CONTENT_SCROLLS
            addView(list, ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ))
        }
        root.addView(scroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        ))
        root.addView(chipButton(activity, "取消", primary = false) { }, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = Gravity.END
            topMargin = dp(4f)
        })

        dlg = com.sideroca.shinian.ui.PageSpecDialogs.nativeDialog(
            activity, "dialog.ai_provider", root,
            windowWidth = (activity.resources.displayMetrics.widthPixels * 0.94f).toInt(),
            windowHeight = (activity.resources.displayMetrics.heightPixels * 0.80f).toInt()
        )
        // 底部取消按钮需要在 dialog 创建后绑定 dismiss
        (root.getChildAt(root.childCount - 1) as TextView).setOnClickListener { dlg.dismiss() }

        fun cardFor(preset: ProviderPreset): LinearLayout {
            val selected = preset.id == (current.providerId ?: "custom")
            val card = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = roundBg(
                    if (selected) withAlpha(accent, 9) else cardBg,
                    15f,
                    if (selected) withAlpha(accent, 85) else withAlpha(stroke, 80),
                    if (selected) 1.5f else 1f, d
                )
                setPadding(dp(11f), dp(10f), dp(9f), dp(10f))
                isClickable = true
                setOnClickListener {
                    dlg.dismiss()
                    val base = if (current.providerId == preset.id) current else AiProviderConfig.fromPreset(preset)
                    showForm(activity, preset, base, onSaved)
                }
                com.sideroca.shinian.Touch.press(this, 0.97f)
            }
            val glyph = preset.label.trim().firstOrNull()?.toString() ?: "AI"
            card.addView(TextView(activity).apply {
                text = glyph.uppercase()
                textSize = 17f
                gravity = Gravity.CENTER
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(if (selected) accent else withAlpha(ink, 80))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(withAlpha(if (selected) accent else ink, if (selected) 22 else 9))
                }
            }, LinearLayout.LayoutParams(dp(40f), dp(40f)))
            val texts = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            texts.addView(TextView(activity).apply {
                text = preset.label
                textSize = 14.5f
                setTextColor(if (selected) accent else ink)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                includeFontPadding = false
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
            if (preset.note.isNotBlank()) {
                texts.addView(TextView(activity).apply {
                    text = preset.note
                    textSize = 11f
                    setTextColor(withAlpha(sub, 90))
                    includeFontPadding = false
                    maxLines = 2
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    setLineSpacing(dp(1.5f).toFloat(), 1f)
                    setPadding(0, dp(3f), 0, 0)
                })
            }
            if (preset.models.isNotEmpty()) {
                texts.addView(TextView(activity).apply {
                    text = preset.models.take(3).joinToString(" · ")
                    textSize = 10.5f
                    setTextColor(withAlpha(sub, 72))
                    includeFontPadding = false
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    setPadding(0, dp(4f), 0, 0)
                })
            }
            card.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(10f)
            })
            if (selected) {
                card.addView(TextView(activity).apply {
                    text = "当前"
                    textSize = 10.5f
                    gravity = Gravity.CENTER
                    setTextColor(accent)
                    background = roundBg(withAlpha(accent, 14), 9f, withAlpha(accent, 55), 1f, d)
                    setPadding(dp(7f), dp(3f), dp(7f), dp(3f))
                    includeFontPadding = false
                })
            }
            card.addView(TextView(activity).apply {
                text = "›"
                textSize = 22f
                gravity = Gravity.CENTER
                setTextColor(withAlpha(sub, 70))
            }, LinearLayout.LayoutParams(dp(22f), ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = dp(4f)
            })
            return card
        }

        fun addSection(title: String) {
            list.addView(TextView(activity).apply {
                text = title
                textSize = 11.5f
                letterSpacing = 0.10f
                setTextColor(withAlpha(accent, 88))
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setPadding(dp(3f), dp(8f), 0, dp(6f))
            })
        }

        fun render(query: String) {
            list.removeAllViews()
            val q = query.trim().lowercase()
            fun matches(p: ProviderPreset): Boolean {
                if (q.isEmpty()) return true
                val hay = (p.label + " " + p.id + " " + p.alias + " " + p.models.joinToString(" ") + " " + p.note).lowercase()
                return q.split(Regex("\\s+")).filter { it.isNotEmpty() }.all { hay.contains(it) }
            }
            val official = ProviderPresets.all.filter { it.id != ProviderPresets.CUSTOM_ID && matches(it) }
            val custom = ProviderPresets.all.firstOrNull { it.id == ProviderPresets.CUSTOM_ID }?.takeIf { matches(it) }
            if (official.isNotEmpty()) {
                addSection("官方直连")
                for (p in official) {
                    list.addView(cardFor(p), LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(8f) })
                }
            }
            if (custom != null) {
                addSection("自定义")
                list.addView(cardFor(custom), LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(8f) })
            }
            if (official.isEmpty() && custom == null) {
                list.addView(TextView(activity).apply {
                    text = "没有匹配的厂商，请清空搜索或使用「自定义」"
                    textSize = 13f
                    setTextColor(withAlpha(sub, 85))
                    gravity = Gravity.CENTER
                    setPadding(0, dp(26f), 0, dp(26f))
                }, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ))
            }
        }
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) { render(s?.toString().orEmpty()) }
        })
        render("")
    }

    private fun showForm(
        activity: Activity,
        preset: ProviderPreset? = null,
        initial: AiProviderConfig,
        onSaved: (AiProviderConfig) -> Unit
    ) {
        val d = activity.resources.displayMetrics.density
        fun dp(v: Float) = (v * d).toInt()
        val ink = EditorUiKit.ink(activity)
        val sub = EditorUiKit.sub(activity)
        val accent = EditorUiKit.accent(activity)
        val cardBg = EditorUiKit.color(activity, R.attr.cCard, 0xFFF7F4EC.toInt())
        val surface = EditorUiKit.panel(activity)
        val stroke = EditorUiKit.cardStroke(activity)

        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = roundBg(surface, 20f, withAlpha(stroke, 85), 1f, d)
            setPadding(dp(16f), dp(12f), dp(16f), dp(10f))
        }
        val presetId = preset?.id ?: initial.providerId ?: "custom"
        val p = preset ?: ProviderPresets.byId(presetId)
        root.addView(TextView(activity).apply {
            text = "AI 厂商参数"
            textSize = 18f
            typeface = Typeface.create("serif", Typeface.BOLD)
            setTextColor(ink)
            includeFontPadding = false
        })
        root.addView(TextView(activity).apply {
            text = "预设：${p?.label ?: "自定义"}" +
                (if (!p?.note.isNullOrBlank()) "\n${p?.note}" else "")
            textSize = 11.5f
            setTextColor(withAlpha(sub, 90))
            setLineSpacing(dp(1.5f).toFloat(), 1f)
            setPadding(0, dp(5f), 0, dp(8f))
        })

        val body = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, dp(6f))
        }
        fun label(text: String) = TextView(activity).apply {
            this.text = text
            textSize = 12f
            setTextColor(withAlpha(sub, 92))
            setPadding(dp(2f), dp(8f), 0, dp(4f))
        }
        fun edit(value: String, hintText: String, password: Boolean = false, multiLine: Boolean = false) =
            EditText(activity).apply {
                setText(value)
                hint = hintText
                textSize = 14f
                setTextColor(ink)
                setHintTextColor(withAlpha(sub, 65))
                background = roundBg(cardBg, 12f, withAlpha(stroke, 85), 1f, d)
                setPadding(dp(11f), dp(9f), dp(11f), dp(9f))
                // 不用 TYPE_TEXT_VARIATION_PASSWORD：部分小米/厂商“安全键盘”会因此禁用长按粘贴，
                // 这里改成普通文本输入 + PasswordTransformationMethod 视觉遮罩（可一键显示），粘贴/长按选区正常。
                if (password) {
                    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_NORMAL
                    transformationMethod = android.text.method.PasswordTransformationMethod.getInstance()
                }
                if (multiLine) {
                    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                    minLines = 3
                }
                importantForAutofill = android.view.View.IMPORTANT_FOR_AUTOFILL_NO
            }
        val url = edit(initial.baseUrl, "接口地址，如 https://api.example.com/v1/chat/completions")
        val key = edit(initial.apiKey, "API Key", password = true)
        key.isSingleLine = true
        key.imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_NEXT
        key.setOnLongClickListener { false } // 保留系统默认长按选区/粘贴菜单
        val model = edit(initial.model, "模型名或火山接入点 ep-xxx")
        val level = edit(initial.thinkingLevel, "思考档位 value，如 off / low / high / max / auto / on")
        val temp = edit(initial.temperature?.toString() ?: "", "温度（留空不下发）")
        temp.inputType = InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_CLASS_NUMBER
        val maxTokens = edit(initial.maxTokens.toString(), "最大 token（0=不发送）")
        maxTokens.inputType = InputType.TYPE_CLASS_NUMBER
        val sys = edit(initial.systemPrompt, "系统提示词（可留空）", multiLine = true)

        fun addField(title: String, v: EditText) {
            body.addView(label(title))
            body.addView(v)
        }
        addField("接口地址", url)
        addField("API Key", key)
        var keyVisible = false
        val keyToggle = chipButton(activity, "显示 API Key") {
            keyVisible = !keyVisible
            key.transformationMethod = if (keyVisible) null
            else android.text.method.PasswordTransformationMethod.getInstance()
            key.setSelection(key.text?.length ?: 0)
        }
        body.addView(keyToggle, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(5f) })
        addField("模型", model)
        if (p != null && p.models.isNotEmpty()) {
            body.addView(label("模型候选（点击填入，仍可手动输入）"))
            val chips = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
            for (m in p.models) {
                chips.addView(chipButton(activity, m) {
                    model.setText(m)
                    model.setSelection(model.text.length)
                }, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp(6f) })
            }
            body.addView(HorizontalScrollView(activity).apply {
                isHorizontalScrollBarEnabled = false
                addView(chips)
            })
        }
        addField("思考档位", level)
        if (p != null && p.levels.isNotEmpty()) {
            body.addView(label("思考档位候选"))
            val chips = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
            for (lv in p.levels) {
                chips.addView(chipButton(activity, "${lv.label}=${lv.value}") {
                    level.setText(lv.value)
                    level.setSelection(level.text.length)
                }, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp(6f) })
            }
            body.addView(HorizontalScrollView(activity).apply {
                isHorizontalScrollBarEnabled = false
                addView(chips)
            })
        }
        addField("温度", temp)
        addField("最大 token", maxTokens)
        addField("系统提示词", sys)
        val result = TextView(activity).apply {
            textSize = 12f
            setTextColor(withAlpha(sub, 90))
            setPadding(dp(2f), dp(8f), 0, 0)
        }
        body.addView(result)
        val scroll = ScrollView(activity).apply {
            isVerticalScrollBarEnabled = false
            isFillViewport = true
            addView(body, ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ))
        }
        // 系统提示词/API Key 等底部输入框获得焦点时确保滚到可见区，避免被输入法遮住
        fun keepVisible(v: EditText) {
            v.setOnFocusChangeListener { _, has ->
                if (has) scroll.postDelayed({
                    try { scroll.smoothScrollTo(0, (v.top - dp(14f)).coerceAtLeast(0)) } catch (_: Throwable) {}
                }, 260L)
            }
        }
        listOf(url, key, model, level, temp, maxTokens, sys).forEach(::keepVisible)
        root.addView(scroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        ))

        lateinit var dlg: Dialog
        fun currentConfig(): AiProviderConfig {
            val tempVal = temp.text?.toString()?.trim()?.toFloatOrNull()
            return AiProviderConfig(
                baseUrl = url.text?.toString()?.trim().orEmpty(),
                apiKey = key.text?.toString()?.trim().orEmpty(),
                model = model.text?.toString()?.trim().orEmpty(),
                thinkingLevel = level.text?.toString()?.trim().orEmpty().ifEmpty { "off" },
                temperature = tempVal,
                maxTokens = maxTokens.text?.toString()?.trim()?.toIntOrNull() ?: 8192,
                systemPrompt = sys.text?.toString().orEmpty(),
                providerId = preset?.id ?: p?.id
            )
        }
        lateinit var testBtn: TextView
        testBtn = chipButton(activity, "测试连接") {
            val cfg = currentConfig()
            if (!cfg.baseUrl.startsWith("http")) {
                result.text = "接口地址要以 http:// 或 https:// 开头"
                return@chipButton
            }
            result.text = "正在测试…"
            testBtn.isEnabled = false
            val client = AiHttpClient()
            Thread({
                val res = client.testConnection(cfg)
                activity.runOnUiThread {
                    testBtn.isEnabled = true
                    result.text = res.message
                }
            }, "shinian-ai-test").start()
        }
        val saveBtn = chipButton(activity, "保存", primary = true) {
            val cfg = currentConfig()
            if (!AiSettingsStore.isConfigured(cfg)) {
                result.text = "至少填写接口地址和模型"
            } else {
                AiSettingsStore.save(activity, cfg)
                onSaved(cfg)
                dlg.dismiss()
            }
        }
        val cancelBtn = chipButton(activity, "取消") { dlg.dismiss() }
        val actions = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, dp(8f), 0, 0)
        }
        actions.addView(cancelBtn)
        actions.addView(testBtn, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { marginStart = dp(6f) })
        actions.addView(saveBtn, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { marginStart = dp(6f) })
        root.addView(actions)

        dlg = com.sideroca.shinian.ui.PageSpecDialogs.nativeDialog(
            activity, "dialog.ai_provider_form", root,
            windowWidth = (activity.resources.displayMetrics.widthPixels * 0.94f).toInt(),
            windowHeight = (activity.resources.displayMetrics.heightPixels * 0.82f).toInt()
        )
        try {
            dlg.window?.setSoftInputMode(
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                    WindowManager.LayoutParams.SOFT_INPUT_STATE_UNSPECIFIED
            )
            dlg.window?.decorView?.fitsSystemWindows = true
        } catch (_: Throwable) {}
    }
}

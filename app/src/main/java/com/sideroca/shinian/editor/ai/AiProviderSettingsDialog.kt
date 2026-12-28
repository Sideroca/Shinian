package com.sideroca.shinian.editor.ai

import android.app.Activity
import android.text.InputType
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import com.sideroca.shinian.core.ai.AiHttpClient
import com.sideroca.shinian.core.ai.AiProviderConfig
import com.sideroca.shinian.core.ai.ProviderPreset
import com.sideroca.shinian.core.ai.ProviderPresets

/** 多厂商 AI 配置对话框：预设选择 → 地址/Key/模型/思考档位/温度/上限编辑 + 连接测试。 */
object AiProviderSettingsDialog {

    fun show(activity: Activity, current: AiProviderConfig, onSaved: (AiProviderConfig) -> Unit) {
        val presets = ProviderPresets.all
        val labels = presets.map { "${it.label}${if (it.note.isNotEmpty()) "\n${it.note}" else ""}" }.toTypedArray()
        AlertDialog.Builder(activity)
            .setTitle("选择 AI 厂商")
            .setItems(labels) { _, which ->
                val preset = presets[which]
                val base = if (current.providerId == preset.id) current
                else AiProviderConfig.fromPreset(preset)
                showForm(activity, preset, base, onSaved)
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun showForm(
        activity: Activity,
        preset: ProviderPreset? = null,
        initial: AiProviderConfig,
        onSaved: (AiProviderConfig) -> Unit
    ) {
        val d = activity.resources.displayMetrics.density
        fun dp(v: Float) = (v * d).toInt()
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18f), dp(6f), dp(18f), dp(4f))
        }
        fun label(text: String) = TextView(activity).apply {
            this.text = text
            textSize = 12f
            setPadding(0, dp(8f), 0, dp(2f))
        }
        fun edit(value: String, hint: String, password: Boolean = false, multiLine: Boolean = false) =
            EditText(activity).apply {
                setText(value)
                this.hint = hint
                textSize = 14f
                if (password) inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                if (multiLine) {
                    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                    minLines = 3
                }
            }

        val presetId = preset?.id ?: initial.providerId ?: "custom"
        val p = preset ?: ProviderPresets.byId(presetId)
        root.addView(label("预设：${p?.label ?: "自定义"}（思考档位：${p?.levels?.joinToString("/") { "${it.label}=${it.value}" } ?: "自定义无需思考参数"}）"))
        val url = edit(initial.baseUrl, "接口地址，如 https://api.example.com/v1/chat/completions")
        val key = edit(initial.apiKey, "API Key", password = true)
        val model = edit(initial.model, "模型名或火山接入点 ep-xxx")
        val level = edit(initial.thinkingLevel, "思考档位 value，如 off / low / high / max / auto / on")
        val temp = edit(initial.temperature?.toString() ?: "", "温度（留空不下发）")
        temp.inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        val maxTokens = edit(initial.maxTokens.toString(), "最大 token（0=不发送）")
        maxTokens.inputType = InputType.TYPE_CLASS_NUMBER
        val sys = edit(initial.systemPrompt, "系统提示词（可留空）", multiLine = true)
        val result = TextView(activity).apply { textSize = 12f; setPadding(0, dp(8f), 0, 0) }

        for ((t, v) in listOf("接口地址" to url, "API Key" to key, "模型" to model, "思考档位" to level,
            "温度" to temp, "最大 token" to maxTokens, "系统提示词" to sys)) {
            root.addView(label(t)); root.addView(v)
        }
        val testBtn = Button(activity).apply { text = "测试连接" }
        root.addView(testBtn)
        root.addView(result)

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

        testBtn.setOnClickListener {
            val cfg = currentConfig()
            if (!cfg.baseUrl.startsWith("http")) {
                result.text = "接口地址要以 http:// 或 https:// 开头"
                return@setOnClickListener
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

        val scroll = ScrollView(activity).apply { addView(root) }
        val dialog = AlertDialog.Builder(activity)
            .setTitle("AI 厂商参数")
            .setView(scroll)
            .setPositiveButton("保存", null)
            .setNegativeButton("取消", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val cfg = currentConfig()
                if (!AiSettingsStore.isConfigured(cfg)) {
                    result.text = "至少填写接口地址和模型"
                } else {
                    AiSettingsStore.save(activity, cfg)
                    onSaved(cfg)
                    dialog.dismiss()
                }
            }
        }
        dialog.show()
        try {
            dialog.window?.setLayout((activity.resources.displayMetrics.widthPixels * 0.92f).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
        } catch (_: Throwable) {
        }
    }
}

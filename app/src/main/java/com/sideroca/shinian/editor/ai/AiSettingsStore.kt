package com.sideroca.shinian.editor.ai

import android.content.Context
import com.sideroca.shinian.core.ai.AiProviderConfig
import com.sideroca.shinian.core.ai.ProviderPresets
import org.json.JSONObject

/** 本地保存 AI 厂商配置（API Key 只存本机 SharedPreferences，不上传、不写日志）。 */
object AiSettingsStore {
    private const val PREFS = "shinian_ai_settings"
    private const val KEY = "provider_config"

    fun load(ctx: Context): AiProviderConfig {
        val sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = sp.getString(KEY, "") ?: ""
        if (raw.isBlank()) return AiProviderConfig.fromPreset(ProviderPresets.qwen)
        return try {
            val o = JSONObject(raw)
            AiProviderConfig(
                baseUrl = o.optString("baseUrl", ""),
                apiKey = o.optString("apiKey", ""),
                model = o.optString("model", ""),
                thinkingLevel = o.optString("thinkingLevel", "off"),
                temperature = if (o.has("temperature") && !o.isNull("temperature")) o.optDouble("temperature").toFloat() else null,
                maxTokens = o.optInt("maxTokens", 8192),
                systemPrompt = o.optString("systemPrompt", ""),
                providerId = o.optString("providerId", "").takeIf { it.isNotEmpty() }
            )
        } catch (_: Throwable) {
            AiProviderConfig.fromPreset(ProviderPresets.qwen)
        }
    }

    fun save(ctx: Context, config: AiProviderConfig) {
        val o = JSONObject()
            .put("baseUrl", config.baseUrl)
            .put("apiKey", config.apiKey)
            .put("model", config.model)
            .put("thinkingLevel", config.thinkingLevel)
            .put("maxTokens", config.maxTokens)
            .put("systemPrompt", config.systemPrompt)
            .put("providerId", config.providerId ?: "")
        if (config.temperature == null) o.put("temperature", JSONObject.NULL)
        else o.put("temperature", config.temperature.toDouble())
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, o.toString()).apply()
    }

    fun isConfigured(config: AiProviderConfig): Boolean =
        config.baseUrl.trim().startsWith("http") && config.model.isNotBlank()
}

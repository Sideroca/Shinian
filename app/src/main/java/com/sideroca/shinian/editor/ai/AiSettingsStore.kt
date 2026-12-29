package com.sideroca.shinian.editor.ai

import android.content.Context
import com.sideroca.shinian.core.ai.AiProviderConfig
import com.sideroca.shinian.core.ai.ProviderPresets
import org.json.JSONArray
import org.json.JSONObject

/** 一个 AI 配置档案（多厂商/多 Key/多模型 profile）。 */
data class AiProfile(
    val id: String,
    val name: String,
    val config: AiProviderConfig
)

/** 本地保存 AI 厂商配置（API Key 只存本机 SharedPreferences，不上传、不写日志）。支持多配置档案。 */
object AiSettingsStore {
    private const val PREFS = "shinian_ai_settings"
    private const val KEY = "provider_config"
    private const val KEY_PROFILES = "profiles_json"
    private const val KEY_ACTIVE = "active_profile_id"

    private fun configToJson(config: AiProviderConfig): JSONObject {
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
        return o
    }

    private fun configFromJson(o: JSONObject): AiProviderConfig = AiProviderConfig(
        baseUrl = o.optString("baseUrl", ""),
        apiKey = o.optString("apiKey", ""),
        model = o.optString("model", ""),
        thinkingLevel = o.optString("thinkingLevel", "off"),
        temperature = if (o.has("temperature") && !o.isNull("temperature")) o.optDouble("temperature").toFloat() else null,
        maxTokens = o.optInt("maxTokens", 8192),
        systemPrompt = o.optString("systemPrompt", ""),
        providerId = o.optString("providerId", "").takeIf { it.isNotEmpty() }
    )

    private fun loadLegacy(ctx: Context): AiProviderConfig {
        val sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = sp.getString(KEY, "") ?: ""
        if (raw.isBlank()) return AiProviderConfig.fromPreset(ProviderPresets.qwen)
        return try {
            configFromJson(JSONObject(raw))
        } catch (_: Throwable) {
            AiProviderConfig.fromPreset(ProviderPresets.qwen)
        }
    }

    private fun readProfiles(ctx: Context): MutableList<AiProfile> {
        val sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = sp.getString(KEY_PROFILES, "") ?: ""
        val out = ArrayList<AiProfile>()
        if (raw.isNotBlank()) {
            try {
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("id", "").ifBlank { "p$i" }
                    val name = o.optString("name", "").ifBlank { "配置 ${i + 1}" }
                    val cfg = o.optJSONObject("config")?.let { configFromJson(it) } ?: continue
                    out.add(AiProfile(id, name, cfg))
                }
            } catch (_: Throwable) {}
        }
        if (out.isEmpty()) {
            out.add(AiProfile("default", "默认配置", loadLegacy(ctx)))
            writeProfiles(ctx, out)
            sp.edit().putString(KEY_ACTIVE, "default").apply()
        }
        return out
    }

    private fun writeProfiles(ctx: Context, list: List<AiProfile>) {
        val arr = JSONArray()
        for (p in list) {
            arr.put(
                JSONObject()
                    .put("id", p.id)
                    .put("name", p.name)
                    .put("config", configToJson(p.config))
            )
        }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_PROFILES, arr.toString()).apply()
    }

    fun profiles(ctx: Context): List<AiProfile> = readProfiles(ctx)

    fun activeProfileId(ctx: Context): String {
        val list = readProfiles(ctx)
        val id = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_ACTIVE, "") ?: ""
        return if (list.any { it.id == id }) id else list.first().id
    }

    fun load(ctx: Context): AiProviderConfig {
        val list = readProfiles(ctx)
        val id = activeProfileId(ctx)
        return list.firstOrNull { it.id == id }?.config ?: list.first().config
    }

    /** 保存当前激活档案的配置，并同步旧的单配置键，保持向后兼容。 */
    fun save(ctx: Context, config: AiProviderConfig) {
        val list = readProfiles(ctx)
        val id = activeProfileId(ctx)
        val idx = list.indexOfFirst { it.id == id }
        if (idx >= 0) list[idx] = list[idx].copy(config = config)
        else list.add(0, AiProfile(id, "默认配置", config))
        writeProfiles(ctx, list)
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY, configToJson(config).toString()).apply()
    }

    fun selectProfile(ctx: Context, id: String) {
        val list = readProfiles(ctx)
        val p = list.firstOrNull { it.id == id } ?: return
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_ACTIVE, id)
            .putString(KEY, configToJson(p.config).toString()).apply()
    }

    fun addProfile(ctx: Context, name: String, config: AiProviderConfig): String {
        val list = readProfiles(ctx)
        val id = "p_" + System.currentTimeMillis().toString(36)
        val nm = name.trim().ifBlank { "配置 ${list.size + 1}" }
        list.add(AiProfile(id, nm, config))
        writeProfiles(ctx, list)
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_ACTIVE, id)
            .putString(KEY, configToJson(config).toString()).apply()
        return id
    }

    fun renameProfile(ctx: Context, id: String, name: String) {
        val list = readProfiles(ctx)
        val idx = list.indexOfFirst { it.id == id }
        if (idx < 0) return
        val nm = name.trim().ifBlank { list[idx].name }
        list[idx] = list[idx].copy(name = nm)
        writeProfiles(ctx, list)
    }

    /** 删除档案；至少保留一个，删除当前档案时自动切到第一个。 */
    fun deleteProfile(ctx: Context, id: String): Boolean {
        val list = readProfiles(ctx)
        if (list.size <= 1) return false
        val idx = list.indexOfFirst { it.id == id }
        if (idx < 0) return false
        list.removeAt(idx)
        writeProfiles(ctx, list)
        val active = activeProfileId(ctx)
        if (active == id) {
            val next = list.first()
            selectProfile(ctx, next.id)
        }
        return true
    }

    fun isConfigured(config: AiProviderConfig): Boolean =
        config.baseUrl.trim().startsWith("http") && config.model.isNotBlank()
}

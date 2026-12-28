package com.sideroca.shinian.core.ai

/**
 * AI 客户端运行时配置（纯数据，不依赖 Android）。
 *
 * @param baseUrl 接口地址。既可以填完整 /chat/completions 地址（预设默认），
 *                也可以填到 /v1 等版本根路径，由 [chatCompletionsUrl] 自动补尾部。
 * @param thinkingLevel 统一档位值（off/on/low/high/max/auto/min/mid 等，取自预设 levels）。
 * @param temperature null = 不发送；>= 0 时按原值发送。
 * @param maxTokens <= 0 = 不发送上限。
 * @param systemPrompt 系统提示词；qwen-mt 特化模型下会转为 translation_options.domains。
 */
data class AiProviderConfig(
    val baseUrl: String = "",
    val apiKey: String = "",
    val model: String = "",
    val thinkingLevel: String = "off",
    val temperature: Float? = null,
    val maxTokens: Int = 8192,
    val systemPrompt: String = "",
    val providerId: String? = null
) {
    val preset: ProviderPreset?
        get() = ProviderPresets.byId(providerId.orEmpty()) ?: ProviderPresets.match(baseUrl)

    fun isQwenMt(): Boolean =
        model.trim().startsWith("qwen-mt", ignoreCase = true)

    fun isAzure(): Boolean =
        baseUrl.contains("azure", ignoreCase = true)

    /** 解析实际请求地址：已有 /chat/completions 尾巴则原样使用，否则补齐。 */
    fun chatCompletionsUrl(): String {
        val u = baseUrl.trim()
        if (u.isEmpty()) return u
        if (u.contains("/chat/completions", ignoreCase = true)) return u
        return u.trimEnd('/') + "/chat/completions"
    }

    companion object {
        fun fromPreset(
            preset: ProviderPreset,
            apiKey: String = "",
            model: String = preset.models.firstOrNull().orEmpty(),
            thinkingLevel: String = preset.defaultThinkingLevel,
            temperature: Float? = null,
            maxTokens: Int = 8192,
            systemPrompt: String = ""
        ): AiProviderConfig = AiProviderConfig(
            baseUrl = preset.baseUrl,
            apiKey = apiKey,
            model = model,
            thinkingLevel = thinkingLevel,
            temperature = temperature,
            maxTokens = maxTokens,
            systemPrompt = systemPrompt,
            providerId = preset.id
        )
    }
}

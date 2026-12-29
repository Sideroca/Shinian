package com.sideroca.shinian.core.ai

/** OpenAI 兼容 tool_calls 单项。 */
data class AiToolCall(
    val id: String,
    val name: String,
    val arguments: String
)

/** 对话消息（OpenAI chat 格式，支持 assistant tool_calls 与 tool 结果消息）。 */
data class AiMessage(
    val role: String,
    val content: String,
    val toolCalls: List<AiToolCall> = emptyList(),
    val toolCallId: String? = null,
    val name: String? = null,
    /** 多模态图片 data URL（data:image/jpeg;base64,...）；仅 user 消息使用。 */
    val images: List<String> = emptyList()
)

/**
 * 请求退让层级（400 容错）：
 * - FULL：完整参数（stream_options / max_tokens / temperature / thinking）
 * - NO_MAX_TOKENS：去掉 max_tokens 与 stream_options，保留 temperature/thinking
 * - MINIMAL：只保留 model / stream / messages（qwen-mt 额外保留 translation_options）
 */
enum class RequestTier {
    FULL,
    NO_MAX_TOKENS,
    MINIMAL
}

/** 构造完成的 HTTP 请求。 */
data class BuiltAiRequest(
    val url: String,
    val headers: Map<String, String>,
    val body: String,
    val tier: RequestTier,
    val sentStreamOptions: Boolean,
    val sentMaxTokens: Boolean
)

/**
 * stream_options.include_usage 支持策略（对齐闪译 TranslateEngine）：
 * 仅已知支持的服务商发送；某个「地址+模型」因 stream_options 被 400 拒绝过，
 * 以后自动不再携带。
 */
class StreamUsagePolicy {
    private val blocked = java.util.Collections.synchronizedSet(HashSet<String>())

    fun isBlocked(url: String, model: String): Boolean =
        blocked.contains(key(url, model))

    fun allow(url: String, model: String): Boolean =
        supportsStreamUsage(url) && !isBlocked(url, model)

    fun markBlocked(url: String, model: String) {
        blocked.add(key(url, model))
    }

    fun clear() {
        blocked.clear()
    }

    private fun key(url: String, model: String): String =
        url.trim().lowercase() + "|" + model.trim().lowercase()

    companion object {
        /** 已知支持 OpenAI `stream_options.include_usage` 的服务商；其余不发，避免被 400。 */
        fun supportsStreamUsage(url: String): Boolean {
            val u = url.lowercase()
            return u.contains("openai.com") ||
                u.contains("dashscope") || u.contains("aliyun") ||
                u.contains("deepseek.com")
        }
    }
}

object AiRequestBuilder {

    fun build(
        config: AiProviderConfig,
        messages: List<AiMessage>,
        stream: Boolean = true,
        tier: RequestTier = RequestTier.FULL,
        includeStreamOptions: Boolean = true,
        streamUsagePolicy: StreamUsagePolicy? = null,
        maxTokensOverride: Int? = null,
        tools: List<Map<String, Any?>>? = null
    ): BuiltAiRequest = buildInternal(
        config = config,
        messages = messages,
        stream = stream,
        tier = tier,
        includeStreamOptions = includeStreamOptions,
        streamUsagePolicy = streamUsagePolicy,
        maxTokens = maxTokensOverride ?: config.maxTokens,
        useSystemPrompt = true,
        tools = tools
    )

    /** 连接测试用：非流式、8 token 上限、只发一条 "hi"。 */
    fun buildConnectionProbe(config: AiProviderConfig): BuiltAiRequest = buildInternal(
        config = config,
        messages = listOf(AiMessage("user", "hi")),
        stream = false,
        tier = RequestTier.FULL,
        includeStreamOptions = false,
        streamUsagePolicy = null,
        maxTokens = 8,
        useSystemPrompt = false,
        tools = null
    )

    /** 400 后下一档退让；MINIMAL 后返回 null（不再重试）。 */
    fun fallbackTier(tier: RequestTier): RequestTier? = when (tier) {
        RequestTier.FULL -> RequestTier.NO_MAX_TOKENS
        RequestTier.NO_MAX_TOKENS -> RequestTier.MINIMAL
        RequestTier.MINIMAL -> null
    }

    fun headers(config: AiProviderConfig, stream: Boolean): Map<String, String> {
        val h = linkedMapOf(
            "Content-Type" to "application/json; charset=utf-8",
            "Authorization" to "Bearer ${config.apiKey}",
            "Accept" to if (stream) "text/event-stream" else "application/json"
        )
        // Azure OpenAI 额外需要 api-key 头（保留 Authorization 兼容其余代理）
        if (config.isAzure()) h["api-key"] = config.apiKey
        return h
    }

    private fun buildInternal(
        config: AiProviderConfig,
        messages: List<AiMessage>,
        stream: Boolean,
        tier: RequestTier,
        includeStreamOptions: Boolean,
        streamUsagePolicy: StreamUsagePolicy?,
        maxTokens: Int,
        useSystemPrompt: Boolean,
        tools: List<Map<String, Any?>>? = null
    ): BuiltAiRequest {
        val url = config.chatCompletionsUrl()
        val isMt = config.isQwenMt()
        val body = linkedMapOf<String, Any?>()
        body["model"] = config.model
        body["stream"] = stream

        // stream_options：仅流式 + FULL + 服务商白名单 + 未被 400 拉黑
        val streamUsageSupported = streamUsagePolicy?.allow(url, config.model)
            ?: StreamUsagePolicy.supportsStreamUsage(url)
        val sendStreamOptions = stream && tier == RequestTier.FULL &&
            includeStreamOptions && streamUsageSupported
        if (sendStreamOptions) {
            body["stream_options"] = linkedMapOf("include_usage" to true)
        }

        // max_tokens：OpenAI 新系用 max_completion_tokens，其余用 max_tokens
        var sentMaxTokens = false
        if (tier == RequestTier.FULL && maxTokens > 0) {
            val key = if (url.contains("openai.com", ignoreCase = true))
                "max_completion_tokens" else "max_tokens"
            body[key] = maxTokens
            sentMaxTokens = true
        }

        if (tier != RequestTier.MINIMAL) {
            config.temperature?.let { body["temperature"] = it.toDouble() }
        }

        val systemFromMessages = messages.firstOrNull { it.role == "system" }?.content
        val effectiveSystem = when {
            !useSystemPrompt -> ""
            config.systemPrompt.isNotBlank() -> config.systemPrompt
            else -> systemFromMessages.orEmpty()
        }

        if (isMt) {
            // 千问翻译特化模型：无思考概念；仅 user 消息；配置走 translation_options
            val opts = linkedMapOf<String, Any?>(
                "source_lang" to "auto",
                "target_lang" to "Chinese"
            )
            if (effectiveSystem.isNotBlank()) opts["domains"] = effectiveSystem
            body["translation_options"] = opts
            val nonSystem = messages.filter { it.role != "system" }
            body["messages"] = nonSystem.map {
                linkedMapOf<String, Any?>("role" to it.role, "content" to it.content)
            }
        } else {
            // 思考参数：仅已知服务商注入，自定义接口零影响；MINIMAL 时不发
            if (tier != RequestTier.MINIMAL) applyThinking(body, config, url)

            val msgList = mutableListOf<Map<String, Any?>>()
            val hasSystemMessage = messages.any { it.role == "system" }
            if (useSystemPrompt && config.systemPrompt.isNotBlank() && !hasSystemMessage) {
                msgList.add(linkedMapOf("role" to "system", "content" to config.systemPrompt))
            }
            messages.forEach { m ->
                val o = linkedMapOf<String, Any?>("role" to m.role)
                if (m.role == "tool") {
                    o["content"] = m.content
                    if (!m.toolCallId.isNullOrBlank()) o["tool_call_id"] = m.toolCallId
                    if (!m.name.isNullOrBlank()) o["name"] = m.name
                } else if (m.role == "assistant" && m.toolCalls.isNotEmpty()) {
                    if (m.content.isNotEmpty()) o["content"] = m.content
                    o["tool_calls"] = m.toolCalls.map { tc ->
                        linkedMapOf(
                            "id" to tc.id,
                            "type" to "function",
                            "function" to linkedMapOf("name" to tc.name, "arguments" to tc.arguments)
                        )
                    }
                } else if (m.role == "user" && m.images.isNotEmpty()) {
                    val parts = ArrayList<Map<String, Any?>>()
                    if (m.content.isNotBlank()) parts.add(mapOf("type" to "text", "text" to m.content))
                    for (img in m.images) {
                        parts.add(
                            mapOf(
                                "type" to "image_url",
                                "image_url" to mapOf("url" to img)
                            )
                        )
                    }
                    o["content"] = parts
                } else {
                    o["content"] = m.content
                }
                msgList.add(o)
            }
            body["messages"] = msgList
            if (!tools.isNullOrEmpty() && tier != RequestTier.MINIMAL) {
                body["tools"] = tools
            }
        }

        return BuiltAiRequest(
            url = url,
            headers = headers(config, stream),
            body = AiJson.stringify(body),
            tier = tier,
            sentStreamOptions = sendStreamOptions,
            sentMaxTokens = sentMaxTokens
        )
    }

    /**
     * 思考档位 → 各家真实参数（对齐闪译 TranslateEngine.translate）：
     * - DashScope / 百炼：enable_thinking (bool)
     * - 火山方舟：thinking { type: auto|enabled|disabled }
     * - 智谱 GLM：thinking { type } + reasoning_effort；glm-5 系强制思考，
     *   选「关」降级为 enabled + low 避免 400
     * - DeepSeek：thinking { type } + reasoning_effort (low/high/max)
     * - Kimi：thinking { type: disabled|enabled }
     * - OpenAI：reasoning_effort (min->minimal, max->high, 其余->medium)
     */
    private fun applyThinking(
        body: MutableMap<String, Any?>,
        config: AiProviderConfig,
        url: String
    ) {
        val lvl = config.thinkingLevel.trim().lowercase()
        val u = url
        when {
            u.contains("dashscope", ignoreCase = true) || u.contains("aliyun", ignoreCase = true) -> {
                body["enable_thinking"] = lvl != "off"
            }
            u.contains("volces.com", ignoreCase = true) -> {
                body["thinking"] = linkedMapOf(
                    "type" to when (lvl) {
                        "auto" -> "auto"
                        "on" -> "enabled"
                        else -> "disabled"
                    }
                )
            }
            u.contains("bigmodel.cn", ignoreCase = true) -> {
                val glm5 = config.model.trim().startsWith("glm-5", ignoreCase = true)
                if (lvl == "off" && !glm5) {
                    body["thinking"] = linkedMapOf("type" to "disabled")
                } else {
                    body["thinking"] = linkedMapOf("type" to "enabled")
                    val eff = when (lvl) {
                        "low", "high", "max" -> lvl
                        "off" -> "low" // glm-5 系强制思考：关 → 最低强度
                        else -> null
                    }
                    if (eff != null) body["reasoning_effort"] = eff
                }
            }
            u.contains("deepseek.com", ignoreCase = true) -> {
                when (lvl) {
                    "low", "high", "max" -> {
                        body["thinking"] = linkedMapOf("type" to "enabled")
                        body["reasoning_effort"] = lvl
                    }
                    "off" -> body["thinking"] = linkedMapOf("type" to "disabled")
                    // 其他未知档位：不发思考参数（交给服务端默认）
                }
            }
            u.contains("moonshot.cn", ignoreCase = true) -> {
                body["thinking"] = linkedMapOf(
                    "type" to if (lvl == "off") "disabled" else "enabled"
                )
            }
            u.contains("openai.com", ignoreCase = true) -> {
                body["reasoning_effort"] = when (lvl) {
                    "min" -> "minimal"
                    "max" -> "high"
                    else -> "medium"
                }
            }
        }
    }
}

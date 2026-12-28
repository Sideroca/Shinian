package com.sideroca.shinian.core.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiProviderAdapterTest {

    private fun bodyOf(req: BuiltAiRequest): Map<String, Any?> =
        AiJson.obj(AiJson.parse(req.body)) ?: error("bad body: ${req.body}")

    private fun cfg(
        preset: ProviderPreset,
        model: String = preset.models.firstOrNull().orEmpty(),
        level: String = preset.defaultThinkingLevel
    ) = AiProviderConfig.fromPreset(preset, apiKey = "sk-test", model = model, thinkingLevel = level)

    private fun msgs(vararg content: String) = listOf(AiMessage("user", content.joinToString("")))

    private fun thinkingType(body: Map<String, Any?>): String? =
        AiJson.str(AiJson.obj(body["thinking"]), "type")

    @Test
    fun presetsMatchDomainsAndExposeLevels() {
        assertEquals(
            listOf("qwen", "deepseek", "doubao", "glm", "kimi", "openai", "custom"),
            ProviderPresets.all.map { it.id }
        )
        assertEquals("qwen", ProviderPresets.match(ProviderPresets.qwen.baseUrl)?.id)
        assertEquals("deepseek", ProviderPresets.match("https://api.deepseek.com/chat/completions")?.id)
        assertEquals("doubao", ProviderPresets.match("https://ark.cn-beijing.volces.com/api/v3/chat/completions")?.id)
        assertEquals("glm", ProviderPresets.match("https://open.bigmodel.cn/api/paas/v4/chat/completions")?.id)
        assertEquals("kimi", ProviderPresets.match("https://api.moonshot.cn/v1/chat/completions")?.id)
        assertEquals("openai", ProviderPresets.match("https://api.openai.com/v1/chat/completions")?.id)
        assertNull(ProviderPresets.match("https://my-own-proxy.example/v1/chat/completions"))

        assertEquals(listOf("off", "on"), ProviderPresets.qwen.levels.map { it.value })
        assertEquals(listOf("off", "low", "high", "max"), ProviderPresets.deepseek.levels.map { it.value })
        assertEquals(listOf("off", "auto", "on"), ProviderPresets.doubao.levels.map { it.value })
        assertEquals(listOf("off", "low", "high", "max"), ProviderPresets.glm.levels.map { it.value })
        assertEquals(listOf("off", "on"), ProviderPresets.kimi.levels.map { it.value })
        assertEquals(listOf("min", "mid", "max"), ProviderPresets.openai.levels.map { it.value })
        assertTrue(ProviderPresets.custom.levels.isEmpty())

        val fromPreset = AiProviderConfig.fromPreset(ProviderPresets.deepseek, apiKey = "k")
        assertEquals("deepseek-v4.1-flash-expires-on-0910", fromPreset.model)
        assertEquals("off", fromPreset.thinkingLevel)
        assertEquals("deepseek", fromPreset.providerId)
    }

    @Test
    fun chatUrlGetsCompletionsTailOnlyWhenMissing() {
        assertEquals(
            "https://api.openai.com/v1/chat/completions",
            AiProviderConfig(baseUrl = "https://api.openai.com/v1").chatCompletionsUrl()
        )
        assertEquals(
            "https://api.openai.com/v1/chat/completions",
            AiProviderConfig(baseUrl = "https://api.openai.com/v1/chat/completions").chatCompletionsUrl()
        )
        assertEquals(
            "https://api.deepseek.com/chat/completions",
            AiProviderConfig(baseUrl = "https://api.deepseek.com/").chatCompletionsUrl()
        )
    }

    @Test
    fun qwenUsesEnableThinkingAndQwenMtUsesTranslationProtocol() {
        val on = bodyOf(AiRequestBuilder.build(cfg(ProviderPresets.qwen, "qwen3.8-flash", "on"), msgs("hi")))
        assertEquals(true, on["enable_thinking"])
        val off = bodyOf(AiRequestBuilder.build(cfg(ProviderPresets.qwen, "qwen3.8-flash", "off"), msgs("hi")))
        assertEquals(false, off["enable_thinking"])

        val mtConfig = AiProviderConfig.fromPreset(
            ProviderPresets.qwen,
            apiKey = "k",
            model = "qwen-mt-flash",
            thinkingLevel = "on",
            systemPrompt = "游戏术语"
        )
        val mt = bodyOf(AiRequestBuilder.build(mtConfig, msgs("hello"), stream = true))
        assertNull(mt["enable_thinking"])
        assertNull(mt["thinking"])
        val opts = AiJson.obj(mt["translation_options"])!!
        assertEquals("auto", opts["source_lang"])
        assertEquals("Chinese", opts["target_lang"])
        assertEquals("游戏术语", opts["domains"])
        val messages = AiJson.arr(mt["messages"])!!
        assertEquals(1, messages.size)
        assertEquals("user", AiJson.str(AiJson.obj(messages[0]), "role"))
        assertEquals("hello", AiJson.str(AiJson.obj(messages[0]), "content"))
    }

    @Test
    fun deepseekThinkingMapping() {
        for (lvl in listOf("low", "high", "max")) {
            val body = bodyOf(AiRequestBuilder.build(cfg(ProviderPresets.deepseek, level = lvl), msgs("hi")))
            assertEquals("enabled", thinkingType(body))
            assertEquals(lvl, body["reasoning_effort"])
        }
        val off = bodyOf(AiRequestBuilder.build(cfg(ProviderPresets.deepseek, level = "off"), msgs("hi")))
        assertEquals("disabled", thinkingType(off))
        assertNull(off["reasoning_effort"])

        val unknown = bodyOf(AiRequestBuilder.build(cfg(ProviderPresets.deepseek, level = "on"), msgs("hi")))
        assertNull(unknown["thinking"])
        assertNull(unknown["reasoning_effort"])
    }

    @Test
    fun doubaoThinkingMapping() {
        val off = bodyOf(AiRequestBuilder.build(cfg(ProviderPresets.doubao, level = "off"), msgs("hi")))
        assertEquals("disabled", thinkingType(off))
        val auto = bodyOf(AiRequestBuilder.build(cfg(ProviderPresets.doubao, level = "auto"), msgs("hi")))
        assertEquals("auto", thinkingType(auto))
        val on = bodyOf(AiRequestBuilder.build(cfg(ProviderPresets.doubao, level = "on"), msgs("hi")))
        assertEquals("enabled", thinkingType(on))
    }

    @Test
    fun glmThinkingMappingIncludingForcedGlm5() {
        val flashOff = bodyOf(
            AiRequestBuilder.build(cfg(ProviderPresets.glm, model = "glm-4.5-flash", level = "off"), msgs("hi"))
        )
        assertEquals("disabled", thinkingType(flashOff))
        assertNull(flashOff["reasoning_effort"])

        val flashHigh = bodyOf(
            AiRequestBuilder.build(cfg(ProviderPresets.glm, model = "glm-4.5-flash", level = "high"), msgs("hi"))
        )
        assertEquals("enabled", thinkingType(flashHigh))
        assertEquals("high", flashHigh["reasoning_effort"])

        val glm5Off = bodyOf(
            AiRequestBuilder.build(cfg(ProviderPresets.glm, model = "glm-5.3", level = "off"), msgs("hi"))
        )
        assertEquals("enabled", thinkingType(glm5Off))
        assertEquals("low", glm5Off["reasoning_effort"])

        val glm5Max = bodyOf(
            AiRequestBuilder.build(cfg(ProviderPresets.glm, model = "glm-5.3", level = "max"), msgs("hi"))
        )
        assertEquals("enabled", thinkingType(glm5Max))
        assertEquals("max", glm5Max["reasoning_effort"])

        val glm5Unknown = bodyOf(
            AiRequestBuilder.build(cfg(ProviderPresets.glm, model = "glm-5.3", level = "on"), msgs("hi"))
        )
        assertEquals("enabled", thinkingType(glm5Unknown))
        assertNull(glm5Unknown["reasoning_effort"])
    }

    @Test
    fun kimiAndOpenaiThinkingMapping() {
        val kimiOff = bodyOf(AiRequestBuilder.build(cfg(ProviderPresets.kimi, level = "off"), msgs("hi")))
        assertEquals("disabled", thinkingType(kimiOff))
        val kimiOn = bodyOf(AiRequestBuilder.build(cfg(ProviderPresets.kimi, level = "on"), msgs("hi")))
        assertEquals("enabled", thinkingType(kimiOn))

        assertEquals(
            "minimal",
            bodyOf(AiRequestBuilder.build(cfg(ProviderPresets.openai, level = "min"), msgs("hi")))["reasoning_effort"]
        )
        assertEquals(
            "medium",
            bodyOf(AiRequestBuilder.build(cfg(ProviderPresets.openai, level = "mid"), msgs("hi")))["reasoning_effort"]
        )
        assertEquals(
            "high",
            bodyOf(AiRequestBuilder.build(cfg(ProviderPresets.openai, level = "max"), msgs("hi")))["reasoning_effort"]
        )
    }

    @Test
    fun customEndpointGetsNoThinkingParameters() {
        val custom = AiProviderConfig(
            baseUrl = "https://my-proxy.example/v1/chat/completions",
            apiKey = "k",
            model = "local-model",
            thinkingLevel = "high"
        )
        val body = bodyOf(AiRequestBuilder.build(custom, msgs("hi")))
        assertFalse(body.containsKey("thinking"))
        assertFalse(body.containsKey("reasoning_effort"))
        assertFalse(body.containsKey("enable_thinking"))
    }

    @Test
    fun maxTokensAndTemperatureDifferences() {
        val openai = bodyOf(
            AiRequestBuilder.build(
                cfg(ProviderPresets.openai).copy(maxTokens = 2048, temperature = 0.7f),
                msgs("hi")
            )
        )
        assertEquals(2048L, (openai["max_completion_tokens"] as Number).toLong())
        assertFalse(openai.containsKey("max_tokens"))
        assertEquals(0.7, (openai["temperature"] as Number).toDouble(), 0.0001)

        val deepseek = bodyOf(
            AiRequestBuilder.build(
                cfg(ProviderPresets.deepseek).copy(maxTokens = 2048, temperature = null),
                msgs("hi")
            )
        )
        assertEquals(2048L, (deepseek["max_tokens"] as Number).toLong())
        assertFalse(deepseek.containsKey("max_completion_tokens"))
        assertFalse(deepseek.containsKey("temperature"))

        val noMax = bodyOf(
            AiRequestBuilder.build(
                cfg(ProviderPresets.deepseek).copy(maxTokens = 0, temperature = 0f),
                msgs("hi")
            )
        )
        assertFalse(noMax.containsKey("max_tokens"))
        assertFalse(noMax.containsKey("max_completion_tokens"))
        assertEquals(0.0, (noMax["temperature"] as Number).toDouble(), 0.0001)
    }

    @Test
    fun streamOptionsOnlyForKnownProvidersAndRespectsBlocklist() {
        assertTrue(StreamUsagePolicy.supportsStreamUsage("https://api.openai.com/v1/chat/completions"))
        assertTrue(StreamUsagePolicy.supportsStreamUsage("https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions"))
        assertTrue(StreamUsagePolicy.supportsStreamUsage("https://api.deepseek.com/chat/completions"))
        assertFalse(StreamUsagePolicy.supportsStreamUsage("https://ark.cn-beijing.volces.com/api/v3/chat/completions"))
        assertFalse(StreamUsagePolicy.supportsStreamUsage("https://open.bigmodel.cn/api/paas/v4/chat/completions"))
        assertFalse(StreamUsagePolicy.supportsStreamUsage("https://api.moonshot.cn/v1/chat/completions"))

        val qwenReq = AiRequestBuilder.build(cfg(ProviderPresets.qwen, "qwen3.8-flash", "off"), msgs("hi"))
        assertTrue(qwenReq.sentStreamOptions)
        val qwenBody = bodyOf(qwenReq)
        assertEquals(true, AiJson.obj(qwenBody["stream_options"])?.get("include_usage"))

        val doubaoBody = bodyOf(AiRequestBuilder.build(cfg(ProviderPresets.doubao), msgs("hi")))
        assertFalse(doubaoBody.containsKey("stream_options"))

        val nonStream = AiRequestBuilder.build(cfg(ProviderPresets.qwen, "qwen3.8-flash", "off"), msgs("hi"), stream = false)
        assertFalse(nonStream.sentStreamOptions)
        assertFalse(bodyOf(nonStream).containsKey("stream_options"))

        val policy = StreamUsagePolicy()
        policy.markBlocked(ProviderPresets.qwen.baseUrl, "qwen3.8-flash")
        val blockedReq = AiRequestBuilder.build(
            cfg(ProviderPresets.qwen, "qwen3.8-flash", "off"),
            msgs("hi"),
            streamUsagePolicy = policy
        )
        assertFalse(blockedReq.sentStreamOptions)
        assertFalse(bodyOf(blockedReq).containsKey("stream_options"))
    }

    @Test
    fun requestTiersDropOptionalParametersOn400() {
        val config = cfg(ProviderPresets.qwen, "qwen3.8-flash", "high").copy(
            temperature = 0.2f,
            maxTokens = 4096
        )
        val full = bodyOf(AiRequestBuilder.build(config, msgs("hi"), tier = RequestTier.FULL))
        assertTrue(full.containsKey("stream_options"))
        assertTrue(full.containsKey("max_tokens"))
        assertTrue(full.containsKey("temperature"))
        assertTrue(full.containsKey("enable_thinking"))

        val noMax = bodyOf(AiRequestBuilder.build(config, msgs("hi"), tier = RequestTier.NO_MAX_TOKENS))
        assertFalse(noMax.containsKey("stream_options"))
        assertFalse(noMax.containsKey("max_tokens"))
        assertTrue(noMax.containsKey("temperature"))
        assertTrue(noMax.containsKey("enable_thinking"))

        val minimal = bodyOf(AiRequestBuilder.build(config, msgs("hi"), tier = RequestTier.MINIMAL))
        assertFalse(minimal.containsKey("stream_options"))
        assertFalse(minimal.containsKey("max_tokens"))
        assertFalse(minimal.containsKey("temperature"))
        assertFalse(minimal.containsKey("enable_thinking"))
        assertEquals("qwen3.8-flash", minimal["model"])
        assertEquals(true, minimal["stream"])
        assertNotNull(minimal["messages"])

        assertEquals(RequestTier.NO_MAX_TOKENS, AiRequestBuilder.fallbackTier(RequestTier.FULL))
        assertEquals(RequestTier.MINIMAL, AiRequestBuilder.fallbackTier(RequestTier.NO_MAX_TOKENS))
        assertNull(AiRequestBuilder.fallbackTier(RequestTier.MINIMAL))
    }

    @Test
    fun headersAndSystemPromptAndJsonEscaping() {
        val config = cfg(ProviderPresets.openai).copy(systemPrompt = "规则 \"引号\"\n换行")
        val req = AiRequestBuilder.build(config, msgs("hi"), stream = true)
        assertEquals("Bearer sk-test", req.headers["Authorization"])
        assertEquals("text/event-stream", req.headers["Accept"])
        assertEquals("application/json; charset=utf-8", req.headers["Content-Type"])
        assertNull(req.headers["api-key"])

        val body = bodyOf(req)
        val messages = AiJson.arr(body["messages"])!!
        assertEquals(2, messages.size)
        assertEquals("system", AiJson.str(AiJson.obj(messages[0]), "role"))
        assertEquals("规则 \"引号\"\n换行", AiJson.str(AiJson.obj(messages[0]), "content"))

        val withExistingSystem = AiRequestBuilder.build(
            config,
            listOf(AiMessage("system", "已有系统"), AiMessage("user", "hi"))
        )
        val msgs2 = AiJson.arr(bodyOf(withExistingSystem)["messages"])!!
        assertEquals(2, msgs2.size)
        assertEquals("已有系统", AiJson.str(AiJson.obj(msgs2[0]), "content"))

        val azure = config.copy(baseUrl = "https://demo.openai.azure.com/openai/deployments/x/chat/completions?api-version=1")
        val azureReq = AiRequestBuilder.build(azure, msgs("hi"), stream = false)
        assertEquals("sk-test", azureReq.headers["api-key"])
        assertEquals("application/json", azureReq.headers["Accept"])
    }

    @Test
    fun sseParserHandlesDeltasUsageAndDone() {
        val parser = AiStreamParser()
        val d1 = parser.feedLine("""data: {"choices":[{"delta":{"content":"你"}}]}""")
        val d2 = parser.feedLine("""data: {"choices":[{"delta":{"content":"好"}}]}""")
        val usageLine = parser.feedLine(
            """data: {"choices":[],"usage":{"prompt_tokens":10,"completion_tokens":2,"total_tokens":12}}"""
        )
        val done = parser.feedLine("data: [DONE]")
        val afterDone = parser.feedLine("""data: {"choices":[{"delta":{"content":"忽略"}}]}""")
        assertEquals("你", d1)
        assertEquals("好", d2)
        assertEquals("", usageLine)
        assertEquals("", done)
        assertEquals("", afterDone)
        assertTrue(parser.sawDone)
        assertEquals("", parser.finish())
        assertEquals(AiUsage(10, 2, 12), parser.lastUsage)
    }

    @Test
    fun ndjsonParserAndUsageInputOutputFallback() {
        val parser = AiStreamParser()
        assertEquals("A", parser.feedLine("""{"message":{"content":"A"}}"""))
        assertEquals("B", parser.feedLine("""{"message":{"content":"B"},"usage":{"input_tokens":3,"output_tokens":4}}"""))
        assertEquals("", parser.finish())
        assertEquals(AiUsage(3, 4, 7), parser.lastUsage)
    }

    @Test
    fun wholeJsonFallbackParsesPrettyPrintedResponseAndUsage() {
        val raw = """
            {
              "choices": [
                {
                  "message": {
                    "role": "assistant",
                    "content": "整包内容"
                  }
                }
              ],
              "usage": {"prompt_tokens": 5, "completion_tokens": 6, "total_tokens": 11}
            }
        """.trimIndent()
        val parser = AiStreamParser()
        for (line in raw.lines()) assertEquals("", parser.feedLine(line))
        assertEquals("整包内容", parser.finish())
        assertEquals(AiUsage(5, 6, 11), parser.lastUsage)
    }

    @Test
    fun tolerantTextExtractionCoversOllamaGeminiAndContentParts() {
        assertEquals("resp", AiStreamParser.parseDelta("""{"response":"resp"}"""))
        assertEquals("msg", AiStreamParser.parseDelta("""{"message":{"content":"msg"}}"""))
        assertEquals("text", AiStreamParser.parseDelta("""{"choices":[{"text":"text"}]}"""))
        assertEquals("msg2", AiStreamParser.parseDelta("""{"choices":[{"message":{"content":"msg2"}}]}"""))
        assertEquals(
            "ab",
            AiStreamParser.parseDelta(
                """{"candidates":[{"content":{"parts":[{"text":"a"},{"text":"b"}]}}]}"""
            )
        )
        assertEquals(
            "数组",
            AiStreamParser.parseDelta("""{"choices":[{"delta":{"content":[{"type":"text","text":"数组"}]}}]}""")
        )
        assertEquals("", AiStreamParser.parseDelta("not json"))
        assertEquals("", AiStreamParser.parseDelta("""{"choices":[{"delta":{"content":null}}]}"""))
    }

    @Test
    fun usageParserHandlesNullAndZero() {
        assertNull(AiStreamParser.parseUsageFromData("""{"usage":null}"""))
        assertNull(AiStreamParser.parseUsageFromData("""{"usage":{"prompt_tokens":0,"completion_tokens":0,"total_tokens":0}}"""))
        assertEquals(
            AiUsage(2, 3, 5),
            AiStreamParser.parseUsageFromData("""{"usage":{"input_tokens":2,"output_tokens":3}}""")
        )
    }

    @Test
    fun connectionProbeIsNonStreamSmallAndModelAware() {
        val openai = AiRequestBuilder.buildConnectionProbe(
            cfg(ProviderPresets.openai).copy(systemPrompt = "不应出现在探针")
        )
        assertEquals("application/json", openai.headers["Accept"])
        val body = bodyOf(openai)
        assertEquals(false, body["stream"])
        assertEquals(8L, (body["max_completion_tokens"] as Number).toLong())
        assertFalse(body.containsKey("stream_options"))
        val messages = AiJson.arr(body["messages"])!!
        assertEquals(1, messages.size)
        assertEquals("hi", AiJson.str(AiJson.obj(messages[0]), "content"))

        val mt = bodyOf(
            AiRequestBuilder.buildConnectionProbe(
                AiProviderConfig(baseUrl = ProviderPresets.qwen.baseUrl, apiKey = "k", model = "qwen-mt-plus")
            )
        )
        assertNotNull(mt["translation_options"])
        assertNotNull(mt["max_tokens"])
    }
}

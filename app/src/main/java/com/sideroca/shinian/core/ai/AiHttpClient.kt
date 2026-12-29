package com.sideroca.shinian.core.ai

import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

/** 连接测试结果。 */
data class ConnectionTestResult(
    val success: Boolean,
    val message: String,
    val httpCode: Int? = null,
    val elapsedMs: Long = 0
)

/**
 * 纯 JDK HttpURLConnection 的 AI 客户端（不新增任何依赖，不依赖 Android 类）。
 *
 * 特性：
 * - OpenAI 兼容 SSE / NDJSON / 整包 JSON 流式读取
 * - 取消：disconnect + 标志位，回调 onDone(null)
 * - 400 自动退让：先尝试去掉 stream_options，再去掉 max_tokens，最后退到最小请求
 * - 连接测试：非流式 8 token 小请求
 *
 * 回调运行在后台线程，调用方自行切回主线程。
 */
class AiHttpClient(
    private val connectTimeoutMs: Int = 8_000,
    private val readTimeoutMs: Int = 60_000
) {

    /** 一次请求的句柄，可随时取消。 */
    class RequestHandle internal constructor() {
        @Volatile
        private var cancelled = false

        @Volatile
        private var connection: HttpURLConnection? = null

        val isCancelled: Boolean get() = cancelled

        internal fun attach(c: HttpURLConnection?) {
            connection = c
            if (cancelled) {
                try {
                    c?.disconnect()
                } catch (_: Exception) {
                }
            }
        }

        fun cancel() {
            cancelled = true
            try {
                connection?.disconnect()
            } catch (_: Exception) {
            }
        }
    }

    private val streamUsagePolicy = StreamUsagePolicy()

    /** 清理 stream_options 的 400 拉黑记录（切换配置/测试用）。 */
    fun resetStreamUsageBlocks() {
        streamUsagePolicy.clear()
    }

    /**
     * 异步流式请求。返回句柄可用于取消。
     * 成功/取消都会回调 onDone(null)；失败回调 onDone(IOException/其他异常)。
     */
    fun stream(
        config: AiProviderConfig,
        messages: List<AiMessage>,
        onDelta: (String) -> Unit,
        onUsage: (AiUsage) -> Unit = {},
        onDone: (Throwable?) -> Unit,
        tools: List<Map<String, Any?>>? = null,
        onToolCalls: (List<AiToolCall>) -> Unit = {}
    ): RequestHandle {
        val handle = RequestHandle()
        val thread = Thread({
            runStream(handle, config, messages, onDelta, onUsage, onDone, tools, onToolCalls)
        }, "shinian-ai-stream")
        thread.isDaemon = true
        thread.start()
        return handle
    }

    private fun runStream(
        handle: RequestHandle,
        config: AiProviderConfig,
        messages: List<AiMessage>,
        onDelta: (String) -> Unit,
        onUsage: (AiUsage) -> Unit,
        onDone: (Throwable?) -> Unit,
        tools: List<Map<String, Any?>>?,
        onToolCalls: (List<AiToolCall>) -> Unit
    ) {
        try {
            var tier = RequestTier.FULL
            var includeStreamOptions = true

            while (true) {
                if (handle.isCancelled) {
                    onDone(null)
                    return
                }
                val req = AiRequestBuilder.build(
                    config = config,
                    messages = messages,
                    stream = true,
                    tier = tier,
                    includeStreamOptions = includeStreamOptions,
                    streamUsagePolicy = streamUsagePolicy,
                    tools = tools
                )
                val conn = openConnection(req)
                handle.attach(conn)

                try {
                    if (handle.isCancelled) {
                        onDone(null)
                        return
                    }
                    val bytes = req.body.toByteArray(Charsets.UTF_8)
                    conn.setFixedLengthStreamingMode(bytes.size)
                    conn.connect()
                    conn.outputStream.use { it.write(bytes) }

                    val code = conn.responseCode
                    if (code !in 200..299) {
                        val detail = readErrorBody(conn)
                        if (code == 400) {
                            // 容错一：stream_options 被拒 → 拉黑该地址+模型并去掉重试
                            if (req.sentStreamOptions) {
                                streamUsagePolicy.markBlocked(config.baseUrl, config.model)
                                includeStreamOptions = false
                                continue
                            }
                            // 容错二：其他可选参数（含 max_tokens）被拒 → 逐级退让
                            val nextTier = AiRequestBuilder.fallbackTier(tier)
                            if (nextTier != null) {
                                tier = nextTier
                                includeStreamOptions = false
                                continue
                            }
                        }
                        onDone(IOException(formatHttpError(code, detail)))
                        return
                    }

                    val parser = AiStreamParser()
                    val reader = BufferedReader(
                        InputStreamReader(conn.inputStream, Charsets.UTF_8)
                    )
                    reader.use { r ->
                        while (!handle.isCancelled) {
                            val line = r.readLine() ?: break
                            val delta = parser.feedLine(line)
                            if (delta.isNotEmpty()) onDelta(delta)
                            if (parser.sawDone) break
                        }
                    }
                    if (handle.isCancelled) {
                        onDone(null)
                        return
                    }
                    val tail = parser.finish()
                    if (tail.isNotEmpty()) onDelta(tail)
                    parser.lastUsage?.let { onUsage(it) }
                    parser.finalToolCalls().takeIf { it.isNotEmpty() }?.let { onToolCalls(it) }
                    onDone(null)
                    return
                } catch (e: IOException) {
                    if (handle.isCancelled) {
                        onDone(null)
                        return
                    }
                    throw e
                } finally {
                    try {
                        conn.disconnect()
                    } catch (_: Exception) {
                    }
                }
            }
        } catch (e: Throwable) {
            if (handle.isCancelled) onDone(null) else onDone(e)
        }
    }

    /**
     * 连接测试：非流式小请求，快速验证地址/Key/模型三项。
     * 同步执行（调用方放在后台线程）。
     */
    fun testConnection(config: AiProviderConfig): ConnectionTestResult {
        val urlStr = config.baseUrl.trim()
        if (!urlStr.startsWith("http://") && !urlStr.startsWith("https://")) {
            val shown = urlStr.ifBlank { "空" }.take(60)
            return ConnectionTestResult(
                false,
                "❌ 地址要以 http:// 或 https:// 开头\n（当前：$shown）"
            )
        }
        val start = System.currentTimeMillis()
        return try {
            val req = AiRequestBuilder.buildConnectionProbe(config)
            val conn = openConnection(req)
            try {
                val bytes = req.body.toByteArray(Charsets.UTF_8)
                conn.setFixedLengthStreamingMode(bytes.size)
                conn.connect()
                conn.outputStream.use { it.write(bytes) }
                val code = conn.responseCode
                val elapsed = System.currentTimeMillis() - start
                when {
                    code in 200..299 -> ConnectionTestResult(
                        true,
                        "✅ 连接成功 · ${elapsed}ms · 模型 ${config.model}",
                        code,
                        elapsed
                    )
                    code == 404 -> {
                        val hint =
                            if (config.model.startsWith("qwen3") || config.model.startsWith("qwen-mt"))
                                "模型名可能拼错（检查大小写/空格），或地址缺 /chat/completions 尾巴"
                            else "地址可能缺 /chat/completions 尾巴，或模型名不存在"
                        ConnectionTestResult(false, "❌ 404 未找到：$hint", code, elapsed)
                    }
                    code == 401 -> ConnectionTestResult(
                        false, "❌ 401 鉴权失败：API Key 无效或已过期", code, elapsed
                    )
                    code == 400 -> ConnectionTestResult(
                        false, "❌ 400 参数错误：${readErrorBody(conn)}", code, elapsed
                    )
                    else -> ConnectionTestResult(
                        false, "❌ HTTP $code：${readErrorBody(conn)}", code, elapsed
                    )
                }
            } finally {
                try {
                    conn.disconnect()
                } catch (_: Exception) {
                }
            }
        } catch (e: Exception) {
            val elapsed = System.currentTimeMillis() - start
            ConnectionTestResult(
                false,
                "❌ 无法连接：${e.message ?: "网络错误"}\n（检查网络 / 地址拼写）",
                null,
                elapsed
            )
        }
    }

    private fun openConnection(req: BuiltAiRequest): HttpURLConnection {
        val conn = URL(req.url).openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.connectTimeout = connectTimeoutMs
        conn.readTimeout = readTimeoutMs
        conn.doOutput = true
        conn.doInput = true
        conn.useCaches = false
        conn.instanceFollowRedirects = true
        for ((k, v) in req.headers) conn.setRequestProperty(k, v)
        return conn
    }

    private fun readErrorBody(conn: HttpURLConnection): String {
        return try {
            val stream = conn.errorStream ?: try {
                conn.inputStream
            } catch (_: Exception) {
                null
            }
            stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText().take(300) } ?: ""
        } catch (_: Exception) {
            ""
        }
    }

    private fun formatHttpError(code: Int, detail: String): String {
        val base = when (code) {
            401 -> "401 鉴权失败：API Key 无效或过期"
            403 -> "403 被拒绝：Key 无该模型权限？"
            404 -> "404 未找到：地址缺 /chat/completions 尾巴，或模型名不存在"
            429 -> "429 太频繁：被限流，稍后再试"
            in 500..599 -> "HTTP $code 服务端故障"
            else -> "HTTP $code"
        }
        return if (detail.isBlank()) base else "$base $detail"
    }
}

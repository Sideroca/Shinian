package com.sideroca.shinian.core.ai

/** Token 用量（OpenAI 兼容字段；缺失 input/output 时做兼容回退）。 */
data class AiUsage(
    val promptTokens: Int,
    val completionTokens: Int,
    val totalTokens: Int
)

/**
 * 宽容的 AI 响应解析器：
 * - SSE：`data: {...}` 行 + `data: [DONE]`
 * - NDJSON：整行 JSON（ollama /api/chat、/api/generate 等）
 * - 整包 JSON：非流式响应 / 无 data: 前缀的普通响应
 * 文本提取覆盖 OpenAI choices[].delta/message/text、Ollama response/message、
 * Gemini candidates[].content.parts[].text。
 */
class AiStreamParser {

    private val whole = StringBuilder()
    private var newlinePending = false
    private var sawStructured = false
    private data class ToolAcc(var id: String = "", var name: String = "", val args: StringBuilder = StringBuilder())
    private val toolAcc = LinkedHashMap<Int, ToolAcc>()

    var sawDone: Boolean = false
        private set
    var lastUsage: AiUsage? = null
        private set

    fun finalToolCalls(): List<AiToolCall> =
        toolAcc.entries.sortedBy { it.key }.mapNotNull { (idx, a) ->
            val name = a.name.trim()
            if (name.isEmpty()) return@mapNotNull null
            AiToolCall(
                id = a.id.ifBlank { "call_${idx + 1}" },
                name = name,
                arguments = a.args.toString().ifBlank { "{}" }
            )
        }

    /** 喂入一行原始响应文本；返回该行解析出的文本增量（可能为空串）。 */
    fun feedLine(rawLine: String): String {
        if (sawDone) return ""
        val trimmed = rawLine.trim()
        val data: String? = when {
            trimmed.startsWith("data:") -> trimmed.substring(5).trim()
            trimmed.startsWith("{") && trimmed.endsWith("}") -> trimmed
            else -> null
        }
        if (data == null) {
            // 尚未识别出结构化流时，先把原始行攒起来，供整包 JSON 兜底
            if (!sawStructured) {
                if (newlinePending) whole.append('\n')
                whole.append(rawLine)
                newlinePending = true
            }
            return ""
        }
        sawStructured = true
        if (data == "[DONE]") {
            sawDone = true
            return ""
        }
        if (data.isEmpty()) return ""
        parseUsageFromData(data)?.let { lastUsage = it }
        parseToolCallsFromJson(data)
        return parseDelta(data)
    }

    private fun parseToolCallsFromJson(raw: String) {
        val root = AiJson.obj(try { AiJson.parse(raw) } catch (_: Exception) { null }) ?: return
        synchronized(toolAcc) { accumulateToolCalls(root, toolAcc) }
    }

    /** 读到 EOF 后调用：若整个响应都没有结构化行，则按整包 JSON 解析并返回全文。 */
    fun finish(): String {
        if (sawStructured) return ""
        val raw = whole.toString()
        if (raw.isBlank()) return ""
        parseUsageFromData(raw)?.let { lastUsage = it }
        parseToolCallsFromJson(raw)
        return parseFull(raw)
    }

    companion object {

        /** 解析单条 SSE data / NDJSON 载荷，提取增量文本。 */
        fun parseDelta(data: String): String {
            val root = AiJson.obj(try {
                AiJson.parse(data)
            } catch (_: Exception) {
                null
            }) ?: return ""
            return extractText(root, preferDelta = true)
        }

        /** 解析非流式整包 JSON，提取完整文本。 */
        fun parseFull(text: String): String {
            val root = AiJson.obj(try {
                AiJson.parse(text)
            } catch (_: Exception) {
                null
            }) ?: return ""
            return extractText(root, preferDelta = false)
        }

        private fun accumulateToolCalls(root: Map<String, Any?>, acc: LinkedHashMap<Int, ToolAcc>) {
            val choices = AiJson.arr(root["choices"]) ?: return
            if (choices.isEmpty()) return
            val c0 = AiJson.obj(choices[0]) ?: return
            val holders = listOf(AiJson.obj(c0["delta"]), AiJson.obj(c0["message"]))
            for (h in holders) {
                val tcs = AiJson.arr(h?.get("tool_calls")) ?: continue
                for ((i, item) in tcs.withIndex()) {
                    val o = AiJson.obj(item) ?: continue
                    val idx = AiJson.int(o, "index") ?: i
                    val cur = acc.getOrPut(idx) { ToolAcc() }
                    AiJson.str(o, "id")?.takeIf { it.isNotBlank() }?.let { cur.id = it }
                    val fn = AiJson.obj(o["function"])
                    AiJson.str(fn, "name")?.takeIf { it.isNotBlank() }?.let { cur.name = it }
                    val argsPart = fn?.get("arguments")
                    when (argsPart) {
                        is String -> cur.args.append(argsPart)
                        is Map<*, *>, is List<*> -> cur.args.append(AiJson.stringify(argsPart))
                    }
                }
            }
        }

        fun parseUsageFromData(data: String): AiUsage? {
            if (!data.contains("\"usage\"")) return null
            val root = AiJson.obj(try {
                AiJson.parse(data)
            } catch (_: Exception) {
                null
            }) ?: return null
            return extractUsage(root)
        }

        /** 从顶层 JSON 对象读 usage（prompt_tokens/completion_tokens/total_tokens 或 input/output）。 */
        fun extractUsage(root: Map<String, Any?>): AiUsage? {
            val u = AiJson.obj(root["usage"]) ?: return null
            var p = AiJson.int(u, "prompt_tokens") ?: -1
            var c = AiJson.int(u, "completion_tokens") ?: -1
            if (p < 0) p = AiJson.int(u, "input_tokens") ?: 0
            if (c < 0) c = AiJson.int(u, "output_tokens") ?: 0
            val tRaw = AiJson.int(u, "total_tokens") ?: 0
            val t = if (tRaw > 0) tRaw else p + c
            if (p == 0 && c == 0 && t == 0) return null
            return AiUsage(
                promptTokens = p.coerceAtLeast(0),
                completionTokens = c.coerceAtLeast(0),
                totalTokens = t.coerceAtLeast(0)
            )
        }

        fun extractText(root: Map<String, Any?>, preferDelta: Boolean = false): String {
            val choices = AiJson.arr(root["choices"])
            if (choices != null && choices.isNotEmpty()) {
                val c0 = AiJson.obj(choices[0])
                if (c0 == null) return ""
                val delta = AiJson.obj(c0["delta"])
                val message = AiJson.obj(c0["message"])
                val ordered = if (preferDelta) listOf(delta, message) else listOf(message, delta)
                for (part in ordered) {
                    val text = contentText(part?.get("content"))
                    if (text.isNotEmpty()) return text
                }
                val t = AiJson.str(c0, "text")
                if (!t.isNullOrEmpty()) return t
                return ""
            }

            val resp = AiJson.str(root, "response")
            if (!resp.isNullOrEmpty()) return resp

            val msg = contentText(AiJson.obj(root["message"])?.get("content"))
            if (msg.isNotEmpty()) return msg

            return geminiText(root)
        }

        private fun contentText(v: Any?): String = when (v) {
            is String -> v
            is List<*> -> v.joinToString("") { item ->
                when (item) {
                    is String -> item
                    is Map<*, *> -> AiJson.str(AiJson.obj(item), "text") ?: ""
                    else -> ""
                }
            }
            is Map<*, *> -> AiJson.str(AiJson.obj(v), "text") ?: ""
            else -> ""
        }

        private fun geminiText(root: Map<String, Any?>): String {
            val cand = AiJson.arr(root["candidates"]) ?: return ""
            if (cand.isEmpty()) return ""
            val content = AiJson.obj(AiJson.obj(cand[0])?.get("content"))
            val parts = AiJson.arr(content?.get("parts")) ?: return ""
            val sb = StringBuilder()
            for (p in parts) {
                val t = AiJson.str(AiJson.obj(p), "text")
                if (t != null) sb.append(t)
            }
            return sb.toString()
        }
    }
}

/**
 * 轻量 JSON 编解码（避免依赖 Android 的 org.json，保证纯 JVM 单测可跑）。
 * 仅覆盖标准 JSON 值类型；序列化支持 Map/List/基本类型。
 */
internal object AiJson {

    fun stringify(value: Any?): String =
        StringBuilder().also { write(it, value) }.toString()

    private fun write(sb: StringBuilder, v: Any?) {
        when (v) {
            null -> sb.append("null")
            is String -> writeString(sb, v)
            is Boolean -> sb.append(v)
            is Int, is Long, is Short, is Byte -> sb.append(v.toString())
            is Float -> if (v.isFinite()) sb.append(v) else sb.append("null")
            is Double -> if (v.isFinite()) sb.append(v) else sb.append("null")
            is Map<*, *> -> {
                sb.append('{')
                var first = true
                for ((k, value) in v) {
                    if (!first) sb.append(',')
                    first = false
                    writeString(sb, k.toString())
                    sb.append(':')
                    write(sb, value)
                }
                sb.append('}')
            }
            is Iterable<*> -> {
                sb.append('[')
                var first = true
                for (item in v) {
                    if (!first) sb.append(',')
                    first = false
                    write(sb, item)
                }
                sb.append(']')
            }
            is Array<*> -> write(sb, v.asList())
            else -> writeString(sb, v.toString())
        }
    }

    private fun writeString(sb: StringBuilder, s: String) {
        sb.append('"')
        for (ch in s) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (ch < ' ') {
                    sb.append("\\u")
                    sb.append(ch.code.toString(16).padStart(4, '0'))
                } else {
                    sb.append(ch)
                }
            }
        }
        sb.append('"')
    }

    fun parse(text: String): Any? {
        val p = Parser(text)
        val v = p.parseValue()
        p.skipWs()
        if (p.pos < text.length) throw IllegalArgumentException("Trailing characters at ${p.pos}")
        return v
    }

    @Suppress("UNCHECKED_CAST")
    fun obj(v: Any?): Map<String, Any?>? =
        if (v is Map<*, *>) v as Map<String, Any?> else null

    fun arr(v: Any?): List<Any?>? =
        if (v is List<*>) v else null

    fun str(o: Map<String, Any?>?, key: String): String? = when (val v = o?.get(key)) {
        is String -> v
        is Number, is Boolean -> v.toString()
        else -> null
    }

    fun int(o: Map<String, Any?>?, key: String): Int? = when (val v = o?.get(key)) {
        is Number -> v.toInt()
        is String -> v.trim().toIntOrNull() ?: v.trim().toDoubleOrNull()?.toInt()
        else -> null
    }

    private class Parser(private val s: String) {
        var pos = 0
        private val n = s.length

        fun skipWs() {
            while (pos < n && s[pos].isWhitespace()) pos++
        }

        fun parseValue(): Any? {
            skipWs()
            if (pos >= n) throw IllegalArgumentException("Unexpected end of JSON")
            return when (val c = s[pos]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't' -> {
                    expect("true")
                    true
                }
                'f' -> {
                    expect("false")
                    false
                }
                'n' -> {
                    expect("null")
                    null
                }
                else -> {
                    if (c == '-' || c.isDigit()) parseNumber()
                    else throw IllegalArgumentException("Unexpected char '$c' at $pos")
                }
            }
        }

        private fun expect(word: String) {
            if (!s.startsWith(word, pos)) throw IllegalArgumentException("Expected $word at $pos")
            pos += word.length
        }

        private fun parseObject(): Map<String, Any?> {
            pos++ // {
            val map = LinkedHashMap<String, Any?>()
            skipWs()
            if (pos < n && s[pos] == '}') {
                pos++
                return map
            }
            while (true) {
                skipWs()
                if (pos >= n || s[pos] != '"') throw IllegalArgumentException("Expected key at $pos")
                val key = parseString()
                skipWs()
                if (pos >= n || s[pos] != ':') throw IllegalArgumentException("Expected ':' at $pos")
                pos++
                map[key] = parseValue()
                skipWs()
                if (pos >= n) throw IllegalArgumentException("Unterminated object")
                when (s[pos]) {
                    ',' -> pos++
                    '}' -> {
                        pos++
                        return map
                    }
                    else -> throw IllegalArgumentException("Expected ',' or '}' at $pos")
                }
            }
        }

        private fun parseArray(): List<Any?> {
            pos++ // [
            val list = ArrayList<Any?>()
            skipWs()
            if (pos < n && s[pos] == ']') {
                pos++
                return list
            }
            while (true) {
                list.add(parseValue())
                skipWs()
                if (pos >= n) throw IllegalArgumentException("Unterminated array")
                when (s[pos]) {
                    ',' -> pos++
                    ']' -> {
                        pos++
                        return list
                    }
                    else -> throw IllegalArgumentException("Expected ',' or ']' at $pos")
                }
            }
        }

        private fun parseString(): String {
            if (pos >= n || s[pos] != '"') throw IllegalArgumentException("Expected string at $pos")
            pos++
            val sb = StringBuilder()
            while (pos < n) {
                val c = s[pos++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (pos >= n) throw IllegalArgumentException("Unterminated escape")
                        when (val e = s[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > n) throw IllegalArgumentException("Bad unicode escape")
                                val hex = s.substring(pos, pos + 4)
                                pos += 4
                                sb.append(hex.toInt(16).toChar())
                            }
                            else -> sb.append(e)
                        }
                    }
                    else -> sb.append(c)
                }
            }
            throw IllegalArgumentException("Unterminated string")
        }

        private fun parseNumber(): Any {
            val start = pos
            if (s[pos] == '-') pos++
            while (pos < n && s[pos].isDigit()) pos++
            var isFloat = false
            if (pos < n && s[pos] == '.') {
                isFloat = true
                pos++
                while (pos < n && s[pos].isDigit()) pos++
            }
            if (pos < n && (s[pos] == 'e' || s[pos] == 'E')) {
                isFloat = true
                pos++
                if (pos < n && (s[pos] == '+' || s[pos] == '-')) pos++
                while (pos < n && s[pos].isDigit()) pos++
            }
            val raw = s.substring(start, pos)
            return if (isFloat) raw.toDouble() else raw.toLongOrNull() ?: raw.toDouble()
        }
    }
}

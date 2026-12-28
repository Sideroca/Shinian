package com.sideroca.shinian.core.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class AiHttpClientTest {

    private data class CapturedRequest(val headers: String, val body: String)

    private data class ServerResponse(
        val code: Int,
        val contentType: String,
        val body: String
    )

    /** 极简本地 HTTP 服务，仅用于验证 HttpURLConnection 行为。 */
    private class MiniServer(
        private val count: Int,
        private val handler: (Int, String, String) -> ServerResponse
    ) : AutoCloseable {
        private val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        val port: Int get() = server.localPort
        val requests: MutableList<CapturedRequest> =
            Collections.synchronizedList(mutableListOf())

        private val thread = Thread {
            try {
                for (i in 0 until count) {
                    server.accept().use { socket ->
                        socket.soTimeout = 5000
                        val input = BufferedInputStream(socket.getInputStream())
                        val headerBytes = ByteArrayOutputStream()
                        var matched = 0
                        val term = byteArrayOf(13, 10, 13, 10)
                        while (matched < 4) {
                            val b = input.read()
                            if (b < 0) break
                            headerBytes.write(b)
                            if (b.toByte() == term[matched]) {
                                matched++
                            } else {
                                matched = if (b.toByte() == term[0]) 1 else 0
                            }
                        }
                        val headers = headerBytes.toString("UTF-8")
                        val len = Regex("(?i)content-length:\\s*(\\d+)")
                            .find(headers)?.groupValues?.get(1)?.toInt() ?: 0
                        val bodyBytes = ByteArray(len)
                        var off = 0
                        while (off < len) {
                            val r = input.read(bodyBytes, off, len - off)
                            if (r < 0) break
                            off += r
                        }
                        val body = String(bodyBytes, 0, off, Charsets.UTF_8)
                        requests.add(CapturedRequest(headers, body))

                        val resp = handler(i, headers, body)
                        val respBody = resp.body.toByteArray(Charsets.UTF_8)
                        val status = when (resp.code) {
                            200 -> "200 OK"
                            400 -> "400 Bad Request"
                            401 -> "401 Unauthorized"
                            else -> "500 Internal Server Error"
                        }
                        val head = "HTTP/1.1 $status\r\n" +
                            "Content-Type: ${resp.contentType}\r\n" +
                            "Content-Length: ${respBody.size}\r\n" +
                            "Connection: close\r\n\r\n"
                        val out = socket.getOutputStream()
                        out.write(head.toByteArray(Charsets.UTF_8))
                        out.write(respBody)
                        out.flush()
                    }
                }
            } catch (_: Exception) {
            }
        }.apply {
            isDaemon = true
            start()
        }

        override fun close() {
            try {
                server.close()
            } catch (_: Exception) {
            }
            try {
                thread.join(2000)
            } catch (_: Exception) {
            }
        }
    }

    @Test
    fun streamParsesSseAndSendsExpectedRequest() {
        val sse = "data: {\"choices\":[{\"delta\":{\"content\":\"你\"}}]}\n\n" +
            "data: {\"choices\":[{\"delta\":{\"content\":\"好\"}}]}\n\n" +
            "data: {\"choices\":[],\"usage\":{\"prompt_tokens\":7,\"completion_tokens\":2,\"total_tokens\":9}}\n\n" +
            "data: [DONE]\n\n"
        val server = MiniServer(1) { _, _, _ -> ServerResponse(200, "text/event-stream", sse) }
        try {
            val client = AiHttpClient(connectTimeoutMs = 3000, readTimeoutMs = 3000)
            val config = AiProviderConfig(
                baseUrl = "http://127.0.0.1:${server.port}/v1/chat/completions",
                apiKey = "sk-test",
                model = "demo-model",
                systemPrompt = "sys"
            )
            val latch = CountDownLatch(1)
            val deltas = StringBuilder()
            val error = AtomicReference<Throwable?>()
            val usage = AtomicReference<AiUsage?>()

            client.stream(
                config = config,
                messages = listOf(AiMessage("user", "hi")),
                onDelta = { synchronized(deltas) { deltas.append(it) } },
                onUsage = { usage.set(it) },
                onDone = {
                    error.set(it)
                    latch.countDown()
                }
            )
            assertTrue("stream callback timeout", latch.await(5, TimeUnit.SECONDS))
            assertNull(error.get())
            assertEquals("你好", deltas.toString())
            assertEquals(AiUsage(7, 2, 9), usage.get())

            val captured = server.requests.single()
            assertTrue(captured.headers.contains("Authorization: Bearer sk-test", ignoreCase = true))
            assertTrue(captured.headers.contains("Accept: text/event-stream", ignoreCase = true))
            val body = AiJson.obj(AiJson.parse(captured.body))!!
            assertEquals("demo-model", body["model"])
            assertEquals(true, body["stream"])
            val messages = AiJson.arr(body["messages"])!!
            assertEquals(2, messages.size)
            assertEquals("system", AiJson.str(AiJson.obj(messages[0]), "role"))
        } finally {
            server.close()
        }
    }

    @Test
    fun http400RetriesWithoutMaxTokens() {
        val server = MiniServer(2) { index, _, _ ->
            if (index == 0) {
                ServerResponse(400, "application/json", "{\"error\":\"max_tokens too big\"}")
            } else {
                ServerResponse(
                    200,
                    "text/event-stream",
                    "data: {\"choices\":[{\"delta\":{\"content\":\"ok\"}}]}\n\ndata: [DONE]\n\n"
                )
            }
        }
        try {
            val client = AiHttpClient(connectTimeoutMs = 3000, readTimeoutMs = 3000)
            val config = AiProviderConfig(
                baseUrl = "http://127.0.0.1:${server.port}/v1/chat/completions",
                apiKey = "k",
                model = "m",
                temperature = 0.5f,
                maxTokens = 999999
            )
            val latch = CountDownLatch(1)
            val deltas = StringBuilder()
            val error = AtomicReference<Throwable?>()
            client.stream(
                config = config,
                messages = listOf(AiMessage("user", "hi")),
                onDelta = { synchronized(deltas) { deltas.append(it) } },
                onDone = {
                    error.set(it)
                    latch.countDown()
                }
            )
            assertTrue(latch.await(5, TimeUnit.SECONDS))
            assertNull(error.get())
            assertEquals("ok", deltas.toString())
            assertEquals(2, server.requests.size)
            val first = AiJson.obj(AiJson.parse(server.requests[0].body))!!
            val second = AiJson.obj(AiJson.parse(server.requests[1].body))!!
            assertEquals(999999L, (first["max_tokens"] as Number).toLong())
            assertFalse(second.containsKey("max_tokens"))
            assertFalse(second.containsKey("stream_options"))
            assertNotNull(second["temperature"])
        } finally {
            server.close()
        }
    }

    @Test
    fun testConnectionSucceedsAgainstLocalEndpoint() {
        val response = "{\"choices\":[{\"message\":{\"content\":\"ok\"}}]}"
        val server = MiniServer(1) { _, _, _ ->
            ServerResponse(200, "application/json", response)
        }
        try {
            val client = AiHttpClient(connectTimeoutMs = 3000, readTimeoutMs = 3000)
            val config = AiProviderConfig(
                baseUrl = "http://127.0.0.1:${server.port}/v1/chat/completions",
                apiKey = "k",
                model = "m"
            )
            val result = client.testConnection(config)
            assertTrue(result.message, result.success)
            assertEquals(200, result.httpCode)
            assertTrue(result.message.contains("连接成功"))
            val body = AiJson.obj(AiJson.parse(server.requests.single().body))!!
            assertEquals(false, body["stream"])
            assertEquals("hi", AiJson.str(AiJson.obj(AiJson.arr(body["messages"])!![0]), "content"))
            assertEquals(8L, (body["max_tokens"] as Number).toLong())
        } finally {
            server.close()
        }
    }

    @Test
    fun testConnectionRejectsInvalidUrlWithoutNetwork() {
        val client = AiHttpClient(connectTimeoutMs = 500, readTimeoutMs = 500)
        val result = client.testConnection(
            AiProviderConfig(baseUrl = "api.example.com/v1", apiKey = "k", model = "m")
        )
        assertFalse(result.success)
        assertTrue(result.message.contains("http://"))
    }
}

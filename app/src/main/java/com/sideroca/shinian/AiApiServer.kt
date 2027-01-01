package com.sideroca.shinian

import android.app.Application
import android.content.Intent
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.lang.ref.WeakReference
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** 任意前台笔记编辑器（旧 FlowEditActivity / 终局 FinalEditActivity）向本地 AI API 暴露的最小接口。 */
interface AiEditorHost {
    fun aiState(): JSONObject
    fun aiSnapshotPng(): ByteArray?
    fun aiAction(action: String, args: JSONObject): JSONObject
}

/** 当前前台笔记编辑器与本地 API 之间的轻量桥：只保存弱引用。 */
object AiApiBridge {
    @Volatile private var hostRef: WeakReference<AiEditorHost>? = null

    fun attach(a: AiEditorHost) { hostRef = WeakReference(a) }
    fun detach(a: AiEditorHost) {
        if (hostRef?.get() === a) hostRef = null
    }
    fun current(): AiEditorHost? = hostRef?.get()
}

/**
 * 拾念本地 AI 控制台（只监听 127.0.0.1:8791）。
 * 端点：GET /v1/capabilities, /v1/notes, /v1/state, /v1/snapshot；
 *       POST /v1/action (JSON), POST /v1/media/upload?name=... (原始字节)。
 * 不依赖 RikkaHub：任何本地 AI/脚本都可以 curl 这个标准 HTTP 接口。
 */
object AiApiServer {
    const val PORT = 8791
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var socket: ServerSocket? = null
    private var thread: Thread? = null
    private var appRef: Application? = null

    private val TOOL_IDS = listOf(
        "bold", "italic", "underline", "strike", "shadow", "color", "alpha", "size_down", "size_up",
        "quote", "divider", "para_gap", "indent", "paper", "cleanup", "hole_preview", "hole_eat",
        "image", "fold", "formula", "undo", "redo", "new_page", "video", "audio", "link"
    )

    fun start(app: Application) {
        if (thread?.isAlive == true) return
        appRef = app
        val t = Thread({
            try {
                val ss = ServerSocket()
                ss.reuseAddress = true
                ss.bind(InetSocketAddress(InetAddress.getByName("127.0.0.1"), PORT), 32)
                socket = ss
                Logs.i("AiApi", "本地 AI 接口已启动 http://127.0.0.1:$PORT")
                while (!ss.isClosed) {
                    val c = try { ss.accept() } catch (_: Throwable) { break }
                    Thread({ handle(c, app) }, "AiApi-conn").apply {
                        isDaemon = true
                        try { start() } catch (_: Throwable) { try { c.close() } catch (_: Throwable) {} }
                    }
                }
            } catch (t: Throwable) {
                Logs.w("AiApi", "本地 AI 接口启动失败: ${t.message}")
            }
        }, "AiApiServer")
        t.isDaemon = true
        thread = t
        t.start()
    }

    private fun handle(c: Socket, app: Application) {
        try {
            c.soTimeout = 20_000
            val input = BufferedInputStream(c.getInputStream())
            val requestLine = readLine(input) ?: return
            val parts = requestLine.split(' ')
            if (parts.size < 2) { sendJson(c, 400, JSONObject().put("ok", false).put("error", "bad_request")); return }
            val method = parts[0].uppercase()
            val rawTarget = parts[1]
            val qIdx = rawTarget.indexOf('?')
            val path = if (qIdx >= 0) rawTarget.substring(0, qIdx) else rawTarget
            val query = if (qIdx >= 0) parseQuery(rawTarget.substring(qIdx + 1)) else emptyMap()
            val headers = HashMap<String, String>()
            while (true) {
                val line = readLine(input) ?: break
                if (line.isEmpty()) break
                val k = line.substringBefore(':').trim().lowercase()
                val v = line.substringAfter(':', "").trim()
                if (k.isNotEmpty()) headers[k] = v
            }
            val len = headers["content-length"]?.toIntOrNull() ?: 0
            val maxBytes = 128 * 1024 * 1024
            if (len > maxBytes) { sendJson(c, 413, JSONObject().put("ok", false).put("error", "body_too_large")); return }
            val body = ByteArray(len.coerceAtLeast(0))
            var read = 0
            while (read < body.size) {
                val n = input.read(body, read, body.size - read)
                if (n <= 0) break
                read += n
            }
            when {
                method == "GET" && path == "/v1/capabilities" -> sendJson(c, 200, capabilities())
                method == "GET" && path == "/v1/notes" -> sendJson(c, 200, onMain { notesList(app, query["q"] ?: "") }.first ?: JSONObject().put("ok", false).put("error", "timeout"))
                method == "GET" && path == "/v1/palettes" -> sendJson(c, 200, onMain { palettesJson(app) }.first ?: JSONObject().put("ok", false).put("error", "timeout"))
                method == "GET" && path == "/v1/assets" -> sendJson(c, 200, assetsList(app))
                method == "GET" && path == "/v1/assets/file" -> {
                    val f = assetFile(app, query["name"] ?: "")
                    if (f != null && f.exists()) {
                        val ext = f.name.substringAfterLast('.', "").lowercase()
                        val mime = when (ext) { "png" -> "image/png"; "jpg", "jpeg" -> "image/jpeg"; "webp" -> "image/webp"; "gif" -> "image/gif"; "apng" -> "image/apng"; "mp4" -> "video/mp4"; "mp3" -> "audio/mpeg"; "wav" -> "audio/wav"; "m4a" -> "audio/mp4"; "ogg" -> "audio/ogg"; else -> "application/octet-stream" }
                        sendBytes(c, 200, mime, f.readBytes())
                    } else sendJson(c, 404, JSONObject().put("ok", false).put("error", "asset_not_found"))
                }
                method == "POST" && path == "/v1/assets/upload" -> sendJson(c, 200, uploadAsset(app, query, body))
                method == "GET" && path == "/v1/state" -> sendJson(c, 200, stateOrError())
                method == "GET" && path == "/v1/snapshot" -> {
                    val r = onMainRaw { AiApiBridge.current()?.aiSnapshotPng() }
                    val png = r.first
                    if (png != null) sendBytes(c, 200, "image/png", png)
                    else sendJson(c, r.second, JSONObject().put("ok", false).put("error", errorMessage(r.second)))
                }
                method == "POST" && path == "/v1/media/upload" -> sendJson(c, 200, uploadMedia(app, query, body))
                method == "POST" && path == "/v1/action" -> sendJson(c, 200, action(app, body))
                else -> sendJson(c, 404, JSONObject().put("ok", false).put("error", "not_found"))
            }
        } catch (t: Throwable) {
            try { sendJson(c, 500, JSONObject().put("ok", false).put("error", t.message ?: "server_error")) } catch (_: Throwable) {}
        } finally {
            try { c.close() } catch (_: Throwable) {}
        }
    }

    private fun capabilities(): JSONObject {
        val tools = JSONArray()
        for (id in TOOL_IDS) tools.put(id)
        return JSONObject()
            .put("ok", true)
            .put("name", "shinian")
            .put("version", BuildConfig.VERSION_NAME)
            .put("port", PORT)
            .put("tools", tools)
            .put("endpoints", JSONArray().put("GET /v1/capabilities").put("GET /v1/notes")
                .put("GET /v1/state").put("GET /v1/snapshot").put("GET /v1/palettes")
                .put("GET /v1/assets").put("GET /v1/assets/file?name=...").put("POST /v1/assets/upload?name=...")
                .put("POST /v1/action").put("POST /v1/media/upload?name=...&kind=image|video|audio"))
            .put("actions", JSONArray()
                .put("open_note").put("invoke_tool").put("set_title").put("insert_text").put("set_text")
                .put("select").put("set_text_color").put("set_theme").put("measure_text").put("insert_image").put("insert_video").put("insert_audio")
                .put("insert_formula").put("insert_fold").put("insert_link").put("save")
                .put("set_media_rect").put("set_media_shape").put("create_note").put("newspaper_row")
                .put("flow.state").put("flow.list").put("flow.layout").put("flow.create_region")
                .put("flow.update_region").put("flow.delete_region").put("flow.set_order")
                .put("flow.set_anchors").put("flow.create_anchor").put("flow.assign_block").put("flow.set_caret")
                .put("flow.set_correction").put("flow.set_markers").put("flow.hidden_vertices")
                .put("flow.clear_breaks").put("flow.sanitize")
                .put("media.set_clip_shape").put("media.draw_clip_shape").put("media.get_clip_shape"))
    }

    private fun notesList(app: Application, query: String = ""): JSONObject {
        return try {
            Repo.init(app)
            val arr = JSONArray()
            val q = query.trim().lowercase()
            val all = Repo.allNotes().filter { it.deletedAt == 0L }.sortedByDescending { it.updatedAt }
            val filtered = if (q.isEmpty()) all else all.filter { n ->
                n.title.lowercase().contains(q) || n.folder.lowercase().contains(q) ||
                    RichText.plain(n.content).lowercase().contains(q)
            }
            for (n in filtered) {
                arr.put(JSONObject().put("id", n.id).put("title", n.title).put("folder", n.folder)
                    .put("updatedAt", n.updatedAt).put("chars", RichText.plain(n.content).length))
            }
            JSONObject().put("ok", true).put("notes", arr)
        } catch (t: Throwable) {
            JSONObject().put("ok", false).put("error", t.message ?: "notes_failed")
        }
    }

    private fun stateOrError(): JSONObject {
        val res = onMain { AiApiBridge.current()?.aiState() ?: JSONObject().put("ok", false).put("error", "no_note_open") }
        return res.first ?: JSONObject().put("ok", false).put("error", "timeout")
    }

    private fun action(app: Application, body: ByteArray): JSONObject {
        val obj = try { JSONObject(String(body, Charsets.UTF_8)) } catch (_: Throwable) {
            return JSONObject().put("ok", false).put("error", "invalid_json")
        }
        val act = obj.optString("action", obj.optString("op", ""))
        if (act == "create_note") {
            val pr = onMain {
                try {
                    Repo.init(app)
                    val folder = obj.optString("folder", "剧情").ifBlank { "剧情" }
                    val id = Repo.create(folder)
                    val title = obj.optString("title", "")
                    if (title.isNotEmpty()) {
                        Repo.byId(id)?.let { n -> Repo.update(n.copy(title = title)) }
                    }
                    JSONObject().put("ok", true).put("id", id).put("title", title)
                } catch (t: Throwable) {
                    JSONObject().put("ok", false).put("error", t.message ?: "create_failed")
                }
            }
            return pr.first ?: JSONObject().put("ok", false).put("error", "timeout")
        }
        if (act == "open_note") {
            val pr = onMain {
                val id = obj.optLong("id", -1L)
                val title = obj.optString("title", "")
                try {
                    Repo.init(app)
                    val n = if (id > 0) Repo.byId(id) else Repo.allNotes()
                        .firstOrNull { it.deletedAt == 0L && it.title == title }
                    if (n == null) return@onMain JSONObject().put("ok", false).put("error", "note_not_found")
                    val it = Intent(app, com.sideroca.shinian.editor.FinalEditActivity::class.java)
                        .putExtra("id", n.id)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    app.startActivity(it)
                    JSONObject().put("ok", true).put("id", n.id).put("title", n.title)
                } catch (t: Throwable) {
                    JSONObject().put("ok", false).put("error", t.message ?: "open_failed")
                }
            }
            return pr.first ?: JSONObject().put("ok", false).put("error", "timeout")
        }
        val pr = onMain {
            val f = AiApiBridge.current()
                ?: return@onMain JSONObject().put("ok", false).put("error", "no_note_open")
            try { f.aiAction(act, obj) } catch (t: Throwable) {
                JSONObject().put("ok", false).put("error", t.message ?: "action_failed")
            }
        }
        return pr.first ?: JSONObject().put("ok", false).put("error", "timeout")
    }

    private fun palettesJson(app: Application): JSONObject {
        return try {
            val arr = JSONArray()
            for (p in Themes.palettes(app)) {
                val colors = JSONObject()
                for ((k, v) in p.colors) colors.put(k, String.format("#%08X", v))
                arr.put(JSONObject().put("id", p.id).put("name", p.name)
                    .put("section", p.section).put("sectionLabel", p.sectionLabel)
                    .put("isDark", p.isDark).put("colors", colors))
            }
            JSONObject().put("ok", true).put("current", Settings.themeId().ifEmpty { "default" })
                .put("total", arr.length()).put("palettes", arr)
        } catch (t: Throwable) {
            JSONObject().put("ok", false).put("error", t.message ?: "palettes_failed")
        }
    }

    private fun assetDir(app: Application): File = File(app.filesDir, "ai_assets").apply { mkdirs() }

    private fun assetFile(app: Application, rawName: String): File? {
        val safe = rawName.replace(Regex("[^A-Za-z0-9._-]"), "_").take(120)
        if (safe.isBlank() || safe.startsWith(".") || safe.contains("..")) return null
        val f = File(assetDir(app), safe)
        return if (f.exists() && f.isFile) f else null
    }

    private fun kindOfName(name: String): String {
        val e = name.substringAfterLast('.', "").lowercase()
        return when (e) {
            "png", "jpg", "jpeg", "webp", "gif", "apng", "bmp" -> "image"
            "mp4", "webm", "mkv", "mov" -> "video"
            "mp3", "wav", "m4a", "ogg", "flac" -> "audio"
            else -> "file"
        }
    }

    private fun assetsList(app: Application): JSONObject {
        return try {
            val arr = JSONArray()
            for (f in assetDir(app).listFiles()?.filter { it.isFile }?.sortedBy { it.name } ?: emptyList()) {
                arr.put(JSONObject().put("name", f.name).put("path", f.absolutePath)
                    .put("bytes", f.length()).put("kind", kindOfName(f.name))
                    .put("url", "/v1/assets/file?name=" + java.net.URLEncoder.encode(f.name, "UTF-8")))
            }
            JSONObject().put("ok", true).put("dir", assetDir(app).absolutePath).put("assets", arr)
        } catch (t: Throwable) { JSONObject().put("ok", false).put("error", t.message ?: "assets_failed") }
    }

    private fun uploadAsset(app: Application, query: Map<String, String>, body: ByteArray): JSONObject {
        return try {
            if (body.isEmpty()) return JSONObject().put("ok", false).put("error", "empty_body")
            val rawName = query["name"] ?: "asset.bin"
            val safe = rawName.replace(Regex("[^A-Za-z0-9._-]"), "_").take(120).ifBlank { "asset.bin" }
            val f = File(assetDir(app), safe)
            f.outputStream().use { it.write(body) }
            JSONObject().put("ok", true).put("name", safe).put("path", f.absolutePath)
                .put("bytes", f.length()).put("kind", kindOfName(safe))
        } catch (t: Throwable) { JSONObject().put("ok", false).put("error", t.message ?: "asset_upload_failed") }
    }

    private fun uploadMedia(app: Application, query: Map<String, String>, body: ByteArray): JSONObject {
        return try {
            if (body.isEmpty()) return JSONObject().put("ok", false).put("error", "empty_body")
            val rawName = query["name"] ?: "upload.bin"
            val safe = rawName.replace(Regex("[^A-Za-z0-9._-]"), "_").take(80).ifBlank { "upload.bin" }
            val dir = File(app.filesDir, "ai_uploads").apply { mkdirs() }
            val f = File(dir, System.currentTimeMillis().toString() + "_" + safe)
            f.outputStream().use { it.write(body) }
            JSONObject().put("ok", true).put("path", f.absolutePath).put("name", safe)
                .put("bytes", f.length()).put("kind", query["kind"] ?: "")
        } catch (t: Throwable) {
            JSONObject().put("ok", false).put("error", t.message ?: "upload_failed")
        }
    }

    private fun <T> onMainRaw(block: () -> T): Pair<T?, Int> {
        if (Looper.myLooper() == Looper.getMainLooper()) return block() to 200
        var result: T? = null
        val latch = CountDownLatch(1)
        main.post {
            try { result = block() } catch (_: Throwable) {}
            latch.countDown()
        }
        latch.await(8, TimeUnit.SECONDS)
        return result to if (latch.count == 0L) 200 else 504
    }

    private fun errorMessage(code: Int): String = if (code == 504) "main_thread_timeout" else "no_note_open"
    private fun <T> onMain(block: () -> T): Pair<T?, Int> = onMainRaw(block)

    private fun readLine(input: BufferedInputStream): String? {
        val out = ByteArrayOutputStream()
        var prev = -1
        while (true) {
            val b = input.read()
            if (b < 0) return if (out.size() == 0) null else out.toString(Charsets.UTF_8.name())
            if (b == '\n'.code) {
                val arr = out.toByteArray()
                val n = if (arr.isNotEmpty() && arr.last() == '\r'.code.toByte()) arr.size - 1 else arr.size
                return String(arr, 0, n, Charsets.UTF_8)
            }
            out.write(b)
            prev = b
        }
    }

    private fun parseQuery(q: String): Map<String, String> {
        val map = HashMap<String, String>()
        for (kv in q.split('&')) {
            if (kv.isEmpty()) continue
            val k = URLDecoder.decode(kv.substringBefore('='), "UTF-8")
            val v = URLDecoder.decode(kv.substringAfter('=', ""), "UTF-8")
            map[k] = v
        }
        return map
    }

    private fun sendJson(c: Socket, code: Int, obj: JSONObject) {
        sendBytes(c, code, "application/json; charset=utf-8", obj.toString().toByteArray(Charsets.UTF_8))
    }

    private fun sendBytes(c: Socket, code: Int, type: String, data: ByteArray) {
        val out: OutputStream = c.getOutputStream()
        val head = "HTTP/1.1 $code ${if (code == 200) "OK" else "ERR"}\r\n" +
            "Content-Type: $type\r\nContent-Length: ${data.size}\r\nConnection: close\r\nCache-Control: no-store\r\n\r\n"
        out.write(head.toByteArray(Charsets.US_ASCII))
        out.write(data)
        out.flush()
    }
}

package com.sideroca.shinian

import android.content.Context
import org.json.JSONObject
import java.io.File

/** 每篇笔记的背面内容：独立文件保存 v2 Article，不占 Note.content，也不改主笔记数据。 */
object BackNoteStore {
    data class Data(val title: String = "", val content: String = "")

    fun file(ctx: Context, noteId: Long): File {
        val dir = File(ctx.filesDir, "backnotes").apply { mkdirs() }
        return File(dir, "note_$noteId.json")
    }

    fun load(ctx: Context, noteId: Long): Data? {
        val f = file(ctx, noteId)
        if (!f.exists() || f.length() <= 0L) return null
        return try {
            val raw = f.readText()
            try {
                val o = JSONObject(raw)
                if (o.has("content")) return Data(o.optString("title", ""), o.optString("content", ""))
            } catch (_: Throwable) {}
            Data("", raw)
        } catch (_: Throwable) { null }
    }

    fun save(ctx: Context, noteId: Long, title: String, content: String) {
        try {
            file(ctx, noteId).writeText(JSONObject().put("title", title).put("content", content).toString())
        } catch (_: Throwable) {}
    }

    fun delete(ctx: Context, noteId: Long) {
        try { file(ctx, noteId).delete() } catch (_: Throwable) {}
    }

    fun preview(ctx: Context, noteId: Long, maxChars: Int = 70): String {
        val raw = load(ctx, noteId)?.content ?: return ""
        val plain = try { RichText.plain(raw) } catch (_: Throwable) { "" }
        return plain.replace(Regex("\\s+"), " ").trim().take(maxChars)
    }

    fun hasBack(ctx: Context, noteId: Long): Boolean {
        val d = load(ctx, noteId) ?: return false
        return d.title.isNotBlank() || d.content.isNotBlank()
    }
}

package com.sideroca.shinian

import android.content.Context
import com.sideroca.shinian.core.data.ArticleCodec
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 孤儿媒体清理（垃圾回收）。
 *
 * 安全规则：
 *  · 扫描全部笔记（含回收站）+ 背面笔记 + 旧版 RichText 引用；
 *  · 只要有任意一条笔记/背面内容解析失败，整轮放弃，绝不误删；
 *  · 只处理 files/media 下的媒体文件（img_/vid_/aud_/rec_ 等），不碰壁纸/主题/备份；
 *  · 只在用户主动“清理无主媒体”时调用，不在编辑过程中自动清。
 */
object Sweep {

    private const val IMG_PREFIX = "image_"
    private val MEDIA_PREFIXES = listOf("img_", "vid_", "aud_", "rec_", "image_", "video_", "audio_")

    data class MediaCleanupResult(val deletedCount: Int, val freedBytes: Long, val skipped: Boolean)

    /** 旧版根目录 image_* 的引用收集（旧 RichText 逻辑保持兼容）。 */
    private fun referencedImageNames(): Set<String>? {
        val set = HashSet<String>()
        for (n in Repo.allNotes()) {
            val json = n.content
            if (json.isEmpty()) continue
            try {
                val arr = JSONObject(json).optJSONArray("s") ?: continue
                for (i in 0 until arr.length()) {
                    val e = arr.optJSONArray(i) ?: continue
                    val kind = e.optString(0)
                    if (kind != "IMG" && kind != "GIF" && kind != "VIDEO") continue
                    val p = e.optString(4)
                    if (p.isNotEmpty()) set.add(File(p).name)
                }
            } catch (_: Throwable) {
                return null
            }
        }
        return set
    }

    /** 清理旧版根目录无主 image_*；返回删除数量，-1 = 因解析失败跳过。 */
    fun images(ctx: Context): Int {
        val ref = referencedImageNames() ?: return -1
        var n = 0
        ctx.filesDir.listFiles()?.forEach { f ->
            if (f.isFile && f.name.startsWith(IMG_PREFIX) && !ref.contains(f.name)) {
                if (f.delete()) n++
            }
        }
        return n
    }

    /** 收集全部引用到的 files/media 文件名；任何解析失败返回 null（放弃本轮）。 */
    private fun referencedMediaNames(ctx: Context): Set<String>? {
        val refs = HashSet<String>()
        try {
            for (n in Repo.allNotes()) {
                val raw = n.content
                if (raw.isBlank()) continue
                if (raw.contains("\"formatVersion\"")) {
                    val a = ArticleCodec.decode(raw) ?: return null
                    collectArticle(a, refs)
                    collectJsonStrings(raw, refs)
                } else {
                    val root = try { JSONObject(raw) } catch (_: Throwable) { return null }
                    collectJsonValue(root, refs)
                }
            }
            for (dn in listOf("backnotes", "legacy_note_backup")) {
                val dir = File(ctx.filesDir, dn)
                dir.listFiles()?.forEach { f ->
                    if (!f.isFile) return@forEach
                    val raw = try { f.readText() } catch (_: Throwable) { return null }
                    if (raw.isBlank()) return@forEach
                    val content = try {
                        val o = JSONObject(raw)
                        if (o.has("content")) o.optString("content", "") else raw
                    } catch (_: Throwable) { raw }
                    if (content.isBlank()) return@forEach
                    if (content.contains("\"formatVersion\"")) {
                        val a = ArticleCodec.decode(content) ?: return null
                        collectArticle(a, refs)
                        collectJsonStrings(content, refs)
                    } else {
                        val root = try { JSONObject(content) } catch (_: Throwable) { return null }
                        collectJsonValue(root, refs)
                    }
                }
            }
        } catch (_: Throwable) {
            return null
        }
        return refs
    }

    private fun collectArticle(article: com.sideroca.shinian.core.model.Article, refs: MutableSet<String>) {
        for (b in article.blocks.values) {
            when (b) {
                is com.sideroca.shinian.core.model.MediaBlock -> addRef(b.source, refs)
                is com.sideroca.shinian.core.model.TextBlock -> {
                    for (o in b.objects) for (v in o.payload.values) addRef(v, refs)
                }
                else -> {}
            }
        }
    }

    private fun collectJsonStrings(raw: String, refs: MutableSet<String>) {
        try { collectJsonValue(JSONObject(raw), refs) } catch (_: Throwable) {}
    }

    private fun collectJsonValue(v: Any?, refs: MutableSet<String>) {
        when (v) {
            is JSONObject -> {
                val it = v.keys()
                while (it.hasNext()) collectJsonValue(v.opt(it.next()), refs)
            }
            is JSONArray -> for (i in 0 until v.length()) collectJsonValue(v.opt(i), refs)
            is String -> addRef(v, refs)
        }
    }

    private fun addRef(raw: String, refs: MutableSet<String>) {
        if (raw.isBlank() || raw.length > 1024) return
        val name = raw.substringAfterLast('/').substringAfterLast('\\')
        if (name.isNotEmpty() && MEDIA_PREFIXES.any { name.startsWith(it) }) refs.add(name)
    }

    /** 清理 files/media 下没有任何笔记/背面/旧备份引用的媒体；安全阀失败则整轮跳过。 */
    fun media(ctx: Context): MediaCleanupResult {
        val refs = referencedMediaNames(ctx) ?: return MediaCleanupResult(0, 0L, true)
        val dir = File(ctx.filesDir, "media")
        var count = 0
        var freed = 0L
        try {
            dir.listFiles()?.forEach { f ->
                if (!f.isFile) return@forEach
                val name = f.name
                if (MEDIA_PREFIXES.none { name.startsWith(it) }) return@forEach
                if (refs.contains(name)) return@forEach
                val size = f.length().coerceAtLeast(0L)
                if (f.delete()) {
                    count++
                    freed += size
                }
            }
        } catch (_: Throwable) {
            return MediaCleanupResult(count, freed, true)
        }
        try {
            Logs.i("Sweep", "清理无主媒体 $count 个，释放 ${freed / 1024} KB（skipped=false）")
        } catch (_: Throwable) {}
        return MediaCleanupResult(count, freed, false)
    }
}

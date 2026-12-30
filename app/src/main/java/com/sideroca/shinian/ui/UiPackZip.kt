package com.sideroca.shinian.ui

import android.content.Context
import android.net.Uri
import com.sideroca.shinian.core.ui.UiPack
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** 路线 B：ZIP 包（manifest.json + images/）；也是 AI/外部工具生成主题包的标准格式。 */
object UiPackZip {
    private val IMAGE_FIELDS = arrayOf("normalImage", "pressedImage", "selectedImage", "disabledImage")

    private fun resolveFile(ctx: Context, rawPath: String): File? {
        if (rawPath.isBlank()) return null
        val f = File(rawPath).let { if (it.isAbsolute) it else File(ctx.filesDir, rawPath) }
        return if (f.exists() && f.length() > 0) f else null
    }

    private fun uniqueEntry(entries: LinkedHashMap<String, File>, base: String, ext: String): String {
        var name = "$base.$ext"
        var n = 1
        while (entries.containsKey(name)) {
            name = "${base}_${n++}.$ext"
        }
        return name
    }

    private fun exportAsset(
        ctx: Context,
        entries: LinkedHashMap<String, File>,
        rawPath: String,
        base: String,
        defaultExt: String = "png"
    ): String? {
        val f = resolveFile(ctx, rawPath) ?: return null
        val ext = f.extension.ifBlank { defaultExt }
        val name = uniqueEntry(entries, base, ext)
        entries[name] = f
        return name
    }

    private fun exportNodeAssets(ctx: Context, entries: LinkedHashMap<String, File>, node: JSONObject?, counter: IntArray) {
        if (node == null) return
        node.optJSONObject("shapeStyle")?.let { sh ->
            val p = sh.optString("imagePath", "")
            if (p.isNotBlank()) exportAsset(ctx, entries, p, "assets/page_${counter[0]++}")?.let { sh.put("imagePath", it) }
        }
        node.optJSONObject("spriteSheet")?.let { ss ->
            val p = ss.optString("image", "")
            if (p.isNotBlank()) exportAsset(ctx, entries, p, "assets/page_${counter[0]++}")?.let { ss.put("image", it) }
        }
        node.optJSONObject("lottie")?.let { lo ->
            val p = lo.optString("path", "")
            if (p.isNotBlank()) exportAsset(ctx, entries, p, "anim/page_${counter[0]++}", "json")?.let { lo.put("path", it) }
        }
        val vp = node.optString("videoPath", "")
        if (vp.isNotBlank()) {
            exportAsset(ctx, entries, vp, "assets/page_${counter[0]++}", "mp4")?.let { node.put("videoPath", it) }
        }
        node.optJSONArray("children")?.let { arr ->
            for (i in 0 until arr.length()) exportNodeAssets(ctx, entries, arr.optJSONObject(i), counter)
        }
        node.optJSONArray("tabs")?.let { tabs ->
            for (i in 0 until tabs.length()) {
                val tab = tabs.optJSONObject(i) ?: continue
                tab.optJSONArray("children")?.let { arr ->
                    for (j in 0 until arr.length()) exportNodeAssets(ctx, entries, arr.optJSONObject(j), counter)
                }
            }
        }
    }

    private fun resolveCopied(copied: HashMap<String, String>, path: String): String? =
        if (path.isBlank()) null else copied[path] ?: copied[path.substringAfterLast('/')]

    private fun resolveNodeAssets(node: JSONObject?, copied: HashMap<String, String>) {
        if (node == null) return
        node.optJSONObject("shapeStyle")?.let { sh ->
            val p = sh.optString("imagePath", "")
            resolveCopied(copied, p)?.let { sh.put("imagePath", it) }
        }
        node.optJSONObject("spriteSheet")?.let { ss ->
            val p = ss.optString("image", "")
            resolveCopied(copied, p)?.let { ss.put("image", it) }
        }
        node.optJSONObject("lottie")?.let { lo ->
            val p = lo.optString("path", "")
            resolveCopied(copied, p)?.let { lo.put("path", it) }
        }
        val vp = node.optString("videoPath", "")
        resolveCopied(copied, vp)?.let { node.put("videoPath", it) }
        node.optJSONArray("children")?.let { arr ->
            for (i in 0 until arr.length()) resolveNodeAssets(arr.optJSONObject(i), copied)
        }
        node.optJSONArray("tabs")?.let { tabs ->
            for (i in 0 until tabs.length()) {
                val tab = tabs.optJSONObject(i) ?: continue
                tab.optJSONArray("children")?.let { arr ->
                    for (j in 0 until arr.length()) resolveNodeAssets(arr.optJSONObject(j), copied)
                }
            }
        }
    }

    fun export(ctx: Context, name: String = "ui_pack.zip"): File? =
        exportPack(ctx, UiThemePackBridge.withCurrentTheme(ctx, UiControlRuntime.loadPack(ctx)), name)

    /**
     * 导出给定 pack 为 zip；[extras] 是附加文本条目（路线 C 的 catalog.json / guide.md），
     * [manifestMeta] 会写入 manifest.json 顶层（如 page/scope），UiPack.fromJson 忽略未知字段。
     */
    fun exportPack(
        ctx: Context,
        pack: UiPack,
        name: String,
        extras: Map<String, String> = emptyMap(),
        manifestMeta: Map<String, String> = emptyMap()
    ): File? {
        val root = pack.toJson()
        for ((k, v) in manifestMeta) if (k.isNotBlank()) root.put(k, v)
        val overrides = root.optJSONObject("overrides") ?: JSONObject()
        val dir = File(ctx.filesDir, "ui_packs").apply { mkdirs() }
        val zip = File(dir, name)
        val entries = LinkedHashMap<String, File>()
        try {
            for (id in overrides.keys()) {
                val ov = overrides.optJSONObject(id) ?: continue
                val safeId = id.replace(Regex("[^A-Za-z0-9._-]"), "_")
                val clickPath = ov.optString("clickSound", "")
                if (clickPath.isNotBlank()) {
                    exportAsset(ctx, entries, clickPath, "audio/clicks/${safeId}_click", "ogg")?.let { ov.put("clickSound", it) }
                }
                val vis = ov.optJSONObject("visual") ?: continue
                for (field in IMAGE_FIELDS) {
                    val path = vis.optString(field, "")
                    if (path.isBlank()) continue
                    val f = File(path).let { if (it.isAbsolute) it else File(ctx.filesDir, path) }
                    if (!f.exists() || f.length() <= 0) continue
                    val ext = f.extension.ifBlank { "png" }
                    val safeId = id.replace(Regex("[^A-Za-z0-9._-]"), "_")
                    val entryName = "images/${safeId}_${field}.$ext"
                    entries[entryName] = f
                    vis.put(field, entryName)
                }
                vis.optJSONObject("spriteSheet")?.let { ss ->
                    val p = ss.optString("image", "")
                    if (p.isNotBlank()) {
                        val safeId = id.replace(Regex("[^A-Za-z0-9._-]"), "_")
                        exportAsset(ctx, entries, p, "images/${safeId}_sprite")?.let { ss.put("image", it) }
                    }
                }
                vis.optJSONObject("lottie")?.let { lo ->
                    val p = lo.optString("path", "")
                    if (p.isNotBlank()) {
                        val safeId = id.replace(Regex("[^A-Za-z0-9._-]"), "_")
                        exportAsset(ctx, entries, p, "anim/${safeId}_lottie", "json")?.let { lo.put("path", it) }
                    }
                }
            }
            root.optJSONArray("batch")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val bo = arr.optJSONObject(i) ?: continue
                    val path = bo.optString("image", "")
                    if (path.isBlank()) continue
                    val f = File(path).let { if (it.isAbsolute) it else File(ctx.filesDir, path) }
                    if (!f.exists() || f.length() <= 0) continue
                    val ext = f.extension.ifBlank { "png" }
                    val entryName = "images/batch_${i}.$ext"
                    entries[entryName] = f
                    bo.put("image", entryName)
                }
            }
            root.optJSONObject("wallpapers")?.let { wp ->
                for (key in wp.keys()) {
                    val specObj = wp.optJSONObject(key) ?: continue
                    val path = specObj.optString("path", "")
                    if (path.isBlank()) continue
                    val f = File(path).let { if (it.isAbsolute) it else File(ctx.filesDir, path) }
                    if (!f.exists() || f.length() <= 0) continue
                    val ext = f.extension.ifBlank { "png" }
                    val safeKey = key.replace(Regex("[^A-Za-z0-9._-]"), "_")
                    val entryName = "wallpapers/${safeKey}.$ext"
                    entries[entryName] = f
                    specObj.put("path", entryName)
                }
            }
            root.optJSONObject("audio")?.let { au ->
                for (key in au.keys()) {
                    val path = au.optString(key, "")
                    if (path.isBlank()) continue
                    val f = File(path).let { if (it.isAbsolute) it else File(ctx.filesDir, path) }
                    if (!f.exists() || f.length() <= 0) continue
                    val ext = f.extension.ifBlank { "mp3" }
                    val safeKey = key.replace(Regex("[^A-Za-z0-9._-]"), "_")
                    val lower = key.lowercase()
                    val isClick = lower == "click" || lower == "click_sound" || lower.startsWith("click.") ||
                        lower == "tap" || lower == "cursor"
                    val entryName = if (isClick) "audio/clicks/${safeKey}.$ext" else "audio/${safeKey}.$ext"
                    entries[entryName] = f
                    au.put(key, entryName)
                }
            }
            try {
                val counter = intArrayOf(0)
                root.optJSONObject("pages")?.let { ps ->
                    for (key in ps.keys()) {
                        val spec = ps.optJSONObject(key) ?: continue
                        exportNodeAssets(ctx, entries, spec.optJSONObject("root"), counter)
                    }
                }
            } catch (_: Throwable) {}
            ZipOutputStream(FileOutputStream(zip)).use { zos ->
                zos.putNextEntry(ZipEntry("manifest.json"))
                zos.write(root.toString(2).toByteArray(Charsets.UTF_8))
                zos.closeEntry()
                for ((entryName, text) in extras) {
                    if (entryName.isBlank() || entryName == "manifest.json") continue
                    zos.putNextEntry(ZipEntry(entryName))
                    zos.write(text.toByteArray(Charsets.UTF_8))
                    zos.closeEntry()
                }
                for ((entryName, f) in entries) {
                    zos.putNextEntry(ZipEntry(entryName))
                    FileInputStream(f).use { it.copyTo(zos) }
                    zos.closeEntry()
                }
            }
            return zip
        } catch (_: Throwable) {
            try { zip.delete() } catch (_: Throwable) {}
            return null
        }
    }

    /** 只读取 manifest.json 原始 JSON（用于读取 page/scope 等元数据）。 */
    fun readManifestObject(ctx: Context, uri: Uri): JSONObject? {
        return try {
            ctx.contentResolver.openInputStream(uri)?.use { ins ->
                ZipInputStream(ins).use { zis ->
                    var e = zis.nextEntry
                    while (e != null) {
                        if (!e.isDirectory && e.name == "manifest.json") {
                            val bytes = zis.readBytes()
                            if (bytes.size <= 8 * 1024 * 1024) {
                                return JSONObject(String(bytes, Charsets.UTF_8))
                            }
                        }
                        zis.closeEntry()
                        e = zis.nextEntry
                    }
                }
            }
            null
        } catch (_: Throwable) { null }
    }

    /** 只读取 manifest.json 做导入前预览，不落盘、不复制图片。 */
    fun readManifest(ctx: Context, uri: Uri): UiPack? =
        readManifestObject(ctx, uri)?.let { UiPack.fromJson(it) }

    fun importUri(ctx: Context, uri: Uri): Boolean {
        val pack = importUriToPack(ctx, uri) ?: return false
        UiControlRuntime.savePack(ctx, pack)
        return true
    }

    /** 读取 zip 并把图片/音频等素材复制到 ui_assets，返回解析后的 UiPack（不保存到 ui_pack.json）。 */
    fun importUriToPack(ctx: Context, uri: Uri): UiPack? {
        return try {
            val outDir = File(ctx.filesDir, "ui_assets").apply { mkdirs() }
            val files = HashMap<String, ByteArray>()
            ctx.contentResolver.openInputStream(uri)?.use { ins ->
                ZipInputStream(ins).use { zis ->
                    var e = zis.nextEntry
                    while (e != null) {
                        if (!e.isDirectory) {
                            val nm = e.name
                            if (nm == "manifest.json" || nm.startsWith("images/") || nm.startsWith("wallpapers/") || nm.startsWith("audio/") || nm.startsWith("anim/") || nm.startsWith("assets/")) {
                                val bytes = zis.readBytes()
                                if (bytes.size <= 16 * 1024 * 1024) files[nm] = bytes
                            }
                        }
                        zis.closeEntry()
                        e = zis.nextEntry
                    }
                }
            } ?: return null
            val manifest = files["manifest.json"] ?: return null
            val root = JSONObject(String(manifest, Charsets.UTF_8))
            val copied = HashMap<String, String>()
            for ((nm, bytes) in files) {
                if (!nm.startsWith("images/") && !nm.startsWith("wallpapers/") && !nm.startsWith("audio/") &&
                    !nm.startsWith("anim/") && !nm.startsWith("assets/")) continue
                val prefix = when {
                    nm.startsWith("wallpapers/") -> "wallpaper_"
                    nm.startsWith("audio/") -> "audio_"
                    nm.startsWith("anim/") -> "anim_"
                    nm.startsWith("assets/") -> "page_"
                    else -> ""
                }
                val rel = if (nm.startsWith("audio/")) {
                    nm.removePrefix("audio/").replace('/', '_')
                } else {
                    nm.substringAfterLast('/')
                }
                val base = prefix + rel.replace(Regex("[^A-Za-z0-9._-]"), "_")
                if (base.isBlank()) continue
                val out = File(outDir, base)
                out.writeBytes(bytes)
                copied[nm] = out.absolutePath
                copied[base] = out.absolutePath
                val fileName = nm.substringAfterLast('/')
                if (!copied.containsKey(fileName)) copied[fileName] = out.absolutePath
            }
            val overrides = root.optJSONObject("overrides") ?: JSONObject()
            for (id in overrides.keys()) {
                val ov = overrides.optJSONObject(id) ?: continue
                val clickPath = ov.optString("clickSound", "")
                if (clickPath.isNotBlank()) {
                    resolveCopied(copied, clickPath)?.let { ov.put("clickSound", it) }
                }
                val vis = ov.optJSONObject("visual") ?: continue
                for (field in IMAGE_FIELDS) {
                    val p = vis.optString(field, "")
                    if (p.isBlank()) continue
                    val resolved = copied[p] ?: copied[p.substringAfterLast('/')]
                    if (resolved != null) vis.put(field, resolved)
                }
                vis.optJSONObject("spriteSheet")?.let { ss ->
                    val p = ss.optString("image", "")
                    resolveCopied(copied, p)?.let { ss.put("image", it) }
                }
                vis.optJSONObject("lottie")?.let { lo ->
                    val p = lo.optString("path", "")
                    resolveCopied(copied, p)?.let { lo.put("path", it) }
                }
            }
            root.optJSONObject("pages")?.let { ps ->
                for (key in ps.keys()) {
                    val spec = ps.optJSONObject(key) ?: continue
                    resolveNodeAssets(spec.optJSONObject("root"), copied)
                }
            }
            root.optJSONArray("batch")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val bo = arr.optJSONObject(i) ?: continue
                    val p = bo.optString("image", "")
                    if (p.isBlank()) continue
                    val resolved = copied[p] ?: copied[p.substringAfterLast('/')]
                    if (resolved != null) bo.put("image", resolved)
                }
            }
            root.optJSONObject("wallpapers")?.let { wp ->
                for (key in wp.keys()) {
                    val raw = wp.opt(key)
                    val spec = when (raw) {
                        is String -> com.sideroca.shinian.core.ui.UiWallpaperSpec(path = raw)
                        is JSONObject -> com.sideroca.shinian.core.ui.UiWallpaperSpec.fromJson(raw)
                        else -> null
                    } ?: continue
                    val resolved = copied[spec.path] ?: copied[spec.path.substringAfterLast('/')]
                    if (resolved != null) wp.put(key, spec.copy(path = resolved).toJson())
                }
            }
            root.optJSONObject("audio")?.let { au ->
                for (key in au.keys()) {
                    val p = au.optString(key, "")
                    if (p.isBlank()) continue
                    val resolved = copied[p] ?: copied[p.substringAfterLast('/')]
                    if (resolved != null) au.put(key, resolved)
                }
            }
            UiPack.fromJson(root)
        } catch (_: Throwable) {
            null
        }
    }
}

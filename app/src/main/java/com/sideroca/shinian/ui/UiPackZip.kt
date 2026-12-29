package com.sideroca.shinian.ui

import android.content.Context
import android.net.Uri
import com.sideroca.shinian.core.ui.UiPack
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

    fun export(ctx: Context, name: String = "ui_pack.zip"): File? {
        val pack = UiThemePackBridge.withCurrentTheme(ctx, UiControlRuntime.loadPack(ctx))
        val root = pack.toJson()
        val overrides = root.optJSONObject("overrides") ?: JSONObject()
        val dir = File(ctx.filesDir, "ui_packs").apply { mkdirs() }
        val zip = File(dir, name)
        val entries = LinkedHashMap<String, File>()
        try {
            for (id in overrides.keys()) {
                val ov = overrides.optJSONObject(id) ?: continue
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
                    val entryName = "audio/${safeKey}.$ext"
                    entries[entryName] = f
                    au.put(key, entryName)
                }
            }
            ZipOutputStream(FileOutputStream(zip)).use { zos ->
                zos.putNextEntry(ZipEntry("manifest.json"))
                zos.write(root.toString(2).toByteArray(Charsets.UTF_8))
                zos.closeEntry()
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

    /** 只读取 manifest.json 做导入前预览，不落盘、不复制图片。 */
    fun readManifest(ctx: Context, uri: Uri): UiPack? {
        return try {
            ctx.contentResolver.openInputStream(uri)?.use { ins ->
                ZipInputStream(ins).use { zis ->
                    var e = zis.nextEntry
                    while (e != null) {
                        if (!e.isDirectory && e.name == "manifest.json") {
                            val bytes = zis.readBytes()
                            if (bytes.size <= 8 * 1024 * 1024) {
                                val root = JSONObject(String(bytes, Charsets.UTF_8))
                                return UiPack.fromJson(root)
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

    fun importUri(ctx: Context, uri: Uri): Boolean {
        return try {
            val outDir = File(ctx.filesDir, "ui_assets").apply { mkdirs() }
            val files = HashMap<String, ByteArray>()
            ctx.contentResolver.openInputStream(uri)?.use { ins ->
                ZipInputStream(ins).use { zis ->
                    var e = zis.nextEntry
                    while (e != null) {
                        if (!e.isDirectory) {
                            val nm = e.name
                            if (nm == "manifest.json" || nm.startsWith("images/") || nm.startsWith("wallpapers/") || nm.startsWith("audio/")) {
                                val bytes = zis.readBytes()
                                if (bytes.size <= 16 * 1024 * 1024) files[nm] = bytes
                            }
                        }
                        zis.closeEntry()
                        e = zis.nextEntry
                    }
                }
            } ?: return false
            val manifest = files["manifest.json"] ?: return false
            val root = JSONObject(String(manifest, Charsets.UTF_8))
            val copied = HashMap<String, String>()
            for ((nm, bytes) in files) {
                if (!nm.startsWith("images/") && !nm.startsWith("wallpapers/") && !nm.startsWith("audio/")) continue
                val prefix = when {
                    nm.startsWith("wallpapers/") -> "wallpaper_"
                    nm.startsWith("audio/") -> "audio_"
                    else -> ""
                }
                val base = prefix + nm.substringAfterLast('/').replace(Regex("[^A-Za-z0-9._-]"), "_")
                if (base.isBlank()) continue
                val out = File(outDir, base)
                out.writeBytes(bytes)
                copied[nm] = out.absolutePath
                copied[base] = out.absolutePath
            }
            val overrides = root.optJSONObject("overrides") ?: JSONObject()
            for (id in overrides.keys()) {
                val vis = overrides.optJSONObject(id)?.optJSONObject("visual") ?: continue
                for (field in IMAGE_FIELDS) {
                    val p = vis.optString(field, "")
                    if (p.isBlank()) continue
                    val resolved = copied[p] ?: copied[p.substringAfterLast('/')]
                    if (resolved != null) vis.put(field, resolved)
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
            val pack = UiPack.fromJson(root)
            UiControlRuntime.savePack(ctx, pack)
            true
        } catch (_: Throwable) {
            false
        }
    }
}

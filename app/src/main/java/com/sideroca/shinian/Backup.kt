package com.sideroca.shinian

import android.content.Context
import android.net.Uri
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream

/** 备份与恢复：把全部笔记 + 文件夹 + 图片打包成一个 zip；可再导入还原。 */
object Backup {

    /** 导出全部；成功返回"可读的保存位置"用于提示 */
    fun exportAll(ctx: Context): String {
        val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmm", java.util.Locale.CHINA).format(java.util.Date())
        val name = "拾念备份-" + stamp + ".zip"
        val tmp = File(ctx.cacheDir, name)
        java.util.zip.ZipOutputStream(BufferedOutputStream(FileOutputStream(tmp))).use { zos ->
            val root = org.json.JSONObject()
            val notesArr = org.json.JSONArray()
            Repo.allNotes().forEach { n ->
                val o = org.json.JSONObject()
                o.put("id", n.id)
                o.put("title", n.title)
                o.put("content", n.content)
                o.put("folder", n.folder)
                o.put("pinned", n.pinned)
                o.put("isPrivate", n.isPrivate)
                o.put("wall", n.wall)
                o.put("updatedAt", n.updatedAt)
                o.put("deletedAt", n.deletedAt)
                o.put("col", n.col)
                o.put("hx", n.hx.toDouble())
                o.put("hy", n.hy.toDouble())
                o.put("pageId", n.pageId)
                notesArr.put(o)
            }
            val foldersArr = org.json.JSONArray()
            Repo.folders().forEach { f ->
                val o = org.json.JSONObject()
                o.put("name", f.name)
                o.put("createdAt", f.createdAt)
                o.put("pos", f.pos)
                o.put("fx", f.fx.toDouble())
                o.put("fy", f.fy.toDouble())
                o.put("pageId", f.pageId)
                foldersArr.put(o)
            }
            val pagesArr = org.json.JSONArray()
            Repo.pages().forEach { p ->
                val o = org.json.JSONObject()
                o.put("id", p.id)
                o.put("name", p.name)
                o.put("pos", p.pos)
                o.put("createdAt", p.createdAt)
                pagesArr.put(o)
            }
            root.put("notes", notesArr)
            root.put("folders", foldersArr)
            root.put("pages", pagesArr)
            root.put("version", 2)
            zos.putNextEntry(java.util.zip.ZipEntry("shinian.json"))
            zos.write(root.toString().toByteArray(Charsets.UTF_8))
            zos.closeEntry()
            ctx.filesDir.listFiles()?.forEach { f ->
                if (f.isFile && (f.name.startsWith("image_") || f.name.startsWith("wallnote_") || f.name.startsWith("wall_"))) {
                    zos.putNextEntry(java.util.zip.ZipEntry("files/" + f.name))
                    f.inputStream().use { it.copyTo(zos) }
                    zos.closeEntry()
                }
            }
        }
        return if (android.os.Build.VERSION.SDK_INT >= 29) {
            try {
                val values = android.content.ContentValues().apply {
                    put(android.provider.MediaStore.Downloads.DISPLAY_NAME, name)
                    put(android.provider.MediaStore.Downloads.MIME_TYPE, "application/zip")
                    put(android.provider.MediaStore.Downloads.IS_PENDING, 1)
                }
                val resolver = ctx.contentResolver
                val uri = resolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                if (uri != null) {
                    resolver.openOutputStream(uri)?.use { out ->
                        tmp.inputStream().use { ins -> ins.copyTo(out) }
                    }
                    values.clear()
                    values.put(android.provider.MediaStore.Downloads.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                    "下载/" + name
                } else {
                    val dir = ctx.getExternalFilesDir("backup") ?: ctx.filesDir
                    val out = File(dir, name)
                    tmp.copyTo(out, overwrite = true)
                    out.absolutePath
                }
            } catch (t: Throwable) {
                val dir = ctx.getExternalFilesDir("backup") ?: ctx.filesDir
                val out = File(dir, name)
                tmp.copyTo(out, overwrite = true)
                out.absolutePath
            }
        } else {
            val dir = ctx.getExternalFilesDir("backup") ?: ctx.filesDir
            val out = File(dir, name)
            tmp.copyTo(out, overwrite = true)
            out.absolutePath
        }
    }

    /** 导入备份；返回导入的笔记条数。同 ID 覆盖、新 ID 追加。 */
    fun importAll(ctx: Context, uri: Uri): Int {
        var count = 0
        ctx.contentResolver.openInputStream(uri)?.use { ins ->
            java.util.zip.ZipInputStream(ins.buffered()).use { zis ->
                var e = zis.nextEntry
                var json: String? = null
                while (e != null) {
                    val nm = e.name
                    if (nm == "shinian.json") {
                        json = zis.readBytes().toString(Charsets.UTF_8)
                    } else if (nm.startsWith("files/")) {
                        val fname = nm.removePrefix("files/")
                        if (fname.isNotEmpty() && !fname.contains('/')) {
                            val f = File(ctx.filesDir, fname)
                            FileOutputStream(f).use { zis.copyTo(it) }
                        }
                    }
                    zis.closeEntry()
                    e = zis.nextEntry
                }
                val js = json ?: return 0
                val root = org.json.JSONObject(js)
                // 页面（v2 起）；老备份没有这一段 → 下面兜底建一个 id=1 的「主页」
                val pagesArr = root.optJSONArray("pages")
                if (pagesArr != null) {
                    for (i in 0 until pagesArr.length()) {
                        val o = pagesArr.getJSONObject(i)
                        Repo.importPage(
                            PageEntity(
                                id = o.getLong("id"),
                                name = o.optString("name", "主页"),
                                pos = o.optLong("pos", 0L),
                                createdAt = o.optLong("createdAt", 0L)
                            )
                        )
                    }
                }
                val foldersArr = root.optJSONArray("folders")
                if (foldersArr != null) {
                    for (i in 0 until foldersArr.length()) {
                        val o = foldersArr.getJSONObject(i)
                        Repo.importFolder(
                            FolderEntity(
                                name = o.getString("name"),
                                createdAt = o.optLong("createdAt", 0L),
                                pos = o.optLong("pos", 0L),
                                fx = o.optDouble("fx", -1.0).toFloat(),
                                fy = o.optDouble("fy", -1.0).toFloat(),
                                pageId = o.optLong("pageId", 1L)
                            )
                        )
                    }
                }
                val notesArr = root.optJSONArray("notes")
                if (notesArr != null) {
                    for (i in 0 until notesArr.length()) {
                        val o = notesArr.getJSONObject(i)
                        Repo.importNote(
                            Note(
                                id = o.getLong("id"),
                                title = o.optString("title"),
                                content = o.optString("content"),
                                folder = o.optString("folder"),
                                pinned = o.optBoolean("pinned"),
                                isPrivate = o.optBoolean("isPrivate"),
                                wall = o.optString("wall"),
                                updatedAt = o.optLong("updatedAt", 0L),
                                deletedAt = o.optLong("deletedAt", 0L),
                                col = o.optInt("col", -1),
                                hx = o.optDouble("hx", -1.0).toFloat(),
                                hy = o.optDouble("hy", -1.0).toFloat(),
                                pageId = o.optLong("pageId", 1L)
                            )
                        )
                        count++
                    }
                }
                // 老备份（v1）没有分页信息 → 兜底建一个「主页」，避免恢复后笔记无处可去
                if (Repo.pages().isEmpty()) Repo.ensurePage(1L)
            }
        }
        return count
    }
}

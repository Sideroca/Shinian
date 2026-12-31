package com.sideroca.shinian

import android.content.Context
import android.net.Uri
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream

/**
 * 备份与恢复：把全部笔记 + 文件夹 + 图片打包成一个 zip；可再导入还原。
 *
 * ★ 数据安全（用户反复强调）：更新 App 不能丢内容。所以这里多了一层
 *   「自动快照」——每次版本变化 / 每天首次启动，在 App 私有目录留一份同格式 zip。
 *   它和手动导出**完全同格式**，所以恢复通道也是同一条。
 */
object Backup {

    private const val AUTO_DIR = "autobackup"
    private const val KEEP_AUTO = 7

    /** 导出全部；成功返回"可读的保存位置"用于提示 */
    fun exportAll(ctx: Context): String {
        // 顺手清掉历史版本遗留在 cacheDir 的导出临时 zip（不碰用户“下载”里的正式备份）。
        try {
            ctx.cacheDir.listFiles()?.forEach { f ->
                if (f.isFile && f.name.startsWith("拾念备份-") && (f.name.endsWith(".zip") || f.name.endsWith(".zip.tmp"))) {
                    try { f.delete() } catch (_: Throwable) {}
                }
            }
        } catch (_: Throwable) {}
        val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmm", java.util.Locale.CHINA).format(java.util.Date())
        val name = "拾念备份-" + stamp + ".zip"
        val tmp = File(ctx.cacheDir, name)
        try {
            buildZip(ctx, tmp)
            return copyExportToDestination(ctx, name, tmp)
        } finally {
            // 临时 zip 可能是一份完整媒体备份：复制完成/失败都必须删除。
            try { if (tmp.exists()) tmp.delete() } catch (_: Throwable) {}
        }
    }

    private fun copyExportToDestination(ctx: Context, name: String, tmp: File): String {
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

    /** 把「全部笔记 + 文件夹 + 页面 + 图片」写进一个 zip。手动导出带全部媒体；自动快照只写文本/JSON。 */
    fun buildZip(ctx: Context, outFile: File, includeFiles: Boolean = true) {
        outFile.parentFile?.mkdirs()
        java.util.zip.ZipOutputStream(BufferedOutputStream(FileOutputStream(outFile))).use { zos ->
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
                o.put("createdAt", n.createdAt)
                o.put("deletedAt", n.deletedAt)
                o.put("col", n.col)
                o.put("hx", n.hx.toDouble())
                o.put("hy", n.hy.toDouble())
                o.put("pageId", n.pageId)
                o.put("isHome", n.isHome)
                o.put("fx", n.fx.toDouble())
                o.put("fy", n.fy.toDouble())
                o.put("hasFXY", n.hasFXY)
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
                o.put("hasCustom", f.hasCustom)
                o.put("parent", f.parent)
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
            root.put("version", 6)
            zos.putNextEntry(java.util.zip.ZipEntry("shinian.json"))
            zos.write(root.toString().toByteArray(Charsets.UTF_8))
            zos.closeEntry()

            // ★ 额外送一份「纯文本」：就算将来拾念的格式大改，也能用别的软件打开
            Repo.allNotes().forEach { n ->
                if (n.content.isBlank()) return@forEach
                val plain = RichText.plain(n.content)
                if (plain.isNotBlank()) {
                    val safe = (n.title.ifBlank { "无标题" })
                        .replace(Regex("[\\\\/:*?\"<>|\\n\\r\\t]"), "_")
                        .take(40)
                    val entry = java.util.zip.ZipEntry("文本/" + safe + "-" + n.id + ".txt")
                    zos.putNextEntry(entry)
                    zos.write((n.title + "\n\n" + plain).toByteArray(Charsets.UTF_8))
                    zos.closeEntry()
                }
            }

            // 自动快照只备份笔记文本/文件夹/页面（JSON）：媒体文件本体留在 files/media，
            // 恢复数据库不会动媒体；再复制整份媒体只会 7 倍膨胀且导入受体积限制。
            if (includeFiles) {
                ctx.filesDir.listFiles()?.forEach { f ->
                    if (f.isFile && isUserFile(f.name)) {
                        zos.putNextEntry(java.util.zip.ZipEntry("files/" + f.name))
                        f.inputStream().use { it.copyTo(zos) }
                        zos.closeEntry()
                    }
                }
                val dirs = listOf("media", "backnotes", "ambient", "skin_components", "legacy_note_backup")
                for (dn in dirs) {
                    val dir = File(ctx.filesDir, dn)
                    if (!dir.exists()) continue
                    dir.walkTopDown().forEach { f ->
                        if (f.isFile) {
                            val rel = f.relativeTo(ctx.filesDir).path.replace('\\', '/')
                            if (rel.isNotEmpty() && !rel.contains("..")) {
                                zos.putNextEntry(java.util.zip.ZipEntry("files/" + rel))
                                f.inputStream().use { it.copyTo(zos) }
                                zos.closeEntry()
                            }
                        }
                    }
                }
            }
        }
    }

    private fun isUserFile(name: String): Boolean =
        name.startsWith("image_") || name.startsWith("video_") || name.startsWith("audio_") ||
            name.startsWith("wallnote_") || name.startsWith("wall_") ||
            name.startsWith("dyn_") || name.startsWith("dynnote_") || name.startsWith("covernote_") ||
            name.startsWith("burn_custom.") || name.startsWith("burn_effect_custom.") ||
            name == "cursor_custom.png" || name == "bh_custom.png" || name == "bh_custom_orig.png" ||
            name == "folder_icon.png" || name == "video_sound_icon.png" || name == "home_audio_icon.img" ||
            name == "home_audio_link.img" || name == "settings_wall.jpg" || name == "panel_wallpaper.jpg" ||
            name == "final_scene.json"

    /** 导入备份；返回导入的笔记条数。同 ID 覆盖、新 ID 追加。 */
    fun importAll(ctx: Context, uri: Uri): Int {
        return try {
            ctx.contentResolver.openInputStream(uri)?.use { ins -> importStream(ctx, ins) } ?: 0
        } catch (t: Throwable) {
            Logs.e("Backup", t, "导入备份失败")
            0
        }
    }

    /** 从已经打开的 zip 流恢复（自动备份也走这里） */
    fun importStream(ctx: Context, input: InputStream): Int {
        val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.CHINA)
            .format(java.util.Date())
        val tmpDir = File(ctx.cacheDir, "import_" + stamp).apply { mkdirs() }
        var count = 0
        try {
            var json: String? = null
            var totalBytes = 0L
            var fileEntries = 0
            java.util.zip.ZipInputStream(input.buffered()).use { zis ->
                var e = zis.nextEntry
                while (e != null) {
                    val nm = e.name
                    if (nm == "shinian.json") {
                        json = zis.readBytes().toString(Charsets.UTF_8)
                    } else if (nm.startsWith("files/")) {
                        val fname = nm.removePrefix("files/")
                        val parts = fname.replace('\\', '/').split('/').filter { it.isNotEmpty() }
                        val safe = parts.isNotEmpty() && parts.none { it == "." || it == ".." }
                        if (safe) {
                            fileEntries++
                            if (fileEntries > 5000) throw IllegalStateException("备份文件条目过多")
                            val f = File(tmpDir, parts.joinToString("/"))
                            f.parentFile?.mkdirs()
                            FileOutputStream(f).use { out ->
                                val copied = zis.copyTo(out)
                                totalBytes += copied
                                if (totalBytes > 8L * 1024 * 1024 * 1024) {
                                    throw IllegalStateException("备份媒体超过 8GB")
                                }
                            }
                        }
                    }
                    zis.closeEntry()
                    e = zis.nextEntry
                }
            }

            // ★ 先验证 JSON，再动数据库；坏备份不会留下半套数据
            val js = json ?: return 0
            val root = try {
                org.json.JSONObject(js)
            } catch (t: Throwable) {
                Logs.e("Backup", t, "备份 JSON 无效，已取消导入")
                return 0
            }
            val ver = root.optInt("version", 1)
            if (ver > 6) Logs.w("Backup", "备份版本 " + ver + " 高于当前 6，按已知字段导入")

            // ★ 导入前先自动快照当前库：导入本身失败也能回到导入前
            autoNow(ctx)

            // ★ 页面/文件夹/笔记放在一个 Room 事务里：任何一条坏数据都整体回滚
            Repo.transaction {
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
                        val fx = o.optDouble("fx", -1.0).toFloat()
                        val fy = o.optDouble("fy", -1.0).toFloat()
                        val rawParent = o.optString("parent", "")
                        Repo.importFolder(
                            FolderEntity(
                                name = o.getString("name"),
                                createdAt = o.optLong("createdAt", 0L),
                                pos = o.optLong("pos", 0L),
                                fx = fx,
                                fy = fy,
                                pageId = o.optLong("pageId", 1L),
                                hasCustom = o.optBoolean("hasCustom", fx >= 0f && fy >= 0f),
                                parent = if (rawParent.isEmpty()) ROOT_PARENT else rawParent
                            )
                        )
                    }
                }
                val notesArr = root.optJSONArray("notes")
                if (notesArr != null) {
                    for (i in 0 until notesArr.length()) {
                        val o = notesArr.getJSONObject(i)
                        val hx = o.optDouble("hx", -1.0).toFloat()
                        val hy = o.optDouble("hy", -1.0).toFloat()
                        val nfx = o.optDouble("fx", -1.0).toFloat()
                        val nfy = o.optDouble("fy", -1.0).toFloat()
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
                                createdAt = o.optLong("createdAt", o.optLong("updatedAt", 0L)),
                                deletedAt = o.optLong("deletedAt", 0L),
                                col = o.optInt("col", -1),
                                hx = hx,
                                hy = hy,
                                pageId = o.optLong("pageId", 1L),
                                isHome = o.optBoolean("isHome", hx >= 0f),
                                fx = nfx,
                                fy = nfy,
                                hasFXY = o.optBoolean("hasFXY", false)
                            )
                        )
                        count++
                    }
                }
                // 老备份（v1）没有分页信息 → 兜底建一个「主页」，避免恢复后笔记无处可去
                if (Repo.pages().isEmpty()) Repo.ensurePage(1L)
            }

            // 数据库提交成功后再落媒体文件：DB 失败时不会留下半套引用
            tmpDir.walkTopDown().forEach { src ->
                try {
                    if (src.isFile) {
                        val rel = src.relativeTo(tmpDir).path
                        val dest = File(ctx.filesDir, rel)
                        dest.parentFile?.mkdirs()
                        src.copyTo(dest, overwrite = true)
                    }
                } catch (t: Throwable) {
                    Logs.e("Backup", t, "媒体写入失败：" + src.name)
                }
            }
            return count
        } catch (t: Throwable) {
            Logs.e("Backup", t, "导入失败（已回滚）")
            return 0
        } finally {
            try {
                if (tmpDir.exists()) tmpDir.deleteRecursively()
            } catch (t: Throwable) {
            }
        }
    }

    // ───────────────────────── 开库前快照（防迁移/升级意外） ─────────────────────────

    /**
     * 在 Room 打开数据库**之前**，把 `shinian.db`（含 -wal/-shm）原样复制一份。
     *
     * 为什么不能只靠 autoIfDue：autoIfDue 要等 Repo.init 之后才能读笔记，
     * 万一新版本的数据库迁移本身出问题，那时已经晚了。这个函数不碰 Room、不碰 Repo，
     * 只做文件复制 —— 是升级前最后一道“原样快照”。
     */
    fun snapshotDbBeforeOpen(ctx: Context) {
        try {
            val sp = ctx.getSharedPreferences("shinian", Context.MODE_PRIVATE)
            val last = sp.getString("last_run_version", "") ?: ""
            if (last == BuildConfig.VERSION_NAME) return

            val db = ctx.getDatabasePath("shinian.db")
            if (!db.exists()) return
            val dir = File(ctx.filesDir, "autobackup/preopen")
            dir.mkdirs()
            val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.CHINA)
                .format(java.util.Date())
            val tag = "升级前-v" + BuildConfig.VERSION_NAME + "-" + stamp
            val base = tag + ".db"
            listOf("", "-wal", "-shm").forEach { suffix ->
                val src = File(db.path + suffix)
                if (src.exists()) src.copyTo(File(dir, base + suffix), overwrite = true)
            }
            // 只留最近 3 份（每份最多 3 个文件）
            val olds = (dir.listFiles()?.filter { it.isFile } ?: emptyList())
                .sortedByDescending { it.lastModified() }
            olds.drop(9).forEach { try { it.delete() } catch (t: Throwable) {} }
        } catch (t: Throwable) {
            // 这一步失败不能阻止 App 启动
        }
    }

    /**
     * 开库失败（迁移异常/数据库损坏）时的最后一道自救：
     * 把最近一份「升级前原样快照」复制回数据库位置，再让上层重试一次。
     *
     * 这一步只在 [Repo.init] 抛异常时调用，正常启动永远不会覆盖现有数据库。
     */
    /** 所有「升级前原样快照」，新的在前 */
    fun listPreopen(ctx: Context): List<File> {
        val dir = File(ctx.filesDir, "autobackup/preopen")
        return (dir.listFiles()?.filter { it.isFile && it.name.endsWith(".db") } ?: emptyList())
            .sortedByDescending { it.lastModified() }
    }

    /** 把指定的一份 preopen 快照复制回数据库位置（含 -wal/-shm） */
    fun restorePreopen(ctx: Context, snapshot: File): Boolean {
        return try {
            val dir = snapshot.parentFile ?: return false
            val target = ctx.getDatabasePath("shinian.db")
            target.parentFile?.mkdirs()
            // 先清掉旧的 -wal/-shm，避免它们和新 db 对不上
            listOf("", "-wal", "-shm").forEach { suffix ->
                try {
                    File(target.path + suffix).delete()
                } catch (t: Throwable) {
                }
            }
            snapshot.copyTo(target, overwrite = true)
            val base = snapshot.name.removeSuffix(".db")
            listOf("-wal", "-shm").forEach { suffix ->
                val src = File(dir, base + ".db" + suffix)
                if (src.exists()) {
                    try {
                        src.copyTo(File(target.path + suffix), overwrite = true)
                    } catch (t: Throwable) {
                    }
                }
            }
            Logs.w("Backup", "开库失败 → 已恢复到升级前快照 " + snapshot.name)
            true
        } catch (t: Throwable) {
            Logs.e("Backup", t, "恢复升级前快照失败：" + snapshot.name)
            false
        }
    }

    fun restoreLatestPreopen(ctx: Context): Boolean =
        listPreopen(ctx).firstOrNull()?.let { restorePreopen(ctx, it) } ?: false

    // ───────────────────────── 自动快照 ─────────────────────────

    /** 每次版本变化 / 每天首次启动，在私有目录留一份自动快照；失败静默，不影响使用。 */
    @Synchronized
    fun autoIfDue(ctx: Context) {
        try {
            val version = BuildConfig.VERSION_NAME
            val today = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.CHINA)
                .format(java.util.Date())
            val lastVersion = Settings.lastRunVersion()
            val lastDay = Settings.autoBackupDay()
            if (version == lastVersion && today == lastDay) return

            val dir = File(ctx.filesDir, AUTO_DIR)
            dir.mkdirs()
            val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.CHINA)
                .format(java.util.Date())
            val tag = if (version != lastVersion) "升级-" + version else "每日"
            val out = File(dir, "自动-" + tag + "-" + stamp + ".zip")
            buildZip(ctx, out, includeFiles = false)
            if (out.exists() && out.length() > 0) {
                Settings.setLastRunVersion(version)
                Settings.setAutoBackupDay(today)
                rotate(dir)
                Logs.i("Backup", "自动快照完成：" + out.name + "（" + out.length() / 1024 + " KB）")
            }
        } catch (t: Throwable) {
            Logs.e("Backup", t, "自动快照失败（不影响正常使用）")
        }
    }

    /** 立刻做一份自动快照（设置页「立即备份」用） */
    @Synchronized
    fun autoNow(ctx: Context): File? {
        return try {
            val dir = File(ctx.filesDir, AUTO_DIR)
            dir.mkdirs()
            val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.CHINA)
                .format(java.util.Date())
            val out = File(dir, "自动-手动-" + stamp + ".zip")
            buildZip(ctx, out, includeFiles = false)
            rotate(dir)
            out
        } catch (t: Throwable) {
            Logs.e("Backup", t, "手动快照失败")
            null
        }
    }

    fun listAuto(ctx: Context): List<File> {
        val dir = File(ctx.filesDir, AUTO_DIR)
        return (dir.listFiles()?.filter { it.isFile && it.name.endsWith(".zip") } ?: emptyList())
            .sortedByDescending { it.lastModified() }
    }

    fun importAuto(ctx: Context, f: File): Int {
        return try {
            f.inputStream().use { importStream(ctx, it) }
        } catch (t: Throwable) {
            Logs.e("Backup", t, "恢复自动快照失败")
            0
        }
    }

    fun autoBackupTotalBytes(ctx: Context): Long =
        listAuto(ctx).sumOf { it.length().coerceAtLeast(0L) }

    /** 清理旧自动备份：保留最新一份，其余按数量(7)/总量(64MB)轮换；返回释放字节数。 */
    @Synchronized
    fun cleanupAuto(ctx: Context): Long {
        val before = autoBackupTotalBytes(ctx)
        try {
            val dir = File(ctx.filesDir, AUTO_DIR)
            val newest = listAuto(ctx).firstOrNull()
            val max = com.sideroca.shinian.core.data.AutoBackupRetention.MAX_TOTAL_BYTES
            if (newest == null || newest.length() > max) {
                // 旧版含媒体的大包：先做一份新的纯文本快照，再按“只留最新”删除旧大包。
                autoNow(ctx)
            } else {
                rotate(dir)
            }
            // 顺手清掉导出遗留缓存临时 zip / import 目录。
            try {
                ctx.cacheDir.listFiles()?.forEach { f ->
                    if (f.isFile && f.name.startsWith("拾念备份-") && f.name.endsWith(".zip")) {
                        try { f.delete() } catch (_: Throwable) {}
                    } else if (f.isDirectory && f.name.startsWith("import_")) {
                        try { f.deleteRecursively() } catch (_: Throwable) {}
                    }
                }
            } catch (_: Throwable) {}
        } catch (_: Throwable) {}
        val after = autoBackupTotalBytes(ctx)
        return (before - after).coerceAtLeast(0L)
    }

    private fun rotate(dir: File) {
        val files = (dir.listFiles()?.filter { it.isFile && it.name.endsWith(".zip") }
            ?: return).sortedByDescending { it.lastModified() }
        if (files.isEmpty()) return
        val keep = com.sideroca.shinian.core.data.AutoBackupRetention
            .keepIndexes(files.map { it.length() }).toHashSet()
        for ((i, f) in files.withIndex()) {
            if (i in keep) continue
            try {
                f.delete()
                Logs.i("Backup", "清理旧自动备份：" + f.name + "（" + f.length() / 1024 + " KB）")
            } catch (_: Throwable) {
            }
        }
    }
}

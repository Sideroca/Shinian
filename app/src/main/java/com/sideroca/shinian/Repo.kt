package com.sideroca.shinian

import android.content.Context
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/** 数据仓库：纯本地数据库（Room），不联网 */
object Repo {

    private val defaultFolders = listOf("剧情", "角色", "系统", "素材", "待遴选", "闪译", "杂想")

    private val MIGRATION_1_2 = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("CREATE TABLE IF NOT EXISTS `folders` (`name` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`name`))")
        }
    }

    private val MIGRATION_2_3 = object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE notes ADD COLUMN wall TEXT NOT NULL DEFAULT ''")
        }
    }

    private val MIGRATION_3_4 = object : Migration(3, 4) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE folders ADD COLUMN pos INTEGER NOT NULL DEFAULT 0")
            db.execSQL("UPDATE folders SET pos = rowid")
        }
    }

    private val MIGRATION_4_5 = object : Migration(4, 5) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE folders ADD COLUMN fx REAL NOT NULL DEFAULT -1")
            db.execSQL("ALTER TABLE folders ADD COLUMN fy REAL NOT NULL DEFAULT -1")
        }
    }

    private val MIGRATION_5_6 = object : Migration(5, 6) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE notes ADD COLUMN deletedAt INTEGER NOT NULL DEFAULT 0")
        }
    }

    private val MIGRATION_6_7 = object : Migration(6, 7) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE notes ADD COLUMN col INTEGER NOT NULL DEFAULT -1")
        }
    }

    private val MIGRATION_7_8 = object : Migration(7, 8) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE notes ADD COLUMN hx REAL NOT NULL DEFAULT -1")
            db.execSQL("ALTER TABLE notes ADD COLUMN hy REAL NOT NULL DEFAULT -1")
        }
    }

    private val MIGRATION_8_9 = object : Migration(8, 9) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE folders ADD COLUMN pageId INTEGER NOT NULL DEFAULT 1")
            db.execSQL("ALTER TABLE notes ADD COLUMN pageId INTEGER NOT NULL DEFAULT 1")
            db.execSQL("CREATE TABLE IF NOT EXISTS `pages` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `pos` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)")
            db.execSQL("INSERT INTO pages (name, pos, createdAt) VALUES ('主页', 0, " + System.currentTimeMillis() + ")")
        }
    }

    private val MIGRATION_9_10 = object : Migration(9, 10) {
        override fun migrate(db: SupportSQLiteDatabase) {
            // 删除「蓝湖」壁纸：用过蓝湖(open:0)的笔记回退默认（'none' = 无壁纸 / 纸色）；
            // 「书布」顺位(open:1 → open:0)
            db.execSQL("UPDATE notes SET wall = 'none' WHERE wall = 'open:0'")
            db.execSQL("UPDATE notes SET wall = 'open:0' WHERE wall = 'open:1'")
        }
    }

    private val MIGRATION_10_11 = object : Migration(10, 11) {
        override fun migrate(db: SupportSQLiteDatabase) {
            // 显式“在首页/自定义位置”标志：不再用 hx>=0 / fx>=0 当哨兵，允许拖到负坐标
            db.execSQL("ALTER TABLE notes ADD COLUMN isHome INTEGER NOT NULL DEFAULT 0")
            db.execSQL("UPDATE notes SET isHome = 1 WHERE hx >= 0")
            db.execSQL("ALTER TABLE folders ADD COLUMN hasCustom INTEGER NOT NULL DEFAULT 0")
            db.execSQL("UPDATE folders SET hasCustom = 1 WHERE fx >= 0 AND fy >= 0")
        }
    }

    private val MIGRATION_11_12 = object : Migration(11, 12) {
        override fun migrate(db: SupportSQLiteDatabase) {
            // 文件夹画布页：笔记在所属文件夹里的自由坐标
            db.execSQL("ALTER TABLE notes ADD COLUMN fx REAL NOT NULL DEFAULT -1")
            db.execSQL("ALTER TABLE notes ADD COLUMN fy REAL NOT NULL DEFAULT -1")
            db.execSQL("ALTER TABLE notes ADD COLUMN hasFXY INTEGER NOT NULL DEFAULT 0")
            // 文件夹嵌套：空 = 顶层
            db.execSQL("ALTER TABLE folders ADD COLUMN parent TEXT NOT NULL DEFAULT ''")
        }
    }

    private val MIGRATION_12_13 = object : Migration(12, 13) {
        override fun migrate(db: SupportSQLiteDatabase) {
            // 笔记创建时间：旧数据没有真实创建时间，只能用 updatedAt 兜底（新笔记起准确）
            db.execSQL("ALTER TABLE notes ADD COLUMN createdAt INTEGER NOT NULL DEFAULT 0")
            db.execSQL("UPDATE notes SET createdAt = updatedAt WHERE createdAt = 0")
        }
    }

    private val MIGRATION_13_14 = object : Migration(13, 14) {
        override fun migrate(db: SupportSQLiteDatabase) {
            // 顶层文件夹改用 ROOT_PARENT（\u0001），把空字符串留给“名字为空的文件夹”
            db.execSQL("UPDATE folders SET parent = char(1) WHERE parent = ''")
        }
    }

    private var db: AppDb? = null

    fun init(c: Context) {
        if (db == null) {
            db = Room.databaseBuilder(c.applicationContext, AppDb::class.java, "shinian.db")
                .addMigrations(
                    MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5,
                    MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9,
                    MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13,
                    MIGRATION_13_14
                )
                .allowMainThreadQueries()
                .build()
            seedIfNeeded()
        }
    }

    /** 开库失败自救用：关掉可能半开的 Room 实例，允许重试一次 */
    fun resetForRecovery() {
        try {
            db?.close()
        } catch (t: Throwable) {
        }
        db = null
    }

    private fun d(): AppDb = db ?: throw IllegalStateException("Repo 未初始化")

    /** 让一组写操作要么全成、要么全回滚（备份导入用） */
    fun <T> transaction(block: () -> T): T =
        d().runInTransaction(java.util.concurrent.Callable { block() })

    fun inFolder(folder: String): List<Note> = d().noteDao().inFolder(folder)
    fun byId(id: Long): Note? = d().noteDao().byId(id)
    fun update(n: Note) = d().noteDao().update(n)
    fun counts(): List<FolderCount> = d().noteDao().counts()

    fun folders(): List<FolderEntity> = d().noteDao().folders()

    fun topFolders(pageId: Long): List<FolderEntity> = d().noteDao().topFolders(pageId)

    fun childFolders(parent: String): List<FolderEntity> = d().noteDao().childFolders(parent)

    fun folderNames(): List<String> = folders().map { it.name }

    fun reorderFolders(names: List<String>) {
        names.forEachIndexed { i, n -> d().noteDao().setFolderPos(n, i.toLong()) }
    }

    fun setFolderXY(name: String, x: Float, y: Float) = d().noteDao().setFolderXY(name, x, y)

    fun resetFolderXYs() = d().noteDao().resetFolderXYs()

    /** 返回该文件夹及其全部后代文件夹的名字（含自身）。 */
    fun subtreeFolderNames(name: String): List<String> {
        val all = folders()
        val out = ArrayList<String>()
        val queue = ArrayDeque<String>()
        queue.add(name)
        val seen = HashSet<String>()
        while (queue.isNotEmpty()) {
            val cur = queue.removeFirst()
            if (!seen.add(cur)) continue
            out.add(cur)
            all.filter { it.parent == cur }.forEach { queue.add(it.name) }
        }
        return out
    }

    fun subtreeNoteCount(name: String): Int =
        subtreeFolderNames(name).sumOf { inFolder(it).size }

    fun deleteFolder(name: String) {
        val names = subtreeFolderNames(name)
        val ids = names.flatMap { inFolder(it).map { n -> n.id } }.distinct()
        if (ids.isNotEmpty()) softDelete(ids)
        names.forEach { d().noteDao().deleteFolder(it) }
    }

    /** 重命名文件夹：同时迁移它名下的笔记、子文件夹的 parent；允许改成空/纯空格名 */
    fun renameFolder(oldName: String, newName: String): Boolean {
        val n = newName
        if (n.length > 16) return false
        if (n == oldName) return true
        if (folders().any { it.name == n }) return false
        return try {
            transaction {
                d().noteDao().renameFolderInNotes(oldName, n)
                d().noteDao().renameFolderInParents(oldName, n)
                d().noteDao().renameFolderRow(oldName, n)
            }
            true
        } catch (t: Throwable) {
            Logs.e("Repo", t, "重命名文件夹失败")
            false
        }
    }

    fun addFolder(name: String, pageId: Long = 1L, parent: String = ROOT_PARENT): Boolean {
        // 标题允许为空或纯空格，不再自动改名叫「未命名」/也不 trim 掉空格
        val n = name
        if (n.length > 16) return false
        if (folders().any { it.name == n }) return false
        val nextPos = (folders().maxOfOrNull { it.pos } ?: -1L) + 1L
        d().noteDao().insertFolder(FolderEntity(
            name = n,
            createdAt = System.currentTimeMillis(),
            pos = nextPos,
            pageId = pageId,
            parent = parent
        ))
        return true
    }

    private fun nextUntitledFolderName(): String {
        val base = "未命名"
        if (folders().none { it.name == base }) return base
        var i = 2
        while (i < 10000) {
            val candidate = base + i
            if (folders().none { it.name == candidate }) return candidate
            i++
        }
        return base + System.currentTimeMillis()
    }

    fun create(folder: String): Long {
        val now = System.currentTimeMillis()
        val n = Note(title = "", content = "", folder = folder, updatedAt = now, createdAt = now)
        return d().noteDao().insert(n)
    }

    fun pin(ids: List<Long>) = d().noteDao().pin(ids)
    fun privatize(ids: List<Long>) = d().noteDao().privatize(ids)
    fun moveTo(ids: List<Long>, folder: String) = d().noteDao().moveTo(ids, folder)
    fun deleteByIds(ids: List<Long>) = d().noteDao().deleteByIds(ids)

    fun softDelete(ids: List<Long>) = d().noteDao().softDelete(ids, System.currentTimeMillis())

    fun trashList(): List<Note> = d().noteDao().trashList()

    fun restoreFromTrash(ids: List<Long>) = d().noteDao().restore(ids)

    fun purge(ids: List<Long>) = d().noteDao().deleteByIds(ids)

    fun emptyTrash() = d().noteDao().emptyTrash()

    fun purgeOlder(cutoff: Long) = d().noteDao().purgeOlder(cutoff)

    fun search(q: String): List<Note> = d().noteDao().search(q)

    fun allNotes(): List<Note> = d().noteDao().allNotes()

    fun importFolder(f: FolderEntity) {
        d().noteDao().insertFolderIgnore(f)
    }

    fun importNote(n: Note) {
        d().noteDao().insertNoteReplace(n)
    }

    fun setNoteCol(id: Long, col: Int) = d().noteDao().setCol(id, col)

    fun homeNotes(): List<Note> = d().noteDao().homeNotes()

    fun setNoteXY(id: Long, x: Float, y: Float) = d().noteDao().setNoteXY(id, x, y)

    fun setFolderNoteXY(id: Long, x: Float, y: Float) = d().noteDao().setFolderNoteXY(id, x, y)

    fun createHomeNote(folder: String, title: String, x: Float, y: Float, pageId: Long = 1L): Long {
        val now = System.currentTimeMillis()
        val n = Note(
            title = title,
            content = "",
            folder = folder,
            updatedAt = now,
            createdAt = now,
            hx = x,
            hy = y,
            pageId = pageId,
            isHome = true
        )
        return d().noteDao().insert(n)
    }

    /** 在文件夹画布页里新建笔记：只属于该文件夹，不自动出现在首页。 */
    fun createFolderNote(folder: String, title: String, x: Float, y: Float): Long {
        val now = System.currentTimeMillis()
        val n = Note(
            title = title,
            content = "",
            folder = folder,
            updatedAt = now,
            createdAt = now,
            fx = x,
            fy = y,
            hasFXY = true
        )
        return d().noteDao().insert(n)
    }

    // ===== 首页分页 =====
    fun pages(): List<PageEntity> = d().pageDao().pages()

    fun importPage(p: PageEntity) {
        d().pageDao().insertPageReplace(p)
    }

    /** 备份导入兜底：确保存在一个 id 指定的页面（老备份无分页信息时用） */
    fun ensurePage(id: Long = 1L, name: String = "主页") {
        if (pages().any { it.id == id }) return
        d().pageDao().insertPageReplace(PageEntity(id = id, name = name, pos = 0L, createdAt = System.currentTimeMillis()))
    }

    fun addPage(name: String): Long? {
        val n = name
        if (n.length > 8) return null
        // 空/纯空格页面名允许重复；普通名字仍要求不重复
        if (n.isNotBlank() && pages().any { it.name == n }) return null
        val nextPos = (pages().maxOfOrNull { it.pos } ?: -1L) + 1L
        return d().pageDao().insertPage(PageEntity(name = n, pos = nextPos, createdAt = System.currentTimeMillis()))
    }

    fun renamePage(id: Long, name: String): Boolean {
        val n = name
        if (n.length > 8) return false
        if (n.isNotBlank() && pages().any { it.name == n && it.id != id }) return false
        d().pageDao().renamePage(id, n)
        return true
    }

    fun deletePage(id: Long) {
        val all = pages()
        if (all.size <= 1) return
        val target = all.first { it.id != id }.id
        d().pageDao().moveFoldersTo(id, target)
        d().pageDao().moveNotesTo(id, target)
        d().pageDao().deletePage(id)
    }

    fun resetFolderXYsInPage(pid: Long) = d().pageDao().resetFolderXYsInPage(pid)

    private fun seedIfNeeded() {
        if (d().noteDao().folderCount() == 0) {
            defaultFolders.forEachIndexed { i, n ->
                d().noteDao().insertFolder(FolderEntity(name = n, createdAt = i.toLong(), pos = i.toLong()))
            }
        }
        if (d().noteDao().countAll() > 0) return
        val demo = listOf(
            Triple("主角失忆的第二种处理", "不直接失忆，而是「记忆被替换」——旧照片里的自己，他完全不认识了。", "剧情"),
            Triple("开场十分钟", "十分钟内必须发生一次「反常」，让玩家意识到世界不对劲。", "剧情"),
            Triple("第二章 · 雨夜", "雨夜是信息交换的场景；伞是道具，也是情绪。", "剧情"),
            Triple("动机藏三层", "表层 / 里层 / 真层，逐章剥开。", "剧情"),
            Triple("下章待办", "列出三件：换场景、引入新角色、回收伏笔。", "剧情"),
            Triple("对白节奏笔记", "长句之后跟一个短句，节奏会「落地」。", "角色"),
            Triple("道具与伞", "伞在第 2 章出现三次：遮雨、指路、告别。", "素材"),
            Triple("主题词：雨", "雨 = 记忆的载体。每场雨都要推进一层。", "待遴选")
        )
        val baseTime = System.currentTimeMillis()
        demo.forEachIndexed { i, (t, b, f) ->
            d().noteDao().insert(
                Note(
                    title = t,
                    content = RichText.fromPlain(b),
                    folder = f,
                    updatedAt = baseTime,
                    createdAt = baseTime + i
                )
            )
        }
    }
}

package com.sideroca.shinian

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Update

/** 顶层文件夹的 parent 标记（用控制字符，避免和“名字为空的文件夹”冲突） */
const val ROOT_PARENT = "\u0001"

@Entity(tableName = "notes")
data class Note(
    @PrimaryKey(autoGenerate = true) var id: Long = 0,
    var title: String = "",
    var content: String = "",
    var folder: String = "剧情",
    var pinned: Boolean = false,
    var isPrivate: Boolean = false,
    var wall: String = "",
    var updatedAt: Long = 0L,
    /** 创建时间；只在新建时写入，编辑不改它。旧数据迁移时用 updatedAt 兜底 */
    @androidx.room.ColumnInfo(defaultValue = "0")
    var createdAt: Long = 0L,
    var deletedAt: Long = 0L,
    var col: Int = -1,
    var hx: Float = -1f,
    var hy: Float = -1f,
    var pageId: Long = 1,
    /** 显式“在首页”：不再用 hx>=0 当哨兵，允许拖到负坐标 */
    @androidx.room.ColumnInfo(defaultValue = "0")
    var isHome: Boolean = false,
    /** 文件夹画布页里的自由坐标（与首页 hx/hy 相互独立） */
    var fx: Float = -1f,
    var fy: Float = -1f,
    @androidx.room.ColumnInfo(defaultValue = "0")
    var hasFXY: Boolean = false
)

data class FolderCount(val folder: String, val cnt: Int)

@Entity(tableName = "folders")
data class FolderEntity(
    @PrimaryKey var name: String,
    var createdAt: Long = 0L,
    var pos: Long = 0L,
    var fx: Float = -1f,
    var fy: Float = -1f,
    var pageId: Long = 1,
    /** 是否拖过自定义位置：不再用 fx>=0 当哨兵，允许负坐标 */
    @androidx.room.ColumnInfo(defaultValue = "0")
    var hasCustom: Boolean = false,
    /** 父文件夹名；ROOT_PARENT = 首页顶层文件夹（空字符串可用于名字为空的文件夹） */
    @androidx.room.ColumnInfo(defaultValue = "")
    var parent: String = ROOT_PARENT
)

/** 首页分页：每个页面 = 一块独立屏幕（照小米笔记的胶囊切换做法） */
@Entity(tableName = "pages")
data class PageEntity(
    @PrimaryKey(autoGenerate = true) var id: Long = 0,
    var name: String = "",
    var pos: Long = 0,
    var createdAt: Long = 0L
)

@Dao
interface PageDao {
    @Query("SELECT * FROM pages ORDER BY pos ASC, id ASC")
    fun pages(): List<PageEntity>

    @Insert
    fun insertPage(p: PageEntity): Long

    /** 恢复备份用：带 id 覆盖写入 */
    @Insert(onConflict = androidx.room.OnConflictStrategy.REPLACE)
    fun insertPageReplace(p: PageEntity): Long

    @Query("UPDATE pages SET name = :name WHERE id = :id")
    fun renamePage(id: Long, name: String)

    @Query("DELETE FROM pages WHERE id = :id")
    fun deletePage(id: Long)

    @Query("UPDATE folders SET pageId = :pid WHERE pageId = :oldPid")
    fun moveFoldersTo(oldPid: Long, pid: Long)

    @Query("UPDATE notes SET pageId = :pid WHERE pageId = :oldPid")
    fun moveNotesTo(oldPid: Long, pid: Long)

    @Query("UPDATE folders SET fx = -1, fy = -1, hasCustom = 0 WHERE pageId = :pid")
    fun resetFolderXYsInPage(pid: Long)
}

@Dao
interface NoteDao {
    @Query("SELECT * FROM notes WHERE folder = :folder AND deletedAt = 0 ORDER BY pinned DESC, updatedAt DESC, id ASC")
    fun inFolder(folder: String): List<Note>

    @Query("SELECT * FROM notes WHERE id = :id")
    fun byId(id: Long): Note?

    @Query("SELECT folder, COUNT(*) AS cnt FROM notes WHERE deletedAt = 0 GROUP BY folder")
    fun counts(): List<FolderCount>

    @Query("SELECT COUNT(*) FROM notes")
    fun countAll(): Int

    @Query("SELECT * FROM folders ORDER BY pos ASC, createdAt ASC")
    fun folders(): List<FolderEntity>

    @Query("SELECT * FROM folders WHERE pageId = :pageId AND parent = char(1) ORDER BY pos ASC, createdAt ASC")
    fun topFolders(pageId: Long): List<FolderEntity>

    @Query("SELECT * FROM folders WHERE parent = :parent ORDER BY pos ASC, createdAt ASC")
    fun childFolders(parent: String): List<FolderEntity>

    @Query("SELECT COUNT(*) FROM folders")
    fun folderCount(): Int

    @Insert
    fun insertFolder(f: FolderEntity)

    @Query("DELETE FROM folders WHERE name = :name")
    fun deleteFolder(name: String)

    @Query("UPDATE folders SET pos = :pos WHERE name = :name")
    fun setFolderPos(name: String, pos: Long)

    @Query("UPDATE folders SET fx = :x, fy = :y, hasCustom = 1 WHERE name = :name")
    fun setFolderXY(name: String, x: Float, y: Float)

    @Query("UPDATE folders SET fx = -1, fy = -1, hasCustom = 0")
    fun resetFolderXYs()

    @Insert
    fun insert(n: Note): Long

    @Update
    fun update(n: Note)

    @Query("UPDATE notes SET pinned = 1 WHERE id IN (:ids)")
    fun pin(ids: List<Long>)

    @Query("UPDATE notes SET isPrivate = 1 WHERE id IN (:ids)")
    fun privatize(ids: List<Long>)

    @Query("UPDATE notes SET folder = :folder WHERE id IN (:ids)")
    fun moveTo(ids: List<Long>, folder: String)

    @Query("UPDATE notes SET folder = :newName WHERE folder = :oldName")
    fun renameFolderInNotes(oldName: String, newName: String)

    @Query("UPDATE folders SET parent = :newName WHERE parent = :oldName")
    fun renameFolderInParents(oldName: String, newName: String)

    @Query("UPDATE folders SET name = :newName WHERE name = :oldName")
    fun renameFolderRow(oldName: String, newName: String)

    @Query("DELETE FROM notes WHERE id IN (:ids)")
    fun deleteByIds(ids: List<Long>)

    @Query("UPDATE notes SET deletedAt = :now WHERE id IN (:ids)")
    fun softDelete(ids: List<Long>, now: Long)

    @Query("SELECT * FROM notes WHERE deletedAt > 0 ORDER BY deletedAt DESC")
    fun trashList(): List<Note>

    @Query("UPDATE notes SET deletedAt = 0 WHERE id IN (:ids)")
    fun restore(ids: List<Long>)

    @Query("UPDATE notes SET col = :col WHERE id = :id")
    fun setCol(id: Long, col: Int)

    @Query("SELECT * FROM notes WHERE deletedAt = 0 AND isHome = 1 ORDER BY updatedAt DESC")
    fun homeNotes(): List<Note>

    @Query("UPDATE notes SET hx = :x, hy = :y, isHome = 1 WHERE id = :id")
    fun setNoteXY(id: Long, x: Float, y: Float)

    @Query("UPDATE notes SET fx = :x, fy = :y, hasFXY = 1 WHERE id = :id")
    fun setFolderNoteXY(id: Long, x: Float, y: Float)

    @Query("DELETE FROM notes WHERE deletedAt > 0")
    fun emptyTrash()

    @Query("DELETE FROM notes WHERE deletedAt > 0 AND deletedAt < :cutoff")
    fun purgeOlder(cutoff: Long)

    @Query("SELECT * FROM notes WHERE deletedAt = 0 AND (title LIKE '%' || :q || '%' OR content LIKE '%' || :q || '%') ORDER BY updatedAt DESC LIMIT 80")
    fun search(q: String): List<Note>

    @Query("SELECT * FROM notes")
    fun allNotes(): List<Note>

    @Insert(onConflict = androidx.room.OnConflictStrategy.IGNORE)
    fun insertFolderIgnore(f: FolderEntity): Long

    @Insert(onConflict = androidx.room.OnConflictStrategy.REPLACE)
    fun insertNoteReplace(n: Note): Long
}

@Database(entities = [Note::class, FolderEntity::class, PageEntity::class], version = 14, exportSchema = false)
abstract class AppDb : RoomDatabase() {
    abstract fun noteDao(): NoteDao
    abstract fun pageDao(): PageDao
}

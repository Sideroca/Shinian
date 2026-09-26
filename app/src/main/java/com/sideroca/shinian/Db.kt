package com.sideroca.shinian

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Update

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
    var deletedAt: Long = 0L,
    var col: Int = -1,
    var hx: Float = -1f,
    var hy: Float = -1f
)

data class FolderCount(val folder: String, val cnt: Int)

@Entity(tableName = "folders")
data class FolderEntity(
    @PrimaryKey var name: String,
    var createdAt: Long = 0L,
    var pos: Long = 0L,
    var fx: Float = -1f,
    var fy: Float = -1f
)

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

    @Query("SELECT COUNT(*) FROM folders")
    fun folderCount(): Int

    @Insert
    fun insertFolder(f: FolderEntity)

    @Query("DELETE FROM folders WHERE name = :name")
    fun deleteFolder(name: String)

    @Query("UPDATE folders SET pos = :pos WHERE name = :name")
    fun setFolderPos(name: String, pos: Long)

    @Query("UPDATE folders SET fx = :x, fy = :y WHERE name = :name")
    fun setFolderXY(name: String, x: Float, y: Float)

    @Query("UPDATE folders SET fx = -1, fy = -1")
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

    @Query("SELECT * FROM notes WHERE deletedAt = 0 AND hx >= 0 ORDER BY updatedAt DESC")
    fun homeNotes(): List<Note>

    @Query("UPDATE notes SET hx = :x, hy = :y WHERE id = :id")
    fun setNoteXY(id: Long, x: Float, y: Float)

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

@Database(entities = [Note::class, FolderEntity::class], version = 8, exportSchema = false)
abstract class AppDb : RoomDatabase() {
    abstract fun noteDao(): NoteDao
}

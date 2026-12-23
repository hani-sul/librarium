package com.hanisul.librarium.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

enum class Format(val ext: String) {
    PDF("pdf"), EPUB("epub"), CBZ("cbz"), TXT("txt");

    /** Text that is laid out anew at any letter size; the others are pictures of pages. */
    val flows get() = this == EPUB || this == TXT
}

const val FROM_RIGHT = "rtl"
const val FROM_LEFT = "ltr"

@Entity
data class Book(
    @PrimaryKey val id: String,
    val title: String,
    val format: Format,
    val cover: Int,
    val addedAt: Long,
    val lastReadAt: Long? = null,
    /** Readium locator JSON for EPUB and TXT, page index for PDF and CBZ. */
    val position: String? = null,
    /** As the file declares it. For CBZ, the side its pages turn from: [FROM_RIGHT] or [FROM_LEFT]. */
    val language: String? = null,
    val originalName: String,
    val originalPath: String? = null,
    val originalUri: String? = null,
    val originalModified: Long = 0,
    /** True when the original was removed, so our copy is the only one. */
    val moved: Boolean,
    val sha256: String,
    val size: Long,
) {
    val fileName get() = "$id.${format.ext}"
}

/** Journal of file moves; lets an interrupted one be finished or undone at next start. */
@Entity
data class Job(@PrimaryKey val bookId: String, val state: JobState, val path: String)

enum class JobState {
    /** Copying in. Original untouched: undo. */
    IMPORT_COPYING,
    /** Copy verified and book saved: only removing the original is left. */
    IMPORT_COPIED,
    /** About to create the file at [Job.path]; if one is there it is ours only when empty. */
    RETURN_RESERVING,
    /** The file at [Job.path] is ours and may be partial: remove it, keep the book. */
    RETURN_COPYING,
    /** File is back and verified: finish wiping the book. */
    RETURN_DONE,
}

@Entity
data class ReadingDay(@PrimaryKey val day: Long, val seconds: Long)

@Dao
interface LibraryDao {
    @Query("SELECT * FROM Book") fun watchBooks(): Flow<List<Book>>
    @Query("SELECT * FROM Book") suspend fun books(): List<Book>
    @Query("SELECT * FROM Book WHERE id = :id") suspend fun book(id: String): Book?
    @Insert suspend fun insert(book: Book)
    @Query("DELETE FROM Book WHERE id = :id") suspend fun deleteBook(id: String)
    @Query("UPDATE Book SET title = :title WHERE id = :id") suspend fun rename(id: String, title: String)
    @Query("UPDATE Book SET cover = :cover WHERE id = :id") suspend fun setCover(id: String, cover: Int)
    @Query("UPDATE Book SET moved = :moved WHERE id = :id") suspend fun setMoved(id: String, moved: Boolean)
    @Query("UPDATE Book SET lastReadAt = :at WHERE id = :id") suspend fun setLastRead(id: String, at: Long)
    @Query("UPDATE Book SET language = :language WHERE id = :id") suspend fun setLanguage(id: String, language: String)
    @Query("UPDATE Book SET position = :position WHERE id = :id") suspend fun setPosition(id: String, position: String)

    @Query("SELECT * FROM Job") suspend fun jobs(): List<Job>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun put(job: Job)
    @Query("DELETE FROM Job WHERE bookId = :id") suspend fun deleteJob(id: String)

    @Transaction
    suspend fun insertCopied(book: Book, job: Job?) {
        insert(book)
        if (job != null) put(job) else deleteJob(book.id)
    }

    @Transaction
    suspend fun forget(id: String) {
        deleteBook(id)
        deleteJob(id)
    }

    @Query("SELECT seconds FROM ReadingDay WHERE day = :day") fun watchSeconds(day: Long): Flow<Long?>
    @Query("SELECT * FROM ReadingDay") suspend fun days(): List<ReadingDay>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun put(day: ReadingDay)
    @Query("SELECT seconds FROM ReadingDay WHERE day = :day") suspend fun seconds(day: Long): Long?

    @Transaction
    suspend fun addSeconds(day: Long, seconds: Long) = put(ReadingDay(day, (seconds(day) ?: 0) + seconds))
}

@Database(entities = [Book::class, Job::class, ReadingDay::class], version = 1, exportSchema = false)
abstract class LibraryDb : RoomDatabase() {
    abstract val dao: LibraryDao

    companion object {
        fun open(context: Context, name: String = "library.db"): LibraryDb =
            Room.databaseBuilder(context, LibraryDb::class.java, name)
                // No write-ahead log and secure_delete: a deleted book leaves no bytes behind.
                .setJournalMode(JournalMode.TRUNCATE)
                .addCallback(object : Callback() {
                    override fun onOpen(db: SupportSQLiteDatabase) {
                        db.query("PRAGMA secure_delete = ON").use { it.moveToFirst() }
                    }
                })
                .build()
    }
}

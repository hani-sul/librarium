package com.hanisul.librarium.data

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest

/** A file the user picked, already checked and waiting for its name to be confirmed. */
data class Draft(
    val id: String,
    val title: String,
    val format: Format,
    val name: String,
    /** Real path when the file can be moved; null when it can only be copied. */
    val path: String?,
    val uri: String?,
    /** For copy-only sources: the copy already fetched into the cache. */
    val cached: File?,
    val language: String?,
)

/** [PLACE_LOST]: its folder was gone and couldn't be made again, so the file went to Downloads. */
enum class Returned { TO_PLACE, ORIGINAL_KEPT, TO_DOWNLOADS, PLACE_LOST }

/**
 * The only code that moves, returns or removes book files.
 * Order is always: copy, verify, then remove the other side, with a [Job] written before each step.
 */
class Vault(
    val dir: File,
    private val dao: LibraryDao,
    private val downloads: () -> File,
    private val uriExists: (uri: String, size: Long) -> Boolean,
    private val onFileChanged: (path: String) -> Unit = {},
    /** Test hook: called between steps, may throw to simulate the process dying there. */
    private val step: (String) -> Unit = {},
) {
    init { dir.mkdirs() }

    fun file(book: Book) = File(dir, book.fileName)

    /** Moves (or copies) the draft in. Throws and leaves the original untouched on any failure. */
    suspend fun add(draft: Draft, title: String, cover: Int, addedAt: Long): Book {
        val source = draft.path?.let(::File) ?: draft.cached ?: throw IOException("no source")
        val part = File(dir, "${draft.id}.part")
        val done = File(dir, "${draft.id}.${draft.format.ext}")
        dao.put(Job(draft.id, JobState.IMPORT_COPYING, source.path))
        val book: Book
        val modified = source.lastModified()
        val length = source.length()
        try {
            step("import-start")
            val sha = source.inputStream().use { copy(it, part) }
            step("import-copied")
            if (part.length() != length || sha(part) != sha) throw IOException("copy differs")
            if (source.length() != length || source.lastModified() != modified) throw IOException("source changed")
            if (!part.renameTo(done)) throw IOException("rename failed")
            step("import-renamed")
            book = Book(
                id = draft.id, title = title, format = draft.format, cover = cover, addedAt = addedAt,
                language = draft.language, originalName = draft.name, originalPath = draft.path,
                originalUri = draft.uri, originalModified = modified, moved = draft.path != null,
                sha256 = sha, size = length,
            )
            dao.insertCopied(book, draft.path?.let { Job(draft.id, JobState.IMPORT_COPIED, it) })
        } catch (e: Exception) {
            part.delete()
            done.delete()
            dao.deleteJob(draft.id)
            throw e
        }
        draft.cached?.delete()
        step("import-saved")
        if (draft.path == null) return book
        return finishImport(book, File(draft.path))
    }

    private suspend fun finishImport(book: Book, original: File): Book {
        val gone = !original.exists() || original.delete()
        step("import-original-deleted")
        if (!gone) dao.setMoved(book.id, false)
        dao.deleteJob(book.id)
        if (gone) onFileChanged(original.path)
        return book.copy(moved = gone)
    }

    /** Puts the file back, then wipes the book. Throws and keeps the book if it could not be put back. */
    suspend fun remove(book: Book): Returned {
        val ours = file(book)
        var result = when {
            book.moved && book.originalPath != null -> Returned.TO_PLACE
            originalStillThere(book) -> Returned.ORIGINAL_KEPT
            else -> Returned.TO_DOWNLOADS
        }
        if (result != Returned.ORIGINAL_KEPT) {
            val target = if (result == Returned.TO_PLACE) {
                // A folder deleted meanwhile is made again; if that can't be done, or nothing can be written there, Downloads takes the file.
                val folder = File(book.originalPath!!).parentFile!!
                try {
                    giveBack(book, ours, folder)
                } catch (e: IOException) {
                    val other = downloads()
                    if (other.absoluteFile == folder.absoluteFile) throw e
                    giveBack(book, ours, other).also { result = Returned.PLACE_LOST }
                }
            } else giveBack(book, ours, downloads())
            onFileChanged(target.path)
        } else {
            dao.put(Job(book.id, JobState.RETURN_DONE, ""))
        }
        wipe(book.id)
        return result
    }

    private fun originalStillThere(book: Book): Boolean {
        val file = book.originalPath?.let(::File)
        if (file != null && file.isFile && file.length() == book.size && sha(file) == book.sha256) return true
        return book.originalUri?.let { uriExists(it, book.size) } ?: false
    }

    private suspend fun giveBack(book: Book, ours: File, folder: File): File {
        if (!ours.isFile) throw IOException("our copy is missing")
        if (!folder.isDirectory && !folder.mkdirs() && !folder.isDirectory) throw IOException("can't create $folder")
        var target: File? = null
        try {
            val base = book.originalName.substringBeforeLast('.', book.originalName)
            val ext = book.originalName.substringAfterLast('.', "").let { if (it.isEmpty()) "" else ".$it" }
            var n = 0
            while (target == null) {
                val candidate = File(folder, if (n == 0) book.originalName else "$base ($n)$ext")
                n++
                if (candidate.exists()) continue
                dao.put(Job(book.id, JobState.RETURN_RESERVING, candidate.path))
                step("return-reserving")
                // Atomic: never replaces a file that appeared meanwhile.
                if (candidate.createNewFile()) target = candidate
            }
            dao.put(Job(book.id, JobState.RETURN_COPYING, target.path))
            step("return-start")
            val sha = ours.inputStream().use { copy(it, target) }
            step("return-copied")
            if (sha != book.sha256 || target.length() != ours.length() || sha(target) != sha) throw IOException("copy differs")
            if (book.originalModified > 0) target.setLastModified(book.originalModified)
            dao.put(Job(book.id, JobState.RETURN_DONE, target.path))
        } catch (e: Exception) {
            target?.delete()
            dao.deleteJob(book.id)
            throw e
        }
        step("return-verified")
        return target
    }

    private suspend fun wipe(id: String) {
        dir.listFiles { f -> f.name.startsWith(id) }?.forEach { if (!it.delete()) throw IOException("can't delete $it") }
        step("wipe-files")
        dao.forget(id)
    }

    /** Finishes or undoes whatever was under way when the app last stopped. */
    suspend fun recover() {
        for (job in dao.jobs()) {
            val book = dao.book(job.bookId)
            when (job.state) {
                JobState.IMPORT_COPYING -> {
                    if (book == null) dir.listFiles { f -> f.name.startsWith(job.bookId) }?.forEach { it.delete() }
                    dao.deleteJob(job.bookId)
                }
                JobState.IMPORT_COPIED -> {
                    val original = File(job.path)
                    if (book == null) dao.deleteJob(job.bookId)
                    // Only remove the original if our copy and it are both still exactly the same book.
                    else if (original.exists() && (sha(original) != book.sha256 || !file(book).isFile || sha(file(book)) != book.sha256)) {
                        dao.setMoved(book.id, false)
                        dao.deleteJob(book.id)
                    } else finishImport(book, original)
                }
                JobState.RETURN_RESERVING -> {
                    File(job.path).let { if (it.isFile && it.length() == 0L) it.delete() }
                    dao.deleteJob(job.bookId)
                }
                JobState.RETURN_COPYING -> {
                    // The library copy is still whole at this point, so the partial one can go.
                    if (book != null && file(book).isFile) File(job.path).delete()
                    dao.deleteJob(job.bookId)
                }
                JobState.RETURN_DONE -> {
                    wipe(job.bookId)
                    if (job.path.isNotEmpty()) onFileChanged(job.path)
                }
            }
        }
        dir.listFiles { f -> f.name.endsWith(".part") }?.forEach { it.delete() }
    }

    /** Whole book files with no record: possible only if the database was lost. Never deleted, so they can be shelved again. */
    suspend fun strays(): List<File> {
        val known = dao.books().map { it.fileName }.toSet()
        return dir.listFiles { f -> f.isFile && f.name !in known && Format.entries.any { it.ext == f.extension } }.orEmpty().toList()
    }

    companion object {
        /** Copies, flushes to disk, and returns the SHA-256 of what was read. */
        fun copy(input: InputStream, to: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            FileOutputStream(to).use { out ->
                val buffer = ByteArray(1 shl 16)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    digest.update(buffer, 0, n)
                    out.write(buffer, 0, n)
                }
                out.fd.sync()
            }
            return digest.digest().hex()
        }

        fun sha(file: File): String = file.inputStream().use { sha(it) }

        fun sha(input: InputStream): String {
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(1 shl 16)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
            return digest.digest().hex()
        }

        private fun ByteArray.hex() = joinToString("") { "%02x".format(java.util.Locale.ROOT, it) }
    }
}

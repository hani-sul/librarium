package com.hanisul.librarium.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** One zip holding `library.json` followed by every book file. */
class Backup(private val vault: Vault, private val dao: LibraryDao) {

    suspend fun write(out: OutputStream) {
        val books = dao.books()
        val json = JSONObject()
            .put("version", 1)
            .put("books", JSONArray(books.map(::toJson)))
            .put("days", JSONArray(dao.days().map { JSONObject().put("day", it.day).put("seconds", it.seconds) }))
        ZipOutputStream(out.buffered()).use { zip ->
            zip.setLevel(Deflater.BEST_SPEED)
            zip.putNextEntry(ZipEntry(MANIFEST))
            zip.write(json.toString().toByteArray())
            zip.closeEntry()
            for (book in books) {
                zip.putNextEntry(ZipEntry(book.fileName))
                vault.file(book).inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }

    /** Reads a finished backup from start to end and checks every book in it. */
    fun verify(input: InputStream) {
        read(input) { book, bytes -> if (Vault.sha(bytes) != book.sha256) throw IOException("damaged: ${book.title}") }
    }

    /** Adds the books that are not already in the library. Nothing is added unless the whole file is sound. */
    suspend fun restore(input: InputStream): Int {
        val have = dao.books().map { it.sha256 }.toSet()
        val parts = mutableListOf<Pair<Book, File>>()
        var saved = 0
        try {
            val days = read(input) { book, bytes ->
                if (book.sha256 in have) {
                    if (Vault.sha(bytes) != book.sha256) throw IOException("damaged: ${book.title}")
                    return@read
                }
                val fresh = book.copy(id = UUID.randomUUID().toString())
                val part = File(vault.dir, "${fresh.id}.part")
                parts += fresh to part
                if (Vault.copy(bytes, part) != book.sha256) throw IOException("damaged: ${book.title}")
            }
            for ((book, part) in parts) {
                if (!part.renameTo(vault.file(book))) throw IOException("rename failed")
                dao.insert(book)
                saved++
            }
            for (day in days) if ((dao.seconds(day.day) ?: 0) < day.seconds) dao.put(day)
        } catch (e: Exception) {
            for ((i, p) in parts.withIndex()) {
                p.second.delete()
                vault.file(p.first).delete()
                if (i < saved) dao.deleteBook(p.first.id)
            }
            throw e
        }
        return saved
    }

    private inline fun read(input: InputStream, onBook: (Book, InputStream) -> Unit): List<ReadingDay> {
        ZipInputStream(input.buffered()).use { zip ->
            val first = zip.nextEntry
            if (first?.name != MANIFEST) throw IOException("not a backup")
            val json = JSONObject(String(zip.readBytes()))
            if (json.getInt("version") != 1) throw IOException("unknown version")
            val waiting = json.getJSONArray("books").let { a -> (0 until a.length()).map { fromJson(a.getJSONObject(it)) } }
                .associateBy { it.fileName }.toMutableMap()
            while (true) {
                val entry = zip.nextEntry ?: break
                val book = waiting.remove(entry.name) ?: throw IOException("unexpected ${entry.name}")
                onBook(book, object : FilterInputStream(zip) { override fun close() = Unit })
            }
            if (waiting.isNotEmpty()) throw IOException("missing books")
            return json.getJSONArray("days").let { a ->
                (0 until a.length()).map { a.getJSONObject(it).let { d -> ReadingDay(d.getLong("day"), d.getLong("seconds")) } }
            }
        }
    }

    private fun toJson(b: Book) = JSONObject()
        .put("id", b.id).put("title", b.title).put("format", b.format.name).put("cover", b.cover)
        .put("addedAt", b.addedAt).putOpt("lastReadAt", b.lastReadAt).putOpt("position", b.position)
        .putOpt("language", b.language).put("originalName", b.originalName).putOpt("originalPath", b.originalPath)
        .putOpt("originalUri", b.originalUri).put("originalModified", b.originalModified)
        .put("moved", b.moved).put("sha256", b.sha256).put("size", b.size)

    private fun fromJson(j: JSONObject): Book {
        fun text(key: String) = if (j.isNull(key)) null else j.getString(key)
        val name = j.getString("originalName")
        if (name.isEmpty() || name.contains('/') || name == "." || name == "..") throw IOException("bad name")
        // Only shared storage is a valid place to give a book back to.
        val path = text("originalPath")?.takeIf { it.startsWith("/storage/") && ".." !in it.split('/') }
        return Book(
            id = j.getString("id"), title = j.getString("title"), format = Format.valueOf(j.getString("format")),
            cover = j.getInt("cover").coerceIn(0, COVERS - 1), addedAt = j.getLong("addedAt"),
            lastReadAt = if (j.isNull("lastReadAt")) null else j.getLong("lastReadAt"), position = text("position"),
            language = text("language"), originalName = name, originalPath = path, originalUri = text("originalUri"),
            originalModified = j.getLong("originalModified"), moved = j.getBoolean("moved"),
            sha256 = j.getString("sha256"), size = j.getLong("size"),
        )
    }

    private companion object { const val MANIFEST = "library.json" }
}

package com.hanisul.librarium.data

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.system.Os
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.services.isRestricted
import org.readium.r2.shared.util.asset.AssetRetriever
import org.readium.r2.shared.util.getOrElse
import org.readium.r2.shared.util.DebugError
import org.readium.r2.shared.util.Try
import org.readium.r2.shared.util.http.HttpClient
import org.readium.r2.shared.util.http.HttpError
import org.readium.r2.shared.util.http.HttpRequest
import org.readium.r2.shared.util.http.HttpStreamResponse
import org.readium.r2.streamer.PublicationOpener
import org.readium.r2.streamer.parser.epub.EpubParser
import java.io.File
import java.io.IOException
import java.util.UUID

enum class Fault { CORRUPT, PROTECTED, UNSUPPORTED, UNREADABLE }

class BookFault(val fault: Fault, val name: String, cause: Throwable? = null) : Exception("$fault: $name", cause)

/** Books are read from the phone only. */
private object NoHttp : HttpClient {
    override suspend fun stream(request: HttpRequest): Try<HttpStreamResponse, HttpError> = Try.failure(HttpError.Unreachable(DebugError("offline")))
}

/** Everything that deals with files as Android hands them to us. */
class Files(private val context: Context) {
    private val incoming = File(context.cacheDir, "incoming")
    private val dressed = File(context.cacheDir, "reading")
    private val resolver = context.contentResolver

    fun hasAccess(): Boolean = if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
    else ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    fun downloads(): File = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)

    fun clearIncoming() { incoming.deleteRecursively() }

    /** Checks a picked file and prepares it for shelving. Nothing is moved yet. */
    suspend fun prepare(uri: Uri): Draft {
        val name = displayName(uri)
        val id = UUID.randomUUID().toString()
        val path = realPath(uri)?.takeIf { it.canRead() && it.parentFile?.canWrite() == true }
        var cached: File? = null
        try {
            if (path == null) {
                incoming.mkdirs()
                cached = File(incoming, id)
                val input = resolver.openInputStream(uri) ?: throw IOException("no stream")
                input.use { Vault.copy(it, cached) }
                runCatching { resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            }
            val file = path ?: cached!!
            val format = formatOf(file, path?.name ?: name) ?: throw BookFault(Fault.UNSUPPORTED, name)
            var title: String? = null
            var language: String? = null
            when (format) {
                Format.PDF -> {
                    openPdf(file, name).close()
                    title = PdfTitle.read(file)
                }
                Format.EPUB -> openEpub(file, name).let {
                    title = it.metadata.title
                    language = it.metadata.languages.firstOrNull()
                    it.close()
                }
                Format.CBZ -> openComic(file, name).use { language = it.turnsFrom(titleFromName(path?.name ?: name)) }
                Format.TXT -> if (PlainText.read(file).isBlank()) throw BookFault(Fault.CORRUPT, name)
            }
            val realName = path?.name ?: name.let { if (it.contains('.')) it else "$it.${format.ext}" }.replace('/', '_')
            return Draft(
                id = id, title = title?.trim()?.takeIf { it.isNotEmpty() } ?: titleFromName(realName), format = format,
                name = realName, path = path?.path, uri = uri.toString().takeIf { path == null }, cached = cached, language = language,
            )
        } catch (e: Exception) {
            cached?.delete()
            throw if (e is BookFault) e else BookFault(Fault.UNREADABLE, name, e)
        } catch (e: OutOfMemoryError) {
            // A text file far bigger than any book.
            cached?.delete()
            throw BookFault(Fault.UNREADABLE, name, e)
        }
    }

    fun discard(draft: Draft) { draft.cached?.delete() }

    private fun formatOf(file: File, name: String): Format? {
        val head = ByteArray(1024)
        val n = file.inputStream().use { it.read(head) }
        val named = Format.entries.find { it.ext.equals(name.substringAfterLast('.', ""), true) }
        // Plain text has no mark of its own, so there the name decides, unless what is inside is clearly not text.
        if (named == Format.TXT) return named.takeIf { n <= 0 || PlainText.looksLikeText(head.copyOf(n)) }
        if (n < 4) return null
        val text = String(head, 0, n, Charsets.ISO_8859_1)
        return when {
            "%PDF-" in text -> Format.PDF
            text.startsWith("PK") -> if (named == Format.CBZ) Format.CBZ else Format.EPUB
            // Other archives under a comic's name.
            text.startsWith("Rar!") || text.startsWith("7z\u00bc\u00af") -> null
            // Damaged beyond recognition: go by the name so the message is about damage, not type.
            else -> named
        }
    }

    fun openComic(file: File, name: String): Comic = try { Comic(file) } catch (e: IOException) {
        throw BookFault(if (Comic.isLocked(file)) Fault.PROTECTED else Fault.CORRUPT, name, e)
    }

    /** A plain text book, dressed as an EPUB for as long as it is open. The dressed copy goes when the book is closed. */
    suspend fun openText(file: File, name: String, title: String): Pair<Publication, File> {
        clearReading()
        dressed.mkdirs()
        val epub = File(dressed, "${UUID.randomUUID()}.epub")
        try {
            epub.outputStream().use { PlainText.toEpub(PlainText.read(file), title, it) }
            return openEpub(epub, name) to epub
        } catch (e: Exception) {
            epub.delete()
            throw if (e is BookFault || e is CancellationException) e else BookFault(Fault.CORRUPT, name, e)
        }
    }

    fun clearReading() { dressed.deleteRecursively() }

    fun openPdf(file: File, name: String): PdfRenderer {
        val fd = try { ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY) } catch (e: IOException) { throw BookFault(Fault.UNREADABLE, name, e) }
        val pdf = try { PdfRenderer(fd) } catch (e: Throwable) {
            runCatching { fd.close() }
            throw BookFault(if (e is SecurityException) Fault.PROTECTED else Fault.CORRUPT, name, e)
        }
        try {
            if (pdf.pageCount == 0) throw IOException("no pages")
            pdf.openPage(0).close()
        } catch (e: Throwable) {
            runCatching { pdf.close() }
            throw BookFault(Fault.CORRUPT, name, e)
        }
        return pdf
    }

    suspend fun openEpub(file: File, name: String): Publication {
        val retriever = AssetRetriever(resolver, NoHttp)
        val asset = retriever.retrieve(file).getOrElse { throw BookFault(Fault.CORRUPT, name) }
        val book = PublicationOpener(EpubParser()).open(asset, allowUserInteraction = false)
            .getOrElse { asset.close(); throw BookFault(Fault.CORRUPT, name) }
        val first = book.readingOrder.firstOrNull()
        val fault = when {
            book.isRestricted -> Fault.PROTECTED
            !book.conformsTo(Publication.Profile.EPUB) || first == null -> Fault.CORRUPT
            book.get(first)?.read(0L..64L)?.getOrNull() == null -> Fault.CORRUPT
            else -> null
        }
        if (fault != null) { book.close(); throw BookFault(fault, name) }
        return book
    }

    /** True when a copied book's original can still be opened. */
    fun uriExists(uri: String, size: Long): Boolean = runCatching {
        resolver.openFileDescriptor(Uri.parse(uri), "r")!!.use { it.statSize < 0 || it.statSize == size }
    }.getOrDefault(false)

    fun releaseUri(uri: String) {
        runCatching { resolver.releasePersistableUriPermission(Uri.parse(uri), Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    }

    private fun displayName(uri: Uri): String =
        query(uri, OpenableColumns.DISPLAY_NAME) { it.getString(0) } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "book"

    private fun <T> query(uri: Uri, column: String, read: (Cursor) -> T?): T? = runCatching {
        resolver.query(uri, arrayOf(column), null, null, null)?.use { if (it.moveToFirst() && !it.isNull(0)) read(it) else null }
    }.getOrNull()

    /** The real file behind a picked document, or null when it lives in the cloud or another app. */
    private fun realPath(uri: Uri): File? {
        val candidate = when {
            uri.scheme == "file" -> uri.path
            uri.authority == "com.android.externalstorage.documents" -> {
                val id = DocumentsContract.getDocumentId(uri)
                val volume = id.substringBefore(':')
                val rest = id.substringAfter(':', "")
                when (volume) {
                    "primary" -> "${Environment.getExternalStorageDirectory()}/$rest"
                    "home" -> "${Environment.getExternalStorageDirectory()}/Documents/$rest"
                    else -> "/storage/$volume/$rest"
                }
            }
            uri.authority == "com.android.providers.downloads.documents" -> {
                val id = DocumentsContract.getDocumentId(uri)
                if (id.startsWith("raw:")) id.removePrefix("raw:")
                else id.substringAfter(':').toLongOrNull()?.takeIf { id.startsWith("msf:") }?.let(::mediaPath)
            }
            uri.authority == "com.android.providers.media.documents" ->
                DocumentsContract.getDocumentId(uri).substringAfter(':').toLongOrNull()?.let(::mediaPath)
            uri.authority == MediaStore.AUTHORITY -> query(uri, MediaStore.MediaColumns.DATA) { it.getString(0) }
            else -> null
        }
        val size = runCatching { resolver.openFileDescriptor(uri, "r")!!.use { it.statSize } }.getOrDefault(-1)
        fun usable(path: String?) = path?.let { File(it).canonicalFile }?.takeIf {
            it.path.startsWith("/storage/") && it.isFile && (size < 0 || it.length() == size)
        }
        usable(candidate)?.let { return it }
        // Other numeric ids of the Downloads provider: ask the kernel which file was opened.
        if (uri.authority != "com.android.providers.downloads.documents") return null
        val link = runCatching {
            resolver.openFileDescriptor(uri, "r")!!.use { Os.readlink("/proc/self/fd/${it.fd}") }
        }.getOrNull() ?: return null
        return usable(link.replace(Regex("^/(mnt/user/\\d+|data/media(?=/\\d+/))"), "/storage").replace(Regex("^/storage/(\\d+)/(?!emulated)"), "/storage/emulated/$1/"))
    }

    private fun mediaPath(id: Long): String? =
        query(ContentUris.withAppendedId(MediaStore.Files.getContentUri("external"), id), MediaStore.MediaColumns.DATA) { it.getString(0) }

    companion object {
        fun titleFromName(name: String): String =
            name.substringBeforeLast('.', name).replace('_', ' ').replace(Regex("\\s+"), " ").trim().ifEmpty { name }
    }
}

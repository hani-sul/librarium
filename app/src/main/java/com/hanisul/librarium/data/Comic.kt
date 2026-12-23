package com.hanisul.librarium.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/** A CBZ: a zip of pictures, one for each page, read in the order of their names. */
class Comic(file: File) : AutoCloseable {
    private val zip = ZipFile(file)
    private val pages: List<ZipEntry>
    val count get() = pages.size

    init {
        try {
            pages = zip.entries().asSequence().filter { isPage(it.name) && !it.isDirectory }.sortedWith { a, b -> compareNatural(a.name, b.name) }.toList()
            if (pages.isEmpty()) throw IOException("no pictures")
            // One damaged page is no reason to refuse a book, unless it is all like that.
            if (pages.take(3).none { shape(pages.indexOf(it)) != null }) throw IOException("no readable picture")
        } catch (e: Exception) {
            zip.close()
            throw e as? IOException ?: IOException(e)
        }
    }

    /** Height over width, or null when the picture can't be read. */
    fun shape(i: Int): Float? = bounds(i)?.let { it.outHeight.toFloat() / it.outWidth }

    /** The picture at least [width] pixels wide if it has them, and never more than [most] pixels in all. */
    fun picture(i: Int, width: Int, most: Float): Bitmap? {
        val b = bounds(i) ?: return null
        var sample = 1
        while (b.outWidth / (sample * 2) >= width || b.outWidth.toFloat() / sample * b.outHeight / sample > most) sample *= 2
        return open(i) { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
    }

    private fun bounds(i: Int): BitmapFactory.Options? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open(i) { BitmapFactory.decodeStream(it, null, o) }
        return o.takeIf { it.outWidth > 0 && it.outHeight > 0 }
    }

    private fun <T> open(i: Int, read: (java.io.InputStream) -> T): T? = runCatching { zip.getInputStream(pages[i]).buffered().use(read) }.getOrNull()

    /**
     * Manga turns from the right, western comics from the left. The note some programs put in the file knows which;
     * without one an unmarked CBZ is taken for manga, and the reader can turn it round.
     */
    fun turnsFrom(title: String): String {
        val note = zip.entries().asSequence().find { it.name.substringAfterLast('/').equals("ComicInfo.xml", true) && it.size < 1_000_000 }
            ?.let { e -> runCatching { zip.getInputStream(e).use { String(it.readBytes()) } }.getOrNull() }
        return if (isRtl(title) || note == null || MANGA.containsMatchIn(note)) FROM_RIGHT else FROM_LEFT
    }

    override fun close() = zip.close()

    companion object {
        private val MANGA = Regex("<Manga>\\s*Yes", RegexOption.IGNORE_CASE)
        private val PICTURES = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp")

        private fun isPage(path: String): Boolean {
            val name = path.substringAfterLast('/')
            return name.substringAfterLast('.', "").lowercase() in PICTURES && !name.startsWith('.') && !path.startsWith("__MACOSX/")
        }

        /** Whether the first file in the zip is encrypted. */
        fun isLocked(file: File): Boolean = runCatching {
            file.inputStream().use { s -> ByteArray(8).let { s.read(it) == 8 && it[0] == 'P'.code.toByte() && it[6].toInt() and 1 == 1 } }
        }.getOrDefault(false)

        /** Page 2 comes before page 10. */
        fun compareNatural(a: String, b: String): Int {
            var i = 0
            var j = 0
            while (i < a.length && j < b.length) {
                if (a[i].isDigit() && b[j].isDigit()) {
                    val x = a.drop(i).takeWhile { it.isDigit() }
                    val y = b.drop(j).takeWhile { it.isDigit() }
                    val p = x.trimStart('0')
                    val q = y.trimStart('0')
                    val c = if (p.length != q.length) p.length - q.length else p.compareTo(q)
                    if (c != 0) return c
                    i += x.length
                    j += y.length
                } else {
                    val c = a[i].lowercaseChar().compareTo(b[j].lowercaseChar())
                    if (c != 0) return c
                    i++
                    j++
                }
            }
            return if (a.length - i != b.length - j) (a.length - i) - (b.length - j) else a.compareTo(b)
        }
    }
}

package com.hanisul.librarium.data

import java.io.File
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Plain text files: finding out how their letters are stored, and dressing them as an EPUB so one reader serves both. */
object PlainText {
    fun looksLikeText(head: ByteArray): Boolean {
        if (utf16(head) != null) return true
        val odd = head.count { it in 0..8 || it in 14..26 || it in 28..31 }
        return odd * 50 <= head.size && head.none { it == 0.toByte() }
    }

    fun read(file: File): String = decode(file.readBytes()).replace("\r\n", "\n").replace('\r', '\n')

    fun decode(bytes: ByteArray): String {
        utf16(bytes)?.let { return String(bytes, it).removePrefix("\uFEFF") }
        try {
            return Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString().removePrefix("\uFEFF")
        } catch (_: CharacterCodingException) {
            // Older files. Arabic ones are nearly all high bytes; in western ones those are the odd accent.
            val high = bytes.count { it < 0 }
            val plain = bytes.count { it in 'a'.code..'z'.code || it in 'A'.code..'Z'.code }
            // A few broken bytes in a good UTF-8 file are not a reason to misread all of it.
            val utf8 = String(bytes, Charsets.UTF_8)
            if (utf8.count { it == '\uFFFD' } * 20 < high) return utf8.removePrefix("\uFEFF")
            return String(bytes, Charset.forName(if (high > plain) "windows-1256" else "windows-1252"))
        }
    }

    private fun utf16(b: ByteArray): Charset? {
        if (b.size < 2) return null
        if (b[0] == 0xFF.toByte() && b[1] == 0xFE.toByte()) return Charsets.UTF_16LE
        if (b[0] == 0xFE.toByte() && b[1] == 0xFF.toByte()) return Charsets.UTF_16BE
        // No mark: spaces and line ends betray which half of each letter is empty.
        val n = minOf(b.size, 1024) / 2
        var little = 0
        var big = 0
        for (i in 0 until n) {
            if (b[2 * i + 1] == 0.toByte() && b[2 * i] != 0.toByte()) little++
            if (b[2 * i] == 0.toByte() && b[2 * i + 1] != 0.toByte()) big++
        }
        return when {
            little > n / 12 && big == 0 -> Charsets.UTF_16LE
            big > n / 12 && little == 0 -> Charsets.UTF_16BE
            else -> null
        }
    }

    /** Lines, or whole paragraphs when the file was broken into lines of one length for an old screen. Blank lines are "". */
    fun paragraphs(text: String): List<String> {
        val lines = text.split('\n').map { it.trimEnd() }
        // Lines with another right after them are the ones that would have been cut.
        val cut = lines.indices.filter { lines[it].isNotBlank() && it + 1 < lines.size && lines[it + 1].isNotBlank() }.map { lines[it].length }.sorted()
        val wide = cut.getOrElse(cut.size * 95 / 100) { 0 }
        val wrapped = cut.size >= 8 && wide in 50..100 && cut.last() <= 120 && lines.any { it.isBlank() } && cut.count { it > wide * .75f } > cut.size * .7f
        val out = mutableListOf<String>()
        for (line in lines) when {
            line.isBlank() -> if (out.isNotEmpty() && out.last() != "") out += ""
            wrapped && out.isNotEmpty() && out.last() != "" -> out[out.size - 1] = out.last() + " " + line.trim()
            else -> out += line.trim()
        }
        while (out.lastOrNull() == "") out.removeAt(out.size - 1)
        return out
    }

    /** Long books are cut into chapters of about this many letters, so a page opens quickly. */
    private const val CHAPTER = 24_000

    fun toEpub(text: String, title: String, to: OutputStream) {
        val chapters = mutableListOf(StringBuilder())
        var long = 0
        fun line(html: String, length: Int) {
            if (long + length > CHAPTER && long > 0) { chapters += StringBuilder(); long = 0 }
            chapters.last().append(html)
            long += length
        }
        var gap = false
        for (p in paragraphs(text)) {
            if (p == "") { gap = true; continue }
            val style = if (gap) " class=\"gap\"" else ""
            gap = false
            // A file without a single line break is still cut somewhere, at a space where there is one.
            var rest = p
            while (rest.isNotEmpty()) {
                val end = if (rest.length <= CHAPTER) rest.length else rest.lastIndexOf(' ', CHAPTER).takeIf { it > 0 } ?: CHAPTER
                val part = rest.substring(0, end)
                line("<p$style dir=\"${if (isRtl(part)) "rtl" else "ltr"}\">${escape(part)}</p>\n", part.length)
                rest = rest.substring(end).trimStart()
            }
        }
        val (right, left) = letters(text.take(20_000))
        val language = if (right > left) "ar" else "en"
        ZipOutputStream(to).use { zip ->
            fun put(name: String, content: String) { zip.putNextEntry(ZipEntry(name)); zip.write(content.toByteArray()); zip.closeEntry() }
            val type = "application/epub+zip".toByteArray()
            zip.putNextEntry(ZipEntry("mimetype").apply { method = ZipEntry.STORED; size = type.size.toLong(); crc = CRC32().apply { update(type) }.value })
            zip.write(type)
            zip.closeEntry()
            put("META-INF/container.xml", """<?xml version="1.0"?><container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="book.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""")
            put(
                "book.opf",
                """<?xml version="1.0" encoding="utf-8"?><package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="id"><metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:identifier id="id">text</dc:identifier><dc:title>${escape(title)}</dc:title><dc:language>$language</dc:language></metadata><manifest>""" +
                    chapters.indices.joinToString("") { """<item id="c$it" href="c$it.xhtml" media-type="application/xhtml+xml"/>""" } +
                    "</manifest><spine>" + chapters.indices.joinToString("") { """<itemref idref="c$it"/>""" } + "</spine></package>",
            )
            for ((i, body) in chapters.withIndex()) put(
                "c$i.xhtml",
                """<?xml version="1.0" encoding="utf-8"?><html xmlns="http://www.w3.org/1999/xhtml" xml:lang="$language" lang="$language"><head><title>${escape(title)}</title><style>p{margin:0 0 .35em}p.gap{margin-top:1em}</style></head><body>$body</body></html>""",
            )
        }
    }

    private fun escape(s: String): String = buildString(s.length) {
        for ((i, c) in s.withIndex()) when {
            c == '&' -> append("&amp;")
            c == '<' -> append("&lt;")
            c == '>' -> append("&gt;")
            c == '"' -> append("&quot;")
            c == '\t' -> append("    ")
            // Not allowed in XML at all; one would make the chapter unreadable.
            c < ' ' || c == '\uFFFE' || c == '\uFFFF' -> Unit
            c.isHighSurrogate() && s.getOrNull(i + 1)?.isLowSurrogate() != true -> Unit
            c.isLowSurrogate() && s.getOrNull(i - 1)?.isHighSurrogate() != true -> Unit
            else -> append(c)
        }
    }
}

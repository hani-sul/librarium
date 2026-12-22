package com.hanisul.librarium.data

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.util.zip.Inflater

/** Reads just the title from a PDF; PdfRenderer does not expose it. Returns null whenever unsure. */
object PdfTitle {
    fun read(file: File): String? = runCatching {
        RandomAccessFile(file, "r").use { f ->
            val b = f.channel.map(FileChannel.MapMode.READ_ONLY, 0, f.length().coerceAtMost(Int.MAX_VALUE.toLong()))
            title(b)
        }
    }.getOrNull()?.let(::clean)

    private fun clean(raw: String): String? {
        val t = raw.replace(Regex("[\\u0000-\\u001f\\u200e\\u200f\\ufeff]+"), " ").replace(Regex("\\s+"), " ").trim()
        val junk = t.length < 2 || t.contains('\uFFFD') || t.none { it.isLetterOrDigit() } ||
            Regex("(?i)^(untitled.*|microsoft (word|powerpoint).*|.*\\.(docx?|indd|pdf|qxd|tex|dvi|rtf|pptx?))$").matches(t)
        return t.takeUnless { junk }
    }

    private fun title(b: ByteBuffer): String? {
        // Strings are scrambled in encrypted files.
        if (lastIndexOf(b, "/Encrypt", b.limit()) >= 0) return null
        val at = lastIndexOf(b, "/Info", b.limit())
        if (at >= 0) {
            val ref = Regex("^/Info\\s+(\\d+)\\s+\\d+\\s+R").find(text(b, at, 40))
            val number = ref?.groupValues?.get(1)?.toInt()
            if (number != null) (plainObject(b, number) ?: packedObject(b, number))?.let { dict -> titleIn(dict)?.let { return it } }
        }
        return xmpTitle(b)
    }

    private fun plainObject(b: ByteBuffer, n: Int): ByteArray? {
        var end = b.limit()
        while (true) {
            val i = lastIndexOf(b, "$n 0 obj", end)
            if (i < 0) return null
            if (i == 0 || !Character.isDigit(b.get(i - 1).toInt())) return bytes(b, i, 8192)
            end = i
        }
    }

    /** Looks inside compressed object streams (PDF 1.5 and later). */
    private fun packedObject(b: ByteBuffer, n: Int): ByteArray? {
        var end = b.limit()
        repeat(4000) {
            val i = lastIndexOf(b, "/ObjStm", end)
            if (i < 0) return null
            end = i
            val from = (i - 400).coerceAtLeast(0)
            val head = text(b, from, i - from + 800)
            val rel = i - from
            val open = head.lastIndexOf(" obj", rel).coerceAtLeast(0)
            val stream = head.indexOf("stream", rel)
            if (stream < 0) return@repeat
            val dict = head.substring(open, stream)
            val first = Regex("/First\\s+(\\d+)").find(dict)?.groupValues?.get(1)?.toInt() ?: return@repeat
            if ("/FlateDecode" !in dict || "/DecodeParms" in dict) return@repeat
            var start = from + stream + 6
            if (b.get(start) == '\r'.code.toByte()) start++
            if (b.get(start) == '\n'.code.toByte()) start++
            val data = inflate(b, start) ?: return@repeat
            if (first > data.size) return@repeat
            val index = String(data, 0, first, Charsets.ISO_8859_1).trim().split(Regex("\\s+")).mapNotNull { it.toIntOrNull() }
            for (k in 0 until index.size - 1 step 2) if (index[k] == n) {
                val s = first + index[k + 1]
                val e = if (k + 3 < index.size) first + index[k + 3] else data.size
                return if (s in 0..e && e <= data.size) data.copyOfRange(s, e) else null
            }
        }
        return null
    }

    private fun inflate(b: ByteBuffer, start: Int): ByteArray? {
        val inflater = Inflater()
        return try {
            val out = ByteArrayOutputStream()
            val chunk = ByteArray(8192)
            var pos = start
            while (!inflater.finished() && out.size() < 4_000_000) {
                if (inflater.needsInput()) {
                    if (pos >= b.limit()) return null
                    val input = bytes(b, pos, 8192)
                    pos += input.size
                    inflater.setInput(input)
                }
                val n = inflater.inflate(chunk)
                if (n == 0 && inflater.needsDictionary()) return null
                out.write(chunk, 0, n)
            }
            out.toByteArray()
        } catch (_: Exception) { null } finally { inflater.end() }
    }

    private fun titleIn(obj: ByteArray): String? {
        val s = String(obj, Charsets.ISO_8859_1)
        val stop = s.indexOf("endobj").let { if (it < 0) s.length else it }
        val at = Regex("/Title\\s*").find(s)?.takeIf { it.range.last < stop } ?: return null
        var i = at.range.last + 1
        if (i >= s.length) return null
        val raw = ByteArrayOutputStream()
        if (s[i] == '<') {
            val hex = s.substring(i + 1, s.indexOf('>', i).takeIf { it > 0 } ?: return null).filter { it.isLetterOrDigit() }
            hex.chunked(2).forEach { raw.write(it.padEnd(2, '0').toInt(16)) }
        } else if (s[i] == '(') {
            var depth = 1
            i++
            while (i < s.length) {
                val c = s[i]
                if (c == '\\' && i + 1 < s.length) {
                    val e = s[++i]
                    when (e) {
                        'n' -> raw.write(10); 'r' -> raw.write(13); 't' -> raw.write(9); 'b' -> raw.write(8); 'f' -> raw.write(12)
                        '\n' -> Unit
                        '\r' -> if (s.getOrNull(i + 1) == '\n') i++
                        in '0'..'7' -> {
                            var v = e - '0'
                            repeat(2) { if (s.getOrNull(i + 1) in '0'..'7') v = v * 8 + (s[++i] - '0') }
                            raw.write(v and 255)
                        }
                        else -> raw.write(e.code)
                    }
                } else {
                    if (c == '(') depth++
                    if (c == ')' && --depth == 0) break
                    raw.write(c.code)
                }
                i++
            }
        } else return null
        val d = raw.toByteArray()
        fun starts(vararg v: Int) = d.size >= v.size && v.indices.all { d[it] == v[it].toByte() }
        return when {
            starts(0xFE, 0xFF) -> String(d, 2, d.size - 2, Charsets.UTF_16BE)
            starts(0xFF, 0xFE) -> String(d, 2, d.size - 2, Charsets.UTF_16LE)
            starts(0xEF, 0xBB, 0xBF) -> String(d, 3, d.size - 3, Charsets.UTF_8)
            // PDFDocEncoding is Latin; high bytes here are nearly always a mislabelled legacy code page.
            d.any { it < 0 } -> null
            else -> String(d, Charsets.US_ASCII)
        }
    }

    private fun xmpTitle(b: ByteBuffer): String? {
        val i = lastIndexOf(b, "<dc:title", b.limit())
        if (i < 0) return null
        val s = String(bytes(b, i, 4096), Charsets.UTF_8).substringBefore("</dc:title>", "")
        val value = Regex("<rdf:li[^>]*>([^<]*)</rdf:li>").find(s)?.groupValues?.get(1) ?: return null
        return value.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&")
    }

    private fun bytes(b: ByteBuffer, at: Int, n: Int): ByteArray {
        val d = b.duplicate()
        d.position(at)
        return ByteArray(n.coerceAtMost(d.remaining())).also { d.get(it) }
    }

    private fun text(b: ByteBuffer, at: Int, n: Int) = String(bytes(b, at, n), Charsets.ISO_8859_1)

    private fun lastIndexOf(b: ByteBuffer, what: String, before: Int): Int {
        val w = what.toByteArray(Charsets.ISO_8859_1)
        val block = 1 shl 16
        var end = before.coerceAtMost(b.limit())
        while (end >= w.size) {
            val start = (end - block).coerceAtLeast(0)
            val a = bytes(b, start, end - start)
            var i = a.size - w.size
            while (i >= 0) {
                var k = 0
                while (k < w.size && a[i + k] == w[k]) k++
                if (k == w.size) return start + i
                i--
            }
            if (start == 0) return -1
            end = start + w.size - 1
        }
        return -1
    }
}

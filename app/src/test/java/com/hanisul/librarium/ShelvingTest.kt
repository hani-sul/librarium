package com.hanisul.librarium

import com.hanisul.librarium.data.Book
import com.hanisul.librarium.data.Format
import com.hanisul.librarium.data.COVERS
import com.hanisul.librarium.data.PER_PAGE
import com.hanisul.librarium.data.SHELVES
import com.hanisul.librarium.data.pageOf
import com.hanisul.librarium.data.pagesOn
import com.hanisul.librarium.data.shelfOf
import com.hanisul.librarium.data.PdfTitle
import com.hanisul.librarium.data.Sort
import com.hanisul.librarium.data.fold
import com.hanisul.librarium.data.isRtl
import com.hanisul.librarium.data.matching
import com.hanisul.librarium.data.pickCover
import com.hanisul.librarium.data.sortedFor
import com.hanisul.librarium.room.RoomFit
import com.hanisul.librarium.room.RoomGeometry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.DeflaterOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class ShelvingTest {
    private fun book(i: Int, title: String = "ك$i", cover: Int = 0, read: Long? = null) =
        Book("$i", title, Format.PDF, cover, i.toLong(), read, originalName = "x", moved = true, sha256 = "", size = 0)

    @Test fun searchIgnoresSpelling() {
        val books = listOf("أَلْفُ لَيْلَةٍ ولَيْلَة", "مقدمة ابن خلدون", "المتنبي", "رسالة الغفران", "Moby Dick", "شؤون", "الآداب").mapIndexed { i, t -> book(i, t) }
        fun found(q: String) = books.matching(q).map { it.id }
        assertEquals(listOf("0"), found("الف ليله"))
        assertEquals(listOf("1"), found("مقدمه إبن"))
        assertEquals(listOf("2"), found("المتنبى"))
        assertEquals(listOf("4"), found("moby"))
        assertEquals(listOf("5"), found("شوون"))
        assertEquals(listOf("6"), found("الاداب"))
        assertEquals(emptyList<String>(), found("  "))
        assertEquals(fold("مـــكتبة"), fold("مكتبه"))
    }

    @Test fun neighboursDiffer() {
        val shelf = mutableListOf<Book>()
        repeat(40) { shelf += book(it, cover = pickCover(shelf, it)) }
        for (i in shelf.indices) {
            if (i % 3 != 0) assertNotEquals(shelf[i].cover, shelf[i - 1].cover)
            if (i % PER_PAGE >= 3) assertNotEquals(shelf[i].cover, shelf[i - 3].cover)
        }
        assertEquals(COVERS, shelf.map { it.cover }.toSet().size)
    }

    @Test fun orders() {
        val b = listOf(book(1, "ب", read = 5), book(2, "أ"), book(3, "ت", read = 9))
        assertEquals("3 1 2", b.sortedFor(Sort.RECENT).joinToString(" ") { it.id })
        assertEquals("1 2 3", b.sortedFor(Sort.ADDED).joinToString(" ") { it.id })
        assertEquals("2 1 3", b.sortedFor(Sort.NAME).joinToString(" ") { it.id })
    }

    @Test fun roomFitsEveryScreen() {
        for ((w, h) in listOf(1440 to 3168, 1080 to 2400, 1080 to 1920, 1600 to 2560, 720 to 1280, 2400 to 1080, 1840 to 2208)) {
            val f = RoomFit(w.toFloat(), h.toFloat())
            for (r in listOf(RoomGeometry.window, RoomGeometry.statue, RoomGeometry.lamp, RoomGeometry.notebook, RoomGeometry.watch) + (0..11).map(RoomGeometry::slot)) {
                val s = f.rect(r)
                assertTrue("$w x $h $s", s.left >= 0 && s.top >= 0 && s.right <= w && s.bottom <= h)
            }
        }
    }

    private fun pdf(body: String) = File.createTempFile("title", ".pdf").apply { deleteOnExit(); writeBytes(body.toByteArray(Charsets.ISO_8859_1)) }

    @Test fun pdfTitles() {
        assertEquals("Hello (World)", PdfTitle.read(pdf("%PDF-1.4\n5 0 obj\n<< /Title (Hello \\(World\\)) >>\nendobj\ntrailer << /Info 5 0 R >>")))
        val arabic = "رحلة".toByteArray(Charsets.UTF_16BE).joinToString("") { "%02X".format(it) }
        assertEquals("رحلة", PdfTitle.read(pdf("%PDF-1.4\n15 0 obj <</Title (wrong)>> endobj 5 0 obj\n<< /Title <FEFF$arabic> >>\nendobj\ntrailer << /Info 5 0 R >>")))
        assertNull(PdfTitle.read(pdf("%PDF-1.4\n5 0 obj\n<< /Title (Microsoft Word - a.doc) >>\nendobj\ntrailer << /Info 5 0 R >>")))
        assertNull(PdfTitle.read(pdf("%PDF-1.4\n5 0 obj\n<< /Title (abc) >>\nendobj\ntrailer << /Info 5 0 R /Encrypt 6 0 R >>")))
        val inner = "9 0 5 12 <</Type /X>><</Title (Packed)>>"
        val z = ByteArrayOutputStream().also { o -> DeflaterOutputStream(o).use { it.write(inner.toByteArray()) } }.toByteArray().toString(Charsets.ISO_8859_1)
        assertEquals("Packed", PdfTitle.read(pdf("%PDF-1.5\n8 0 obj <</Type /ObjStm /N 2 /First 9 /Filter /FlateDecode /Length ${z.length}>>stream\n$z\nendstream endobj\n10 0 obj <</Type /XRef /Info 5 0 R>>")))
        assertEquals("من XMP", PdfTitle.read(pdf(String("%PDF-1.4 <dc:title><rdf:Alt><rdf:li xml:lang=\"x-default\">من XMP</rdf:li></rdf:Alt></dc:title>".toByteArray(), Charsets.ISO_8859_1))))
        assertNull(PdfTitle.read(pdf("junk")))
    }

    @Test fun direction() {
        assertTrue(isRtl("«كتاب»"))
        assertFalse(isRtl("12 Rules"))
    }

    @Test fun everyBookIsOnAPartOfItsShelf() {
        for (n in 1..60) {
            val used = (0 until n).groupBy(::shelfOf).mapValues { (_, books) -> books.maxOf(::pageOf) + 1 }
            for (s in 0 until SHELVES) assertEquals("shelf $s of $n books", used[s] ?: 1, pagesOn(s, n))
        }
        assertEquals(COVERS, com.hanisul.librarium.room.coverImages.size)
        assertEquals(COVERS, com.hanisul.librarium.room.coverNames.size)
    }
}

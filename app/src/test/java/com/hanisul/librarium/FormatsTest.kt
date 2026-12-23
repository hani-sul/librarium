package com.hanisul.librarium

import android.graphics.Bitmap
import android.graphics.Color
import com.hanisul.librarium.data.Comic
import com.hanisul.librarium.data.FROM_LEFT
import com.hanisul.librarium.data.FROM_RIGHT
import com.hanisul.librarium.data.PlainText
import com.hanisul.librarium.data.letters
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.charset.Charset
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.xml.parsers.DocumentBuilderFactory

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FormatsTest {
    @get:Rule val folder = TemporaryFolder()
    private val arabic = "كان يا ما كان في قديم الزمان\nرجل يحب الكتب وقهوته."

    @Test fun findsHowLettersAreStored() {
        for (name in listOf("UTF-8", "windows-1256", "UTF-16LE", "UTF-16BE")) {
            val bytes = arabic.toByteArray(Charset.forName(name))
            assertEquals(name, arabic, PlainText.decode(bytes))
            assertTrue(name, PlainText.looksLikeText(bytes))
        }
        assertEquals("marked", arabic, PlainText.decode(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + arabic.toByteArray()))
        assertEquals("marked 16", arabic, PlainText.decode(byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + arabic.toByteArray(Charsets.UTF_16LE)))
        val french = "Le café était fermé, déjà l’été"
        assertEquals(french, PlainText.decode(french.toByteArray(Charset.forName("windows-1252"))))
        assertFalse(PlainText.looksLikeText(ByteArray(400) { (it * 37).toByte() }))
    }

    @Test fun joinsLinesCutForAnOldScreen() {
        val words = "It is a truth universally acknowledged that a single man in possession of a good fortune must be in want of a wife and so on".split(" ")
        fun wrap(n: Int) = buildString {
            var line = 0
            for (i in 0 until n) { val w = words[i % words.size]; if (line + w.length > 70) { append('\n'); line = 0 } else if (line > 0) { append(' '); line++ }; append(w); line += w.length }
        }
        assertEquals(2, PlainText.paragraphs(wrap(150) + "\n\n" + wrap(120)).count { it != "" })
        // Verse and lists keep their lines.
        assertEquals(12, PlainText.paragraphs((1..12).joinToString("\n") { "بيت قصير $it" }).size)
    }

    @Test fun dressesTextAsAWholeBook() {
        val text = (1..4000).joinToString("\n") { "سطر رقم $it فيه <علامات> & \"أقواس\" \u0001" } + "\n" + "ط".repeat(60_000)
        val out = ByteArrayOutputStream()
        PlainText.toEpub(text, "عنوان & <كتاب>", out)
        val xml = DocumentBuilderFactory.newInstance()
        var all = ""
        val names = mutableListOf<String>()
        ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                names += e.name
                val bytes = zip.readBytes()
                if (e.name == "mimetype") continue
                val doc = xml.newDocumentBuilder().parse(ByteArrayInputStream(bytes))
                if (e.name.endsWith("xhtml")) { all += doc.getElementsByTagName("body").item(0).textContent; assertTrue(bytes.size < 200_000) }
            }
        }
        assertEquals("mimetype", names.first())
        assertTrue("سطر رقم 1 فيه <علامات> & \"أقواس\"" in all && "سطر رقم 4000 " in all)
        assertEquals(60_000, all.count { it == 'ط' } - 4000)
    }

    @Test fun countsLetters() {
        assertEquals(4 to 3, letters("كتاب, abc 123"))
    }

    private fun picture(w: Int, h: Int) = ByteArrayOutputStream().also { Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()

    private fun cbz(vararg parts: Pair<String, ByteArray>): File = folder.newFile().apply {
        ZipOutputStream(outputStream()).use { z -> for ((n, b) in parts) { z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() } }
    }

    @Test fun readsComicPagesInOrder() {
        val file = cbz("p/page10.png" to picture(100, 300), "p/page2.PNG" to picture(100, 200), "p/page1.png" to picture(100, 100), "__MACOSX/p/._page1.png" to ByteArray(9), "notes.txt" to ByteArray(3))
        Comic(file).use {
            assertEquals(3, it.count)
            assertEquals(listOf(1f, 2f, 3f), (0..2).map(it::shape))
            assertEquals(FROM_RIGHT, it.turnsFrom("One Piece"))
            assertEquals(100, it.picture(0, 90, 1e9f)!!.width)
            assertEquals(50, it.picture(0, 40, 1e9f)!!.width)
            assertTrue(it.picture(2, 100, 10_000f)!!.run { width * height <= 10_000 })
        }
        assertThrows(IOException::class.java) { Comic(cbz("a.txt" to ByteArray(4))) }
        assertThrows(IOException::class.java) { Comic(cbz("a.jpg" to ByteArray(4))) }
        assertThrows(IOException::class.java) { Comic(folder.newFile().apply { writeText("PK no zip") }) }
    }

    @Test fun comicNoteTellsTheSide() {
        fun side(note: String, title: String) = Comic(cbz("1.png" to picture(4, 4), "ComicInfo.xml" to note.toByteArray())).use { it.turnsFrom(title) }
        assertEquals(FROM_LEFT, side("<ComicInfo><Series>X</Series></ComicInfo>", "X"))
        assertEquals(FROM_LEFT, side("<ComicInfo><Manga>No</Manga></ComicInfo>", "X"))
        assertEquals(FROM_RIGHT, side("<ComicInfo><Manga>YesAndRightToLeft</Manga></ComicInfo>", "X"))
        assertEquals(FROM_RIGHT, side("<ComicInfo/>", "تان تان"))
    }
}

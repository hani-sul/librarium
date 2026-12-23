package com.hanisul.librarium

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.hanisul.librarium.data.Backup
import com.hanisul.librarium.data.Draft
import com.hanisul.librarium.data.Format
import com.hanisul.librarium.data.LibraryDb
import com.hanisul.librarium.data.ReadingDay
import com.hanisul.librarium.data.Returned
import com.hanisul.librarium.data.Vault
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlin.random.Random

/** Stands for the process dying: nothing in the app catches it. */
private class Killed : Error()

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class VaultTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var db: LibraryDb
    private lateinit var downloads: File
    private lateinit var dir: File
    private var at: (String) -> Unit = {}
    private var cloudAlive = true
    private val bytes = Random(5).nextBytes(300_000)

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), LibraryDb::class.java).allowMainThreadQueries().build()
        downloads = tmp.newFolder("Download")
        dir = File(tmp.root, "books")
    }

    @After fun tearDown() = db.close()

    private fun vault() = Vault(dir, db.dao, { downloads }, { _, _ -> cloudAlive }, step = { at(it) })

    private fun file(name: String = "كتاب تجريبي.pdf", folder: File = downloads) = File(folder.apply { mkdirs() }, name).apply { writeBytes(bytes); setLastModified(1_600_000_000_000) }

    private fun draft(f: File) = Draft(UUID.randomUUID().toString(), "كتاب", Format.PDF, f.name, f.path, null, null, null)
    private fun cloudDraft() = Draft(UUID.randomUUID().toString(), "سحابي", Format.PDF, "cloud.pdf", null, "content://cloud/1", tmp.newFile().apply { writeBytes(bytes) }, null)

    private fun noTrace() = runBlocking {
        assertTrue(dir.listFiles().orEmpty().isEmpty())
        assertTrue(db.dao.books().isEmpty())
        assertTrue(db.dao.jobs().isEmpty())
    }

    @Test fun moveInAndBack() = runBlocking {
        val f = file()
        val book = vault().add(draft(f), "كتاب", 0, 1)
        assertFalse(f.exists())
        assertTrue(book.moved)
        assertArrayEquals(bytes, vault().file(book).readBytes())
        assertEquals(Returned.TO_PLACE, vault().remove(book))
        assertArrayEquals(bytes, f.readBytes())
        assertEquals(1_600_000_000_000, f.lastModified())
        noTrace()
    }

    @Test fun returnRecreatesDeletedFolder() = runBlocking {
        val folder = File(downloads, "a/b")
        val f = file(folder = folder)
        val book = vault().add(draft(f), "x", 0, 1)
        File(downloads, "a").deleteRecursively()
        vault().remove(book)
        assertArrayEquals(bytes, f.readBytes())
        noTrace()
    }

    @Test fun folderThatCantBeMadeAgainGivesWayToDownloads() = runBlocking {
        val folder = File(tmp.root, "card/novels")
        val f = file(folder = folder)
        val book = vault().add(draft(f), "x", 0, 1)
        // A file now sits where the folder was, so it can't be created.
        File(tmp.root, "card").apply { deleteRecursively(); writeText("in the way") }
        assertEquals(Returned.PLACE_LOST, vault().remove(book))
        assertArrayEquals(bytes, File(downloads, f.name).readBytes())
        assertEquals("in the way", File(tmp.root, "card").readText())
        noTrace()
    }

    @Test fun nowhereToPutItKeepsTheBook() = runBlocking {
        val f = file(folder = File(tmp.root, "card"))
        val book = vault().add(draft(f), "x", 0, 1)
        at = { if (it == "return-copied") throw IOException("disk full") }
        try { vault().remove(book); fail() } catch (_: IOException) {}
        assertArrayEquals(bytes, vault().file(book).readBytes())
        assertEquals(0, downloads.list()!!.size)
        assertEquals(1, db.dao.books().size)
        assertTrue(db.dao.jobs().isEmpty())
    }

    @Test fun returnNeverReplaces() = runBlocking {
        val f = file()
        val book = vault().add(draft(f), "x", 0, 1)
        f.writeText("someone else's")
        File(downloads, "كتاب تجريبي (1).pdf").writeText("another")
        vault().remove(book)
        assertEquals("someone else's", f.readText())
        assertArrayEquals(bytes, File(downloads, "كتاب تجريبي (2).pdf").readBytes())
        noTrace()
    }

    @Test fun killedWhileImporting() = runBlocking {
        for (moment in listOf("import-start", "import-copied", "import-renamed", "import-saved", "import-original-deleted")) {
            val f = file()
            at = { if (it == moment) throw Killed() }
            try { vault().add(draft(f), "x", 0, 1); fail() } catch (_: Killed) {}
            at = {}
            vault().recover()
            val books = db.dao.books()
            // Either wholly undone or wholly done, and exactly one copy exists.
            if (books.isEmpty()) {
                assertArrayEquals(moment, bytes, f.readBytes())
                noTrace()
            } else {
                assertFalse(moment, f.exists())
                assertArrayEquals(moment, bytes, vault().file(books[0]).readBytes())
                assertTrue(books[0].moved)
                assertTrue(db.dao.jobs().isEmpty())
                vault().remove(books[0])
                assertArrayEquals(bytes, f.readBytes())
                noTrace()
            }
            f.delete()
        }
    }

    @Test fun killedHalfwayThroughCopy() = runBlocking {
        val f = file()
        val d = draft(f)
        at = { if (it == "import-copied") { File(dir, "${d.id}.part").writeBytes(bytes.copyOf(1000)); throw Killed() } }
        try { vault().add(d, "x", 0, 1); fail() } catch (_: Killed) {}
        at = {}
        vault().recover()
        assertArrayEquals(bytes, f.readBytes())
        noTrace()
    }

    @Test fun killedWhileReturning() = runBlocking {
        for (moment in listOf("return-reserving", "return-start", "return-copied", "return-verified", "wipe-files")) {
            val f = file()
            val book = vault().add(draft(f), "x", 0, 1)
            at = { if (it == moment) throw Killed() }
            try { vault().remove(book); fail() } catch (_: Killed) {}
            at = {}
            vault().recover()
            if (db.dao.books().isNotEmpty()) {
                assertFalse(moment, f.exists())
                assertArrayEquals(moment, bytes, vault().file(book).readBytes())
                vault().remove(book)
            }
            assertEquals(moment, 1, downloads.list()!!.size)
            assertArrayEquals(moment, bytes, f.readBytes())
            noTrace()
            f.delete()
        }
    }

    @Test fun failedCopyLeavesOriginal() = runBlocking {
        val f = file()
        for (moment in listOf("import-start", "import-copied")) {
            at = { if (it == moment) throw IOException("disk full") }
            try { vault().add(draft(f), "x", 0, 1); fail() } catch (_: IOException) {}
            assertArrayEquals(bytes, f.readBytes())
            noTrace()
        }
        // A copy that came out different must be noticed.
        val d = draft(f)
        at = { if (it == "import-copied") File(dir, "${d.id}.part").apply { writeBytes(readBytes().also { b -> b[7]++ }) } }
        try { vault().add(d, "x", 0, 1); fail() } catch (_: IOException) {}
        assertArrayEquals(bytes, f.readBytes())
        noTrace()
    }

    @Test fun failedReturnKeepsBook() = runBlocking {
        val f = file()
        val book = vault().add(draft(f), "x", 0, 1)
        at = { if (it == "return-copied") throw IOException("disk full") }
        try { vault().remove(book); fail() } catch (_: IOException) {}
        assertFalse(f.exists())
        assertArrayEquals(bytes, vault().file(book).readBytes())
        assertEquals(1, db.dao.books().size)
        assertTrue(db.dao.jobs().isEmpty())
    }

    @Test fun changedOriginalIsNotDeletedByRecovery() = runBlocking {
        val f = file()
        at = { if (it == "import-saved") throw Killed() }
        try { vault().add(draft(f), "x", 0, 1); fail() } catch (_: Killed) {}
        at = {}
        f.writeText("edited since")
        vault().recover()
        assertEquals("edited since", f.readText())
        assertFalse(db.dao.books().single().moved)
    }

    @Test fun cloudBook() = runBlocking {
        val a = vault().add(cloudDraft(), "سحابي", 0, 1)
        assertFalse(a.moved)
        assertEquals(Returned.ORIGINAL_KEPT, vault().remove(a))
        assertTrue(downloads.list()!!.isEmpty())
        noTrace()
        val b = vault().add(cloudDraft(), "سحابي", 0, 1)
        cloudAlive = false
        assertEquals(Returned.TO_DOWNLOADS, vault().remove(b))
        assertArrayEquals(bytes, File(downloads, "cloud.pdf").readBytes())
        noTrace()
    }

    @Test fun backupRoundTrip() = runBlocking {
        val v = vault()
        val f = file()
        val book = v.add(draft(f), "الأول", 3, 1)
        v.add(cloudDraft().copy(cached = tmp.newFile().apply { writeText("other book") }), "الثاني", 4, 2)
        db.dao.setPosition(book.id, "17")
        db.dao.put(ReadingDay(20000, 600))
        val zip = ByteArrayOutputStream().also { Backup(v, db.dao).write(it) }.toByteArray()
        Backup(v, db.dao).verify(ByteArrayInputStream(zip))
        assertEquals(0, Backup(v, db.dao).restore(ByteArrayInputStream(zip)))

        for (b in db.dao.books()) v.remove(b)
        noTrace()
        assertEquals(2, Backup(v, db.dao).restore(ByteArrayInputStream(zip)))
        val back = db.dao.books().first { it.title == "الأول" }
        assertEquals("17", back.position)
        assertEquals(3, back.cover)
        assertArrayEquals(bytes, v.file(back).readBytes())
        db.dao.books().forEach { db.dao.deleteBook(it.id) }
        dir.listFiles()!!.forEach { it.delete() }

        for (bad in listOf(zip.copyOf(zip.size / 2), "junk".toByteArray(), zip.clone().also { it[zip.size / 2]++ })) {
            try { Backup(v, db.dao).restore(ByteArrayInputStream(bad)); fail() } catch (_: Exception) {}
            noTrace()
        }
    }

    @Test fun strayFilesAreKept() = runBlocking {
        vault()
        val f = File(dir, "${UUID.randomUUID()}.pdf").apply { writeBytes(bytes) }
        File(dir, "junk.part").writeText("x")
        vault().recover()
        assertEquals(listOf(f), vault().strays())
        assertFalse(File(dir, "junk.part").exists())
    }

    @Test fun bookSurvivesSourceChangingDuringCopy() = runBlocking {
        val f = file()
        at = { if (it == "import-copied") f.appendText("more") }
        try { vault().add(draft(f), "x", 0, 1); fail() } catch (_: IOException) {}
        assertTrue(f.exists())
        noTrace()
        assertNull(db.dao.book("none"))
    }

}

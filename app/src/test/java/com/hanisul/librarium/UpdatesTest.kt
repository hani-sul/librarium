package com.hanisul.librarium

import androidx.test.core.app.ApplicationProvider
import com.hanisul.librarium.data.BadUpdate
import com.hanisul.librarium.data.Release
import com.hanisul.librarium.data.Updates
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UpdatesTest {
    private val context = ApplicationProvider.getApplicationContext<App>()
    private val updates = Updates(context)
    private var server: ServerSocket? = null
    private val folder = File(context.cacheDir, "update")

    @After fun stop() { server?.close(); Updates.source = null }

    /** Answers every request with [body]. */
    private fun serve(code: Int, body: ByteArray): String {
        val socket = ServerSocket(0, 5, InetAddress.getByName("127.0.0.1")).also { server = it }
        thread(isDaemon = true) {
            while (true) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                client.use {
                    val lines = it.getInputStream().bufferedReader()
                    while (!lines.readLine().isNullOrEmpty()) Unit
                    it.getOutputStream().run { write("HTTP/1.1 $code X\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray()); write(body); flush() }
                }
            }
        }
        return "http://127.0.0.1:${socket.localPort}/x"
    }

    private fun answer(tag: String, url: String = "https://example.com/Librarium.apk") =
        """{"tag_name":"$tag","body":"text","assets":[{"name":"a.txt","browser_download_url":"https://example.com/a","size":1},{"name":"Librarium.apk","browser_download_url":"$url","size":7,"digest":"sha256:ab"}]}"""

    @Test fun comparesVersions() {
        assertTrue(Updates.isNewer("1.10", "1.9"))
        assertTrue(Updates.isNewer("2.0", "1.9.9"))
        assertTrue(Updates.isNewer("1.4.1", "1.4"))
        assertFalse(Updates.isNewer("1.4", "1.4"))
        assertFalse(Updates.isNewer("1.4.0", "1.4"))
        assertFalse(Updates.isNewer("1.3", "1.4"))
    }

    @Test fun readsTheAnswer() {
        assertEquals(Release("9.0", "text", "https://example.com/Librarium.apk", 7, "ab"), Updates.parse(answer("v9.0"), "1.4"))
        assertNull(Updates.parse(answer("v1.4"), "1.4"))
        assertNull(Updates.parse(answer("v9.0", "http://example.com/Librarium.apk"), "1.4"))
        assertNull(Updates.parse("""{"tag_name":"v9","body":null,"assets":[]}""", "1.4"))
    }

    @Test fun notesFollowTheLanguage() {
        val notes = "### العربية\r\n\r\n- سطر **أول**\r\n- سطر ثانٍ\r\n\r\n### English\r\n\r\n- One\r\n- `Two`\r\n"
        assertEquals(listOf("سطر أول", "سطر ثانٍ"), Updates.notesFor(notes, true))
        assertEquals(listOf("One", "Two"), Updates.notesFor(notes, false))
        assertEquals(listOf("Only"), Updates.notesFor("- Only", true))
    }

    @Test fun asksTheServer() = runBlocking {
        Updates.source = serve(200, answer("v99.0").toByteArray())
        assertEquals("99.0", updates.latest()!!.version)
        stop()
        Updates.source = serve(404, "{}".toByteArray())
        assertNull(updates.latest())
        stop()
        Updates.source = serve(500, ByteArray(0))
        assertThrows(IOException::class.java) { runBlocking { updates.latest() } }
        stop()
        Updates.source = serve(200, "<html>".toByteArray())
        assertThrows(IOException::class.java) { runBlocking { updates.latest() } }
        Unit
    }

    @Test fun refusesAndRemovesWhatIsNotTheUpdate() {
        val url = serve(200, "not an app".toByteArray())
        fun get(size: Long, sum: String?) = runBlocking { updates.download(Release("9", "", url, size, sum)) {}; Unit }
        assertThrows(BadUpdate::class.java) { get(5, null) }
        assertThrows(IOException::class.java) { get(50, null) }
        assertThrows(BadUpdate::class.java) { get(10, "00") }
        // Whole, but not an app.
        assertThrows(BadUpdate::class.java) { get(10, null) }
        assertFalse(folder.exists())
    }
}

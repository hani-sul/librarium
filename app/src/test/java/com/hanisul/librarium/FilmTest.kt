package com.hanisul.librarium

import android.graphics.Bitmap
import android.media.SoundPool
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import com.hanisul.librarium.data.Book
import com.hanisul.librarium.data.Format
import com.hanisul.librarium.room.RoomClock
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalTime
import java.util.Locale

/** Not a test: takes the pictures and the film of the project's page. Runs only with FILM=1; tools/art/film.py does the rest. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FilmTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = rule.activity.application as App
    private val folder = File("build/film")
    private val model get() = androidx.lifecycle.ViewModelProvider(rule.activity)[AppModel::class.java]

    private val arabic = listOf("البخلاء" to 2, "كليلة ودمنة" to 1, "ألف ليلة وليلة" to 0, "رسالة الغفران" to 4, "مقدمة ابن خلدون" to 5, "طوق الحمامة" to 3, "الأغاني" to 6, "رحلة ابن بطوطة" to 7, "حي بن يقظان" to 8, "المعلقات السبع" to 9, "مقامات الحريري" to 10, "ديوان المتنبي" to 11)
    private val english = listOf("Moby-Dick" to 2, "Dracula" to 1, "Jane Eyre" to 0, "Emma" to 4, "The Time Machine" to 5, "Treasure Island" to 3, "Great Expectations" to 6, "Walden" to 7, "Frankenstein" to 8, "Middlemarch" to 9, "The Odyssey" to 10, "Gulliver’s Travels" to 11)

    @Before fun start() {
        assumeTrue(System.getenv("FILM") != null)
        com.hanisul.librarium.data.Updates.source = null
        RoomClock.now = { LocalTime.of(10, 9, 36) }
        rule.runOnUiThread { model.update { com.hanisul.librarium.data.Settings(hinted = true) } }
        settle()
    }

    @After fun end() { RoomClock.now = LocalTime::now }

    private fun shelve(names: List<Pair<String, Int>>) {
        runBlocking {
            for (i in 0 until 24) names[i % 12].let { (t, c) ->
                app.db.dao.insert(Book("b$i", t, Format.PDF, (c + i / 12 * 7) % 15, 100L - i, originalName = "$i.pdf", originalPath = "/storage/emulated/0/Download/$i.pdf", moved = true, sha256 = "", size = 0))
            }
        }
        settle()
    }

    private fun settle() = repeat(6) { rule.waitForIdle(); Thread.sleep(60) }

    private var sheet: Bitmap? = null

    private fun picture(name: String, format: Bitmap.CompressFormat = Bitmap.CompressFormat.PNG) {
        val view = rule.activity.window.decorView
        val bitmap = sheet ?: Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { sheet = it }
        rule.runOnUiThread { PixelCopy.request(rule.activity.window, bitmap, {}, Handler(Looper.getMainLooper())) }
        folder.resolve(name).apply { parentFile!!.mkdirs() }.outputStream().use { bitmap.compress(format, 95, it) }
    }

    private fun touch(id: Int) = rule.onNodeWithContentDescription(rule.activity.getString(id))

    private fun pictures(tag: String, names: List<Pair<String, Int>>) {
        shelve(names)
        fun shot(name: String) { settle(); picture("${tag}_$name.png") }
        fun close() { rule.runOnUiThread { model.sheet = null }; settle() }
        shot("room")
        touch(R.string.a11y_window).performClick(); shot("window"); close()
        touch(R.string.a11y_statue).performClick(); shot("settings"); close()
        touch(R.string.a11y_watch).performClick(); shot("watch"); close()
        rule.onNodeWithContentDescription(rule.activity.getString(R.string.a11y_book, names[1].first)).performClick(); shot("book")
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        RoomClock.now = { LocalTime.of(23, 40, 12) }
        touch(R.string.a11y_lamp).performClick()
        // The sky outside is looked at every twenty seconds or so.
        rule.mainClock.advanceTimeBy(25_000); shot("night")
    }

    @Test @Config(sdk = [34], qualifiers = "ar-ldrtl-w411dp-h905dp-420dpi") fun arabicPictures() = pictures("ar", arabic)
    @Test @Config(sdk = [34], qualifiers = "en-w411dp-h905dp-420dpi") fun englishPictures() = pictures("en", english)

    @Test @Config(sdk = [34], qualifiers = "ar-ldrtl-w411dp-h905dp-320dpi") fun film() {
        shelve(arabic)
        folder.resolve("frames").deleteRecursively()
        val pool = SoundBox::class.java.getDeclaredField("pool").run { isAccessible = true; get(app.sounds) as SoundPool }
        val heard = Sound.entries.associateWith { 0 }.toMutableMap()
        val log = StringBuilder()
        var frame = 0
        rule.mainClock.autoAdvance = false
        val evening = LocalTime.of(17, 59, 58).toNanoOfDay()
        RoomClock.now = { LocalTime.ofNanoOfDay(evening + frame * STEP * 1_000_000) }
        fun note(what: String) { log.append(String.format(Locale.ROOT, "%.3f %s\n", frame * STEP / 1000.0, what)) }
        fun roll(seconds: Double) = repeat((seconds * 1000 / STEP).toInt()) {
            rule.mainClock.advanceTimeBy(STEP)
            shadowOf(Looper.getMainLooper()).idle()
            for (s in Sound.entries) {
                val plays = shadowOf(pool).getResourcePlaybacks(s.res)
                for (p in plays.drop(heard.getValue(s))) note("sound ${s.name} ${p.leftVolume} ${p.loop}")
                heard[s] = plays.size
            }
            picture("frames/%05d.jpg".format(Locale.ROOT, frame), Bitmap.CompressFormat.JPEG)
            if (++frame % 50 == 0) System.gc()
        }
        fun tap(node: SemanticsNodeInteraction) {
            val r = node.fetchSemanticsNode().boundsInRoot
            note("touch ${r.center.x.toInt()} ${r.center.y.toInt()}")
            node.performClick()
        }
        fun back() { note("back"); rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() } }
        note("scene crow"); roll(6.5)
        note("scene window"); tap(touch(R.string.a11y_window)); roll(3.2); back(); roll(2.0)
        note("scene shelf")
        val shelf = rule.onNodeWithContentDescription(rule.activity.getString(R.string.a11y_shelves, 1, 1, 2))
        val r = shelf.fetchSemanticsNode().boundsInRoot
        note("drag ${r.left.toInt()} ${r.center.y.toInt()} ${r.right.toInt()} ${r.center.y.toInt()}")
        shelf.performTouchInput { down(Offset(width * .12f, centerY)) }
        repeat(26) { shelf.performTouchInput { moveBy(Offset(width * .026f, 0f), STEP) }; roll(STEP / 1000.0) }
        shelf.performTouchInput { up() }
        note("release"); roll(2.2)
        note("scene lamp"); tap(touch(R.string.a11y_lamp)); roll(2.6); tap(touch(R.string.a11y_lamp)); roll(1.8)
        note("scene watch"); tap(touch(R.string.a11y_watch)); roll(4.2); back(); roll(1.4)
        note("scene cigar"); tap(touch(R.string.a11y_cigar)); roll(3.0); back(); roll(1.0)
        note("scene statue"); tap(touch(R.string.a11y_statue)); roll(3.2); back(); roll(1.0)
        note("scene book"); tap(rule.onNodeWithContentDescription(rule.activity.getString(R.string.a11y_book, "رحلة ابن بطوطة"))); roll(2.2)
        val m = rule.activity.window.decorView
        note("touch ${m.width / 2} ${m.height * 45 / 100}")
        rule.onNodeWithContentDescription(rule.activity.getString(R.string.a11y_open_book, "رحلة ابن بطوطة")).performClick(); roll(0.6)
        note("end")
        folder.resolve("events.txt").writeText(log.toString())
    }

    companion object { const val STEP = 40L }
}

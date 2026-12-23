package com.hanisul.librarium

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.hanisul.librarium.data.Book
import com.hanisul.librarium.data.Format
import com.hanisul.librarium.data.Sort
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Walks through the room on a OnePlus 12 sized screen. Pictures go to build/room. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "ar-ldrtl-w411dp-h905dp-560dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RoomTest {
    companion object { init { com.hanisul.librarium.data.Updates.source = null } }

    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = rule.activity.application as App

    private val titles = listOf(
        "البخلاء" to 2, "كليلة ودمنة" to 1, "ألف ليلة وليلة" to 0, "رسالة الغفران" to 4, "مقدمة ابن خلدون" to 5, "طوق الحمامة" to 3,
        "الأغاني" to 3, "رحلة ابن بطوطة" to 0, "حي بن يقظان" to 1, "المعلقات السبع" to 4, "مقامات الحريري" to 2, "ديوان المتنبي" to 0,
    )

    private fun shelve(n: Int) {
        runBlocking {
            for (i in 0 until n) {
                val (t, c) = titles.getOrNull(i) ?: ("كتاب رقم ${i + 1}" to (i * 7 + i / 3) % 15)
                app.db.dao.insert(Book("b$i", t, Format.PDF, c, i.toLong(), originalName = "$i.pdf", originalPath = "/storage/emulated/0/Download/$i.pdf", moved = true, sha256 = "", size = 0))
            }
        }
        settle()
    }

    private fun settle() {
        repeat(6) {
            rule.waitForIdle()
            Thread.sleep(60)
        }
    }

    private fun part(shelf: Int, n: Int, of: Int) = rule.activity.getString(R.string.a11y_shelves, shelf, n, of)
    private fun clock(h: Int, m: Int, s: Int = 0) { com.hanisul.librarium.room.RoomClock.now = { java.time.LocalTime.of(h, m, s) } }

    private fun shot(name: String) {
        settle()
        val view = rule.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { PixelCopy.request(rule.activity.window, bitmap, {}, Handler(Looper.getMainLooper())) }
        File("build/room").apply { mkdirs() }.resolve("$name.png").outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    private fun model() = rule.activity.let { a -> androidx.lifecycle.ViewModelProvider(a)[AppModel::class.java] }

    private fun book(name: String) = rule.onNodeWithContentDescription("كتاب: $name")

    @org.junit.Before fun reset() {
        clock(10, 9, 36)
        rule.runOnUiThread { model().update { com.hanisul.librarium.data.Settings(hinted = true) } }
        settle()
    }

    @Test fun emptyAndOne() {
        shot("empty")
        shelve(1)
        shot("one")
    }

    @Test fun twelve() {
        shelve(12)
        shot("twelve")
        book("رسالة الغفران").performClick()
        shot("zoom")
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        settle()
        book("رسالة الغفران").performTouchInput { longClick() }
        shot("menu")
        rule.onNodeWithText("حذف").performClick()
        shot("delete")
        rule.onNodeWithText("إلغاء").performClick()
        rule.onNodeWithText("تغيير الاسم").performClick()
        settle()
        rule.onNodeWithContentDescription("اسم الكتاب").performTextReplacement("الجامع المسند الصحيح المختصر من أمور رسول الله صلى الله عليه وسلم وسننه وأيامه")
        rule.onNodeWithText("حفظ").performClick()
        shot("long")
        book("الجامع المسند الصحيح المختصر من أمور رسول الله صلى الله عليه وسلم وسننه وأيامه").performClick()
        shot("longzoom")
    }

    @Test fun objects() {
        shelve(4)
        rule.onNodeWithContentDescription("النافذة: إضافة كتاب، بحث، ترتيب").performClick()
        shot("window")
        rule.onNodeWithText("الترتيب").performClick()
        shot("sort")
        rule.runOnUiThread { model().sheet = null }
        settle()
        rule.onNodeWithContentDescription("التمثال: الإعدادات").performClick()
        shot("settings")
        rule.runOnUiThread { model().sheet = Sheet.Permission(true) }
        shot("permission")
        rule.runOnUiThread { model().sheet = null }
        settle()
        rule.onNodeWithContentDescription("ساعة الجيب: وقت القراءة اليوم").performClick()
        shot("watch")
        rule.runOnUiThread { model().sheet = null }
        settle()
        rule.onNodeWithContentDescription("المصباح: الوضع الليلي").performClick()
        shot("night")
    }

    @Test fun thirtyBooks() {
        shelve(30)
        rule.onNodeWithContentDescription(part(2, 1, 3)).performTouchInput {
            down(centerLeft); repeat(8) { moveBy(androidx.compose.ui.geometry.Offset(width * .08f, 0f), 16) }
        }
        shot("sliding")
        rule.onNodeWithContentDescription(part(2, 1, 3)).performTouchInput { up() }
        settle()
        // Only that shelf has moved.
        rule.onNodeWithContentDescription(part(2, 2, 3)).assertExists()
        rule.onNodeWithContentDescription(part(1, 1, 3)).assertExists()
        rule.onNodeWithContentDescription(part(3, 1, 2)).assertExists()
        shot("page2")
        // Pulled the other way from its first part, a shelf brings its last, and then goes on to the one before.
        for (n in listOf(3, 2)) {
            rule.onNodeWithContentDescription(part(1, n % 3 + 1, 3)).performTouchInput {
                down(centerRight); repeat(8) { moveBy(androidx.compose.ui.geometry.Offset(-width * .08f, 0f), 16) }; up()
            }
            settle()
            rule.onNodeWithContentDescription(part(1, n, 3)).assertExists()
        }
        shot("page_left")
        rule.runOnUiThread { model().highlighted = "b0" }
        settle()
        rule.onNodeWithContentDescription(part(1, 1, 3)).assertExists()
        rule.onNodeWithContentDescription("النافذة: إضافة كتاب، بحث، ترتيب").performClick()
        settle()
        rule.onNodeWithText("البحث").performClick()
        settle()
        rule.onNodeWithContentDescription("اسم الكتاب").performTextInput("كتاب رقم 28")
        shot("search")
        rule.runOnUiThread { model().sheet = null; model().highlighted = "b27" }
        settle()
        rule.onNodeWithContentDescription(part(2, 3, 3)).assertExists()
        rule.onNodeWithContentDescription(part(1, 1, 3)).assertExists()
        shot("found")
        rule.runOnUiThread { model().update { it.copy(sort = Sort.NAME) }; model().highlighted = null }
        settle()
        rule.runOnUiThread { model().highlighted = "b27" }
        settle()
        book("كتاب رقم 28").performClick()
        settle()
    }

    @Test fun hours() {
        shelve(15)
        rule.runOnUiThread { model().update { it.copy(plaque = "مكتبة هاني") } }
        for ((name, h) in listOf("dusk" to 18, "midnight" to 23)) {
            clock(h, 0, 20)
            rule.mainClock.advanceTimeBy(21_000)
            shot(name)
        }
        rule.onNodeWithContentDescription("المصباح: الوضع الليلي").performClick()
        shot("midnight_dark")
        rule.onNodeWithContentDescription("النافذة: إضافة كتاب، بحث، ترتيب").performClick()
        shot("midnight_window")
    }

    @Test @Config(sdk = [34], qualifiers = "en-w360dp-h780dp-480dpi") fun english() {
        shelve(3)
        rule.runOnUiThread { model().sheet = Sheet.EmptyShelves }
        shot("en_cigar")
        rule.runOnUiThread { model().sheet = Sheet.Settings }
        shot("en_settings")
        rule.onNodeWithText("Updates").performClick()
        settle()
        rule.onNodeWithText("You have the latest version", substring = true).assertExists()
        rule.runOnUiThread { model().sheet = Sheet.Update(news) }
        shot("en_update")
        rule.onNodeWithText("Later").performClick()
        settle()
        org.junit.Assert.assertNull(model().sheet)
    }

    private val news = com.hanisul.librarium.data.Release("9.0", "### العربية\n- رفوف أوسع للكتب.\n- إصلاح مشكلة في فتح بعض الكتب.\n### English\n- Wider shelves.\n- Some books that would not open now do.", "https://example.com/a.apk", 9, null)

    @Test fun update() {
        shelve(4)
        rule.runOnUiThread { model().sheet = Sheet.Update(news) }
        shot("update")
        // Android has not yet been asked to let the app install.
        rule.onNodeWithText("تحديث").performClick()
        shot("may_install")
        rule.runOnUiThread { model().sheet = Sheet.Downloading }
        shot("downloading")
        rule.onNodeWithText("إلغاء").performClick()
        settle()
        org.junit.Assert.assertNull(model().sheet)
    }

    @Test fun plaqueCigarAndGuide() {
        shelve(3)
        rule.onNodeWithContentDescription("اللوح النحاسي فوق المكتبة").performTouchInput { longClick() }
        settle()
        rule.onNodeWithContentDescription("اكتب اسمًا يُنقش على اللوح").performTextInput("The Quiet Library of Captain Nemo and Friends")
        shot("naming")
        rule.onNodeWithText("حفظ").performClick()
        shot("plaque")
        org.junit.Assert.assertEquals(28, model().settings.value.plaque.length)
        rule.onNodeWithContentDescription("السيجار: إرجاع كل الكتب").performClick()
        shot("cigar")
        rule.onNodeWithText("إلغاء").performClick()
        settle()
        org.junit.Assert.assertEquals(3, model().books.value!!.size)
        rule.runOnUiThread { model().sheet = Sheet.Guide }
        shot("guide")
    }
}

package com.hanisul.librarium

import android.graphics.Bitmap
import android.graphics.RectF
import androidx.test.core.app.ApplicationProvider
import com.hanisul.librarium.room.BookArt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Checks title fitting, and leaves pictures in build/art for comparing with the reference previews. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ArtTest {
    private val art = BookArt(ApplicationProvider.getApplicationContext())
    private val area = RectF(21f, 20f, 86f, 72f)
    private val long = "الجامع المسند الصحيح المختصر من أمور رسول الله صلى الله عليه وسلم وسننه وأيامه المعروف بصحيح البخاري"

    @Test fun shelfTitles() {
        assertEquals(listOf("رسالة", "الغفران"), art.fitTitle("رسالة الغفران", area, 100f, false)!!.lines.map { it.text })
        assertEquals(1, art.fitTitle("البخلاء", area, 100f, false)!!.lines.size)
        val short = art.fitTitle(long, area, 100f, false)!!
        assertEquals(3, short.lines.size)
        assertTrue(short.lines.last().text.endsWith("…"))
        // Whole words only.
        val words = long.split(" ").toSet()
        assertTrue(short.lines.flatMap { it.text.removeSuffix("…").split(" ") }.all { it in words })
        assertEquals(long, art.fitTitle(long, area, 100f, true)!!.lines.joinToString(" ") { it.text })
    }

    @Test fun pictures() {
        val out = File("build/art").apply { mkdirs() }
        val names = listOf("البخلاء" to 2, "كليلة ودمنة" to 1, "ألف ليلة وليلة" to 0, "رسالة الغفران" to 4, "مقدمة ابن خلدون" to 5, "طوق الحمامة" to 3, long to 0, "The Time Machine" to 1)
        names.forEachIndexed { i, (t, c) ->
            for ((kind, b) in listOf("shelf" to art.render(t, c, 552, false, .86f), "small" to art.render(t, c, 138, false, .86f), "zoom" to art.render(t, c, 718, true)))
                File(out, "$kind$i.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}

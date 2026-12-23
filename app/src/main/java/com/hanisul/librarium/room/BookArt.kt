package com.hanisul.librarium.room

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import android.text.TextUtils
import android.util.LruCache
import androidx.core.content.res.ResourcesCompat
import com.hanisul.librarium.R
import com.hanisul.librarium.data.isRtl
import kotlin.math.ceil
import kotlin.math.roundToInt

val coverImages = intArrayOf(
    R.drawable.book_burgundy, R.drawable.book_green, R.drawable.book_brown,
    R.drawable.book_black, R.drawable.book_navy, R.drawable.book_tan,
    R.drawable.book_teal, R.drawable.book_plum, R.drawable.book_olive,
    R.drawable.book_rust, R.drawable.book_slate, R.drawable.book_ivory,
    R.drawable.book_rose, R.drawable.book_peacock, R.drawable.book_coffee,
)
val coverNames = intArrayOf(R.string.burgundy, R.string.green, R.string.brown, R.string.black, R.string.navy, R.string.tan,
    R.string.teal, R.string.plum, R.string.olive, R.string.rust, R.string.slate, R.string.ivory, R.string.rose, R.string.peacock, R.string.coffee)
/** Covers too pale for gilt letters. */
private val PALE = setOf(5, 11)

/** Paints covers with their titles pressed into the leather. */
class BookArt(context: Context) {
    private val resources = context.resources
    private val bold: Typeface = ResourcesCompat.getFont(context, R.font.amiri_bold)!!
    private val covers = LruCache<Int, Bitmap>(6)

    @Synchronized
    private fun cover(i: Int): Bitmap = covers[i] ?: BitmapFactory.decodeResource(
        resources, coverImages.getOrElse(i) { coverImages[0] }, BitmapFactory.Options().apply { inScaled = false },
    ).also { covers.put(i, it) }

    /** Finished book at [width] px. [full] writes the whole title however long; otherwise 3 lines at most. */
    fun render(title: String, cover: Int, width: Int, full: Boolean, brightness: Float = 1f): Bitmap {
        if (width < 400) {
            // The engraving is finer than a pixel at shelf size: work large, then reduce.
            val large = render(title, cover, width * 4, full)
            return Bitmap.createBitmap(width, (width * RoomGeometry.BOOK_H / RoomGeometry.BOOK_W).roundToInt(), Bitmap.Config.ARGB_8888)
                .also { drawScaled(Canvas(it), large, it.width, it.height, brightness) }
        }
        val height = (width * RoomGeometry.BOOK_H / RoomGeometry.BOOK_W).roundToInt()
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawBitmap(plain(cover, width, height), 0f, 0f, null)
        val g = RoomGeometry
        val area = RectF(width * g.TITLE_L, height * g.TITLE_T, width * g.TITLE_R, height * g.TITLE_B)
        fitTitle(title, area, width.toFloat(), full)?.let { engrave(canvas, it, cover in PALE) }
        if (brightness == 1f) return out
        val dim = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        Canvas(dim).drawBitmap(out, 0f, 0f, Paint().apply { colorFilter = dimmed(brightness) })
        out.recycle()
        return dim
    }

    private fun dimmed(brightness: Float) = ColorMatrixColorFilter(ColorMatrix().apply { setScale(brightness, brightness, brightness, 1f) })

    private val plains = object : LruCache<Long, Bitmap>(16 shl 20) { override fun sizeOf(key: Long, value: Bitmap) = value.byteCount }

    /** The cover without a title; kept because many books share it. */
    private fun plain(cover: Int, width: Int, height: Int): Bitmap {
        val key = width.toLong() * 64 + cover
        plains[key]?.let { return it }
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
            drawScaled(Canvas(it), cover(cover), width, height)
            plains.put(key, it)
        }
    }

    /** Halves step by step first: a single bilinear pass would make the gilding sparkle. */
    private fun drawScaled(canvas: Canvas, source: Bitmap, width: Int, height: Int, brightness: Float = 1f) {
        var b = source
        while (b.width >= width * 2) b = Bitmap.createScaledBitmap(b, b.width / 2, b.height / 2, true)
        canvas.drawBitmap(b, null, Rect(0, 0, width, height), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply { if (brightness != 1f) colorFilter = dimmed(brightness) })
    }

    /** The library's name cut into the brass, on a clear picture of the plaque's face [width] × [height] px. Letters shrink until the whole name is inside. */
    fun plaque(name: String, width: Int, height: Int): Bitmap? {
        val fine = 3
        val large = Bitmap.createBitmap(width * fine, height * fine, Bitmap.Config.ARGB_8888)
        val area = RectF(0f, 0f, large.width.toFloat(), large.height.toFloat()).apply { inset(width() * .02f, height() * .06f) }
        val fitted = fitTitle(name, area, large.height * 2.1f, true, 2) ?: return null
        engrave(Canvas(large), fitted, true)
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { drawScaled(Canvas(it), large, width, height) }
    }

    /** Soft shadow behind a book of [width] px, with [margin] px around it. */
    fun shadow(width: Int, margin: Int): Bitmap {
        val h = (width * RoomGeometry.BOOK_H / RoomGeometry.BOOK_W).roundToInt()
        val out = Bitmap.createBitmap(width + margin * 2, h + margin * 2, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(180, 0, 0, 0)
            maskFilter = BlurMaskFilter(margin * .5f, BlurMaskFilter.Blur.NORMAL)
        }
        val o = margin.toFloat()
        Canvas(out).drawRect(o + width * .05f, o + width * .055f, o + width * 1.02f, o + h * .955f, paint)
        return out
    }

    // --- Fitting ---

    class Line(val text: String, val x: Float, val baseline: Float)
    class Fitted(val lines: List<Line>, val size: Float, val rtl: Boolean)

    private fun paint(size: Float) = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = bold
        textSize = size
    }

    fun fitTitle(title: String, area: RectF, coverWidth: Float, full: Boolean, mostLines: Int = 14): Fitted? {
        val words = title.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return null
        val probe = paint(100f)
        val cap = coverWidth * CAP
        val floor = coverWidth * FLOOR
        fun sizeFor(lines: List<String>): Float {
            val widest = lines.maxOf { probe.measureText(it) } / 100
            return minOf(cap, area.width() / widest, area.height() / inkHeight(lines, probe))
        }

        var best: List<String> = listOf(words.joinToString(" "))
        var size = sizeFor(best)
        val most = if (full) words.size.coerceAtMost(mostLines) else 3.coerceAtMost(words.size)
        for (n in 2..most) {
            val lines = balance(words, n, probe)
            val s = sizeFor(lines)
            // Two lines are preferred to three unless the letters would become much smaller.
            if (s > size * (if (n == 3) 1.55f else 1.04f)) { best = lines; size = s }
        }
        // At nearly the same size, fill the upper lines first, as one would write it.
        if (best.size > 1) {
            val natural = wrap(words, paint(size * .93f), area.width())
            if (natural.size == best.size && natural.dropLast(1).none(::endsOpen)) { best = natural; size = minOf(size, sizeFor(natural)) }
        }
        if (!full && size < floor) {
            // Longest word may still force smaller letters: words are never split.
            val longest = words.maxOf { probe.measureText(it) } / 100
            size = minOf(floor, area.width() / longest).coerceAtLeast(floor * .6f)
            best = shorten(words, paint(size), area.width())
            size = minOf(size, sizeFor(best))
        }
        val p = paint(size)
        val top = Rect().also { p.getTextBounds(best.first(), 0, best.first().length, it) }.top
        val first = area.centerY() - inkHeight(best, probe) * size / 2 - top
        return Fitted(
            best.mapIndexed { i, s -> Line(s, area.centerX(), first + i * size * PITCH) }, size, isRtl(title),
        )
    }

    /** Height in ems from the top of the first line's ink to the bottom of the last one's. */
    private fun inkHeight(lines: List<String>, p: TextPaint): Float {
        val a = Rect().also { p.getTextBounds(lines.first(), 0, lines.first().length, it) }
        val b = Rect().also { p.getTextBounds(lines.last(), 0, lines.last().length, it) }
        return (lines.size - 1) * PITCH + (b.bottom - a.top) / p.textSize
    }

    /** Splits into [n] lines whose widest is as narrow as possible. */
    private fun balance(words: List<String>, n: Int, p: TextPaint): List<String> {
        val w = words.map { p.measureText(it) }
        val space = p.measureText(" ")
        fun width(from: Int, to: Int) = (from until to).sumOf { w[it].toDouble() }.toFloat() + space * (to - from - 1)
        val cost = Array(n + 1) { FloatArray(words.size + 1) { Float.MAX_VALUE } }
        val cut = Array(n + 1) { IntArray(words.size + 1) }
        cost[0][0] = 0f
        for (k in 1..n) for (end in k..words.size) for (from in k - 1 until end) {
            val c = maxOf(cost[k - 1][from], width(from, end) * if (k < n && endsOpen(words[end - 1])) 1.2f else 1f)
            if (c < cost[k][end]) { cost[k][end] = c; cut[k][end] = from }
        }
        val lines = ArrayDeque<String>()
        var end = words.size
        for (k in n downTo 1) {
            val from = cut[k][end]
            lines.addFirst(words.subList(from, end).joinToString(" "))
            end = from
        }
        return lines
    }

    /** A line should not end on a word that belongs to the next one: «ابن خلدون» stays together. */
    private fun endsOpen(line: String) = line.substringAfterLast(' ') in setOf("ابن", "إبن", "أبو", "أبي", "أبا", "عبد", "The", "of", "a")

    private fun wrap(words: List<String>, p: TextPaint, width: Float): List<String> {
        val lines = mutableListOf(words.first())
        for (word in words.drop(1)) {
            val longer = "${lines.last()} $word"
            if (p.measureText(longer) <= width) lines[lines.lastIndex] = longer else lines += word
        }
        return lines
    }

    private fun shorten(words: List<String>, p: TextPaint, width: Float): List<String> {
        val lines = mutableListOf<String>()
        var i = 0
        while (i < words.size && lines.size < 3) {
            val last = lines.size == 2
            var line = words[i++]
            while (i < words.size && p.measureText("$line ${words[i]}" + if (last && i < words.size - 1) "…" else "") <= width) line += " ${words[i++]}"
            if (last && i < words.size) line += "…"
            if (p.measureText(line) > width) line = TextUtils.ellipsize(line, p, width, TextUtils.TruncateAt.END).toString()
            lines += line
        }
        return lines
    }

    // --- Engraving ---

    /** Sunken gilt letters lit from the upper left: shade inside the upper-left edges, a thin light line outside the lower-right ones. */
    private fun engrave(canvas: Canvas, t: Fitted, tan: Boolean) {
        val s = t.size
        val gilt = if (tan) Color.rgb(0x54, 0x2A, 0x0C) else Color.rgb(0xE4, 0xBA, 0x64)
        val out = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
        val p = paint(s)
        // Only the part of the cover that holds letters needs the layers.
        val around = RectF(
            t.lines.minOf { it.x - p.measureText(it.text) / 2 } - s * .4f, t.lines.first().baseline - s * 1.6f,
            t.lines.maxOf { it.x + p.measureText(it.text) / 2 } + s * .4f, t.lines.last().baseline + s * 1.1f,
        )

        // Light catching the far lip, only outside the letters.
        canvas.saveLayer(around, null)
        p.color = if (tan) Color.argb(120, 255, 226, 170) else Color.argb(130, 255, 244, 214)
        p.maskFilter = BlurMaskFilter(maxOf(s * .010f, .3f), BlurMaskFilter.Blur.NORMAL)
        draw(canvas, t, p, s * .026f, s * .026f)
        p.maskFilter = null
        p.color = Color.BLACK
        p.xfermode = out
        draw(canvas, t, p, 0f, 0f)
        canvas.restore()

        // The letters, then a dark layer with a shifted soft copy of them cut away, kept inside the letters.
        canvas.saveLayer(around, null)
        p.xfermode = null
        p.color = gilt
        draw(canvas, t, p, 0f, 0f)
        val inside = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP) }
        canvas.saveLayer(around, inside)
        canvas.drawColor(if (tan) Color.argb(215, 16, 5, 0) else Color.argb(246, 18, 7, 1))
        p.color = Color.BLACK
        p.xfermode = out
        p.maskFilter = BlurMaskFilter(maxOf(s * .026f, .4f), BlurMaskFilter.Blur.NORMAL)
        draw(canvas, t, p, s * .046f, s * .053f)
        canvas.restore()
        canvas.restore()
    }

    private fun draw(canvas: Canvas, t: Fitted, p: TextPaint, ox: Float, oy: Float) {
        val dir = if (t.rtl) TextDirectionHeuristics.RTL else TextDirectionHeuristics.LTR
        for (line in t.lines) {
            val w = ceil(p.measureText(line.text)).toInt() + (p.textSize).toInt() + 2
            val layout = StaticLayout.Builder.obtain(line.text, 0, line.text.length, p, w)
                .setAlignment(Layout.Alignment.ALIGN_CENTER).setTextDirection(dir).setIncludePad(false).setMaxLines(1).build()
            canvas.save()
            canvas.translate(line.x - w / 2f + ox, line.baseline - layout.getLineBaseline(0) + oy)
            layout.draw(canvas)
            canvas.restore()
        }
    }

    private companion object {
        /** Letter size limits as fractions of the cover's width, and line pitch in ems. Measured on preview.jpg. */
        const val CAP = .24f
        const val FLOOR = .105f
        const val PITCH = 1.16f
    }
}

package com.hanisul.librarium.room

import android.graphics.Bitmap
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import com.hanisul.librarium.Sound
import com.hanisul.librarium.SoundBox
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import java.time.LocalTime
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/** The phone's clock, by which the window, the watches, the crow and the lamp's flicker go. Tests stop it. */
object RoomClock {
    var now: () -> LocalTime = LocalTime::now

    /** The room's small events come round every five minutes of the clock. */
    const val ROUND = 300f
    fun intoRound() = now().let { (it.toNanoOfDay() / 1e9).rem(ROUND.toDouble()).toFloat() }
    fun round() = now().toSecondOfDay() / ROUND.toInt()
}

// --- Sky ---

/** What is outside the window at a time of day. */
class Sky(time: LocalTime) {
    private val h = time.toSecondOfDay() / 3600f
    /** 0 by day, 1 in the night. */
    val night = maxOf(smooth(17.6f, 19.6f, h), 1 - smooth(4.6f, 6.4f, h))
    /** Red of the evening and pink of the morning. */
    val dusk = bump(h, 18.2f, 1.3f)
    val dawn = bump(h, 6.1f, 1.1f)
    /** 0..1 along the moon's way, from evening to morning. */
    private val moonWay = ((h - 18.5f).mod(24f) / 11.5f).coerceIn(0f, 1f)
    val moon = RoomGeometry.glass.let { Offset(it.left + it.width() * (.2f + .6f * moonWay), it.top + it.height() * (.52f - .24f * sin(PI.toFloat() * moonWay))) }

    /** The colour the daylight glass is steeped in. */
    val glass: Color = lerp(lerp(lerp(Color.White, Color(0xFFFFAE78), dusk), Color(0xFFFFC9BE), dawn), Color(0xFF2E416F), night)
    /** Light falling from the window into the room. */
    val light: Color = lerp(lerp(lerp(Color(0xFFFFE3B0), Color(0xFFFF9A55), dusk), Color(0xFFFFC2B0), dawn), Color(0xFF8FA9E6), night)
    val top: Color = lerp(lerp(lerp(Color(0xFF7FB0D6), Color(0xFF6B5C8C), dusk), Color(0xFF8FA0C8), dawn), Color(0xFF060B1E), night)
    val bottom: Color = lerp(lerp(lerp(Color(0xFFF6E3B8), Color(0xFFF08A45), dusk), Color(0xFFF7BFA2), dawn), Color(0xFF24345F), night)

    private companion object {
        fun smooth(a: Float, b: Float, x: Float) = ((x - a) / (b - a)).coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }
        fun bump(x: Float, at: Float, wide: Float) = (1 - ((x - at) / wide).pow(2)).coerceAtLeast(0f)
    }
}

private val stars = listOf(.12f to .30f, .22f to .52f, .33f to .16f, .41f to .38f, .58f to .10f, .66f to .47f, .74f to .27f, .86f to .40f, .9f to .6f, .3f to .68f, .52f to .6f, .8f to .74f)

fun DrawScope.drawMoon(at: Offset, r: Float, strength: Float) {
    drawCircle(Brush.radialGradient(listOf(Color(0xFFCFDCFF).copy(alpha = .55f * strength), Color(0xFF9DB6F2).copy(alpha = .2f * strength), Color.Transparent), at, r * 6), r * 6, at, blendMode = BlendMode.Plus)
    drawCircle(Brush.radialGradient(listOf(Color(0xFFFFFDF2), Color(0xFFF3EFD9), Color(0xFFD5D6CB)), at - Offset(r * .3f, r * .3f), r * 1.6f), r, at, alpha = strength)
    for ((x, y, s) in listOf(Triple(-.3f, -.2f, .24f), Triple(.25f, .3f, .18f), Triple(.3f, -.35f, .13f))) drawCircle(Color(0xFFB4B7B4), r * s, at + Offset(r * x, r * y), alpha = .45f * strength)
}

/** The open sky, seen between the leaves. */
fun DrawScope.drawSky(sky: Sky) {
    val r = RoomGeometry.glass
    drawRect(Brush.verticalGradient(listOf(sky.top, sky.bottom), r.top, r.bottom), Offset(r.left, r.top), Size(r.width(), r.height()))
    if (sky.night > 0f) {
        for ((x, y) in stars) drawCircle(Color(0xFFE9EEFF), .9f + (x * 10 % 1), Offset(r.left + r.width() * x, r.top + r.height() * y), alpha = .8f * sky.night)
        drawMoon(sky.moon, 15f, sky.night)
    }
}

/** Closed glass: painted by daylight, steeped in the colour of the hour, with the moon showing through at night. */
fun DrawScope.drawGlass(sky: Sky, room: ImageBitmap, glass: Path) = clipPath(glass) {
    // The piece of the picture is drawn again through a colour filter: a Multiply rectangle covers the glass on Android 9.
    val r = RoomGeometry.glass
    val at = IntOffset(r.left.toInt(), r.top.toInt())
    val size = IntSize(r.width().toInt() + 2, r.height().toInt() + 2)
    drawImage(room, at, size, at, size, colorFilter = ColorFilter.lighting(sky.glass, Color.Black))
    if (sky.night > 0f) {
        val at = sky.moon
        drawCircle(Brush.radialGradient(listOf(Color(0xFFDDE6FF).copy(alpha = .5f * sky.night), Color(0xFF8CA5E0).copy(alpha = .2f * sky.night), Color.Transparent), at, 105f), 105f, at, blendMode = BlendMode.Plus)
        drawCircle(Color(0xFFF4F3E4), 14f, at, alpha = .5f * sky.night)
    }
}

/** Night in the room around a lit lamp, and moonlight falling in from the window. [dark] is 1 when the lamp is out. */
fun DrawScope.drawHour(sky: Sky, dark: Float) {
    val n = sky.night
    if (n <= 0f) return
    val g = RoomGeometry
    val lamp = Offset(g.BULB_X, g.BULB_Y)
    drawRect(
        Brush.radialGradient(0f to Color.Transparent, .35f to Color(0xFF05060E).copy(alpha = .10f * n), 1f to Color(0xFF05060E).copy(alpha = .42f * n), center = lamp, radius = 1900f),
        Offset(-400f, -400f), Size(g.WIDTH + 800f, g.HEIGHT + 800f), alpha = 1 - dark,
    )
    val c = Offset(g.glass.centerX(), g.glass.centerY() + 20f)
    drawCircle(Brush.radialGradient(listOf(Color(0xFF7F9BE0).copy(alpha = .20f * n), Color.Transparent), c, 330f), 330f, c, blendMode = BlendMode.Plus)
    // The beam: widens as it falls across the bookcase.
    // Laid on in thin layers, each narrower, so it has no edge.
    val layers = 9
    for (i in 0 until layers) {
        val k = i / (layers - 1f)
        val beam = Path().apply {
            moveTo(g.glass.left + 62f * k, 300f); lineTo(g.glass.right - 62f * k, 260f)
            lineTo(1060f - 270f * k, 1500f + 130f * k); lineTo(330f + 300f * k, 1960f - 160f * k); close()
        }
        drawPath(beam, Brush.linearGradient(listOf(Color(0xFF9DB4EE).copy(alpha = (.05f + .10f * dark) * n * 1.3f / layers), Color.Transparent), Offset(190f, 300f), Offset(720f, 1700f)), blendMode = BlendMode.Plus)
    }
}

// --- Cigar smoke ---

/** One soft puff, drawn many times over. */
fun puff(): ImageBitmap {
    val n = 48
    val b = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
    val p = android.graphics.Paint().apply {
        shader = RadialGradient(n / 2f, n / 2f, n / 2f, intArrayOf(0xFFE4E6EC.toInt(), 0x9CDFE2EA.toInt(), 0x30DADEE8, 0x00DADEE8), floatArrayOf(0f, .35f, .7f, 1f), Shader.TileMode.CLAMP)
    }
    android.graphics.Canvas(b).drawRect(0f, 0f, n.toFloat(), n.toFloat(), p)
    return b.asImageBitmap()
}

private const val PUFFS = 46

/** Threads of smoke climbing very slowly from the ember; [t] in seconds. */
fun DrawScope.drawSmoke(puff: ImageBitmap, t: Float, strength: Float) {
    val g = RoomGeometry
    val glow = strength * (.75f + .25f * sin(t * .7f))
    drawCircle(Brush.radialGradient(listOf(Color(0xFFFF7A2E).copy(alpha = .55f * glow), Color.Transparent), Offset(g.EMBER_X, g.EMBER_Y), 13f), 13f, Offset(g.EMBER_X, g.EMBER_Y), blendMode = BlendMode.Plus)
    if (strength <= 0f) return
    for (thread in 0..2) {
        val own = thread * 2.1f
        for (i in 1..PUFFS) {
            val u = (i / PUFFS.toFloat()).pow(1.35f)
            // Bends travel upward at about nine picture pixels a second.
            val wide = 2f + 24f * u.pow(1.2f)
            val x = g.EMBER_X + 3f + wide * (.62f * sin(7.4f * u - t * .32f + own * .35f) + .38f * sin(13f * u - t * .47f + own)) - 14f * u * u * (thread - .4f)
            val y = g.EMBER_Y - 4f - 212f * u * (1 - .06f * thread)
            val r = 2.4f + (6f + 4.5f * thread) * u
            val fade = (u * 14f).coerceAtMost(1f) * (1 - u).pow(1.1f)
            val a = strength * fade * (if (thread == 0) .30f else .17f) * (.8f + .2f * sin(9f * u - t * .4f + own))
            if (a > .004f) drawPuff(puff, Offset(x, y), r, a)
        }
    }
}

/** Placed by a transform: whole-pixel placing would make slow smoke tremble. */
private fun DrawScope.drawPuff(image: ImageBitmap, at: Offset, r: Float, alpha: Float) =
    withTransform({ translate(at.x - r, at.y - r); scale(2 * r / image.width, 2 * r / image.height, Offset.Zero) }) { drawImage(image, alpha = alpha, filterQuality = FilterQuality.Low) }

// --- Watch hands ---

/**
 * A blued-steel spade hand of the Victorian pocket watches, pointing up from the middle of a dial of radius 1: a tapered
 * stem with a drop for a tail and a collar, and near its end a pierced spade drawn out to a fine point.
 */
private fun spade(length: Float, width: Float, spread: Float): Path {
    // Joining paths needs coordinates well above one, so it is drawn a thousand times larger and brought down at the end.
    val long = length * 1000
    val w = width * 1000
    val leaf = spread * 1000
    val foot = -long + leaf * 3.6f
    val stem = Path().apply {
        moveTo(-w, 0f); cubicTo(-w, 40f, -w * .8f, 60f, -w * 1.7f, 110f)
        cubicTo(-w * 1.7f, 150f, w * 1.7f, 150f, w * 1.7f, 110f); cubicTo(w * .8f, 60f, w, 40f, w, 0f)
        lineTo(w * .55f, foot - leaf * .5f); lineTo(-w * .55f, foot - leaf * .5f); close()
    }
    val collar = Path().apply { addOval(Rect(-w * 1.9f, foot + leaf * .25f, w * 1.9f, foot + leaf * .75f)) }
    val blade = Path().apply {
        moveTo(0f, foot - leaf * .12f)
        cubicTo(-leaf * .4f, foot + leaf * .34f, -leaf * 1.25f, foot + leaf * .1f, -leaf, foot - leaf * .7f)
        cubicTo(-leaf * .8f, foot - leaf * 1.5f, -w * .7f, foot - leaf * 1.7f, 0f, -long)
        cubicTo(w * .7f, foot - leaf * 1.7f, leaf * .8f, foot - leaf * 1.5f, leaf, foot - leaf * .7f)
        cubicTo(leaf * 1.25f, foot + leaf * .1f, leaf * .4f, foot + leaf * .34f, 0f, foot - leaf * .12f)
        close()
    }
    // Two pierced eyes either side of the stem.
    val eyes = Path().apply { for (s in listOf(-1f, 1f)) addOval(Rect(Offset(s * leaf * .5f, foot - leaf * .5f), leaf * .24f)) }
    return (stem + collar + blade - eyes).apply { transform(Matrix().apply { scale(.001f, .001f) }) }
}

private val hourHand = spade(.45f, .021f, .075f)
private val minuteHand = spade(.63f, .016f, .052f)
private val secondHand = Path().apply {
    fillType = PathFillType.EvenOdd
    moveTo(-.007f, .08f); lineTo(-.0025f, -.68f); lineTo(.0025f, -.68f); lineTo(.007f, .08f); close()
    addOval(Rect(Offset(0f, .118f), .04f))
    addOval(Rect(Offset(0f, .118f), .023f))
}

/** Hour, minute and second hands on a dial seen at a slant: an ellipse with twelve o'clock turned [turn] degrees. [bold] thickens them where they are tiny. */
fun DrawScope.drawHands(center: Offset, rx: Float, ry: Float, turn: Float, time: LocalTime, beats: Int, alpha: Float = 1f, bold: Boolean = false) {
    val seconds = time.toNanoOfDay() / 1e9
    val beat = kotlin.math.floor(seconds * beats) / beats
    val steel = Brush.verticalGradient(listOf(Color(0xFF3B5488), Color(0xFF16213F), Color(0xFF2C4274)), -.7f, .15f)
    fun hand(path: Path, turns: Double, brush: Brush) {
        for (shade in listOf(true, false)) withTransform({
            translate(center.x + if (shade) rx * .012f else 0f, center.y + if (shade) ry * .035f else 0f)
            scale(rx, ry, Offset.Zero)
            rotate((turns * 360 % 360).toFloat() + turn, Offset.Zero)
        }) {
            if (shade) drawPath(path, Color.Black, alpha = .22f * alpha) else drawPath(path, brush, alpha = alpha)
            if (bold && !shade) drawPath(path, Color(0xFF1B2747), alpha = alpha, style = Stroke(.035f))
        }
    }
    hand(hourHand, seconds / 43200, steel)
    hand(minuteHand, seconds / 3600, steel)
    hand(secondHand, beat / 60, SolidColor(Color(0xFF6E3A1C)))
    withTransform({ translate(center.x, center.y); scale(rx, ry, Offset.Zero) }) {
        drawCircle(Brush.radialGradient(listOf(Color(0xFFF1D592), Color(0xFFA67C36), Color(0xFF54390F)), Offset(-.012f, -.014f), .045f), .036f, Offset.Zero, alpha = alpha)
    }
}

// --- The crow ---

/** Comes to the window for a while at the start of every round, and flees when the window opens. */
class Crow {
    /** 0 away, 1 on the sill. */
    val near = Animatable(0f)
    var leaving by mutableStateOf(false)
    private var last = -1

    /** Stays while [open] is false; suspends until it has gone. */
    suspend fun visit(sounds: SoundBox, untilOpen: suspend () -> Unit) {
        val into = RoomClock.intoRound()
        if (into > STAY || last == RoomClock.round()) return
        leaving = false
        if (into < 4f) {
            near.snapTo(0f)
            near.animateTo(1f, tween(1500, easing = FastOutSlowInEasing))
            sounds.play(Sound.CROW, .55f)
        } else near.snapTo(1f)
        val frightened = kotlinx.coroutines.withTimeoutOrNull(((STAY - into) * 1000).toLong().coerceAtLeast(1)) { untilOpen(); true } ?: false
        last = RoomClock.round()
        sounds.play(Sound.WINGS, if (frightened) 1f else .3f)
        leaving = true
        near.animateTo(0f, tween(if (frightened) 900 else 1500, easing = LinearEasing))
    }

    companion object { const val STAY = 45f }
}

private val feather = Color(0xFF0B0C12)
private val sheen = Color(0xFF4A5A86)

private val perched = Path().apply {
    moveTo(-9f, -56f)
    cubicTo(4f, -54f, 17f, -40f, 24f, -22f)
    lineTo(45f, 6f); lineTo(38f, 9f); lineTo(34f, 6f); lineTo(30f, 8f)
    lineTo(15f, -9f)
    cubicTo(6f, -2f, -8f, -4f, -15f, -15f)
    cubicTo(-22f, -27f, -25f, -40f, -24f, -53f)
    close()
}
private val foldedWing = Path().apply { moveTo(-8f, -44f); cubicTo(6f, -44f, 20f, -28f, 36f, 0f); cubicTo(18f, -8f, 0f, -14f, -8f, -44f); close() }
private val crowHead = Path().apply {
    moveTo(-7f, -52f)
    cubicTo(-5f, -66f, -14f, -72f, -21f, -70f)
    cubicTo(-28f, -68f, -30f, -62f, -30f, -61f)
    lineTo(-43f, -54f)
    cubicTo(-37f, -54f, -31f, -54f, -27f, -53f)
    cubicTo(-26f, -46f, -18f, -42f, -7f, -52f)
    close()
}

/** [t] in seconds moves its head about while it sits. Clipped to the glass: it is outside. */
fun DrawScope.drawCrow(near: Float, leaving: Boolean, t: Float, sky: Sky, glass: Path) {
    if (near <= 0f) return
    val r = RoomGeometry.glass
    val sill = Offset(r.centerX() + 34f, r.bottom - 4f)
    clipPath(glass) {
        if (near >= 1f) {
            withTransform({ translate(sill.x, sill.y) }) {
                val breath = .4f * sin(t * 1.6f)
                for ((x, foot) in listOf(-3f to -5f, 6f to 5f)) {
                    drawLine(feather, Offset(x, -10f), Offset(foot, 0f), 2f)
                    drawLine(feather, Offset(foot - 6f, 1f), Offset(foot + 4f, 1f), 1.8f, StrokeCap.Round)
                }
                withTransform({ translate(0f, breath) }) {
                    drawPath(perched, feather)
                    drawPath(foldedWing, sheen, alpha = .22f)
                    drawPath(perched, sky.light, alpha = .22f, style = Stroke(1.1f))
                    // Quick turns between long looks, as birds do.
                    val look = listOf(0f, -9f, 5f, 14f, -4f, 0f, 9f, -12f)
                    val k = t / 2.3f
                    val i = k.toInt()
                    val turn = (k - i).let { (it * 9f).coerceAtMost(1f) }
                    rotate(look[i % 8] * (1 - turn) + look[(i + 1) % 8] * turn, Offset(-16f, -52f)) {
                        drawPath(crowHead, feather)
                        drawPath(crowHead, sky.light, alpha = .20f, style = Stroke(1f))
                        if (t % 5.3f > .16f) { drawCircle(Color(0xFFC9D2E6), 1.7f, Offset(-20f, -62f)); drawCircle(Color.Black, .9f, Offset(-20.4f, -62f)) }
                    }
                }
            }
        } else {
            // On the wing: comes in from the right, leaves to the upper left.
            val far = 1 - near
            val at = if (leaving) Offset(sill.x - 150f * far, sill.y - 34f - 190f * far * (2 - far) * .7f) else Offset(sill.x + 120f * far, sill.y - 34f - 110f * far)
            val size = 1f - .32f * far
            val flap = sin(near * if (leaving) 34f else 40f)
            withTransform({ translate(at.x, at.y); scale(size, size, Offset.Zero); rotate(if (leaving) 16f else -8f, Offset.Zero) }) {
                val body = Path().apply {
                    moveTo(-34f, 0f); cubicTo(-26f, -10f, -8f, -11f, 10f, -5f); lineTo(38f, -3f); lineTo(36f, 6f); lineTo(12f, 6f); cubicTo(-6f, 11f, -22f, 8f, -27f, 3f); close()
                }
                fun wing(reach: Float, back: Float) = Path().apply {
                    moveTo(-12f, -4f); cubicTo(-10f, reach * .5f, 0f + back, reach * .85f, 14f + back, reach); lineTo(13f + back, reach * .72f); lineTo(22f + back, reach * .66f); lineTo(17f + back, reach * .42f); lineTo(14f, -2f); close()
                }
                drawPath(wing(-52f * flap - 6f, 10f), lerp(feather, sheen, .35f))
                drawPath(body, feather)
                drawPath(wing(-58f * flap, 0f), feather)
            }
        }
    }
}

/** The post between two threes, with its brass edges, that travels with a sliding shelf. */
fun DrawScope.drawPost(x: Float, top: Float, base: Float) {
    val w = 46f
    drawRect(Brush.horizontalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .55f)), x - w, x - w / 2), Offset(x - w, top), Size(w / 2, base - top))
    drawRect(Brush.horizontalGradient(listOf(Color.Black.copy(alpha = .55f), Color.Transparent), x + w / 2, x + w), Offset(x + w / 2, top), Size(w / 2, base - top))
    drawRect(
        Brush.horizontalGradient(0f to Color(0xFF1E0D06), .12f to Color(0xFF5A2E18), .3f to Color(0xFF3A1B0D), .5f to Color(0xFF6B3A20), .7f to Color(0xFF3A1B0D), .88f to Color(0xFF52290F), 1f to Color(0xFF170A04), startX = x - w / 2, endX = x + w / 2),
        Offset(x - w / 2, top), Size(w, base - top),
    )
    for (side in listOf(-1f, 1f)) drawRect(Brush.verticalGradient(listOf(Color(0xFF5E4418), Color(0xFFC9A057), Color(0xFF6E4F1E)), top, base), Offset(x + side * (w / 2 - 5f) - 1.2f, top), Size(2.4f, base - top))
    for (y in listOf(top + 26f, base - 26f)) {
        drawCircle(Brush.radialGradient(listOf(Color(0xFFF1D592), Color(0xFF9A7230), Color(0xFF3E2A0E)), Offset(x - 2f, y - 2f), 8f), 6f, Offset(x, y))
    }
}

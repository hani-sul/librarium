package com.hanisul.librarium.room

import android.graphics.Matrix
import android.graphics.RectF
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.toMutableStateList
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import com.hanisul.librarium.AppModel
import com.hanisul.librarium.R
import com.hanisul.librarium.Sheet
import com.hanisul.librarium.Sound
import com.hanisul.librarium.data.Book
import com.hanisul.librarium.data.PER_PAGE
import com.hanisul.librarium.data.PER_SHELF
import com.hanisul.librarium.data.SHELVES
import com.hanisul.librarium.data.Settings
import com.hanisul.librarium.data.pageOf
import com.hanisul.librarium.data.pagesOn
import com.hanisul.librarium.data.shelfOf
import com.hanisul.librarium.fromWindow
import com.hanisul.librarium.reader.pageColor
import com.hanisul.librarium.ui.Amiri
import com.hanisul.librarium.ui.WoodDark
import java.util.Locale
import kotlin.math.floor
import kotlin.math.hypot
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.unit.IntOffset
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val SHELF_LIGHT = .86f
private const val DIM = .63f

@Composable
fun RoomScreen(model: AppModel, books: List<Book>, loaded: Boolean, settings: Settings, covered: Boolean) {
    // The room is a picture: its left is always left, whatever the language.
    val textDirection = LocalLayoutDirection.current
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val fit = remember(constraints.maxWidth, constraints.maxHeight) { RoomFit(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat()) }
            Room(model, books, loaded, settings, fit, covered, textDirection)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Room(model: AppModel, books: List<Book>, loaded: Boolean, settings: Settings, fit: RoomFit, covered: Boolean, textDirection: LayoutDirection) {
    val g = RoomGeometry
    val context = LocalContext.current
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val art = model.app.art
    val sounds = model.app.sounds
    val bookWidth = (g.BOOK_W * fit.scale).roundToInt()
    val pictures by produceState<RoomPictures?>(null, bookWidth) { value = withContext(Dispatchers.Default) { RoomPictures(context, art, bookWidth) } }

    // --- Shelves: each slides on its own ---
    val count by rememberUpdatedState(books.size)
    fun last(shelf: Int) = pagesOn(shelf, count) - 1
    val pages = rememberSaveable(saver = listSaver({ it.toList() }, { it.toMutableStateList() })) { mutableStateListOf(0, 0, 0, 0) }
    val slides = remember { List(SHELVES) { Animatable(pages[it].toFloat()) } }
    val jolts = remember { List(SHELVES) { Animatable(0f) } }
    val moves = remember { arrayOfNulls<Job>(SHELVES) }
    // The parts of a shelf go round: past the last comes the first again, so a pull either way brings more books.
    // [slides] and [homes] count on without end meanwhile, and return to the plain number when the shelf rests.
    val homes = remember { pages.toIntArray() }
    fun moveTo(shelf: Int, to: Int) {
        homes[shelf] = to
        pages[shelf] = to.mod(last(shelf) + 1)
        moves[shelf]?.cancel()
        moves[shelf] = scope.launch {
            val slide = slides[shelf]
            val way = abs(slide.value - to)
            if (way >= .002f) slide.animateTo(to.toFloat(), shelfSettle)
            homes[shelf] = pages[shelf]
            slide.snapTo(pages[shelf].toFloat())
            if (way < .002f) return@launch
            // Home against its frame: a knock, and the books rock once or twice.
            val force = (way * 1.6f).coerceIn(.12f, 1f)
            sounds.play(Sound.SHELF_STOP, force)
            if (way > .3f) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            jolts[shelf].snapTo(force)
            jolts[shelf].animateTo(0f, tween(700, easing = LinearEasing))
        }
    }
    /** Brings part [target] by the shorter way. */
    fun turn(shelf: Int, target: Int) {
        val parts = last(shelf) + 1
        val ahead = (target.coerceIn(0, parts - 1) - homes[shelf]).mod(parts)
        moveTo(shelf, homes[shelf] + if (ahead * 2 > parts) ahead - parts else ahead)
    }
    LaunchedEffect(books.size) { for (s in 0 until SHELVES) if (pages[s] > last(s) || homes[s] !in 0..last(s)) { slides[s].stop(); slides[s].snapTo(pages[s].toFloat()); homes[s] = pages[s]; moveTo(s, minOf(pages[s], last(s))) } }
    // Wood rubs on wood for exactly as long as a shelf travels, louder the faster it goes.
    val travelling by remember { derivedStateOf { slides.any { it.isRunning } } }
    LaunchedEffect(travelling) {
        if (!travelling) return@LaunchedEffect
        val rub = sounds.loop(Sound.SHELF_MOVE)
        try {
            var loud = 0f
            while (true) {
                withFrameNanos { }
                val speed = slides.maxOf { abs(it.velocity) }
                loud += ((speed / 1.1f).coerceIn(0f, 1f).pow(.55f) - loud) * .22f
                rub.set(loud, .82f + .3f * (speed / 2f).coerceAtMost(1f))
            }
        } finally { rub.stop() }
    }

    val textures = remember(bookWidth) { mutableStateMapOf<String, ImageBitmap>() }
    fun texture(book: Book) = "${book.id}|${book.cover}|${book.title}"
    fun away(index: Int) = shelfOf(index).let { s -> (pageOf(index) - pages[s]).mod(last(s) + 1).let { minOf(it, last(s) + 1 - it) } }
    LaunchedEffect(books, pages.toList(), bookWidth) {
        val near = books.withIndex().filter { away(it.index) <= 1 }.sortedBy { away(it.index) }.map { it.value }
        val keep = near.map(::texture).toSet()
        coroutineScope {
            for (book in near) if (texture(book) !in textures) launch {
                textures[texture(book)] = withContext(Dispatchers.Default) { art.render(book.title, book.cover, bookWidth, false, SHELF_LIGHT).asImageBitmap() }
            }
        }
        textures.keys.filter { it !in keep }.forEach { textures.remove(it) }
    }
    // The room is first shown with its books already on the shelves.
    var revealed by remember { mutableStateOf(false) }
    if (!revealed && loaded && pictures != null && books.filterIndexed { i, _ -> away(i) == 0 }.all { texture(it) in textures }) SideEffect { revealed = true }

    // Newly added books drop into place, one after another.
    val drops = remember { mutableStateMapOf<String, Animatable<Float, AnimationVector1D>>() }
    LaunchedEffect(model.dropping.toList(), books, model.sheet) {
        val waiting = model.dropping.toList()
        if (waiting.isEmpty() || model.sheet != null || !books.map { it.id }.containsAll(waiting)) return@LaunchedEffect
        // Every shelf that gets a book first slides to where the book goes.
        val targets = books.indices.filter { books[it].id in waiting }.groupBy(::shelfOf).mapValues { pageOf(it.value.first()) }.filter { (s, p) -> pages[s] != p }
        targets.forEach { (s, p) -> turn(s, p) }
        if (targets.isNotEmpty()) delay(900)
        coroutineScope {
            books.filter { it.id in waiting }.forEachIndexed { i, book ->
                val fall = Animatable(1f)
                drops[book.id] = fall
                launch {
                    delay(i.coerceAtMost(11) * 110L)
                    // Falls once it is painted; books on a hidden part of a shelf aren't waited for.
                    if (away(books.indexOf(book)) == 0) snapshotFlow { texture(book) in textures }.first { it }
                    fall.animateTo(0f, spring(dampingRatio = .62f, stiffness = 130f))
                }
            }
        }
        model.dropping.removeAll(waiting)
        drops.clear()
    }

    val glow = remember { Animatable(0f) }
    LaunchedEffect(model.highlighted) {
        val i = books.indexOfFirst { it.id == model.highlighted }
        if (i >= 0) {
            glow.snapTo(0f)
            if (away(i) != 0) { turn(shelfOf(i), pageOf(i)); delay(700) }
            glow.animateTo(1f, tween(600))
        }
    }

    // --- Book brought closer ---
    var zoomed by remember { mutableStateOf<Book?>(null) }
    var zoomImage by remember { mutableStateOf<ImageBitmap?>(null) }
    var zoomSlot by remember { mutableStateOf(RectF()) }
    val zoom = remember { Animatable(0f) }
    val opening = remember { Animatable(0f) }
    var busy by remember { mutableStateOf<Job?>(null) }
    val zoomWidth = (fit.width * g.ZOOM_WIDTH).coerceAtMost(fit.height * .62f * g.BOOK_W / g.BOOK_H).roundToInt()

    fun bringCloser(book: Book, slot: Int) {
        if (busy?.isActive == true || zoomed != null) return
        busy = scope.launch {
            zoomImage = withContext(Dispatchers.Default) { art.render(book.title, book.cover, zoomWidth, true).asImageBitmap() }
            zoomSlot = fit.rect(g.slot(slot))
            zoomed = book
            model.highlighted = null
            zoom.animateTo(1f, tween(450, easing = FastOutSlowInEasing))
        }
    }
    fun putBack() {
        if (opening.value > 0f) return
        busy?.cancel()
        busy = scope.launch {
            zoom.animateTo(0f, tween(380, easing = FastOutSlowInEasing))
            zoomed = null
            zoomImage = null
        }
    }
    fun openBook(book: Book) {
        if (opening.value > 0f || zoom.value < .98f) return
        sounds.play(Sound.COVER)
        busy = scope.launch {
            opening.animateTo(1f, tween(620, easing = LinearEasing))
            model.open(book.id)
        }
    }
    val reading by rememberUpdatedState(covered)
    LaunchedEffect(covered) {
        // The reader is up: put everything back on the shelf behind it.
        if (reading) { delay(350); zoomed = null; zoomImage = null; zoom.snapTo(0f); opening.snapTo(0f) }
    }
    BackHandler(enabled = zoomed != null && !covered) { putBack() }

    // --- Things in the room ---
    val night by animateFloatAsState(if (settings.night) 1f else 0f, tween(1100), label = "night")
    // Moving things rest while the room can't be seen.
    val alive = !covered && LocalLifecycleOwner.current.lifecycle.currentStateAsState().value.isAtLeast(Lifecycle.State.RESUMED)
    var sky by remember { mutableStateOf(Sky(RoomClock.now())) }
    var time by remember { mutableStateOf(RoomClock.now()) }
    var drift by remember { mutableFloatStateOf(40f) }
    LaunchedEffect(alive) {
        while (alive) {
            sky = Sky(RoomClock.now())
            repeat(20) { time = RoomClock.now(); delay(1000 - time.nano / 1_000_000L) }
        }
    }
    LaunchedEffect(alive) { while (alive) { delay(100); drift += .1f } }
    // Old electricity: the lamp blinks twice, once in every round.
    val flicker = remember { Animatable(0f) }
    val lit by rememberUpdatedState(!settings.night)
    LaunchedEffect(alive) {
        while (alive) {
            delay(((FLICKER_AT - RoomClock.intoRound()).mod(RoomClock.ROUND) * 1000).toLong() + 1)
            if (lit) for ((to, ms) in FLICKER) flicker.animateTo(to, tween(ms, easing = LinearEasing))
            delay(2000)
        }
    }
    val puff = remember { puff() }
    val burning = remember { Animatable(1f) }
    val sheet = model.sheet
    val windowOpen = remember { Animatable(0f) }
    val keepOpen = sheet.fromWindow || (sheet as? Sheet.Busy)?.text == R.string.busy_reading
    var windowPressed by remember { mutableStateOf(false) }
    LaunchedEffect(keepOpen, windowPressed) {
        if (!keepOpen && !windowPressed && windowOpen.value > .2f && alive) sounds.play(Sound.WINDOW_CLOSE)
        windowOpen.animateTo(if (keepOpen || windowPressed) 1f else 0f, tween(620, easing = FastOutSlowInEasing))
    }
    val gear = remember { Animatable(0f) }
    val shake = remember { Animatable(0f) }
    val crow = remember { Crow() }
    val opened by rememberUpdatedState(keepOpen || windowPressed)
    LaunchedEffect(alive) {
        while (alive) {
            if (!opened) crow.visit(sounds) { snapshotFlow { opened }.first { it } }
            delay(1000)
        }
    }
    // The watch comes to the eye with its ticking in the ear, which fades as it arrives.
    val watch = remember { Animatable(0f) }
    LaunchedEffect(sheet is Sheet.Watch) {
        if (sheet !is Sheet.Watch) { watch.animateTo(0f, tween(420, easing = FastOutSlowInEasing)); return@LaunchedEffect }
        val ticking = sounds.loop(Sound.TICK, .5f)
        try {
            watch.animateTo(1f, tween(1500, easing = FastOutSlowInEasing)) { ticking.set((.5f + value).coerceAtMost(1f) * ((1 - value) / .3f).coerceIn(0f, 1f)) }
        } finally { ticking.stop() }
    }
    val watchOpen = watch.value
    val hintWindow = remember { Animatable(0f) }
    val hintStatue = remember { Animatable(0f) }
    LaunchedEffect(model.ready, settings.hinted, revealed) {
        if (!model.ready || settings.hinted || !revealed) return@LaunchedEffect
        delay(900)
        for (hint in listOf(hintWindow, hintStatue)) {
            hint.animateTo(1f, tween(600))
            hint.animateTo(0f, tween(800))
        }
        model.update { it.copy(hinted = true) }
    }

    fun pressWindow() {
        if (windowPressed) return
        sounds.play(Sound.WINDOW)
        windowPressed = true
        scope.launch {
            delay(420)
            model.sheet = Sheet.Window
            windowPressed = false
        }
    }
    fun pressStatue() {
        if (gear.isRunning) return
        sounds.play(Sound.GEAR)
        scope.launch {
            launch { gear.animateTo(gear.value + 180f, tween(850, easing = FastOutSlowInEasing)); gear.snapTo(gear.value % 360f) }
            delay(520)
            model.sheet = Sheet.Settings
        }
    }
    fun pressNotebook() {
        val book = model.lastRead()
        if (book != null) {
            sounds.play(Sound.COVER)
            model.open(book.id)
        } else {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            scope.launch { shake.snapTo(1f); shake.animateTo(0f, tween(420, easing = LinearEasing)) }
        }
    }

    fun pressCigar() {
        if (burning.value < 1f) return
        sounds.play(Sound.ASH)
        scope.launch {
            // A last thick puff while it is pressed out.
            burning.animateTo(1.8f, tween(350))
            burning.animateTo(0f, tween(800))
            model.sheet = Sheet.EmptyShelves
            snapshotFlow { model.sheet }.first { it == null }
            burning.animateTo(1f, tween(2500))
        }
    }
    val face = fit.rect(g.plaqueFace)
    val plaque by produceState<ImageBitmap?>(null, settings.plaque, face.width()) {
        value = withContext(Dispatchers.Default) { art.plaque(settings.plaque, face.width().roundToInt(), face.height().roundToInt())?.asImageBitmap() }
    }

    // --- Drawing ---
    val glassPath = remember { g.glassPath().asComposePath() }
    Canvas(Modifier.fillMaxSize()) {
        drawRect(Brush.verticalGradient(listOf(Color(0xFF2B160C), Color(0xFF3A1E10), Color(0xFF241209), WoodDark)))
    }
    val shown = pictures?.takeIf { revealed } ?: return
    Box(
        Modifier.fillMaxSize().graphicsLayer {
            val z = zoom.value
            if (z > .02f && Build.VERSION.SDK_INT >= 31) {
                val r = 9f * fit.scale * z
                renderEffect = BlurEffect(r, r, TileMode.Clamp)
            }
        },
    ) {
        Canvas(Modifier.fillMaxSize()) { translate(fit.dx, fit.dy) {
            scale(fit.scale, Offset.Zero) {
                drawImage(shown.room, dstSize = IntSize(g.WIDTH.toInt(), g.HEIGHT.toInt()), filterQuality = FilterQuality.Medium)

                // Books slide between the back of the case and the decorative books in front.
                for (shelf in 0 until SHELVES) {
                    val slide = slides[shelf]
                    val at = slide.value
                    val base = g.shelves[shelf].base
                    // Tops lag behind a pushed shelf, then swing forward when it stops.
                    val jolt = jolts[shelf].value
                    val lean = (-slide.velocity * 2.4f).coerceIn(-5f, 5f) + 2.6f * jolt * jolt * sin(jolt * 19f)
                    val shiver = if (slide.isRunning) .9f * sin(at * 150f) * (abs(slide.velocity)).coerceAtMost(1f) else 0f
                    clipRect(g.bookcase.left, base - 325f, g.bookcase.right, base + 4f) {
                        val parts = pagesOn(shelf, books.size)
                        val first = floor(at).toInt()
                        for (v in if (parts == 1) 0..0 else first..first + 1) {
                            val p = v.mod(parts)
                            val shift = -(v - at) * g.PAGE_STEP
                            if (parts > 1 && v == first && at != v.toFloat()) drawPost(g.shelves[shelf].centers[1] + shift - g.PAGE_STEP / 2, base - 300f, base)
                            if (abs(shift) >= g.PAGE_STEP) continue
                            for (i in p * PER_PAGE + shelf * PER_SHELF until minOf(p * PER_PAGE + (shelf + 1) * PER_SHELF, books.size)) {
                                val book = books[i]
                                if (book.id == zoomed?.id) continue
                                val drop = drops[book.id]?.value
                                if (drop == null && book.id in model.dropping) continue
                                val image = textures[texture(book)] ?: continue
                                val lit = if (book.id == model.highlighted) glow.value else 0f
                                drawShelved(shown, image, g.slot(i % PER_PAGE), shift, shiver, lean, drop ?: 0f, lit, fit.scale)
                            }
                        }
                    }
                }
                drawPiece(shown.fronts)

                if (shake.value > 0f) {
                    val s = shake.value
                    translate(sin(s * 38f) * 3.2f * s, 0f) { rotate(sin(s * 38f) * .5f * s, Offset(782f, 2215f)) { drawPiece(shown.notebook) } }
                }
                if (gear.value != 0f) rotate(gear.value, Offset(g.GEAR_X, g.GEAR_Y)) { drawPiece(shown.gear) }
                plaque?.let { translate(g.plaqueFace.left, g.plaqueFace.top) { scale(1 / fit.scale, 1 / fit.scale, Offset.Zero) { drawImage(it) } } }
                if (windowOpen.value <= 0f) drawGlass(sky, shown.room, glassPath)
                drawWindow(shown, sky, glassPath, windowOpen.value)
                drawHour(sky, night)
                drawNight(maxOf(night, flicker.value), sky)
                drawGlow(Offset(187f, 310f), 260f, hintWindow.value * .75f)
                drawGlow(Offset(972f, 320f), 230f, hintStatue.value * .6f)
                drawGlow(Offset(187f, 320f), 420f, windowOpen.value * .30f * (1 - .85f * sky.night), sky.light)
            }
        } }
        // What never stops moving is drawn apart, so the whole room isn't painted again for it.
        Ambient(fit, RectF(195f, 1975f, 375f, 2225f)) { drawSmoke(puff, drift, burning.value * (1 - .45f * night)) }
        Ambient(fit, g.watch) { drawHands(Offset(g.watchDial.centerX(), g.watchDial.centerY() - 1f), g.watchDial.width() / 2 * .86f, g.watchDial.height() / 2 * .86f, g.WATCH_TURN, time, 1, 1 - .55f * night, bold = true) }
        Ambient(fit, g.glass) { drawCrow(crow.near.value, crow.leaving, drift, sky, glassPath) }
    }
    Canvas(Modifier.fillMaxSize()) { drawRect(Color.Black, alpha = maxOf(DIM * zoom.value, .55f * watchOpen)) }

    // --- Pressing ---
    val quiet = zoomed != null || sheet != null || covered
    if (!quiet) {
        val min = with(density) { 48.dp.toPx() }
        Thing(fit.touch(g.window, min), stringResource(R.string.a11y_window), onClick = ::pressWindow)
        Thing(fit.touch(g.statue, min), stringResource(R.string.a11y_statue), onClick = ::pressStatue)
        Thing(fit.touch(g.lamp, min), stringResource(R.string.a11y_lamp), stringResource(if (settings.night) R.string.a11y_off else R.string.a11y_on)) {
            sounds.play(if (settings.night) Sound.LAMP_ON else Sound.LAMP_OFF)
            model.update { it.copy(night = !it.night) }
        }
        Thing(fit.touch(g.notebook, min), stringResource(R.string.a11y_notebook), onClick = ::pressNotebook)
        Thing(fit.touch(g.watch, min), stringResource(R.string.a11y_watch)) { model.refreshDay(); model.sheet = Sheet.Watch }

        Thing(fit.touch(g.cigar, min), stringResource(R.string.a11y_cigar), onClick = ::pressCigar)
        val named = if (settings.plaque.isEmpty()) stringResource(R.string.a11y_plaque) else stringResource(R.string.a11y_plaque_named, settings.plaque)
        Box(
            Modifier.place(fit.touch(g.plaque, min)).combinedClickable(
                remember { MutableInteractionSource() }, null, onLongClickLabel = stringResource(R.string.a11y_write),
                onLongClick = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); model.sheet = Sheet.Plaque }, onClick = {},
            ).semantics { contentDescription = named },
        )

        val step = g.PAGE_STEP * fit.scale
        val next = stringResource(R.string.a11y_next)
        val prev = stringResource(R.string.a11y_prev)
        val sliding = List(SHELVES) { shelf ->
            var pull by remember { mutableFloatStateOf(0f) }
            val drag = rememberDraggableState { delta ->
                pull += delta / step
                // A shelf with nothing more to show resists.
                val free = if (last(shelf) == 0) 0f else pull.coerceIn(-1f, 1f)
                val over = pull - free
                val target = homes[shelf] + free + over / (1 + 5 * abs(over)) * .3f
                // Follows the finger with a little lag, as something heavy would.
                moves[shelf]?.cancel()
                moves[shelf] = scope.launch { slides[shelf].animateTo(target, spring(dampingRatio = 1f, stiffness = 420f)) }
            }
            Modifier.draggable(
                drag, Orientation.Horizontal,
                onDragStarted = { pull = slides[shelf].value - homes[shelf]; model.highlighted = null },
                onDragStopped = { velocity ->
                    val v = velocity / step
                    val by = when {
                        v > .9f && pull > .02f || pull > .22f && v > -.4f -> 1
                        v < -.9f && pull < -.02f || pull < -.22f && v < .4f -> -1
                        else -> 0
                    }
                    if (last(shelf) > 0) moveTo(shelf, homes[shelf] + by)
                    else {
                        if (by != 0) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        moveTo(shelf, 0)
                    }
                },
            )
        }
        for (shelf in 0 until SHELVES) {
            val page = pages[shelf]
            val name = stringResource(R.string.a11y_shelves, shelf + 1, page + 1, last(shelf) + 1)
            Box(
                Modifier.place(fit.rect(g.shelfArea(shelf)))
                    .semantics {
                        contentDescription = name
                        customActions = listOfNotNull(
                            if (last(shelf) > 0) CustomAccessibilityAction(next) { moveTo(shelf, homes[shelf] + 1); true } else null,
                            if (last(shelf) > 0) CustomAccessibilityAction(prev) { moveTo(shelf, homes[shelf] - 1); true } else null,
                        )
                    }
                    .then(sliding[shelf]),
            )
        }
        for (i in books.indices.filter { away(it) == 0 }) key(books[i].id) {
            val book = books[i]
            val slot = i % PER_PAGE
            val box = RectF(g.slot(slot)).apply { inset(-(g.BOOK_TOUCH_W - g.BOOK_W) / 2, 0f) }
            val name = stringResource(R.string.a11y_book, book.title)
            Box(
                Modifier.place(fit.touch(box, min)).then(sliding[shelfOf(i)]).combinedClickable(
                    remember { MutableInteractionSource() }, null, role = Role.Button,
                    onClickLabel = stringResource(R.string.a11y_zoom), onLongClickLabel = stringResource(R.string.a11y_book_options),
                    onLongClick = { model.highlighted = null; model.sheet = Sheet.BookMenu(book.id) },
                    onClick = { bringCloser(book, slot) },
                ).semantics { contentDescription = name },
            )
        }
    }

    zoomed?.let { book ->
        zoomImage?.let { image ->
            CloseBook(book, image, textures[texture(book)], zoomSlot, fit, zoom, opening, settings.night, if (covered) null else ::putBack) { openBook(book) }
        }
    }
    if (watchOpen > 0f) WatchOverlay(model, shown, fit, watchOpen, textDirection)
}

/** Heavy oak on dry runners: no overshoot, and it takes its time. */
private val shelfSettle = spring(dampingRatio = 1f, stiffness = 42f, visibilityThreshold = .003f)

/** Seconds into every round at which the lamp blinks, and the blinks: how dark, and in how many milliseconds. */
private const val FLICKER_AT = 150f
private val FLICKER = listOf(.8f to 45, .1f to 70, .1f to 60, .95f to 45, .3f to 60, 0f to 260)

/** A small part of the picture that is painted again and again. [at] is in the picture's coordinates, and so is what [draw] draws. */
@Composable
private fun Ambient(fit: RoomFit, at: RectF, draw: DrawScope.() -> Unit) = Canvas(Modifier.place(fit.rect(at)).graphicsLayer()) {
    clipRect { scale(fit.scale, Offset.Zero) { translate(-at.left, -at.top) { draw() } } }
}

/** Puts the element exactly at [r], in pixels of the screen. */
private fun Modifier.place(r: RectF) = layout { measurable, _ ->
    val p = measurable.measure(Constraints.fixed(r.width().roundToInt(), r.height().roundToInt()))
    layout(p.width, p.height) { p.place(r.left.roundToInt(), r.top.roundToInt()) }
}

@Composable
private fun Thing(r: RectF, name: String, state: String? = null, onClick: () -> Unit) = Box(
    Modifier.place(r).clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClick = onClick)
        .semantics { contentDescription = name; if (state != null) stateDescription = state },
)

// --- Drawing, all in room.png coordinates ---

private fun DrawScope.drawPiece(p: Piece) = translate(p.at.left, p.at.top) { drawImage(p.image, filterQuality = FilterQuality.Medium) }

private fun DrawScope.drawShelved(pictures: RoomPictures, image: ImageBitmap, slot: RectF, shift: Float, shiver: Float, lean: Float, drop: Float, lit: Float, roomScale: Float) {
    val lift = -drop * 100f
    val grow = 1f + .09f * lit
    withTransform({
        translate(slot.left + shift, slot.top + lift + shiver)
        if (lean != 0f) rotate(lean, Offset(slot.width() / 2, slot.height()))
        scale(grow, grow, Offset(slot.width() / 2, slot.height()))
        // Textures are made at screen resolution.
        scale(1 / roomScale, 1 / roomScale, Offset.Zero)
    }) {
        val alpha = ((1f - drop) * 4f).coerceIn(0f, 1f)
        if (lit > 0f) drawCircle(
            Brush.radialGradient(listOf(.8f, .62f, .3f, .1f, .025f, 0f).map { Color(0xFFFFB84F).copy(alpha = it * lit) }, Offset(image.width / 2f, image.height * .46f), image.height * .95f),
            image.height * .95f, Offset(image.width / 2f, image.height * .46f), blendMode = BlendMode.Plus,
        )
        else drawImage(pictures.shadow, Offset(-pictures.shadowMargin.toFloat(), -pictures.shadowMargin.toFloat()), alpha = alpha)
        drawImage(image, alpha = alpha, filterQuality = FilterQuality.Medium)
        if (lit > 0f) drawImage(image, alpha = .22f * lit, blendMode = BlendMode.Plus)
    }
}

private fun DrawScope.drawGlow(at: Offset, radius: Float, strength: Float, color: Color = Color(0xFFFFC873)) {
    if (strength > 0f) drawCircle(
        Brush.radialGradient(listOf(color.copy(alpha = strength), lerp(color, Color(0xFFFF9E3D), .5f).copy(alpha = strength * .35f), Color.Transparent), at, radius),
        radius, at, blendMode = BlendMode.Plus,
    )
}

/** Two glass leaves swinging outward, with the sky behind them. */
private fun DrawScope.drawWindow(pictures: RoomPictures, sky: Sky, glass: Path, open: Float) {
    if (open <= 0f) return
    val r = RoomGeometry.glass
    clipPath(glass) {
        drawSky(sky)
        leafPaint.colorFilter = android.graphics.PorterDuffColorFilter(sky.glass.toArgb(), android.graphics.PorterDuff.Mode.MULTIPLY)
        for ((leaf, hinge, sign) in listOf(Triple(pictures.leafLeft, r.left, 1f), Triple(pictures.leafRight, r.right, -1f))) {
            // The free edge swings away from the viewer: nearer the hinge, and shorter with distance.
            val angle = 1.36f * open
            val w = leaf.at.width()
            val far = 1 / (1 + .35f * sin(angle))
            val edge = hinge + sign * w * cos(angle) * far
            fun y(v: Float) = r.centerY() + (v - r.centerY()) * far
            val h = floatArrayOf(hinge, leaf.at.top, hinge, leaf.at.bottom, edge, y(leaf.at.top), edge, y(leaf.at.bottom))
            val hingeX = if (sign > 0) 0f else leaf.image.width.toFloat()
            val freeX = leaf.image.width - hingeX
            val ih = leaf.image.height.toFloat()
            val m = Matrix().apply { setPolyToPoly(floatArrayOf(hingeX, 0f, hingeX, ih, freeX, 0f, freeX, ih), 0, h, 0, 4) }
            drawIntoCanvas {
                it.nativeCanvas.drawBitmap(leaf.image.asAndroidBitmap(), m, leafPaint)
            }
        }
    }
}

private val leafPaint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG or android.graphics.Paint.ANTI_ALIAS_FLAG)

private const val DARK_STEP = 10

/**
 * How dark each spot is with the lamp out, as opacity. Light spreads from the window, and a shaft of it (the sun's or
 * the moon's) falls on the shelves, so the books and their names can still be read.
 */
private val darkness: ImageBitmap by lazy {
    val g = RoomGeometry
    val w = ((g.WIDTH + 800) / DARK_STEP).roundToInt()
    val h = ((g.HEIGHT + 800) / DARK_STEP).roundToInt()
    fun ramp(x: Float, vararg at: Pair<Float, Float>): Float {
        if (x <= at[0].first) return at[0].second
        for (i in 1 until at.size) if (x < at[i].first) return lerp(at[i - 1].second, at[i].second, (x - at[i - 1].first) / (at[i].first - at[i - 1].first))
        return at.last().second
    }
    fun soft(a: Float, b: Float, x: Float) = ((x - a) / (b - a)).coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }
    val pixels = IntArray(w * h) {
        val x = (it % w + .5f) * DARK_STEP - 400
        val y = (it / w + .5f) * DARK_STEP - 400
        val away = hypot(x - 187f, y - 320f) / 1150f
        val dark = ramp(away, 0f to .12f, .10f to .16f, .3f to .5f, 1f to .72f)
        val lean = (y - 1280f) * .05f
        val shaft = soft(215f, 400f, x - lean) * (1 - soft(770f, 960f, x - lean)) * soft(560f, 760f, y) * (1 - soft(1880f, 2060f, y))
        ((dark * (1 - .64f * shaft)) * 255).roundToInt() shl 24
    }
    android.graphics.Bitmap.createBitmap(pixels, w, h, android.graphics.Bitmap.Config.ARGB_8888).asImageBitmap()
}

/** Lamp out: the room sinks into the dark except for the light around the window, which is stronger by day. */
private fun DrawScope.drawNight(n: Float, sky: Sky) {
    if (n <= 0f) return
    val g = RoomGeometry
    val window = Offset(187f, 320f)
    val depth = .84f + .16f * sky.night
    fun dark(a: Float) = lerp(Color(0xFF070302), Color(0xFF04050B), sky.night).copy(alpha = a * n * depth)
    drawImage(
        darkness, dstOffset = IntOffset(-400, -400), dstSize = IntSize(darkness.width * DARK_STEP, darkness.height * DARK_STEP),
        alpha = n * depth, colorFilter = ColorFilter.tint(dark(1f).copy(alpha = 1f)), filterQuality = FilterQuality.Low,
    )
    // The bulb and shade no longer shine.
    val shade = Offset(g.BULB_X, g.BULB_Y - 10f)
    drawRect(Brush.radialGradient(0f to dark(.72f), .45f to dark(.5f), 1f to dark(0f), center = shade, radius = 230f), Offset(shade.x - 230f, shade.y - 230f), Size(460f, 460f))
    drawGlow(window, 620f, (.16f - .08f * sky.night) * n, sky.light)
}

// --- The book brought closer, and its opening ---

@Composable
private fun CloseBook(
    book: Book, image: ImageBitmap, shelfImage: ImageBitmap?, slot: RectF, fit: RoomFit,
    zoom: Animatable<Float, AnimationVector1D>, opening: Animatable<Float, AnimationVector1D>, night: Boolean,
    onOutside: (() -> Unit)?, onOpen: () -> Unit,
) {
    val g = RoomGeometry
    val w = image.width.toFloat()
    val h = image.height.toFloat()
    val centerX = fit.width / 2
    val centerY = fit.y(g.HEIGHT * g.ZOOM_CENTER_Y).coerceIn(h / 2, fit.height - h / 2)
    val paper = pageColor(night)
    val closed by remember { derivedStateOf { opening.value == 0f } }

    Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null, enabled = onOutside != null, onClickLabel = stringResource(R.string.a11y_put_back)) { onOutside?.invoke() })

    // The page under the cover grows into the reading page.
    if (!closed) Canvas(Modifier.fillMaxSize()) {
        val grow = FastOutSlowInEasing.transform(((opening.value - .38f) / .62f).coerceIn(0f, 1f))
        val left = lerp(centerX - w * .47f, 0f, grow)
        val top = lerp(centerY - h * .492f, 0f, grow)
        val right = lerp(centerX + w * .485f, size.width, grow)
        val bottom = lerp(centerY - h / 2 + h * (g.COVER_BOTTOM - .008f), size.height, grow)
        drawRect(paper, Offset(left, top), Size(right - left, bottom - top))
        // Shade in the gutter while the cover lifts.
        drawRect(Brush.horizontalGradient(listOf(Color.Black.copy(alpha = .45f * (1 - grow)), Color.Transparent), left, left + w * .3f), Offset(left, top), Size(w * .3f, bottom - top))
    }

    val name = stringResource(R.string.a11y_open_book, book.title)
    Canvas(
        Modifier.place(RectF(centerX - w / 2, centerY - h / 2, centerX + w / 2, centerY + h / 2))
            .graphicsLayer {
                val z = zoom.value
                val s = lerp(slot.width() / w, 1f, z)
                scaleX = s
                scaleY = s
                translationX = lerp(slot.centerX() - centerX, 0f, z)
                translationY = lerp(slot.centerY() - centerY, 0f, z)
            }
            .clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClick = onOpen)
            .semantics { contentDescription = name },
    ) {
        val o = opening.value
        val z = zoom.value
        if (o == 0f) {
            drawImage(image)
            // Same light as on the shelf at first, and the shelf's own lettering for the first moments.
            if (shelfImage != null && z < .5f) drawImage(shelfImage, dstSize = IntSize(image.width, image.height), alpha = 1 - (z / .5f), filterQuality = FilterQuality.Medium)
        } else {
            clipRect(top = h * g.COVER_BOTTOM) { drawImage(image, alpha = (1 - o * 4).coerceAtLeast(0f)) }
        }
    }
    if (!closed) Canvas(
        Modifier.place(RectF(centerX - w / 2, centerY - h / 2, centerX + w / 2, centerY + h / 2)).graphicsLayer {
            val o = opening.value
            transformOrigin = TransformOrigin(.02f, .46f)
            cameraDistance = 22f
            rotationY = -112f * FastOutSlowInEasing.transform((o / .72f).coerceIn(0f, 1f))
            alpha = ((.8f - o) / .2f).coerceIn(0f, 1f)
        },
    ) {
        val turned = (opening.value / .72f).coerceIn(0f, 1f)
        clipRect(bottom = h * g.COVER_BOTTOM) {
            drawImage(image)
            drawRect(Color.Black, alpha = .5f * turned, blendMode = BlendMode.SrcAtop)
        }
    }
}

@Composable
private fun WatchOverlay(model: AppModel, pictures: RoomPictures, fit: RoomFit, open: Float, textDirection: LayoutDirection) {
    val g = RoomGeometry
    val seconds by model.secondsToday.collectAsStateWithLifecycle()
    val minutes = (seconds / 60).toInt()
    val number = minutes.toString()
    val label = pluralStringResource(R.plurals.minutes, minutes)
    val measurer = rememberTextMeasurer()
    val enabled = model.sheet is Sheet.Watch
    BackHandler(enabled) { model.sheet = null }
    val close = stringResource(R.string.close)
    // Five beats a second, like the real thing.
    val time by produceState(RoomClock.now()) { while (true) { delay(200); value = RoomClock.now() } }
    val clock = String.format(Locale.ROOT, "%d:%02d", (time.hour + 11) % 12 + 1, time.minute)
    Canvas(
        Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null, enabled = enabled, onClickLabel = close) { model.sheet = null }
            .semantics { contentDescription = "$clock, $number $label" },
    ) {
        val at = pictures.watch.at
        val big = minOf(fit.width * .74f, fit.height * .5f) / at.width()
        val s = lerp(fit.scale, big, open)
        val cx = lerp(fit.x(at.centerX()), fit.width / 2, open)
        val cy = lerp(fit.y(at.centerY()), fit.height * .45f, open)
        translate(cx - at.width() * s / 2, cy - at.height() * s / 2) {
            // The painted watch gives way to the drawn one before its coarse outline can be seen.
            val painted = 1 - ((open - .3f) / .2f).coerceIn(0f, 1f)
            if (painted > 0f) drawImage(pictures.watch.image, dstSize = IntSize((at.width() * s).roundToInt(), (at.height() * s).roundToInt()), alpha = painted, filterQuality = FilterQuality.High)
            drawImage(pictures.watchClose, dstSize = IntSize((at.width() * s).roundToInt(), (at.height() * s).roundToInt()), alpha = (open / .3f).coerceIn(0f, 1f), filterQuality = FilterQuality.Medium)
            val d = RectF(g.watchDial).apply { offset(-at.left, -at.top) }
            val dial = androidx.compose.ui.geometry.Rect(d.left * s, d.top * s, d.right * s, d.bottom * s)
            val a = ((open - .25f) / .75f).coerceIn(0f, 1f)
            if (a == 0f) return@translate
            drawOval(
                Brush.radialGradient(listOf(Color(0xFFFBF3DC), Color(0xFFF1E3BF), Color(0xFFCDB37C)), dial.center, dial.width * .54f),
                dial.topLeft, dial.size, alpha = a,
            )
            drawOval(Color(0xFF6B4A1E), dial.topLeft, dial.size, alpha = .7f * a, style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx()))
            val turn = Math.toRadians(g.WATCH_TURN.toDouble())
            fun p(t: Double, k: Float) = Offset(dial.center.x + (dial.width / 2 * k * sin(t + turn)).toFloat(), dial.center.y - (dial.height / 2 * k * cos(t + turn)).toFloat())
            for (i in 0 until 60) {
                val t = i / 60.0 * 2 * Math.PI
                drawLine(Color(0xFF3A2212), p(t, if (i % 5 == 0) .885f else .92f), p(t, .955f), (if (i % 5 == 0) 1.6 else .7).dp.toPx(), alpha = a)
            }
            val ink = Color(0xFF3A2212).copy(alpha = a)
            for (i in 1..12) {
                val n = measurer.measure(NUMERALS[i - 1], TextStyle(ink, (dial.height * .115f).toSp(), FontWeight.Bold, fontFamily = Amiri), layoutDirection = LayoutDirection.Ltr)
                val c = p(i / 12.0 * 2 * Math.PI, .755f)
                drawText(n, topLeft = Offset(c.x - n.size.width / 2f, c.y + dial.height * .036f - n.firstBaseline))
            }
            // How long was read today, cut into the dial itself: shade under the upper edge, light on the lower one.
            fun engrave(text: String, high: Float, at: Float) {
                val style = TextStyle(ink, (dial.height * high).toSp(), FontWeight.Bold, fontFamily = Amiri)
                val cut = measurer.measure(text, style, layoutDirection = textDirection)
                val o = Offset(dial.center.x - cut.size.width / 2f, dial.center.y + dial.height * at - cut.firstBaseline)
                val d = dial.height * .0042f
                drawText(cut, Color.White, o + Offset(d, d * 1.5f), .85f * a)
                drawText(cut, Color(0xFF2A1708), o - Offset(d * .5f, d * .8f), .75f * a)
                drawText(cut, Color(0xFF8A6A3E), o, a)
            }
            engrave(number, .15f, .172f)
            engrave(label, .088f, .262f)
            // A cut flourish either side ties the number to the dial.
            for (side in listOf(-1f, 1f)) {
                fun q(x: Float, y: Float) = Offset(dial.center.x + side * dial.height * x, dial.center.y + dial.height * y)
                val curl = Path().apply {
                    q(.105f, .125f).let { moveTo(it.x, it.y) }
                    val (b, c, e) = Triple(q(.17f, .085f), q(.21f, .165f), q(.29f, .125f)); cubicTo(b.x, b.y, c.x, c.y, e.x, e.y)
                    val (f, h, k) = Triple(q(.315f, .11f), q(.30f, .085f), q(.283f, .1f)); cubicTo(f.x, f.y, h.x, h.y, k.x, k.y)
                }
                val fine = dial.height * .007f
                translate(fine * .5f, fine * .8f) { drawPath(curl, Color.White, .8f * a, Stroke(fine)) }
                drawPath(curl, Color(0xFF7A5A30), a, Stroke(fine))
            }
            drawHands(dial.center, dial.width / 2, dial.height / 2, g.WATCH_TURN, time, 5, a)
        }
    }
}

private val NUMERALS = listOf("I", "II", "III", "IIII", "V", "VI", "VII", "VIII", "IX", "X", "XI", "XII")

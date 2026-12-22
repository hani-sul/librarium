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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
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
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hanisul.librarium.AppModel
import com.hanisul.librarium.R
import com.hanisul.librarium.Sheet
import com.hanisul.librarium.Sound
import com.hanisul.librarium.data.Book
import com.hanisul.librarium.data.PER_PAGE
import com.hanisul.librarium.data.Settings
import com.hanisul.librarium.fromWindow
import com.hanisul.librarium.reader.pageColor
import com.hanisul.librarium.ui.Amiri
import com.hanisul.librarium.ui.WoodDark
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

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

    // --- Shelves ---
    val pages = ((books.size + PER_PAGE - 1) / PER_PAGE).coerceAtLeast(1)
    val lastPage by rememberUpdatedState(pages - 1)
    var page by rememberSaveable { mutableIntStateOf(0) }
    val position = remember { Animatable(page.toFloat()) }
    LaunchedEffect(pages) { if (page > pages - 1) { page = pages - 1; position.animateTo(page.toFloat(), shelfSpring) } }
    fun turnTo(target: Int, withSound: Boolean = true) {
        val to = target.coerceIn(0, lastPage)
        val moved = to != page
        page = to
        if (moved && withSound) {
            sounds.play(Sound.SHELF)
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        }
        scope.launch { position.animateTo(to.toFloat(), shelfSpring) }
    }

    val textures = remember(bookWidth) { mutableStateMapOf<String, ImageBitmap>() }
    fun texture(book: Book) = "${book.id}|${book.cover}|${book.title}"
    LaunchedEffect(books, page, bookWidth) {
        val near = books.withIndex().filter { abs(it.index / PER_PAGE - page) <= 1 }.sortedBy { abs(it.index / PER_PAGE - page) }.map { it.value }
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
    if (!revealed && loaded && pictures != null && books.drop(page * PER_PAGE).take(PER_PAGE).all { texture(it) in textures }) SideEffect { revealed = true }

    // Newly added books drop into place, one after another.
    val drops = remember { mutableStateMapOf<String, Animatable<Float, AnimationVector1D>>() }
    LaunchedEffect(model.dropping.toList(), books, model.sheet) {
        val waiting = model.dropping.toList()
        if (waiting.isEmpty() || model.sheet != null || !books.map { it.id }.containsAll(waiting)) return@LaunchedEffect
        val first = books.indexOfFirst { it.id in waiting } / PER_PAGE
        if (first != page) { turnTo(first); delay(450) }
        val seen = books.drop(first * PER_PAGE).take(PER_PAGE).map(::texture)
        snapshotFlow { textures.keys.containsAll(seen) }.first { it }
        coroutineScope {
            books.filter { it.id in waiting }.forEachIndexed { i, book ->
                val fall = Animatable(1f)
                drops[book.id] = fall
                launch {
                    delay(i.coerceAtMost(11) * 110L)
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
            if (i / PER_PAGE != page) { turnTo(i / PER_PAGE); delay(350) }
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
    val sheet = model.sheet
    val windowOpen = remember { Animatable(0f) }
    val keepOpen = sheet.fromWindow || (sheet as? Sheet.Busy)?.text == R.string.busy_reading
    var windowPressed by remember { mutableStateOf(false) }
    LaunchedEffect(keepOpen, windowPressed) {
        windowOpen.animateTo(if (keepOpen || windowPressed) 1f else 0f, tween(620, easing = FastOutSlowInEasing))
    }
    val gear = remember { Animatable(0f) }
    val shake = remember { Animatable(0f) }
    val watchOpen by animateFloatAsState(if (sheet is Sheet.Watch) 1f else 0f, tween(420, easing = FastOutSlowInEasing), label = "watch")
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

    // --- Drawing ---
    val glassPath = remember { g.glassPath().asComposePath() }
    Canvas(Modifier.fillMaxSize()) {
        drawRect(Brush.verticalGradient(listOf(Color(0xFF2B160C), Color(0xFF3A1E10), Color(0xFF241209), WoodDark)))
    }
    val shown = pictures?.takeIf { revealed } ?: return
    Canvas(
        Modifier.fillMaxSize().graphicsLayer {
            val z = zoom.value
            if (z > .02f && Build.VERSION.SDK_INT >= 31) {
                val r = 9f * fit.scale * z
                renderEffect = BlurEffect(r, r, TileMode.Clamp)
            }
        },
    ) {
        translate(fit.dx, fit.dy) {
            scale(fit.scale, Offset.Zero) {
                drawImage(shown.room, dstSize = IntSize(g.WIDTH.toInt(), g.HEIGHT.toInt()), filterQuality = FilterQuality.Medium)

                // Books slide between the back of the case and the decorative books in front.
                val at = position.value
                clipRect(g.bookcase.left, g.bookcase.top, g.bookcase.right, g.bookcase.bottom) {
                    for (p in 0 until pages) {
                        val shift = -(p - at) * g.PAGE_STEP
                        if (abs(shift) >= g.PAGE_STEP) continue
                        for (i in p * PER_PAGE until minOf((p + 1) * PER_PAGE, books.size)) {
                            val book = books[i]
                            if (book.id == zoomed?.id) continue
                            val drop = drops[book.id]?.value
                            if (drop == null && book.id in model.dropping) continue
                            val image = textures[texture(book)] ?: continue
                            val lit = if (book.id == model.highlighted) glow.value else 0f
                            drawShelved(shown, image, g.slot(i % PER_PAGE), shift, drop ?: 0f, lit, fit.scale)
                        }
                    }
                }
                drawPiece(shown.fronts)

                if (shake.value > 0f) {
                    val s = shake.value
                    translate(sin(s * 38f) * 3.2f * s, 0f) { rotate(sin(s * 38f) * .5f * s, Offset(782f, 2215f)) { drawPiece(shown.notebook) } }
                }
                if (gear.value != 0f) rotate(gear.value, Offset(g.GEAR_X, g.GEAR_Y)) { drawPiece(shown.gear) }
                drawWindow(shown, glassPath, windowOpen.value)
                drawNight(night)
                drawGlow(Offset(187f, 310f), 260f, hintWindow.value * .75f)
                drawGlow(Offset(972f, 320f), 230f, hintStatue.value * .6f)
                drawGlow(Offset(187f, 320f), 420f, windowOpen.value * .30f)
            }
        }
    }
    Canvas(Modifier.fillMaxSize()) { drawRect(Color.Black, alpha = maxOf(DIM * zoom.value, .55f * watchOpen)) }

    // --- Pressing ---
    val quiet = zoomed != null || sheet != null || covered
    if (!quiet) {
        val min = with(density) { 48.dp.toPx() }
        Thing(fit.touch(g.window, min), stringResource(R.string.a11y_window), onClick = ::pressWindow)
        Thing(fit.touch(g.statue, min), stringResource(R.string.a11y_statue), onClick = ::pressStatue)
        Thing(fit.touch(g.lamp, min), stringResource(R.string.a11y_lamp), stringResource(if (settings.night) R.string.a11y_off else R.string.a11y_on)) {
            sounds.play(Sound.LAMP)
            model.update { it.copy(night = !it.night) }
        }
        Thing(fit.touch(g.notebook, min), stringResource(R.string.a11y_notebook), onClick = ::pressNotebook)
        Thing(fit.touch(g.watch, min), stringResource(R.string.a11y_watch)) { model.refreshDay(); model.sheet = Sheet.Watch }

        val area = fit.rect(g.swipeArea)
        var pull by remember { mutableStateOf(0f) }
        var chase by remember { mutableStateOf<Job?>(null) }
        val step = g.PAGE_STEP * fit.scale
        val shelvesText = stringResource(R.string.a11y_shelves, page + 1, pages)
        val next = stringResource(R.string.a11y_next)
        val prev = stringResource(R.string.a11y_prev)
        val drag = rememberDraggableState { delta ->
            pull += delta / step
            // Past either end the case resists.
            val free = pull.coerceIn(-page.toFloat(), (lastPage - page).toFloat())
            val over = pull - free
            val target = page + free.coerceIn(-1f, 1f) + over / (1 + 5 * abs(over)) * .3f
            // Follows the finger with a little lag, as something heavy would.
            chase = scope.launch { position.animateTo(target, spring(dampingRatio = 1f, stiffness = 420f)) }
        }
        val sliding = Modifier.draggable(
                drag, Orientation.Horizontal,
                onDragStarted = { pull = position.value - page; model.highlighted = null },
                onDragStopped = { velocity ->
                    chase?.cancel()
                    val v = velocity / step
                    val target = when {
                        v > .9f && pull > .02f || pull > .22f && v > -.4f -> page + 1
                        v < -.9f && pull < -.02f || pull < -.22f && v < .4f -> page - 1
                        else -> page
                    }
                    if (target !in 0..lastPage) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    turnTo(target)
                },
            )
        Box(
            Modifier.place(area)
                .semantics {
                    contentDescription = shelvesText
                    customActions = listOfNotNull(
                        if (page < lastPage) CustomAccessibilityAction(next) { turnTo(page + 1); true } else null,
                        if (page > 0) CustomAccessibilityAction(prev) { turnTo(page - 1); true } else null,
                    )
                }
                .then(sliding),
        )
        for (i in page * PER_PAGE until minOf((page + 1) * PER_PAGE, books.size)) key(books[i].id) {
            val book = books[i]
            val slot = i % PER_PAGE
            val box = RectF(g.slot(slot)).apply { inset(-(g.BOOK_TOUCH_W - g.BOOK_W) / 2, 0f) }
            val name = stringResource(R.string.a11y_book, book.title)
            Box(
                Modifier.place(fit.touch(box, min)).then(sliding).combinedClickable(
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

private val shelfSpring = spring<Float>(dampingRatio = .8f, stiffness = 85f)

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

private fun DrawScope.drawShelved(pictures: RoomPictures, image: ImageBitmap, slot: RectF, shift: Float, drop: Float, lit: Float, roomScale: Float) {
    val lift = -drop * 100f
    val grow = 1f + .09f * lit
    withTransform({
        translate(slot.left + shift, slot.top + lift)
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

private fun DrawScope.drawGlow(at: Offset, radius: Float, strength: Float) {
    if (strength > 0f) drawCircle(
        Brush.radialGradient(listOf(Color(0xFFFFC873).copy(alpha = strength), Color(0xFFFF9E3D).copy(alpha = strength * .35f), Color.Transparent), at, radius),
        radius, at, blendMode = BlendMode.Plus,
    )
}

/** Two glass leaves swinging outward, with warm light behind them. */
private fun DrawScope.drawWindow(pictures: RoomPictures, glass: Path, open: Float) {
    if (open <= 0f) return
    val r = RoomGeometry.glass
    clipPath(glass) {
        drawRect(
            Brush.radialGradient(listOf(Color(0xFFFFE6B4), Color(0xFFF3B45E), Color(0xFFB5642A)), Offset(r.centerX(), r.top + r.height() * .55f), r.height() * .62f),
            Offset(r.left, r.top), Size(r.width(), r.height()),
        )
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

/** Lamp out: the room sinks into the dark except for a warm light around the window. */
private fun DrawScope.drawNight(n: Float) {
    if (n <= 0f) return
    val g = RoomGeometry
    val window = Offset(187f, 320f)
    fun dark(a: Float) = Color(0xFF070302).copy(alpha = a * n)
    val whole = Offset(-400f, -400f)
    val size = Size(g.WIDTH + 800f, g.HEIGHT + 800f)
    drawRect(Brush.radialGradient(0f to dark(.12f), .10f to dark(.16f), .3f to dark(.5f), 1f to dark(.72f), center = window, radius = 1150f), whole, size)
    // The bulb and shade no longer shine.
    val shade = Offset(g.BULB_X, g.BULB_Y - 10f)
    drawRect(Brush.radialGradient(0f to dark(.72f), .45f to dark(.5f), 1f to dark(0f), center = shade, radius = 230f), Offset(shade.x - 230f, shade.y - 230f), Size(460f, 460f))
    drawGlow(window, 620f, .16f * n)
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
    Canvas(
        Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null, enabled = enabled, onClickLabel = close) { model.sheet = null }
            .semantics { contentDescription = "$number $label" },
    ) {
        val at = pictures.watch.at
        val big = minOf(fit.width * .74f, fit.height * .5f) / at.width()
        val s = lerp(fit.scale, big, open)
        val cx = lerp(fit.x(at.centerX()), fit.width / 2, open)
        val cy = lerp(fit.y(at.centerY()), fit.height * .45f, open)
        translate(cx - at.width() * s / 2, cy - at.height() * s / 2) {
            drawImage(pictures.watch.image, dstSize = IntSize((at.width() * s).roundToInt(), (at.height() * s).roundToInt()), filterQuality = FilterQuality.High)
            val d = RectF(g.watchDial).apply { offset(-at.left, -at.top) }
            val dial = androidx.compose.ui.geometry.Rect(d.left * s, d.top * s, d.right * s, d.bottom * s)
            val a = ((open - .25f) / .75f).coerceIn(0f, 1f)
            if (a == 0f) return@translate
            drawOval(
                Brush.radialGradient(listOf(Color(0xFFFBF3DC), Color(0xFFF1E3BF), Color(0xFFCDB37C)), dial.center, dial.width * .54f),
                dial.topLeft, dial.size, alpha = a,
            )
            drawOval(Color(0xFF6B4A1E), dial.topLeft, dial.size, alpha = .7f * a, style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx()))
            for (i in 0 until 60) {
                val t = i / 60.0 * 2 * Math.PI
                val inner = if (i % 5 == 0) .86f else .91f
                fun p(k: Float) = Offset(dial.center.x + dial.width / 2 * k * cos(t).toFloat(), dial.center.y + dial.height / 2 * k * sin(t).toFloat())
                drawLine(Color(0xFF3A2212), p(inner), p(.95f), (if (i % 5 == 0) 1.6 else .7).dp.toPx(), alpha = a)
            }
            val ink = Color(0xFF3A2212).copy(alpha = a)
            val n = measurer.measure(number, TextStyle(ink, (dial.height * .40f).toSp(), FontWeight.Bold, fontFamily = Amiri), layoutDirection = textDirection)
            val l = measurer.measure(label, TextStyle(ink, (dial.height * .135f).toSp(), fontFamily = Amiri), layoutDirection = textDirection)
            // Amiri's line box is far taller than its digits, so the two lines are placed by baseline.
            drawText(n, topLeft = Offset(dial.center.x - n.size.width / 2f, dial.center.y + dial.height * .08f - n.firstBaseline))
            drawText(l, topLeft = Offset(dial.center.x - l.size.width / 2f, dial.center.y + dial.height * .28f - l.firstBaseline))
        }
    }
}

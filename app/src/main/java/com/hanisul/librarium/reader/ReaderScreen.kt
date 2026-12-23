package com.hanisul.librarium.reader

import android.os.PowerManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Slider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.hanisul.librarium.AppModel
import com.hanisul.librarium.MainActivity
import com.hanisul.librarium.R
import com.hanisul.librarium.data.Book
import com.hanisul.librarium.data.BookFault
import com.hanisul.librarium.data.FROM_LEFT
import com.hanisul.librarium.data.FROM_RIGHT
import com.hanisul.librarium.data.Fault
import com.hanisul.librarium.data.Format
import com.hanisul.librarium.data.Settings
import com.hanisul.librarium.data.isRtl
import com.hanisul.librarium.ui.FontSizeControl
import com.hanisul.librarium.ui.Words
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

val DayPage = Color(0xFFF3E7CF)
val DayInk = Color(0xFF3B2415)
val NightPage = Color(0xFF1B130D)
val NightInk = Color(0xFFE3C89A)
fun pageColor(night: Boolean) = if (night) NightPage else DayPage
fun inkColor(night: Boolean) = if (night) NightInk else DayInk

/** What the bar needs to know about the open book, whichever kind it is. */
class Place {
    /** 0..1 through the book. */
    var progress by mutableFloatStateOf(0f)
    var jump: (Float) -> Unit = {}
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReaderScreen(model: AppModel, id: String, settings: Settings) {
    val files = model.app.files
    BackHandler { model.closeReader() }
    val content by produceState<Pair<Book, AutoCloseable>?>(null, id) {
        val book = model.book(id)
        if (book == null) { model.closeReader(); return@produceState }
        try {
            val file = model.app.vault.file(book)
            val opened: AutoCloseable = withContext(Dispatchers.IO) {
                when (book.format) {
                    Format.PDF -> PdfPages(files.openPdf(file, book.title))
                    Format.CBZ -> ComicPages(files.openComic(file, book.title))
                    Format.EPUB -> files.openEpub(file, book.title).let { p -> EpubBook(p, readsRtl(p, book)) }
                    Format.TXT -> files.openText(file, book.title, book.title).let { (p, dressed) -> EpubBook(p, readsRtl(p, book), dressed) }
                }
            }
            value = book to opened
            model.opened(id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: BookFault) {
            model.closeReader(e)
        } catch (e: Exception) {
            model.closeReader(BookFault(Fault.CORRUPT, book.title, e))
        }
    }
    DisposableEffect(content) { val c = content?.second; onDispose { c?.close() } }

    val page = pageColor(settings.night)
    var bar by remember { mutableStateOf(false) }
    val place = remember { Place() }
    ReadingWindow(barShown = bar, night = settings.night)
    ReadingClock(model, running = content != null)

    val toggleText = stringResource(R.string.toggle_bar)
    Box(Modifier.fillMaxSize().background(page)) {
        content?.let { (book, opened) ->
            var turning by remember(book.id) { mutableStateOf(book.language) }
            val rtl = when (opened) {
                is EpubBook -> opened.rtl
                is ComicPages -> turning != FROM_LEFT
                else -> isRtl(book.title)
            }
            // The strip with the camera and the clock stays blank, so text is never under them nor jumps when the bars come and go.
            val clear = if (opened is EpubBook) WindowInsets.displayCutout.union(WindowInsets.statusBarsIgnoringVisibility) else WindowInsets.displayCutout
            Box(
                Modifier.fillMaxSize().windowInsetsPadding(clear)
                    .semantics { onClick(toggleText) { bar = !bar; true } },
            ) {
                when (opened) {
                    is Pages -> PageReader(opened, book, rtl, settings.night, place, { model.savePosition(id, it) }) { bar = !bar }
                    is EpubBook -> EpubReader(opened, book, settings, place, { model.savePosition(id, it) }, { model.closeReader() }) { bar = !bar }
                }
            }
            val direction = LocalLayoutDirection.current
            AnimatedVisibility(
                bar, Modifier.align(Alignment.BottomCenter),
                enter = fadeIn() + slideInVertically { it / 2 }, exit = fadeOut() + slideOutVertically { it / 2 },
            ) {
                val turn = { turning = if (rtl) FROM_LEFT else FROM_RIGHT; model.setTurning(id, turning!!); Unit }
                Bar(place, rtl, direction, settings, model, sizes = book.format.flows, onTurning = turn.takeIf { opened is ComicPages })
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Bar(place: Place, rtl: Boolean, direction: LayoutDirection, settings: Settings, model: AppModel, sizes: Boolean, onTurning: (() -> Unit)?) {
    var sizing by remember { mutableStateOf(false) }
    val ink = inkColor(settings.night)
    val back = if (settings.night) Color(0xFF2C1F15) else Color(0xFFE6D3AC)
    Column(
        Modifier.fillMaxWidth().background(back).clickable(enabled = false) {}.navigationBarsPadding().padding(horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (sizing) FontSizeControl(settings.fontScale, ink = ink) { s -> model.update { it.copy(fontScale = s) } }
        Row(Modifier.fillMaxWidth().height(60.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
            val backText = stringResource(R.string.back)
            Canvas(Modifier.size(48.dp).clickable(role = Role.Button) { model.closeReader() }.semantics { contentDescription = backText }.padding(15.dp)) {
                // Points to where "back" is in the interface's direction.
                val near = if (direction == LayoutDirection.Rtl) size.width else 0f
                val far = size.width - near
                val y = size.height / 2
                val bend = if (near == 0f) size.width * .42f else size.width * .58f
                for ((a, b) in listOf(Offset(near, y) to Offset(far, y), Offset(near, y) to Offset(bend, size.height * .12f), Offset(near, y) to Offset(bend, size.height * .88f)))
                    drawLine(ink, a, b, 2.dp.toPx(), StrokeCap.Round)
            }
            val sizeText = stringResource(R.string.font_size)
            if (sizes) Box(
                Modifier.size(48.dp).clickable(role = Role.Button) { sizing = !sizing }.semantics { contentDescription = sizeText },
                contentAlignment = Alignment.Center,
            ) { Words(if (direction == LayoutDirection.Rtl) "أأ" else "Aa", size = 23.sp, bold = true, color = ink) }
            // Nothing inside a comic tells for certain which side it starts from.
            if (onTurning != null) {
                val turningText = stringResource(if (rtl) R.string.turns_from_right else R.string.turns_from_left)
                Canvas(Modifier.size(48.dp).clickable(role = Role.Button, onClick = onTurning).semantics { contentDescription = turningText }.padding(11.dp)) {
                    // An open page with an arrow towards the pages still to come.
                    val pen = 2.dp.toPx()
                    val y = size.height * .5f
                    val from = if (rtl) size.width * .86f else size.width * .14f
                    val to = size.width - from
                    val back = (from - to) * .3f
                    drawRect(ink.copy(alpha = .55f), Offset(0f, size.height * .08f), Size(size.width, size.height * .84f), style = Stroke(pen * .75f))
                    drawLine(ink, Offset(from, y), Offset(to, y), pen, StrokeCap.Round)
                    for (s in listOf(-1, 1)) drawLine(ink, Offset(to, y), Offset(to + back, y + s * size.height * .18f), pen, StrokeCap.Round)
                }
            }
            var dragging by remember { mutableStateOf<Float?>(null) }
            val progressText = stringResource(R.string.progress)
            CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                Slider(
                    dragging ?: place.progress, { dragging = it },
                    Modifier.weight(1f).padding(horizontal = 8.dp).semantics { contentDescription = progressText },
                    onValueChangeFinished = { dragging?.let { place.jump(it); place.progress = it }; dragging = null },
                    thumb = {
                        Canvas(Modifier.size(22.dp)) {
                            drawCircle(Brush.verticalGradient(listOf(Color(0xFFF0D594), Color(0xFFB8893D), Color(0xFF80571F))))
                            drawCircle(Color(0xFF5C3D14), style = Stroke(1.dp.toPx()))
                        }
                    },
                    track = { state ->
                        Canvas(Modifier.fillMaxWidth().height(3.dp)) {
                            val start = if (rtl) size.width else 0f
                            val at = if (rtl) size.width * (1 - state.value) else size.width * state.value
                            drawLine(ink.copy(alpha = .3f), Offset(0f, center.y), Offset(size.width, center.y), size.height, StrokeCap.Round)
                            drawLine(Color(0xFFB8893D), Offset(start, center.y), Offset(at, center.y), size.height, StrokeCap.Round)
                        }
                    },
                )
            }
        }
    }
}

/** Hides the navigation bar too while reading, and keeps the screen on. */
@Composable
private fun ReadingWindow(barShown: Boolean, night: Boolean) {
    val view = LocalView.current
    val window = (LocalContext.current as? MainActivity)?.window ?: return
    val control = remember(view) { WindowCompat.getInsetsController(window, view) }
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        control.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        onDispose {
            view.keepScreenOn = false
            control.show(WindowInsetsCompat.Type.navigationBars())
            control.isAppearanceLightStatusBars = false
            control.isAppearanceLightNavigationBars = false
        }
    }
    LaunchedEffect(barShown, night) {
        control.isAppearanceLightStatusBars = !night
        control.isAppearanceLightNavigationBars = !night
        if (barShown) control.show(WindowInsetsCompat.Type.navigationBars()) else control.hide(WindowInsetsCompat.Type.navigationBars())
    }
}

/** Counts reading time: book open, app in front, screen on, and a touch within the last 3 minutes. */
@Composable
private fun ReadingClock(model: AppModel, running: Boolean) {
    val activity = LocalContext.current as? MainActivity ?: return
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(running) {
        if (!running) return@LaunchedEffect
        val power = activity.getSystemService(PowerManager::class.java)
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            activity.touched()
            var unsaved = 0L
            try {
                while (true) {
                    delay(1000)
                    if (power.isInteractive && activity.idleMillis() < IDLE_LIMIT) unsaved++
                    if (unsaved >= 15) { model.addReadingTime(unsaved); unsaved = 0 }
                }
            } finally {
                if (unsaved > 0) model.addReadingTime(unsaved)
            }
        }
    }
}

const val IDLE_LIMIT = 3 * 60_000L

package com.hanisul.librarium.reader

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import com.hanisul.librarium.R
import com.hanisul.librarium.data.Book
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** PdfRenderer allows one open page at a time, so all access goes through a lock. */
class PdfPages(private val pdf: PdfRenderer) : AutoCloseable {
    private val lock = Mutex()
    private var closed = false
    val count = pdf.pageCount

    /** Height over width. */
    suspend fun shape(i: Int): Float = use(i, 1.414f) { it.height.toFloat() / it.width }

    suspend fun render(i: Int, width: Int): ImageBitmap? = use(i, null) { page ->
        var w = width.toFloat()
        var h = w * page.height / page.width
        val shrink = sqrt(MAX_PIXELS / (w * h))
        if (shrink < 1) { w *= shrink; h *= shrink }
        val bitmap = Bitmap.createBitmap(w.roundToInt().coerceAtLeast(1), h.roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(android.graphics.Color.WHITE)
        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        bitmap.asImageBitmap()
    }

    private suspend fun <T> use(i: Int, fallback: T, block: (PdfRenderer.Page) -> T): T = withContext(Dispatchers.IO) {
        lock.withLock {
            // A single damaged page stays blank instead of ending the book.
            if (closed) fallback else runCatching { pdf.openPage(i).use(block) }.getOrDefault(fallback)
        }
    }

    override fun close() {
        CoroutineScope(Dispatchers.IO).launch { lock.withLock { if (!closed) { closed = true; runCatching { pdf.close() } } } }
    }

    private companion object { const val MAX_PIXELS = 14_000_000f }
}

/** White paper becomes the dark page and black ink the warm one. */
private val nightInk = ColorFilter.colorMatrix(
    ColorMatrix().apply {
        val from = NightInk
        val to = NightPage
        for ((row, a, b) in listOf(Triple(0, from.red, to.red), Triple(1, from.green, to.green), Triple(2, from.blue, to.blue))) {
            this[row, 0] = .3f * (b - a)
            this[row, 1] = .59f * (b - a)
            this[row, 2] = .11f * (b - a)
            this[row, 3] = 0f
            this[row, 4] = a * 255
        }
    },
)

@Composable
fun PdfReader(pages: PdfPages, book: Book, rtl: Boolean, night: Boolean, place: Place, save: (String) -> Unit, onCenterTap: () -> Unit) {
    val start = (book.position?.toIntOrNull() ?: 0).coerceIn(0, pages.count - 1)
    val pager = rememberPagerState(start) { pages.count }
    val scope = rememberCoroutineScope()
    var zoomedIn by remember { mutableStateOf(false) }
    LaunchedEffect(pager) {
        place.jump = { p -> scope.launch { pager.scrollToPage((p * (pages.count - 1)).roundToInt()) } }
        snapshotFlow { pager.settledPage }.collect {
            place.progress = if (pages.count > 1) it / (pages.count - 1f) else 1f
            save(it.toString())
        }
    }
    CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
        HorizontalPager(pager, Modifier.fillMaxSize(), userScrollEnabled = !zoomedIn, beyondViewportPageCount = 1, key = { it }) { i ->
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                PdfPage(pages, i, pager.settledPage == i, night, { if (pager.settledPage == i) zoomedIn = it }, onCenterTap)
            }
        }
    }
}

@Composable
private fun PdfPage(pages: PdfPages, i: Int, current: Boolean, night: Boolean, onZoomed: (Boolean) -> Unit, onCenterTap: () -> Unit) =
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds(), Alignment.Center) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        var shape by remember { mutableFloatStateOf(0f) }
        var image by remember { mutableStateOf<ImageBitmap?>(null) }
        var scale by remember { mutableFloatStateOf(1f) }
        var pan by remember { mutableStateOf(Offset.Zero) }
        val scope = rememberCoroutineScope()
        // Page size on screen before zooming.
        val pageW = if (shape == 0f) w else minOf(w, h / shape)
        val pageH = pageW * shape

        fun move(newScale: Float, newPan: Offset) {
            scale = newScale.coerceIn(1f, 6f)
            val mx = ((pageW * scale - w) / 2).coerceAtLeast(0f)
            val my = ((pageH * scale - h) / 2).coerceAtLeast(0f)
            pan = Offset(newPan.x.coerceIn(-mx, mx), newPan.y.coerceIn(-my, my))
        }

        LaunchedEffect(i) { shape = pages.shape(i) }
        LaunchedEffect(shape, w, h) { if (shape > 0f) image = pages.render(i, pageW.roundToInt()) }
        // Once the fingers rest, draw again at the new size so the letters are sharp.
        LaunchedEffect(scale, shape) {
            if (shape == 0f || image == null) return@LaunchedEffect
            delay(220)
            pages.render(i, (pageW * scale).roundToInt())?.let { image = it }
        }
        LaunchedEffect(scale > 1.01f, current) { if (current) onZoomed(scale > 1.01f) }
        LaunchedEffect(current) { if (!current) move(1f, Offset.Zero) }

        val description = stringResource(R.string.page_of, i + 1, pages.count)
        Box(
            Modifier.fillMaxSize()
                .pointerInput(shape, w, h) {
                    detectTapGestures(
                        onDoubleTap = { at ->
                            scope.launch {
                                val from = scale
                                val fromPan = pan
                                val to = if (from > 1.01f) 1f else 2.5f
                                // Keeps the tapped spot under the finger.
                                val toPan = if (to == 1f) Offset.Zero else (at - Offset(w / 2, h / 2)) * (1 - to)
                                Animatable(0f).animateTo(1f, tween(260)) { move(from + (to - from) * value, fromPan + (toPan - fromPan) * value) }
                            }
                        },
                        onTap = { if (it.x in w * .25f..w * .75f && it.y in h * .2f..h * .8f) onCenterTap() },
                    )
                }
                .pointerInput(shape, w, h) {
                    zoomAndPan({ scale > 1.01f }) { centroid, drag, zoom ->
                        val s = (scale * zoom).coerceIn(1f, 6f)
                        val c = centroid - Offset(w / 2, h / 2)
                        move(s, c - (c - pan) * (s / scale) + drag)
                    }
                },
            Alignment.Center,
        ) {
            image?.let {
                Image(
                    it, description,
                    Modifier.aspectRatio(1 / shape.coerceAtLeast(.01f)).graphicsLayer { scaleX = scale; scaleY = scale; translationX = pan.x; translationY = pan.y },
                    contentScale = ContentScale.FillBounds, colorFilter = if (night) nightInk else null, filterQuality = FilterQuality.Medium,
                )
            }
        }
    }

/** Two fingers always zoom; one finger pans only when already zoomed, so paging still works. */
private suspend fun PointerInputScope.zoomAndPan(zoomed: () -> Boolean, onMove: (centroid: Offset, pan: Offset, zoom: Float) -> Unit) = awaitEachGesture {
    awaitFirstDown(requireUnconsumed = false)
    var moved = Offset.Zero
    do {
        val event = awaitPointerEvent()
        val fingers = event.changes.count { it.pressed }
        if (fingers >= 2 || (zoomed() && fingers == 1)) {
            val pan = event.calculatePan()
            moved += pan
            if (fingers >= 2 || moved.getDistance() > viewConfiguration.touchSlop) {
                onMove(event.calculateCentroid(), pan, event.calculateZoom())
                event.changes.forEach { if (it.positionChanged()) it.consume() }
            }
        }
    } while (event.changes.any { it.pressed })
}

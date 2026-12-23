package com.hanisul.librarium.reader

import android.graphics.Bitmap
import android.graphics.PointF
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import java.io.ByteArrayInputStream
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentContainerView
import androidx.fragment.app.FragmentManager
import com.hanisul.librarium.MainActivity
import com.hanisul.librarium.data.Book
import com.hanisul.librarium.data.Settings
import com.hanisul.librarium.data.isRtl
import com.hanisul.librarium.data.letters
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.readium.r2.navigator.epub.EpubNavigatorFactory
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.navigator.epub.EpubPreferences
import org.readium.r2.navigator.input.InputListener
import org.readium.r2.navigator.input.TapEvent
import org.readium.r2.navigator.preferences.Color
import org.readium.r2.navigator.preferences.ReadingProgression
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.epub.EpubLayout
import org.readium.r2.shared.publication.presentation.presentation
import org.readium.r2.shared.publication.services.locateProgression
import org.readium.r2.shared.util.AbsoluteUrl
import java.io.File
import kotlin.math.roundToInt

/** [rtl] is the side the pages turn from; [dressed] is a temporary file behind the book, removed with it. */
class EpubBook(val publication: Publication, val rtl: Boolean, private val dressed: File? = null) : AutoCloseable {
    override fun close() { publication.close(); dressed?.delete() }
}

/**
 * Books often declare the wrong language, or none, so the text itself is asked first: whichever script most of the
 * opening chapters is written in.
 */
suspend fun readsRtl(publication: Publication, book: Book): Boolean {
    var right = 0
    var left = 0
    for (link in publication.readingOrder.take(12)) {
        val html = publication.get(link)?.let { page -> page.read().getOrNull().also { page.close() } }?.let { String(it) } ?: continue
        val (r, l) = letters(html.substringAfter("<body").replace(NOT_TEXT, " "))
        right += r
        left += l
        if (right + left > 3000) break
    }
    if (right + left >= 40) return right > left
    val language = book.language?.substringBefore('-')?.lowercase()
    return isRtl(book.title) || language in setOf("ar", "ara", "fa", "fas", "per", "ur", "urd", "he", "heb", "ps", "ckb", "ug", "yi", "sd", "dv")
}

private val NOT_TEXT = Regex("<(style|script)\\b.*?</\\1>|<[^>]*>|&[#\\w]+;", RegexOption.DOT_MATCHES_ALL)

@OptIn(ExperimentalReadiumApi::class)
private fun preferences(settings: Settings, rtl: Boolean) = EpubPreferences(
    backgroundColor = Color(pageColor(settings.night).toArgb()),
    textColor = Color(inkColor(settings.night).toArgb()),
    fontSize = settings.fontScale.toDouble(),
    readingProgression = if (rtl) ReadingProgression.RTL else ReadingProgression.LTR,
    scroll = false,
)

/**
 * A new letter size moves the text to other pages. The first word in view is remembered before and its page is shown after.
 * Several quick changes in a row keep the word of the first one, so the place does not creep.
 */
private const val HOLD_WORD = """(function () {
  var s = document.scrollingElement, h = window.__held;
  if (h && (h.pending || Math.abs(h.at - s.scrollLeft) < 3)) { h.pending = true; return; }
  window.__held = null;
  var w = window.innerWidth;
  for (var y = 4; y < window.innerHeight; y += 8) for (var k = 1; k < 8; k++) {
    var r = document.caretRangeFromPoint(w * k / 8, y);
    if (!r || r.startContainer.nodeType !== 3) continue;
    var n = r.startContainer, o = Math.max(0, Math.min(r.startOffset, n.length - 1));
    r.setStart(n, o); r.setEnd(n, Math.min(o + 1, n.length));
    var b = r.getBoundingClientRect();
    if (b.width > 0 && b.left >= 0 && b.right <= w && b.bottom > 0) { window.__held = { range: r, pending: true }; return; }
  }
})()"""
private fun backToWord(percent: Int) = """(function () {
  var s = document.scrollingElement, h = window.__held;
  if (!h) return true;
  var now = parseFloat(document.documentElement.style.getPropertyValue('--USER__fontSize')) || 100;
  if (Math.abs(now - $percent) > 1) return false;
  var b = h.range.getBoundingClientRect();
  var w = Android.getViewportWidth() / window.devicePixelRatio;
  s.scrollLeft = Math.floor((window.scrollX + b.left + b.width / 2) / w) * w;
  h.at = s.scrollLeft; h.pending = false;
  return true;
})()"""

const val READER_TAG = "epub"

/**
 * Android may kill the process that draws the pages (low memory, or a crash in it) and by default takes the app down too.
 * This keeps Readium's own client working and only adds the answer "handled", so the book can be reopened where it was.
 */
private class SturdyClient(private val inner: WebViewClient, private val onGone: () -> Unit) : WebViewClient() {
    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean { onGone(); return true }
    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = inner.shouldOverrideUrlLoading(view, request)
    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
        // The app may go online for its updates, but a book never may: what is not in the book does not exist.
        inner.shouldInterceptRequest(view, request)
            ?: if (request.url.scheme?.startsWith("http") == true) WebResourceResponse("text/plain", "utf-8", 404, "Not in the book", emptyMap(), ByteArrayInputStream(ByteArray(0))) else null
    override fun shouldOverrideKeyEvent(view: WebView, event: KeyEvent) = inner.shouldOverrideKeyEvent(view, event)
    override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) = inner.onPageStarted(view, url, favicon)
    override fun onPageFinished(view: WebView, url: String?) = inner.onPageFinished(view, url)
}

@Composable
fun EpubReader(book: EpubBook, record: Book, settings: Settings, place: Place, save: (String) -> Unit, onFail: () -> Unit, onCenterTap: () -> Unit) {
    var position by remember { mutableStateOf(record.position) }
    var falls by remember { mutableIntStateOf(0) }
    key(falls) {
        EpubPages(book, position, book.rtl, settings, place, { position = it; save(it) }, { if (falls < 3) falls++ else onFail() }, onCenterTap)
    }
}

@OptIn(ExperimentalReadiumApi::class)
@Composable
private fun EpubPages(
    book: EpubBook, position: String?, rtl: Boolean, settings: Settings, place: Place,
    save: (String) -> Unit, onGone: () -> Unit, onCenterTap: () -> Unit,
) {
    val activity = LocalContext.current as MainActivity
    val scope = rememberCoroutineScope()
    val container = remember { View.generateViewId() }
    var navigator by remember { mutableStateOf<EpubNavigatorFragment?>(null) }
    val tap by rememberUpdatedState(onCenterTap)

    val turn by rememberUpdatedState { way: Int ->
        val forward = (way > 0) != rtl
        if (forward) navigator?.goForward(animated = true) else navigator?.goBackward(animated = true)
        Unit
    }
    AndroidView({
        PageFrame(it) { way -> turn(way) }.apply {
            enabledForBook = book.publication.metadata.presentation.layout != EpubLayout.FIXED
            addView(FragmentContainerView(it).apply { id = container })
        }
    }, Modifier.fillMaxSize())
    DisposableEffect(book) {
        val fragments = activity.supportFragmentManager
        val start = position?.let { runCatching { Locator.fromJSON(JSONObject(it)) }.getOrNull() }
        val factory = EpubNavigatorFactory(book.publication).createFragmentFactory(
            initialLocator = start,
            initialPreferences = preferences(settings, rtl),
            listener = object : EpubNavigatorFragment.Listener {
                // The app is offline: links leading out of the book do nothing.
                override fun onExternalLinkActivated(url: AbsoluteUrl) = Unit
            },
            configuration = EpubNavigatorFragment.Configuration { shouldApplyInsetsPadding = false },
        )
        val fragment = factory.instantiate(activity.classLoader, EpubNavigatorFragment::class.java.name) as EpubNavigatorFragment
        var gone = false
        val sturdy = object : FragmentManager.FragmentLifecycleCallbacks() {
            override fun onFragmentViewCreated(fm: FragmentManager, f: Fragment, v: View, state: Bundle?) {
                if (f === fragment) return
                // Several pages share one process, so the news arrives once per page; act on the first only.
                for (web in v.webViews()) {
                    web.settings.blockNetworkLoads = true
                    web.webViewClient = SturdyClient(web.webViewClient) { if (!gone) { gone = true; web.post { onGone() } } }
                }
            }
        }
        fragments.registerFragmentLifecycleCallbacks(sturdy, true)
        fragments.beginTransaction().replace(container, fragment, READER_TAG).commitNowAllowingStateLoss()
        navigator = fragment
        fragment.addInputListener(object : InputListener {
            override fun onTap(event: TapEvent): Boolean {
                val view = fragment.view ?: return false
                val p: PointF = event.point
                if (p.x !in view.width * .25f..view.width * .75f || p.y !in view.height * .2f..view.height * .8f) return false
                tap()
                return true
            }
        })
        onDispose {
            navigator = null
            fragments.unregisterFragmentLifecycleCallbacks(sturdy)
            if (!fragments.isDestroyed) fragments.beginTransaction().remove(fragment).commitNowAllowingStateLoss()
        }
    }
    var laidOutAt by remember { mutableFloatStateOf(settings.fontScale) }
    LaunchedEffect(navigator, settings.night, settings.fontScale) {
        val nav = navigator ?: return@LaunchedEffect
        val resized = laidOutAt != settings.fontScale
        if (resized) nav.evaluateJavascript(HOLD_WORD)
        laidOutAt = settings.fontScale
        nav.submitPreferences(preferences(settings, rtl))
        if (!resized) return@LaunchedEffect
        // The page applies the new size in its own time, and may still nudge itself once after.
        val back = backToWord((settings.fontScale * 100).roundToInt())
        for (i in 0 until 60) { if (nav.evaluateJavascript(back) == "true") break; delay(50) }
        delay(200)
        nav.evaluateJavascript(back)
    }
    LaunchedEffect(navigator) {
        val nav = navigator ?: return@LaunchedEffect
        place.jump = { p -> scope.launch { book.publication.locateProgression(p.toDouble())?.let { nav.go(it, animated = false) } } }
        nav.currentLocator.collect {
            place.progress = (it.locations.totalProgression ?: 0.0).toFloat()
            save(it.toJSON().toString())
        }
    }
}

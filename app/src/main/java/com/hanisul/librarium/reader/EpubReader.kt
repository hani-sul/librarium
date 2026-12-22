package com.hanisul.librarium.reader

import android.graphics.PointF
import android.view.View
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.fragment.app.FragmentContainerView
import com.hanisul.librarium.MainActivity
import com.hanisul.librarium.data.Book
import com.hanisul.librarium.data.Settings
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
import org.readium.r2.shared.publication.services.locateProgression
import org.readium.r2.shared.util.AbsoluteUrl

class EpubBook(val publication: Publication) : AutoCloseable {
    override fun close() = publication.close()
}

@OptIn(ExperimentalReadiumApi::class)
private fun preferences(settings: Settings, rtl: Boolean) = EpubPreferences(
    backgroundColor = Color(pageColor(settings.night).toArgb()),
    textColor = Color(inkColor(settings.night).toArgb()),
    fontSize = settings.fontScale.toDouble(),
    readingProgression = if (rtl) ReadingProgression.RTL else ReadingProgression.LTR,
    scroll = false,
)

const val READER_TAG = "epub"

@OptIn(ExperimentalReadiumApi::class)
@Composable
fun EpubReader(book: EpubBook, record: Book, rtl: Boolean, settings: Settings, place: Place, save: (String) -> Unit, onCenterTap: () -> Unit) {
    val activity = LocalContext.current as MainActivity
    val scope = rememberCoroutineScope()
    val container = remember { View.generateViewId() }
    var navigator by remember { mutableStateOf<EpubNavigatorFragment?>(null) }
    val tap by rememberUpdatedState(onCenterTap)

    AndroidView({ FragmentContainerView(it).apply { id = container } }, Modifier.fillMaxSize())
    DisposableEffect(book) {
        val fragments = activity.supportFragmentManager
        val start = record.position?.let { runCatching { Locator.fromJSON(JSONObject(it)) }.getOrNull() }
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
            if (!fragments.isDestroyed) fragments.beginTransaction().remove(fragment).commitNowAllowingStateLoss()
        }
    }
    LaunchedEffect(navigator, settings.night, settings.fontScale) { navigator?.submitPreferences(preferences(settings, rtl)) }
    LaunchedEffect(navigator) {
        val nav = navigator ?: return@LaunchedEffect
        place.jump = { p -> scope.launch { book.publication.locateProgression(p.toDouble())?.let { nav.go(it, animated = false) } } }
        nav.currentLocator.collect {
            place.progress = (it.locations.totalProgression ?: 0.0).toFloat()
            save(it.toJSON().toString())
        }
    }
}

package com.hanisul.librarium

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION
import android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES
import android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hanisul.librarium.reader.READER_TAG
import com.hanisul.librarium.reader.ReaderScreen
import com.hanisul.librarium.room.RoomScreen
import com.hanisul.librarium.ui.Doors
import com.hanisul.librarium.ui.SheetHost
import kotlinx.coroutines.delay
import org.readium.r2.navigator.epub.EpubNavigatorFragment

class MainActivity : FragmentActivity() {
    private val model: AppModel by viewModels()
    private var lastTouch = 0L
    private var thenPick = false

    private val picker = registerForActivityResult(OpenMultipleDocuments()) { model.picked(it) }
    private val access = registerForActivityResult(StartActivityForResult()) { accessAnswered() }
    private val oldAccess = registerForActivityResult(RequestMultiplePermissions()) { accessAnswered() }
    private val installAccess = registerForActivityResult(StartActivityForResult()) {
        // Some Android versions close the app when this is allowed: then the release has to be asked for again.
        if (model.app.updates.mayInstall()) (model.sheet as? Sheet.MayInstall)?.let { model.getUpdate(it.release) } ?: model.lookNow()
    }
    private val backupTo = registerForActivityResult(CreateDocument("application/zip")) { model.saveBackup(it) }
    private val backupFrom = registerForActivityResult(OpenDocument()) { model.restoreBackup(it) }

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        Language.configuration(base)?.let(::applyOverrideConfiguration)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // The system may bring back an EPUB page it saved; it can't live without its book, and ReaderScreen makes a new one.
        if (savedInstanceState != null) supportFragmentManager.fragmentFactory = EpubNavigatorFragment.createDummyFactory()
        super.onCreate(savedInstanceState)
        supportFragmentManager.findFragmentByTag(READER_TAG)?.let { supportFragmentManager.beginTransaction().remove(it).commitNow() }
        thenPick = savedInstanceState?.getBoolean("thenPick") ?: false

        val clear = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(clear, clear)
        hideStatusBar()
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        // The window takes its direction from the phone's language, not from the one chosen here.
        window.decorView.layoutDirection = android.text.TextUtils.getLayoutDirectionFromLocale(resources.configuration.locales[0])
        val doors = Doors(
            pick = ::pick,
            askAccess = ::askAccess,
            saveBackup = { if (model.books.value.isNullOrEmpty()) model.sheet = Sheet.Message(listOf(Note.Text(R.string.backup_empty))) else backupTo.launch("Librarium.zip") },
            restoreBackup = { backupFrom.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) },
            language = { Language.choose(this, it) },
            allowInstall = { runCatching { installAccess.launch(Intent(ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName"))) } },
            link = { runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(it))) } },
        )
        setContent {
            val books by model.books.collectAsStateWithLifecycle()
            val settings by model.settings.collectAsStateWithLifecycle()
            val reading by model.reading.collectAsStateWithLifecycle()
            val free = reading == null && model.sheet == null && model.ready && books != null
            LaunchedEffect(model.offered, free) { if (model.offered != null && free) { delay(1500); model.showOffered() } }
            Box(Modifier.fillMaxSize()) {
                RoomScreen(model, books.orEmpty(), books != null, settings, covered = reading != null)
                if (reading == null) SheetHost(model, books.orEmpty(), settings, doors)
                AnimatedContent(
                    reading.takeIf { model.ready }, label = "reader",
                    transitionSpec = { (if (targetState != null) fadeIn(tween(80)) else EnterTransition.None) togetherWith fadeOut(tween(260)) },
                ) { id -> if (id != null) ReaderScreen(model, id, settings) else Box(Modifier) }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        model.lookDaily()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("thenPick", thenPick)
    }

    /** The phone's clock and notices have no place in the room; a swipe from the top still brings them for a moment. */
    private fun hideStatusBar() = WindowCompat.getInsetsController(window, window.decorView).run {
        systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        hide(WindowInsetsCompat.Type.statusBars())
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideStatusBar()
    }

    override fun onUserInteraction() = touched()
    fun touched() { lastTouch = SystemClock.elapsedRealtime() }
    fun idleMillis() = SystemClock.elapsedRealtime() - lastTouch

    private fun pick() {
        model.sheet = null
        runCatching { picker.launch(arrayOf("application/pdf", "application/epub+zip", "text/plain", "application/vnd.comicbook+zip", "application/x-cbz", "application/octet-stream")) }
    }

    private fun askAccess(thenPick: Boolean) {
        this.thenPick = thenPick
        if (Build.VERSION.SDK_INT >= 30) {
            val mine = Intent(ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName"))
            runCatching { access.launch(mine) }.onFailure { access.launch(Intent(ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
        } else oldAccess.launch(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE))
    }

    private fun accessAnswered() {
        when {
            !model.app.files.hasAccess() -> model.sheet = Sheet.Message(listOf(Note.Text(R.string.permission_denied)))
            thenPick -> pick()
            else -> model.sheet = null
        }
    }
}

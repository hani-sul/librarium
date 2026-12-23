package com.hanisul.librarium

import android.app.Application
import android.media.MediaScannerConnection
import android.net.Uri
import android.provider.DocumentsContract
import android.webkit.WebStorage
import android.webkit.WebView
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.hanisul.librarium.data.Backup
import com.hanisul.librarium.data.Book
import com.hanisul.librarium.data.BookFault
import com.hanisul.librarium.data.Draft
import com.hanisul.librarium.data.Fault
import com.hanisul.librarium.data.Files
import com.hanisul.librarium.data.Format
import com.hanisul.librarium.data.LibraryDb
import com.hanisul.librarium.data.Prefs
import com.hanisul.librarium.data.Returned
import com.hanisul.librarium.data.Settings
import com.hanisul.librarium.data.Sort
import com.hanisul.librarium.data.Updates
import com.hanisul.librarium.data.Release
import com.hanisul.librarium.data.BadUpdate
import com.hanisul.librarium.data.Vault
import com.hanisul.librarium.data.pickCover
import com.hanisul.librarium.data.sortedFor
import com.hanisul.librarium.room.BookArt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.time.LocalDate

class App : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val db by lazy { LibraryDb.open(this) }
    val prefs by lazy { Prefs(this) }
    val files by lazy { Files(this) }
    val art by lazy { BookArt(this) }
    val sounds by lazy { SoundBox(this) }
    val updates by lazy { Updates(this) }
    val vault by lazy {
        Vault(File(filesDir, "books"), db.dao, files::downloads, files::uriExists, { path ->
            MediaScannerConnection.scanFile(this, arrayOf(path), null, null)
        })
    }
    /** One file operation at a time. */
    val fileLock = Mutex()
}

/** Text for the user, resolved when shown so it follows the language. */
sealed interface Note {
    data class Text(@param:StringRes val id: Int, val arg: String? = null) : Note
    data class Count(@param:PluralsRes val id: Int, val n: Int) : Note
}

sealed interface Sheet {
    data object Window : Sheet
    data object Search : Sheet
    data object Sorting : Sheet
    data class Permission(val thenPick: Boolean) : Sheet
    data class Naming(val drafts: List<Draft>) : Sheet
    data object Settings : Sheet
    data class BookMenu(val id: String) : Sheet
    data object Watch : Sheet
    data object EmptyShelves : Sheet
    data object Plaque : Sheet
    data object Guide : Sheet
    data class Update(val release: Release) : Sheet
    /** Android wants the reader's leave before an app may install its update. */
    data class MayInstall(val release: Release) : Sheet
    data object Downloading : Sheet
    data class Busy(@param:StringRes val text: Int) : Sheet
    data class Message(val notes: List<Note>) : Sheet
}

/** Sheets that hang from the open window. */
val Sheet?.fromWindow get() = this is Sheet.Window || this is Sheet.Search || this is Sheet.Sorting || (this is Sheet.Permission && thenPick) || this is Sheet.Naming

@OptIn(ExperimentalCoroutinesApi::class)
class AppModel(application: Application, private val saved: SavedStateHandle) : AndroidViewModel(application) {
    val app = application as App
    private val dao = app.db.dao

    private val _settings = MutableStateFlow<Settings?>(null)
    val settings = _settings.map { it ?: Settings() }.stateIn(viewModelScope, SharingStarted.Eagerly, Settings())

    /** Shelved books in the chosen order; null until loaded. */
    val books = combine(dao.watchBooks(), _settings) { b, s -> s?.let { b.sortedFor(it.sort) } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val today = MutableStateFlow(LocalDate.now().toEpochDay())
    val secondsToday = today.flatMapLatest { dao.watchSeconds(it) }.map { it ?: 0 }.stateIn(viewModelScope, SharingStarted.Eagerly, 0L)

    var sheet by mutableStateOf<Sheet?>(null)
    var ready by mutableStateOf(false)
        private set
    /** The book being read; survives the system closing the app. */
    val reading = saved.getStateFlow<String?>("reading", null)
    /** Ids of books that should drop onto their shelf. */
    val dropping = mutableStateListOf<String>()
    var highlighted by mutableStateOf<String?>(null)

    init {
        viewModelScope.launch {
            _settings.value = app.prefs.settings.first().also { app.sounds.enabled = it.sounds }
            withContext(Dispatchers.IO + NonCancellable) {
                app.fileLock.withLock {
                    if (reading.value == null) runCatching { app.files.clearReading() }
                    runCatching { app.files.clearIncoming() }
                    runCatching { app.updates.tidy() }
                    runCatching { app.vault.recover() }
                    runCatching { shelveStrays() }
                }
            }
            ready = true
        }
    }

    fun update(change: (Settings) -> Settings) {
        val next = change(_settings.value ?: return)
        _settings.value = next
        app.sounds.enabled = next.sounds
        app.scope.launch { app.prefs.save(next) }
    }

    // --- Updates ---

    /** Found by the daily look; shown as soon as nothing else is on screen. */
    var offered by mutableStateOf<Release?>(null)
        private set
    /** 0..1 of the update file. */
    var progress by mutableFloatStateOf(0f)
        private set
    private var looking: Job? = null
    private var updating: Job? = null
    private fun day() = LocalDate.now().toEpochDay()

    /** Once a day, when the app is opened. Without a connection it says nothing and tries again next time. */
    fun lookDaily() {
        if (looking?.isActive == true || updating?.isActive == true || offered != null || sheet is Sheet.Update) return
        looking = viewModelScope.launch {
            if (app.prefs.updateDay() == day()) return@launch
            val found = try { app.updates.latest() } catch (_: IOException) { return@launch }
            if (found == null) app.prefs.setUpdateDay(day()) else offered = found
        }
    }

    fun showOffered() {
        sheet = Sheet.Update(offered ?: return)
        offered = null
        viewModelScope.launch { app.prefs.setUpdateDay(day()) }
    }

    fun lookNow() {
        looking?.cancel()
        sheet = Sheet.Busy(R.string.busy_checking)
        viewModelScope.launch {
            sheet = try {
                val found = app.updates.latest()
                offered = null
                if (found != null) Sheet.Update(found) else { app.prefs.setUpdateDay(day()); Sheet.Message(listOf(Note.Text(R.string.update_none, app.updates.version))) }
            } catch (_: IOException) { Sheet.Message(listOf(Note.Text(R.string.update_offline))) }
        }
    }

    fun later() {
        sheet = null
        viewModelScope.launch { app.prefs.setUpdateDay(day()) }
    }

    fun getUpdate(release: Release) {
        if (!app.updates.mayInstall()) { sheet = Sheet.MayInstall(release); return }
        progress = 0f
        sheet = Sheet.Downloading
        val before = updating
        updating = viewModelScope.launch {
            // A stopped download may still be waiting for the network, and clears the folder when it ends.
            before?.cancelAndJoin()
            try {
                val file = app.updates.download(release) { progress = it }
                sheet = Sheet.Busy(R.string.busy_installing)
                if (!app.updates.install(file) { sheet = null }) sheet = Sheet.Message(listOf(Note.Text(R.string.err_update_install)))
                else if (sheet is Sheet.Busy) sheet = null
            } catch (e: CancellationException) { throw e
            } catch (_: BadUpdate) { sheet = Sheet.Message(listOf(Note.Text(R.string.err_update_broken)))
            } catch (_: IOException) { sheet = Sheet.Message(listOf(Note.Text(R.string.err_update_download))) }
        }
    }

    fun stopUpdate() { updating?.cancel(); sheet = null }

    fun refreshDay() { today.value = LocalDate.now().toEpochDay() }

    // --- Adding ---

    fun pressAdd(pick: () -> Unit) {
        if (app.files.hasAccess()) pick() else sheet = Sheet.Permission(thenPick = true)
    }

    fun picked(uris: List<Uri>) {
        if (uris.isEmpty()) return
        sheet = Sheet.Busy(R.string.busy_reading)
        viewModelScope.launch {
            val drafts = mutableListOf<Draft>()
            val notes = mutableListOf<Note>()
            withContext(Dispatchers.IO) {
                for (uri in uris.distinct()) try {
                    drafts += app.files.prepare(uri)
                } catch (e: BookFault) {
                    notes += note(e)
                }
            }
            pendingNotes = notes
            sheet = if (drafts.isNotEmpty()) Sheet.Naming(drafts) else Sheet.Message(notes)
        }
    }

    private var pendingNotes = listOf<Note>()

    fun cancelNaming(drafts: List<Draft>) {
        drafts.forEach { d ->
            app.files.discard(d)
            d.uri?.let(app.files::releaseUri)
        }
        sheet = pendingNotes.takeIf { it.isNotEmpty() }?.let { Sheet.Message(it) }
        pendingNotes = emptyList()
    }

    fun shelve(drafts: List<Pair<Draft, String>>) {
        sheet = Sheet.Busy(R.string.busy_moving)
        val notes = pendingNotes.toMutableList()
        pendingNotes = emptyList()
        // Outlives the screen: a move that has begun should finish.
        app.scope.launch {
            val added = mutableListOf<String>()
            withContext(Dispatchers.IO) {
                app.fileLock.withLock {
                    val sort = settings.value.sort
                    for ((draft, title) in drafts) try {
                        val all = dao.books()
                        val now = maxOf(System.currentTimeMillis(), (all.maxOfOrNull { it.addedAt } ?: 0) + 1)
                        val shelved = all.sortedFor(sort)
                        val trial = Book(draft.id, title, draft.format, 0, now, originalName = "", moved = false, sha256 = "", size = 0)
                        val cover = pickCover(shelved, (all + trial).sortedFor(sort).indexOf(trial))
                        val book = app.vault.add(draft, title, cover, now)
                        added += book.id
                        if (!book.moved) notes += Note.Text(R.string.note_original_kept, title)
                    } catch (e: Exception) {
                        app.files.discard(draft)
                        draft.uri?.let(app.files::releaseUri)
                        val full = e is IOException && app.filesDir.usableSpace < (draft.path?.let { File(it).length() } ?: 0) + 8_000_000
                        notes += Note.Text(if (full) R.string.err_space else R.string.err_move, title)
                    }
                }
            }
            dropping += added
            sheet = notes.takeIf { it.isNotEmpty() }?.let { Sheet.Message(it) }
        }
    }

    private suspend fun shelveStrays() {
        for (file in app.vault.strays()) {
            val format = Format.entries.first { it.ext == file.extension }
            val title = when (format) {
                Format.PDF -> com.hanisul.librarium.data.PdfTitle.read(file)
                Format.EPUB -> runCatching { app.files.openEpub(file, file.name).let { p -> p.metadata.title.also { p.close() } } }.getOrNull()
                Format.CBZ, Format.TXT -> null
            } ?: file.nameWithoutExtension.take(8)
            val name = title.replace('/', '_').take(80) + ".${format.ext}"
            val all = dao.books()
            dao.insert(
                Book(
                    id = file.nameWithoutExtension, title = title, format = format, cover = pickCover(all.sortedFor(Sort.ADDED), all.size),
                    addedAt = System.currentTimeMillis(), originalName = name, originalPath = File(app.files.downloads(), name).path,
                    moved = true, sha256 = Vault.sha(file), size = file.length(),
                ),
            )
        }
    }

    // --- Book menu ---

    fun rename(id: String, title: String) = viewModelScope.launch { if (title.isNotBlank()) dao.rename(id, title.trim()) }
    fun setTurning(id: String, side: String) = viewModelScope.launch { dao.setLanguage(id, side) }
    fun recolor(id: String, cover: Int) = viewModelScope.launch { dao.setCover(id, cover) }

    fun delete(book: Book) {
        if (!app.files.hasAccess()) { sheet = Sheet.Permission(thenPick = false); return }
        sheet = Sheet.Busy(R.string.busy_returning)
        app.scope.launch {
            val note = try {
                val result = withContext(Dispatchers.IO) { app.fileLock.withLock { app.vault.remove(book) } }
                book.originalUri?.let(app.files::releaseUri)
                if (book.format.flows) forgetWebData()
                went(result, book)
            } catch (e: Exception) {
                Note.Text(R.string.err_return, book.title)
            }
            sheet = note?.let { Sheet.Message(listOf(it)) }
        }
    }

    private fun went(result: Returned, book: Book): Note? = when (result) {
        Returned.TO_DOWNLOADS -> Note.Text(R.string.note_to_downloads, book.title)
        Returned.PLACE_LOST -> Note.Text(R.string.note_place_lost, book.title)
        else -> null
    }

    /** Takes every book off the shelves and puts its file back where it came from. */
    fun deleteAll() {
        if (!app.files.hasAccess()) { sheet = Sheet.Permission(thenPick = false); return }
        sheet = Sheet.Busy(R.string.busy_returning_all)
        app.scope.launch {
            val notes = mutableListOf<Note>()
            var gone = 0
            withContext(Dispatchers.IO) {
                app.fileLock.withLock {
                    for (book in dao.books()) try {
                        went(app.vault.remove(book), book)?.let { notes += it }
                        book.originalUri?.let(app.files::releaseUri)
                        gone++
                    } catch (e: Exception) {
                        notes += Note.Text(R.string.err_return, book.title)
                    }
                }
            }
            forgetWebData()
            if (gone > 0) notes.add(0, Note.Count(R.plurals.all_returned, gone))
            sheet = notes.takeIf { it.isNotEmpty() }?.let { Sheet.Message(it) }
        }
    }

    /** The EPUB page view may have cached pictures or storage of the deleted book. */
    private fun forgetWebData() {
        runCatching {
            WebStorage.getInstance().deleteAllData()
            WebView(app).apply { clearCache(true); destroy() }
        }
    }

    // --- Backup ---

    fun saveBackup(uri: Uri?) {
        if (uri == null) return
        sheet = Sheet.Busy(R.string.busy_backup)
        app.scope.launch {
            val ok = withContext(Dispatchers.IO) {
                app.fileLock.withLock {
                    runCatching {
                        val backup = Backup(app.vault, dao)
                        backup.write(app.contentResolver.openOutputStream(uri, "wt")!!)
                        app.contentResolver.openInputStream(uri)!!.use(backup::verify)
                    }.onFailure {
                        runCatching { DocumentsContract.deleteDocument(app.contentResolver, uri) }
                    }.isSuccess
                }
            }
            sheet = Sheet.Message(listOf(Note.Text(if (ok) R.string.backup_done else R.string.backup_failed)))
        }
    }

    fun restoreBackup(uri: Uri?) {
        if (uri == null) return
        sheet = Sheet.Busy(R.string.busy_restore)
        app.scope.launch {
            val n = withContext(Dispatchers.IO) {
                app.fileLock.withLock { runCatching { app.contentResolver.openInputStream(uri)!!.use { Backup(app.vault, dao).restore(it) } }.getOrNull() }
            }
            sheet = Sheet.Message(
                listOf(
                    when (n) {
                        null -> Note.Text(R.string.restore_failed)
                        0 -> Note.Text(R.string.restore_nothing)
                        else -> Note.Count(R.plurals.restore_done, n)
                    },
                ),
            )
        }
    }

    // --- Reading ---

    fun lastRead(): Book? = books.value?.filter { it.lastReadAt != null }?.maxByOrNull { it.lastReadAt!! }

    fun open(id: String) { saved["reading"] = id }

    fun opened(id: String) { app.scope.launch { dao.setLastRead(id, System.currentTimeMillis()) } }

    fun closeReader(problem: BookFault? = null) {
        saved["reading"] = null
        if (problem != null) sheet = Sheet.Message(listOf(note(problem)))
    }

    fun savePosition(id: String, position: String) { app.scope.launch { dao.setPosition(id, position) } }

    fun addReadingTime(seconds: Long) {
        app.scope.launch { dao.addSeconds(LocalDate.now().toEpochDay(), seconds) }
        refreshDay()
    }

    suspend fun book(id: String) = dao.book(id)

    private fun note(e: BookFault) = Note.Text(
        when (e.fault) {
            Fault.CORRUPT -> R.string.err_corrupt
            Fault.PROTECTED -> R.string.err_protected
            Fault.UNSUPPORTED -> R.string.err_unsupported
            Fault.UNREADABLE -> R.string.err_unreadable
        },
        e.name,
    )
}

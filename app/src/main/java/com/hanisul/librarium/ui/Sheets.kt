package com.hanisul.librarium.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import com.hanisul.librarium.room.RoomFit
import com.hanisul.librarium.room.RoomGeometry
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hanisul.librarium.AppModel
import com.hanisul.librarium.Language
import com.hanisul.librarium.Note
import com.hanisul.librarium.R
import com.hanisul.librarium.Sheet
import com.hanisul.librarium.data.Book
import com.hanisul.librarium.data.Settings
import com.hanisul.librarium.data.Sort
import com.hanisul.librarium.data.matching
import com.hanisul.librarium.data.Release
import com.hanisul.librarium.data.Updates
import com.hanisul.librarium.fromWindow
import com.hanisul.librarium.room.coverImages
import com.hanisul.librarium.room.coverNames
import java.io.File

/** Actions that need the activity. */
class Doors(val pick: () -> Unit, val askAccess: (thenPick: Boolean) -> Unit, val saveBackup: () -> Unit, val restoreBackup: () -> Unit, val language: (String) -> Unit, val allowInstall: () -> Unit, val link: (String) -> Unit)

const val KOFI = "https://ko-fi.com/hanisul/5"
const val SIGNATURE = "https://x.com/hany_sul"
val FONT_RANGE = .7f..2.5f

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SheetHost(model: AppModel, books: List<Book>, settings: Settings, doors: Doors) {
    val current = model.sheet.takeUnless { it is Sheet.Watch }
    // Keeps the last sheet drawn while it leaves.
    var shown by remember { mutableStateOf<Sheet?>(null) }
    val show = remember { Animatable(0f) }
    LaunchedEffect(current) {
        if (current != null) {
            shown = current
            show.animateTo(1f, tween(if (current.fromWindow) 520 else 300, easing = FastOutSlowInEasing))
        } else {
            show.animateTo(0f, tween(260))
            shown = null
        }
    }
    val sheet = shown ?: return
    val close: () -> Unit = {
        when (sheet) {
            is Sheet.Busy, Sheet.Downloading -> Unit
            is Sheet.Update -> model.later()
            is Sheet.Naming -> model.cancelNaming(sheet.drafts)
            else -> model.sheet = null
        }
    }
    BackHandler(enabled = current != null, onBack = close)
    val typing = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val windowBottom = with(LocalConfiguration.current) {
        val fit = RoomFit(screenWidthDp.toFloat(), screenHeightDp.toFloat())
        (fit.y(RoomGeometry.window.bottom) - 34).coerceIn(0f, screenHeightDp * .25f).dp
    }
    val closeText = stringResource(R.string.close)
    // Beside the sheet, not around it: a pressable parent would swallow the sheet's own elements for screen readers.
    Box(
        Modifier.fillMaxSize()
            .clickable(remember { MutableInteractionSource() }, null, enabled = current != null && sheet !is Sheet.Busy && sheet != Sheet.Downloading, onClickLabel = closeText, onClick = close)
            .semantics { contentDescription = closeText },
    )
    Box(
        Modifier.fillMaxSize().drawBehind { drawRect(Color.Black, alpha = (if (sheet.fromWindow) .35f else .5f) * show.value) }
            .windowInsetsPadding(WindowInsets.systemBarsIgnoringVisibility.union(WindowInsets.displayCutout)).imePadding().padding(18.dp)
            // Hangs just under the open window, unless the keyboard needs the room.
            .padding(top = if (sheet.fromWindow && !typing) windowBottom else 0.dp),
        contentAlignment = if (sheet.fromWindow) Alignment.TopCenter else Alignment.Center,
    ) {
        PaperSheet(
            Modifier.widthIn(max = 460.dp).fillMaxWidth(if (sheet is Sheet.BookMenu) .82f else 1f)
                .graphicsLayer {
                    if (sheet.fromWindow) translationY = -(size.height + windowBottom.toPx() + 80.dp.toPx()) * (1 - show.value)
                    else { alpha = show.value; val s = .92f + .08f * show.value; scaleX = s; scaleY = s }
                }
                .pointerInput(Unit) { detectTapGestures { } }
                .animateContentSize()
                .semantics { paneTitle = "Librarium" },
            seed = if (sheet.fromWindow) 4 else 9,
        ) {
            when (sheet) {
                Sheet.Window -> WindowSheet(model, doors)
                Sheet.Search -> SearchSheet(model, books)
                Sheet.Sorting -> SortSheet(model, settings)
                is Sheet.Permission -> PermissionSheet(doors, sheet.thenPick, close)
                is Sheet.Naming -> NamingSheet(model, sheet, close)
                Sheet.Settings -> SettingsSheet(model, settings, doors)
                is Sheet.BookMenu -> books.find { it.id == sheet.id }?.let { BookSheet(model, it) }
                is Sheet.Busy -> Words(stringResource(sheet.text), Modifier.padding(24.dp).semantics { liveRegion = LiveRegionMode.Polite }, 22.sp)
                is Sheet.Message -> MessageSheet(sheet.notes, close)
                Sheet.EmptyShelves -> EmptySheet(model, books.size, close)
                Sheet.Plaque -> PlaqueSheet(model, settings, close)
                Sheet.Guide -> GuideSheet { model.sheet = Sheet.Settings }
                is Sheet.Update -> UpdateSheet(model, sheet.release)
                is Sheet.MayInstall -> {
                    Heading(stringResource(R.string.install_title))
                    Words(stringResource(R.string.install_why), Modifier.padding(vertical = 8.dp), size = 18.sp)
                    Buttons(stringResource(R.string.permission_allow), doors.allowInstall, close)
                }
                Sheet.Downloading -> {
                    Words(stringResource(R.string.downloading, (model.progress * 100).toInt()), Modifier.padding(16.dp).semantics { liveRegion = LiveRegionMode.Polite }, 22.sp)
                    BrassButton(stringResource(R.string.cancel), onClick = model::stopUpdate)
                }
                Sheet.Watch -> Unit
            }
        }
    }
}

@Composable
private fun WindowSheet(model: AppModel, doors: Doors) {
    Choice(stringResource(R.string.add_book)) { model.pressAdd(doors.pick) }
    Flourish()
    Choice(stringResource(R.string.search)) { model.sheet = Sheet.Search }
    Flourish()
    Choice(stringResource(R.string.sort)) { model.sheet = Sheet.Sorting }
}

@Composable
private fun SearchSheet(model: AppModel, books: List<Book>) {
    var query by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Heading(stringResource(R.string.search))
    InkField(query, stringResource(R.string.search_hint), Modifier.focusRequester(focus), ImeAction.Search) { query = it }
    Spacer(Modifier.height(8.dp))
    val found = remember(query, books) { books.matching(query) }
    if (query.isNotBlank() && found.isEmpty()) Words(stringResource(R.string.search_none), Modifier.padding(12.dp), color = FadedInk)
    found.take(40).forEach { book ->
        Choice(book.title) {
            model.sheet = null
            model.highlighted = book.id
        }
    }
}

@Composable
private fun SortSheet(model: AppModel, settings: Settings) {
    Heading(stringResource(R.string.sort))
    for ((sort, name) in listOf(Sort.RECENT to R.string.sort_recent, Sort.ADDED to R.string.sort_added, Sort.NAME to R.string.sort_name)) {
        Choice(stringResource(name), Modifier.semantics { selected = settings.sort == sort }, chosen = settings.sort == sort) {
            model.update { it.copy(sort = sort) }
            model.sheet = null
        }
    }
}

@Composable
private fun PermissionSheet(doors: Doors, thenPick: Boolean, close: () -> Unit) {
    Heading(stringResource(R.string.permission_title))
    Words(stringResource(R.string.permission_why), Modifier.padding(vertical = 8.dp))
    Buttons(stringResource(R.string.permission_allow), { doors.askAccess(thenPick) }, close)
}

@Composable
private fun NamingSheet(model: AppModel, sheet: Sheet.Naming, close: () -> Unit) {
    val names = remember(sheet) { mutableStateListOf(*sheet.drafts.map { it.title }.toTypedArray()) }
    Heading(stringResource(R.string.confirm_titles))
    Words(stringResource(R.string.confirm_titles_note), size = 17.sp, color = FadedInk)
    sheet.drafts.forEachIndexed { i, draft ->
        InkField(names[i], stringResource(R.string.book_name)) { names[i] = it.replace('\n', ' ') }
        if (draft.path == null) Words(stringResource(R.string.copied_note), size = 15.sp, color = FadedInk)
        Spacer(Modifier.height(10.dp))
    }
    Buttons(stringResource(R.string.save), { model.shelve(sheet.drafts.mapIndexed { i, d -> d to names[i].trim() }) }, close, names.all { it.isNotBlank() })
}

@Composable
private fun SettingsSheet(model: AppModel, settings: Settings, doors: Doors) {
    Heading(stringResource(R.string.settings))
    Words(stringResource(R.string.font_size), bold = true)
    FontSizeControl(settings.fontScale, plain = true) { s -> model.update { it.copy(fontScale = s) } }
    Flourish()
    val language = Language.shown(LocalContext.current)
    // Named in both languages, so whoever needs it can find it.
    Words("اللغة  ·  Language", bold = true)
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly) {
        for ((tag, name) in listOf("ar" to "العربية", "en" to "English")) {
            val chosen = language == tag
            Box(
                Modifier.weight(1f).heightIn(min = 48.dp).clickable(role = Role.RadioButton) { doors.language(tag) }.semantics { selected = chosen },
                Alignment.Center,
            ) { Words(name, size = 18.sp, bold = chosen, color = if (chosen) Ink else FadedInk.copy(alpha = .65f)) }
        }
    }
    Flourish()
    val sounds = stringResource(R.string.sounds)
    Row(
        Modifier.fillMaxWidth().height(56.dp).toggleable(settings.sounds, role = Role.Switch) { on -> model.update { it.copy(sounds = on) } }.padding(horizontal = 8.dp),
        Arrangement.SpaceBetween, Alignment.CenterVertically,
    ) {
        Words(sounds, bold = true)
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Words(stringResource(R.string.on), bold = settings.sounds, color = if (settings.sounds) Ink else FadedInk.copy(alpha = .5f))
            Words(stringResource(R.string.off), bold = !settings.sounds, color = if (!settings.sounds) Ink else FadedInk.copy(alpha = .5f))
        }
    }
    Flourish()
    Words(stringResource(R.string.backup), bold = true)
    Row(Modifier.padding(vertical = 6.dp), Arrangement.spacedBy(14.dp)) {
        InkButton(stringResource(R.string.backup_save), onClick = doors.saveBackup)
        InkButton(stringResource(R.string.backup_restore), onClick = doors.restoreBackup)
    }
    Flourish()
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        InkButton(stringResource(R.string.guide), size = 22.sp) { model.sheet = Sheet.Guide }
        InkButton(stringResource(R.string.update), size = 22.sp, onClick = model::lookNow)
    }
    Flourish()
    BrassButton(stringResource(R.string.support), Modifier.padding(top = 4.dp)) { doors.link(KOFI) }
    Row(
        Modifier.padding(top = 4.dp).heightIn(min = 48.dp).clip(RoundedCornerShape(4.dp)).clickable(role = Role.Button) { doors.link(SIGNATURE) }.padding(horizontal = 10.dp),
        Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
    ) {
        val context = LocalContext.current
        val version = remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty() }
        Words(stringResource(R.string.version, version), size = 14.sp, color = FadedInk, maxLines = 1)
        Words("\u2066© 2026\u2069", size = 14.sp, color = FadedInk, maxLines = 1)
        Words(stringResource(R.string.signature), size = 14.sp, bold = true, maxLines = 1, line = TextDecoration.Underline)
    }
}

@Composable
fun FontSizeControl(scale: Float, plain: Boolean = false, ink: Color = Ink, onChange: (Float) -> Unit) {
    fun step(by: Float) = onChange((Math.round((scale + by) * 10) / 10f).coerceIn(FONT_RANGE))
    Row(Modifier.padding(vertical = 6.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        val smaller = stringResource(R.string.smaller)
        val larger = stringResource(R.string.larger)
        val less = scale > FONT_RANGE.start
        val more = scale < FONT_RANGE.endInclusive
        if (plain) InkButton("−", enabled = less, description = smaller, size = 27.sp) { step(-.1f) }
        else BrassButton("−", enabled = less, description = smaller) { step(-.1f) }
        Words("${Math.round(scale * 100)}%", color = ink)
        if (plain) InkButton("+", enabled = more, description = larger, size = 27.sp) { step(.1f) }
        else BrassButton("+", enabled = more, description = larger) { step(.1f) }
    }
}

@Composable
private fun BookSheet(model: AppModel, book: Book) {
    var renaming by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    if (deleting) {
        Words(stringResource(R.string.delete_title, book.title), size = 22.sp, bold = true)
        val path = book.originalPath
        Words(
            if (book.moved && path != null) stringResource(R.string.delete_moved, "\u2068" + File(path).parent.orEmpty().removePrefix("/storage/emulated/0/") + "\u2069")
            else stringResource(R.string.delete_copied),
            Modifier.padding(vertical = 8.dp), size = 18.sp,
        )
        Buttons(stringResource(R.string.delete), { model.delete(book) }, { deleting = false })
        return
    }
    if (renaming) {
        var name by rememberSaveable { mutableStateOf(book.title) }
        Heading(stringResource(R.string.rename))
        InkField(name, stringResource(R.string.book_name)) { name = it.replace('\n', ' ') }
        Spacer(Modifier.height(12.dp))
        Buttons(stringResource(R.string.save), { model.rename(book.id, name); model.sheet = null }, { renaming = false }, name.isNotBlank())
        return
    }
    Choice(stringResource(R.string.rename)) { renaming = true }
    Flourish()
    Words(stringResource(R.string.cover_color), size = 22.sp)
    for (row in coverImages.indices.chunked(5)) Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly) {
        for (i in row) {
            val name = stringResource(coverNames[i])
            Box(
                Modifier.weight(1f).padding(vertical = 2.dp).height(74.dp)
                    .then(if (i == book.cover) Modifier.border(2.dp, Ink, RoundedCornerShape(4.dp)) else Modifier)
                    .clickable(role = Role.RadioButton) { model.recolor(book.id, i); model.sheet = null }
                    .semantics { contentDescription = name; selected = i == book.cover }.padding(horizontal = 1.dp, vertical = 4.dp),
            ) { Image(painterResource(coverImages[i]), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
        }
    }
    Flourish()
    Choice(stringResource(R.string.delete), color = Color(0xFF7A1F14)) { deleting = true }
}

/** After the cigar is put out: every book goes home. */
@Composable
private fun EmptySheet(model: AppModel, count: Int, close: () -> Unit) {
    if (count == 0) {
        Words(stringResource(R.string.empty_already), Modifier.padding(vertical = 8.dp))
        BrassButton(stringResource(R.string.ok), onClick = close)
        return
    }
    Heading(stringResource(R.string.empty_title))
    Words(pluralStringResource(R.plurals.empty_why, count, count), Modifier.padding(vertical = 8.dp), size = 18.sp)
    Buttons(stringResource(R.string.empty_yes), { model.deleteAll() }, close)
}

const val PLAQUE_MOST = 28

@Composable
private fun PlaqueSheet(model: AppModel, settings: Settings, close: () -> Unit) {
    var name by rememberSaveable { mutableStateOf(settings.plaque) }
    Heading(stringResource(R.string.plaque_title))
    InkField(name, stringResource(R.string.plaque_hint)) { name = it.replace('\n', ' ').trimStart().take(PLAQUE_MOST) }
    Words("\u2068${name.length}\u2069 / $PLAQUE_MOST", size = 15.sp, color = FadedInk)
    Buttons(stringResource(R.string.save), { model.update { it.copy(plaque = name.trim()) }; model.sheet = null }, close)
}

private val guide = listOf(
    R.string.guide_window to R.string.guide_window_text,
    R.string.guide_book to R.string.guide_book_text,
    R.string.guide_shelf to R.string.guide_shelf_text,
    R.string.guide_notebook to R.string.guide_notebook_text,
    R.string.guide_lamp to R.string.guide_lamp_text,
    R.string.guide_watch to R.string.guide_watch_text,
    R.string.guide_cigar to R.string.guide_cigar_text,
    R.string.guide_plaque to R.string.guide_plaque_text,
    R.string.guide_statue to R.string.guide_statue_text,
    R.string.guide_reading to R.string.guide_reading_text,
    R.string.guide_crow to R.string.guide_crow_text,
)

@Composable
private fun GuideSheet(back: () -> Unit) {
    Heading(stringResource(R.string.guide))
    for ((name, text) in guide) {
        Words(stringResource(name), Modifier.padding(top = 4.dp), size = 20.sp, bold = true)
        Words(stringResource(text), Modifier.padding(bottom = 6.dp), size = 17.sp, color = FadedInk)
    }
    Spacer(Modifier.height(8.dp))
    InkButton(stringResource(R.string.back), onClick = back)
}

@Composable
private fun UpdateSheet(model: AppModel, release: Release) {
    Heading(stringResource(R.string.update_title, release.version))
    val arabic = Language.shown(LocalContext.current) == "ar"
    for (line in remember(release, arabic) { Updates.notesFor(release.notes, arabic) })
        Words("•  $line", Modifier.fillMaxWidth().padding(vertical = 2.dp), size = 18.sp, align = TextAlign.Start)
    Words(stringResource(R.string.update_safe), Modifier.padding(vertical = 8.dp), size = 16.sp, color = FadedInk)
    Buttons(stringResource(R.string.update_now), { model.getUpdate(release) }, model::later, no = stringResource(R.string.update_later))
}

@Composable
private fun MessageSheet(notes: List<Note>, close: () -> Unit) {
    Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, horizontalAlignment = Alignment.CenterHorizontally) {
        notes.forEachIndexed { i, note ->
            if (i > 0) Flourish()
            Words(
                when (note) {
                    is Note.Text -> if (note.arg != null) stringResource(note.id, note.arg) else stringResource(note.id)
                    is Note.Count -> pluralStringResource(note.id, note.n, note.n)
                },
                Modifier.padding(vertical = 6.dp),
            )
        }
    }
    Spacer(Modifier.height(10.dp))
    BrassButton(stringResource(R.string.ok), onClick = close)
}

/** Side by side; with very large letters the second goes below the first rather than breaking its word. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Buttons(yes: String, onYes: () -> Unit, onNo: () -> Unit, enabled: Boolean = true, no: String = stringResource(R.string.cancel)) =
    FlowRow(Modifier.padding(top = 6.dp), Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally), Arrangement.spacedBy(10.dp)) {
        BrassButton(yes, enabled = enabled, onClick = onYes)
        BrassButton(no, onClick = onNo)
    }

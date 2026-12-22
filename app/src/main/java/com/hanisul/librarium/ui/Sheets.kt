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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import com.hanisul.librarium.room.RoomFit
import com.hanisul.librarium.room.RoomGeometry
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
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
import com.hanisul.librarium.Note
import com.hanisul.librarium.R
import com.hanisul.librarium.Sheet
import com.hanisul.librarium.data.Book
import com.hanisul.librarium.data.Settings
import com.hanisul.librarium.data.Sort
import com.hanisul.librarium.data.matching
import com.hanisul.librarium.fromWindow
import com.hanisul.librarium.room.coverImages
import com.hanisul.librarium.room.coverNames
import java.io.File

/** Actions that need the activity. */
class Doors(val pick: () -> Unit, val askAccess: (thenPick: Boolean) -> Unit, val saveBackup: () -> Unit, val restoreBackup: () -> Unit, val link: (String) -> Unit)

const val KOFI = "https://ko-fi.com/hanisul/5"
const val SIGNATURE = "https://x.com/hany_sul"
val FONT_RANGE = .7f..2.5f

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
            is Sheet.Busy -> Unit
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
            .clickable(remember { MutableInteractionSource() }, null, enabled = current != null && sheet !is Sheet.Busy, onClickLabel = closeText, onClick = close)
            .semantics { contentDescription = closeText },
    )
    Box(
        Modifier.fillMaxSize().drawBehind { drawRect(Color.Black, alpha = (if (sheet.fromWindow) .35f else .5f) * show.value) }
            .systemBarsPadding().imePadding().padding(18.dp)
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
    FontSizeControl(settings.fontScale) { s -> model.update { it.copy(fontScale = s) } }
    Words(stringResource(R.string.font_sample), size = (17 * settings.fontScale).sp, color = FadedInk, maxLines = 2)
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
        BrassButton(stringResource(R.string.backup_save), onClick = doors.saveBackup)
        BrassButton(stringResource(R.string.backup_restore), onClick = doors.restoreBackup)
    }
    Flourish()
    BrassButton(stringResource(R.string.support), Modifier.padding(top = 4.dp)) { doors.link(KOFI) }
    Choice(stringResource(R.string.signature), color = FadedInk) { doors.link(SIGNATURE) }
}

@Composable
fun FontSizeControl(scale: Float, onChange: (Float) -> Unit) {
    fun step(by: Float) = onChange((Math.round((scale + by) * 10) / 10f).coerceIn(FONT_RANGE))
    Row(Modifier.padding(vertical = 6.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        BrassButton("−", enabled = scale > FONT_RANGE.start, description = stringResource(R.string.smaller)) { step(-.1f) }
        Words("${Math.round(scale * 100)}%")
        BrassButton("+", enabled = scale < FONT_RANGE.endInclusive, description = stringResource(R.string.larger)) { step(.1f) }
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
    for (row in 0..1) Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly) {
        for (i in row * 3 until row * 3 + 3) {
            val name = stringResource(coverNames[i])
            Box(
                Modifier.padding(3.dp).size(62.dp, 84.dp)
                    .then(if (i == book.cover) Modifier.border(2.dp, Ink, RoundedCornerShape(4.dp)) else Modifier)
                    .clickable(role = Role.RadioButton) { model.recolor(book.id, i); model.sheet = null }
                    .semantics { contentDescription = name; selected = i == book.cover }.padding(5.dp),
            ) { Image(painterResource(coverImages[i]), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
        }
    }
    Flourish()
    Choice(stringResource(R.string.delete), color = Color(0xFF7A1F14)) { deleting = true }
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

@Composable
private fun Buttons(yes: String, onYes: () -> Unit, onNo: () -> Unit, enabled: Boolean = true) =
    Row(Modifier.padding(top = 6.dp), Arrangement.spacedBy(16.dp)) {
        BrassButton(yes, enabled = enabled, onClick = onYes)
        BrassButton(stringResource(R.string.cancel), onClick = onNo)
    }

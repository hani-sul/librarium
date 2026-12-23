package com.hanisul.librarium.reader

import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.hanisul.librarium.data.Comic
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class ComicPages(private val comic: Comic) : Pages {
    private val lock = Mutex()
    private var closed = false
    override val count get() = comic.count

    /** Drawings must not be turned into negatives: at night they are only dimmed and warmed a little. */
    override val nightLook = ColorFilter.colorMatrix(ColorMatrix().apply { setToScale(.74f, .68f, .58f, 1f) })

    override suspend fun shape(i: Int): Float = use { comic.shape(i) } ?: 1.414f

    override suspend fun render(i: Int, width: Int): ImageBitmap? = use { comic.picture(i, width, MAX_PIXELS)?.asImageBitmap() }

    private suspend fun <T> use(block: () -> T): T? = withContext(Dispatchers.IO) { lock.withLock { if (closed) null else block() } }

    override fun close() {
        CoroutineScope(Dispatchers.IO).launch { lock.withLock { if (!closed) { closed = true; runCatching { comic.close() } } } }
    }
}

package com.hanisul.librarium.room

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.hanisul.librarium.R
import kotlin.math.roundToInt

/** A piece cut out of the room picture, with its place in it. */
class Piece(val image: ImageBitmap, val at: RectF)

/** room.png and the pieces of it that move. */
class RoomPictures(context: Context, art: BookArt, val bookWidth: Int) {
    val room: ImageBitmap
    val fronts: Piece
    val leafLeft: Piece
    val leafRight: Piece
    val gear: Piece
    val notebook: Piece
    val watch: Piece
    /** The same watch drawn large, for when it comes to the eye. */
    val watchClose: ImageBitmap
    val shadowMargin = (bookWidth * .2f).roundToInt()
    val shadow: ImageBitmap = art.shadow(bookWidth, shadowMargin).asImageBitmap()

    init {
        val source = BitmapFactory.decodeResource(context.resources, R.drawable.room, BitmapFactory.Options().apply { inScaled = false })
        // Coordinates are for WIDTH × HEIGHT; a sharper picture of the same shape works too.
        val g = RoomGeometry
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        paint.shader = BitmapShader(source, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            setLocalMatrix(android.graphics.Matrix().apply { setScale(g.WIDTH / source.width, g.HEIGHT / source.height) })
        }
        fun cut(path: Path, box: RectF): Piece {
            val b = Bitmap.createBitmap(box.width().roundToInt(), box.height().roundToInt(), Bitmap.Config.ARGB_8888)
            Canvas(b).apply { translate(-box.left, -box.top); drawPath(path, paint) }
            return Piece(b.asImageBitmap(), box)
        }
        fronts = cut(g.frontsPath(), RectF(75f, 720f, 1085f, 1944f))
        val mid = g.glass.centerX()
        val glass = g.glassPath()
        fun half(l: Float, r: Float) = RectF(l, g.glass.top, r, g.glass.bottom).let { box ->
            cut(Path(glass).apply { op(Path().apply { addRect(box, Path.Direction.CW) }, Path.Op.INTERSECT) }, box)
        }
        leafLeft = half(g.glass.left, mid)
        leafRight = half(mid, g.glass.right)
        gear = RectF(g.GEAR_X - g.GEAR_R, g.GEAR_Y - g.GEAR_R, g.GEAR_X + g.GEAR_R, g.GEAR_Y + g.GEAR_R).let {
            cut(Path().apply { addOval(it, Path.Direction.CW) }, it)
        }
        notebook = cut(g.notebookPath(), RectF(g.notebook))
        watch = cut(g.watchPath(), g.watchBox)
        watchClose = BitmapFactory.decodeResource(context.resources, R.drawable.watch_close, BitmapFactory.Options().apply { inScaled = false }).asImageBitmap()
        room = source.asImageBitmap()
        room.prepareToDraw()
    }
}

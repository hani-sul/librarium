package com.hanisul.librarium.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.createBitmap
import com.hanisul.librarium.R
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

val Amiri = FontFamily(Font(R.font.amiri_regular), Font(R.font.amiri_bold, FontWeight.Bold))
val Ink = Color(0xFF3A2212)
val FadedInk = Color(0xFF6B4A2C)
val Paper = Color(0xFFE6CF9F)
val WoodDark = Color(0xFF1A0D07)
val Brass = Color(0xFFC79A4B)

/** An irregular old sheet with scorched edges. */
@Composable
fun Modifier.parchment(seed: Int = 1, burn: Dp = 13.dp): Modifier {
    val grain = ImageBitmap.imageResource(R.drawable.paper_grain)
    return drawWithCache {
        val b = burn.toPx()
        val edge = tornEdge(size, b, seed, 5.dp.toPx())
        val grainBrush = ShaderBrush(ImageShader(grain, TileMode.Repeated, TileMode.Repeated))
        val shade = Brush.radialGradient(
            listOf(Color(0x00A06A30), Color(0x00A06A30), Color(0x66824A1C)),
            Offset(size.width * .48f, size.height * .45f), hypot(size.width, size.height) * .56f,
        )
        // Wide faint browning, then a dark charred rim.
        val scorch = listOf(Triple(2.4f, .34f, 1.1f), Triple(1.1f, .55f, .5f), Triple(.35f, .95f, .12f)).map { (width, alpha, soft) ->
            softPaint(Color(0xFF2A1206).copy(alpha = alpha), b * soft * SOFT).apply {
                style = android.graphics.Paint.Style.STROKE
                strokeWidth = b * width
            }
        }
        val outline = edge.asAndroidPath()
        // Blurred outlines are painted off screen: the graphics chip of older Androids smears them across the sheet.
        val margin = b * 2
        val shadow = offScreen(size, margin) { it.translate(0f, b * .5f); it.drawPath(outline, softPaint(Color(0xB0000000), b * SOFT)) }
        val rim = offScreen(size, margin) { c -> scorch.forEach { c.drawPath(outline, it) } }
        onDrawBehind {
            blurred(shadow, margin)
            clipPath(edge) {
                drawRect(Paper)
                drawRect(grainBrush, alpha = .55f, blendMode = BlendMode.Overlay)
                drawRect(shade)
                blurred(rim, margin)
            }
        }
    }
}

/** Blurs hold no fine detail, so half the pixels are enough. */
private const val SOFT = .5f

private fun softPaint(color: Color, blur: Float) = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
    this.color = color.toArgb()
    maskFilter = android.graphics.BlurMaskFilter(blur, android.graphics.BlurMaskFilter.Blur.NORMAL)
}

private fun offScreen(size: Size, margin: Float, draw: (android.graphics.Canvas) -> Unit): ImageBitmap {
    val bitmap = createBitmap(((size.width + margin * 2) * SOFT).roundToInt().coerceAtLeast(1), ((size.height + margin * 2) * SOFT).roundToInt().coerceAtLeast(1))
    android.graphics.Canvas(bitmap).apply { scale(SOFT, SOFT); translate(margin, margin); draw(this) }
    return bitmap.asImageBitmap()
}

private fun DrawScope.blurred(image: ImageBitmap, margin: Float) = drawImage(
    image, dstOffset = IntOffset(-margin.roundToInt(), -margin.roundToInt()),
    dstSize = IntSize((image.width / SOFT).roundToInt(), (image.height / SOFT).roundToInt()),
)

private fun tornEdge(size: Size, inset: Float, seed: Int, step: Float) = Path().apply {
    val r = Random(seed)
    val p1 = r.nextFloat() * 6
    val p2 = r.nextFloat() * 6
    fun wobble(t: Float) = inset * (.45f + .22f * sin(t / (step * 9) + p1) + .16f * sin(t / (step * 3.7f) + p2) + .17f * r.nextFloat())
    val w = size.width
    val h = size.height
    moveTo(wobble(0f), wobble(1f))
    var t = inset
    while (t < w - inset) { lineTo(t, wobble(t)); t += step }
    t = inset
    while (t < h - inset) { lineTo(w - wobble(t + 700), t); t += step }
    t = w - inset
    while (t > inset) { lineTo(t, h - wobble(t + 1900)); t -= step }
    t = h - inset
    while (t > inset) { lineTo(wobble(t + 3100), t); t -= step }
    close()
}

@Composable
fun PaperSheet(modifier: Modifier = Modifier, seed: Int = 1, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.parchment(seed).padding(18.dp).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        content = content,
    )
}

@Composable
fun Words(
    text: String, modifier: Modifier = Modifier, size: TextUnit = 20.sp, bold: Boolean = false, color: Color = Ink,
    align: TextAlign = TextAlign.Center, maxLines: Int = Int.MAX_VALUE, line: androidx.compose.ui.text.style.TextDecoration? = null,
) = Text(
    text, modifier, color = color, fontSize = size, lineHeight = size * 1.55f, fontFamily = Amiri, maxLines = maxLines, textDecoration = line,
    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
    fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal, textAlign = align, style = TextStyle(textDirection = TextDirection.Content),
)

@Composable
fun Heading(text: String) {
    Words(text, Modifier.semantics { heading() }, 25.sp, bold = true)
    Flourish()
}

/** Thin ruled line with a lozenge in the middle. */
@Composable
fun Flourish(modifier: Modifier = Modifier) = Box(
    modifier.fillMaxWidth(.8f).height(18.dp).drawBehind {
        val y = size.height / 2
        val gap = 9.dp.toPx()
        val c = size.width / 2
        drawLine(Brush.horizontalGradient(listOf(Color.Transparent, FadedInk), 0f, c), Offset(0f, y), Offset(c - gap, y), 1.dp.toPx())
        drawLine(Brush.horizontalGradient(listOf(FadedInk, Color.Transparent), c, size.width), Offset(c + gap, y), Offset(size.width, y), 1.dp.toPx())
        val d = 3.5.dp.toPx()
        drawPath(Path().apply { moveTo(c, y - d); lineTo(c + d, y); lineTo(c, y + d); lineTo(c - d, y); close() }, FadedInk)
    },
)

/** A line of ink that can be pressed. */
@Composable
fun Choice(text: String, modifier: Modifier = Modifier, chosen: Boolean = false, color: Color = Ink, onClick: () -> Unit) = Box(
    modifier.fillMaxWidth().defaultMinSize(minHeight = 54.dp).clip(RoundedCornerShape(4.dp))
        .then(if (chosen) Modifier.background(Color(0x33824A1C)) else Modifier)
        .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 10.dp, vertical = 6.dp),
    contentAlignment = Alignment.Center,
) { Words(text, size = 22.sp, bold = chosen, color = color) }

/** Pressed like a button, but only ink on the paper. */
@Composable
fun InkButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, description: String? = null, size: TextUnit = 20.sp, onClick: () -> Unit) = Box(
    modifier.defaultMinSize(minWidth = 56.dp, minHeight = 48.dp).clip(RoundedCornerShape(4.dp))
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier)
        .padding(horizontal = 14.dp, vertical = 4.dp),
    contentAlignment = Alignment.Center,
) { Words(text, size = size, color = if (enabled) Ink else Ink.copy(alpha = .35f)) }

/** Brass plate button. */
@Composable
fun BrassButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, description: String? = null, onClick: () -> Unit) {
    val shape = RoundedCornerShape(5.dp)
    Box(
        modifier.defaultMinSize(minWidth = 56.dp, minHeight = 48.dp).clip(shape)
            .background(Brush.verticalGradient(listOf(Color(0xFFDDB565), Color(0xFFB8893D), Color(0xFF8E6427))))
            .border(1.dp, Brush.verticalGradient(listOf(Color(0xFFF3DB9C), Color(0xFF5C3D14))), shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier)
            .padding(horizontal = 18.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) { Words(text, size = 19.sp, bold = true, maxLines = 1, color = if (enabled) Color(0xFF2E1A08) else Color(0x882E1A08)) }
}

/** Ruled line to write on. */
@Composable
fun InkField(value: String, label: String, modifier: Modifier = Modifier, action: ImeAction = ImeAction.Done, onDone: () -> Unit = {}, onChange: (String) -> Unit) {
    BasicTextField(
        value, onChange,
        modifier.fillMaxWidth().defaultMinSize(minHeight = 52.dp).semantics { contentDescription = label },
        textStyle = TextStyle(color = Ink, fontSize = 21.sp, lineHeight = 32.sp, fontFamily = Amiri, textAlign = TextAlign.Center, textDirection = TextDirection.Content),
        cursorBrush = SolidColor(Ink),
        keyboardOptions = KeyboardOptions(imeAction = action),
        keyboardActions = KeyboardActions { onDone() },
        maxLines = 3,
        singleLine = action == ImeAction.Search,
        decorationBox = { field ->
            Box(
                Modifier.fillMaxWidth().drawBehind {
                    drawLine(FadedInk, Offset(0f, size.height - 2.dp.toPx()), Offset(size.width, size.height - 2.dp.toPx()), 1.dp.toPx(), pathEffect = PathEffect.cornerPathEffect(2f))
                }.padding(vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (value.isEmpty()) Words(label, color = FadedInk.copy(alpha = .7f))
                field()
            }
        },
    )
}

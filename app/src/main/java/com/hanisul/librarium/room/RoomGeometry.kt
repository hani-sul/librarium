package com.hanisul.librarium.room

import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF

/**
 * Every coordinate of the room, in pixels of room.png. To swap the picture, change this file only;
 * the rest of the app converts these to fractions of the image.
 */
object RoomGeometry {
    const val WIDTH = 1159f
    const val HEIGHT = 2576f

    // Things that can be pressed.
    val window = RectF(95f, 160f, 280f, 455f)
    val statue = RectF(885f, 185f, 1060f, 465f)
    val lamp = RectF(805f, 1785f, 1080f, 2185f)
    val notebook = RectF(580f, 2140f, 985f, 2285f)
    val watch = RectF(995f, 2180f, 1120f, 2275f)
    val cigar = RectF(178f, 2125f, 362f, 2280f)
    val plaque = RectF(380f, 160f, 780f, 435f)
    /** The flat brass between the rivets, for the name. */
    val plaqueFace = RectF(450f, 240f, 710f, 353f)

    // The cigar's burning end.
    const val EMBER_X = 281f
    const val EMBER_Y = 2196f

    /** Never cropped, whatever the screen's shape. */
    val mustShow = RectF(60f, 130f, 1140f, 2305f)

    // Shelves.
    const val BOOK_W = 138f
    const val BOOK_H = 212f
    class Shelf(val base: Float, val centers: FloatArray)
    val shelves = listOf(
        Shelf(939f, floatArrayOf(416f, 578f, 740f)),
        Shelf(1276f, floatArrayOf(434f, 596f, 758f)),
        Shelf(1613f, floatArrayOf(434f, 596f, 758f)),
        Shelf(1943f, floatArrayOf(401f, 558f, 715f)),
    )
    const val BOOK_TOUCH_W = 160f

    /** Slot 0 is the right end of the top shelf; slot 11 the left end of the bottom one. */
    fun slot(i: Int): RectF {
        val shelf = shelves[i / 3]
        val x = shelf.centers[2 - i % 3]
        return RectF(x - BOOK_W / 2, shelf.base - BOOK_H, x + BOOK_W / 2, shelf.base)
    }

    /** Side walls of the bookcase; books sliding out disappear here at the latest. */
    val bookcase = RectF(75f, 610f, 1085f, 1950f)
    /** The open part of a shelf, where it can be pushed. */
    fun shelfArea(i: Int) = shelves[i].base.let { RectF(300f, it - 325f, 900f, it + 8f) }
    const val PAGE_STEP = 1040f

    /** Outlines of the decorative side books and the lamp, which the sliding books pass behind. */
    private val fronts = listOf(
        floatArrayOf(75f, 733f, 127f, 733f, 128f, 735f, 170f, 735f, 172f, 767f, 201f, 762f, 207f, 768f, 235f, 868f, 252f, 932f, 75f, 932f),
        floatArrayOf(75f, 1069f, 129f, 1069f, 130f, 1072f, 209f, 1070f, 211f, 1099f, 241f, 1091f, 247f, 1097f, 275f, 1185f, 296f, 1266f, 270f, 1271f, 75f, 1271f),
        floatArrayOf(75f, 1406f, 125f, 1406f, 173f, 1403f, 216f, 1404f, 214f, 1438f, 241f, 1429f, 250f, 1434f, 276f, 1512f, 295f, 1588f, 288f, 1595f, 268f, 1607f, 75f, 1607f),
        floatArrayOf(75f, 1735f, 90f, 1723f, 178f, 1721f, 185f, 1732f, 216f, 1732f, 213f, 1763f, 240f, 1755f, 257f, 1747f, 285f, 1835f, 298f, 1908f, 280f, 1937f, 75f, 1937f),
        floatArrayOf(1085f, 745f, 1031f, 745f, 1030f, 735f, 987f, 735f, 985f, 767f, 959f, 761f, 949f, 768f, 928f, 838f, 902f, 934f, 1085f, 934f),
        floatArrayOf(1085f, 1074f, 1029f, 1074f, 1027f, 1071f, 987f, 1071f, 985f, 1099f, 953f, 1092f, 945f, 1101f, 920f, 1182f, 896f, 1264f, 912f, 1271f, 1085f, 1271f),
        floatArrayOf(1085f, 1407f, 1027f, 1407f, 1024f, 1411f, 985f, 1413f, 983f, 1439f, 946f, 1429f, 937f, 1446f, 915f, 1522f, 897f, 1592f, 914f, 1604f, 942f, 1609f, 1085f, 1609f),
        floatArrayOf(
            1085f, 1722f, 864f, 1722f, 868f, 1757f, 846f, 1746f, 838f, 1752f, 820f, 1815f, 819f, 1829f, 812f, 1848f,
            803f, 1872f, 813f, 1878f, 806f, 1908f, 800f, 1932f, 830f, 1938f, 1085f, 1942f,
        ),
        // The lamp's silk shade and the arm it hangs from.
        floatArrayOf(
            1035f, 1756f, 1032f, 1754f, 1026f, 1753f, 1021f, 1757f, 1017f, 1757f, 1013f, 1750f, 1009f, 1746f, 1009f, 1742f, 1011f, 1740f, 1011f, 1735f, 1005f, 1729f, 993f, 1729f,
            989f, 1731f, 979f, 1731f, 972f, 1729f, 945f, 1729f, 937f, 1731f, 929f, 1735f, 924f, 1740f, 916f, 1759f, 906f, 1763f, 888f, 1764f, 876f, 1767f, 865f, 1771f,
            846f, 1781f, 828f, 1796f, 819f, 1807f, 811f, 1821f, 802f, 1846f, 795f, 1872f, 789f, 1887f, 784f, 1895f, 786f, 1898f, 786f, 1907f, 785f, 1908f, 786f, 1914f,
            793f, 1917f, 793f, 1923f, 797f, 1923f, 798f, 1921f, 803f, 1921f, 804f, 1923f, 807f, 1924f, 815f, 1924f, 818f, 1922f, 823f, 1922f, 824f, 1926f, 827f, 1926f,
            829f, 1924f, 834f, 1924f, 835f, 1926f, 839f, 1927f, 840f, 1929f, 845f, 1931f, 858f, 1930f, 859f, 1928f, 864f, 1926f, 868f, 1926f, 869f, 1930f, 873f, 1930f,
            874f, 1927f, 879f, 1927f, 883f, 1930f, 886f, 1930f, 887f, 1932f, 898f, 1933f, 899f, 1934f, 904f, 1933f, 907f, 1931f, 911f, 1931f, 912f, 1929f, 914f, 1929f,
            916f, 1927f, 920f, 1927f, 922f, 1931f, 926f, 1930f, 927f, 1927f, 931f, 1927f, 939f, 1932f, 952f, 1934f, 958f, 1932f, 959f, 1930f, 967f, 1928f, 968f, 1926f,
            973f, 1926f, 974f, 1929f, 978f, 1930f, 979f, 1926f, 983f, 1926f, 989f, 1930f, 1002f, 1931f, 1011f, 1926f, 1013f, 1926f, 1014f, 1923f, 1018f, 1923f, 1020f, 1927f,
            1023f, 1926f, 1024f, 1923f, 1030f, 1923f, 1035f, 1925f, 1045f, 1921f, 1049f, 1921f, 1050f, 1923f, 1054f, 1923f, 1054f, 1918f, 1058f, 1915f, 1061f, 1915f, 1061f, 1899f,
            1063f, 1897f, 1063f, 1894f, 1061f, 1892f, 1054f, 1876f, 1047f, 1854f, 1047f, 1851f, 1036f, 1820f, 1031f, 1811f, 1022f, 1799f, 1023f, 1783f, 1029f, 1779f, 1037f, 1769f,
            1038f, 1762f,
        ),
    )

    fun frontsPath() = Path().apply { fronts.forEach { addPath(polygon(it)) } }

    // Window glass: two leaves hinged on the outer edges, meeting on the mullion.
    val glass = RectF(112f, 168.5f, 263f, 445f)
    const val GLASS_SPRING_Y = 256f
    fun glassPath() = Path().apply {
        moveTo(glass.left, glass.bottom)
        lineTo(glass.left, GLASS_SPRING_Y)
        cubicTo(113f, 226f, 140f, 178f, glass.centerX(), glass.top)
        cubicTo(235f, 178f, 262f, 226f, glass.right, GLASS_SPRING_Y)
        lineTo(glass.right, glass.bottom)
        close()
    }

    // The statue's gear.
    const val GEAR_X = 973.4f
    const val GEAR_Y = 246.4f
    const val GEAR_R = 49.5f

    // Lamp bulb, for darkening when it is off.
    const val BULB_X = 925f
    const val BULB_Y = 1888f

    fun notebookPath() = polygon(
        floatArrayOf(
            581f, 2229f, 606f, 2212f, 706f, 2150f, 790f, 2146f, 823f, 2164f, 850f, 2163f, 962f, 2184f, 970f, 2203f, 980f, 2202f,
            985f, 2222f, 975f, 2236f, 938f, 2242f, 905f, 2283f, 885f, 2283f, 735f, 2255f, 700f, 2245f, 581f, 2233f,
        ),
    )

    // Pocket watch: case with crown, and the dial inside it.
    val watchCase = RectF(1000.5f, 2206.5f, 1080f, 2257f)
    val watchDial = RectF(1008f, 2209.5f, 1074.5f, 2249f)
    /** How far twelve o'clock lies from the top, in degrees. Upright, so the time reads at a glance, though the crown leans. */
    const val WATCH_TURN = 0f
    val watchBox = RectF(998f, 2185f, 1092f, 2259f)
    fun watchPath() = Path().apply {
        addOval(watchCase, Path.Direction.CW)
        op(polygon(floatArrayOf(1061f, 2200f, 1067f, 2199f, 1074f, 2201f, 1077f, 2207f, 1075f, 2217f, 1058f, 2211f)), Path.Op.UNION)
        val bow = Path().apply {
            moveTo(1064f, 2201f)
            cubicTo(1056f, 2197f, 1057f, 2192f, 1064f, 2190.5f)
            cubicTo(1076f, 2187f, 1088f, 2191f, 1087.7f, 2200f)
            cubicTo(1087.5f, 2208f, 1078.5f, 2210f, 1075f, 2202f)
        }
        val ring = Path()
        Paint().apply { style = Paint.Style.STROKE; strokeWidth = 4f; strokeCap = Paint.Cap.ROUND }.getFillPath(bow, ring)
        op(ring, Path.Op.UNION)
    }

    // The title's place on a cover, as fractions of the cover image.
    const val TITLE_L = .21f
    const val TITLE_R = .86f
    const val TITLE_T = .20f
    const val TITLE_B = .72f
    /** Where the cover ends and only the brass stand is left. */
    const val COVER_BOTTOM = .9155f

    // The book brought closer.
    const val ZOOM_WIDTH = .62f
    const val ZOOM_CENTER_Y = .4765f

    private fun polygon(p: FloatArray) = Path().apply {
        moveTo(p[0], p[1])
        for (i in 2 until p.size step 2) lineTo(p[i], p[i + 1])
        close()
    }
}

/** Placement of the room on a screen: fills it, but never crops [RoomGeometry.mustShow]. */
class RoomFit(val width: Float, val height: Float) {
    val scale: Float
    val dx: Float
    val dy: Float

    init {
        val g = RoomGeometry
        val fill = maxOf(width / g.WIDTH, height / g.HEIGHT)
        val whole = minOf(width / g.WIDTH, height / g.HEIGHT)
        scale = minOf(fill, width / g.mustShow.width(), height / g.mustShow.height()).coerceAtLeast(whole)
        fun place(screen: Float, size: Float, from: Float, to: Float): Float {
            val centred = (screen - size * scale) / 2
            return if (centred >= 0) centred else centred.coerceIn(-from * scale, maxOf(screen - to * scale, -from * scale))
        }
        dx = place(width, g.WIDTH, g.mustShow.left, g.mustShow.right)
        dy = place(height, g.HEIGHT, g.mustShow.top, g.mustShow.bottom)
    }

    fun x(v: Float) = dx + v * scale
    fun y(v: Float) = dy + v * scale
    fun rect(r: RectF) = RectF(x(r.left), y(r.top), x(r.right), y(r.bottom))

    /** Touch area grown to at least [min] pixels each way. */
    fun touch(r: RectF, min: Float) = rect(r).apply {
        val gx = ((min - width()) / 2).coerceAtLeast(0f)
        val gy = ((min - height()) / 2).coerceAtLeast(0f)
        inset(-gx, -gy)
    }
}

package net.moesli.scan7.ui.components

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/*
 * Small line icons on a 24×24 grid (paths copied from the design prototype) as [ImageVector]s
 * drawn by M3 [Icon], so the app needs no icon library. Direction icons (back, chevron) mirror in
 * RTL. All are decorative: the owning button carries the content description.
 */

private const val GRID = 24f

/** One vector from SVG path data [d]: stroked with [strokeWidth] grid units, or filled if null. */
private fun vector(name: String, d: String, strokeWidth: Float?, autoMirror: Boolean = false): ImageVector =
    ImageVector.Builder(name, GRID.dp, GRID.dp, GRID, GRID, autoMirror = autoMirror).addPath(
        pathData = PathParser().parsePathString(d).toNodes(),
        fill = if (strokeWidth == null) SolidColor(Color.Black) else null,
        stroke = if (strokeWidth != null) SolidColor(Color.Black) else null,
        strokeLineWidth = strokeWidth ?: 0f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
    ).build()

/**
 * One vector with a stroked part [stroke] ([strokeWidth] grid units) and a filled part [fill], for
 * icons that need both (the single-path [vector] is either stroked or filled).
 */
private fun mixedVector(name: String, stroke: String, strokeWidth: Float, fill: String): ImageVector =
    ImageVector.Builder(name, GRID.dp, GRID.dp, GRID, GRID)
        .addPath(pathData = PathParser().parsePathString(fill).toNodes(), fill = SolidColor(Color.Black))
        .addPath(
            pathData = PathParser().parsePathString(stroke).toNodes(),
            stroke = SolidColor(Color.Black),
            strokeLineWidth = strokeWidth,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ).build()

/** Circle of radius [r] at ([cx], [cy]) as SVG path data. */
private fun circle(cx: Float, cy: Float, r: Float): String =
    "M${cx - r} ${cy}a$r $r 0 1 0 ${2 * r} 0a$r $r 0 1 0 ${-2 * r} 0z"

/** Rounded rectangle ([x], [y], [w], [h], corner [r]) as SVG path data. */
private fun roundRect(x: Float, y: Float, w: Float, h: Float, r: Float): String =
    "M${x + r} ${y}h${w - 2 * r}a$r $r 0 0 1 $r ${r}v${h - 2 * r}a$r $r 0 0 1 ${-r} ${r}" +
        "h${-(w - 2 * r)}a$r $r 0 0 1 ${-r} ${-r}v${-(h - 2 * r)}a$r $r 0 0 1 $r ${-r}z"

@Composable
private fun VectorIcon(vector: ImageVector, color: Color, size: Dp, modifier: Modifier) =
    Icon(vector, contentDescription = null, tint = color, modifier = modifier.size(size))

private object Vectors {
    val back by lazy { vector("Back", "M15 5l-7 7 7 7", 2.4f, autoMirror = true) }
    val chevronRight by lazy { vector("ChevronRight", "M9 5l7 7-7 7", 2.2f, autoMirror = true) }
    val plus by lazy { vector("Plus", "M12 5v14M5 12h14", 2.4f) }
    val minus by lazy { vector("Minus", "M5 12h14", 2.4f) }
    val close by lazy { vector("Close", "M6.5 6.5l11 11M17.5 6.5l-11 11", 2.2f) }
    val search by lazy { vector("Search", circle(10.5f, 10.5f, 6f) + "M15 15l5 5", 2.2f) }
    val check by lazy { vector("Check", "M5 12.5l4.5 4.5L19 7.5", 3f) }
    val pencil by lazy { vector("Pencil", "M4 20h4L19 9l-4-4L4 16v4zM13.5 6.5l4 4", 2f) }
    val dragHandle by lazy {
        vector("DragHandle", listOf(9f, 15f).flatMap { x -> listOf(6f, 12f, 18f).map { y -> circle(x, y, 1.8f) } }.joinToString(""), null)
    }
    /**
     * Leader crown: three points with rounded (curved) tips over a separate rounded base band, bold
     * enough for a 20 dp badge. Own drawing (no Flip 7 artwork); spans x 3–21, y 4–20 of the grid.
     */
    val crown by lazy {
        vector(
            "Crown",
            "M4.2 16L3.1 8.4Q3 7 4.2 7.8L8.1 10.9 10.9 4.9Q12 3.4 13.1 4.9L15.9 10.9 19.8 7.8Q21 7 20.9 8.4L19.8 16z" +
                roundRect(4.2f, 17.4f, 15.6f, 2.8f, 1.4f),
            null,
        )
    }
    val scan by lazy { vector("Scan", "M4 8V5h3M17 5h3v3M20 16v3h-3M7 19H4v-3M4 12h16", 2.4f) }
    val list by lazy { vector("List", "M4 6h16M4 12h16M4 18h16", 2f) }
    val keypad by lazy {
        vector("Keypad", roundRect(3f, 6f, 18f, 12f, 1.5f) + "M7 10h0M10.5 10h0M14 10h0M17 10h0M8 14h8", 2.2f)
    }
    val arrange by lazy {
        vector(
            "Arrange",
            "M12 3v18M3 12h18M12 3l-3 3M12 3l3 3M12 21l-3-3M12 21l3-3M3 12l3-3M3 12l3 3M21 12l-3-3M21 12l-3 3",
            2f,
        )
    }
    /** Two people (round menu "Players"). */
    val players by lazy {
        vector(
            "Players",
            circle(9f, 8f, 3.2f) + "M3.5 19.5c0-3.2 2.4-5.5 5.5-5.5s5.5 2.3 5.5 5.5" + circle(16.8f, 9f, 2.4f) + "M16 14.2c2.7 0 4.6 2 4.6 4.8",
            2f,
        )
    }
    val menu by lazy { vector("Menu", listOf(5f, 12f, 19f).joinToString("") { y -> circle(12f, y, 2f) }, null) }

    /** Four seats around a table (prototype: rects with rx 1). */
    val table by lazy {
        val seats = listOf(
            roundRect(9f, 2.5f, 6f, 4f, 1f),
            roundRect(9f, 17.5f, 6f, 4f, 1f),
            roundRect(2f, 10f, 5f, 4f, 1f),
            roundRect(17f, 10f, 5f, 4f, 1f),
        )
        vector("Table", seats.joinToString(""), 2f)
    }
    val warning by lazy { vector("Warning", "M12 3.5L2.5 20h19zM12 10v4.5M12 17v0.6", 2f) }
    val scoreboard by lazy { vector("Scoreboard", roundRect(4f, 5f, 16f, 14f, 2f) + "M4 10h16M10 5v14", 2f) }
    val rewind by lazy { vector("Rewind", "M11 6.5l-7 5.5 7 5.5zM20 6.5l-7 5.5 7 5.5z", 2f) }
    val flag by lazy { vector("Flag", "M6 21V4M6 4h11l-2.5 4L17 12H6", 2f) }
    val home by lazy { vector("Home", "M3.5 11.5L12 4l8.5 7.5M6 9.5V20h12V9.5", 2f) }
    /**
     * Joined game "turn the table": a round table (filled) with four seat dots, and a clockwise
     * quarter-turn arrow from 9 to 12 o'clock around it (r 9), so it reads as turning the seating,
     * not the screen. Centre (13.5, 14.5): with the arrow head the drawing spans x 3.5–20, y 1.7–21.
     */
    val turnTable by lazy {
        val seats = listOf(13.5f to 9.5f, 18.5f to 14.5f, 13.5f to 19.5f, 8.5f to 14.5f).joinToString("") { (x, y) -> circle(x, y, 1.5f) }
        mixedVector(
            "TurnTable",
            stroke = "M4.5 14.5A9 9 0 0 1 13.5 5.5M10.7 2.7L13.5 5.5 10.7 8.3",
            strokeWidth = 2f,
            fill = circle(13.5f, 14.5f, 2.4f) + seats,
        )
    }
    val person by lazy { vector("Person", circle(12f, 8f, 3.6f) + "M5 20c0-3.9 3.1-6.5 7-6.5s7 2.6 7 6.5", 2f) }
    val palette by lazy {
        vector(
            "Palette",
            "M12 3.5a8.5 8.5 0 1 0 0 17c1.1 0 1.8-.8 1.8-1.7 0-.5-.2-.9-.5-1.2-.3-.3-.5-.7-.5-1.2 0-.9.8-1.7 1.7-1.7h2" +
                "a4 4 0 0 0 4-4c0-3.9-3.8-7.2-8.5-7.2z" + "M7.5 12v0M9.5 8v0M14.5 8v0",
            2.2f,
        )
    }
    val info by lazy { vector("Info", circle(12f, 12f, 8.5f) + "M12 11v5.5M12 7.9v0", 2f) }
    val globe by lazy { vector("Globe", circle(12f, 12f, 8.5f) + "M3.5 12h17M12 3.5c3 3 3 14 0 17M12 3.5c-3 3-3 14 0 17", 2f) }
    private const val TORCH = "M8 9h8l-2 4v8h-4v-8zM8 9V7h8v2M12 15v2"
    val torchOff by lazy { vector("TorchOff", TORCH, 2f) }
    val torchOn by lazy { vector("TorchOn", TORCH + "M12 2v2M6 3.5l1.2 1.6M18 3.5l-1.2 1.6", 2f) }

    /** Three linked dots (multiplayer: share this game). */
    /** Multiplayer share: a phone sending signal waves (this phone hosts the game for the others). */
    val share by lazy {
        vector(
            "Share",
            // Outer arc ends at x ≈ 22.2 (+ half the stroke): inside the 24 grid, no clipping.
            roundRect(2f, 4f, 7.5f, 16f, 2f) + "M5 16.5h1.5" +
                "M12.5 9.5a3.5 3.5 0 0 1 0 5" + "M15.5 7.5a6 6 0 0 1 0 9" + "M18.5 5a8.5 8.5 0 0 1 0 14",
            2f,
        )
    }

    /** Android's usual share glyph: three dots joined by two lines. */
    val shareNodes by lazy {
        vector("ShareNodes", circle(18f, 5f, 2.6f) + circle(6f, 12f, 2.6f) + circle(18f, 19f, 2.6f) + "M8.3 10.7L15.7 6.3M8.3 13.3L15.7 17.7", 2f)
    }

    /** Multiplayer guest: the share icon mirrored, a phone receiving the host's waves. */
    val joined by lazy {
        vector(
            "Joined",
            roundRect(14.5f, 4f, 7.5f, 16f, 2f) + "M17.5 16.5h1.5" +
                "M11.5 9.5a3.5 3.5 0 0 0 0 5" + "M8.5 7.5a6 6 0 0 0 0 9" + "M5.5 5a8.5 8.5 0 0 0 0 14",
            2f,
        )
    }

    /** A phone (multiplayer badges: scanned on another phone). */
    val phone by lazy { vector("Phone", roundRect(7f, 3f, 10f, 18f, 2f) + "M11 17.5h2", 2f) }

    /** Door with an arrow (leave the joined game). */
    val leave by lazy { vector("Leave", "M14 4H6v16h8M10 12h10M17 9l3 3-3 3", 2f, autoMirror = true) }
}

/** Multiplayer: share this game. */
@Composable
fun ShareIcon(color: Color, modifier: Modifier = Modifier, size: Dp = 20.dp) = VectorIcon(Vectors.share, color, size, modifier)

/** Share something through Android's share sheet (not a game: that is [ShareIcon]). */
@Composable
fun ShareSheetIcon(color: Color, modifier: Modifier = Modifier, size: Dp = 20.dp) = VectorIcon(Vectors.shareNodes, color, size, modifier)

/** Multiplayer guest: this phone joined the host's game. */
@Composable
fun JoinedIcon(color: Color, modifier: Modifier = Modifier, size: Dp = 20.dp) = VectorIcon(Vectors.joined, color, size, modifier)

/** Multiplayer: a phone (who scans whom). */
@Composable
fun PhoneIcon(color: Color, modifier: Modifier = Modifier, size: Dp = 14.dp) = VectorIcon(Vectors.phone, color, size, modifier)

/** Multiplayer: leave the joined game. */
@Composable
fun LeaveIcon(color: Color, modifier: Modifier = Modifier, size: Dp = 20.dp) = VectorIcon(Vectors.leave, color, size, modifier)

/** Back arrow (mirrored in RTL). */
@Composable
fun BackIcon(color: Color, modifier: Modifier = Modifier, size: Dp = 20.dp) = VectorIcon(Vectors.back, color, size, modifier)

/** Chevron pointing forward (mirrored in RTL). */
@Composable
fun ChevronRightIcon(color: Color, modifier: Modifier = Modifier, size: Dp = 18.dp) =
    VectorIcon(Vectors.chevronRight, color, size, modifier)

@Composable
fun PlusIcon(color: Color, modifier: Modifier = Modifier, size: Dp = 20.dp) = VectorIcon(Vectors.plus, color, size, modifier)

@Composable
fun MinusIcon(color: Color, modifier: Modifier = Modifier, size: Dp = 20.dp) = VectorIcon(Vectors.minus, color, size, modifier)

/** ✕: remove a picked player, clear a search field. */
@Composable
fun CloseIcon(color: Color, modifier: Modifier = Modifier, size: Dp = 16.dp) = VectorIcon(Vectors.close, color, size, modifier)

/** Magnifier at the start of a search field. */
@Composable
fun SearchIcon(color: Color, modifier: Modifier = Modifier, size: Dp = 18.dp) = VectorIcon(Vectors.search, color, size, modifier)

@Composable
fun CheckIcon(color: Color, modifier: Modifier = Modifier, size: Dp = 16.dp) = VectorIcon(Vectors.check, color, size, modifier)

/** Six-dot drag handle. */
@Composable
fun DragHandleIcon(color: Color, modifier: Modifier = Modifier, size: Dp = 20.dp) =
    VectorIcon(Vectors.dragHandle, color, size, modifier)

@Composable
fun PencilIcon(color: Color, modifier: Modifier = Modifier, size: Dp = 18.dp) = VectorIcon(Vectors.pencil, color, size, modifier)

/** Two people (manage the game's players). */
@Composable
fun PlayersIcon(color: Color, modifier: Modifier = Modifier, size: Dp = 20.dp) = VectorIcon(Vectors.players, color, size, modifier)

/** Crown for the leader badge. */
@Composable
fun CrownIcon(color: Color, modifier: Modifier = Modifier, size: Dp = 14.dp) = VectorIcon(Vectors.crown, color, size, modifier)

/** Scan frame with a scan line (in-card / in-row Scan button). */
@Composable
fun ScanIcon(color: Color, modifier: Modifier = Modifier, size: Dp = 18.dp) = VectorIcon(Vectors.scan, color, size, modifier)

/** Keyboard (entry mode Type: the in-card button opens the manual entry). */
@Composable
fun KeypadIcon(color: Color, modifier: Modifier = Modifier, size: Dp = 18.dp) = VectorIcon(Vectors.keypad, color, size, modifier)

/** Three lines (list view). */
@Composable
fun ListIcon(color: Color, modifier: Modifier = Modifier, size: Dp = 20.dp) = VectorIcon(Vectors.list, color, size, modifier)

/** Four arrows (arrange seats). */
@Composable
fun ArrangeIcon(color: Color, modifier: Modifier = Modifier, size: Dp = 20.dp) = VectorIcon(Vectors.arrange, color, size, modifier)

/** Vertical three dots (menu). */
@Composable
fun MenuIcon(color: Color, modifier: Modifier = Modifier, size: Dp = 20.dp) = VectorIcon(Vectors.menu, color, size, modifier)

/** Four seats around a table (table view). */
@Composable
fun TableIcon(color: Color, modifier: Modifier = Modifier, size: Dp = 20.dp) = VectorIcon(Vectors.table, color, size, modifier)

/** Flashlight (torch toggle in the scan camera header); [on] adds light rays. */
@Composable
fun TorchIcon(color: Color, modifier: Modifier = Modifier, size: Dp = 20.dp, on: Boolean = false) =
    VectorIcon(if (on) Vectors.torchOn else Vectors.torchOff, color, size, modifier)

/** Warning triangle with "!" (destructive confirm buttons). */
@Composable
fun WarningIcon(color: Color, modifier: Modifier = Modifier, size: Dp = 18.dp) = VectorIcon(Vectors.warning, color, size, modifier)

/** Scoreboard grid (round menu). */
@Composable
fun ScoreboardIcon(color: Color, modifier: Modifier = Modifier, size: Dp = 20.dp) = VectorIcon(Vectors.scoreboard, color, size, modifier)

/** Two triangles to the left (the Rewind story of a past game). */
@Composable
fun RewindIcon(color: Color, modifier: Modifier = Modifier, size: Dp = 20.dp) = VectorIcon(Vectors.rewind, color, size, modifier)

/** Finish flag (round menu "End game"). */
@Composable
fun FlagIcon(color: Color, modifier: Modifier = Modifier, size: Dp = 20.dp) = VectorIcon(Vectors.flag, color, size, modifier)

/** House (round menu "Home"). */
@Composable
fun HomeIcon(color: Color, modifier: Modifier = Modifier, size: Dp = 20.dp) = VectorIcon(Vectors.home, color, size, modifier)

/** Round table with four seats and a clockwise quarter-turn arrow around it (joined game: turn the table). */
@Composable
fun TurnTableIcon(color: Color, modifier: Modifier = Modifier, size: Dp = 20.dp) = VectorIcon(Vectors.turnTable, color, size, modifier)

/** Globe (Home: app language). */
@Composable
fun GlobeIcon(color: Color, modifier: Modifier = Modifier, size: Dp = 20.dp) = VectorIcon(Vectors.globe, color, size, modifier)

/** One person (Home menu: My profile). */
@Composable
fun PersonIcon(color: Color, modifier: Modifier = Modifier, size: Dp = 20.dp) = VectorIcon(Vectors.person, color, size, modifier)

/** A painter's palette (Home menu: Theme). */
@Composable
fun PaletteIcon(color: Color, modifier: Modifier = Modifier, size: Dp = 20.dp) = VectorIcon(Vectors.palette, color, size, modifier)

/** "i" in a circle (Home menu: About & licenses). */
@Composable
fun InfoIcon(color: Color, modifier: Modifier = Modifier, size: Dp = 20.dp) = VectorIcon(Vectors.info, color, size, modifier)

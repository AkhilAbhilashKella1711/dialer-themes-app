package app.dialerthemes.ui.common

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** Small line icons drawn from 24x24 SVG paths, tinted by Icon(). */
object Glyphs {
    private fun icon(d: String, filled: Boolean, width: Float = 1.9f): ImageVector =
        ImageVector.Builder(
            defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes(d),
                fill = if (filled) SolidColor(Color.Black) else null,
                stroke = if (filled) null else SolidColor(Color.Black),
                strokeLineWidth = width,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
        }.build()

    private const val PHONE_D = "M22 16.92v3a2 2 0 0 1-2.18 2 19.79 19.79 0 0 1-8.63-3.07 19.5 19.5 0 0 1-6-6 19.79 19.79 0 0 1-3.07-8.67A2 2 0 0 1 4.11 2h3a2 2 0 0 1 2 1.72 12.84 12.84 0 0 0 .7 2.81 2 2 0 0 1-.45 2.11L8.09 9.91a16 16 0 0 0 6 6l1.27-1.27a2 2 0 0 1 2.11-.45 12.84 12.84 0 0 0 2.81.7A2 2 0 0 1 22 16.92z"

    val Phone by lazy { icon(PHONE_D, true) }
    val Backspace by lazy { icon("M21 5H8.5L3 12l5.5 7H21a1 1 0 0 0 1-1V6a1 1 0 0 0-1-1zM16.5 9.5l-5 5M11.5 9.5l5 5", false) }
    val Message by lazy { icon("M4 5h16v11H8l-4 4z", false) }
    val Clock by lazy { icon("M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18zM12 7v5l3 2", false) }
    val Gear by lazy { icon("M12 15a3 3 0 1 0 0-6 3 3 0 0 0 0 6zM19.4 15a1.65 1.65 0 0 0 .33 1.82l.06.06a2 2 0 1 1-2.83 2.83l-.06-.06a1.65 1.65 0 0 0-1.82-.33 1.65 1.65 0 0 0-1 1.51V21a2 2 0 1 1-4 0v-.09A1.65 1.65 0 0 0 9 19.4a1.65 1.65 0 0 0-1.82.33l-.06.06a2 2 0 1 1-2.83-2.83l.06-.06A1.65 1.65 0 0 0 4.68 15a1.65 1.65 0 0 0-1.51-1H3a2 2 0 1 1 0-4h.09A1.65 1.65 0 0 0 4.6 9a1.65 1.65 0 0 0-.33-1.82l-.06-.06a2 2 0 1 1 2.83-2.83l.06.06A1.65 1.65 0 0 0 9 4.68a1.65 1.65 0 0 0 1-1.51V3a2 2 0 1 1 4 0v.09a1.65 1.65 0 0 0 1 1.51 1.65 1.65 0 0 0 1.82-.33l.06-.06a2 2 0 1 1 2.83 2.83l-.06.06A1.65 1.65 0 0 0 19.4 9a1.65 1.65 0 0 0 1.51 1H21a2 2 0 1 1 0 4h-.09a1.65 1.65 0 0 0-1.51 1z", false) }
    val Palette by lazy { icon("M12 3a9 9 0 1 0 0 18c1 0 1.5-.7 1.5-1.5 0-.9-.7-1.2-.7-2 0-.9.7-1.5 1.6-1.5H16a5 5 0 0 0 5-5c0-4.4-4-8-9-8zM7.5 11h.01M10 7.5h.01M14.5 7.5h.01", false, 2.2f) }
    val Keypad by lazy { icon("M5 4h.01M12 4h.01M19 4h.01M5 11h.01M12 11h.01M19 11h.01M5 18h.01M12 18h.01M19 18h.01", false, 4f) }
    val Person by lazy { icon("M12 12a4 4 0 1 0 0-8 4 4 0 0 0 0 8zM4 21c1-4 4-6 8-6s7 2 8 6", false) }
    val Back by lazy { icon("M15 5l-7 7 7 7", false, 2.2f) }
    val Chevron by lazy { icon("M9 5l7 7-7 7", false, 2f) }
    val Check by lazy { icon("M5 12.5l4.5 4.5L19 7.5", false, 2.6f) }
    val Close by lazy { icon("M6 6l12 12M18 6L6 18", false, 2f) }
    val Shield by lazy { icon("M12 3l8 3v6c0 5-3.5 8-8 9-4.5-1-8-4-8-9V6z", false) }
    val Plus by lazy { icon("M12 5v14M5 12h14", false, 2.2f) }
    val Search by lazy { icon("M11 18a7 7 0 1 0 0-14 7 7 0 0 0 0 14zM21 21l-4.6-4.6", false) }
    val ArrowIn by lazy { icon("M17 7L7 17M7 9v8h8", false) }
    val ArrowOut by lazy { icon("M7 17L17 7M9 7h8v8", false) }
    val Copy by lazy { icon("M9 9h11v11H9zM5 15H4V4h11v1", false) }
    val Edit by lazy { icon("M4 20h4L19 9l-4-4L4 16zM14 6l4 4", false) }
    val Block by lazy { icon("M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18zM5.6 5.6l12.8 12.8", false) }
    val Trash by lazy { icon("M4 7h16M9 7V4h6v3M6 7l1 13h10l1-13M10 11v6M14 11v6", false) }
    val PersonAdd by lazy { icon("M10 12a4 4 0 1 0 0-8 4 4 0 0 0 0 8zM3 21c1-4 3.5-6 7-6 1.2 0 2.3.2 3.2.7M18 14v6M15 17h6", false) }
    val Speaker by lazy { icon("M4 9v6h4l5 4V5L8 9zM16.5 8.5a5 5 0 0 1 0 7M19 6a8.5 8.5 0 0 1 0 12", false) }
    val Mic by lazy { icon("M12 3a3 3 0 0 0-3 3v6a3 3 0 0 0 6 0V6a3 3 0 0 0-3-3zM5 11a7 7 0 0 0 14 0M12 18v3", false) }
    val Pause by lazy { icon("M8 5v14M16 5v14", false, 3f) }
    val Record by lazy { icon("M12 18a6 6 0 1 0 0-12 6 6 0 0 0 0 12z", true) }
    val MicOff by lazy { icon("M3 3l18 18M9 9v3a3 3 0 0 0 5.1 2.1M15 9.3V6a3 3 0 0 0-5.9-.8M5 11a7 7 0 0 0 11.1 5.7M19 11a7 7 0 0 1-.7 3M12 18v3", false) }
    val ChevronDown by lazy { icon("M5 9l7 7 7-7", false, 2.2f) }
    val Open by lazy { icon("M14 4h6v6M20 4l-9 9M18 14v5a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V7a1 1 0 0 1 1-1h5", false) }
}

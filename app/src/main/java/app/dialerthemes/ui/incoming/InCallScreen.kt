package app.dialerthemes.ui.incoming

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dialerthemes.data.ActiveCall
import app.dialerthemes.data.CallButton
import app.dialerthemes.data.PhotoMode
import app.dialerthemes.data.Settings
import app.dialerthemes.ui.common.CappedFontScale
import app.dialerthemes.ui.common.Glyphs
import app.dialerthemes.ui.dialer.formatNumber
import app.dialerthemes.ui.theme.Controls
import app.dialerthemes.ui.theme.Deco
import app.dialerthemes.ui.theme.Fonts
import app.dialerthemes.ui.theme.StyleSpec
import kotlinx.coroutines.delay

/** Time since [since] as 0:42, 12:05 or 1:02:09, ticking every second. Null while dialing. */
@Composable
private fun elapsed(since: Long?): String? {
    if (since == null) return null
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(since) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1000 - now % 1000)
        }
    }
    val s = ((now - since) / 1000).coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s % 3600 / 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

private fun statusText(call: ActiveCall, timer: String?): String =
    if (call.ended) "Call ended" else timer ?: call.status?.takeIf { it.isNotBlank() } ?: "Calling…"

/** The in-call controls, in the order of a phone's in-call grid. */
enum class Control(val label: String, private val match: Regex, val toggles: Boolean) {
    MUTE("Mute", Regex("mute|microphone", RegexOption.IGNORE_CASE), true),
    KEYPAD("Keypad", Regex("keypad|dialpad", RegexOption.IGNORE_CASE), false),
    SPEAKER("Speaker", Regex("speaker", RegexOption.IGNORE_CASE), true),
    ADD("Add call", Regex("add call", RegexOption.IGNORE_CASE), false),
    HOLD("Hold", Regex("hold", RegexOption.IGNORE_CASE), true),
    RECORD("Record", Regex("record", RegexOption.IGNORE_CASE), true);

    /** The phone app's own button for this control on its call alert, when it has one. */
    fun buttonIn(call: ActiveCall): CallButton? = call.buttons.firstOrNull { match.containsMatchIn(it.title) }

    fun icon(on: Boolean): ImageVector = when (this) {
        MUTE -> if (on) Glyphs.MicOff else Glyphs.Mic
        KEYPAD -> Glyphs.Keypad
        SPEAKER -> Glyphs.Speaker
        ADD -> Glyphs.Plus
        HOLD -> Glyphs.Pause
        RECORD -> Glyphs.Record
    }
}

/**
 * The styled screen during a call: who you are talking to, the call timer, the in-call controls
 * drawn in the style's own buttons, and End call. With Call buttons on, each control presses
 * Google Phone's own button behind this screen, and the keypad sends tones through Google Phone's
 * keypad. Without it, controls use the buttons on Google's call alert, or open Google Phone's
 * screen with this one shrunk to a bar.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun InCallScreen(
    spec: StyleSpec,
    call: ActiveCall,
    settings: Settings,
    states: Map<Control, Boolean>,
    keypadHere: Boolean,
    onEnd: () -> Unit,
    onControl: (Control, (Boolean) -> Unit) -> Unit,
    onKeypad: (Boolean) -> Unit,
    onDigit: (Char) -> Unit,
    onGoogleControls: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val photo = call.photo.takeIf { settings.showPhoto && settings.photoMode != PhotoMode.OFF }
    val fullPhoto = photo != null && settings.photoMode == PhotoMode.FULL
    val ink = if (fullPhoto) Color.White else spec.inInk
    val muted = if (fullPhoto) Color(0xD9FFFFFF) else spec.inMuted
    val timer = if (call.ended) null else elapsed(call.connectedAt)
    // Controls switched on from this screen, for buttons whose real state Google Phone does not show.
    var local by remember(call.key) { mutableStateOf(setOf<Control>()) }
    var keypadOpen by remember(call.key) { mutableStateOf(false) }
    var typed by remember(call.key) { mutableStateOf("") }
    fun isOn(c: Control) = c.toggles && (states[c] ?: (c in local))
    val pixel = spec.textFont == Fonts.vt323

    CappedFontScale(1.3f) {
        Box(
            modifier.fillMaxSize().background(spec.inBg)
                // Swallow touches so nothing under the layer is pressed by accident.
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
        ) {
            if (fullPhoto) {
                Image(photo!!, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(0f to Color(0x99000000), 0.35f to Color(0x26000000), 0.6f to Color(0x59000000), 1f to Color(0xF2000000)),
                    ),
                )
            } else {
                DecoLayer(spec)
            }
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 24.dp)) {
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(44.dp).clip(CircleShape).clickable(onClick = onGoogleControls),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Glyphs.ChevronDown, "Make smaller", tint = ink, modifier = Modifier.size(24.dp)) }
                    Spacer(Modifier.width(4.dp))
                    Text(
                        when (spec.deco) {
                            Deco.TERMINAL -> "> call --live"
                            Deco.LCD -> "IN CALL"
                            Deco.BRUTAL -> "ON A CALL"
                            else -> "On a call"
                        },
                        color = muted, fontFamily = spec.textFont,
                        fontWeight = if (spec.deco == Deco.BRUTAL) FontWeight.ExtraBold else FontWeight.Normal,
                        fontSize = if (pixel) 24.sp else 15.sp, modifier = Modifier.weight(1f),
                    )
                    Text(
                        "Google screen", color = ink, fontFamily = spec.textFont, fontSize = if (pixel) 20.sp else 13.sp,
                        modifier = Modifier.clip(RoundedCornerShape(50))
                            .background(if (ink.luminance() > 0.5f) Color(0x47000000) else Color(0x99FFFFFF))
                            .border(1.dp, ink.copy(alpha = 0.25f), RoundedCornerShape(50))
                            .clickable(onClick = onGoogleControls).padding(horizontal = 12.dp, vertical = 7.dp),
                    )
                }
                val start = spec.alignStart
                if (keypadOpen) {
                    // Keypad: the caller shrinks to one line and the keys take the space.
                    Spacer(Modifier.height(18.dp))
                    Column(
                        Modifier.fillMaxWidth(),
                        horizontalAlignment = if (start) Alignment.Start else Alignment.CenterHorizontally,
                    ) {
                        Text(
                            if (spec.nameUpper) call.name.uppercase() else call.name, color = ink, fontFamily = spec.nameFont,
                            fontWeight = spec.nameWeight, fontSize = if (pixel) 30.sp else 24.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        Text(statusText(call, timer), color = muted, fontFamily = spec.textFont, fontSize = if (pixel) 22.sp else 15.sp)
                    }
                    // The keys you typed, centred in the space above the keypad.
                    Spacer(Modifier.weight(1f))
                    Text(
                        typed.takeLast(16).ifEmpty { " " }, color = ink, fontFamily = spec.digitFont, fontWeight = spec.digitWeight,
                        fontSize = if (pixel) 44.sp else 36.sp, maxLines = 1, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.weight(1f))
                    InCallKeys(spec, fullPhoto) { d ->
                        typed += d
                        onDigit(d)
                    }
                    Spacer(Modifier.height(22.dp))
                    KeypadBottom(spec, ink, onHide = { keypadOpen = false; onKeypad(false) }, onEnd = onEnd)
                    Spacer(Modifier.height(24.dp))
                } else {
                    Spacer(Modifier.height(if (fullPhoto) 24.dp else 30.dp))
                    Column(
                        Modifier.fillMaxWidth(),
                        horizontalAlignment = if (start) Alignment.Start else Alignment.CenterHorizontally,
                    ) {
                        if (!fullPhoto) {
                            Avatar(spec, call.name, photo, if (spec.deco == Deco.NOTHING_RINGS) 120.dp else 104.dp, generic = call.isSpam)
                            Spacer(Modifier.height(20.dp))
                        }
                        CallerName(spec, call.name, ink, start)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            statusText(call, timer), color = if (timer != null) ink else muted, fontFamily = spec.textFont,
                            fontWeight = FontWeight.SemiBold, fontSize = if (pixel) 30.sp else 20.sp,
                            textAlign = if (start) TextAlign.Start else TextAlign.Center,
                        )
                        val number = call.number?.let(::formatNumber)
                        if (number != null && number.filter(Char::isDigit) != call.name.filter(Char::isDigit)) {
                            Spacer(Modifier.height(4.dp))
                            Text(number, color = muted, fontFamily = spec.textFont, fontSize = if (pixel) 24.sp else 16.sp)
                        }
                        if (call.isSpam) {
                            Spacer(Modifier.height(12.dp))
                            Badge("Suspected spam", Color(0xFFD93025), spec.textFont)
                        }
                        if (call.isSample) {
                            Spacer(Modifier.height(12.dp))
                            Badge("Test call", Color(0x66000000), spec.textFont)
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    // After the call ends the controls stay in place, faded, until the screen closes.
                    Column(Modifier.alpha(if (call.ended) 0.35f else 1f)) {
                    Control.entries.chunked(3).forEachIndexed { row, controls ->
                        if (row > 0) Spacer(Modifier.height(if (spec.controls == Controls.PILLS) 14.dp else 18.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                            controls.forEach { c ->
                                ControlButton(spec, c, isOn(c), ink, fullPhoto) {
                                    if (c == Control.KEYPAD && keypadHere) {
                                        keypadOpen = true
                                        onKeypad(true)
                                    } else {
                                        onControl(c) { pressed ->
                                            // Shown from this screen only when Google Phone's own state cannot be read.
                                            if (pressed && c.toggles && states[c] == null) local = if (c in local) local - c else local + c
                                        }
                                    }
                                }
                            }
                        }
                    }
                    }
                    Spacer(Modifier.height(30.dp))
                    EndButton(spec, ink, onEnd)
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }
}

/** The in-call keypad, its keys drawn like the style's control buttons. */
@Composable
private fun InCallKeys(spec: StyleSpec, fullPhoto: Boolean, onDigit: (Char) -> Unit) {
    val letters = listOf("", "ABC", "DEF", "GHI", "JKL", "MNO", "PQRS", "TUV", "WXYZ", "", "+", "")
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(if (spec.controls == Controls.CIRCLES) 12.dp else 10.dp)) {
        "123456789*0#".chunked(3).forEachIndexed { r, keys ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                keys.forEachIndexed { k, d ->
                    Box(Modifier.width(100.dp), contentAlignment = Alignment.Center) {
                        KeyTile(spec, d, letters[r * 3 + k], fullPhoto) { onDigit(d) }
                    }
                }
            }
        }
    }
}

@Composable
private fun KeyTile(spec: StyleSpec, d: Char, letters: String, fullPhoto: Boolean, onClick: () -> Unit) {
    val pixel = spec.textFont == Fonts.vt323
    val fill = if (fullPhoto) Color(0x33FFFFFF) else spec.chipFill
    val keyInk = if (fullPhoto) Color.White else spec.chipInk
    val size = if (spec.controls == Controls.CIRCLES) Modifier.size(72.dp) else Modifier.size(width = 92.dp, height = 60.dp)
    Box(size.tile(spec, tileShape(spec, false), fill).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                if (spec.bracketDigits) "[$d]" else d.toString(), color = keyInk, fontFamily = spec.digitFont,
                fontWeight = spec.digitWeight, fontSize = if (pixel) 34.sp else 28.sp, lineHeight = if (pixel) 34.sp else 30.sp,
            )
            if (letters.isNotEmpty()) {
                Text(
                    if (spec.lowerLetters) letters.lowercase() else letters, color = keyInk.copy(alpha = 0.65f),
                    fontFamily = spec.textFont, fontWeight = FontWeight.Bold, fontSize = if (pixel) 14.sp else 9.sp,
                    letterSpacing = if (spec.lowerLetters) 0.sp else 1.2.sp, lineHeight = 11.sp,
                )
            }
        }
    }
}

/** Hide and End under the keypad: side by side for round styles, stacked for wide End buttons. */
@Composable
private fun KeypadBottom(spec: StyleSpec, ink: Color, onHide: () -> Unit, onEnd: () -> Unit) {
    val hide = when {
        spec.deco == Deco.TERMINAL -> "[hide]"
        spec.nameUpper || spec.deco == Deco.BRUTAL -> "HIDE"
        else -> "Hide"
    }
    val hideText = @Composable { m: Modifier ->
        Text(
            hide, color = ink, fontFamily = spec.textFont, fontWeight = FontWeight.SemiBold,
            fontSize = if (spec.textFont == Fonts.vt323) 24.sp else 16.sp,
            modifier = m.clip(RoundedCornerShape(50)).clickable(onClick = onHide).padding(horizontal = 18.dp, vertical = 10.dp),
        )
    }
    if (spec.controls == Controls.CIRCLES) {
        Box(Modifier.fillMaxWidth()) {
            Box(Modifier.align(Alignment.Center)) { RoundButton(spec, "End", spec.decline, spec.declineIcon, 135f, ink, onEnd) }
            hideText(Modifier.align(Alignment.CenterEnd).padding(bottom = 22.dp))
        }
    } else {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { hideText(Modifier) }
        Spacer(Modifier.height(6.dp))
        EndButton(spec, ink, onEnd)
    }
}

/** The shape of the style's control buttons and in-call keys. */
private fun tileShape(spec: StyleSpec, on: Boolean): Shape = when (spec.controls) {
    Controls.CIRCLES -> CircleShape
    Controls.PILLS -> RoundedCornerShape(if (on) 50 else 30)
    Controls.BLOCKS -> when (spec.deco) {
        Deco.BRUTAL -> RoundedCornerShape(14.dp)
        Deco.TERMINAL, Deco.LCD -> RoundedCornerShape(4.dp)
        else -> RectangleShape
    }
}

/** Fill, border, hard shadow and bubble shine of the style's control buttons. */
private fun Modifier.tile(spec: StyleSpec, shape: Shape, fill: Color): Modifier {
    var m = this
    if (spec.blockShadow != Color.Transparent) {
        m = m.drawBehind { translate(4.dp.toPx(), 4.dp.toPx()) { drawOutline(shape.createOutline(size, layoutDirection, this), spec.blockShadow) } }
    }
    m = m.clip(shape).background(fill)
    if (spec.controlBorderW > 0.dp) m = m.border(spec.controlBorderW, spec.controlBorder, shape)
    if (spec.deco == Deco.BUBBLES) {
        m = m.drawBehind {
            drawOval(Color(0x8CFFFFFF), Offset(size.width * 0.22f, size.height * 0.12f), Size(size.width * 0.26f, size.height * 0.14f))
        }
    }
    return m
}

@Composable
private fun EndButton(spec: StyleSpec, ink: Color, onEnd: () -> Unit) {
    when (spec.controls) {
        Controls.CIRCLES -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            RoundButton(spec, "End", spec.decline, spec.declineIcon, 135f, ink, onEnd)
        }
        Controls.PILLS -> WideButton(spec, "End call", spec.decline, spec.declineIcon, 135f, RoundedCornerShape(50), Modifier.fillMaxWidth(), onEnd)
        Controls.BLOCKS -> {
            val shape = when (spec.deco) {
                Deco.BRUTAL -> RoundedCornerShape(14.dp)
                Deco.TERMINAL, Deco.LCD -> RoundedCornerShape(4.dp)
                else -> RectangleShape
            }
            WideButton(
                spec, if (spec.deco == Deco.TERMINAL) "[x] hang_up" else "END CALL", spec.decline, spec.declineIcon, 135f,
                shape, Modifier.fillMaxWidth(), onEnd,
            )
        }
    }
}

/**
 * One in-call control, drawn like the style's own buttons: circles for round styles, rounded
 * tiles that turn into pills when on for pill styles, and bordered blocks for block styles.
 */
@Composable
private fun ControlButton(spec: StyleSpec, c: Control, on: Boolean, ink: Color, fullPhoto: Boolean, onClick: () -> Unit) {
    val pixel = spec.textFont == Fonts.vt323
    val shape = tileShape(spec, on)
    val size = when (spec.controls) {
        Controls.CIRCLES -> Modifier.size(72.dp)
        Controls.PILLS -> Modifier.size(width = 92.dp, height = 64.dp)
        Controls.BLOCKS -> Modifier.size(width = 92.dp, height = 70.dp)
    }
    // On: round styles invert like a phone's in-call grid; pill and block styles use their answer colour.
    val idleFill = if (fullPhoto) Color(0x33FFFFFF) else spec.chipFill
    val idleInk = if (fullPhoto) Color.White else spec.chipInk
    val onFill = if (spec.controls == Controls.CIRCLES || fullPhoto) ink else spec.answer
    val onInk = if (spec.controls == Controls.CIRCLES || fullPhoto) (if (ink.luminance() > 0.5f) Color.Black else Color.White) else spec.answerIcon
    val m = size.tile(spec, shape, if (on) onFill else idleFill)
    val tint = when {
        c == Control.RECORD && on -> Color(0xFFE53935)
        on -> onInk
        c == Control.RECORD -> Color(0xFFE53935)
        else -> idleInk
    }
    Column(Modifier.width(100.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(m.clickable(onClick = onClick), contentAlignment = Alignment.Center) {
            Icon(c.icon(on), c.label, tint = tint, modifier = Modifier.size(if (c == Control.RECORD) 22.dp else 26.dp))
        }
        Spacer(Modifier.height(7.dp))
        val label = when {
            spec.deco == Deco.TERMINAL -> "[" + c.label.lowercase().replace(' ', '_') + "]"
            spec.nameUpper || spec.deco == Deco.BRUTAL -> c.label.uppercase()
            else -> c.label
        }
        Text(
            label, color = ink, fontFamily = spec.textFont, textAlign = TextAlign.Center, maxLines = 1,
            fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
            fontSize = if (pixel) 20.sp else 13.sp,
        )
    }
}

/**
 * The in-call screen shrunk to a bar at the top, so Google Phone's in-call screen is usable
 * underneath. Tap the bar to bring the styled screen back.
 */
@Composable
fun InCallBar(spec: StyleSpec, call: ActiveCall, onExpand: () -> Unit, onEnd: () -> Unit) {
    val timer = elapsed(call.connectedAt)
    val shape = RoundedCornerShape(if (spec.controls == Controls.BLOCKS) 12.dp else 40.dp)
    CappedFontScale(1.3f) {
        Box(Modifier.statusBarsPadding().padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 10.dp)) {
            Row(
                Modifier.widthIn(min = 240.dp, max = 420.dp).shadow(10.dp, shape).clip(shape).background(spec.inBg)
                    .border(if (spec.controlBorderW > 0.dp) spec.controlBorderW else 1.dp, if (spec.controlBorderW > 0.dp) spec.controlBorder else spec.inInk.copy(alpha = 0.18f), shape)
                    .clickable(onClick = onExpand).padding(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Avatar(spec, call.name, call.photo, 44.dp, generic = call.isSpam)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f, fill = false)) {
                    Text(
                        call.name, color = spec.inInk, fontFamily = spec.textFont, fontWeight = FontWeight.Bold,
                        fontSize = if (spec.textFont == Fonts.vt323) 22.sp else 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        statusText(call, timer), color = spec.inMuted, fontFamily = spec.textFont,
                        fontSize = if (spec.textFont == Fonts.vt323) 20.sp else 13.sp, maxLines = 1,
                    )
                }
                Spacer(Modifier.width(14.dp))
                Box(
                    Modifier.size(44.dp).clip(if (spec.controls == Controls.BLOCKS) RoundedCornerShape(8.dp) else CircleShape)
                        .background(spec.decline).clickable(onClick = onEnd),
                    contentAlignment = Alignment.Center,
                ) { Icon(Glyphs.Phone, "End call", tint = spec.declineIcon, modifier = Modifier.size(20.dp).rotate(135f)) }
            }
        }
    }
}

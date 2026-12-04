package app.dialerthemes.ui.dialer

import android.telephony.PhoneNumberUtils
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dialerthemes.data.ContactMatch
import app.dialerthemes.ui.common.Glyphs
import app.dialerthemes.ui.theme.Deco
import app.dialerthemes.ui.theme.Fonts
import app.dialerthemes.ui.theme.KeyShape
import app.dialerthemes.ui.theme.StyleSpec
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

private const val DIGITS = "123456789*0#"
private val LETTERS = listOf("", "ABC", "DEF", "GHI", "JKL", "MNO", "PQRS", "TUV", "WXYZ", "", "+", "")

fun formatNumber(raw: String): String {
    if (raw.length < 4 || raw.any { it == '*' || it == '#' }) return raw
    return runCatching { PhoneNumberUtils.formatNumber(raw, Locale.getDefault().country) }.getOrNull() ?: raw
}

@Composable
fun DialerPad(
    spec: StyleSpec,
    number: String,
    match: ContactMatch?,
    onDigit: (Char) -> Unit,
    onLongDigit: (Char) -> Unit,
    onBackspace: () -> Unit,
    onClear: () -> Unit,
    onCall: () -> Unit,
    onPickMatch: (ContactMatch) -> Unit,
    modifier: Modifier = Modifier,
) {
    val start = spec.keyShape == KeyShape.GRID || spec.deco == Deco.TERMINAL
    Column(modifier.fillMaxSize()) {
        Box(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 24.dp),
            contentAlignment = if (start) Alignment.BottomStart else Alignment.BottomCenter,
        ) {
            Column(horizontalAlignment = if (start) Alignment.Start else Alignment.CenterHorizontally) {
                if (spec.deco == Deco.TERMINAL) {
                    Text("~/phone \$ keypad", color = spec.muted, fontFamily = spec.textFont, fontSize = 13.sp)
                    Spacer(Modifier.height(10.dp))
                }
                val shown = formatNumber(number)
                val size = when {
                    shown.length > 16 -> spec.numberSize * 0.62f
                    shown.length > 12 -> spec.numberSize * 0.8f
                    else -> spec.numberSize
                }
                Text(
                    text = if (number.isEmpty()) " " else spec.numberPrefix + shown,
                    color = spec.ink, fontFamily = spec.numberFont, fontWeight = spec.numberWeight,
                    fontSize = size, maxLines = 1, overflow = TextOverflow.Clip,
                )
                Spacer(Modifier.height(8.dp))
                Box(Modifier.height(36.dp), contentAlignment = Alignment.Center) {
                    if (match != null) {
                        Text(
                            text = (if (spec.deco == Deco.TERMINAL) "> match: " else "") + match.name + ", " + match.label.lowercase(),
                            color = spec.muted, fontFamily = spec.textFont, fontSize = 15.sp, maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clip(RoundedCornerShape(18.dp)).clickable { onPickMatch(match) }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        if (spec.keyShape == KeyShape.ROTARY) {
            RotaryDial(spec, onDigit, Modifier.align(Alignment.CenterHorizontally))
        } else {
            Keypad(spec, onDigit, onLongDigit)
        }
        Spacer(Modifier.height(18.dp))
        CallRow(spec, onCall, onBackspace, onClear)
        Spacer(Modifier.height(14.dp))
    }
}

@Composable
fun Keypad(spec: StyleSpec, onDigit: (Char) -> Unit, onLongDigit: (Char) -> Unit = {}) {
    when (spec.keyShape) {
        KeyShape.CIRCLE -> Column(
            Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            for (r in 0 until 4) Row(horizontalArrangement = Arrangement.spacedBy(26.dp)) {
                for (c in 0 until 3) DialKey(spec, r * 3 + c, Modifier.size(76.dp), onDigit, onLongDigit)
            }
        }
        KeyShape.GRID -> Column(
            Modifier.fillMaxWidth().background(spec.ink).padding(vertical = 1.dp),
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            for (r in 0 until 4) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                for (c in 0 until 3) DialKey(spec, r * 3 + c, Modifier.weight(1f).height(80.dp), onDigit, onLongDigit)
            }
        }
        else -> {
            val h = when (spec.keyShape) { KeyShape.PILL -> 62.dp; KeyShape.OPEN -> 74.dp; else -> 68.dp }
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(if (spec.keyShape == KeyShape.OPEN) 4.dp else 12.dp),
            ) {
                for (r in 0 until 4) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    for (c in 0 until 3) DialKey(spec, r * 3 + c, Modifier.weight(1f).height(h), onDigit, onLongDigit)
                }
            }
        }
    }
}

private fun keyShapeOf(spec: StyleSpec): Shape = when (spec.keyShape) {
    KeyShape.CIRCLE -> CircleShape
    KeyShape.PILL, KeyShape.OPEN -> RoundedCornerShape(50)
    KeyShape.SQUARE -> RoundedCornerShape(spec.corner)
    else -> RectangleShape
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DialKey(spec: StyleSpec, index: Int, modifier: Modifier, onDigit: (Char) -> Unit, onLongDigit: (Char) -> Unit = {}) {
    val d = DIGITS[index]
    val letters = LETTERS[index].let { if (spec.lowerLetters) it.lowercase() else it }
    val shape = keyShapeOf(spec)
    val fill = if (spec.keyFills.isNotEmpty()) spec.keyFills[index % spec.keyFills.size] else spec.keyFill
    val shadow = spec.keyShadow
    val sideways = spec.keyShape == KeyShape.SQUARE
    var m = modifier
    if (shadow != Color.Transparent) {
        m = m.drawBehind {
            val o = (if (sideways) 4.dp else 5.dp).toPx()
            val outline = shape.createOutline(size, layoutDirection, this)
            translate(if (sideways) o else 0f, o) { drawOutline(outline, shadow) }
        }
    }
    m = m.clip(shape).background(fill)
    if (spec.keyBorderW > 0.dp) m = m.border(spec.keyBorderW, spec.keyBorder, shape)
    if (spec.deco == Deco.BUBBLES) {
        m = m.drawWithContent {
            drawContent()
            drawOval(
                Color.White.copy(alpha = 0.55f),
                topLeft = Offset(size.width * 0.22f, size.height * 0.13f),
                size = Size(size.width * 0.24f, size.height * 0.13f),
            )
        }
    }
    m = m.combinedClickable(
        onClick = { onDigit(d) },
        // Hold 0 for "+", hold 1 for voicemail, as in Google Phone.
        onLongClick = if (d == '0' || d == '1') ({ onLongDigit(d) }) else null,
    )
    val label = if (spec.bracketDigits) "[$d]" else d.toString()
    if (spec.keyShape == KeyShape.GRID) {
        Box(m.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text(label, Modifier.align(Alignment.TopStart), color = spec.ink, fontFamily = spec.digitFont,
                fontWeight = spec.digitWeight, fontSize = spec.digitSize, lineHeight = spec.digitSize)
            Text(letters, Modifier.align(Alignment.BottomEnd), color = spec.muted, fontFamily = spec.textFont, fontSize = 11.sp)
        }
    } else {
        Box(m, contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(label, color = spec.ink, fontFamily = spec.digitFont, fontWeight = spec.digitWeight,
                    fontSize = spec.digitSize, lineHeight = spec.digitSize)
                Text(
                    letters.ifEmpty { " " }, color = spec.muted, fontFamily = spec.textFont,
                    fontWeight = FontWeight.Bold, fontSize = if (spec.textFont == Fonts.vt323) 16.sp else 10.sp,
                    letterSpacing = if (spec.lowerLetters) 0.sp else 1.5.sp, lineHeight = 13.sp,
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CallRow(spec: StyleSpec, onCall: () -> Unit, onBackspace: () -> Unit, onClear: () -> Unit) {
    val back: @Composable (Modifier) -> Unit = { mod ->
        Box(
            mod.clip(CircleShape).combinedClickable(onClick = onBackspace, onLongClick = onClear),
            contentAlignment = Alignment.Center,
        ) { Icon(Glyphs.Backspace, "Delete", tint = spec.muted, modifier = Modifier.size(28.dp)) }
    }
    if (spec.callWide) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            CallButton(spec, onCall, Modifier.weight(1f).height(66.dp))
            Spacer(Modifier.width(12.dp))
            back(Modifier.size(64.dp))
        }
    } else {
        Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.weight(1f))
            CallButton(spec, onCall, Modifier.size(76.dp))
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { back(Modifier.size(64.dp)) }
        }
    }
}

@Composable
fun CallButton(spec: StyleSpec, onCall: () -> Unit, modifier: Modifier) {
    val squared = spec.keyShape == KeyShape.SQUARE || spec.keyShape == KeyShape.GRID
    val shape: Shape = if (squared) RoundedCornerShape(spec.corner) else CircleShape
    var m = modifier
    if (spec.keyShadow != Color.Transparent && squared) {
        m = m.drawBehind {
            val o = 5.dp.toPx()
            translate(o, o) { drawOutline(shape.createOutline(size, layoutDirection, this), spec.keyShadow) }
        }
    }
    m = m.clip(shape).background(spec.callFill)
    if (squared && spec.keyBorderW > 0.dp) m = m.border(spec.keyBorderW, if (spec.deco == Deco.TERMINAL) spec.ink else spec.keyBorder, shape)
    Row(
        m.clickable(onClick = onCall),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Glyphs.Phone, "Call", tint = spec.callIcon, modifier = Modifier.size(28.dp))
        if (spec.callLabel != null) {
            Spacer(Modifier.width(10.dp))
            Text(spec.callLabel, color = spec.callIcon, fontFamily = spec.textFont, fontWeight = FontWeight.Bold,
                fontSize = if (spec.textFont == Fonts.vt323) 30.sp else 20.sp)
        }
    }
}

/** A dial you tap: the wheel turns to the brass stop and back, then the digit is added. */
@Composable
fun RotaryDial(spec: StyleSpec, onDigit: (Char) -> Unit, modifier: Modifier = Modifier, diameter: Dp = 300.dp) {
    val rot = remember { Animatable(0f) }
    val busy = remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val measurer = rememberTextMeasurer()
    val plate = Color(0xFFEFE6CF)
    val dark = Color(0xFF173A2B)
    val brass = Color(0xFFC9A24A)
    val holeDigits = "1234567890"
    Canvas(
        modifier.size(diameter).pointerInput(Unit) {
            detectTapGestures { p ->
                if (busy.value) return@detectTapGestures
                val c = Offset(size.width / 2f, size.height / 2f)
                val r = size.width / 2f
                for (i in 0 until 10) {
                    val a = Math.toRadians((75 - 30 * i).toDouble())
                    val hc = Offset(c.x + r * 0.70f * sin(a).toFloat(), c.y - r * 0.70f * cos(a).toFloat())
                    if ((p - hc).getDistance() <= r * 0.18f) {
                        val sweep = ((120 - (75 - 30 * i)) % 360 + 360) % 360
                        scope.launch {
                            busy.value = true
                            rot.animateTo(sweep.toFloat(), tween(220 + sweep * 2))
                            onDigit(holeDigits[i])
                            rot.animateTo(0f, tween(380 + sweep * 2))
                            busy.value = false
                        }
                        break
                    }
                }
            }
        },
    ) {
        val c = center
        val r = size.minDimension / 2f
        drawCircle(Color(0x8C08170F), r, c + Offset(0f, 8.dp.toPx()))
        drawCircle(plate, r, c)
        rotate(rot.value, c) {
            drawCircle(Brush.linearGradient(listOf(Color(0xFF2D6650), Color(0xFF143424))), r * 0.94f, c)
            for (i in 0 until 10) {
                val a = Math.toRadians((75 - 30 * i).toDouble())
                val hc = Offset(c.x + r * 0.70f * sin(a).toFloat(), c.y - r * 0.70f * cos(a).toFloat())
                drawCircle(plate, r * 0.15f, hc)
                drawCircle(Color(0xFF0C2219), r * 0.15f, hc, style = Stroke(2.dp.toPx()))
                val t = measurer.measure(holeDigits[i].toString(), TextStyle(fontFamily = spec.digitFont, fontSize = 22.sp, color = dark))
                drawText(t, topLeft = hc - Offset(t.size.width / 2f, t.size.height / 2f))
            }
        }
        drawCircle(plate, r * 0.35f, c)
        drawCircle(brass, r * 0.35f, c, style = Stroke(4.dp.toPx()))
        val sa = Math.toRadians(120.0)
        drawCircle(brass, r * 0.07f, Offset(c.x + r * 0.93f * sin(sa).toFloat(), c.y - r * 0.93f * cos(sa).toFloat()))
        val label = measurer.measure("Turn", TextStyle(fontFamily = Fonts.dmSerif, fontSize = 20.sp, color = dark))
        drawText(label, topLeft = c - Offset(label.size.width / 2f, label.size.height / 2f))
    }
}

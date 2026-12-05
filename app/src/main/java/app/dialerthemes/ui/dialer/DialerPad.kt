package app.dialerthemes.ui.dialer

import android.telephony.PhoneNumberUtils
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dialerthemes.data.Suggestion
import app.dialerthemes.ui.common.Glyphs
import app.dialerthemes.ui.common.rememberCallerPhoto
import app.dialerthemes.ui.theme.Deco
import app.dialerthemes.ui.theme.Fonts
import app.dialerthemes.ui.theme.KeyShape
import app.dialerthemes.ui.theme.StyleSpec
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.launch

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
    suggestions: List<Suggestion>,
    onDigit: (Char) -> Unit,
    onLongDigit: (Char) -> Unit,
    onBackspace: () -> Unit,
    onClear: () -> Unit,
    onCall: () -> Unit,
    onOpenSuggestion: (Suggestion) -> Unit,
    onCallSuggestion: (Suggestion) -> Unit,
    modifier: Modifier = Modifier,
) {
    val start = spec.keyShape == KeyShape.GRID || spec.deco == Deco.TERMINAL
    val exact = suggestions.firstOrNull { it.exact }
    val others = suggestions.filter { !it.exact }
    // The keys can be put away while typing, so the matches get the whole screen. Tapping the
    // number brings them back, and each new number starts with them showing.
    var keysOpen by rememberSaveable { mutableStateOf(true) }
    LaunchedEffect(number.isEmpty()) { if (number.isEmpty()) keysOpen = true }
    val canHide = number.isNotEmpty()
    var dragged by remember { mutableFloatStateOf(0f) }
    val dragState = rememberDraggableState { dragged += it }
    val dropAt = with(LocalDensity.current) { 48.dp.toPx() }
    Column(modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).fillMaxWidth()) {
            if (others.isNotEmpty()) {
                // Best match at the top; more matches scroll below it. Each new digit starts again from the top.
                val listState = rememberLazyListState()
                LaunchedEffect(number) { listState.scrollToItem(0) }
                LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = listState) {
                    items(others, key = { it.contact.name + "|" + it.contact.number.filter(Char::isDigit).takeLast(10) }) { s ->
                        SuggestionRow(spec, s, { onOpenSuggestion(s) }, { onCallSuggestion(s) })
                    }
                }
            } else {
                Spacer(Modifier.weight(1f))
            }
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                horizontalAlignment = if (start) Alignment.Start else Alignment.CenterHorizontally,
            ) {
                if (spec.deco == Deco.TERMINAL) {
                    Text("~/phone \$ keypad", color = spec.muted, fontFamily = spec.textFont, fontSize = 13.sp, maxLines = 1)
                    Spacer(Modifier.height(6.dp))
                }
                NumberText(
                    spec, if (number.isEmpty()) "" else spec.numberPrefix + formatNumber(number), start,
                    if (keysOpen) Modifier else Modifier.clip(RoundedCornerShape(12.dp)).clickable { keysOpen = true },
                )
                Box(Modifier.height(34.dp), contentAlignment = Alignment.Center) {
                    if (exact != null) {
                        val c = exact.contact
                        Text(
                            text = (if (spec.deco == Deco.TERMINAL) "> match: " else "") + c.name + ", " + c.label,
                            color = spec.muted, fontFamily = spec.textFont, fontSize = if (spec.textFont == Fonts.vt323) 20.sp else 15.sp, maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clip(RoundedCornerShape(18.dp)).clickable { onOpenSuggestion(exact) }
                                .padding(horizontal = 12.dp, vertical = 5.dp),
                        )
                    }
                }
            }
        }
        AnimatedVisibility(
            visible = keysOpen,
            enter = expandVertically(expandFrom = Alignment.Top) + fadeIn(),
            exit = shrinkVertically(shrinkTowards = Alignment.Top) + fadeOut(),
        ) {
            // A swipe down on the keys puts them away too.
            Column(
                Modifier.fillMaxWidth().draggable(
                    dragState, Orientation.Vertical, enabled = canHide,
                    onDragStarted = { dragged = 0f },
                    onDragStopped = { if (dragged > dropAt) keysOpen = false; dragged = 0f },
                ),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(Modifier.height(6.dp))
                if (spec.keyShape == KeyShape.ROTARY) {
                    RotaryDial(spec, onDigit, diameter = 268.dp)
                } else {
                    Keypad(spec, onDigit, onLongDigit)
                }
                Spacer(Modifier.height(12.dp))
            }
        }
        if (!keysOpen) Spacer(Modifier.height(10.dp))
        CallRow(spec, onCall, onBackspace, onClear, keysOpen = keysOpen, showToggle = canHide, onToggleKeys = { keysOpen = !keysOpen })
        Spacer(Modifier.height(10.dp))
    }
}

/**
 * The typed number on one line. It never wraps: when the number is wider than the screen the
 * text shrinks to fit, and if it is still too wide the start is cut and shown as "…".
 */
@Composable
private fun NumberText(spec: StyleSpec, text: String, start: Boolean, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val base = spec.numberSize
    val style = TextStyle(
        color = spec.ink, fontFamily = spec.numberFont, fontWeight = spec.numberWeight,
        fontSize = base, lineHeight = base * 1.2f, textAlign = if (start) TextAlign.Start else TextAlign.Center,
    )
    val boxH = with(density) { (base * 1.25f).toDp() }
    BoxWithConstraints(
        modifier.fillMaxWidth().height(boxH),
        contentAlignment = if (start) Alignment.CenterStart else Alignment.Center,
    ) {
        val maxPx = constraints.maxWidth
        val fit = remember(text, maxPx, spec.id, density) {
            fun width(t: String, st: TextStyle) = measurer.measure(t, st, softWrap = false, maxLines = 1).size.width
            val w = width(text, style)
            if (text.isEmpty() || w <= maxPx) {
                style to text
            } else {
                val scale = (maxPx.toFloat() / w * 0.97f).coerceAtLeast(0.55f)
                val small = style.copy(fontSize = base * scale, lineHeight = base * scale * 1.2f)
                var keep = text.length
                var shown = text
                while (keep > 4 && width(shown, small) > maxPx) {
                    keep--
                    shown = "…" + text.takeLast(keep)
                }
                small to shown
            }
        }
        Text(fit.second, style = fit.first, maxLines = 1, softWrap = false, modifier = Modifier.fillMaxWidth())
    }
}

private fun highlighted(text: String, range: IntRange?, style: SpanStyle): AnnotatedString = buildAnnotatedString {
    append(text)
    if (range != null && range.first >= 0 && range.first <= range.last && range.last < text.length) {
        addStyle(style, range.first, range.last + 1)
    }
}

/** One matching contact under the number: name and number with the matched part marked. */
@Composable
private fun SuggestionRow(spec: StyleSpec, s: Suggestion, onOpen: () -> Unit, onCall: () -> Unit) {
    val c = s.contact
    val pixel = spec.textFont == Fonts.vt323
    val mark = if (spec.navActive == spec.ink) SpanStyle(fontWeight = FontWeight.Bold, textDecoration = TextDecoration.Underline)
    else SpanStyle(color = spec.navActive, fontWeight = FontWeight.Bold)
    val spam = c.label.startsWith("Spam")
    val squared = spec.keyShape == KeyShape.SQUARE || spec.keyShape == KeyShape.GRID
    val shape: Shape = if (squared) RoundedCornerShape(minOf(spec.corner.value, 10f).dp) else CircleShape
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(horizontal = 20.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val photo = rememberCallerPhoto(c.photoUri, c.number)
        Box(
            Modifier.size(40.dp).clip(CircleShape).background(spec.ink.copy(alpha = 0.1f))
                .then(if (spec.keyBorderW > 0.dp) Modifier.border(1.dp, spec.keyBorder, CircleShape) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            val img = photo.value
            val initial = c.name.firstOrNull { it.isLetter() }?.uppercase()
            when {
                img != null -> Image(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                spam -> Icon(Glyphs.Shield, null, tint = Color(0xFFE5483B), modifier = Modifier.size(20.dp))
                initial != null ->
                    Text(initial, color = spec.ink, fontFamily = spec.textFont, fontWeight = FontWeight.Bold, fontSize = if (pixel) 24.sp else 17.sp)
                else -> Icon(Glyphs.Person, null, tint = spec.muted, modifier = Modifier.size(20.dp))
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                highlighted(c.name, s.nameMatch, mark), color = if (spam) Color(0xFFE5483B) else spec.ink,
                fontFamily = spec.textFont, fontWeight = FontWeight.SemiBold, fontSize = if (pixel) 22.sp else 16.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            val prefix = c.label + ", "
            Text(
                highlighted(prefix + c.number, s.numberMatch?.let { (it.first + prefix.length)..(it.last + prefix.length) }, mark),
                color = spec.muted, fontFamily = spec.textFont, fontSize = if (pixel) 18.sp else 13.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        Box(
            Modifier.size(40.dp).clip(if (squared) shape else CircleShape).background(spec.callFill).clickable(onClick = onCall),
            contentAlignment = Alignment.Center,
        ) { Icon(Glyphs.Phone, "Call " + c.name, tint = spec.callIcon, modifier = Modifier.size(18.dp)) }
    }
}

@Composable
fun Keypad(spec: StyleSpec, onDigit: (Char) -> Unit, onLongDigit: (Char) -> Unit = {}) {
    when (spec.keyShape) {
        // Keys are kept compact so the matching contacts above the number stay in view while you type.
        KeyShape.CIRCLE -> Column(
            Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            for (r in 0 until 4) Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                for (c in 0 until 3) DialKey(spec, r * 3 + c, Modifier.size(64.dp), onDigit, onLongDigit)
            }
        }
        KeyShape.GRID -> Column(
            Modifier.fillMaxWidth().background(spec.ink).padding(vertical = 1.dp),
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            for (r in 0 until 4) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                for (c in 0 until 3) DialKey(spec, r * 3 + c, Modifier.weight(1f).height(64.dp), onDigit, onLongDigit)
            }
        }
        else -> {
            val h = when (spec.keyShape) { KeyShape.PILL -> 52.dp; KeyShape.OPEN -> 60.dp; else -> 56.dp }
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(if (spec.keyShape == KeyShape.OPEN) 2.dp else 9.dp),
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
    val digitSize = spec.digitSize * 0.88f
    if (spec.keyShape == KeyShape.GRID) {
        Box(m.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text(label, Modifier.align(Alignment.TopStart), color = spec.ink, fontFamily = spec.digitFont,
                fontWeight = spec.digitWeight, fontSize = digitSize, lineHeight = digitSize)
            Text(letters, Modifier.align(Alignment.BottomEnd), color = spec.muted, fontFamily = spec.textFont, fontSize = 11.sp)
        }
    } else {
        Box(m, contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(label, color = spec.ink, fontFamily = spec.digitFont, fontWeight = spec.digitWeight,
                    fontSize = digitSize, lineHeight = digitSize)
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
fun CallRow(
    spec: StyleSpec, onCall: () -> Unit, onBackspace: () -> Unit, onClear: () -> Unit,
    keysOpen: Boolean = true, showToggle: Boolean = false, onToggleKeys: () -> Unit = {},
) {
    // Puts the keys away to show more matches, or brings them back.
    val toggle: @Composable (Modifier) -> Unit = { mod ->
        Box(mod.clip(CircleShape).clickable(onClick = onToggleKeys), contentAlignment = Alignment.Center) {
            Icon(
                if (keysOpen) Glyphs.ChevronDown else Glyphs.Keypad,
                if (keysOpen) "Hide keypad" else "Show keypad",
                tint = spec.muted, modifier = Modifier.size(28.dp),
            )
        }
    }
    val back: @Composable (Modifier) -> Unit = { mod ->
        Box(
            mod.clip(CircleShape).combinedClickable(onClick = onBackspace, onLongClick = onClear),
            contentAlignment = Alignment.Center,
        ) { Icon(Glyphs.Backspace, "Delete", tint = spec.muted, modifier = Modifier.size(28.dp)) }
    }
    if (spec.callWide) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            AnimatedVisibility(showToggle, enter = expandHorizontally() + fadeIn(), exit = shrinkHorizontally() + fadeOut()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    toggle(Modifier.size(56.dp))
                    Spacer(Modifier.width(12.dp))
                }
            }
            CallButton(spec, onCall, Modifier.weight(1f).height(58.dp))
            Spacer(Modifier.width(12.dp))
            back(Modifier.size(56.dp))
        }
    } else {
        Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                androidx.compose.animation.AnimatedVisibility(showToggle, enter = fadeIn(), exit = fadeOut()) { toggle(Modifier.size(56.dp)) }
            }
            CallButton(spec, onCall, Modifier.size(66.dp))
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { back(Modifier.size(56.dp)) }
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

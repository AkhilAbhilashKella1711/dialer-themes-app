package app.dialerthemes.ui.incoming

import android.app.PendingIntent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dialerthemes.data.Gesture
import app.dialerthemes.data.IncomingCall
import app.dialerthemes.data.PhotoMode
import app.dialerthemes.data.Settings
import app.dialerthemes.ui.common.CappedFontScale
import app.dialerthemes.ui.common.Glyphs
import app.dialerthemes.ui.dialer.formatNumber
import app.dialerthemes.ui.theme.Controls
import app.dialerthemes.ui.theme.Deco
import app.dialerthemes.ui.theme.Fonts
import app.dialerthemes.ui.theme.StyleSpec
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * The styled incoming call screen. Everything it shows about the caller comes from Google
 * Phone's own call alert: the name (including Google's caller ID name for unknown numbers),
 * the spam label, the verification text and the photo.
 */
@Composable
fun IncomingScreen(
    spec: StyleSpec,
    call: IncomingCall,
    settings: Settings,
    locked: Boolean,
    onAnswer: () -> Unit,
    onDecline: () -> Unit,
    onMessage: (String) -> Unit,
    onRemind: () -> Unit,
    onExtra: (PendingIntent) -> Unit,
    onShowGoogle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val photo = call.photo.takeIf { settings.showPhoto && settings.photoMode != PhotoMode.OFF }
    val fullPhoto = photo != null && settings.photoMode == PhotoMode.FULL
    val hidePhoto = locked && settings.blurWhenLocked
    val ink = if (fullPhoto) Color.White else spec.inInk
    val muted = if (fullPhoto) Color(0xD9FFFFFF) else spec.inMuted
    var sheet by remember { mutableStateOf(false) }

    // Large phone font sizes would push the buttons off screen, so text grows at most 1.3x here.
    CappedFontScale(1.3f) {
        Box(
            modifier
                .fillMaxSize()
                .background(spec.inBg)
                // Swallow touches so nothing under the layer is pressed by accident.
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
        ) {
            if (fullPhoto) {
                Image(
                    bitmap = photo!!, contentDescription = null, contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().then(if (hidePhoto) Modifier.blur(40.dp) else Modifier),
                )
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            0f to Color(0x99000000), 0.3f to Color(0x1A000000),
                            0.55f to Color(0x33000000), 1f to Color(0xE6000000),
                        ),
                    ),
                )
            } else {
                DecoLayer(spec)
            }

            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 24.dp)) {
                TopRow(spec, call, ink, muted, onShowGoogle)
                Spacer(Modifier.height(if (fullPhoto) 24.dp else 36.dp))
                val start = spec.alignStart
                Column(
                    Modifier.fillMaxWidth(),
                    horizontalAlignment = if (start) Alignment.Start else Alignment.CenterHorizontally,
                ) {
                    if (!fullPhoto) {
                        Avatar(
                            spec, call.name, if (hidePhoto) null else photo, if (spec.deco == Deco.NOTHING_RINGS) 120.dp else 104.dp,
                            generic = call.isSpam,
                        )
                        Spacer(Modifier.height(20.dp))
                    }
                    CallerName(spec, call.name, ink, start)
                    val lines = detailLines(call)
                    lines.forEach {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            it, color = muted, fontFamily = spec.textFont, fontSize = if (spec.textFont == Fonts.vt323) 24.sp else 17.sp,
                            textAlign = if (start) TextAlign.Start else TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (call.isSpam || call.verification != null) {
                        Spacer(Modifier.height(12.dp))
                        Badge(
                            text = if (call.isSpam) "Suspected spam" else call.verification!!,
                            fill = if (call.isSpam) Color(0xFFD93025) else Color(0xFF1E8E3E),
                            font = spec.textFont,
                        )
                    }
                    if (call.isSample) {
                        Spacer(Modifier.height(12.dp))
                        Badge("Test call", Color(0x66000000), spec.textFont)
                    }
                }
                Spacer(Modifier.weight(1f))
                Chips(
                    spec, call, onOpenSheet = { sheet = true }, onRemind = onRemind, onExtra = onExtra, fullPhoto = fullPhoto,
                    // The slider only answers, so Decline sits with the other buttons.
                    onDecline = if (settings.gesture == Gesture.SLIDE) onDecline else null,
                )
                Spacer(Modifier.height(28.dp))
                when (settings.gesture) {
                    Gesture.SWIPE -> SwipeControl(spec, muted, onAnswer, onDecline)
                    Gesture.TAP -> TapControls(spec, ink, onAnswer, onDecline)
                    Gesture.SLIDE -> SlideToAnswer(spec, ink, muted, onAnswer)
                }
                Spacer(Modifier.height(24.dp))
            }

            AnimatedVisibility(sheet, enter = fadeIn(), exit = fadeOut()) {
                Box(
                    Modifier.fillMaxSize().background(Color(0x80000000))
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { sheet = false },
                )
            }
            AnimatedVisibility(
                sheet, modifier = Modifier.align(Alignment.BottomCenter),
                enter = slideInVertically { it }, exit = slideOutVertically { it },
            ) {
                ReplySheet(spec, settings.quickResponses, canText = call.number != null, onPick = { sheet = false; onMessage(it) }, onClose = { sheet = false })
            }
        }
    }
}

private fun detailLines(call: IncomingCall): List<String> {
    val out = ArrayList<String>()
    val digitsName = call.name.filter(Char::isDigit)
    val number = call.number?.let { formatNumber(it) }
    val numberIsName = number != null && digitsName.length >= 5 && call.number!!.filter(Char::isDigit).endsWith(digitsName.takeLast(7))
    call.detail?.trim()?.takeIf { it.isNotEmpty() && !it.equals(call.name, true) }?.let { out += it }
    if (number != null && !numberIsName && out.none { it.filter(Char::isDigit).endsWith(number.filter(Char::isDigit).takeLast(7)) }) {
        out += number
    }
    return out
}

@Composable
private fun TopRow(spec: StyleSpec, call: IncomingCall, ink: Color, muted: Color, onShowGoogle: () -> Unit) {
    val label = when (spec.deco) {
        Deco.TERMINAL -> "> incoming"
        Deco.LCD -> "INCOMING..."
        Deco.BRUTAL -> "INCOMING CALL"
        else -> "Incoming call"
    }
    Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            label, color = muted, fontFamily = spec.textFont,
            fontWeight = if (spec.deco == Deco.BRUTAL) FontWeight.ExtraBold else FontWeight.Normal,
            fontSize = if (spec.textFont == Fonts.vt323) 24.sp else 15.sp, modifier = Modifier.weight(1f),
        )
        Text(
            "Google screen", color = ink, fontFamily = spec.textFont, fontSize = if (spec.textFont == Fonts.vt323) 20.sp else 13.sp,
            modifier = Modifier.clip(RoundedCornerShape(50))
                .background(if (ink.red + ink.green + ink.blue > 1.5f) Color(0x47000000) else Color(0x99FFFFFF))
                .border(1.dp, ink.copy(alpha = 0.25f), RoundedCornerShape(50))
                .clickable(onClick = onShowGoogle).padding(horizontal = 12.dp, vertical = 7.dp),
        )
    }
    if (spec.deco == Deco.TERMINAL) {
        Text("  source: ${if (call.isSample) "sample" else "com.google.android.dialer"}", color = spec.inMuted,
            fontFamily = spec.textFont, fontSize = 12.sp)
    }
}

@Composable
internal fun CallerName(spec: StyleSpec, name: String, ink: Color, start: Boolean) {
    val shown = if (spec.nameUpper) name.uppercase() else name
    val base = when {
        shown.length > 22 -> spec.nameSize * 0.6f
        shown.length > 14 -> spec.nameSize * 0.78f
        else -> spec.nameSize
    }
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val maxPx = constraints.maxWidth
        // Shrink until the longest word fits on one line, so a name never breaks inside a word.
        val size = remember(shown, maxPx, spec.id, base) {
            val longest = shown.split(' ').maxByOrNull { it.length } ?: shown
            val w = measurer.measure(longest, TextStyle(fontFamily = spec.nameFont, fontWeight = spec.nameWeight, fontSize = base)).size.width
            if (w <= maxPx || w == 0) base else base * (maxPx.toFloat() / w * 0.96f).coerceAtLeast(0.4f)
        }
        Text(
            shown, color = ink, fontFamily = spec.nameFont, fontWeight = spec.nameWeight, fontSize = size,
            lineHeight = size * 1.05f, textAlign = if (start) TextAlign.Start else TextAlign.Center,
            maxLines = 3, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
fun Avatar(spec: StyleSpec, name: String, photo: ImageBitmap?, size: Dp, generic: Boolean = false) {
    val shape: Shape = if (spec.deco == Deco.BRUTAL || spec.deco == Deco.LCD) RoundedCornerShape(if (spec.deco == Deco.LCD) 4.dp else 14.dp) else CircleShape
    var m = Modifier.size(size)
    if (spec.deco == Deco.BRUTAL) {
        m = m.drawBehind { translate(5.dp.toPx(), 5.dp.toPx()) { drawOutline(shape.createOutline(this.size, layoutDirection, this), Color(0xFF111111)) } }
    }
    m = m.clip(shape).background(spec.avatarFill)
    if (spec.controlBorderW > 0.dp) m = m.border(spec.controlBorderW, spec.controlBorder, shape)
    Box(m, contentAlignment = Alignment.Center) {
        if (photo != null) {
            Image(photo, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else if (generic) {
            // "Suspected spam caller" is a label, not a name, so no initials.
            Icon(Glyphs.Shield, null, tint = spec.avatarInk, modifier = Modifier.size(size * 0.46f))
        } else {
            val initials = name.split(' ', '-').filter { it.firstOrNull()?.isLetter() == true }.take(2)
                .joinToString("") { it.first().uppercase() }
            if (initials.isNotEmpty()) {
                Text(initials, color = spec.avatarInk, fontFamily = spec.nameFont, fontWeight = spec.nameWeight, fontSize = (size.value * 0.36f).sp)
            } else {
                Icon(Glyphs.Person, null, tint = spec.avatarInk, modifier = Modifier.size(size * 0.5f))
            }
        }
    }
}

@Composable
internal fun Badge(text: String, fill: Color, font: androidx.compose.ui.text.font.FontFamily) {
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(fill).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Glyphs.Shield, null, tint = Color.White, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(text, color = Color.White, fontFamily = font, fontWeight = FontWeight.Bold, fontSize = 14.sp)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Chips(
    spec: StyleSpec,
    call: IncomingCall,
    onOpenSheet: () -> Unit,
    onRemind: () -> Unit,
    onExtra: (PendingIntent) -> Unit,
    fullPhoto: Boolean,
    onDecline: (() -> Unit)? = null,
) {
    val fill = if (fullPhoto) Color(0x33FFFFFF) else spec.chipFill
    val ink = if (fullPhoto) Color.White else spec.chipInk
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp, if (spec.alignStart) Alignment.Start else Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (onDecline != null) Chip(spec, "Decline", Glyphs.Close, fill, ink, onDecline)
        Chip(spec, "Message", Glyphs.Message, fill, ink, onOpenSheet)
        Chip(spec, "Remind me", Glyphs.Clock, fill, ink, onRemind)
        // Google Phone's own extra buttons, for example "Screen call".
        call.extraActions.forEach { a -> Chip(spec, a.title, Glyphs.Shield, fill, ink) { onExtra(a.intent) } }
    }
}

@Composable
private fun Chip(spec: StyleSpec, text: String, icon: ImageVector, fill: Color, ink: Color, onClick: () -> Unit) {
    val shape: Shape = if (spec.controls == Controls.BLOCKS) RoundedCornerShape(if (spec.deco == Deco.BRUTAL) 10.dp else 4.dp) else RoundedCornerShape(50)
    var m: Modifier = Modifier
    if (spec.blockShadow != Color.Transparent) {
        m = m.drawBehind { translate(3.dp.toPx(), 3.dp.toPx()) { drawOutline(shape.createOutline(size, layoutDirection, this), spec.blockShadow) } }
    }
    m = m.clip(shape).background(fill)
    if (spec.controlBorderW > 0.dp) m = m.border(spec.controlBorderW, spec.controlBorder, shape)
    Row(
        m.clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = ink, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(
            if (spec.deco == Deco.TERMINAL) "[$text]".lowercase() else text, color = ink, fontFamily = spec.textFont,
            fontWeight = FontWeight.Bold, fontSize = if (spec.textFont == Fonts.vt323) 22.sp else 15.sp,
        )
    }
}

/** Google Phone's "Horizontal swipe": slide right to answer, left to decline. */
@Composable
private fun SwipeControl(spec: StyleSpec, hint: Color, onAnswer: () -> Unit, onDecline: () -> Unit) {
    val scope = rememberCoroutineScope()
    val offset = remember { Animatable(0f) }
    val square = spec.controls == Controls.BLOCKS
    val shape: Shape = if (square) RoundedCornerShape(if (spec.deco == Deco.BRUTAL) 14.dp else 4.dp) else RoundedCornerShape(50)
    val knobShape: Shape = if (square) RoundedCornerShape(if (spec.deco == Deco.BRUTAL) 10.dp else 2.dp) else CircleShape
    var m = Modifier.fillMaxWidth().height(84.dp)
    if (spec.blockShadow != Color.Transparent) {
        m = m.drawBehind { translate(5.dp.toPx(), 5.dp.toPx()) { drawOutline(shape.createOutline(size, layoutDirection, this), spec.blockShadow) } }
    }
    m = m.clip(shape).background(spec.trackFill)
    if (spec.controlBorderW > 0.dp) m = m.border(spec.controlBorderW, spec.controlBorder, shape)
    BoxWithConstraints(m) {
        val knob = 70.dp
        val maxPx = with(LocalDensity.current) { ((maxWidth - knob) / 2 - 7.dp).toPx() }
        val p = (offset.value / maxPx).coerceIn(-1f, 1f)
        Box(
            Modifier.align(Alignment.CenterStart).padding(start = 14.dp).size(52.dp).clip(CircleShape)
                .background(spec.decline.copy(alpha = 0.25f + 0.75f * (-p).coerceAtLeast(0f))),
            contentAlignment = Alignment.Center,
        ) { Icon(Glyphs.Phone, "Decline", tint = spec.declineIcon, modifier = Modifier.size(24.dp).rotate(135f)) }
        Box(
            Modifier.align(Alignment.CenterEnd).padding(end = 14.dp).size(52.dp).clip(CircleShape)
                .background(spec.answer.copy(alpha = 0.25f + 0.75f * p.coerceAtLeast(0f))),
            contentAlignment = Alignment.Center,
        ) { Icon(Glyphs.Phone, "Answer", tint = spec.answerIcon, modifier = Modifier.size(24.dp)) }
        Box(
            Modifier.align(Alignment.Center)
                .offset { IntOffset(offset.value.roundToInt(), 0) }
                .size(knob).clip(knobShape).background(spec.knobFill)
                .pointerInput(maxPx) {
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            scope.launch {
                                val v = offset.value
                                when {
                                    v > maxPx * 0.7f -> { offset.animateTo(maxPx); onAnswer() }
                                    v < -maxPx * 0.7f -> { offset.animateTo(-maxPx); onDecline() }
                                    else -> offset.animateTo(0f, spring())
                                }
                            }
                        },
                        onDragCancel = { scope.launch { offset.animateTo(0f, spring()) } },
                        onHorizontalDrag = { change, d ->
                            change.consume()
                            scope.launch { offset.snapTo((offset.value + d).coerceIn(-maxPx, maxPx)) }
                        },
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(Glyphs.Phone, null, tint = spec.knobIcon, modifier = Modifier.size(30.dp).rotate(135f * (-p).coerceAtLeast(0f)))
        }
    }
    Spacer(Modifier.height(10.dp))
    Text(
        if (spec.deco == Deco.TERMINAL) "<- decline | answer ->" else "Swipe right to answer, left to decline",
        color = hint, fontFamily = spec.textFont, fontSize = if (spec.textFont == Fonts.vt323) 20.sp else 13.sp,
        textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
    )
}

/** iPhone style: drag the knob from the left edge to the right to answer. */
@Composable
private fun SlideToAnswer(spec: StyleSpec, ink: Color, muted: Color, onAnswer: () -> Unit) {
    val scope = rememberCoroutineScope()
    val offset = remember { Animatable(0f) }
    val square = spec.controls == Controls.BLOCKS
    val shape: Shape = if (square) RoundedCornerShape(if (spec.deco == Deco.BRUTAL) 14.dp else 4.dp) else RoundedCornerShape(50)
    val knobShape: Shape = if (square) RoundedCornerShape(if (spec.deco == Deco.BRUTAL) 10.dp else 2.dp) else CircleShape
    var m = Modifier.fillMaxWidth().height(78.dp)
    if (spec.blockShadow != Color.Transparent) {
        m = m.drawBehind { translate(5.dp.toPx(), 5.dp.toPx()) { drawOutline(shape.createOutline(size, layoutDirection, this), spec.blockShadow) } }
    }
    m = m.clip(shape).background(spec.trackFill)
    if (spec.controlBorderW > 0.dp) m = m.border(spec.controlBorderW, spec.controlBorder, shape)
    val shine = rememberInfiniteTransition(label = "shine")
    val x by shine.animateFloat(
        initialValue = -320f, targetValue = 1100f,
        animationSpec = infiniteRepeatable(tween(2400, easing = LinearEasing), RepeatMode.Restart), label = "shineX",
    )
    BoxWithConstraints(m) {
        val knob = 66.dp
        val pad = 6.dp
        val maxPx = with(LocalDensity.current) { (maxWidth - knob - pad * 2).toPx() }
        val p = if (maxPx > 0f) (offset.value / maxPx).coerceIn(0f, 1f) else 0f
        val label = if (spec.deco == Deco.TERMINAL) "slide_to_answer -->" else "slide to answer"
        Text(
            label,
            style = TextStyle(
                brush = Brush.linearGradient(
                    listOf(muted.copy(alpha = 0.55f), ink, muted.copy(alpha = 0.55f)),
                    start = Offset(x, 0f), end = Offset(x + 260f, 0f),
                ),
                fontFamily = spec.textFont,
                fontSize = if (spec.textFont == Fonts.vt323) 28.sp else 20.sp,
            ),
            modifier = Modifier.align(Alignment.Center).padding(start = knob).alpha((1f - p * 1.6f).coerceIn(0f, 1f)),
        )
        Box(
            Modifier.align(Alignment.CenterStart).padding(start = pad)
                .offset { IntOffset(offset.value.roundToInt(), 0) }
                .size(knob).clip(knobShape).background(spec.knobFill)
                .pointerInput(maxPx) {
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            scope.launch {
                                if (offset.value > maxPx * 0.85f) {
                                    offset.animateTo(maxPx)
                                    onAnswer()
                                } else {
                                    offset.animateTo(0f, spring())
                                }
                            }
                        },
                        onDragCancel = { scope.launch { offset.animateTo(0f, spring()) } },
                        onHorizontalDrag = { change, d ->
                            change.consume()
                            scope.launch { offset.snapTo((offset.value + d).coerceIn(0f, maxPx)) }
                        },
                    )
                },
            contentAlignment = Alignment.Center,
        ) { Icon(Glyphs.Phone, "Slide to answer", tint = spec.knobIcon, modifier = Modifier.size(30.dp)) }
    }
}

/** Google Phone's "Single tap": two buttons. */
@Composable
private fun TapControls(spec: StyleSpec, ink: Color, onAnswer: () -> Unit, onDecline: () -> Unit) {
    when (spec.controls) {
        Controls.CIRCLES -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            RoundButton(spec, "Decline", spec.decline, spec.declineIcon, 135f, ink, onDecline)
            RoundButton(spec, "Accept", spec.answer, spec.answerIcon, 0f, ink, onAnswer)
        }
        Controls.PILLS -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            WideButton(spec, "Decline", spec.decline, spec.declineIcon, 135f, RoundedCornerShape(50), Modifier.weight(1f), onDecline)
            WideButton(spec, "Answer", spec.answer, spec.answerIcon, 0f, RoundedCornerShape(50), Modifier.weight(1f), onAnswer)
        }
        Controls.BLOCKS -> {
            val shape = when (spec.deco) {
                Deco.BRUTAL -> RoundedCornerShape(14.dp)
                Deco.TERMINAL, Deco.LCD -> RoundedCornerShape(4.dp)
                else -> RectangleShape
            }
            val term = spec.deco == Deco.TERMINAL
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                WideButton(spec, if (term) "[n] decline" else "DECLINE", spec.decline, spec.declineIcon, 135f, shape, Modifier.weight(1f), onDecline)
                WideButton(spec, if (term) "[y] answer" else "ANSWER", spec.answer, spec.answerIcon, 0f, shape, Modifier.weight(1f), onAnswer)
            }
        }
    }
}

@Composable
internal fun RoundButton(spec: StyleSpec, label: String, fill: Color, icon: Color, turn: Float, ink: Color, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        var m = Modifier.size(78.dp).clip(CircleShape).background(fill)
        if (spec.controlBorderW > 0.dp) m = m.border(spec.controlBorderW, spec.controlBorder, CircleShape)
        if (spec.deco == Deco.BUBBLES) {
            m = m.drawBehind {
                drawOval(Color(0x8CFFFFFF), Offset(size.width * 0.22f, size.height * 0.12f), Size(size.width * 0.26f, size.height * 0.14f))
            }
        }
        Box(m.clickable(onClick = onClick), contentAlignment = Alignment.Center) {
            Icon(Glyphs.Phone, label, tint = icon, modifier = Modifier.size(32.dp).rotate(turn))
        }
        Spacer(Modifier.height(8.dp))
        Text(label, color = ink, fontFamily = spec.textFont, fontSize = 15.sp)
    }
}

@Composable
internal fun WideButton(
    spec: StyleSpec, label: String, fill: Color, icon: Color, turn: Float, shape: Shape, modifier: Modifier, onClick: () -> Unit,
) {
    var m = modifier.height(70.dp)
    if (spec.blockShadow != Color.Transparent) {
        m = m.drawBehind { translate(5.dp.toPx(), 5.dp.toPx()) { drawOutline(shape.createOutline(size, layoutDirection, this), spec.blockShadow) } }
    }
    m = m.clip(shape).background(fill)
    if (spec.controlBorderW > 0.dp) m = m.border(spec.controlBorderW, spec.controlBorder, shape)
    Row(m.clickable(onClick = onClick), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        Icon(Glyphs.Phone, null, tint = icon, modifier = Modifier.size(26.dp).rotate(turn))
        Spacer(Modifier.width(10.dp))
        Text(
            label, color = icon, fontFamily = spec.textFont, fontWeight = FontWeight.Bold,
            fontSize = if (spec.textFont == Fonts.vt323) 28.sp else 18.sp,
        )
    }
}

@Composable
private fun ReplySheet(spec: StyleSpec, replies: List<String>, canText: Boolean, onPick: (String) -> Unit, onClose: () -> Unit) {
    val dark = spec.inInk.luminance() > 0.5f
    val bg = if (dark) Color(0xFF1C1C1E) else Color.White
    val ink = if (dark) Color.White else Color(0xFF111111)
    val muted = if (dark) Color(0xFFAAAAAA) else Color(0xFF666666)
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)).background(bg)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
            .navigationBarsPadding().padding(20.dp),
    ) {
        Text("Decline and send", color = muted, fontFamily = spec.textFont, fontSize = 14.sp)
        Spacer(Modifier.height(8.dp))
        if (!canText) {
            Text("Google Phone did not share this caller's number, so a text cannot be sent.", color = ink,
                fontFamily = spec.textFont, fontSize = 15.sp, modifier = Modifier.padding(vertical = 12.dp))
        } else {
            replies.forEach { r ->
                Text(
                    r, color = ink, fontFamily = spec.textFont, fontSize = 17.sp,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { onPick(r) }
                        .padding(horizontal = 8.dp, vertical = 14.dp),
                )
            }
            Text(
                "Write your own", color = spec.answer.takeIf { it.luminance() in 0.15f..0.85f } ?: ink,
                fontFamily = spec.textFont, fontWeight = FontWeight.Bold, fontSize = 17.sp,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { onPick("") }
                    .padding(horizontal = 8.dp, vertical = 14.dp),
            )
        }
        Text(
            "Cancel", color = muted, fontFamily = spec.textFont, fontSize = 16.sp, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClose).padding(14.dp),
        )
    }
}

private fun Color.luminance(): Float = 0.2126f * red + 0.7152f * green + 0.0722f * blue

/** Background art for styles that have it, drawn behind the caller details. */
@Composable
internal fun DecoLayer(spec: StyleSpec) {
    when (spec.deco) {
        Deco.NOTHING_RINGS -> Canvas(Modifier.fillMaxSize()) {
            val c = Offset(size.width / 2f, 210.dp.toPx())
            listOf(96, 140, 186, 236).forEachIndexed { i, r ->
                drawCircle(
                    Color.White.copy(alpha = 0.28f - i * 0.05f), r.dp.toPx(), c,
                    style = Stroke(3.dp.toPx(), cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(0.1f, 9.dp.toPx()))),
                )
            }
            drawCircle(Color(0xFFD71921), 5.dp.toPx(), Offset(size.width - 34.dp.toPx(), 64.dp.toPx()))
        }
        Deco.SAKURA -> Canvas(Modifier.fillMaxSize()) {
            val petals = listOf(
                Triple(0.12f, 0.18f, 20f), Triple(0.82f, 0.12f, -30f), Triple(0.7f, 0.36f, 50f), Triple(0.18f, 0.48f, -10f),
                Triple(0.9f, 0.55f, 15f), Triple(0.3f, 0.66f, 70f), Triple(0.62f, 0.72f, -45f), Triple(0.08f, 0.82f, 35f),
            )
            petals.forEachIndexed { i, (x, y, a) ->
                val w = (18 + (i % 3) * 6).dp.toPx()
                val p = Offset(size.width * x, size.height * y)
                rotate(a, p) {
                    drawOval(Color(0xFFF2A7BB).copy(alpha = 0.75f), p - Offset(w / 2, w * 0.32f), Size(w, w * 0.64f))
                }
            }
        }
        Deco.LCD -> {
            Canvas(Modifier.fillMaxSize()) {
                val step = 4.dp.toPx()
                var y = 0f
                while (y < size.height) {
                    drawLine(Color(0x0F26301F), Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
                    y += step
                }
            }
            // The screen frame starts under the status bar and the top row, so it never cuts through text.
            Canvas(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(top = 58.dp)) {
                val inset = 12.dp.toPx()
                drawRoundRect(
                    Color(0xFF26301F), Offset(inset, 0f), Size(size.width - 2 * inset, size.height - inset),
                    androidx.compose.ui.geometry.CornerRadius(6.dp.toPx()), style = Stroke(2.dp.toPx()),
                )
            }
        }
        Deco.BUBBLES -> Canvas(Modifier.fillMaxSize()) {
            val bubbles = listOf(
                Triple(0.1f, 0.12f, 34), Triple(0.88f, 0.2f, 52), Triple(0.78f, 0.46f, 22), Triple(0.15f, 0.4f, 18),
                Triple(0.92f, 0.7f, 30), Triple(0.06f, 0.66f, 44),
            )
            bubbles.forEach { (x, y, r) ->
                val c = Offset(size.width * x, size.height * y)
                drawCircle(Color(0x59FFFFFF), r.dp.toPx(), c)
                drawCircle(Color(0x99FFFFFF), r.dp.toPx(), c, style = Stroke(2.dp.toPx()))
                drawCircle(Color(0xB3FFFFFF), r.dp.toPx() * 0.22f, c + Offset(-r.dp.toPx() * 0.35f, -r.dp.toPx() * 0.35f))
            }
        }
        Deco.TERMINAL -> Canvas(Modifier.fillMaxSize()) {
            val step = 3.dp.toPx()
            var y = 0f
            while (y < size.height) {
                drawLine(Color(0x0A39FF88), Offset(0f, y), Offset(size.width, y), 1f)
                y += step
            }
        }
        Deco.BRUTAL -> Canvas(Modifier.fillMaxSize()) {
            drawCircle(Color(0xFFFFE14D), 90.dp.toPx(), Offset(size.width + 10.dp.toPx(), 150.dp.toPx()))
            drawCircle(Color(0xFF111111), 90.dp.toPx(), Offset(size.width + 10.dp.toPx(), 150.dp.toPx()), style = Stroke(3.dp.toPx()))
        }
        Deco.NONE -> Unit
    }
}

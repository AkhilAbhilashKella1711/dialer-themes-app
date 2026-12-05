package app.dialerthemes.ui.screens

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.CallLog
import android.provider.ContactsContract
import android.telecom.TelecomManager
import android.text.format.DateUtils
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import app.dialerthemes.data.CallHistory
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.dialerthemes.BuildConfig
import app.dialerthemes.call.Dialing
import app.dialerthemes.data.CallerNames
import app.dialerthemes.data.CallerPhotos
import app.dialerthemes.data.ContactMatch
import app.dialerthemes.data.ContactsRepo
import app.dialerthemes.data.RecentCall
import app.dialerthemes.ui.common.CappedFontScale
import app.dialerthemes.ui.common.Glyphs
import app.dialerthemes.ui.common.openFirst
import app.dialerthemes.ui.dialer.formatNumber
import app.dialerthemes.ui.theme.Deco
import app.dialerthemes.ui.theme.Fonts
import app.dialerthemes.ui.theme.KeyShape
import app.dialerthemes.ui.theme.StyleSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val Red = Color(0xFFE5483B)

private data class Person(
    val contact: ContactsRepo.ContactInfo?,
    val name: String,
    val google: CallerNames.Entry?,
    val phones: List<ContactMatch>,
    val history: List<RecentCall>,
    val photo: ImageBitmap?,
)

private fun loadPerson(ctx: Context, number: String, nameHint: String?): Person {
    val info = ContactsRepo.lookupContact(ctx, number)
    val google = if (info == null) CallerNames.get(ctx, number) else null
    val phones = info?.let { ContactsRepo.phonesOf(ctx, it.id) }?.takeIf { it.isNotEmpty() }
        ?: listOf(ContactMatch(nameHint ?: "", number, "Phone", null))
    val history = ContactsRepo.historyFor(ctx, phones.map { it.number } + number)
    val name = info?.name?.takeIf { it.isNotBlank() }
        ?: google?.name
        ?: nameHint?.takeIf { CallerNames.isRealName(it) }
        ?: formatNumber(number)
    val photo = info?.photoUri?.let { ContactsRepo.loadImage(ctx, it) } ?: CallerPhotos.get(ctx, number)
    return Person(info, name, google, phones, history, photo)
}

/** Text size that also works for the pixel font, which draws much smaller than others. */
private fun StyleSpec.size(v: Int): TextUnit = if (textFont == Fonts.vt323) (v * 1.35f).sp else v.sp

private fun cardShape(spec: StyleSpec): Shape = when (spec.keyShape) {
    KeyShape.SQUARE -> RoundedCornerShape(spec.corner)
    KeyShape.GRID -> RectangleShape
    else -> RoundedCornerShape(22.dp)
}

private fun cardFill(spec: StyleSpec): Color = when {
    spec.keyFills.isNotEmpty() -> Color.White.copy(alpha = 0.65f)
    spec.keyShape == KeyShape.ROTARY || spec.keyFill.alpha == 0f || spec.keyFill == spec.thumbBg -> spec.ink.copy(alpha = 0.06f)
    else -> spec.keyFill
}

/** A card drawn like the style's keypad keys: same fill, border and shadow. */
private fun Modifier.card(spec: StyleSpec): Modifier {
    val shape = cardShape(spec)
    var m = this
    if (spec.keyShadow != Color.Transparent) {
        m = m.drawBehind {
            val o = 4.dp.toPx()
            translate(if (spec.keyShape == KeyShape.SQUARE) o else 0f, o) {
                drawOutline(shape.createOutline(size, layoutDirection, this), spec.keyShadow)
            }
        }
    }
    m = m.clip(shape).background(cardFill(spec))
    if (spec.keyBorderW > 0.dp) m = m.border(minOf(spec.keyBorderW.value, 2f).dp, spec.keyBorder, shape)
    return m
}

/**
 * A person's page: their numbers, every call with them, and what you can do (call, message,
 * edit or add the contact, block, delete calls or the contact). Drawn in the keypad style.
 */
@Composable
fun PersonScreen(spec: StyleSpec, number: String, nameHint: String?, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var reload by remember { mutableIntStateOf(0) }
    var person by remember { mutableStateOf<Person?>(null) }
    // The Play build keeps its own list of calls, so it needs no call log permission.
    fun logReadable() = BuildConfig.PLAY || ContactsRepo.has(ctx, Manifest.permission.READ_CALL_LOG)
    var logAllowed by remember { mutableStateOf(logReadable()) }
    var showAll by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<String?>(null) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        logAllowed = logReadable()
        reload++
    }
    val added by CallHistory.changes.collectAsState()
    LaunchedEffect(number, reload, logAllowed, added) {
        person = withContext(Dispatchers.IO) { loadPerson(ctx, number, nameHint) }
    }

    fun deleteCalls() {
        val p = person ?: return
        scope.launch {
            val n = withContext(Dispatchers.IO) { ContactsRepo.deleteCalls(ctx, p.history.map { it.id }) }
            Toast.makeText(ctx, if (n == 1) "Deleted 1 call" else "Deleted $n calls", Toast.LENGTH_SHORT).show()
            reload++
        }
    }

    fun deleteContact() {
        val info = person?.contact ?: return
        scope.launch {
            val ok = withContext(Dispatchers.IO) { ContactsRepo.deleteContact(ctx, info) }
            Toast.makeText(ctx, if (ok) "Contact deleted" else "Could not delete the contact", Toast.LENGTH_SHORT).show()
            reload++
        }
    }

    val callLogWrite = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) deleteCalls() }
    val contactsWrite = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) deleteContact() }

    CappedFontScale(1.3f) {
        Column(Modifier.fillMaxSize().background(spec.bg).statusBarsPadding().navigationBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClick = onBack), contentAlignment = Alignment.Center) {
                    Icon(Glyphs.Back, "Back", tint = spec.ink, modifier = Modifier.size(24.dp))
                }
                if (spec.deco == Deco.TERMINAL) {
                    Text("~/phone \$ whois", color = spec.muted, fontFamily = spec.textFont, fontSize = 13.sp)
                }
            }
            val p = person ?: return@Column
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item { Header(spec, p, number) }
                item { Actions(spec, ctx, p.phones.first().number.ifBlank { number }) }
                item { Numbers(spec, ctx, p) }
                item {
                    History(spec, p, logAllowed, showAll, onShowAll = { showAll = true }) { logAllowed = true }
                }
                item {
                    Options(
                        spec, ctx, p, number,
                        onDeleteCalls = { confirm = "calls" },
                        onDeleteContact = { confirm = "contact" },
                    )
                }
            }
        }

        when (confirm) {
            "calls" -> Confirm(
                spec,
                title = "Delete call history?",
                text = if (BuildConfig.PLAY) {
                    "This deletes ${callsText(person?.history?.size ?: 0)} with ${person?.name} from this app. Google Phone keeps its own call history."
                } else {
                    "This deletes ${callsText(person?.history?.size ?: 0)} with ${person?.name} from this phone's call history, " +
                        "so they also disappear from Google Phone."
                },
                onDismiss = { confirm = null },
            ) {
                confirm = null
                if (BuildConfig.PLAY || ContactsRepo.has(ctx, Manifest.permission.WRITE_CALL_LOG)) deleteCalls()
                else callLogWrite.launch(Manifest.permission.WRITE_CALL_LOG)
            }
            "contact" -> Confirm(
                spec,
                title = "Delete contact?",
                text = "This deletes ${person?.name} from your contacts, on this phone and in the account it is saved in.",
                onDismiss = { confirm = null },
            ) {
                confirm = null
                if (ContactsRepo.has(ctx, Manifest.permission.WRITE_CONTACTS)) deleteContact()
                else contactsWrite.launch(Manifest.permission.WRITE_CONTACTS)
            }
        }
    }
}

private fun callsText(n: Int) = if (n == 1) "1 call" else "$n calls"

@Composable
private fun Header(spec: StyleSpec, p: Person, number: String) {
    val spam = p.google?.spam == true
    val shape: Shape = CircleShape
    Column(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(104.dp).clip(shape).background(if (spam) Red.copy(alpha = 0.14f) else spec.ink.copy(alpha = 0.1f))
                .then(if (spec.keyBorderW > 0.dp) Modifier.border(1.5.dp, spec.keyBorder, shape) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            val initial = p.name.firstOrNull { it.isLetter() }?.uppercase()
            when {
                p.photo != null -> Image(p.photo, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                spam -> Icon(Glyphs.Shield, null, tint = Red, modifier = Modifier.size(44.dp))
                initial != null -> Text(initial, color = spec.ink, fontFamily = spec.numberFont, fontWeight = spec.numberWeight, fontSize = spec.size(44))
                else -> Icon(Glyphs.Person, null, tint = spec.muted, modifier = Modifier.size(44.dp))
            }
        }
        Spacer(Modifier.height(14.dp))
        Text(
            p.name, color = if (spam) Red else spec.ink, fontFamily = spec.numberFont, fontWeight = spec.numberWeight,
            fontSize = spec.size(30), lineHeight = spec.size(36), textAlign = TextAlign.Center,
            maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        val line = when {
            p.contact != null -> null
            spam -> "Suspected spam, Google caller ID"
            p.google != null -> "Google caller ID, not in your contacts"
            else -> "Not in your contacts"
        }
        if (line != null) {
            Spacer(Modifier.height(4.dp))
            Text(line, color = if (spam) Red else spec.muted, fontFamily = spec.textFont, fontSize = spec.size(14), textAlign = TextAlign.Center)
        }
        if (p.contact == null && formatNumber(number) != p.name) {
            Text(formatNumber(number), color = spec.muted, fontFamily = spec.textFont, fontSize = spec.size(15))
        }
    }
}

@Composable
private fun Actions(spec: StyleSpec, ctx: Context, number: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        ActionButton(spec, Glyphs.Phone, "Call", primary = true) { Dialing.place(ctx, number) }
        ActionButton(spec, Glyphs.Message, "Message") { message(ctx, number) }
        ActionButton(spec, Glyphs.Copy, "Copy") { copy(ctx, number, null) }
    }
}

@Composable
private fun ActionButton(spec: StyleSpec, icon: ImageVector, label: String, primary: Boolean = false, onClick: () -> Unit) {
    val squared = spec.keyShape == KeyShape.SQUARE || spec.keyShape == KeyShape.GRID
    val shape: Shape = if (squared) RoundedCornerShape(spec.corner) else CircleShape
    Column(
        Modifier.clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(58.dp).then(
                if (primary) Modifier.clip(shape).background(spec.callFill) else Modifier.card(spec).clip(shape),
            ),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, null, tint = if (primary) spec.callIcon else spec.ink, modifier = Modifier.size(24.dp)) }
        Spacer(Modifier.height(6.dp))
        Text(label, color = spec.ink, fontFamily = spec.textFont, fontSize = spec.size(13))
    }
}

@Composable
private fun SectionTitle(spec: StyleSpec, text: String) {
    Text(
        if (spec.deco == Deco.TERMINAL) "# " + text.substringBefore(" (").lowercase().replace(' ', '_') +
            text.substringAfter(" (", "").let { if (it.isEmpty()) "" else " ($it" } else text,
        color = spec.muted, fontFamily = spec.textFont, fontWeight = FontWeight.Bold, fontSize = spec.size(13),
        modifier = Modifier.padding(start = 6.dp, bottom = 6.dp),
    )
}

@Composable
private fun Divider(spec: StyleSpec) {
    Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(1.dp).background(spec.ink.copy(alpha = 0.08f)))
}

@Composable
private fun Numbers(spec: StyleSpec, ctx: Context, p: Person) {
    Column {
        SectionTitle(spec, if (p.phones.size == 1) "Number" else "Numbers")
        Column(Modifier.fillMaxWidth().card(spec)) {
            p.phones.forEachIndexed { i, ph ->
                if (i > 0) Divider(spec)
                Row(
                    Modifier.fillMaxWidth().clickable { Dialing.place(ctx, ph.number) }.padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(formatNumber(ph.number), color = spec.ink, fontFamily = spec.textFont, fontSize = spec.size(17), maxLines = 1)
                        Text(ph.label, color = spec.muted, fontFamily = spec.textFont, fontSize = spec.size(13))
                    }
                    SmallIcon(spec, Glyphs.Message, "Message") { message(ctx, ph.number) }
                    SmallIcon(spec, Glyphs.Phone, "Call") { Dialing.place(ctx, ph.number) }
                }
            }
        }
    }
}

@Composable
private fun SmallIcon(spec: StyleSpec, icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = spec.ink, modifier = Modifier.size(22.dp))
    }
}

private const val FIRST_CALLS = 20

@Composable
private fun History(spec: StyleSpec, p: Person, allowed: Boolean, showAll: Boolean, onShowAll: () -> Unit, onGranted: () -> Unit) {
    val ctx = LocalContext.current
    Column {
        SectionTitle(spec, if (allowed && p.history.isNotEmpty()) "Call history (${p.history.size})" else "Call history")
        Column(Modifier.fillMaxWidth().card(spec)) {
            when {
                !allowed -> AskPermission(spec, "Allow call history to see your calls with this number.", Manifest.permission.READ_CALL_LOG, onGranted)
                p.history.isEmpty() -> Text(
                    "No calls with this number yet", color = spec.muted, fontFamily = spec.textFont, fontSize = spec.size(15),
                    modifier = Modifier.padding(16.dp),
                )
                else -> {
                    val shown = if (showAll) p.history else p.history.take(FIRST_CALLS)
                    shown.forEachIndexed { i, r ->
                        if (i > 0) Divider(spec)
                        CallRow(spec, ctx, r)
                    }
                    if (!showAll && p.history.size > FIRST_CALLS) {
                        Divider(spec)
                        Text(
                            "Show all ${p.history.size} calls", color = spec.navActive, fontFamily = spec.textFont,
                            fontWeight = FontWeight.Bold, fontSize = spec.size(15),
                            modifier = Modifier.fillMaxWidth().clickable(onClick = onShowAll).padding(16.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CallRow(spec: StyleSpec, ctx: Context, r: RecentCall) {
    val missed = r.type == CallLog.Calls.MISSED_TYPE || r.type == CallLog.Calls.REJECTED_TYPE || r.type == CallLog.Calls.BLOCKED_TYPE
    val kind = when (r.type) {
        CallLog.Calls.OUTGOING_TYPE -> "Outgoing"
        CallLog.Calls.MISSED_TYPE -> "Missed"
        CallLog.Calls.REJECTED_TYPE -> "Declined"
        CallLog.Calls.BLOCKED_TYPE -> "Blocked"
        CallLog.Calls.VOICEMAIL_TYPE -> "Voicemail"
        else -> "Incoming"
    }
    val thisYear = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR) ==
        java.util.Calendar.getInstance().apply { timeInMillis = r.date }.get(java.util.Calendar.YEAR)
    val whenText = DateUtils.formatDateTime(
        ctx, r.date,
        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH or
            (if (thisYear) DateUtils.FORMAT_NO_YEAR else DateUtils.FORMAT_SHOW_YEAR),
    )
    val length = when {
        missed -> ""
        r.durationSec == 0L -> if (r.type == CallLog.Calls.OUTGOING_TYPE) "Not answered" else ""
        r.durationSec < 60 -> "${r.durationSec} s"
        r.durationSec < 3600 -> "${r.durationSec / 60} min ${r.durationSec % 60} s"
        else -> "${r.durationSec / 3600} h ${(r.durationSec % 3600) / 60} min"
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(
            if (r.type == CallLog.Calls.OUTGOING_TYPE) Glyphs.ArrowOut else Glyphs.ArrowIn, null,
            tint = if (missed) Red else spec.muted, modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(kind, color = if (missed) Red else spec.ink, fontFamily = spec.textFont, fontWeight = FontWeight.SemiBold, fontSize = spec.size(15))
            Text(whenText, color = spec.muted, fontFamily = spec.textFont, fontSize = spec.size(13))
        }
        if (length.isNotEmpty()) Text(length, color = spec.muted, fontFamily = spec.textFont, fontSize = spec.size(13))
    }
}

@Composable
private fun Options(spec: StyleSpec, ctx: Context, p: Person, number: String, onDeleteCalls: () -> Unit, onDeleteContact: () -> Unit) {
    Column {
        SectionTitle(spec, "Options")
        Column(Modifier.fillMaxWidth().card(spec)) {
            val info = p.contact
            if (info != null) {
                val uri = ContactsContract.Contacts.getLookupUri(info.id, info.lookupKey)
                OptionRow(spec, Glyphs.Edit, "Edit contact") {
                    openFirst(ctx, Intent(Intent.ACTION_EDIT, uri).putExtra("finishActivityOnSaveCompleted", true))
                }
                Divider(spec)
                OptionRow(spec, Glyphs.Open, "Open in Contacts") { openFirst(ctx, Intent(Intent.ACTION_VIEW, uri)) }
            } else {
                OptionRow(spec, Glyphs.PersonAdd, "Add to contacts") {
                    val add = Intent(Intent.ACTION_INSERT_OR_EDIT).setType(ContactsContract.Contacts.CONTENT_ITEM_TYPE)
                        .putExtra(ContactsContract.Intents.Insert.PHONE, number)
                    p.google?.takeUnless { it.spam }?.let { add.putExtra(ContactsContract.Intents.Insert.NAME, it.name) }
                    openFirst(ctx, add)
                }
            }
            Divider(spec)
            OptionRow(spec, Glyphs.Block, "Block number") { block(ctx, number) }
            if (p.history.isNotEmpty()) {
                Divider(spec)
                OptionRow(spec, Glyphs.Trash, "Delete call history", danger = true, onClick = onDeleteCalls)
            }
            if (info != null) {
                Divider(spec)
                OptionRow(spec, Glyphs.Trash, "Delete contact", danger = true, onClick = onDeleteContact)
            }
        }
    }
}

@Composable
private fun OptionRow(spec: StyleSpec, icon: ImageVector, label: String, danger: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = if (danger) Red else spec.ink, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(14.dp))
        Text(
            label, color = if (danger) Red else spec.ink, fontFamily = spec.textFont, fontSize = spec.size(16),
            modifier = Modifier.weight(1f),
        )
        Icon(Glyphs.Chevron, null, tint = spec.muted, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun Confirm(spec: StyleSpec, title: String, text: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = spec.thumbBg,
        titleContentColor = spec.ink,
        textContentColor = spec.muted,
        title = { Text(title, fontFamily = spec.textFont, fontWeight = FontWeight.Bold) },
        text = { Text(text, fontFamily = spec.textFont, fontSize = spec.size(15)) },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text("Delete", color = Red, fontFamily = spec.textFont, fontWeight = FontWeight.Bold) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = spec.ink, fontFamily = spec.textFont) }
        },
    )
}

private fun message(ctx: Context, number: String) {
    openFirst(ctx, Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(number))), failText = "No messaging app found")
}

private fun copy(ctx: Context, number: String, toast: String?) {
    val cm = ctx.getSystemService(ClipboardManager::class.java) ?: return
    cm.setPrimaryClip(ClipData.newPlainText("Phone number", number))
    // Android 13 and later show their own "Copied" message.
    val text = toast ?: if (Build.VERSION.SDK_INT < 33) "Number copied" else null
    if (text != null) Toast.makeText(ctx, text, Toast.LENGTH_LONG).show()
}

/**
 * Only the default phone app can add to Android's blocked list, and that stays Google Phone.
 * So this copies the number and opens Google Phone's own Blocked numbers page to paste it.
 */
private fun block(ctx: Context, number: String) {
    copy(ctx, number, "Number copied. Tap \"Add a number\" and paste it.")
    val tm = ctx.getSystemService(TelecomManager::class.java)
    openFirst(ctx, runCatching { tm?.createManageBlockedNumbersIntent() }.getOrNull(), failText = "Could not open Blocked numbers")
}

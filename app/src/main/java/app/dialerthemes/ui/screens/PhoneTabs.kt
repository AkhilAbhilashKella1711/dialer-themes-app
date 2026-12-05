package app.dialerthemes.ui.screens

import android.Manifest
import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.CallLog
import android.text.format.DateUtils
import android.view.HapticFeedbackConstants
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.dialerthemes.BuildConfig
import app.dialerthemes.call.Dialing
import app.dialerthemes.data.CallHistory
import app.dialerthemes.data.CallerNames
import app.dialerthemes.data.ContactMatch
import app.dialerthemes.data.ContactSearch
import app.dialerthemes.data.ContactsRepo
import app.dialerthemes.data.RecentCall
import app.dialerthemes.data.Settings
import app.dialerthemes.data.Suggestion
import app.dialerthemes.ui.common.CappedFontScale
import app.dialerthemes.ui.common.Glyphs
import app.dialerthemes.ui.common.rememberCallerPhoto
import app.dialerthemes.ui.dialer.DialerPad
import app.dialerthemes.ui.dialer.formatNumber
import app.dialerthemes.ui.theme.Fonts
import app.dialerthemes.ui.theme.StyleSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable
fun KeypadTab(
    spec: StyleSpec, number: String, onNumber: (String) -> Unit, problems: Int, onFix: () -> Unit, onHideSetup: () -> Unit,
    onOpenPerson: (String, String?) -> Unit,
) {
    val ctx = LocalContext.current
    val view = LocalView.current
    val tones = remember { Dialing.Tones(ctx.applicationContext) }
    DisposableEffect(Unit) { onDispose { tones.release() } }
    var reload by remember { mutableIntStateOf(0) }
    var search by remember { mutableStateOf<ContactSearch?>(null) }
    var suggestions by remember { mutableStateOf<List<Suggestion>>(emptyList()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { reload++ }
    LaunchedEffect(reload) {
        search = withContext(Dispatchers.IO) { ContactSearch(searchable(ctx), callUsage(ctx)) }
    }
    LaunchedEffect(number, search) {
        val s = search
        if (s == null || number.none(Char::isDigit)) { suggestions = emptyList(); return@LaunchedEffect }
        suggestions = withContext(Dispatchers.Default) { s.search(number) }
    }
    fun press(c: Char) {
        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        tones.play(c)
    }
    CappedFontScale(1.15f) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            if (problems > 0) SetupBanner(spec, problems, onFix, onHideSetup)
            DialerPad(
                spec = spec,
                number = number,
                suggestions = suggestions,
                onDigit = { c -> press(c); if (number.length < 40) onNumber(number + c) },
                onLongDigit = { c ->
                    view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    when {
                        c == '0' -> if (number.length < 40) onNumber(number + '+')
                        c == '1' && number.isEmpty() -> Dialing.voicemail(ctx)
                        else -> onNumber(number + c)
                    }
                },
                onBackspace = { if (number.isNotEmpty()) onNumber(number.dropLast(1)) },
                onClear = { onNumber("") },
                onCall = {
                    if (number.isBlank()) Dialing.lastDialled(ctx)?.let(onNumber) else Dialing.place(ctx, number)
                },
                onOpenSuggestion = { onOpenPerson(it.contact.number, it.contact.name) },
                onCallSuggestion = { Dialing.place(ctx, it.contact.number) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/**
 * How recently and how often each number was called (calls you made and calls you answered), for
 * ordering keypad matches. Reads the call log; the Play build reads its own list of calls.
 */
private fun callUsage(ctx: Context): Map<String, ContactSearch.Usage> {
    val out = HashMap<String, ContactSearch.Usage>()
    ContactsRepo.recents(ctx, 2000)
        .filter { it.type == CallLog.Calls.OUTGOING_TYPE || it.type == CallLog.Calls.INCOMING_TYPE }
        .forEach { r ->
            val k = CallerNames.key(r.number) ?: return@forEach
            val u = out[k]
            out[k] = if (u == null) ContactSearch.Usage(r.date, 1) else ContactSearch.Usage(maxOf(u.lastUsed, r.date), u.times + 1)
        }
    return out
}

/** Saved contacts plus names Google caller ID showed for numbers you have not saved. */
private fun searchable(ctx: Context): List<ContactMatch> {
    val contacts = ContactsRepo.allContacts(ctx, "", limit = 5000)
    val saved = contacts.mapTo(HashSet()) { it.number.filter(Char::isDigit).takeLast(10) }
    // Names kept before 1.3 have only the last 10 digits, so their full number comes from the call log.
    val fromLog by lazy {
        HashMap<String, String>().also { m ->
            ContactsRepo.recents(ctx, 2000).forEach { r -> CallerNames.key(r.number)?.let { m.putIfAbsent(it, r.number) } }
        }
    }
    val google = CallerNames.all(ctx).filter { it.first !in saved }.map { (key, e) ->
        val number = e.number ?: fromLog[key] ?: key
        ContactMatch(e.name, number, if (e.spam) "Spam, Google caller ID" else "Google caller ID", null, inVisibleGroup = false)
    }
    return contacts + google
}

@Composable
private fun SetupBanner(spec: StyleSpec, problems: Int, onFix: () -> Unit, onHide: () -> Unit) {
    Row(
        Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(Color(0xFFD93025)).clickable(onClick = onFix).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Glyphs.Shield, null, tint = Color.White, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Text(
            if (problems == 1) "1 step left before calls use your style" else "$problems steps left before calls use your style",
            color = Color.White, fontFamily = spec.textFont, fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.weight(1f),
        )
        Icon(Glyphs.Chevron, null, tint = Color.White, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(4.dp))
        // Closing it for good; Settings, Stay ready keeps showing what is missing.
        Box(Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onHide), contentAlignment = Alignment.Center) {
            Icon(Glyphs.Close, "Hide", tint = Color.White, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun TabTitle(spec: StyleSpec, title: String) {
    Text(
        title, color = spec.ink, fontFamily = spec.numberFont, fontWeight = spec.numberWeight,
        fontSize = if (spec.numberFont == Fonts.vt323) 44.sp else 32.sp,
        modifier = Modifier.padding(start = 20.dp, top = 12.dp, bottom = 8.dp),
    )
}

@Composable
internal fun AskPermission(spec: StyleSpec, text: String, perm: String, onGranted: () -> Unit) {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) onGranted() }
    Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text, color = spec.muted, fontFamily = spec.textFont, fontSize = 16.sp)
        Spacer(Modifier.height(14.dp))
        Text(
            "Allow", color = spec.callIcon, fontFamily = spec.textFont, fontWeight = FontWeight.Bold, fontSize = 16.sp,
            modifier = Modifier.clip(RoundedCornerShape(50)).background(spec.callFill).clickable { launcher.launch(perm) }
                .padding(horizontal = 28.dp, vertical = 12.dp),
        )
    }
}

@Composable
internal fun Initial(spec: StyleSpec, name: String, photo: ImageBitmap?, spam: Boolean = false) {
    Box(Modifier.size(44.dp).clip(CircleShape).background(spec.ink.copy(alpha = 0.1f)), contentAlignment = Alignment.Center) {
        if (photo != null) {
            Image(photo, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else if (spam) {
            Icon(Glyphs.Shield, null, tint = Color(0xFFE5483B), modifier = Modifier.size(22.dp))
        } else {
            val ch = name.firstOrNull { it.isLetter() }?.uppercase()
            if (ch != null) Text(ch, color = spec.ink, fontFamily = spec.textFont, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            else Icon(Glyphs.Person, null, tint = spec.muted, modifier = Modifier.size(22.dp))
        }
    }
}

private data class RecentRow(
    val call: RecentCall, val name: String, val saved: Boolean, val googleName: Boolean, val spam: Boolean, val photoUri: String?,
)

@Composable
fun RecentsTab(spec: StyleSpec, onOpenPerson: (String, String?) -> Unit) {
    val ctx = LocalContext.current
    var reload by remember { mutableIntStateOf(0) }
    var rows by remember { mutableStateOf<List<RecentRow>?>(null) }
    // The Play build keeps its own list of calls, so it needs no call log permission.
    fun logAllowed() = BuildConfig.PLAY || ContactsRepo.has(ctx, Manifest.permission.READ_CALL_LOG)
    var allowed by remember { mutableStateOf(logAllowed()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        allowed = logAllowed()
        reload++
    }
    val added by CallHistory.changes.collectAsState()
    // Android writes a call to its call log a moment after the call ends, often after this screen
    // is back in front, so the list also reloads whenever the call log changes.
    DisposableEffect(allowed) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { reload++ }
        }
        val watching = !BuildConfig.PLAY && allowed && runCatching {
            ctx.contentResolver.registerContentObserver(CallLog.Calls.CONTENT_URI, true, observer)
        }.isSuccess
        onDispose { if (watching) ctx.contentResolver.unregisterContentObserver(observer) }
    }
    LaunchedEffect(reload, allowed, added) {
        if (!allowed) return@LaunchedEffect
        rows = withContext(Dispatchers.IO) {
            // The call log often has no contact name, so look each number up in contacts once.
            val people = HashMap<String, Pair<String?, String?>?>()
            ContactsRepo.recents(ctx).map { r ->
                val person = CallerNames.key(r.number)?.let { k -> people.getOrPut(k) { ContactsRepo.nameAndThumb(ctx, r.number) } }
                // The call log's name is the saved contact's; the Play build's own list keeps the name the call alert showed.
                val logged = r.name?.takeIf { it.isNotBlank() }
                val contact = person?.first?.takeIf { it.isNotBlank() } ?: logged.takeIf { !BuildConfig.PLAY }
                val google = if (contact == null) CallerNames.get(ctx, r.number) else null
                RecentRow(
                    call = r,
                    name = contact ?: google?.name ?: logged ?: r.number.takeIf { it.isNotBlank() }?.let(::formatNumber) ?: "Private number",
                    saved = contact != null,
                    googleName = google != null,
                    spam = google?.spam == true,
                    photoUri = person?.second,
                )
            }
        }
    }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TabTitle(spec, "Recents")
        if (!allowed) {
            AskPermission(spec, "Allow call history to see your recent calls.", Manifest.permission.READ_CALL_LOG) { allowed = true }
            return@Column
        }
        val list = rows ?: return@Column
        if (list.isEmpty()) {
            Text(
                if (BuildConfig.PLAY) "No calls yet. Your calls show here from now on." else "No calls yet",
                color = spec.muted, fontFamily = spec.textFont, fontSize = 16.sp, modifier = Modifier.padding(24.dp),
            )
        }
        // A new call is added above the rows on screen, and the list keeps those rows in place, so the
        // new call would sit just out of view. When the list was at the top, it moves up to show it.
        val listState = rememberLazyListState()
        LaunchedEffect(list.firstOrNull()?.call?.id) {
            if (listState.firstVisibleItemIndex <= 1) listState.scrollToItem(0)
        }
        LazyColumn(Modifier.fillMaxSize(), state = listState) {
            items(list, key = { it.call.id }) { row ->
                val r = row.call
                val missed = r.type == CallLog.Calls.MISSED_TYPE || r.type == CallLog.Calls.REJECTED_TYPE
                val kind = when (r.type) {
                    CallLog.Calls.OUTGOING_TYPE -> "Outgoing"
                    CallLog.Calls.MISSED_TYPE -> "Missed"
                    CallLog.Calls.REJECTED_TYPE -> "Declined"
                    CallLog.Calls.BLOCKED_TYPE -> "Blocked"
                    CallLog.Calls.VOICEMAIL_TYPE -> "Voicemail"
                    else -> "Incoming"
                }
                val whenText = DateUtils.getRelativeTimeSpanString(r.date, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()
                Row(
                    Modifier.fillMaxWidth()
                        .clickable(enabled = r.number.isNotBlank()) {
                            onOpenPerson(r.number, if (row.saved) row.name else null)
                        }
                        .padding(start = 20.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val photo by rememberCallerPhoto(row.photoUri, r.number.takeIf { it.isNotBlank() })
                    Initial(spec, row.name, photo, spam = row.spam)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            row.name, color = if (missed) Color(0xFFE5483B) else spec.ink, fontFamily = spec.textFont,
                            fontWeight = FontWeight.Bold, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                if (r.type == CallLog.Calls.OUTGOING_TYPE) Glyphs.ArrowOut else Glyphs.ArrowIn, null,
                                tint = if (missed) Color(0xFFE5483B) else spec.muted, modifier = Modifier.size(14.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            val extra = when {
                                row.spam -> ", spam (Google caller ID)"
                                row.googleName -> ", Google caller ID"
                                else -> ""
                            }
                            Text("$kind, $whenText$extra", color = spec.muted, fontFamily = spec.textFont, fontSize = 13.sp, maxLines = 1,
                                overflow = TextOverflow.Ellipsis)
                        }
                    }
                    if (r.number.isNotBlank()) CallIcon(spec) { Dialing.place(ctx, r.number) }
                }
            }
        }
    }
}

@Composable
fun ContactsTab(spec: StyleSpec, settings: Settings, onOpenPerson: (String, String?) -> Unit) {
    val ctx = LocalContext.current
    var query by remember { mutableStateOf("") }
    var allowed by remember { mutableStateOf(ContactsRepo.has(ctx, Manifest.permission.READ_CONTACTS)) }
    var list by remember { mutableStateOf<List<ContactMatch>>(emptyList()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { allowed = ContactsRepo.has(ctx, Manifest.permission.READ_CONTACTS) }
    LaunchedEffect(query, allowed, settings.sortByLast, settings.lastNameFirst) {
        if (!allowed) return@LaunchedEffect
        delay(120)
        list = withContext(Dispatchers.IO) { ContactsRepo.allContacts(ctx, query, settings.sortByLast, settings.lastNameFirst) }
    }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TabTitle(spec, "Contacts")
        if (!allowed) {
            AskPermission(spec, "Allow contacts to see and call them here.", Manifest.permission.READ_CONTACTS) { allowed = true }
            return@Column
        }
        Row(
            Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(50))
                .background(spec.ink.copy(alpha = 0.08f)).border(1.dp, spec.ink.copy(alpha = 0.12f), RoundedCornerShape(50))
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Glyphs.Search, null, tint = spec.muted, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Box(Modifier.weight(1f)) {
                if (query.isEmpty()) Text("Search contacts", color = spec.muted, fontFamily = spec.textFont, fontSize = 16.sp)
                BasicTextField(
                    value = query, onValueChange = { query = it }, singleLine = true,
                    textStyle = TextStyle(color = spec.ink, fontFamily = spec.textFont, fontSize = 16.sp),
                    cursorBrush = SolidColor(spec.ink), modifier = Modifier.fillMaxWidth(),
                )
            }
            if (query.isNotEmpty()) {
                Icon(Glyphs.Close, "Clear", tint = spec.muted, modifier = Modifier.size(20.dp).clickable { query = "" })
            }
        }
        Spacer(Modifier.height(8.dp))
        LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            items(list, key = { it.name + it.number }) { c ->
                val photo by rememberCallerPhoto(c.photoUri, c.number)
                Row(
                    Modifier.fillMaxWidth().clickable { onOpenPerson(c.number, c.name) }
                        .padding(start = 20.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Initial(spec, c.name, photo)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(c.name, color = spec.ink, fontFamily = spec.textFont, fontWeight = FontWeight.Bold, fontSize = 17.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${c.label}, ${formatNumber(c.number)}", color = spec.muted, fontFamily = spec.textFont, fontSize = 13.sp, maxLines = 1)
                    }
                    CallIcon(spec) { Dialing.place(ctx, c.number) }
                }
            }
        }
    }
}

/** The phone icon at the end of a row. The row itself opens the person's page. */
@Composable
private fun CallIcon(spec: StyleSpec, onCall: () -> Unit) {
    Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClick = onCall), contentAlignment = Alignment.Center) {
        Icon(Glyphs.Phone, "Call", tint = spec.ink, modifier = Modifier.size(22.dp))
    }
}

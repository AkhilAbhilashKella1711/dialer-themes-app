package app.dialerthemes.ui.screens

import android.content.Intent
import android.provider.Settings as SysSettings
import android.text.format.DateUtils
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.dialerthemes.BuildConfig
import app.dialerthemes.call.CallButtonsService
import app.dialerthemes.call.Dialing
import app.dialerthemes.call.OverlayController
import app.dialerthemes.data.AppTheme
import app.dialerthemes.data.CallBus
import app.dialerthemes.data.CallerNames
import app.dialerthemes.data.CallerPhotos
import app.dialerthemes.data.DEFAULT_REPLIES
import app.dialerthemes.data.Gesture
import app.dialerthemes.data.PhotoMode
import app.dialerthemes.data.Prefs
import app.dialerthemes.data.SAME_AS_KEYPAD
import app.dialerthemes.data.Settings
import app.dialerthemes.system.GoogleSettings
import app.dialerthemes.system.Health
import app.dialerthemes.ui.common.Glyphs
import app.dialerthemes.ui.common.ScaledPreview
import app.dialerthemes.ui.common.openFirst
import app.dialerthemes.ui.common.samplePhoto
import app.dialerthemes.ui.incoming.IncomingScreen
import app.dialerthemes.ui.theme.Styles

private val GOOD = Color(0xFF1E8E3E)
private val BAD = Color(0xFFD93025)

@Composable
fun SettingsTab(
    settings: Settings,
    checks: List<Health.Check>,
    onStayReady: () -> Unit,
    onCallerPhoto: () -> Unit,
    onQuickResponses: () -> Unit,
    onStyles: (Int) -> Unit,
) {
    val ctx = LocalContext.current
    var tonesOn by remember { mutableStateOf(Dialing.keypadTonesOn(ctx)) }
    var touchOn by remember { mutableStateOf(Dialing.touchVibrationOn(ctx)) }
    var remembered by remember { mutableIntStateOf(CallerNames.count(ctx)) }
    var photos by remember { mutableIntStateOf(CallerPhotos.count(ctx)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        tonesOn = Dialing.keypadTonesOn(ctx)
        touchOn = Dialing.touchVibrationOn(ctx)
        remembered = CallerNames.count(ctx)
        photos = CallerPhotos.count(ctx)
    }
    val google = remember { GoogleSettings.items.associateBy { it.title } }
    fun openGoogle(title: String) = google[title]?.let { GoogleSettings.open(ctx, it) }

    LazyColumn(Modifier.fillMaxSize().statusBarsPadding()) {
        item {
            Text("Settings", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(start = 20.dp, top = 12.dp, bottom = 8.dp))
        }
        item { StayReadyCard(checks, onStayReady) }

        section("Look")
        item { NavRow("Keypad style", Styles.byId(settings.dialerStyle).name) { onStyles(0) } }
        item {
            NavRow(
                "Call screen style",
                if (settings.incomingStyle == SAME_AS_KEYPAD) "Same as keypad (${Styles.byId(settings.dialerStyle).name})"
                else Styles.byId(settings.callStyle).name,
            ) { onStyles(1) }
        }
        item {
            Choice(
                "App theme", "Like Google Phone's Display options, Theme",
                listOf("System", "Light", "Dark"), settings.appTheme.ordinal,
            ) { i -> Prefs.update { it.copy(appTheme = AppTheme.entries[i]) } }
        }

        section("Call screen")
        item {
            Toggle(
                "Use the styled call screen", "Off: calls show Google Phone's own screen",
                settings.layerEnabled,
            ) { v -> Prefs.update { it.copy(layerEnabled = v) } }
        }
        item {
            Toggle(
                "Style calls in progress",
                "Calls you make, and calls after you answer. Its buttons press Google Phone's own (optional: turn on Call buttons in Stay ready).",
                settings.inCallEnabled,
            ) { v -> Prefs.update { it.copy(inCallEnabled = v) } }
        }
        item {
            NavRow(
                "Caller photo",
                if (!settings.showPhoto || settings.photoMode == PhotoMode.OFF) "Off"
                else if (settings.photoMode == PhotoMode.FULL) "Full screen" else "Round",
                onClick = onCallerPhoto,
            )
        }
        item {
            Choice(
                "Incoming call gesture",
                "Swipe and Tap match Google Phone's choices. " +
                    if (BuildConfig.PLAY) "Slide: slide right to answer." else "Slide is the iPhone way: slide right to answer.",
                listOf("Swipe", "Tap", "Slide"), settings.gesture.ordinal,
            ) { i -> Prefs.update { it.copy(gesture = Gesture.entries[i]) } }
        }
        item { NavRow("Quick responses", "${settings.quickResponses.size} replies", onClick = onQuickResponses) }
        item {
            NavRow("Show a test call", "Shows the call screen over everything. Answer it to see the in-call screen.") {
                if (OverlayController.canShow(ctx)) OverlayController.showTest(ctx)
                else Toast.makeText(ctx, "First allow Display over other apps in Stay ready", Toast.LENGTH_LONG).show()
            }
        }

        section("Keypad")
        item {
            NavRow("Keypad tones", (if (tonesOn) "On" else "Off") + ", follows Google Phone's Sounds and vibration") {
                openGoogle("Sounds and vibration")
            }
        }
        item {
            NavRow("Keypad vibration", (if (touchOn) "On" else "Off") + ", follows Android's Touch vibration") {
                openFirst(ctx, Intent(SysSettings.ACTION_SOUND_SETTINGS))
            }
        }
        item {
            Toggle(
                "Assisted dialing", "Like Google Phone: adds your home country code while roaming",
                settings.assistedDialing,
            ) { v -> Prefs.update { it.copy(assistedDialing = v) } }
        }

        section("Contacts")
        item {
            Choice("Sort by", "Like Google Phone's Display options", listOf("First name", "Last name"), if (settings.sortByLast) 1 else 0) { i ->
                Prefs.update { it.copy(sortByLast = i == 1) }
            }
        }
        item {
            Choice("Name format", "Like Google Phone's Display options", listOf("First name first", "Last name first"), if (settings.lastNameFirst) 1 else 0) { i ->
                Prefs.update { it.copy(lastNameFirst = i == 1) }
            }
        }
        item {
            NavRow(
                "Google caller ID names and photos",
                "$remembered names and $photos photos remembered from Google Phone's call alerts. Tap to clear.",
            ) {
                CallerNames.clear(ctx)
                CallerPhotos.clear(ctx)
                remembered = 0
                photos = 0
            }
        }

        section("Google Phone settings")
        item {
            Text(
                "Google Phone still places and answers every call, so all of these keep working. Tap one to open it in Google Phone.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
        }
        items(GoogleSettings.items, key = { it.title }) { item -> GoogleRow(item) { GoogleSettings.open(ctx, item) } }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

private fun LazyListScope.section(title: String) {
    item {
        Text(
            title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 20.dp, top = 22.dp, bottom = 6.dp),
        )
    }
}

@Composable
private fun NavRow(title: String, sub: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(sub, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Glyphs.Chevron, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun Toggle(title: String, sub: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!value) }.padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(sub, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = value, onCheckedChange = onChange)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Choice(title: String, sub: String?, options: List<String>, selected: Int, onPick: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        if (sub != null) Text(sub, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(10.dp))
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            options.forEachIndexed { i, label ->
                SegmentedButton(
                    selected = i == selected, onClick = { onPick(i) },
                    shape = SegmentedButtonDefaults.itemShape(i, options.size),
                ) { Text(label, maxLines = 1) }
            }
        }
    }
}

@Composable
private fun GoogleRow(item: GoogleSettings.Item, onClick: () -> Unit) {
    val tint = when (item.use) {
        GoogleSettings.Use.ON_CALL_SCREEN -> MaterialTheme.colorScheme.primary
        GoogleSettings.Use.MIRRORED -> MaterialTheme.colorScheme.tertiary
        GoogleSettings.Use.GOOGLE_ONLY -> MaterialTheme.colorScheme.outline
        else -> MaterialTheme.colorScheme.secondary
    }
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(item.title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text(
                item.use.label, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = tint,
                modifier = Modifier.border(1.dp, tint, RoundedCornerShape(50)).padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
        Text(item.what, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(4.dp))
        Text(item.howThisAppUsesIt, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun StayReadyCard(checks: List<Health.Check>, onClick: () -> Unit) {
    val bad = checks.count { it.needed }
    Row(
        Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp))
            .background(if (bad == 0) GOOD.copy(alpha = 0.12f) else BAD.copy(alpha = 0.12f))
            .clickable(onClick = onClick).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(40.dp).background(if (bad == 0) GOOD else BAD, CircleShape), contentAlignment = Alignment.Center) {
            Icon(if (bad == 0) Glyphs.Check else Glyphs.Shield, null, tint = Color.White, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text("Stay ready", style = MaterialTheme.typography.titleMedium)
            Text(
                if (bad == 0) "Works now and after the phone restarts" else if (bad == 1) "1 thing needs fixing" else "$bad things need fixing",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(Glyphs.Chevron, null, modifier = Modifier.size(18.dp))
    }
}

@Composable
fun SubPage(title: String, onBack: () -> Unit, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClick = onBack), contentAlignment = Alignment.Center) {
                Icon(Glyphs.Back, "Back", modifier = Modifier.size(24.dp))
            }
            Text(title, style = MaterialTheme.typography.titleLarge)
        }
        content()
    }
}

@Composable
fun StayReadyPage(settings: Settings, checks: List<Health.Check>, onRefresh: () -> Unit, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { onRefresh() }
    var askButtons by remember { mutableStateOf(false) }
    if (askButtons) {
        CallButtonsDisclosure(
            onAgree = {
                askButtons = false
                openFirst(ctx, *CallButtonsService.settingsIntents(ctx), Health.appDetails(ctx))
            },
            onDecline = { askButtons = false },
        )
    }
    SubPage("Stay ready", onBack) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            Text(
                "Google Phone keeps handling your calls. These let this app draw its screen on top, every time, " +
                    "including after the phone restarts. Android starts the app again by itself after a restart.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(14.dp))
            checks.forEach { c ->
                Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    // Optional extras that are off get a plain mark, not a red one: nothing is wrong.
                    val mark = when {
                        c.ok -> GOOD
                        c.optional -> MaterialTheme.colorScheme.outline
                        else -> BAD
                    }
                    Box(Modifier.size(32.dp).background(mark, CircleShape), contentAlignment = Alignment.Center) {
                        Icon(
                            when { c.ok -> Glyphs.Check; c.optional -> Glyphs.Plus; else -> Glyphs.Close },
                            null, tint = Color.White, modifier = Modifier.size(18.dp),
                        )
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(c.title, style = MaterialTheme.typography.bodyLarge)
                        Text(if (c.ok) c.okText else c.problemTitle, style = MaterialTheme.typography.bodyMedium,
                            color = if (c.ok || c.optional) MaterialTheme.colorScheme.onSurfaceVariant else BAD)
                    }
                    if (!c.ok) {
                        FilledTonalButton(onClick = {
                            // Call buttons uses Accessibility: explain it and get consent first.
                            if (c.id == "buttons") { askButtons = true; return@FilledTonalButton }
                            when (c.fix) {
                                Health.Fix.PERMISSIONS -> permLauncher.launch(Health.RUNTIME_PERMISSIONS)
                                Health.Fix.SETTINGS_INTENT -> openFirst(
                                    ctx, c.intent,
                                    when (c.id) {
                                        "listener" -> Intent(SysSettings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                                        "buttons" -> Intent(SysSettings.ACTION_ACCESSIBILITY_SETTINGS)
                                        else -> null
                                    },
                                    Health.appDetails(ctx),
                                )
                            }
                        }) { Text(if (c.optional) "Turn on" else "Fix") }
                    }
                }
                if (c.id == "buttons" && !c.ok) {
                    Text(
                        "Opens Accessibility. Tap Dialer Themes call buttons and turn it on. It only presses Google Phone's " +
                            "call buttons while you are on a call.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 46.dp, bottom = 6.dp),
                    )
                }
                if ((c.id == "listener" || c.id == "buttons") && !c.ok) {
                    Text(
                        "If the switch is greyed out: open App info, tap the menu in the top corner, then Allow restricted settings. " +
                            "Android does this for apps installed from a file.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 46.dp, bottom = 6.dp),
                    )
                    TextButton(onClick = { openFirst(ctx, Health.appDetails(ctx)) }, modifier = Modifier.padding(start = 38.dp)) { Text("Open App info") }
                }
                HorizontalDivider()
            }
            if (settings.setupBannerHidden && checks.any { it.needed }) {
                TextButton(onClick = { Prefs.update { it.copy(setupBannerHidden = false) } }) { Text("Show reminders again") }
            }
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = {
                    if (OverlayController.canShow(ctx)) OverlayController.showTest(ctx)
                    else Toast.makeText(ctx, "Allow Display over other apps first", Toast.LENGTH_LONG).show()
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Show a test call") }
            Spacer(Modifier.height(14.dp))
            val last = settings.lastHealthCheck
            Text(
                if (last == 0L) "No restart check yet. After the next restart, the app checks these" + if (settings.setupBannerHidden) "." else " and alerts you if one is off."
                else "Last restart check: " + DateUtils.getRelativeTimeSpanString(last) + if (settings.lastHealthOk) ", all good" else ", something was off",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            Text(
                "Some phones (Samsung, Xiaomi, OnePlus, Oppo, Vivo) have their own sleeping apps list. If calls show Google's plain " +
                    "screen after a restart, open App info and allow it to run in the background or start automatically.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(onClick = { openFirst(ctx, Health.appDetails(ctx)) }) { Text("Open App info") }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
fun CallerPhotoPage(settings: Settings, onBack: () -> Unit) {
    val photo = remember { samplePhoto() }
    val spec = Styles.byId(settings.callStyle)
    SubPage("Caller photo", onBack) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Toggle("Show caller photo", "On the call screens", settings.showPhoto) { v -> Prefs.update { it.copy(showPhoto = v) } }
            Text(
                "The photo comes from Google Phone's call alert: the contact photo or Calling card. When the alert has none, " +
                    "the app uses the photo saved in your contacts. Photos from call alerts also show in Recents, Contacts and the keypad.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
            )
            Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                listOf(PhotoMode.ROUND to "Round", PhotoMode.FULL to "Full screen", PhotoMode.OFF to "Off").forEach { (mode, label) ->
                    val selected = settings.showPhoto && settings.photoMode == mode || (!settings.showPhoto && mode == PhotoMode.OFF)
                    val shape = RoundedCornerShape(14.dp)
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box {
                            ScaledPreview(
                                0.27f, shape,
                                Modifier.border(if (selected) 3.dp else 1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, shape),
                            ) {
                                IncomingScreen(
                                    spec, CallBus.sample(photo), settings.copy(showPhoto = mode != PhotoMode.OFF, photoMode = mode), false,
                                    {}, {}, {}, {}, {}, {},
                                )
                            }
                            Box(Modifier.matchParentSize().clickable {
                                Prefs.update { it.copy(photoMode = mode, showPhoto = mode != PhotoMode.OFF) }
                            })
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(label, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
                    }
                }
            }
            Toggle(
                "Hide photo when locked", "Blurs the photo while the phone is locked",
                settings.blurWhenLocked,
            ) { v -> Prefs.update { it.copy(blurWhenLocked = v) } }
        }
    }
}

@Composable
fun QuickResponsesPage(settings: Settings, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val replies = remember { mutableStateListOf<String>().apply { addAll(settings.quickResponses) } }
    fun save() = Prefs.update { s -> s.copy(quickResponses = replies.map { it.trim() }.filter { it.isNotEmpty() }.ifEmpty { DEFAULT_REPLIES }) }
    SubPage("Quick responses", { save(); onBack() }) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            Text(
                "Shown when you tap Message on the call screen. The call is declined and your messages app opens with the reply.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            replies.forEachIndexed { i, r ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = r, onValueChange = { replies[i] = it.take(160) }, modifier = Modifier.weight(1f),
                        singleLine = false, maxLines = 3,
                    )
                    Box(Modifier.size(44.dp).clip(CircleShape).clickable { replies.removeAt(i); save() }, contentAlignment = Alignment.Center) {
                        Icon(Glyphs.Close, "Remove", modifier = Modifier.size(20.dp))
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (replies.size < 8) OutlinedButton(onClick = { replies.add("") }) { Text("Add reply") }
                TextButton(onClick = { replies.clear(); replies.addAll(DEFAULT_REPLIES); save() }) { Text("Reset") }
            }
            Spacer(Modifier.height(10.dp))
            Button(onClick = { save(); onBack() }, modifier = Modifier.fillMaxWidth()) { Text("Save") }
            Spacer(Modifier.height(16.dp))
            Text(
                "Google Phone keeps its own list. To change that one too:",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(onClick = {
                GoogleSettings.items.firstOrNull { it.title == "Quick responses" }?.let { GoogleSettings.open(ctx, it) }
            }) { Text("Open Google Phone's Quick responses") }
            Spacer(Modifier.height(24.dp))
        }
    }
}

/**
 * Google Play's required disclosure for the Accessibility service, shown before Android's
 * Accessibility settings open. Nothing opens unless the user agrees, and it shows again each time.
 */
@Composable
private fun CallButtonsDisclosure(onAgree: () -> Unit, onDecline: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDecline,
        title = { Text("Turn on Call buttons?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "Call buttons uses Android's Accessibility service. It makes the buttons on this app's call screen " +
                        "work by pressing the same buttons on Google Phone's call screen behind it.",
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    "What it reads: only Google Phone's screens. During a call it reads Google Phone's call buttons, " +
                        "their labels and whether each is on, and which Google Phone screen is in front.",
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    "What it does: it presses a Google Phone button only when you tap that button here. It also lets " +
                        "this app show its ringing screen above Google Phone's call banner.",
                )
                Spacer(Modifier.height(10.dp))
                Text("It does not read other apps or what you type. Nothing it reads is saved or sent anywhere; this app has no internet access.")
                Spacer(Modifier.height(10.dp))
                Text(
                    "If you agree, Android's Accessibility settings open. Tap Dialer Themes call buttons and turn it on.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { TextButton(onClick = onAgree) { Text("Agree and continue") } },
        dismissButton = { TextButton(onClick = onDecline) { Text("No thanks") } },
    )
}


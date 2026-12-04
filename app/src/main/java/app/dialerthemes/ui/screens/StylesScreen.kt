package app.dialerthemes.ui.screens

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dialerthemes.call.OverlayController
import app.dialerthemes.data.CallBus
import app.dialerthemes.data.Prefs
import app.dialerthemes.data.SAME_AS_KEYPAD
import app.dialerthemes.data.Settings
import app.dialerthemes.ui.common.Glyphs
import app.dialerthemes.ui.common.ScaledPreview
import app.dialerthemes.ui.common.samplePhoto
import app.dialerthemes.ui.dialer.DialerPad
import app.dialerthemes.ui.incoming.IncomingScreen
import app.dialerthemes.ui.theme.StyleSpec
import app.dialerthemes.ui.theme.Styles

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StylesTab(settings: Settings, tab: Int, onTab: (Int) -> Unit, onPreview: () -> Unit) {
    val ctx = LocalContext.current
    val photo = remember { samplePhoto() }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Text("Styles", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(start = 20.dp, top = 12.dp, bottom = 8.dp))
        PrimaryTabRow(selectedTabIndex = tab) {
            Tab(tab == 0, { onTab(0) }, text = { Text("Keypad") })
            Tab(tab == 1, { onTab(1) }, text = { Text("Call screen") })
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(150.dp),
            contentPadding = PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            if (tab == 1) {
                val linked = settings.incomingStyle == SAME_AS_KEYPAD
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Column {
                        Text(
                            "The caller's name, spam label and photo on this screen come from Google Phone.",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                                .clickable { Prefs.update { it.copy(incomingStyle = if (linked) it.dialerStyle else SAME_AS_KEYPAD) } }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("Same as keypad", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "Calls use your keypad style, ${Styles.byId(settings.dialerStyle).name}. Pick a style below to use a different one.",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(checked = linked, onCheckedChange = { on ->
                                Prefs.update { it.copy(incomingStyle = if (on) SAME_AS_KEYPAD else it.dialerStyle) }
                            })
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            FilledTonalButton(onClick = onPreview) { Text("Preview") }
                            OutlinedButton(onClick = {
                                if (OverlayController.canShow(ctx)) OverlayController.showTest(ctx)
                                else Toast.makeText(ctx, "First allow Display over other apps in Settings, Stay ready", Toast.LENGTH_LONG).show()
                            }) { Text("Test call") }
                        }
                    }
                }
            }
            items(Styles.all, key = { it.id }) { spec ->
                val selected = if (tab == 0) settings.dialerStyle == spec.id else settings.callStyle == spec.id
                StyleCard(spec, selected, tab, settings, photo) {
                    Prefs.update { if (tab == 0) it.copy(dialerStyle = spec.id) else it.copy(incomingStyle = spec.id) }
                }
            }
        }
    }
}

@Composable
private fun StyleCard(
    spec: StyleSpec, selected: Boolean, tab: Int, settings: Settings, photo: androidx.compose.ui.graphics.ImageBitmap, onPick: () -> Unit,
) {
    val shape = RoundedCornerShape(20.dp)
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(contentAlignment = Alignment.TopEnd) {
            ScaledPreview(
                scale = 0.4f, shape = shape,
                modifier = Modifier.border(
                    if (selected) 3.dp else 1.dp,
                    if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, shape,
                ),
            ) {
                if (tab == 0) {
                    Box(Modifier.fillMaxSize().background(spec.bg)) {
                        DialerPad(
                            spec = spec, number = "4155550132", suggestions = emptyList(),
                            onDigit = {}, onLongDigit = {}, onBackspace = {}, onClear = {}, onCall = {},
                            onOpenSuggestion = {}, onCallSuggestion = {},
                            modifier = Modifier.padding(top = 40.dp, bottom = 20.dp),
                        )
                    }
                } else {
                    IncomingScreen(
                        spec = spec, call = CallBus.sample(photo), settings = settings, locked = false,
                        onAnswer = {}, onDecline = {}, onMessage = {}, onRemind = {}, onExtra = {}, onShowGoogle = {},
                    )
                }
            }
            // Covers the preview so a tap picks the style instead of pressing its buttons.
            Box(
                Modifier.matchParentSize().clickable(
                    interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onPick,
                ),
            )
            if (selected) {
                Box(
                    Modifier.padding(8.dp).size(28.dp).background(MaterialTheme.colorScheme.primary, CircleShape),
                    contentAlignment = Alignment.Center,
                ) { Icon(Glyphs.Check, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(16.dp)) }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            spec.name, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal, fontSize = 15.sp,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        )
    }
}

/** Full screen preview of the chosen call screen, inside the app. */
@Composable
fun IncomingPreview(settings: Settings, onClose: () -> Unit) {
    val photo = remember { samplePhoto() }
    IncomingScreen(
        spec = Styles.byId(settings.callStyle), call = CallBus.sample(photo), settings = settings, locked = false,
        onAnswer = onClose, onDecline = onClose, onMessage = { onClose() }, onRemind = onClose, onExtra = { onClose() },
        onShowGoogle = onClose,
    )
}

package app.dialerthemes.ui

import android.app.Activity
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.dialerthemes.data.AppTheme
import app.dialerthemes.data.Prefs
import app.dialerthemes.system.Health
import app.dialerthemes.system.Notifier
import app.dialerthemes.ui.common.CappedFontScale
import app.dialerthemes.ui.common.Glyphs
import app.dialerthemes.ui.screens.CallerPhotoPage
import app.dialerthemes.ui.screens.ContactsTab
import app.dialerthemes.ui.screens.IncomingPreview
import app.dialerthemes.ui.screens.KeypadTab
import app.dialerthemes.ui.screens.PersonScreen
import app.dialerthemes.ui.screens.QuickResponsesPage
import app.dialerthemes.ui.screens.RecentsTab
import app.dialerthemes.ui.screens.SettingsTab
import app.dialerthemes.ui.screens.StayReadyPage
import app.dialerthemes.ui.screens.StylesTab
import app.dialerthemes.ui.theme.StyleSpec
import app.dialerthemes.ui.theme.Styles

enum class Tab(val label: String) { KEYPAD("Keypad"), RECENTS("Recents"), CONTACTS("Contacts"), STYLES("Styles"), SETTINGS("Settings") }

enum class Sub { NONE, STAY_READY, CALLER_PHOTO, QUICK, PREVIEW, PERSON }

@Composable
fun AppRoot(dialNumber: MutableState<String?>, openStayReady: MutableState<Boolean>) {
    val settings by Prefs.state.collectAsState()
    val ctx = LocalContext.current
    val dark = when (settings.appTheme) {
        AppTheme.SYSTEM -> isSystemInDarkTheme()
        AppTheme.LIGHT -> false
        AppTheme.DARK -> true
    }
    val scheme = if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)

    var tab by rememberSaveable { mutableStateOf(Tab.KEYPAD) }
    var sub by rememberSaveable { mutableStateOf(Sub.NONE) }
    var number by rememberSaveable { mutableStateOf("") }
    var stylesTab by rememberSaveable { mutableIntStateOf(0) }
    var personNumber by rememberSaveable { mutableStateOf("") }
    var personName by rememberSaveable { mutableStateOf<String?>(null) }
    val openPerson: (String, String?) -> Unit = { n, name -> personNumber = n; personName = name; sub = Sub.PERSON }
    var checks by remember { mutableStateOf(Health.checks(ctx)) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { checks = Health.checks(ctx) }
    LaunchedEffect(dialNumber.value) {
        dialNumber.value?.let { number = it; tab = Tab.KEYPAD; sub = Sub.NONE; dialNumber.value = null }
    }
    LaunchedEffect(openStayReady.value) {
        if (openStayReady.value) { tab = Tab.SETTINGS; sub = Sub.STAY_READY; openStayReady.value = false }
    }
    BackHandler(enabled = sub != Sub.NONE) { sub = Sub.NONE }
    BackHandler(enabled = sub == Sub.NONE && tab != Tab.KEYPAD) { tab = Tab.KEYPAD }

    val spec = Styles.byId(settings.dialerStyle)
    val styled = (sub == Sub.NONE && (tab == Tab.KEYPAD || tab == Tab.RECENTS || tab == Tab.CONTACTS)) || sub == Sub.PERSON
    val previewing = sub == Sub.PREVIEW
    val lightBars = when {
        previewing -> Styles.byId(settings.callStyle).inInk.luminance() < 0.5f
        styled -> spec.ink.luminance() < 0.5f
        else -> !dark
    }
    val view = LocalView.current
    SideEffect {
        val window = (view.context as? Activity)?.window ?: return@SideEffect
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = lightBars
            isAppearanceLightNavigationBars = lightBars
        }
    }

    MaterialTheme(colorScheme = scheme) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            when (sub) {
                Sub.STAY_READY -> StayReadyPage(settings, checks, onRefresh = { checks = Health.checks(ctx) }) { sub = Sub.NONE }
                Sub.CALLER_PHOTO -> CallerPhotoPage(settings) { sub = Sub.NONE }
                Sub.QUICK -> QuickResponsesPage(settings) { sub = Sub.NONE }
                Sub.PREVIEW -> IncomingPreview(settings) { sub = Sub.NONE }
                Sub.PERSON -> PersonScreen(spec, personNumber, personName) { sub = Sub.NONE }
                Sub.NONE -> Column(
                    Modifier.fillMaxSize().then(if (styled) Modifier.background(spec.bg) else Modifier),
                ) {
                    Box(Modifier.weight(1f)) {
                        when (tab) {
                            Tab.KEYPAD -> KeypadTab(
                                spec, number, { number = it }, if (settings.setupBannerHidden) 0 else checks.count { it.needed },
                                onFix = { tab = Tab.SETTINGS; sub = Sub.STAY_READY },
                                onHideSetup = {
                                    Prefs.update { it.copy(setupBannerHidden = true) }
                                    Notifier.clearHealthAlert(ctx)
                                    Toast.makeText(ctx, "Hidden. Settings, Stay ready still shows it.", Toast.LENGTH_LONG).show()
                                },
                                onOpenPerson = openPerson,
                            )
                            Tab.RECENTS -> RecentsTab(spec, openPerson)
                            Tab.CONTACTS -> ContactsTab(spec, settings, openPerson)
                            Tab.STYLES -> StylesTab(settings, stylesTab, { stylesTab = it }) { sub = Sub.PREVIEW }
                            Tab.SETTINGS -> SettingsTab(
                                settings, checks,
                                onStayReady = { sub = Sub.STAY_READY },
                                onCallerPhoto = { sub = Sub.CALLER_PHOTO },
                                onQuickResponses = { sub = Sub.QUICK },
                                onStyles = { stylesTab = it; tab = Tab.STYLES },
                            )
                        }
                    }
                    CappedFontScale(1.2f) { BottomBar(tab, if (styled) spec else null) { tab = it } }
                }
            }
        }
    }
}

private fun Color.luminance(): Float = 0.2126f * red + 0.7152f * green + 0.0722f * blue

@Composable
private fun BottomBar(current: Tab, spec: StyleSpec?, onTab: (Tab) -> Unit) {
    val ink = spec?.ink ?: MaterialTheme.colorScheme.onSurface
    val muted = spec?.muted ?: MaterialTheme.colorScheme.onSurfaceVariant
    val active = spec?.navActive ?: MaterialTheme.colorScheme.primary
    val font = spec?.textFont
    Row(
        Modifier.fillMaxWidth()
            .then(if (spec == null) Modifier.background(MaterialTheme.colorScheme.surfaceContainer) else Modifier.background(ink.copy(alpha = 0.04f)))
            .navigationBarsPadding().padding(vertical = 6.dp),
    ) {
        Tab.entries.forEach { t ->
            val icon: ImageVector = when (t) {
                Tab.KEYPAD -> Glyphs.Keypad
                Tab.RECENTS -> Glyphs.Clock
                Tab.CONTACTS -> Glyphs.Person
                Tab.STYLES -> Glyphs.Palette
                Tab.SETTINGS -> Glyphs.Gear
            }
            val on = t == current
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(14.dp))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onTab(t) }
                    .padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier.clip(RoundedCornerShape(50)).background(if (on) active.copy(alpha = 0.16f) else Color.Transparent)
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                ) { Icon(icon, t.label, tint = if (on) active else muted, modifier = Modifier.size(22.dp)) }
                Spacer(Modifier.height(2.dp))
                Text(t.label, color = if (on) active else muted, fontSize = 11.sp, fontFamily = font)
            }
        }
    }
}

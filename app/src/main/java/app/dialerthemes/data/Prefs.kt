package app.dialerthemes.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class PhotoMode { FULL, ROUND, OFF }

/**
 * SWIPE and TAP mirror Google Phone's "Incoming call gesture" (Horizontal swipe, Single tap).
 * SLIDE is the iPhone style: slide the knob right to answer.
 */
enum class Gesture { SWIPE, TAP, SLIDE }

enum class AppTheme { SYSTEM, LIGHT, DARK }

/** Android's default "Respond via SMS" replies, which Google Phone also starts with. */
val DEFAULT_REPLIES = listOf(
    "Can't talk now. What's up?",
    "I'll call you right back.",
    "I'll call you later.",
    "Can't talk now. Call me later?",
)

/** Call screen style value meaning "use the keypad style". */
const val SAME_AS_KEYPAD = "same"

data class Settings(
    val layerEnabled: Boolean = true,
    /** Show the styled screen during calls too (calls you place, and calls after you answer). */
    val inCallEnabled: Boolean = true,
    val dialerStyle: String = "ios",
    /** A style id, or [SAME_AS_KEYPAD] so calls follow the keypad style. Read [callStyle] to draw. */
    val incomingStyle: String = SAME_AS_KEYPAD,
    val showPhoto: Boolean = true,
    val photoMode: PhotoMode = PhotoMode.ROUND,
    val blurWhenLocked: Boolean = false,
    val gesture: Gesture = Gesture.SWIPE,
    val quickResponses: List<String> = DEFAULT_REPLIES,
    val appTheme: AppTheme = AppTheme.SYSTEM,
    /** Mirrors Google Phone's Assisted dialing: add the home country code when roaming. */
    val assistedDialing: Boolean = true,
    /** Mirror Google Phone's Display options: Sort by and Name format. */
    val sortByLast: Boolean = false,
    val lastNameFirst: Boolean = false,
    val lastHealthCheck: Long = 0L,
    val lastHealthOk: Boolean = false,
    /** The keypad's setup reminder was closed: no reminder and no restart or update alert. Settings, Stay ready still shows what is missing. */
    val setupBannerHidden: Boolean = false,
) {
    /** The style the call screens draw with. */
    val callStyle: String get() = if (incomingStyle == SAME_AS_KEYPAD) dialerStyle else incomingStyle
}

object Prefs {
    private lateinit var sp: SharedPreferences
    private val _state = MutableStateFlow(Settings())
    val state: StateFlow<Settings> = _state

    fun init(context: Context) {
        if (::sp.isInitialized) return
        sp = context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)
        _state.value = read()
    }

    fun update(block: (Settings) -> Settings) {
        val next = block(_state.value)
        _state.value = next
        if (::sp.isInitialized) write(next)
    }

    private fun read(): Settings {
        val d = Settings()
        return Settings(
            layerEnabled = sp.getBoolean("layerEnabled", d.layerEnabled),
            inCallEnabled = sp.getBoolean("inCallEnabled", d.inCallEnabled),
            dialerStyle = sp.getString("dialerStyle", d.dialerStyle) ?: d.dialerStyle,
            incomingStyle = (sp.getString("incomingStyle", d.incomingStyle) ?: d.incomingStyle).let {
                // Up to 1.1 the call style defaulted to "nothing" on its own; a style never changed now follows the keypad.
                if (!sp.contains("callStyleLinked") && it == "nothing") SAME_AS_KEYPAD else it
            },
            showPhoto = sp.getBoolean("showPhoto", d.showPhoto),
            photoMode = enumOr(sp.getString("photoMode", null), d.photoMode).let {
                // Up to 1.2 the photo defaulted to full screen; it is now a circle unless you pick full screen again.
                if (!sp.contains("photoRoundDefault") && it == PhotoMode.FULL) PhotoMode.ROUND else it
            },
            blurWhenLocked = sp.getBoolean("blurWhenLocked", d.blurWhenLocked),
            gesture = enumOr(sp.getString("gesture", null), d.gesture),
            quickResponses = sp.getString("quickResponses", null)
                ?.split('\n')?.filter { it.isNotBlank() }?.ifEmpty { null } ?: d.quickResponses,
            appTheme = enumOr(sp.getString("appTheme", null), d.appTheme),
            assistedDialing = sp.getBoolean("assistedDialing", d.assistedDialing),
            sortByLast = sp.getBoolean("sortByLast", d.sortByLast),
            lastNameFirst = sp.getBoolean("lastNameFirst", d.lastNameFirst),
            lastHealthCheck = sp.getLong("lastHealthCheck", 0L),
            lastHealthOk = sp.getBoolean("lastHealthOk", false),
            setupBannerHidden = sp.getBoolean("setupBannerHidden", false),
        )
    }

    private fun write(s: Settings) {
        sp.edit()
            .putBoolean("layerEnabled", s.layerEnabled)
            .putBoolean("inCallEnabled", s.inCallEnabled)
            .putString("dialerStyle", s.dialerStyle)
            .putString("incomingStyle", s.incomingStyle)
            .putBoolean("callStyleLinked", true)
            .putBoolean("showPhoto", s.showPhoto)
            .putString("photoMode", s.photoMode.name)
            .putBoolean("photoRoundDefault", true)
            .putBoolean("blurWhenLocked", s.blurWhenLocked)
            .putString("gesture", s.gesture.name)
            .putString("quickResponses", s.quickResponses.joinToString("\n"))
            .putString("appTheme", s.appTheme.name)
            .putBoolean("assistedDialing", s.assistedDialing)
            .putBoolean("sortByLast", s.sortByLast)
            .putBoolean("lastNameFirst", s.lastNameFirst)
            .putLong("lastHealthCheck", s.lastHealthCheck)
            .putBoolean("lastHealthOk", s.lastHealthOk)
            .putBoolean("setupBannerHidden", s.setupBannerHidden)
            .apply()
    }

    private inline fun <reified E : Enum<E>> enumOr(name: String?, fallback: E): E =
        name?.let { n -> enumValues<E>().firstOrNull { it.name == n } } ?: fallback
}

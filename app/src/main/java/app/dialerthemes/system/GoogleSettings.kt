package app.dialerthemes.system

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.ContactsContract
import android.provider.Settings
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import android.widget.Toast
import app.dialerthemes.BuildConfig
import app.dialerthemes.call.CallNotificationParser

/**
 * Every setting in Google Phone's menu. Google Phone still handles each call, so all of these
 * keep working exactly as they do today. Each row opens the real Google Phone page; where Android
 * has no public link to that page, it opens Google Phone's settings and names the item to tap.
 */
object GoogleSettings {

    enum class Use(val label: String) {
        ON_CALL_SCREEN("On your call screen"),
        BEFORE_RINGING("Works before ringing"),
        EVERY_CALL("Works on every call"),
        MIRRORED("Mirrored in this app"),
        GOOGLE_ONLY("Google Phone only"),
    }

    data class Item(
        val title: String,
        val what: String,
        val howThisAppUsesIt: String,
        val use: Use,
        val intent: (Context) -> Intent?,
    )

    private fun googleSettings(): Intent =
        Intent(TelecomManager.ACTION_SHOW_CALL_SETTINGS).setPackage(CallNotificationParser.GOOGLE_DIALER)

    val items: List<Item> = listOf(
        Item(
            "Caller ID & spam", "See caller and spam ID, Filter spam calls, Verified calls",
            "The name Google shows for unknown numbers and its spam label appear on your call screen. " +
                "The app remembers those names, so Recents and the keypad show them too.",
            Use.ON_CALL_SCREEN,
        ) { googleSettings() },
        Item(
            "Call Assist", "Call Screen, Hold for Me, Direct My Call",
            "When Google offers Screen call, the same button appears on your call screen and runs Google's Call Screen.",
            Use.ON_CALL_SCREEN,
        ) { googleSettings() },
        Item(
            "Calling cards", "A photo, font and colour for a contact",
            "When Google Phone puts the photo in its call alert, your call screen shows it.",
            Use.ON_CALL_SCREEN,
        ) { Intent(Intent.ACTION_VIEW, ContactsContract.Contacts.CONTENT_URI) },
        Item(
            "Blocked numbers", "Block numbers and Unknown callers",
            "Blocked calls are stopped before they ring, so no call screen opens.",
            Use.BEFORE_RINGING,
        ) { ctx -> ctx.getSystemService(TelecomManager::class.java)?.createManageBlockedNumbersIntent() },
        Item(
            "Incoming call gesture", "Horizontal swipe or Single tap",
            "Set the same choice in this app: Incoming call gesture. This app also offers Slide" +
                if (BuildConfig.PLAY) "." else ", the iPhone way.",
            Use.MIRRORED,
        ) { googleSettings() },
        Item(
            "Quick responses", "Replies sent when you decline with a text",
            "Set in this app: Quick responses. Google Phone keeps its list private, so edit both if you use both.",
            Use.MIRRORED,
        ) { Intent(TelecomManager.ACTION_SHOW_RESPOND_VIA_SMS_SETTINGS) },
        Item(
            "Assisted dialing", "Adds the home country code when you travel",
            "Set in this app: Assisted dialing. Numbers dialled here get your country code while roaming.",
            Use.MIRRORED,
        ) { googleSettings() },
        Item(
            "Display options", "Theme, Sort by, Name format",
            "Set in this app: App theme, and Sort by and Name format for Contacts.",
            Use.MIRRORED,
        ) { googleSettings() },
        Item(
            "Sounds and vibration", "Ringtone, Vibrate for calls, Keypad tones",
            "Ringtone and vibration play as usual. This app's keypad plays tones only when Keypad tones is on.",
            Use.EVERY_CALL,
        ) { googleSettings() },
        Item(
            "Calling accounts", "SIM, call forwarding, call waiting, Wi-Fi calling",
            "Calls from this app's keypad go through Android, which uses these accounts.",
            Use.EVERY_CALL,
        ) { Intent(TelecomManager.ACTION_CHANGE_PHONE_ACCOUNTS) },
        Item(
            "Voicemail", "Notifications, visual voicemail, voicemail number",
            "Hold 1 on this app's keypad to call voicemail.",
            Use.EVERY_CALL,
        ) { Intent(TelephonyManager.ACTION_CONFIGURE_VOICEMAIL) },
        Item(
            "Caller ID announcement", "Read the caller's name out loud",
            "Google Phone still reads the name while your call screen shows.",
            Use.EVERY_CALL,
        ) { googleSettings() },
        Item(
            "Flip to Shh", "Silence a call by turning the phone face down",
            "Still silences the ring.",
            Use.EVERY_CALL,
        ) { googleSettings() },
        Item(
            "Call recording", "Record calls, where Google offers it",
            "Runs in Google Phone's in-call screen after you answer.",
            Use.EVERY_CALL,
        ) { googleSettings() },
        Item(
            "Accessibility", "TTY mode, real-time text, hearing aids",
            "Applies to every call, including calls from this app's keypad.",
            Use.EVERY_CALL,
        ) { Intent(TelecomManager.ACTION_SHOW_CALL_ACCESSIBILITY_SETTINGS) },
        Item(
            "Nearby places", "Search for places near you",
            "Only in Google Phone's own search.",
            Use.GOOGLE_ONLY,
        ) { googleSettings() },
    )

    fun open(ctx: Context, item: Item) {
        val tries = listOfNotNull(
            item.intent(ctx),
            googleSettings(),
            ctx.packageManager.getLaunchIntentForPackage(CallNotificationParser.GOOGLE_DIALER),
            Intent(Settings.ACTION_SETTINGS),
        )
        for (i in tries) {
            try {
                ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                if (i.action == TelecomManager.ACTION_SHOW_CALL_SETTINGS || i.action == Intent.ACTION_MAIN) {
                    Toast.makeText(ctx, "In Google Phone settings, tap \"${item.title}\"", Toast.LENGTH_LONG).show()
                }
                return
            } catch (_: ActivityNotFoundException) {
            } catch (_: SecurityException) {
            }
        }
        Toast.makeText(ctx, "Open Google Phone, then Settings, then ${item.title}", Toast.LENGTH_LONG).show()
    }
}

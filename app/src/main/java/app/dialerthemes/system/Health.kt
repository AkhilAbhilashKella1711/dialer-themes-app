package app.dialerthemes.system

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.telecom.TelecomManager
import androidx.core.app.NotificationManagerCompat
import app.dialerthemes.BuildConfig
import app.dialerthemes.call.CallButtonsService
import app.dialerthemes.call.CallNotificationListener
import app.dialerthemes.call.CallNotificationParser
import app.dialerthemes.data.ContactsRepo

/** The checks that keep the styled call screen working, including after a restart. */
object Health {

    /** POST_NOTIFICATIONS only exists from Android 13; on Android 12 it can never be granted. */
    val RUNTIME_PERMISSIONS: Array<String> = buildList {
        add(Manifest.permission.CALL_PHONE)
        add(Manifest.permission.READ_CONTACTS)
        // The Play build has no call log: Play allows it only for the default phone app.
        if (!BuildConfig.PLAY) add(Manifest.permission.READ_CALL_LOG)
        add(Manifest.permission.READ_PHONE_STATE)
        add(Manifest.permission.ANSWER_PHONE_CALLS)
        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
    }.toTypedArray()

    enum class Fix { PERMISSIONS, SETTINGS_INTENT }

    data class Check(
        val id: String,
        val title: String,
        val okText: String,
        val problemTitle: String,
        val ok: Boolean,
        val fix: Fix,
        val intent: Intent?,
        /** Extra that makes calls better but is not needed: never counted as a step left or alerted. */
        val optional: Boolean = false,
    ) {
        /** Off and needed: counted in the keypad reminder and the restart alert. */
        val needed: Boolean get() = !ok && !optional
    }

    fun checks(ctx: Context): List<Check> {
        val pkg = ctx.packageName
        val defaultDialer = runCatching { ctx.getSystemService(TelecomManager::class.java)?.defaultDialerPackage }.getOrNull()
        val googleIsDefault = defaultDialer == CallNotificationParser.GOOGLE_DIALER
        val listener = NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(pkg)
        val overlay = Settings.canDrawOverlays(ctx)
        val buttons = CallButtonsService.isOn(ctx)
        val battery = ctx.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(pkg) == true
        val perms = RUNTIME_PERMISSIONS.all { ContactsRepo.has(ctx, it) }

        return listOfNotNull(
            Check(
                "google", "Google Phone handles calls",
                if (googleIsDefault) "Google Phone is your phone app" else "Your phone app is ${defaultDialer ?: "unknown"}",
                "Google Phone is not your phone app",
                googleIsDefault, Fix.SETTINGS_INTENT,
                Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS),
            ),
            Check(
                "listener", "Read Google Phone's call alerts",
                "Allowed: caller name, spam label, photo, Answer and Decline",
                "Notification access is off",
                listener, Fix.SETTINGS_INTENT,
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                    .putExtra(
                        Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                        ComponentName(ctx, CallNotificationListener::class.java).flattenToString(),
                    ),
            ),
            Check(
                "overlay", "Show over Google's call screen",
                "Allowed to display over other apps",
                "Display over other apps is off",
                overlay, Fix.SETTINGS_INTENT,
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$pkg")),
            ),
            Check(
                "buttons", "Call buttons",
                "On: mute, speaker, keypad, hold and record work from the styled screen",
                "Optional, off: some call buttons open Google's screen instead",
                buttons, Fix.SETTINGS_INTENT,
                CallButtonsService.settingsIntents(ctx).first(),
                optional = true,
            ),
            Check(
                "battery", "Battery",
                "Unrestricted, so battery saver cannot stop it",
                "Battery saver is limiting the app",
                battery, Fix.SETTINGS_INTENT,
                batteryIntent(pkg),
            ),
            Check(
                "perms", if (BuildConfig.PLAY) "Phone and contacts" else "Phone, contacts and call log",
                "Allowed",
                "Phone or contacts permission is missing",
                perms, Fix.PERMISSIONS, null,
            ),
        )
    }

    fun appDetails(ctx: Context) =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))
}

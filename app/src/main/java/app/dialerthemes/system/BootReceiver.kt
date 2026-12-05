package app.dialerthemes.system

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.service.notification.NotificationListenerService
import app.dialerthemes.call.CallNotificationListener
import app.dialerthemes.data.Prefs

/**
 * After a restart (or an app update), ask Android to bind the call alert reader again and run
 * the setup checks. If a needed check fails, post one alert so the user can fix it (optional ones never alert, and none once the
 * keypad's reminder was closed).
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        Prefs.init(context)
        runCatching {
            NotificationListenerService.requestRebind(ComponentName(context, CallNotificationListener::class.java))
        }
        val checks = Health.checks(context)
        val firstProblem = checks.firstOrNull { it.needed }
        Prefs.update { it.copy(lastHealthCheck = System.currentTimeMillis(), lastHealthOk = firstProblem == null) }
        // Closing the keypad's reminder turns this alert off too; Settings, Stay ready still shows the problem.
        if (firstProblem != null && !Prefs.state.value.setupBannerHidden) Notifier.healthAlert(context, firstProblem)
    }
}

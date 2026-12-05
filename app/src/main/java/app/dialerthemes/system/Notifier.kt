package app.dialerthemes.system

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import app.dialerthemes.MainActivity
import app.dialerthemes.data.ContactsRepo

object Notifier {
    private const val CH_SETUP = "setup"
    private const val CH_REMIND = "remind"

    fun createChannels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(NotificationChannel(CH_SETUP, "Setup problems", NotificationManager.IMPORTANCE_HIGH))
        nm.createNotificationChannel(NotificationChannel(CH_REMIND, "Call back reminders", NotificationManager.IMPORTANCE_DEFAULT))
    }

    private fun canPost(ctx: Context): Boolean =
        if (Build.VERSION.SDK_INT >= 33) ContactsRepo.has(ctx, Manifest.permission.POST_NOTIFICATIONS)
        else ctx.getSystemService(NotificationManager::class.java)?.areNotificationsEnabled() == true

    fun healthAlert(ctx: Context, check: Health.Check) {
        if (!canPost(ctx)) return
        val open = PendingIntent.getActivity(
            ctx, 1,
            Intent(ctx, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN, MainActivity.OPEN_STAY_READY)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = Notification.Builder(ctx, CH_SETUP)
            .setSmallIcon(android.R.drawable.stat_sys_warning)
            .setContentTitle(check.problemTitle)
            .setContentText("Calls might open in Google's plain screen. Tap to fix.")
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        ctx.getSystemService(NotificationManager::class.java)?.notify(1, n)
    }

    /** Removes the setup alert if it is still showing. */
    fun clearHealthAlert(ctx: Context) {
        ctx.getSystemService(NotificationManager::class.java)?.cancel(1)
    }

    fun callBackReminder(ctx: Context, name: String, number: String?) {
        if (!canPost(ctx)) return
        val intent = Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (number != null) intent.action = Intent.ACTION_DIAL
        if (number != null) intent.data = Uri.parse("tel:" + Uri.encode(number))
        val pi = PendingIntent.getActivity(ctx, 2, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = Notification.Builder(ctx, CH_REMIND)
            .setSmallIcon(android.R.drawable.sym_action_call)
            .setContentTitle("Call back $name")
            .setContentText(number ?: "You asked to be reminded")
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        ctx.getSystemService(NotificationManager::class.java)?.notify((number ?: name).hashCode(), n)
    }
}

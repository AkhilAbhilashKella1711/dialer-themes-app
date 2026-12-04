package app.dialerthemes.call

import android.Manifest
import android.annotation.SuppressLint
import android.app.ActivityOptions
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.telecom.TelecomManager
import app.dialerthemes.data.CallBus
import app.dialerthemes.data.ContactsRepo
import app.dialerthemes.data.IncomingCall

/**
 * Every action presses Google Phone's own button first, so Google Phone stays in charge of the
 * call. Android's Telecom answer and end calls are only a fallback.
 */
object CallActions {

    fun answer(ctx: Context, call: IncomingCall) {
        if (!call.isSample) {
            val sent = call.answer?.let { fire(ctx, it) } ?: false
            if (!sent) telecomAnswer(ctx)
        }
        done()
    }

    fun decline(ctx: Context, call: IncomingCall) {
        if (!call.isSample) {
            val sent = call.decline?.let { fire(ctx, it) } ?: false
            if (!sent) telecomEnd(ctx)
        }
        done()
    }

    /** Decline, then open the messages app with the quick response filled in. */
    fun message(ctx: Context, call: IncomingCall, text: String) {
        decline(ctx, call)
        val number = call.number ?: return
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(number)))
            .putExtra("sms_body", text)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { ctx.startActivity(intent) }
    }

    /** Decline and post a "Call back" reminder in one hour. */
    fun remind(ctx: Context, call: IncomingCall, minutes: Int = 60) {
        decline(ctx, call)
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        val intent = Intent(ctx, ReminderReceiver::class.java)
            .putExtra(ReminderReceiver.EXTRA_NAME, call.name)
            .putExtra(ReminderReceiver.EXTRA_NUMBER, call.number)
        val pi = PendingIntent.getBroadcast(
            ctx, (call.number ?: call.name).hashCode(), intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        am.set(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + minutes * 60_000L, pi)
    }

    /** Google Phone's extra buttons, for example "Screen call". */
    fun extra(ctx: Context, call: IncomingCall, pi: PendingIntent) {
        if (!call.isSample) fire(ctx, pi)
        done()
    }

    /** Hide the styled screen for this call and show Google Phone's own screen. */
    fun showGoogleScreen(call: IncomingCall) {
        OverlayController.dismissFor(call.key)
        done()
    }

    private fun done() {
        CallBus.current.value = null
        OverlayController.hide()
    }

    private fun fire(ctx: Context, pi: PendingIntent): Boolean = try {
        val opts = if (Build.VERSION.SDK_INT >= 34) {
            ActivityOptions.makeBasic()
                .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                .toBundle()
        } else null
        pi.send(ctx, 0, null, null, null, null, opts)
        true
    } catch (e: PendingIntent.CanceledException) {
        false
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun telecomAnswer(ctx: Context) {
        if (!ContactsRepo.has(ctx, Manifest.permission.ANSWER_PHONE_CALLS)) return
        runCatching { ctx.getSystemService(TelecomManager::class.java)?.acceptRingingCall() }
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun telecomEnd(ctx: Context) {
        if (!ContactsRepo.has(ctx, Manifest.permission.ANSWER_PHONE_CALLS)) return
        runCatching { ctx.getSystemService(TelecomManager::class.java)?.endCall() }
    }
}

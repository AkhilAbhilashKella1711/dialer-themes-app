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
import app.dialerthemes.data.ActiveCall
import app.dialerthemes.data.CallBus
import app.dialerthemes.data.CallButton
import app.dialerthemes.data.Prefs
import app.dialerthemes.data.ContactsRepo
import app.dialerthemes.data.IncomingCall
import app.dialerthemes.ui.incoming.Control

/**
 * Every action presses Google Phone's own button first, so Google Phone stays in charge of the
 * call. Android's Telecom answer and end calls are only a fallback.
 */
object CallActions {

    fun answer(ctx: Context, call: IncomingCall) {
        if (!call.isSample) {
            CallRecorder.answeredHere()
            val sent = call.answer?.let { fire(ctx, it) } ?: false
            if (!sent) telecomAnswer(ctx)
            // Go straight to the styled in-call screen, so Google's own screen does not show in between.
            if (OverlayController.canCoverCalls(ctx)) {
                OverlayController.coverTopAfterAnswer()
                OverlayController.showPlaceholder(
                    ctx,
                    ActiveCall(
                        key = call.key, name = call.name, number = call.number, photo = call.photo, isSpam = call.isSpam,
                        status = null, connectedAt = System.currentTimeMillis(), hangUp = null, open = null,
                        buttons = emptyList(), sourcePackage = call.sourcePackage, provisional = true,
                    ),
                )
            }
        }
        done()
        // The test call carries on to the in-call screen, as a real call does once Google Phone connects it.
        if (call.isSample && Prefs.state.value.inCallEnabled) {
            CallBus.active.value = CallBus.sampleActive(call.photo)
            CallBus.compact.value = false
            OverlayController.show(ctx)
            OverlayController.endSampleLater()
        }
    }

    /** End the call in progress with Google Phone's own Hang up button. */
    fun hangUp(ctx: Context, call: ActiveCall) {
        if (!call.isSample) {
            val sent = call.hangUp?.let { fire(ctx, it) } ?: false
            if (!sent) telecomEnd(ctx)
        }
        // "Call ended" stays up until Google Phone's call screen closes behind it.
        OverlayController.callEnded(ctx)
    }

    /** One of Google Phone's in-call buttons, for example Speaker or Mute. */
    fun press(ctx: Context, call: ActiveCall, button: CallButton) {
        if (!call.isSample) button.intent?.let { fire(ctx, it) }
    }

    /**
     * A control on the styled in-call screen. With Call buttons on, it presses Google Phone's own
     * button behind the styled screen. Otherwise it uses the same button on Google's call alert,
     * and when there is none, it shows Google Phone's screen with the styled one shrunk to a bar.
     * [done] gets whether the button was pressed.
     */
    fun control(ctx: Context, call: ActiveCall, c: Control, done: (Boolean) -> Unit) {
        if (call.isSample) return done(true)
        val alertButton = c.buttonIn(call)
        val fallback = {
            if (alertButton != null) {
                press(ctx, call, alertButton)
                done(true)
            } else {
                showGoogleControls(ctx, call)
                done(false)
            }
        }
        if (CallButtonsService.connected.value) {
            CallButtonsService.press(c, { openScreen(ctx, call) }) { ok ->
                if (!ok) return@press fallback()
                // Add call opens Google Phone's number picker, so the styled screen steps aside as the bar.
                if (c == Control.ADD) OverlayController.setCompact(ctx, true)
                done(true)
            }
        } else {
            fallback()
        }
    }

    /** The styled keypad opened or closed: Google Phone's keypad follows it behind the styled screen. */
    fun keypad(ctx: Context, call: ActiveCall, open: Boolean) {
        if (call.isSample) return
        if (open) CallButtonsService.openKeypad { openScreen(ctx, call) } else CallButtonsService.closeKeypad()
    }

    /** A key on the styled keypad: Google Phone's own key is pressed, so it sends the tone. */
    fun digit(ctx: Context, call: ActiveCall, d: Char) {
        if (!call.isSample) CallButtonsService.digit(d) { openScreen(ctx, call) }
    }

    /** Brings Google Phone's call screen up behind the styled screen, which stays full size on top. */
    private fun openScreen(ctx: Context, call: ActiveCall) {
        call.open?.let { fire(ctx, it) }
    }

    /** Shrink the styled screen to the small bar and bring Google Phone's in-call screen to the front. */
    fun showGoogleControls(ctx: Context, call: ActiveCall) {
        if (!call.isSample) call.open?.let { fire(ctx, it) }
        OverlayController.setCompact(ctx, true)
    }

    fun decline(ctx: Context, call: IncomingCall) {
        if (!call.isSample) {
            CallRecorder.declinedHere()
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
        if (call.provisional) OverlayController.ringDismissed = true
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

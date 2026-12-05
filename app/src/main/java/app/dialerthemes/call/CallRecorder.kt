package app.dialerthemes.call

import android.content.Context
import android.provider.CallLog
import android.telephony.TelephonyManager
import app.dialerthemes.BuildConfig
import app.dialerthemes.data.ActiveCall
import app.dialerthemes.data.CallHistory
import app.dialerthemes.data.CallerNames
import app.dialerthemes.data.ContactsRepo

/**
 * Play build only: writes each call to the app's own list ([CallHistory]), from Android's phone
 * state (ringing, in a call, no call) and the names and numbers in Google Phone's call alerts.
 * Called on the main thread.
 *
 * Limits: calls from before the app was installed, or while Android had it stopped, are not in
 * the list. A call declined from Google Phone's own alert counts as missed. With call waiting,
 * call lengths are approximate.
 */
internal object CallRecorder {

    private class Call(
        val incoming: Boolean,
        val startedAt: Long,
        var number: String? = null,
        var name: String? = null,
        var connectedAt: Long? = null,
        var declined: Boolean = false,
        /** For a waiting call: when it stopped ringing. */
        var stoppedRingingAt: Long? = null,
    )

    /** The call ringing or in progress. */
    private var call: Call? = null

    /** A second call that rang while [call] was going (call waiting). */
    private var waiting: Call? = null

    /** The number last placed from this app's keypad, and when. */
    private var placed: Pair<String, Long>? = null

    private var lastState = TelephonyManager.CALL_STATE_IDLE

    /** The first phone state after the listener starts is today's state, not a change. */
    private var fresh = true

    private val on get() = BuildConfig.PLAY

    fun listenerStarted() {
        fresh = true
    }

    fun placedHere(number: String) {
        if (on) placed = number to System.currentTimeMillis()
    }

    /** Declined (or declined with a message or a reminder) on this app's ringing screen. */
    fun declinedHere() {
        if (!on) return
        ringingCall()?.declined = true
    }

    /** Answered on this app's ringing screen. */
    fun answeredHere() {
        if (!on) return
        ringingCall()?.let { if (it.connectedAt == null) it.connectedAt = System.currentTimeMillis() }
    }

    private fun ringingCall(): Call? = when {
        waiting != null && waiting!!.connectedAt == null && waiting!!.stoppedRingingAt == null -> waiting
        call?.incoming == true && call!!.connectedAt == null -> call
        else -> null
    }

    fun onState(ctx: Context, state: Int, phoneNumber: String?) {
        if (!on) return
        val now = System.currentTimeMillis()
        val number = phoneNumber?.takeIf { it.isNotBlank() }
        if (fresh) {
            fresh = false
            lastState = state
            // A call already in progress when the listener started is unknown, so it is left out.
            if (state != TelephonyManager.CALL_STATE_RINGING) return
        }
        when (state) {
            TelephonyManager.CALL_STATE_RINGING -> {
                val c = call
                if (c == null) call = Call(incoming = true, startedAt = now, number = number)
                else if (waiting == null && lastState == TelephonyManager.CALL_STATE_OFFHOOK) {
                    waiting = Call(incoming = true, startedAt = now, number = number)
                }
            }
            TelephonyManager.CALL_STATE_OFFHOOK -> {
                val c = call
                val w = waiting
                when {
                    c == null -> call = Call(incoming = false, startedAt = now, number = number ?: takePlaced(now))
                    // The waiting call stopped ringing; its alert shows next whether it was answered.
                    w != null && w.stoppedRingingAt == null -> w.stoppedRingingAt = now
                    c.incoming && c.connectedAt == null -> c.connectedAt = now
                }
            }
            TelephonyManager.CALL_STATE_IDLE -> {
                val done = listOfNotNull(call, waiting)
                call = null
                waiting = null
                if (done.isNotEmpty()) Thread { done.forEach { finish(ctx, it, now) } }.start()
            }
        }
        lastState = state
    }

    /** Google Phone's ringing alert: who is calling. */
    fun onRingingAlert(name: String, number: String?) {
        if (!on) return
        val c = ringingCall() ?: return
        if (c.number == null && number != null) c.number = number
        if (CallerNames.isRealName(name)) c.name = name
    }

    /** Google Phone's call-in-progress alert. */
    fun onOngoingAlert(active: ActiveCall) {
        if (!on) return
        val w = waiting
        if (w != null && w.connectedAt == null && w.stoppedRingingAt != null && same(w, active)) {
            // The waiting call's alert is now the call in progress, so it was answered.
            w.connectedAt = w.stoppedRingingAt
            return
        }
        val c = call ?: return
        // A call placed from another app, or one whose ringing alert named no one: the alert names the number or contact.
        if (w == null && c.number == null && c.name == null) {
            c.number = active.number
            if (CallerNames.isRealName(active.name)) c.name = active.name
        }
        // A placed call connects when the other side answers; the alert's timer starts then.
        if (!c.incoming && c.connectedAt == null && active.connectedAt != null && (w == null || same(c, active))) {
            c.connectedAt = active.connectedAt
        }
    }

    private fun same(c: Call, active: ActiveCall): Boolean {
        val n = c.number
        val an = active.number
        if (n != null && an != null) return ContactsRepo.sameNumber(n, an)
        return c.name != null && c.name == active.name
    }

    private fun takePlaced(now: Long): String? {
        val p = placed ?: return null
        placed = null
        return p.first.takeIf { now - p.second < 15_000 }
    }

    private fun finish(ctx: Context, c: Call, end: Long) {
        val type = when {
            !c.incoming -> CallLog.Calls.OUTGOING_TYPE
            c.connectedAt != null -> CallLog.Calls.INCOMING_TYPE
            c.declined -> CallLog.Calls.REJECTED_TYPE
            else -> CallLog.Calls.MISSED_TYPE
        }
        val seconds = c.connectedAt?.let { ((end - it) / 1000).coerceAtLeast(0) } ?: 0
        val number = c.number ?: c.name?.let { numberForName(ctx, it) }
        CallHistory.add(ctx, c.name, number.orEmpty(), type, c.startedAt, seconds)
    }

    /**
     * Google Phone's alert can show only a saved contact's name. The number is then the contact's
     * only number, or the number Google caller ID last showed with that name; otherwise none.
     */
    private fun numberForName(ctx: Context, name: String): String? {
        val contacts = ContactsRepo.allContacts(ctx, name, limit = 50)
            .filter { it.name.equals(name, ignoreCase = true) }
            .distinctBy { it.number.filter(Char::isDigit).takeLast(10) }
        if (contacts.size == 1) return contacts[0].number
        if (contacts.size > 1) return null
        val known = CallerNames.all(ctx).filter { it.second.name.equals(name, ignoreCase = true) }
        return known.singleOrNull()?.let { it.second.number ?: it.first }
    }
}

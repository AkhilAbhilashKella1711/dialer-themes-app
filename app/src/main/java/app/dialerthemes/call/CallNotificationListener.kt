package app.dialerthemes.call

import android.Manifest
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.telecom.TelecomManager
import android.telephony.PhoneStateListener
import android.telephony.TelephonyManager
import app.dialerthemes.data.ActiveCall
import app.dialerthemes.data.CallBus
import app.dialerthemes.data.CallerNames
import app.dialerthemes.data.CallerPhotos
import app.dialerthemes.data.ContactsRepo
import app.dialerthemes.data.IncomingCall
import app.dialerthemes.data.Prefs
import app.dialerthemes.ui.dialer.formatNumber

/**
 * Android binds this service itself once the user grants notification access, and binds it
 * again after every restart. It does not need to run in the background on its own.
 */
class CallNotificationListener : NotificationListenerService() {

    @Suppress("DEPRECATION")
    private var callState: PhoneStateListener? = null

    /** The number ringing now, from Android's phone state; null when no call is ringing. */
    private var ringNumber: String? = null

    /** Android's last phone state (TelephonyManager.CALL_STATE_*), or -1 before the first one. */
    private var phoneState = -1

    /** The last ringing call whose name Google Phone showed, kept until the call log has its number. */
    private data class Ring(val name: String, val spam: Boolean, val number: String?, val at: Long)
    private var lastRing: Ring? = null

    /** The call alert whose photo was last kept, so each call's photo is written once. */
    @Volatile private var photoSavedFor: String? = null

    override fun onListenerConnected() {
        Prefs.init(this)
        registerCallState()
        OverlayController.warmUp(this)
        runCatching { activeNotifications }.getOrNull()?.forEach { handlePosted(it) }
    }

    override fun onListenerDisconnected() {
        unregisterCallState()
        phoneState = -1
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) = handlePosted(sbn)

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        val cur = CallBus.current.value
        if (cur != null && !cur.isSample && cur.key == sbn.key) close()
        val active = CallBus.active.value
        // A phone app can drop its call alert while a call is still going, for example when a
        // second, waiting call ends. The styled screen then stays until Android reports no calls.
        if (active != null && !active.isSample && active.key == sbn.key && phoneState != TelephonyManager.CALL_STATE_OFFHOOK) closeActive()
    }

    private fun handlePosted(sbn: StatusBarNotification) {
        if (sbn.packageName == packageName) return
        if (!CallNotificationParser.isDialerPackage(this, sbn.packageName)) return
        CallNotificationParser.callerOf(sbn)?.let { (name, number) ->
            // Any Google Phone call alert (ringing, ongoing) that names a number: remember the name.
            CallerNames.put(this, number, name, name.contains("spam", ignoreCase = true))
        }
        // Keep the caller's photo once per call, so Recents, Contacts and the keypad can show it.
        // Decoded off the main thread, so the styled screen is not held up.
        if (sbn.key != photoSavedFor) {
            Thread {
                val (number, photo) = CallNotificationParser.photoOf(this, sbn) ?: return@Thread
                photoSavedFor = sbn.key
                CallerPhotos.put(this, number, photo)
            }.start()
        }
        val cur = CallBus.current.value
        val call = CallNotificationParser.parse(this, sbn)
        if (call == null) {
            // Not ringing: answered, being screened, a call you placed, or not a call at all.
            if (cur != null && !cur.isSample && cur.key == sbn.key) close()
            val active = CallNotificationParser.parseOngoing(this, sbn)
            active?.let(CallRecorder::onOngoingAlert)
            if (active != null) showActive(active)
            else if (CallBus.active.value?.key == sbn.key) closeActive()
            return
        }
        if (CallerNames.isRealName(call.name) && lastRing?.name != call.name) {
            lastRing = Ring(call.name, call.isSpam, call.number, System.currentTimeMillis())
            CallerNames.put(this, call.number, call.name, call.isSpam)
        }
        Log.i(TAG, "ringing call alert from ${sbn.packageName}")
        CallRecorder.onRingingAlert(call.name, call.number)
        if (!Prefs.state.value.layerEnabled) return
        if (OverlayController.isDismissed(call.key) || OverlayController.ringDismissed) return
        CallBus.current.value = call
        OverlayController.show(this)
    }

    private fun close() {
        CallBus.current.value = null
        OverlayController.hide()
    }

    private fun showActive(call: ActiveCall) {
        val s = Prefs.state.value
        if (!s.layerEnabled || !s.inCallEnabled) return
        val prev = CallBus.active.value
        // Updates to a call that has ended (for example "Call ended" from the phone app) are not shown again.
        if (prev != null && prev.ended && prev.key == call.key) return
        // A new call starts on the full screen; updates to the same call keep the current size.
        if (prev == null || prev.key != call.key) {
            CallBus.compact.value = false
            CallButtonsService.reset()
            OverlayController.cancelEnd()
        }
        CallBus.active.value = call
        OverlayController.show(this)
    }

    /** The call ended: the styled screen shows "Call ended" until the phone app's call screen closes. */
    private fun closeActive() {
        OverlayController.callEnded(this)
    }

    /**
     * Android's phone state comes before the phone app's call alert, so the styled screen can go up
     * first and the phone app's own screen never shows. It also gives the ringing number.
     */
    @Suppress("DEPRECATION")
    private fun registerCallState() {
        if (callState != null || !ContactsRepo.has(this, Manifest.permission.READ_PHONE_STATE)) return
        val tm = getSystemService(TelephonyManager::class.java) ?: return
        val listener = object : PhoneStateListener(mainExecutor) {
            @Deprecated("Deprecated in Java")
            override fun onCallStateChanged(state: Int, phoneNumber: String?) {
                onPhoneState(state, phoneNumber)
            }
        }
        CallRecorder.listenerStarted()
        runCatching {
            tm.listen(listener, PhoneStateListener.LISTEN_CALL_STATE)
            callState = listener
        }
    }

    private fun onPhoneState(state: Int, phoneNumber: String?) {
        Log.i(TAG, "phone state $state")
        phoneState = state
        CallRecorder.onState(this, state, phoneNumber)
        when (state) {
            TelephonyManager.CALL_STATE_RINGING -> {
                ringNumber = phoneNumber.orEmpty()
                OverlayController.placedHere = false
                earlyRing(phoneNumber.orEmpty())
            }
            TelephonyManager.CALL_STATE_OFFHOOK -> {
                val ringing = CallBus.current.value?.takeIf { !it.isSample }
                if (ringing != null) close()
                coverCallScreen(ringing)
                OverlayController.ringDismissed = false
            }
            TelephonyManager.CALL_STATE_IDLE -> {
                val cur = CallBus.current.value
                if (cur != null && !cur.isSample) close()
                val active = CallBus.active.value
                if (active != null && !active.isSample) closeActive()
                ringNumber = null
                OverlayController.ringDismissed = false
                linkNameToCallLog()
            }
        }
    }

    /**
     * The styled ringing screen, from the number alone, until Google Phone's call alert arrives with
     * its own name, spam label and buttons. Answer and Decline use Android's own answer and end call
     * until then, so it needs that permission. Without the call log permission (always so in the Play
     * build) Android gives no number, and the screen says "Incoming call" until the alert names the caller.
     */
    private fun earlyRing(number: String) {
        if (!Prefs.state.value.layerEnabled || !OverlayController.canShow(this)) return
        if (CallBus.current.value != null || CallBus.active.value != null) return
        if (!ContactsRepo.has(this, Manifest.permission.ANSWER_PHONE_CALLS)) return
        // Without a number each ring gets its own key, so closing one does not hide the next.
        val key = "ringing:" + number.ifBlank { "unknown-" + System.currentTimeMillis() }
        if (OverlayController.isDismissed(key)) return
        val contact = ContactsRepo.lookupContact(this, number)
        val known = if (contact == null) CallerNames.get(this, number) else null
        val name = contact?.name?.takeIf { it.isNotBlank() } ?: known?.name
            ?: number.takeIf { it.isNotBlank() }?.let(::formatNumber)
            ?: if (ContactsRepo.has(this, Manifest.permission.READ_CALL_LOG)) "Private number" else "Incoming call"
        val dialer = runCatching { getSystemService(TelecomManager::class.java)?.defaultDialerPackage }.getOrNull().orEmpty()
        OverlayController.showEarlyRing(
            this,
            IncomingCall(
                key = key, name = name, detail = null, number = number.ifBlank { null }, photo = null,
                isSpam = known?.spam == true, verification = null, answer = null, decline = null,
                extraActions = emptyList(), sourcePackage = dialer, provisional = true,
            ),
        )
        if (number.isBlank()) return
        Thread {
            val photo = ContactsRepo.photoForNumber(this, number) ?: CallerPhotos.get(this, number) ?: return@Thread
            main.post {
                val c = CallBus.current.value
                if (c != null && c.key == key && c.photo == null) CallBus.current.value = c.copy(photo = photo)
            }
        }.start()
    }

    /**
     * A call was answered from Google Phone's own alert, or placed from another app: cover Google's
     * call screen at once, until its call alert fills in the timer and buttons.
     */
    private fun coverCallScreen(ringing: IncomingCall?) {
        if (CallBus.active.value != null || !OverlayController.canCoverCalls(this)) return
        if (ringNumber != null) OverlayController.coverTopAfterAnswer()
        val number = ringing?.number ?: ringNumber?.takeIf { it.isNotBlank() }
        val known = number?.let { n -> ContactsRepo.lookupContact(this, n)?.name?.takeIf { it.isNotBlank() } ?: CallerNames.get(this, n)?.name }
        OverlayController.showPlaceholder(
            this,
            ActiveCall(
                key = "offhook:${number.orEmpty()}",
                name = ringing?.name ?: known ?: number?.let(::formatNumber) ?: "",
                number = number, photo = ringing?.photo, isSpam = ringing?.isSpam == true, status = null,
                // A ringing call that went off hook was answered; otherwise this is a call being placed.
                connectedAt = if (ringNumber != null) System.currentTimeMillis() else null,
                hangUp = null, open = null, buttons = emptyList(),
                sourcePackage = ringing?.sourcePackage.orEmpty(), provisional = true,
            ),
        )
    }

    /**
     * Google Phone's alert may not include the caller's number. Once the call ends, Android writes
     * the call log entry; its number is paired with the name Google Phone showed while ringing.
     */
    private fun linkNameToCallLog() {
        val ring = lastRing ?: return
        lastRing = null
        if (ring.number != null) return
        main.postDelayed({
            val number = ContactsRepo.latestCallNumberSince(this, ring.at - 10_000) ?: return@postDelayed
            CallerNames.put(this, number, ring.name, ring.spam)
        }, 3_000)
    }

    @Suppress("DEPRECATION")
    private fun unregisterCallState() {
        val cb = callState ?: return
        runCatching { getSystemService(TelephonyManager::class.java)?.listen(cb, PhoneStateListener.LISTEN_NONE) }
        callState = null
    }

    companion object {
        private const val TAG = "DialerThemes"
        val main = Handler(Looper.getMainLooper())
    }
}

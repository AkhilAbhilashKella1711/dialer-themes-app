package app.dialerthemes.call

import android.Manifest
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import app.dialerthemes.data.ActiveCall
import app.dialerthemes.data.CallBus
import app.dialerthemes.data.CallerNames
import app.dialerthemes.data.ContactsRepo
import app.dialerthemes.data.Prefs

/**
 * Android binds this service itself once the user grants notification access, and binds it
 * again after every restart. It does not need to run in the background on its own.
 */
class CallNotificationListener : NotificationListenerService() {

    private var telephonyCallback: TelephonyCallback? = null

    /** The last ringing call whose name Google Phone showed, kept until the call log has its number. */
    private data class Ring(val name: String, val spam: Boolean, val number: String?, val at: Long)
    private var lastRing: Ring? = null

    override fun onListenerConnected() {
        Prefs.init(this)
        registerCallState()
        runCatching { activeNotifications }.getOrNull()?.forEach { handlePosted(it) }
    }

    override fun onListenerDisconnected() {
        unregisterCallState()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) = handlePosted(sbn)

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        val cur = CallBus.current.value
        if (cur != null && !cur.isSample && cur.key == sbn.key) close()
        val active = CallBus.active.value
        if (active != null && !active.isSample && active.key == sbn.key) closeActive()
    }

    private fun handlePosted(sbn: StatusBarNotification) {
        if (sbn.packageName == packageName) return
        if (!CallNotificationParser.isDialerPackage(this, sbn.packageName)) return
        CallNotificationParser.callerOf(sbn)?.let { (name, number) ->
            // Any Google Phone call alert (ringing, ongoing) that names a number: remember the name.
            CallerNames.put(this, number, name, name.contains("spam", ignoreCase = true))
        }
        val cur = CallBus.current.value
        val call = CallNotificationParser.parse(this, sbn)
        if (call == null) {
            // Not ringing: answered, being screened, a call you placed, or not a call at all.
            if (cur != null && !cur.isSample && cur.key == sbn.key) close()
            val active = CallNotificationParser.parseOngoing(this, sbn)
            if (active != null) showActive(active)
            else if (CallBus.active.value?.key == sbn.key) closeActive()
            return
        }
        if (CallerNames.isRealName(call.name) && lastRing?.name != call.name) {
            lastRing = Ring(call.name, call.isSpam, call.number, System.currentTimeMillis())
            CallerNames.put(this, call.number, call.name, call.isSpam)
        }
        if (!Prefs.state.value.layerEnabled) return
        if (OverlayController.isDismissed(call.key)) return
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
        // A new call starts on the full screen; updates to the same call keep the current size.
        if (prev == null || prev.key != call.key) {
            CallBus.compact.value = false
            CallButtonsService.reset()
        }
        CallBus.active.value = call
        OverlayController.show(this)
    }

    private fun closeActive() {
        CallBus.active.value = null
        CallBus.compact.value = false
        CallButtonsService.reset()
        OverlayController.hide()
    }

    private fun registerCallState() {
        if (telephonyCallback != null || !ContactsRepo.has(this, Manifest.permission.READ_PHONE_STATE)) return
        val tm = getSystemService(TelephonyManager::class.java) ?: return
        val cb = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
            override fun onCallStateChanged(state: Int) {
                if (state != TelephonyManager.CALL_STATE_RINGING) {
                    val cur = CallBus.current.value
                    if (cur != null && !cur.isSample) close()
                }
                if (state == TelephonyManager.CALL_STATE_IDLE) {
                    val active = CallBus.active.value
                    if (active != null && !active.isSample) closeActive()
                    linkNameToCallLog()
                }
            }
        }
        runCatching {
            tm.registerTelephonyCallback(mainExecutor, cb)
            telephonyCallback = cb
        }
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

    private fun unregisterCallState() {
        val cb = telephonyCallback ?: return
        runCatching { getSystemService(TelephonyManager::class.java)?.unregisterTelephonyCallback(cb) }
        telephonyCallback = null
    }

    companion object {
        val main = Handler(Looper.getMainLooper())
    }
}

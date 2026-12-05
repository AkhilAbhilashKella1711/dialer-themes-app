package app.dialerthemes.call

import android.Manifest
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.Uri
import android.provider.CallLog
import android.provider.Settings
import android.telephony.PhoneNumberUtils
import android.telephony.TelephonyManager
import android.widget.Toast
import android.telecom.PhoneAccount
import android.telecom.TelecomManager
import app.dialerthemes.BuildConfig
import app.dialerthemes.data.ActiveCall
import app.dialerthemes.data.CallerNames
import app.dialerthemes.data.CallerPhotos
import app.dialerthemes.data.ContactsRepo
import app.dialerthemes.data.Prefs
import app.dialerthemes.ui.dialer.formatNumber

/**
 * Placing calls. The app never connects a call itself: it hands the number to Android, and
 * Google Phone (your phone app) places it and shows the in-call screen.
 */
object Dialing {

    fun place(ctx: Context, raw: String) {
        val number = assisted(ctx, raw.trim())
        if (number.isEmpty()) return
        val uri = Uri.fromParts("tel", number, null)
        if (ContactsRepo.has(ctx, Manifest.permission.CALL_PHONE)) {
            try {
                ctx.startActivity(Intent(Intent.ACTION_CALL, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                CallRecorder.placedHere(number)
                coverOutgoing(ctx, number)
                return
            } catch (_: ActivityNotFoundException) {
            } catch (_: SecurityException) {
            }
        }
        // Without the call permission, open Google Phone's keypad with the number filled in.
        val dial = Intent(Intent.ACTION_DIAL, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            ctx.startActivity(Intent(dial).setPackage(CallNotificationParser.GOOGLE_DIALER))
        } catch (_: ActivityNotFoundException) {
            runCatching { ctx.startActivity(dial) }
        }
    }

    /**
     * Puts the styled in-call screen up the moment you press Call, so Google Phone's own call
     * screen does not show first. Skipped for emergency numbers, codes with * or #, and when
     * Android has to ask which SIM to use, so Google's own screens for those stay visible.
     */
    @SuppressLint("MissingPermission") // READ_PHONE_STATE is checked just before the Telecom calls.
    private fun coverOutgoing(ctx: Context, number: String) {
        if (number.any { it == '*' || it == '#' }) return
        // After the call, this app comes back instead of the phone app's own screens.
        OverlayController.placedHere = true
        if (!OverlayController.canCoverCalls(ctx)) return
        val tm = ctx.getSystemService(TelephonyManager::class.java)
        if (runCatching { tm?.isEmergencyNumber(number) }.getOrDefault(true) != false) return
        // Without phone permission the app cannot tell whether Android will ask for a SIM, so it stays out of the way.
        if (!ContactsRepo.has(ctx, Manifest.permission.READ_PHONE_STATE)) return
        val asksForSim = runCatching {
            val telecom = ctx.getSystemService(TelecomManager::class.java)!!
            telecom.getDefaultOutgoingPhoneAccount(PhoneAccount.SCHEME_TEL) == null && telecom.callCapablePhoneAccounts.size > 1
        }.getOrDefault(true)
        if (asksForSim) return
        val contact = ContactsRepo.lookupContact(ctx, number)
        val known = CallerNames.get(ctx, number)
        OverlayController.showPlaceholder(
            ctx,
            ActiveCall(
                key = "placed:$number", name = contact?.name?.takeIf { it.isNotBlank() } ?: known?.name ?: formatNumber(number),
                number = number, photo = ContactsRepo.photoForNumber(ctx, number) ?: CallerPhotos.get(ctx, number), isSpam = known?.spam == true,
                status = null, connectedAt = null, hangUp = null, open = null, buttons = emptyList(),
                sourcePackage = "", provisional = true,
            ),
        )
    }

    fun voicemail(ctx: Context) {
        val uri = Uri.fromParts("voicemail", "", null)
        try {
            ctx.startActivity(Intent(Intent.ACTION_CALL, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
            Toast.makeText(ctx, "Set up voicemail in Google Phone settings", Toast.LENGTH_LONG).show()
        }
    }

    /** The last number you dialled, as Google Phone fills it in when you press Call on an empty keypad. */
    fun lastDialled(ctx: Context): String? {
        if (BuildConfig.PLAY) {
            return ContactsRepo.recents(ctx).firstOrNull { it.type == CallLog.Calls.OUTGOING_TYPE && it.number.isNotBlank() }?.number
        }
        if (!ContactsRepo.has(ctx, Manifest.permission.READ_CALL_LOG)) return null
        return runCatching { CallLog.Calls.getLastOutgoingCall(ctx) }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    /**
     * Mirrors Google Phone's Assisted dialing: while roaming abroad, a number written the way it is
     * written at home gets the home country code, so it still reaches the same phone.
     */
    fun assisted(ctx: Context, number: String): String {
        if (!Prefs.state.value.assistedDialing) return number
        if (number.startsWith("+") || number.startsWith("00") || number.any { it == '*' || it == '#' }) return number
        if (number.count(Char::isDigit) < 6) return number
        val tm = ctx.getSystemService(TelephonyManager::class.java) ?: return number
        val emergency = runCatching { tm.isEmergencyNumber(number) }.getOrDefault(true)
        if (emergency || !tm.isNetworkRoaming) return number
        val home = tm.simCountryIso?.uppercase().orEmpty()
        val here = tm.networkCountryIso?.uppercase().orEmpty()
        if (home.isEmpty() || here.isEmpty() || home == here) return number
        return PhoneNumberUtils.formatNumberToE164(number, home) ?: number
    }

    /** Android's "Dial pad tones" value, which Google Phone's Keypad tones switch controls. */
    fun keypadTonesOn(ctx: Context): Boolean =
        runCatching { Settings.System.getInt(ctx.contentResolver, Settings.System.DTMF_TONE_WHEN_DIALING, 1) == 1 }
            .getOrDefault(true)

    /** Android's "Touch vibration" value, which the keypad's vibration follows. */
    @Suppress("DEPRECATION")
    fun touchVibrationOn(ctx: Context): Boolean =
        runCatching { Settings.System.getInt(ctx.contentResolver, Settings.System.HAPTIC_FEEDBACK_ENABLED, 1) == 1 }
            .getOrDefault(true)

    class Tones(private val ctx: Context) {
        private var gen: ToneGenerator? = runCatching { ToneGenerator(AudioManager.STREAM_DTMF, 80) }.getOrNull()

        fun play(c: Char) {
            val g = gen ?: return
            val am = ctx.getSystemService(AudioManager::class.java) ?: return
            if (am.ringerMode != AudioManager.RINGER_MODE_NORMAL || !keypadTonesOn(ctx)) return
            val tone = when (c) {
                '0' -> ToneGenerator.TONE_DTMF_0; '1' -> ToneGenerator.TONE_DTMF_1; '2' -> ToneGenerator.TONE_DTMF_2
                '3' -> ToneGenerator.TONE_DTMF_3; '4' -> ToneGenerator.TONE_DTMF_4; '5' -> ToneGenerator.TONE_DTMF_5
                '6' -> ToneGenerator.TONE_DTMF_6; '7' -> ToneGenerator.TONE_DTMF_7; '8' -> ToneGenerator.TONE_DTMF_8
                '9' -> ToneGenerator.TONE_DTMF_9; '*' -> ToneGenerator.TONE_DTMF_S; '#' -> ToneGenerator.TONE_DTMF_P
                else -> return
            }
            g.startTone(tone, 120)
        }

        fun release() {
            gen?.release()
            gen = null
        }
    }
}

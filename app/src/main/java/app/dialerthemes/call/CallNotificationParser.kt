package app.dialerthemes.call

import android.app.Notification
import android.app.PendingIntent
import android.app.Person
import android.content.Context
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.os.Parcelable
import android.service.notification.StatusBarNotification
import android.telecom.TelecomManager
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import app.dialerthemes.data.ActiveCall
import app.dialerthemes.data.CallButton
import app.dialerthemes.data.CallerPhotos
import app.dialerthemes.data.ContactsRepo
import app.dialerthemes.data.ExtraAction
import app.dialerthemes.data.IncomingCall

/**
 * Turns Google Phone's incoming call notification into an [IncomingCall].
 *
 * Since Android 12, phone apps post calls as Notification.CallStyle. That style carries the caller
 * as a Person (the name Google Phone shows, including Google caller ID names for unknown numbers),
 * the Answer and Decline PendingIntents, and the call type (incoming, ongoing, screening).
 */
// EXTRA_CALL_TYPE and the CALL_TYPE values became public in Android 14, but CallStyle has written
// the same "android.callType" extra since Android 12. They are compile-time constants, so reading
// them on Android 12 and 13 is safe.
@android.annotation.SuppressLint("InlinedApi")
object CallNotificationParser {
    const val GOOGLE_DIALER = "com.google.android.dialer"

    private val KNOWN_DIALERS = setOf(
        GOOGLE_DIALER,
        "com.android.dialer",
        "com.android.incallui",
        "com.samsung.android.incallui",
        "com.android.server.telecom",
    )

    private val ANSWER_RX = Regex("answer|accept|pick up", RegexOption.IGNORE_CASE)
    private val DECLINE_RX = Regex("decline|reject|dismiss|hang up|end call", RegexOption.IGNORE_CASE)
    private val NUMBER_RX = Regex("^[+()\\d\\s.-]{5,}$")
    private val HANG_UP_RX = Regex("hang up|end call|disconnect", RegexOption.IGNORE_CASE)
    private val CONNECTED_RX = Regex("ongoing|active|in call|on call|connected", RegexOption.IGNORE_CASE)

    /** When each call was first seen connected, for the timer when the phone app shows none. */
    private val firstConnected = HashMap<String, Long>()

    fun isDialerPackage(ctx: Context, pkg: String): Boolean {
        if (pkg in KNOWN_DIALERS) return true
        val def = runCatching { ctx.getSystemService(TelecomManager::class.java)?.defaultDialerPackage }.getOrNull()
        return pkg == def
    }

    fun parse(ctx: Context, sbn: StatusBarNotification): IncomingCall? {
        if (!isDialerPackage(ctx, sbn.packageName)) return null
        val n = sbn.notification ?: return null
        val ex = n.extras ?: return null

        val callType = ex.getInt(Notification.EXTRA_CALL_TYPE, Notification.CallStyle.CALL_TYPE_UNKNOWN)
        val answerPi: PendingIntent? = ex.parcel(Notification.EXTRA_ANSWER_INTENT)
        val declinePi: PendingIntent? = ex.parcel(Notification.EXTRA_DECLINE_INTENT)
        val actions = n.actions?.toList().orEmpty()
        val answerAction = actions.firstOrNull { ANSWER_RX.containsMatchIn(it.title ?: "") }
        val declineAction = actions.firstOrNull { DECLINE_RX.containsMatchIn(it.title ?: "") }

        val incoming = when (callType) {
            Notification.CallStyle.CALL_TYPE_INCOMING -> true
            Notification.CallStyle.CALL_TYPE_ONGOING, Notification.CallStyle.CALL_TYPE_SCREENING -> false
            else -> n.category == Notification.CATEGORY_CALL && (answerPi != null || answerAction != null)
        }
        if (!incoming) return null

        val person: Person? = ex.parcel(Notification.EXTRA_CALL_PERSON)
        val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val text = ex.getCharSequence(Notification.EXTRA_TEXT)?.toString()
        val sub = ex.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()
        val verification = ex.getCharSequence(Notification.EXTRA_VERIFICATION_TEXT)?.toString()

        val name = person?.name?.toString()?.takeIf { it.isNotBlank() }
            ?: title?.takeIf { it.isNotBlank() }
            ?: "Unknown caller"

        val number = person?.uri?.takeIf { it.startsWith("tel:") }?.removePrefix("tel:")
            ?.let { android.net.Uri.decode(it) }
            ?: name.takeIf { NUMBER_RX.matches(it) }

        val detail = listOfNotNull(text, sub).firstOrNull { it.isNotBlank() && it != name }

        val isSpam = listOfNotNull(name, text, sub, verification).any { it.contains("spam", ignoreCase = true) }

        val photo = iconBitmap(ctx, person?.icon)
            ?: iconBitmap(ctx, n.getLargeIcon())
            ?: ContactsRepo.photoForNumber(ctx, number)
            ?: CallerPhotos.get(ctx, number)

        val extras = actions
            .filter { it !== answerAction && it !== declineAction && it.actionIntent != null && !it.title.isNullOrBlank() }
            .map { ExtraAction(it.title.toString(), it.actionIntent) }

        return IncomingCall(
            key = sbn.key,
            name = name,
            detail = detail,
            number = number,
            photo = photo,
            isSpam = isSpam,
            verification = verification,
            answer = answerPi ?: answerAction?.actionIntent,
            decline = declinePi ?: declineAction?.actionIntent,
            extraActions = extras,
            sourcePackage = sbn.packageName,
        )
    }

    /**
     * Turns the phone app's call-in-progress notification into an [ActiveCall]: a call you placed
     * (dialing or connected) or one you answered. Returns null for ringing calls, for Google's
     * Call Screen (its own screen must stay visible), and for any other notification.
     */
    fun parseOngoing(ctx: Context, sbn: StatusBarNotification): ActiveCall? {
        if (!isDialerPackage(ctx, sbn.packageName)) return null
        val n = sbn.notification ?: return null
        val ex = n.extras ?: return null
        val type = ex.getInt(Notification.EXTRA_CALL_TYPE, Notification.CallStyle.CALL_TYPE_UNKNOWN)
        if (type == Notification.CallStyle.CALL_TYPE_INCOMING || type == Notification.CallStyle.CALL_TYPE_SCREENING) return null
        val actions = n.actions?.toList().orEmpty()
        val hangUpAction = actions.firstOrNull { HANG_UP_RX.containsMatchIn(it.title ?: "") }
        if (type != Notification.CallStyle.CALL_TYPE_ONGOING) {
            // Phone apps that do not use CallStyle: an ongoing call alert with a hang-up button and no answer button.
            val ongoing = n.flags and Notification.FLAG_ONGOING_EVENT != 0
            val ringing = actions.any { ANSWER_RX.containsMatchIn(it.title ?: "") }
            if (n.category != Notification.CATEGORY_CALL || !ongoing || hangUpAction == null || ringing) return null
        }
        val hangUpPi: PendingIntent? = ex.parcel(Notification.EXTRA_HANG_UP_INTENT)

        val person: Person? = ex.parcel(Notification.EXTRA_CALL_PERSON)
        val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val text = ex.getCharSequence(Notification.EXTRA_TEXT)?.toString()
        val sub = ex.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()
        val name = person?.name?.toString()?.takeIf { it.isNotBlank() }
            ?: title?.takeIf { it.isNotBlank() }
            ?: "Unknown caller"
        val number = person?.uri?.takeIf { it.startsWith("tel:") }?.removePrefix("tel:")
            ?.let { android.net.Uri.decode(it) }
            ?: name.takeIf { NUMBER_RX.matches(it) }
        val status = listOfNotNull(text, sub).firstOrNull { it.isNotBlank() && it != name }

        // Phone apps show the call timer as a chronometer counting from the connect time.
        val chrono = ex.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER, false) && n.`when` > 0
        val connectedAt = when {
            chrono -> n.`when`
            status != null && CONNECTED_RX.containsMatchIn(status) -> firstConnected.getOrPut(sbn.key) { System.currentTimeMillis() }
            else -> null
        }
        if (firstConnected.size > 20) firstConnected.clear()

        val photo = iconBitmap(ctx, person?.icon)
            ?: iconBitmap(ctx, n.getLargeIcon())
            ?: ContactsRepo.photoForNumber(ctx, number)
            ?: CallerPhotos.get(ctx, number)
        val buttons = actions
            .filter { it !== hangUpAction && it.actionIntent != null && !it.title.isNullOrBlank() }
            .map { CallButton(it.title.toString(), it.actionIntent) }

        return ActiveCall(
            key = sbn.key,
            name = name,
            number = number,
            photo = photo,
            isSpam = listOfNotNull(name, text, sub).any { it.contains("spam", ignoreCase = true) },
            status = status,
            connectedAt = connectedAt,
            hangUp = hangUpPi ?: hangUpAction?.actionIntent,
            open = n.contentIntent,
            buttons = buttons,
            sourcePackage = sbn.packageName,
        )
    }

    /**
     * The name and number of the caller in any call alert from the phone app, when the alert
     * names a number. Used to remember Google caller ID names for Recents.
     */
    fun callerOf(sbn: StatusBarNotification): Pair<String, String>? {
        val ex = sbn.notification?.extras ?: return null
        val person: Person = ex.parcel(Notification.EXTRA_CALL_PERSON) ?: return null
        val name = person.name?.toString()?.takeIf { it.isNotBlank() } ?: return null
        val number = person.uri?.takeIf { it.startsWith("tel:") }?.removePrefix("tel:")
            ?.let { android.net.Uri.decode(it) } ?: return null
        return name to number
    }

    /** True when this notification is a call that is no longer ringing (answered or being screened). */
    fun isNonRingingCall(sbn: StatusBarNotification): Boolean {
        val type = sbn.notification?.extras?.getInt(Notification.EXTRA_CALL_TYPE, 0) ?: 0
        return type == Notification.CallStyle.CALL_TYPE_ONGOING || type == Notification.CallStyle.CALL_TYPE_SCREENING
    }

    /**
     * The caller's number and the photo in a call alert from the phone app (contact photo,
     * Calling card or Google caller ID), when the alert has both. Used to keep the photo for
     * Recents, Contacts and the keypad.
     */
    fun photoOf(ctx: Context, sbn: StatusBarNotification): Pair<String, ImageBitmap>? {
        val n = sbn.notification ?: return null
        val person: Person = n.extras?.parcel(Notification.EXTRA_CALL_PERSON) ?: return null
        val number = person.uri?.takeIf { it.startsWith("tel:") }?.removePrefix("tel:")
            ?.let { android.net.Uri.decode(it) } ?: return null
        val photo = iconBitmap(ctx, person.icon) ?: iconBitmap(ctx, n.getLargeIcon()) ?: return null
        return number to photo
    }

    private fun iconBitmap(ctx: Context, icon: Icon?): ImageBitmap? {
        if (icon == null) return null
        return runCatching {
            icon.loadDrawable(ctx)?.toBitmap(512, 512)?.asImageBitmap()
        }.getOrNull()
    }

    @Suppress("DEPRECATION")
    private inline fun <reified T : Parcelable> Bundle.parcel(key: String): T? =
        if (Build.VERSION.SDK_INT >= 33) getParcelable(key, T::class.java) else getParcelable(key) as? T
}

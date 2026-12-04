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

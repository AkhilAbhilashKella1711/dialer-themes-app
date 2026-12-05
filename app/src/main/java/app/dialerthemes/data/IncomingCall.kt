package app.dialerthemes.data

import android.app.PendingIntent
import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.flow.MutableStateFlow

/** One extra button Google Phone put on its call notification, for example "Screen call". */
data class ExtraAction(val title: String, val intent: PendingIntent)

/**
 * A ringing call, as Google Phone describes it in its call notification.
 * [name] is exactly what Google Phone shows: a contact name, a business name from Google's
 * caller ID, "Suspected spam caller", or the bare number.
 */
data class IncomingCall(
    val key: String,
    val name: String,
    val detail: String?,
    val number: String?,
    val photo: ImageBitmap?,
    val isSpam: Boolean,
    val verification: String?,
    val answer: PendingIntent?,
    val decline: PendingIntent?,
    val extraActions: List<ExtraAction>,
    val sourcePackage: String,
    val isSample: Boolean = false,
    /** Shown as soon as Android reports the phone ringing, until Google Phone's call alert replaces it. */
    val provisional: Boolean = false,
)

/** One button from the phone app's call-in-progress alert, for example "Speaker" or "Mute". */
data class CallButton(val title: String, val intent: PendingIntent?)

/**
 * A call in progress (one you placed, or one you answered), as the phone app describes it in its
 * ongoing call notification. [connectedAt] is when the call connected, for the timer; it is null
 * while the call is still dialing. [open] opens the phone app's own in-call screen.
 */
data class ActiveCall(
    val key: String,
    val name: String,
    val number: String?,
    val photo: ImageBitmap?,
    val isSpam: Boolean,
    val status: String?,
    val connectedAt: Long?,
    val hangUp: PendingIntent?,
    val open: PendingIntent?,
    val buttons: List<CallButton>,
    val sourcePackage: String,
    val isSample: Boolean = false,
    /** Shown the moment a call is placed or answered, until Google Phone's call alert replaces it. */
    val provisional: Boolean = false,
    /** The call has ended; the screen stays up showing "Call ended" until the phone app's call screen closes. */
    val ended: Boolean = false,
)

object CallBus {
    val current = MutableStateFlow<IncomingCall?>(null)

    /** The call in progress, shown on the styled in-call screen. */
    val active = MutableStateFlow<ActiveCall?>(null)

    /** True when the in-call screen is shrunk to a small bar so the phone app's controls can be used. */
    val compact = MutableStateFlow(false)

    fun sampleActive(photo: ImageBitmap?) = ActiveCall(
        key = "sample-active",
        name = "Maya Patel",
        number = "+14155550132",
        photo = photo,
        isSpam = false,
        status = null,
        connectedAt = System.currentTimeMillis(),
        hangUp = null,
        open = null,
        buttons = listOf(CallButton("Speaker", null), CallButton("Mute", null)),
        sourcePackage = "sample",
        isSample = true,
    )

    fun sample(photo: ImageBitmap?) = IncomingCall(
        key = "sample",
        name = "Maya Patel",
        detail = "Mobile",
        number = "+14155550132",
        photo = photo,
        isSpam = false,
        verification = null,
        answer = null,
        decline = null,
        extraActions = emptyList(),
        sourcePackage = "sample",
        isSample = true,
    )
}

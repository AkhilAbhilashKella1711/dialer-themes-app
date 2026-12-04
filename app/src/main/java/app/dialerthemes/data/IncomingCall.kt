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
)

object CallBus {
    val current = MutableStateFlow<IncomingCall?>(null)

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

package app.dialerthemes.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.CallLog
import android.provider.ContactsContract
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.ContextCompat

data class ContactMatch(val name: String, val number: String, val label: String, val photoUri: String?)

data class RecentCall(
    val name: String?,
    val number: String,
    val type: Int,
    val date: Long,
    val durationSec: Long,
)

object ContactsRepo {

    fun has(ctx: Context, perm: String) =
        ContextCompat.checkSelfPermission(ctx, perm) == PackageManager.PERMISSION_GRANTED

    /** Contacts whose name or number matches what is typed on the keypad. */
    fun filter(ctx: Context, query: String, limit: Int = 3): List<ContactMatch> {
        if (query.length < 2 || !has(ctx, Manifest.permission.READ_CONTACTS)) return emptyList()
        val uri = Uri.withAppendedPath(ContactsContract.CommonDataKinds.Phone.CONTENT_FILTER_URI, Uri.encode(query))
        return queryPhones(ctx, uri, null, null, limit)
    }

    /**
     * Every contact with a phone number. [sortByLast] and [lastNameFirst] mirror Google Phone's
     * Display options ("Sort by" and "Name format").
     */
    fun allContacts(ctx: Context, search: String, sortByLast: Boolean = false, lastNameFirst: Boolean = false): List<ContactMatch> {
        if (!has(ctx, Manifest.permission.READ_CONTACTS)) return emptyList()
        val uri = if (search.isBlank()) ContactsContract.CommonDataKinds.Phone.CONTENT_URI
        else Uri.withAppendedPath(ContactsContract.CommonDataKinds.Phone.CONTENT_FILTER_URI, Uri.encode(search))
        val order = if (sortByLast) ContactsContract.CommonDataKinds.Phone.SORT_KEY_ALTERNATIVE
        else ContactsContract.CommonDataKinds.Phone.SORT_KEY_PRIMARY
        return queryPhones(ctx, uri, null, null, 1000, order, lastNameFirst)
            .distinctBy { it.name + it.number.filter(Char::isDigit) }
    }

    /** The number of the newest call log entry written at or after [sinceMillis]. */
    fun latestCallNumberSince(ctx: Context, sinceMillis: Long): String? {
        if (!has(ctx, Manifest.permission.READ_CALL_LOG)) return null
        return runCatching {
            ctx.contentResolver.query(
                CallLog.Calls.CONTENT_URI, arrayOf(CallLog.Calls.NUMBER),
                CallLog.Calls.DATE + " >= ?", arrayOf(sinceMillis.toString()), CallLog.Calls.DATE + " DESC",
            )?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    private fun queryPhones(
        ctx: Context, uri: Uri, sel: String?, args: Array<String>?, limit: Int,
        order: String = ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " COLLATE NOCASE ASC",
        lastNameFirst: Boolean = false,
    ): List<ContactMatch> {
        val out = ArrayList<ContactMatch>()
        val cols = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER,
            ContactsContract.CommonDataKinds.Phone.TYPE,
            ContactsContract.CommonDataKinds.Phone.LABEL,
            ContactsContract.CommonDataKinds.Phone.PHOTO_THUMBNAIL_URI,
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_ALTERNATIVE,
        )
        runCatching {
            ctx.contentResolver.query(uri, cols, sel, args, order)?.use { c ->
                while (c.moveToNext() && out.size < limit) {
                    val type = c.getInt(2)
                    val label = ContactsContract.CommonDataKinds.Phone.getTypeLabel(ctx.resources, type, c.getString(3)).toString()
                    val name = (if (lastNameFirst) c.getString(5) else null)?.takeIf { it.isNotBlank() } ?: c.getString(0) ?: ""
                    out += ContactMatch(name, c.getString(1) ?: "", label, c.getString(4))
                }
            }
        }
        return out
    }

    /** Contact photo for a number, used when Google Phone's notification carries no picture. */
    fun photoForNumber(ctx: Context, number: String?): ImageBitmap? {
        if (number.isNullOrBlank() || !has(ctx, Manifest.permission.READ_CONTACTS)) return null
        return runCatching {
            val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
            val photo = ctx.contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup.PHOTO_URI), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            } ?: return null
            loadImage(ctx, photo)
        }.getOrNull()
    }

    fun loadImage(ctx: Context, uri: String?): ImageBitmap? {
        if (uri == null) return null
        return runCatching {
            ctx.contentResolver.openInputStream(Uri.parse(uri))?.use { BitmapFactory.decodeStream(it)?.asImageBitmap() }
        }.getOrNull()
    }

    fun recents(ctx: Context, limit: Int = 200): List<RecentCall> {
        if (!has(ctx, Manifest.permission.READ_CALL_LOG)) return emptyList()
        val out = ArrayList<RecentCall>()
        runCatching {
            ctx.contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                arrayOf(CallLog.Calls.CACHED_NAME, CallLog.Calls.NUMBER, CallLog.Calls.TYPE, CallLog.Calls.DATE, CallLog.Calls.DURATION),
                null, null, CallLog.Calls.DATE + " DESC",
            )?.use { c ->
                while (c.moveToNext() && out.size < limit) {
                    out += RecentCall(c.getString(0), c.getString(1) ?: "", c.getInt(2), c.getLong(3), c.getLong(4))
                }
            }
        }
        return out
    }
}

package app.dialerthemes.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.CallLog
import android.provider.ContactsContract
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.ContextCompat
import app.dialerthemes.BuildConfig

/**
 * One phone number of a contact. [starred], [superPrimary], [primary], [inVisibleGroup] and
 * [contactId] order keypad matches the way Google's dialer does (see [ContactSearch]).
 */
data class ContactMatch(
    val name: String,
    val number: String,
    val label: String,
    val photoUri: String?,
    val starred: Boolean = false,
    val superPrimary: Boolean = false,
    val primary: Boolean = false,
    val inVisibleGroup: Boolean = true,
    val contactId: Long = Long.MAX_VALUE,
)

data class RecentCall(
    val id: Long,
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
    fun allContacts(
        ctx: Context, search: String, sortByLast: Boolean = false, lastNameFirst: Boolean = false, limit: Int = 1000,
    ): List<ContactMatch> {
        if (!has(ctx, Manifest.permission.READ_CONTACTS)) return emptyList()
        val uri = if (search.isBlank()) ContactsContract.CommonDataKinds.Phone.CONTENT_URI
        else Uri.withAppendedPath(ContactsContract.CommonDataKinds.Phone.CONTENT_FILTER_URI, Uri.encode(search))
        val order = if (sortByLast) ContactsContract.CommonDataKinds.Phone.SORT_KEY_ALTERNATIVE
        else ContactsContract.CommonDataKinds.Phone.SORT_KEY_PRIMARY
        return queryPhones(ctx, uri, null, null, limit, order, lastNameFirst)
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
            ContactsContract.CommonDataKinds.Phone.STARRED,
            ContactsContract.CommonDataKinds.Phone.IS_SUPER_PRIMARY,
            ContactsContract.CommonDataKinds.Phone.IS_PRIMARY,
            ContactsContract.CommonDataKinds.Phone.IN_VISIBLE_GROUP,
            ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
        )
        runCatching {
            ctx.contentResolver.query(uri, cols, sel, args, order)?.use { c ->
                while (c.moveToNext() && out.size < limit) {
                    val type = c.getInt(2)
                    val label = ContactsContract.CommonDataKinds.Phone.getTypeLabel(ctx.resources, type, c.getString(3)).toString()
                    val name = (if (lastNameFirst) c.getString(5) else null)?.takeIf { it.isNotBlank() } ?: c.getString(0) ?: ""
                    out += ContactMatch(
                        name, c.getString(1) ?: "", label, c.getString(4),
                        starred = c.getInt(6) != 0, superPrimary = c.getInt(7) != 0, primary = c.getInt(8) != 0,
                        inVisibleGroup = c.getInt(9) != 0, contactId = c.getLong(10),
                    )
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
        return cached(uri) {
            runCatching {
                ctx.contentResolver.openInputStream(Uri.parse(uri))?.use { BitmapFactory.decodeStream(it)?.asImageBitmap() }
            }.getOrNull()
        }
    }

    /** Decoded photos, so scrolling a list back does not decode them again. Up to 12 MB. */
    private val images = object : LruCache<String, ImageBitmap>(12 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.asAndroidBitmap().byteCount
    }

    internal fun cached(key: String, load: () -> ImageBitmap?): ImageBitmap? =
        images.get(key) ?: load()?.also { images.put(key, it) }

    internal fun forget(key: String) {
        images.remove(key)
    }

    /** The saved contact's name and small photo for a number, for Recents. */
    fun nameAndThumb(ctx: Context, number: String?): Pair<String?, String?>? {
        if (number.isNullOrBlank() || !has(ctx, Manifest.permission.READ_CONTACTS)) return null
        return runCatching {
            val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
            ctx.contentResolver.query(
                uri, arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME, ContactsContract.PhoneLookup.PHOTO_THUMBNAIL_URI), null, null, null,
            )?.use { c -> if (c.moveToFirst()) c.getString(0) to c.getString(1) else null }
        }.getOrNull()
    }

    /** Newest first. The Play build has no call log, so it shows the app's own list. */
    fun recents(ctx: Context, limit: Int = 200): List<RecentCall> {
        if (BuildConfig.PLAY) return CallHistory.all(ctx, limit)
        if (!has(ctx, Manifest.permission.READ_CALL_LOG)) return emptyList()
        val out = ArrayList<RecentCall>()
        runCatching {
            ctx.contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                arrayOf(CallLog.Calls._ID, CallLog.Calls.CACHED_NAME, CallLog.Calls.NUMBER, CallLog.Calls.TYPE, CallLog.Calls.DATE, CallLog.Calls.DURATION),
                null, null, CallLog.Calls.DATE + " DESC",
            )?.use { c ->
                while (c.moveToNext() && out.size < limit) {
                    out += RecentCall(c.getLong(0), c.getString(1), c.getString(2) ?: "", c.getInt(3), c.getLong(4), c.getLong(5))
                }
            }
        }
        return out
    }

    /** A saved contact found by phone number. */
    data class ContactInfo(val id: Long, val lookupKey: String, val name: String, val photoUri: String?)

    fun lookupContact(ctx: Context, number: String?): ContactInfo? {
        if (number.isNullOrBlank() || !has(ctx, Manifest.permission.READ_CONTACTS)) return null
        return runCatching {
            val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
            ctx.contentResolver.query(
                uri,
                arrayOf(
                    ContactsContract.PhoneLookup._ID, ContactsContract.PhoneLookup.LOOKUP_KEY,
                    ContactsContract.PhoneLookup.DISPLAY_NAME, ContactsContract.PhoneLookup.PHOTO_URI,
                ),
                null, null, null,
            )?.use { c -> if (c.moveToFirst()) ContactInfo(c.getLong(0), c.getString(1) ?: "", c.getString(2) ?: "", c.getString(3)) else null }
        }.getOrNull()
    }

    /** Every number saved on one contact. */
    fun phonesOf(ctx: Context, contactId: Long): List<ContactMatch> =
        queryPhones(
            ctx, ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            ContactsContract.CommonDataKinds.Phone.CONTACT_ID + " = ?", arrayOf(contactId.toString()), 20,
        ).distinctBy { it.number.filter(Char::isDigit).takeLast(10) }

    fun sameNumber(a: String, b: String): Boolean {
        val x = a.filter(Char::isDigit)
        val y = b.filter(Char::isDigit)
        if (x.isEmpty() || y.isEmpty()) return false
        val n = minOf(10, x.length, y.length)
        return x.takeLast(n) == y.takeLast(n)
    }

    /** Calls with one number, newest first. */
    fun historyFor(ctx: Context, numbers: List<String>): List<RecentCall> =
        recents(ctx, 2000).filter { r -> numbers.any { sameNumber(r.number, it) } }

    /** Deletes call log entries (the app's own list in the Play build). Needs WRITE_CALL_LOG. Returns how many were deleted. */
    fun deleteCalls(ctx: Context, ids: List<Long>): Int {
        if (BuildConfig.PLAY) return CallHistory.delete(ctx, ids)
        if (ids.isEmpty() || !has(ctx, Manifest.permission.WRITE_CALL_LOG)) return 0
        return runCatching {
            ctx.contentResolver.delete(CallLog.Calls.CONTENT_URI, CallLog.Calls._ID + " IN (" + ids.joinToString(",") + ")", null)
        }.getOrDefault(0)
    }

    /** Deletes a saved contact. Needs WRITE_CONTACTS. */
    fun deleteContact(ctx: Context, info: ContactInfo): Boolean {
        if (!has(ctx, Manifest.permission.WRITE_CONTACTS)) return false
        return runCatching {
            ctx.contentResolver.delete(ContactsContract.Contacts.getLookupUri(info.id, info.lookupKey), null, null) > 0
        }.getOrDefault(false)
    }
}

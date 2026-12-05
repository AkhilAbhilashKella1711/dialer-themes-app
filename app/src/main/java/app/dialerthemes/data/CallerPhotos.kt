package app.dialerthemes.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.File

/**
 * Caller photos Google Phone showed in its call alerts (contact photo, Calling card, Google
 * caller ID), kept per number so Recents, Contacts and the keypad can show them too. Android's
 * contacts only hold photos saved on the phone, so these are kept in the app's own storage.
 */
object CallerPhotos {
    private const val MAX = 300
    private const val SIZE = 256

    private fun dir(ctx: Context) = File(ctx.applicationContext.filesDir, "caller_photos")

    private fun file(ctx: Context, number: String?): File? =
        number?.let(CallerNames::key)?.let { File(dir(ctx), "$it.webp") }

    fun put(ctx: Context, number: String?, photo: ImageBitmap) {
        val f = file(ctx, number) ?: return
        runCatching {
            val d = f.parentFile ?: return
            d.mkdirs()
            val old = d.listFiles().orEmpty()
            if (old.size > MAX) old.sortedBy { it.lastModified() }.take(old.size - MAX).forEach { it.delete() }
            val src = photo.asAndroidBitmap()
            val small = if (src.width > SIZE || src.height > SIZE) Bitmap.createScaledBitmap(src, SIZE, SIZE, true) else src
            val tmp = File(d, f.name + ".tmp")
            tmp.outputStream().use { small.compress(Bitmap.CompressFormat.WEBP_LOSSY, 90, it) }
            tmp.renameTo(f)
            ContactsRepo.forget(f.path)
        }
    }

    fun get(ctx: Context, number: String?): ImageBitmap? {
        val f = file(ctx, number)?.takeIf { it.exists() } ?: return null
        return ContactsRepo.cached(f.path) { runCatching { BitmapFactory.decodeFile(f.path)?.asImageBitmap() }.getOrNull() }
    }

    fun count(ctx: Context): Int = dir(ctx).listFiles()?.size ?: 0

    fun clear(ctx: Context) {
        dir(ctx).listFiles()?.forEach { ContactsRepo.forget(it.path); it.delete() }
    }
}

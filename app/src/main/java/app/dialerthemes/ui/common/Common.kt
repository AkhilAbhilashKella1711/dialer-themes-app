package app.dialerthemes.ui.common

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.widget.Toast
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.dialerthemes.data.CallerPhotos
import app.dialerthemes.data.ContactsRepo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Draws [content] at full phone size, then shrinks it, so previews show the real screens. */
@Composable
fun ScaledPreview(scale: Float, shape: Shape, modifier: Modifier = Modifier, w: Dp = 380.dp, h: Dp = 800.dp, content: @Composable () -> Unit) {
    Box(modifier.size(w * scale, h * scale).clip(shape), contentAlignment = Alignment.Center) {
        Box(Modifier.requiredSize(w, h).graphicsLayer { scaleX = scale; scaleY = scale }) { content() }
    }
}

/** A drawn stand-in for a caller photo, used only in previews and the test call. */
fun samplePhoto(): ImageBitmap {
    val size = 480
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(bmp)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    p.shader = LinearGradient(0f, 0f, size.toFloat(), size.toFloat(), 0xFFF4A261.toInt(), 0xFFB5493A.toInt(), Shader.TileMode.CLAMP)
    c.drawRect(0f, 0f, size.toFloat(), size.toFloat(), p)
    p.shader = null
    p.color = 0xFF5A2A22.toInt()
    c.drawOval(RectF(size * 0.33f, size * 0.18f, size * 0.67f, size * 0.56f), p)
    c.drawOval(RectF(size * 0.14f, size * 0.62f, size * 0.86f, size * 1.25f), p)
    p.color = 0xFFE9B08A.toInt()
    c.drawOval(RectF(size * 0.37f, size * 0.25f, size * 0.63f, size * 0.55f), p)
    return bmp.asImageBitmap()
}

/** Opens a system or Google Phone page, trying each intent in turn. */
fun openFirst(ctx: Context, vararg intents: Intent?, failText: String = "Could not open that page on this phone") {
    for (i in intents.filterNotNull()) {
        try {
            ctx.startActivity(Intent(i).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        } catch (_: Exception) {
        }
    }
    Toast.makeText(ctx, failText, Toast.LENGTH_LONG).show()
}

/**
 * Lets the phone's font size grow text only up to [max]. Used for the keypad and call screen,
 * whose fixed-size keys and buttons break when text scales without limit.
 */
@Composable
fun CappedFontScale(max: Float, content: @Composable () -> Unit) {
    val d = LocalDensity.current
    if (d.fontScale <= max) content()
    else CompositionLocalProvider(LocalDensity provides Density(d.density, max)) { content() }
}

/**
 * A person's photo for a list row: the contact photo saved on the phone, else the photo Google
 * Phone showed for that number in a call alert.
 */
@Composable
fun rememberCallerPhoto(photoUri: String?, number: String?): State<ImageBitmap?> {
    val ctx = LocalContext.current
    val state = remember(photoUri, number) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(photoUri, number) {
        state.value = withContext(Dispatchers.IO) {
            photoUri?.let { ContactsRepo.loadImage(ctx, it) } ?: CallerPhotos.get(ctx, number)
        }
    }
    return state
}

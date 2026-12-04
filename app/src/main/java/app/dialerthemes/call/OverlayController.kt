package app.dialerthemes.call

import android.app.KeyguardManager
import android.content.Context
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import app.dialerthemes.data.CallBus
import app.dialerthemes.data.Prefs
import app.dialerthemes.ui.common.samplePhoto
import app.dialerthemes.ui.incoming.IncomingScreen
import app.dialerthemes.ui.theme.Styles

/**
 * Draws the styled incoming call screen in a "display over other apps" window, on top of
 * Google Phone's own incoming call screen.
 */
object OverlayController {
    private val main = Handler(Looper.getMainLooper())
    private var view: ComposeView? = null
    private var owner: OverlayOwner? = null
    private val dismissedKeys = HashSet<String>()

    fun canShow(ctx: Context) = Settings.canDrawOverlays(ctx)

    fun isDismissed(key: String) = key in dismissedKeys

    fun dismissFor(key: String) {
        dismissedKeys += key
        if (dismissedKeys.size > 20) dismissedKeys.clear()
    }

    fun show(ctx: Context) {
        val app = ctx.applicationContext
        if (!canShow(app)) return
        main.post { attach(app) }
    }

    /** Shows the sample caller over everything for a few seconds, to test the layer. */
    fun showTest(ctx: Context) {
        CallBus.current.value = CallBus.sample(samplePhoto())
        show(ctx)
        main.postDelayed({
            if (CallBus.current.value?.isSample == true) {
                CallBus.current.value = null
                hide()
            }
        }, 15_000)
    }

    fun hide() {
        main.post {
            val v = view ?: return@post
            runCatching { v.context.getSystemService(WindowManager::class.java)?.removeView(v) }
            owner?.destroy()
            view = null
            owner = null
        }
    }

    private fun attach(ctx: Context) {
        if (view != null) return
        val wm = ctx.getSystemService(WindowManager::class.java) ?: return
        @Suppress("DEPRECATION")
        val flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
            WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            flags,
            PixelFormat.TRANSLUCENT,
        ).apply {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            title = "Dialer Themes call screen"
        }
        val o = OverlayOwner().also { it.create() }
        val v = ComposeView(ctx).apply {
            setViewTreeLifecycleOwner(o)
            setViewTreeSavedStateRegistryOwner(o)
            setContent { OverlayContent() }
        }
        runCatching { wm.addView(v, lp) }.onFailure { o.destroy(); return }
        o.resume()
        view = v
        owner = o
    }

    @Composable
    private fun OverlayContent() {
        val call by CallBus.current.collectAsState()
        val settings by Prefs.state.collectAsState()
        val ctx = LocalContext.current
        val c = call ?: return
        val locked = ctx.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true
        IncomingScreen(
            spec = Styles.byId(settings.incomingStyle),
            call = c,
            settings = settings,
            locked = locked,
            onAnswer = { CallActions.answer(ctx, c) },
            onDecline = { CallActions.decline(ctx, c) },
            onMessage = { text -> CallActions.message(ctx, c, text) },
            onRemind = { CallActions.remind(ctx, c) },
            onExtra = { pi -> CallActions.extra(ctx, c, pi) },
            onShowGoogle = { CallActions.showGoogleScreen(c) },
        )
    }

    private class OverlayOwner : LifecycleOwner, SavedStateRegistryOwner {
        private val registry = LifecycleRegistry(this)
        private val saved = SavedStateRegistryController.create(this)
        override val lifecycle: Lifecycle get() = registry
        override val savedStateRegistry: SavedStateRegistry get() = saved.savedStateRegistry

        fun create() {
            saved.performRestore(null)
            registry.currentState = Lifecycle.State.CREATED
        }

        fun resume() {
            registry.currentState = Lifecycle.State.RESUMED
        }

        fun destroy() {
            registry.currentState = Lifecycle.State.DESTROYED
        }
    }
}

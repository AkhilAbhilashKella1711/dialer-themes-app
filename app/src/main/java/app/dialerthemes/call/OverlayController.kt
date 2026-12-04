package app.dialerthemes.call

import android.app.KeyguardManager
import android.content.Context
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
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
import app.dialerthemes.ui.incoming.InCallBar
import app.dialerthemes.ui.incoming.InCallScreen
import app.dialerthemes.ui.incoming.IncomingScreen
import app.dialerthemes.ui.theme.Styles

/**
 * Draws the styled call screens in a "display over other apps" window, on top of Google Phone's
 * own screens: the incoming call screen, the in-call screen, and the small in-call bar that
 * leaves Google Phone's in-call controls usable underneath.
 */
object OverlayController {
    private enum class Mode { INCOMING, IN_CALL, BAR }

    private val main = Handler(Looper.getMainLooper())
    private var view: ComposeView? = null
    private var owner: OverlayOwner? = null
    private var shownMode: Mode? = null
    private val dismissedKeys = HashSet<String>()

    private fun mode(): Mode? = when {
        CallBus.current.value != null -> Mode.INCOMING
        CallBus.active.value != null -> if (CallBus.compact.value) Mode.BAR else Mode.IN_CALL
        else -> null
    }

    fun canShow(ctx: Context) = Settings.canDrawOverlays(ctx)

    fun isDismissed(key: String) = key in dismissedKeys

    fun dismissFor(key: String) {
        dismissedKeys += key
        if (dismissedKeys.size > 20) dismissedKeys.clear()
    }

    fun show(ctx: Context) {
        val app = ctx.applicationContext
        if (!canShow(app)) return
        main.post { sync(app) }
    }

    /** Shrinks the in-call screen to the small bar, or grows it back. */
    fun setCompact(ctx: Context, on: Boolean) {
        CallBus.compact.value = on
        show(ctx)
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

    /** The test call's in-call screen closes by itself after two minutes if you do not end it. */
    fun endSampleLater() {
        main.postDelayed({
            if (CallBus.active.value?.isSample == true) {
                CallBus.active.value = null
                CallBus.compact.value = false
                hide()
            }
        }, 120_000)
    }

    /** Removes the layer when no call needs it, or switches it to what is still showing. */
    fun hide() {
        main.post {
            val v = view ?: return@post
            sync(v.context)
        }
    }

    private fun sync(ctx: Context) {
        val m = mode()
        val v = view
        when {
            m == null -> remove()
            v == null -> attach(ctx, m)
            m != shownMode -> {
                runCatching { ctx.getSystemService(WindowManager::class.java)?.updateViewLayout(v, params(m)) }
                shownMode = m
            }
        }
    }

    private fun remove() {
        val v = view ?: return
        runCatching { v.context.getSystemService(WindowManager::class.java)?.removeView(v) }
        owner?.destroy()
        view = null
        owner = null
        shownMode = null
    }

    @Suppress("DEPRECATION")
    private fun params(m: Mode): WindowManager.LayoutParams {
        val base = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
        val flags = when (m) {
            // Ringing: wake the screen and keep it on, like Google Phone's ringing screen.
            Mode.INCOMING -> base or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
            // In a call the screen is left to Google Phone, which turns it off at your ear.
            Mode.IN_CALL -> base or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
            // The bar takes only its own touches; everything else reaches Google Phone's screen.
            Mode.BAR -> base or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        }
        val size = if (m == Mode.BAR) WindowManager.LayoutParams.WRAP_CONTENT else WindowManager.LayoutParams.MATCH_PARENT
        return WindowManager.LayoutParams(
            size, size, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, flags, PixelFormat.TRANSLUCENT,
        ).apply {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            title = "Dialer Themes call screen"
        }
    }

    private fun attach(ctx: Context, m: Mode) {
        if (view != null) return
        val wm = ctx.getSystemService(WindowManager::class.java) ?: return
        val lp = params(m)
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
        shownMode = m
    }

    @Composable
    private fun OverlayContent() {
        val call by CallBus.current.collectAsState()
        val active by CallBus.active.collectAsState()
        val compact by CallBus.compact.collectAsState()
        val settings by Prefs.state.collectAsState()
        val helper by CallButtonsService.connected.collectAsState()
        val states by CallButtonsService.states.collectAsState()
        val ctx = LocalContext.current
        val spec = Styles.byId(settings.callStyle)
        val c = call
        if (c == null) {
            val a = active ?: return
            if (compact) {
                InCallBar(spec, a, onExpand = { setCompact(ctx, false) }, onEnd = { CallActions.hangUp(ctx, a) })
            } else {
                InCallScreen(
                    spec, a, settings,
                    states = states,
                    keypadHere = helper || a.isSample,
                    onEnd = { CallActions.hangUp(ctx, a) },
                    onControl = { c, done -> CallActions.control(ctx, a, c, done) },
                    onKeypad = { open -> CallActions.keypad(ctx, a, open) },
                    onDigit = { d -> CallActions.digit(ctx, a, d) },
                    onGoogleControls = { CallActions.showGoogleControls(ctx, a) },
                )
            }
            return
        }
        val locked = ctx.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true
        IncomingScreen(
            spec = spec,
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

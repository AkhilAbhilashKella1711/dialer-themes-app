package app.dialerthemes.call

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import app.dialerthemes.MainActivity
import app.dialerthemes.data.ActiveCall
import app.dialerthemes.data.CallBus
import app.dialerthemes.data.IncomingCall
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
    private var shownType = 0

    /** Until this time the in-call screen stays in the accessibility window, see [coverTopAfterAnswer]. */
    @Volatile private var coverTopUntil = 0L

    /**
     * Just after a call is answered the phone app's Answer and Decline banner can stay up a moment,
     * so the in-call screen stays in the accessibility window above it for a little while, then
     * moves to the ordinary window.
     */
    fun coverTopAfterAnswer() {
        val ms = 2_500L
        coverTopUntil = SystemClock.uptimeMillis() + ms
        main.postDelayed({ view?.let { sync(it.context) } }, ms + 50)
    }

    /** Space for the status bar in the accessibility window, in pixels; 0 in the ordinary window. */
    private var topSpace by mutableIntStateOf(0)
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

    /**
     * Puts the styled in-call screen up at once when a call is placed or answered, before Google
     * Phone's call alert arrives, so Google's own call screen does not show first. The alert then
     * replaces it with the timer and buttons. If no alert comes, it closes after six seconds.
     */
    fun showPlaceholder(ctx: Context, call: ActiveCall) {
        val app = ctx.applicationContext
        if (!canShow(app)) return
        CallBus.active.value = call
        CallBus.compact.value = false
        CallButtonsService.reset()
        show(app)
        cancelEnd()
        main.postDelayed({
            val a = CallBus.active.value
            if (a != null && a.provisional && a.key == call.key) {
                CallBus.active.value = null
                hide()
            }
        }, 6_000)
    }

    /**
     * Puts the styled ringing screen up as soon as Android reports the phone ringing, before Google
     * Phone's call alert arrives, so Google's own ringing screen does not show first. The alert then
     * replaces it with Google's name, spam label and buttons.
     */
    fun showEarlyRing(ctx: Context, call: IncomingCall) {
        val app = ctx.applicationContext
        if (!canShow(app)) return
        CallBus.current.value = call
        show(app)
    }

    /** Set when you tap "Google screen" on the early ringing screen, so Google's alert does not bring it back. */
    @Volatile var ringDismissed = false

    /** True when the call in progress was placed from this app's keypad, Recents or Contacts. */
    @Volatile var placedHere = false

    private var endToken = 0

    /**
     * The call ended. The styled screen stays up showing "Call ended" until the phone app's own call
     * screen has closed, so that screen never shows. With Call buttons on, the app watches for it to
     * close; otherwise it waits two seconds, about as long as a phone app shows "Call ended".
     */
    fun callEnded(ctx: Context) {
        val app = ctx.applicationContext
        val a = CallBus.active.value
        CallButtonsService.reset()
        if (a == null || a.isSample || CallBus.compact.value) {
            // The bar leaves the phone app's screen in view on purpose, so there is nothing to cover.
            cancelEnd()
            placedHere = false
            CallBus.active.value = null
            CallBus.compact.value = false
            hide()
            return
        }
        if (a.ended) return
        CallBus.active.value = a.copy(ended = true, provisional = false)
        show(app)
        val token = ++endToken
        val start = SystemClock.uptimeMillis()
        val helper = CallButtonsService.connected.value
        val check = object : Runnable {
            override fun run() {
                if (token != endToken) return
                val waited = SystemClock.uptimeMillis() - start
                if (!helper) {
                    if (waited >= 2_000) finishEnded(app, bringAppForward = placedHere) else main.postDelayed(this, 2_000 - waited)
                    return
                }
                CallButtonsService.checkPhoneApp { callScreen, anyScreen ->
                    if (token != endToken) return@checkPhoneApp
                    when {
                        // The phone app's own dialer came up after its call screen: show this app instead.
                        !callScreen -> finishEnded(app, bringAppForward = anyScreen || placedHere)
                        SystemClock.uptimeMillis() - start > 5_000 -> finishEnded(app, bringAppForward = true)
                        else -> main.postDelayed(this, 150)
                    }
                }
            }
        }
        main.postDelayed(check, 300)
    }

    /** A new call took over the screen, so a pending "Call ended" must not close it. */
    fun cancelEnd() {
        endToken++
    }

    /** Ends the "Call ended" screen now, for example when it is tapped. */
    fun dismissEnded(ctx: Context) {
        if (CallBus.active.value?.ended == true) finishEnded(ctx.applicationContext, bringAppForward = placedHere)
    }

    private fun finishEnded(app: Context, bringAppForward: Boolean) {
        cancelEnd()
        placedHere = false
        if (bringAppForward) {
            runCatching {
                app.startActivity(
                    Intent(app, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
                )
            }
        }
        // The phone app's call screen keeps drawing while it animates closed, and this app needs a
        // moment to come up when brought forward, so the layer goes a little later.
        main.postDelayed({
            if (CallBus.active.value?.ended == true) {
                CallBus.active.value = null
                CallBus.compact.value = false
                hide()
            }
        }, 450)
    }

    /** Whether a placeholder can be replaced by Google Phone's call alert: the call screen is on and can read alerts. */
    fun canCoverCalls(ctx: Context): Boolean {
        val s = Prefs.state.value
        return s.layerEnabled && s.inCallEnabled && canShow(ctx) &&
            NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName)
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
        val app = ctx.applicationContext
        val m = mode()
        val v = view
        when {
            m == null -> remove()
            v == null -> attach(app, m)
            target(app, m).second != shownType -> {
                // A different kind of window: put the new one up first, then take the old one down,
                // so nothing underneath shows in between.
                val oldView = v
                val oldOwner = owner
                view = null
                owner = null
                attach(app, m)
                detach(oldView, oldOwner)
            }
            m != shownMode -> {
                runCatching { v.context.getSystemService(WindowManager::class.java)?.updateViewLayout(v, layout(v.context, m, shownType)) }
                shownMode = m
            }
        }
    }

    /**
     * Where the screen is drawn. The ringing screen goes in the Call buttons helper's accessibility
     * window when the helper is on: Android draws that above the phone app's Answer and Decline
     * banner, which covers ordinary "display over other apps" windows. Everything else, and the
     * ringing screen without the helper, uses the ordinary window, so the status bar and the
     * notification shade stay usable during a call.
     */
    private fun target(app: Context, m: Mode): Pair<Context, Int> {
        val justAnswered = m == Mode.IN_CALL && SystemClock.uptimeMillis() < coverTopUntil
        if (m == Mode.INCOMING || justAnswered) {
            CallButtonsService.windowContext()?.let { return it to WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY }
        }
        return app to WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
    }

    private fun remove() {
        detach(view, owner)
        view = null
        owner = null
        shownMode = null
        shownType = 0
    }

    private fun detach(v: ComposeView?, o: OverlayOwner?) {
        if (v == null) return
        runCatching { v.context.getSystemService(WindowManager::class.java)?.removeView(v) }
        o?.destroy()
    }

    @Suppress("DEPRECATION")
    private fun params(m: Mode, type: Int): WindowManager.LayoutParams {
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
            size, size, type, flags, PixelFormat.TRANSLUCENT,
        ).apply {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            title = "Dialer Themes call screen"
        }
    }

    private fun attach(app: Context, m: Mode) {
        if (view != null) return
        val (ctx, type) = target(app, m)
        if (!add(ctx, m, type) && type != WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY) {
            // The helper went away: use the ordinary window.
            add(app, m, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
        }
    }

    private fun add(ctx: Context, m: Mode, type: Int): Boolean {
        val wm = ctx.getSystemService(WindowManager::class.java) ?: return false
        val o = OverlayOwner().also { it.create() }
        val v = ComposeView(ctx).apply {
            setViewTreeLifecycleOwner(o)
            setViewTreeSavedStateRegistryOwner(o)
            setContent { OverlayContent() }
        }
        val lp = layout(ctx, m, type)
        if (runCatching { wm.addView(v, lp) }.isFailure) {
            o.destroy()
            return false
        }
        Log.i("DialerThemes", "call screen layer added: $m, ${if (type == WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY) "app" else "accessibility"} window")
        o.resume()
        view = v
        owner = o
        shownMode = m
        shownType = type
        return true
    }

    /**
     * The window's layout. The accessibility window stops above the navigation bar, so Back, Home
     * and gestures still work, and leaves room for the status bar it covers.
     */
    private fun layout(ctx: Context, m: Mode, type: Int): WindowManager.LayoutParams {
        val lp = params(m, type)
        if (type == WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY || m == Mode.BAR) {
            topSpace = 0
            return lp
        }
        val (status, nav) = systemBars(ctx)
        val wm = ctx.getSystemService(WindowManager::class.java)
        val screen = runCatching { wm!!.currentWindowMetrics.bounds.height() }.getOrDefault(ctx.resources.displayMetrics.heightPixels)
        lp.height = screen - nav
        topSpace = status
        return lp
    }

    @Volatile private var warmed = false

    /**
     * Draws the call screens once in an invisible window that takes no touches, soon after the app
     * starts. The first drawing after a start is slow (about a second on the test device), and a
     * real call would show Google's screen for that long.
     */
    fun warmUp(ctx: Context) {
        if (warmed) return
        val app = ctx.applicationContext
        main.postDelayed({
            if (warmed || view != null || CallBus.current.value != null || CallBus.active.value != null) return@postDelayed
            val (c, type) = target(app, Mode.INCOMING)
            if (type == WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY && !canShow(app)) return@postDelayed
            val wm = c.getSystemService(WindowManager::class.java) ?: return@postDelayed
            val o = OverlayOwner().also { it.create() }
            val v = ComposeView(c).apply {
                setViewTreeLifecycleOwner(o)
                setViewTreeSavedStateRegistryOwner(o)
                setContent { WarmUpContent() }
            }
            val lp = layout(c, Mode.INCOMING, type).apply {
                alpha = 0f
                flags = (flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) and
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON.inv() and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON.inv()
                title = "Dialer Themes warm-up"
            }
            if (runCatching { wm.addView(v, lp) }.isFailure) {
                o.destroy()
                return@postDelayed
            }
            warmed = true
            o.resume()
            Log.i("DialerThemes", "call screens drawn once to warm up")
            main.postDelayed({
                runCatching { wm.removeView(v) }
                o.destroy()
            }, 2_000)
        }, 1_500)
    }

    @Composable
    private fun WarmUpContent() {
        val settings by Prefs.state.collectAsState()
        val spec = Styles.byId(settings.callStyle)
        androidx.compose.foundation.layout.Box {
            InCallScreen(
                spec, CallBus.sampleActive(null), settings, states = emptyMap(), keypadHere = false,
                onEnd = {}, onControl = { _, _ -> }, onKeypad = {}, onDigit = {}, onGoogleControls = {},
            )
            IncomingScreen(spec, CallBus.sample(null), settings, false, {}, {}, {}, {}, {}, {})
        }
    }

    /** Status bar and navigation bar heights in pixels, as an app window would get them. */
    private fun systemBars(ctx: Context): Pair<Int, Int> {
        runCatching {
            val i = ctx.getSystemService(WindowManager::class.java)!!.currentWindowMetrics.windowInsets
            val s = i.getInsets(android.view.WindowInsets.Type.statusBars()).top
            val n = i.getInsets(android.view.WindowInsets.Type.navigationBars()).bottom
            if (s > 0 || n > 0) return s to n
        }
        fun dimen(name: String): Int {
            val id = ctx.resources.getIdentifier(name, "dimen", "android")
            return if (id != 0) ctx.resources.getDimensionPixelSize(id) else 0
        }
        return dimen("status_bar_height") to dimen("navigation_bar_height")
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
                    onEnd = { if (a.ended) dismissEnded(ctx) else CallActions.hangUp(ctx, a) },
                    onControl = { c, done -> if (a.ended) done(false) else CallActions.control(ctx, a, c, done) },
                    onKeypad = { open -> CallActions.keypad(ctx, a, open) },
                    onDigit = { d -> CallActions.digit(ctx, a, d) },
                    onGoogleControls = { CallActions.showGoogleControls(ctx, a) },
                    modifier = if (topSpace > 0) Modifier.background(spec.inBg)
                        .padding(top = with(LocalDensity.current) { topSpace.toDp() }) else Modifier,
                )
            }
            return
        }
        val locked = ctx.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true
        // The accessibility window gets no status bar space from Android, so it is added here.
        val top = with(LocalDensity.current) { topSpace.toDp() }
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
            modifier = if (top > 0.dp) Modifier.background(spec.inBg).padding(top = top) else Modifier,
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

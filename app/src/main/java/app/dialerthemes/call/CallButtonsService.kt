package app.dialerthemes.call

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.telecom.TelecomManager
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import app.dialerthemes.data.CallBus
import app.dialerthemes.ui.incoming.Control
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Presses the phone app's own in-call buttons behind the styled call screen, the way a person
 * would tap them: mute, speaker, keypad digits, add call, hold and record. It also reads whether
 * they are on, so the styled buttons show the real state. Google Phone stays in charge of the
 * call. It only looks at the default phone app's windows, and only while a call is showing.
 */
class CallButtonsService : AccessibilityService() {

    companion object {
        private const val TAG = "DialerThemes"
        private val main = Handler(Looper.getMainLooper())

        /**
         * Reading and pressing the phone app's buttons waits on the phone app, so it runs on its own
         * thread. On the main thread a slow phone app would freeze the styled call screen.
         */
        private val work: Handler by lazy { Handler(HandlerThread("call-buttons").apply { start() }.looper) }

        @Volatile private var instance: CallButtonsService? = null

        /** True while Android has the service running, after it is turned on in Accessibility. */
        val connected = MutableStateFlow(false)

        /** Whether each of the phone app's toggle buttons is on, for the ones whose state can be read. */
        val states = MutableStateFlow<Map<Control, Boolean>>(emptyMap())

        fun isOn(ctx: Context): Boolean {
            val am = ctx.getSystemService(AccessibilityManager::class.java) ?: return false
            val me = ComponentName(ctx, CallButtonsService::class.java)
            return am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
                .any { ComponentName.unflattenFromString(it.id) == me }
        }

        /** The page that turns the service on: its own page where Android allows it, else the Accessibility list. */
        fun settingsIntents(ctx: Context): Array<Intent> = arrayOf(
            Intent("android.settings.ACCESSIBILITY_DETAILS_SETTINGS")
                .putExtra(Intent.EXTRA_COMPONENT_NAME, ComponentName(ctx, CallButtonsService::class.java).flattenToString()),
            Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS),
        )

        /** The running service, for drawing the ringing screen in its accessibility window; null when off. */
        fun windowContext(): Context? = instance

        /** Forgets what was read during the last call. */
        fun reset() {
            states.value = emptyMap()
        }

        /**
         * Presses [control] in the phone app's call screen. If that screen is not open, [openScreen]
         * brings it up behind the styled screen and the press is retried for up to two seconds.
         * [done] gets false when the button cannot be found.
         */
        fun press(control: Control, openScreen: () -> Unit, done: (Boolean) -> Unit) {
            val s = instance ?: return done(false)
            work.post { s.withScreen(openScreen, done) { s.click(control) } }
        }

        /** Opens the phone app's in-call keypad behind the styled one, unless it is open already. */
        fun openKeypad(openScreen: () -> Unit) {
            val s = instance ?: return
            work.post { s.withScreen(openScreen, {}) { s.keypadShowing() || s.click(Control.KEYPAD) } }
        }

        /** Closes the phone app's in-call keypad, so its other buttons are back. */
        fun closeKeypad() {
            val s = instance ?: return
            work.post { if (s.keypadShowing()) s.click(Control.KEYPAD) }
        }

        /** Presses one key of the phone app's in-call keypad, which sends the tone on the call. */
        fun digit(d: Char, openScreen: () -> Unit) {
            val s = instance ?: return
            work.post { s.withScreen(openScreen, {}) { s.queueDigit(d) } }
        }

        /**
         * Checks what the phone app shows after a call ends. [done] gets, on the main thread,
         * whether its call screen is still up and whether any of its screens is (for example its
         * own dialer, once the call screen closes). Null when the service is off.
         */
        fun checkPhoneApp(done: (callScreen: Boolean, anyScreen: Boolean) -> Unit) {
            val s = instance ?: return
            work.post {
                val any = s.roots().isNotEmpty()
                val call = any && s.callScreenInFront()
                main.post { done(call, any) }
            }
        }

        /** The labels the phone app's buttons use, in full, with an optional state after them. */
        private fun label(p: String) = Regex("($p)([ ,.:].{0,14})?", RegexOption.IGNORE_CASE)

        private val LABELS = mapOf(
            Control.MUTE to label("(un)?mute( call| microphone)?|microphone"),
            Control.KEYPAD to label("(show |hide |open |close )?(keypad|dial ?pad)"),
            Control.SPEAKER to label("speaker(phone)?|loudspeaker"),
            Control.ADD to label("add( a)? call|add participant"),
            Control.HOLD to label("(un)?hold( call)?|resume( call)?|put on hold"),
            Control.RECORD to label("(start |stop )?record(ing)?( call)?"),
        )
        private val ON_WORDS = Regex("\\b(on|checked|selected|active|enabled)\\b", RegexOption.IGNORE_CASE)
        private val OFF_WORDS = Regex("\\b(off|not checked|unchecked|not selected|disabled)\\b", RegexOption.IGNORE_CASE)

        /** Class names of phone apps' call screens, for example com.android.incallui.InCallActivity. */
        private val CALL_SCREEN = Regex("incall", RegexOption.IGNORE_CASE)
    }

    private class Found(val node: AccessibilityNodeInfo, val on: Boolean?)

    private val pendingDigits = ArrayDeque<Char>()
    private var draining = false
    private var lastKeypadPress = 0L
    private val refreshTask = Runnable { refresh() }

    /** The class of the phone app's screen that last came to the front, for example its InCallActivity. */
    @Volatile private var frontClass: String? = null

    override fun onServiceConnected() {
        instance = this
        connected.value = true
        dialerPackage()?.let(::watch)
        Log.i(TAG, "call buttons connected, phone app ${dialerPackage()}")
        OverlayController.warmUp(this)
    }

    override fun onUnbind(intent: Intent?): Boolean {
        gone()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        gone()
        super.onDestroy()
    }

    private fun gone() {
        if (instance === this) instance = null
        connected.value = false
        work.removeCallbacks(refreshTask)
    }

    override fun onInterrupt() {}

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            event.className?.toString()?.takeIf { it.isNotBlank() }?.let { frontClass = it }
        }
        if (CallBus.active.value == null) return
        work.removeCallbacks(refreshTask)
        work.postDelayed(refreshTask, 250)
    }

    /** True unless the phone app's screen in front is known to be something other than its call screen. */
    private fun callScreenInFront(): Boolean {
        val c = frontClass ?: return true
        return CALL_SCREEN.containsMatchIn(c)
    }

    /** Reads the on or off state of the phone app's buttons into [states]. */
    private fun refresh() {
        if (CallBus.active.value == null) {
            states.value = emptyMap()
            return
        }
        // While the phone app's screen is closed, or a button is hidden by its keypad, keep what was read last.
        val read = scan().mapNotNull { (c, f) -> f.on?.let { c to it } }.toMap()
        if (read.isEmpty()) return
        val merged = states.value + read
        if (merged != states.value) states.value = merged
    }

    private fun refreshSoon() {
        work.removeCallbacks(refreshTask)
        work.postDelayed(refreshTask, 300)
    }

    /**
     * Runs [action] in the phone app's call screen, opening that screen first if it is not showing.
     * Runs on the work thread; [openScreen] and [done] run on the main thread.
     */
    private fun withScreen(openScreen: () -> Unit, done: (Boolean) -> Unit, action: () -> Boolean) {
        if (roots().isNotEmpty()) {
            val ok = action()
            if (ok) refreshSoon()
            main.post { done(ok) }
            return
        }
        Log.i(TAG, "phone app's call screen is not showing; opening it behind the styled screen")
        main.post { openScreen() }
        var tries = 0
        val retry = object : Runnable {
            override fun run() {
                if (roots().isNotEmpty() && action()) {
                    refreshSoon()
                    main.post { done(true) }
                } else if (++tries >= 14) {
                    main.post { done(false) }
                } else {
                    work.postDelayed(this, 150)
                }
            }
        }
        work.postDelayed(retry, 150)
    }

    private fun click(c: Control): Boolean {
        val f = scan(c)[c]
        if (f == null) {
            Log.i(TAG, "the phone app shows no ${c.label} button; it shows: ${describe()}")
            return false
        }
        val ok = f.node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        if (c == Control.KEYPAD) lastKeypadPress = System.currentTimeMillis()
        Log.i(TAG, "pressed the phone app's ${c.label} button: $ok")
        return ok
    }

    private fun queueDigit(d: Char): Boolean {
        pendingDigits.addLast(d)
        if (!draining) drain(0)
        return true
    }

    /** Presses the queued keys in order, opening the phone app's keypad first when it is closed. */
    private fun drain(tries: Int) {
        draining = true
        val d = pendingDigits.firstOrNull()
        if (d == null) {
            draining = false
            return
        }
        val key = findDigit(d)
        if (key != null) {
            key.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            pendingDigits.removeFirst()
            drain(0)
            return
        }
        if (tries >= 10) {
            Log.i(TAG, "the phone app's keypad did not open; dropped ${pendingDigits.size} keys")
            pendingDigits.clear()
            draining = false
            return
        }
        if (System.currentTimeMillis() - lastKeypadPress > 1500) click(Control.KEYPAD)
        work.postDelayed({ drain(tries + 1) }, 200)
    }

    private fun keypadShowing() = findDigit('5') != null && findDigit('0') != null

    private fun findDigit(d: Char): AccessibilityNodeInfo? {
        val desc = when (d) {
            '*' -> Regex("\\*|star|asterisk", RegexOption.IGNORE_CASE)
            '#' -> Regex("#|pound|hash", RegexOption.IGNORE_CASE)
            else -> Regex("$d([ ,].{0,12})?")
        }
        var hit: AccessibilityNodeInfo? = null
        for (root in roots()) {
            walk(root) { n ->
                if (!n.isEditable && onScreen(n)) {
                    val t = n.text?.toString()?.trim()
                    val cd = n.contentDescription?.toString()?.trim()
                    if (t == d.toString() || (cd != null && desc.matches(cd))) hit = clickableOf(n)
                }
                hit == null
            }
            if (hit != null) break
        }
        return hit
    }

    /** Finds the phone app's buttons for [only], or for every control when it is null. */
    private fun scan(only: Control? = null): Map<Control, Found> {
        val out = LinkedHashMap<Control, Found>()
        val wanted = if (only == null) Control.entries else listOf(only)
        for (root in roots()) {
            walk(root) { n ->
                if (!n.isEditable && onScreen(n)) {
                    val labels = listOfNotNull(n.text, n.contentDescription).map { it.toString().trim() }.filter { it.length in 1..40 }
                    for (c in wanted) {
                        if (c in out) continue
                        val label = labels.firstOrNull { LABELS.getValue(c).matches(it) } ?: continue
                        val target = clickableOf(n) ?: continue
                        // Read the button again from the phone app, so its on or off state is current.
                        target.refresh()
                        if (n !== target) n.refresh()
                        val now = listOfNotNull(n.text, n.contentDescription).map { it.toString().trim() }
                            .firstOrNull { LABELS.getValue(c).matches(it) } ?: label
                        out[c] = Found(target, stateOf(c, target, now) ?: stateOf(c, n, now))
                    }
                }
                out.size < wanted.size
            }
        }
        return out
    }

    /** On or off from the button itself: checked, its state text, or a label like "Unmute"; null when unknown. */
    private fun stateOf(c: Control, n: AccessibilityNodeInfo, label: String): Boolean? {
        if (n.isCheckable) return n.isChecked
        val state = n.stateDescription?.toString()
        if (state != null) {
            if (OFF_WORDS.containsMatchIn(state)) return false
            if (ON_WORDS.containsMatchIn(state)) return true
        }
        val l = label.lowercase()
        when (c) {
            Control.MUTE -> if (l.startsWith("unmute")) return true
            Control.HOLD -> if (l.startsWith("unhold") || l.startsWith("resume")) return true
            Control.RECORD -> if (l.startsWith("stop") || l.startsWith("recording")) return true
            else -> {}
        }
        return if (n.isSelected) true else null
    }

    /**
     * Whether the node is laid out on the screen. Android reports every node under the styled
     * call screen as not visible to the user, because that screen covers it, so this checks the
     * node's position instead. Views that are hidden or gone are not reported at all.
     */
    private fun onScreen(n: AccessibilityNodeInfo): Boolean {
        val r = Rect()
        n.getBoundsInScreen(r)
        val dm = resources.displayMetrics
        return !r.isEmpty && Rect.intersects(r, Rect(0, 0, dm.widthPixels, dm.heightPixels))
    }

    /** The node itself, or the nearest parent within three levels, that can be tapped. */
    private fun clickableOf(n: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var x: AccessibilityNodeInfo? = n
        repeat(3) {
            val cur = x ?: return null
            if (cur.isClickable) return cur.takeIf { it.isEnabled }
            x = cur.parent
        }
        return null
    }

    private fun walk(root: AccessibilityNodeInfo, visit: (AccessibilityNodeInfo) -> Boolean) {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.addLast(root)
        var seen = 0
        while (queue.isNotEmpty() && seen < 1500) {
            val n = queue.removeFirst()
            seen++
            if (!visit(n)) return
            for (i in 0 until n.childCount) n.getChild(i)?.let(queue::addLast)
        }
    }

    /** For the log when a button is missing: the phone app's windows and the labels in them. */
    private fun describe(): String {
        val pkg = dialerPackage()
        val wins = runCatching { windows }.getOrNull().orEmpty().joinToString { w ->
            "${w.title}(${w.root?.packageName ?: "no root"})"
        }
        val labels = ArrayList<String>()
        for (root in roots()) {
            walk(root) { n ->
                val l = (n.text ?: n.contentDescription)?.toString()?.trim()
                if (!l.isNullOrEmpty()) labels += l + (if (n.isClickable) "*" else "") + (if (onScreen(n)) "" else "(off screen)")
                labels.size < 60
            }
        }
        return "phone app $pkg; windows [$wins]; labels $labels"
    }

    private fun dialerPackage(): String? =
        runCatching { getSystemService(TelecomManager::class.java)?.defaultDialerPackage }.getOrNull()

    /** The phone app's windows on screen, including ones under the styled call screen. */
    private fun roots(): List<AccessibilityNodeInfo> {
        val pkg = dialerPackage() ?: return emptyList()
        watch(pkg)
        val out = ArrayList<AccessibilityNodeInfo>()
        runCatching { windows }.getOrNull()?.forEach { w ->
            w.root?.takeIf { it.packageName == pkg }?.let(out::add)
        }
        if (out.isEmpty()) rootInActiveWindow?.takeIf { it.packageName == pkg }?.let(out::add)
        return out
    }

    /** Limits events to the default phone app, which is Google Phone on a normal setup. */
    private fun watch(pkg: String) {
        val info = serviceInfo ?: return
        if (info.packageNames?.toList() == listOf(pkg)) return
        info.packageNames = arrayOf(pkg)
        serviceInfo = info
    }
}

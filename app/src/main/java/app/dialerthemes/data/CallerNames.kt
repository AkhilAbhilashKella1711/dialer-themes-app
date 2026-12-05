package app.dialerthemes.data

import android.content.Context
import android.content.SharedPreferences

/**
 * Names Google Phone showed for numbers that are not in your contacts (Google caller ID,
 * business names, "Suspected spam caller"). Android's call log does not keep these names,
 * so the app remembers them from Google Phone's call alerts and shows them in Recents and
 * on the keypad.
 */
object CallerNames {
    /** [number] is the number as Google Phone gave it, with its country code; null for names kept before 1.3. */
    data class Entry(val name: String, val spam: Boolean, val number: String? = null)

    private const val MAX = 500
    private var sp: SharedPreferences? = null
    private var numbersSp: SharedPreferences? = null

    private fun prefs(ctx: Context): SharedPreferences =
        sp ?: ctx.applicationContext.getSharedPreferences("caller_names", Context.MODE_PRIVATE).also { sp = it }

    /** The full number for each key, so a match on the keypad calls the number itself, not its last 10 digits. */
    private fun numbers(ctx: Context): SharedPreferences =
        numbersSp ?: ctx.applicationContext.getSharedPreferences("caller_numbers", Context.MODE_PRIVATE).also { numbersSp = it }

    fun key(number: String): String? = number.filter(Char::isDigit).takeLast(10).takeIf { it.length >= 5 }

    /** True when [name] is a real name rather than a number or a placeholder. */
    fun isRealName(name: String?): Boolean {
        if (name.isNullOrBlank()) return false
        if (name.count(Char::isDigit) >= 5 && name.none(Char::isLetter)) return false
        val n = name.trim().lowercase()
        return n != "unknown caller" && n != "unknown" && n != "private number" && n != "no caller id"
    }

    fun put(ctx: Context, number: String?, name: String, spam: Boolean) {
        val k = number?.let(::key) ?: return
        if (!isRealName(name)) return
        val p = prefs(ctx)
        if (p.all.size > MAX) clear(ctx)
        p.edit().putString(k, (if (spam) "1|" else "0|") + name.trim()).apply()
        numbers(ctx).edit().putString(k, number.trim()).apply()
    }

    fun get(ctx: Context, number: String?): Entry? {
        val k = number?.let(::key) ?: return null
        val v = prefs(ctx).getString(k, null) ?: return null
        val full = numbers(ctx).getString(k, null)
        val bar = v.indexOf('|')
        if (bar < 0) return Entry(v, false, full)
        return Entry(v.substring(bar + 1), v.startsWith("1"), full)
    }

    fun clear(ctx: Context) {
        prefs(ctx).edit().clear().apply()
        numbers(ctx).edit().clear().apply()
    }

    /** Every remembered number (last 10 digits) with its name. */
    fun all(ctx: Context): List<Pair<String, Entry>> =
        prefs(ctx).all.keys.mapNotNull { k -> get(ctx, k)?.let { k to it } }

    fun count(ctx: Context): Int = prefs(ctx).all.size
}

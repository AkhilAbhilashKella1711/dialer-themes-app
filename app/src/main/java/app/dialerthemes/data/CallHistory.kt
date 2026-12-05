package app.dialerthemes.data

import android.content.Context
import java.io.File
import java.util.concurrent.Executors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * This app's own list of calls, for the Play build. Google Play lets only the default phone app
 * read Android's call log, so the app keeps the calls it sees ring, start and end while it runs.
 * Kept only on this phone, in the app's private storage.
 */
object CallHistory {
    private const val FILE = "call_history.json"
    private const val MAX = 500

    private val lock = Any()
    private var calls: MutableList<RecentCall>? = null
    private val writer = Executors.newSingleThreadExecutor()

    private val _changes = MutableStateFlow(0)
    /** Goes up each time the list changes, so open screens can reload it. */
    val changes: StateFlow<Int> = _changes

    private fun file(ctx: Context) = File(ctx.applicationContext.filesDir, FILE)

    private fun loaded(ctx: Context): MutableList<RecentCall> = calls ?: run {
        val out = ArrayList<RecentCall>()
        runCatching {
            val f = file(ctx)
            if (f.exists()) {
                val a = JSONArray(f.readText())
                for (i in 0 until a.length()) {
                    val o = a.getJSONObject(i)
                    out += RecentCall(
                        id = o.getLong("id"), name = o.optString("name").takeIf { it.isNotBlank() },
                        number = o.optString("number"), type = o.getInt("type"),
                        date = o.getLong("date"), durationSec = o.optLong("duration"),
                    )
                }
            }
        }
        out.sortByDescending { it.date }
        out.also { calls = it }
    }

    private fun save(ctx: Context, list: List<RecentCall>) {
        val a = JSONArray()
        list.forEach { r ->
            a.put(
                JSONObject()
                    .put("id", r.id).put("name", r.name.orEmpty()).put("number", r.number)
                    .put("type", r.type).put("date", r.date).put("duration", r.durationSec),
            )
        }
        val text = a.toString()
        val f = file(ctx)
        writer.execute {
            runCatching {
                val tmp = File(f.parentFile, "$FILE.tmp")
                tmp.writeText(text)
                tmp.renameTo(f)
            }
        }
        _changes.value++
    }

    /** Newest first. */
    fun all(ctx: Context, limit: Int = MAX): List<RecentCall> = synchronized(lock) { loaded(ctx).take(limit) }

    fun add(ctx: Context, name: String?, number: String, type: Int, date: Long, durationSec: Long) = synchronized(lock) {
        val list = loaded(ctx)
        var id = date
        while (list.any { it.id == id }) id++
        list += RecentCall(id, name?.takeIf { it.isNotBlank() }, number, type, date, durationSec)
        list.sortByDescending { it.date }
        while (list.size > MAX) list.removeAt(list.lastIndex)
        save(ctx, list.toList())
    }

    /** Returns how many were deleted. */
    fun delete(ctx: Context, ids: List<Long>): Int = synchronized(lock) {
        val list = loaded(ctx)
        val gone = ids.toSet()
        val before = list.size
        list.removeAll { it.id in gone }
        val n = before - list.size
        if (n > 0) save(ctx, list.toList())
        n
    }
}

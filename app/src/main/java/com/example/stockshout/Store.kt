package com.example.stockshout

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class Alert(
    val id: Long, val symbol: String, val name: String, val key: String,
    val target: Double, val above: Boolean,
    val last: Double, val fired: Boolean,
    // Band alerts only: step > 0, target is the last announced level, until is the closing time
    val step: Double = 0.0, val until: Long = 0L
)

object Store {
    private fun prefs(c: Context) = c.getSharedPreferences("shout", Context.MODE_PRIVATE)

    fun token(c: Context): String = prefs(c).getString("token", "") ?: ""
    fun setToken(c: Context, t: String) = prefs(c).edit().putString("token", t).apply()

    @Synchronized
    fun alerts(c: Context): List<Alert> {
        val a = JSONArray(prefs(c).getString("alerts", "[]"))
        return (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            Alert(o.getLong("id"), o.getString("symbol"), o.getString("name"), o.getString("key"),
                o.getDouble("target"), o.getBoolean("above"), o.getDouble("last"), o.getBoolean("fired"),
                o.optDouble("step", 0.0), o.optLong("until", 0L))
        }
    }

    private fun save(c: Context, list: List<Alert>) {
        val a = JSONArray()
        list.forEach {
            a.put(JSONObject().put("id", it.id).put("symbol", it.symbol).put("name", it.name)
                .put("key", it.key).put("target", it.target).put("above", it.above)
                .put("last", it.last).put("fired", it.fired)
                .put("step", it.step).put("until", it.until))
        }
        prefs(c).edit().putString("alerts", a.toString()).apply()
    }

    @Synchronized fun add(c: Context, a: Alert) = save(c, alerts(c) + a)
    @Synchronized fun remove(c: Context, id: Long) = save(c, alerts(c).filter { it.id != id })
    // Writes only if the user has not modified the alert in the meantime
    @Synchronized fun update(c: Context, old: Alert, new: Alert): Boolean {
        val list = alerts(c)
        if (old !in list) return false
        save(c, list.map { if (it == old) new else it })
        return true
    }
}

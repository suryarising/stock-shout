package com.example.stockshout

import android.util.JsonReader
import org.json.JSONObject
import java.io.InputStream
import java.io.PushbackInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.OffsetDateTime
import java.util.zip.GZIPInputStream

object Upstox {
    private fun open(url: String): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10000
        c.readTimeout = 20000
        return c
    }

    /** Last traded price for each instrument key. */
    fun prices(token: String, keys: List<String>): Map<String, Double> {
        val q = URLEncoder.encode(keys.joinToString(","), "UTF-8")
        val c = open("https://api.upstox.com/v3/market-quote/ltp?instrument_key=$q")
        c.setRequestProperty("Accept", "application/json")
        c.setRequestProperty("Authorization", "Bearer $token")
        try {
            if (c.responseCode == 401) throw Exception("Upstox token rejected")
            if (c.responseCode != 200) throw Exception("Upstox error ${c.responseCode}")
            val data = JSONObject(c.inputStream.bufferedReader().readText()).getJSONObject("data")
            val out = HashMap<String, Double>()
            data.keys().forEach {
                val o = data.getJSONObject(it)
                val p = o.getDouble("last_price")
                if (p > 0) out[o.getString("instrument_token")] = p
            }
            return out
        } finally {
            c.disconnect()
        }
    }

    /** Price now minus price 5 minutes ago. The flag is true if less than 5 minutes of trading exist. */
    fun recentMove(token: String, key: String, price: Double): Pair<Double, Boolean>? {
        val k = URLEncoder.encode(key, "UTF-8")
        val c = open("https://api.upstox.com/v3/historical-candle/intraday/$k/minutes/1")
        c.connectTimeout = 3000
        c.readTimeout = 3000
        c.setRequestProperty("Accept", "application/json")
        c.setRequestProperty("Authorization", "Bearer $token")
        return try {
            val candles = JSONObject(c.inputStream.bufferedReader().readText())
                .getJSONObject("data").getJSONArray("candles")
            // Each candle: [time, open, high, low, close, volume, oi]
            val sorted = (0 until candles.length()).map { candles.getJSONArray(it) }
                .map { OffsetDateTime.parse(it.getString(0)).toEpochSecond() to it }
                .sortedBy { it.first }
            val cutoff = System.currentTimeMillis() / 1000 - 300
            // Last 1-minute candle that had closed by 5 minutes ago
            val past = sorted.lastOrNull { it.first + 60 <= cutoff }
            when {
                past != null -> (price - past.second.getDouble(4)) to false
                sorted.isNotEmpty() -> (price - sorted.first().second.getDouble(1)) to true
                else -> null
            }
        } catch (e: Exception) {
            null // the alert still speaks without the candle part
        } finally {
            c.disconnect()
        }
    }

    /** Looks up an NSE symbol such as DIXON. Returns (instrument key, company name). */
    fun find(symbol: String): Pair<String, String>? {
        val c = open("https://assets.upstox.com/market-quote/instruments/exchange/NSE.json.gz")
        try {
            val raw = PushbackInputStream(c.inputStream, 2)
            val head = ByteArray(2)
            val n = raw.read(head)
            if (n > 0) raw.unread(head, 0, n)
            val gz = n == 2 && head[0] == 0x1f.toByte() && head[1] == 0x8b.toByte()
            val stream: InputStream = if (gz) GZIPInputStream(raw) else raw
            JsonReader(stream.reader()).use { r ->
                r.beginArray()
                while (r.hasNext()) {
                    var segment = ""; var sym = ""; var key = ""; var name = ""
                    r.beginObject()
                    while (r.hasNext()) {
                        when (r.nextName()) {
                            "segment" -> segment = r.nextString()
                            "trading_symbol" -> sym = r.nextString()
                            "instrument_key" -> key = r.nextString()
                            "name" -> name = r.nextString()
                            else -> r.skipValue()
                        }
                    }
                    r.endObject()
                    if (segment == "NSE_EQ" && sym.equals(symbol, true)) return key to name
                }
            }
            return null
        } finally {
            c.disconnect()
        }
    }
}

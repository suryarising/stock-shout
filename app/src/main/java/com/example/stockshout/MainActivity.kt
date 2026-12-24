package com.example.stockshout

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.*
import android.text.InputType
import android.widget.*
import java.util.Calendar
import java.util.TimeZone
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private lateinit var list: LinearLayout
    private lateinit var speaker: Speaker
    private val ui = Handler(Looper.getMainLooper())

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        speaker = Speaker(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 40, 40, 40)
        }
        fun field(hint: String, type: Int) = EditText(this).also {
            it.hint = hint; it.inputType = type; root.addView(it)
        }
        fun button(label: String, action: () -> Unit) = Button(this).also {
            it.text = label; it.setOnClickListener { action() }; root.addView(it)
        }

        val token = field("Upstox Analytics Token",
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        token.setText(Store.token(this))
        val symbol = field("NSE symbol, e.g. DIXON",
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS)
        val target = field("Alert price, e.g. 12500",
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)

        val step = field("Band points, e.g. 25 (for band alert)",
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)

        button("Add price alert") {
            val t = token.text.toString().trim()
            val s = symbol.text.toString().trim().uppercase()
            val price = target.text.toString().toDoubleOrNull()
            if (t.isEmpty() || s.isEmpty() || price == null) toast("Fill token, symbol and price")
            else {
                Store.setToken(this, t)
                toast("Looking up $s...")
                add(t, s, price, 0.0)
            }
        }
        button("Add band alert") {
            val t = token.text.toString().trim()
            val s = symbol.text.toString().trim().uppercase()
            val points = step.text.toString().toDoubleOrNull()
            if (t.isEmpty() || s.isEmpty() || points == null || points <= 0) toast("Fill token, symbol and band points")
            else {
                Store.setToken(this, t)
                toast("Looking up $s...")
                // The price box is the optional starting price; empty means the current price
                add(t, s, target.text.toString().toDoubleOrNull(), points)
            }
        }
        button("Test voice") { speaker.say("Dixon Technologies reached 12500. Up 30 points in the last 5 minutes.", 1) }
        button("Stop watching") { stopService(Intent(this, AlertService::class.java)) }
        button("Start watching") { start() }

        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(list)
        setContentView(ScrollView(this).apply { addView(root) })

        if (Build.VERSION.SDK_INT >= 33)
            requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 1)
    }

    private fun add(token: String, symbol: String, price: Double?, step: Double) = thread {
        try {
            val (key, name) = Upstox.find(symbol) ?: throw Exception("Symbol $symbol not found")
            val now = Upstox.prices(token, listOf(key))[key] ?: throw Exception("No price available")
            val target = price ?: now
            if (step == 0.0 && now == target) throw Exception("Price is already ${fmt(target)}")
            Store.add(applicationContext, Alert(System.currentTimeMillis(), symbol, name, key,
                target, target > now, now, false, step, if (step > 0) closingTime() else 0L))
            ui.post { toast("$name is at ${fmt(now)}. Alert set."); start() }
        } catch (e: Exception) {
            ui.post { toast(e.message ?: "Something went wrong") }
        }
    }

    // Next 3:30 PM India time on a weekday
    private fun closingTime(): Long {
        val t = Calendar.getInstance(TimeZone.getTimeZone("Asia/Kolkata"))
        val now = t.timeInMillis
        t.set(Calendar.HOUR_OF_DAY, 15)
        t.set(Calendar.MINUTE, 30)
        t.set(Calendar.SECOND, 0)
        while (t.timeInMillis <= now || t.get(Calendar.DAY_OF_WEEK) == Calendar.SATURDAY ||
            t.get(Calendar.DAY_OF_WEEK) == Calendar.SUNDAY) t.add(Calendar.DAY_OF_MONTH, 1)
        return t.timeInMillis
    }

    private fun menu(a: Alert) {
        AlertDialog.Builder(this)
            .setTitle(a.symbol)
            .setPositiveButton("Modify") { _, _ -> modify(a) }
            .setNegativeButton("Delete") { _, _ -> Store.remove(this, a.id) }
            .setNeutralButton("Cancel", null)
            .show()
    }

    private fun modify(a: Alert) {
        val band = a.step > 0
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setText(fmt(if (band) a.step else a.target))
        }
        AlertDialog.Builder(this)
            .setTitle(if (band) "${a.symbol}: band points" else "${a.symbol}: alert price")
            .setView(input)
            .setPositiveButton("Save") { _, _ ->
                val v = input.text.toString().toDoubleOrNull()
                // Read again: the price may have moved while the dialog was open
                val cur = Store.alerts(this).find { it.id == a.id }
                if (v == null || v <= 0 || cur == null) toast("Not changed")
                else {
                    val changed = if (band) cur.copy(step = v, fired = false, until = closingTime())
                        else cur.copy(target = v, above = v > cur.last, fired = false)
                    if (!band && v == cur.last) toast("Price is already ${fmt(v)}")
                    else if (Store.update(this, cur, changed)) start()
                    else toast("Price just changed, please try again")
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun start() {
        startForegroundService(Intent(this, AlertService::class.java))
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private val refresh = object : Runnable {
        override fun run() {
            list.removeAllViews()
            Store.alerts(this@MainActivity).forEach { a ->
                list.addView(TextView(this@MainActivity).apply {
                    val state = if (a.fired) "DONE" else if (a.above) "waiting to rise" else "waiting to fall"
                    text = if (a.step > 0)
                        "${a.symbol}  band ${fmt(a.step)}  level ${fmt(a.target)}  last ${fmt(a.last)}\n" +
                            (if (a.fired) "CLOSED" else "watching") + " (long-press to modify or delete)"
                    else "${a.symbol}  target ${fmt(a.target)}  last ${fmt(a.last)}\n$state (long-press to modify or delete)"
                    textSize = 17f
                    setPadding(0, 30, 0, 30)
                    setOnLongClickListener { menu(a); true }
                })
            }
            ui.postDelayed(this, 2000)
        }
    }

    override fun onResume() { super.onResume(); ui.post(refresh) }
    override fun onPause() { ui.removeCallbacks(refresh); super.onPause() }
    override fun onDestroy() { speaker.close(); super.onDestroy() }
}

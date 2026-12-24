package com.example.stockshout

import android.app.Activity
import android.content.Intent
import android.os.*
import android.text.InputType
import android.widget.*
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

        button("Add alert") {
            val t = token.text.toString().trim()
            val s = symbol.text.toString().trim().uppercase()
            val price = target.text.toString().toDoubleOrNull()
            if (t.isEmpty() || s.isEmpty() || price == null) toast("Fill all three boxes")
            else {
                Store.setToken(this, t)
                toast("Looking up $s...")
                add(t, s, price)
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

    private fun add(token: String, symbol: String, target: Double) = thread {
        try {
            val (key, name) = Upstox.find(symbol) ?: throw Exception("Symbol $symbol not found")
            val now = Upstox.prices(token, listOf(key))[key] ?: throw Exception("No price available")
            if (now == target) throw Exception("Price is already ${fmt(target)}")
            Store.add(applicationContext, Alert(System.currentTimeMillis(), symbol, name, key,
                target, target > now, now, false))
            ui.post { toast("$name is at ${fmt(now)}. Alert set."); start() }
        } catch (e: Exception) {
            ui.post { toast(e.message ?: "Something went wrong") }
        }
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
                    text = "${a.symbol}  target ${fmt(a.target)}  last ${fmt(a.last)}\n$state (long-press to delete)"
                    textSize = 17f
                    setPadding(0, 30, 0, 30)
                    setOnLongClickListener { Store.remove(this@MainActivity, a.id); true }
                })
            }
            ui.postDelayed(this, 2000)
        }
    }

    override fun onResume() { super.onResume(); ui.post(refresh) }
    override fun onPause() { ui.removeCallbacks(refresh); super.onPause() }
    override fun onDestroy() { speaker.close(); super.onDestroy() }
}

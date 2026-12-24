package com.example.stockshout

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.*
import java.util.Calendar
import java.util.TimeZone

class AlertService : Service() {
    private val thread = HandlerThread("poll")
    private lateinit var handler: Handler
    private lateinit var speaker: Speaker
    private lateinit var wake: PowerManager.WakeLock
    private var errorSpoken = false
    private var failures = 0
    private var idle = false

    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("watch", "Watching", NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel("hit", "Price hit", NotificationManager.IMPORTANCE_HIGH))
        speaker = Speaker(this)
        wake = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "shout:poll")
        thread.start()
        handler = Handler(thread.looper)
    }

    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        val n = note("watch", "Watching your alerts")
        if (Build.VERSION.SDK_INT >= 34)
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(1, n)
        handler.removeCallbacks(poll)
        handler.post(poll)
        return START_STICKY
    }

    private fun note(channel: String, text: String): Notification =
        Notification.Builder(this, channel)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle("Stock Shout")
            .setContentText(text)
            .setContentIntent(PendingIntent.getActivity(this, 0,
                Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            .build()

    private fun show(id: Int, channel: String, text: String) =
        getSystemService(NotificationManager::class.java).notify(id, note(channel, text))

    // Monday to Friday, 9:15 to 15:40 India time (exchange holidays not checked)
    private fun marketOpen(): Boolean {
        val t = Calendar.getInstance(TimeZone.getTimeZone("Asia/Kolkata"))
        val day = t.get(Calendar.DAY_OF_WEEK)
        val min = t.get(Calendar.HOUR_OF_DAY) * 60 + t.get(Calendar.MINUTE)
        return day != Calendar.SATURDAY && day != Calendar.SUNDAY && min in 555..940
    }

    private val poll = object : Runnable {
        override fun run() {
            val now = System.currentTimeMillis()
            Store.alerts(this@AlertService)
                .filter { !it.fired && it.step > 0 && now >= it.until }
                .forEach { Store.update(this@AlertService, it, it.copy(fired = true)) }
            val active = Store.alerts(this@AlertService).filter { !it.fired }
            if (active.isEmpty()) {
                // Stay alive long enough to finish speaking; a new alert cancels this wait
                if (idle) stopSelf() else { idle = true; handler.postDelayed(this, 30_000) }
                return
            }
            idle = false
            var delay = 30_000L
            if (marketOpen()) {
                delay = 3_000L
                if (!wake.isHeld) wake.acquire(7 * 60 * 60 * 1000L)
                check(active)
            } else {
                if (wake.isHeld) wake.release()
                show(1, "watch", "Market closed. Waiting.")
            }
            // Note: while the phone sleeps, the wait outside market hours can stretch
            handler.postDelayed(this, delay)
        }
    }

    private fun check(active: List<Alert>) {
        try {
            val prices = Upstox.prices(Store.token(this), active.map { it.key }.distinct())
            failures = 0
            errorSpoken = false
            for (a in active) {
                val p = prices[a.key] ?: continue
                if (a.step > 0) {
                    checkBand(a, p)
                    continue
                }
                val hit = if (a.above) p >= a.target else p <= a.target
                if (!Store.update(this, a, a.copy(last = p, fired = hit))) continue
                if (hit) {
                    val move = Upstox.recentMove(Store.token(this), a.key, p)
                    val candle = if (move == null) "" else {
                        val (diff, sinceOpen) = move
                        val way = if (diff >= 0) "Up" else "Down"
                        val span = if (sinceOpen) "since market open" else "in the last 5 minutes"
                        " $way ${Math.round(Math.abs(diff))} points $span."
                    }
                    val text = "${a.name} reached ${fmt(a.target)}.$candle"
                    speaker.say(text)
                    show(a.id.toInt(), "hit", text)
                }
            }
            show(1, "watch", "Watching ${active.size} alert(s)")
        } catch (e: Exception) {
            show(1, "watch", "Problem: ${e.message}")
            if (++failures >= 10 && !errorSpoken) {
                speaker.say("Stock alerts are not working. Please check the app.", 1)
                errorSpoken = true
            }
        }
    }

    private fun checkBand(a: Alert, p: Double) {
        // Whole bands moved since the last announced level (negative when falling)
        val bands = ((p - a.target) / a.step + if (p >= a.target) 1e-9 else -1e-9).toInt()
        val level = a.target + bands * a.step
        if (!Store.update(this, a, a.copy(last = p, target = level)) || bands == 0) return
        val name = if (a.symbol.length > 4) a.symbol.lowercase().replaceFirstChar { it.uppercase() } else a.symbol
        val way = if (bands > 0) "rose" else "crashes"
        val text = "$name $way ${fmt(Math.abs(bands) * a.step)} points and reached ${fmt(level)}."
        speaker.say(text)
        show(a.id.toInt(), "hit", text)
    }

    override fun onDestroy() {
        handler.removeCallbacks(poll)
        thread.quitSafely()
        if (wake.isHeld) wake.release()
        // Let any speech that is still queued finish
        Handler(Looper.getMainLooper()).postDelayed({ speaker.close() }, 30_000)
        super.onDestroy()
    }
}

fun fmt(v: Double): String = if (v % 1.0 == 0.0) v.toLong().toString() else String.format("%.2f", v)

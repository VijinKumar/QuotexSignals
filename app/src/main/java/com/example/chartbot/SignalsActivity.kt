package com.example.chartbot

import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.OffsetDateTime
import kotlin.concurrent.thread

/** Shows the signals produced by the GitHub Actions Telegram bot (signal-bot/state.json). */
class SignalsActivity : ComponentActivity() {

    private val stateUrl =
        "https://raw.githubusercontent.com/VijinKumar/QuotexSignals/main/signal-bot/state.json"
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var statusTv: TextView
    private lateinit var pairTv: TextView
    private lateinit var dirTv: TextView
    private lateinit var timerTv: TextView
    private lateinit var infoTv: TextView
    private lateinit var recordTv: TextView
    private lateinit var historyBox: LinearLayout
    private var expiryMs = 0L
    private var lastKey: String? = null
    private var firstLoad = true
    private var running = false

    private val pollTask = object : Runnable {
        override fun run() {
            if (!running) return
            refresh()
            handler.postDelayed(this, 15000)
        }
    }

    private val tickTask = object : Runnable {
        override fun run() {
            if (!running) return
            if (expiryMs > 0) {
                val left = (expiryMs - System.currentTimeMillis()) / 1000
                timerTv.text = if (left > 0) "Timer  %d:%02d".format(left / 60, left % 60) else "Waiting for result..."
            } else {
                timerTv.text = ""
            }
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.parseColor("#080E1C")
        window.navigationBarColor = Color.parseColor("#080E1C")
        val pad = Ui.dp(this, 20)

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#080E1C"))
            setPadding(pad, Ui.dp(this@SignalsActivity, 40), pad, pad)
        }
        col.addView(Ui.text(this, "LIVE SIGNALS", 22f, Ui.CYAN, true))
        statusTv = Ui.text(this, "Loading...", 11f, Ui.MUTED)
        col.addView(statusTv)

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = Ui.rounded(this@SignalsActivity, Ui.CARD, 18, Ui.CARD_STROKE)
            setPadding(pad, pad, pad, pad)
        }
        pairTv = Ui.text(this, "No active signal", 20f, Ui.TEXT, true)
        dirTv = Ui.text(this, "", 30f, Ui.GREEN, true)
        timerTv = Ui.text(this, "", 16f, Ui.AMBER, true)
        infoTv = Ui.text(this, "Bot is scanning 22 pairs on 2m / 5m / 15m", 12f, Ui.MUTED)
        for (v in listOf(pairTv, dirTv, timerTv, infoTv)) {
            v.gravity = Gravity.CENTER
            card.addView(v, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Ui.dp(this@SignalsActivity, 6) })
        }
        col.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Ui.dp(this@SignalsActivity, 16) })

        recordTv = Ui.text(this, "Record  -", 14f, Ui.TEXT, true)
        col.addView(recordTv, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Ui.dp(this@SignalsActivity, 16) })
        col.addView(Ui.text(this, "LAST TRADES", 11f, Ui.MUTED, true),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = Ui.dp(this@SignalsActivity, 10) })
        historyBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(historyBox)

        setContentView(ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#080E1C"))
            addView(col)
        })
    }

    override fun onResume() {
        super.onResume()
        running = true
        handler.post(pollTask)
        handler.post(tickTask)
    }

    override fun onPause() {
        super.onPause()
        running = false
        handler.removeCallbacksAndMessages(null)
    }

    private fun refresh() {
        thread {
            try {
                val c = URL("$stateUrl?t=${System.currentTimeMillis()}").openConnection() as HttpURLConnection
                c.connectTimeout = 10000
                c.readTimeout = 10000
                val body = c.inputStream.bufferedReader().use { it.readText() }
                c.disconnect()
                val j = JSONObject(body)
                runOnUiThread { render(j) }
            } catch (e: Exception) {
                runOnUiThread { statusTv.text = "Offline - retrying (${e.javaClass.simpleName})" }
            }
        }
    }

    private fun render(j: JSONObject) {
        statusTv.text = "Updated " + java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date())
        val st = j.getJSONObject("stats")
        val w = st.getInt("win")
        val l = st.getInt("loss")
        val rate = if (w + l > 0) " (${100 * w / (w + l)}%)" else ""
        recordTv.text = "Record  ${w}W / ${l}L / ${st.getInt("draw")}D$rate"

        val a = j.optJSONObject("active")
        if (a != null) {
            val buy = a.getString("dir") == "BUY"
            pairTv.text = a.getString("pair").replace("_", "/") + "  |  " + a.getString("tf").substring(1) + "m"
            dirTv.text = if (buy) "BUY  \u2B06" else "SELL  \u2B07"
            dirTv.setTextColor(if (buy) Ui.GREEN else Ui.RED)
            infoTv.text = "Entry ${a.getDouble("entry")}   Score ${a.getDouble("score").toInt()}/100"
            expiryMs = try { OffsetDateTime.parse(a.getString("expiry")).toInstant().toEpochMilli() } catch (e: Exception) { 0L }
            val key = a.getString("pair") + a.getString("entry_time")
            if (key != lastKey && !firstLoad) vibrate()
            lastKey = key
        } else {
            pairTv.text = "No active signal"
            dirTv.text = ""
            infoTv.text = "Bot is scanning 22 pairs on 2m / 5m / 15m"
            expiryMs = 0L
        }
        firstLoad = false

        historyBox.removeAllViews()
        val h = j.getJSONArray("history")
        for (i in h.length() - 1 downTo maxOf(0, h.length() - 15)) {
            val t = h.getJSONObject(i)
            val res = t.getString("result")
            val color = when (res) { "win" -> Ui.GREEN; "loss" -> Ui.RED; else -> Ui.MUTED }
            historyBox.addView(
                Ui.text(this, res.uppercase() + "   " + t.getString("pair").replace("_", "/") + "  " +
                        t.getString("tf").substring(1) + "m  " + t.getString("dir"), 13f, color),
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = Ui.dp(this@SignalsActivity, 4) })
        }
    }

    private fun vibrate() {
        try {
            val v = getSystemService(Vibrator::class.java)
            v?.vibrate(VibrationEffect.createOneShot(500, VibrationEffect.DEFAULT_AMPLITUDE))
        } catch (e: Exception) { }
    }
}

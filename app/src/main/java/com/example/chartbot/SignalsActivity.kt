package com.example.chartbot

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.time.OffsetDateTime
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.concurrent.thread

/** CWRV Trading System screen: live signal from the GitHub bot + Start/Stop and Telegram controls. */
class SignalsActivity : ComponentActivity() {

    private val BG = Color.parseColor("#06111F")
    private val CARD = Color.parseColor("#0B2038")
    private val STROKE = Color.parseColor("#133252")
    private val CYAN = Color.parseColor("#00E5FF")
    private val MINT = Color.parseColor("#2FF5A8")
    private val GREEN = Color.parseColor("#00E676")
    private val RED = Color.parseColor("#FF5252")
    private val SUB = Color.parseColor("#1E90E8")
    private val MUTED = Color.parseColor("#7FA3C0")
    private val WHITE = Color.parseColor("#EAF6FF")
    private val DARK = Color.parseColor("#04111F")
    private val AMBERC = Color.parseColor("#FFC107")

    private val pairs = listOf(
        "EUR_USD", "GBP_USD", "USD_JPY", "AUD_USD", "USD_CAD", "USD_CHF", "NZD_USD",
        "EUR_GBP", "EUR_JPY", "GBP_JPY", "AUD_JPY", "EUR_AUD", "EUR_CAD", "EUR_CHF",
        "GBP_AUD", "GBP_CAD", "GBP_CHF", "AUD_CAD", "AUD_NZD", "CAD_JPY", "CHF_JPY", "NZD_JPY"
    )
    private val pairVals = listOf("ALL") + pairs
    private val pairLabels = listOf("ALL pairs") + pairs.map { it.replace("_", "/") }
    private val tfVals = listOf("ALL", "M2", "M5", "M15")

    private val handler = Handler(Looper.getMainLooper())
    private val ist = TimeZone.getTimeZone("Asia/Kolkata")
    private val prefs by lazy { getSharedPreferences("qs", MODE_PRIVATE) }

    private lateinit var tabLive: TextView
    private lateinit var tabBack: TextView
    private lateinit var liveBox: LinearLayout
    private lateinit var backBox: LinearLayout
    private lateinit var dateTv: TextView
    private lateinit var timeTv: TextView
    private lateinit var pairSp: Spinner
    private lateinit var tfSp: Spinner
    private lateinit var tgSw: Switch
    private lateinit var strictSw: Switch
    private lateinit var sessSw: Switch
    private lateinit var scanTv: TextView
    private lateinit var tgCard: LinearLayout
    private lateinit var tgChartTitle: TextView
    private lateinit var tgChart: CandleView
    private lateinit var tgBody: TextView
    private lateinit var tgRec: TextView
    private lateinit var resCard: LinearLayout
    private lateinit var resBody: TextView
    private lateinit var runBtn: TextView
    private lateinit var ctlStatus: TextView
    private lateinit var tokEt: EditText
    private lateinit var tokPanel: LinearLayout
    private lateinit var dirTv: TextView
    private lateinit var subTv: TextView
    private lateinit var confTv: TextView
    private lateinit var confBar: ProgressBar
    private lateinit var sigTimeTv: TextView
    private lateinit var gateTv: TextView
    private lateinit var gateSub: TextView
    private lateinit var openTv: TextView
    private lateinit var timerTv: TextView
    private lateinit var monStatus: TextView
    private lateinit var explainTv: TextView
    private lateinit var srTv: TextView
    private lateinit var volTv: TextView
    private lateinit var indTv: TextView
    private lateinit var candleView: CandleView
    private lateinit var candleDetails: TextView
    private lateinit var histTitle: TextView
    private lateinit var histBox: LinearLayout
    private lateinit var backTv: TextView
    private lateinit var statusTv: TextView

    private var ctl = JSONObject("{\"running\":true,\"telegram\":false,\"strict\":false,\"session_filter\":false,\"pairs\":\"ALL\",\"timeframes\":\"ALL\"}")
    private var expiryMs = 0L
    private var startMs = 0L
    private var lastKey: String? = null
    private var firstLoad = true
    private var running = false
    private var touched = false
    private var backLoaded = false
    private var saveAt = 0L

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
            val now = Date()
            dateTv.text = "Date: " + fmt("dd/MM/yyyy", now) + "    Time: " + fmt("HH:mm:ss", now)
            if (expiryMs > 0) {
                val toStart = (startMs - System.currentTimeMillis()) / 1000
                val left = (expiryMs - System.currentTimeMillis()) / 1000
                if (toStart > 0) {
                    timerTv.text = "Starts in %dm %02ds".format(toStart / 60, toStart % 60)
                    monStatus.text = "Get ready - trade starts at the entry time"
                } else if (left > 0) {
                    timerTv.text = "Ends in %dm %02ds".format(left / 60, left % 60)
                    monStatus.text = "Trade running"
                } else {
                    timerTv.text = "Checking result..."
                    monStatus.text = "Waiting for expiry price"
                }
            }
            handler.postDelayed(this, 1000)
        }
    }

    private fun d(v: Int) = Ui.dp(this, v)
    private fun fmt(p: String, date: Date): String =
        SimpleDateFormat(p, Locale.US).apply { timeZone = ist }.format(date)
    private fun isoMs(s: String): Long = OffsetDateTime.parse(s).toInstant().toEpochMilli()
    private fun lp(top: Int = 0) = LinearLayout.LayoutParams(-1, -2).apply { topMargin = d(top) }
    private fun t(s: String, sp: Float = 13f, col: Int = WHITE, b: Boolean = false) = Ui.text(this, s, sp, col, b)
    private fun px(v: Double, pair: String): String =
        String.format(Locale.US, if (pair.contains("JPY")) "%.3f" else "%.5f", v)

    private fun newCard(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = Ui.rounded(this@SignalsActivity, CARD, 16, STROKE)
        setPadding(d(16), d(14), d(16), d(14))
    }

    private fun title(s: String) = t(s, 17f, CYAN, true)

    private fun label(s: String) = t(s, 13f, WHITE, true).apply { setPadding(0, d(10), 0, d(4)) }

    private fun spinner(labels: List<String>): Spinner = Spinner(this).apply {
        adapter = ArrayAdapter(this@SignalsActivity, android.R.layout.simple_spinner_item, labels).also {
            it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        background = Ui.rounded(this@SignalsActivity, Color.parseColor("#0F2A47"), 10, STROKE)
        setPadding(d(8), d(8), d(8), d(8))
        setOnTouchListener { _, _ ->
            touched = true
            false
        }
    }

    private fun switchRow(parent: LinearLayout, text: String, sw: Switch) {
        val r = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        r.addView(t(text, 13f, WHITE), LinearLayout.LayoutParams(0, -2, 1f))
        r.addView(sw)
        parent.addView(r, lp(10))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = BG
        window.navigationBarColor = BG

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(BG)
            setPadding(d(14), d(36), d(14), d(24))
        }

        // header
        val head = newCard().apply { gravity = Gravity.CENTER_HORIZONTAL }
        head.addView(t("\uD83D\uDD6F CWRV TRADING SYSTEM", 20f, CYAN, true).apply { gravity = Gravity.CENTER })
        head.addView(t("Candlestick Wicks Reading + Volume \u00B7 High-confluence gate \u00B7 IST (UTC+5:30)", 11f, SUB).apply {
            gravity = Gravity.CENTER
        }, lp(4))
        col.addView(head)

        // tabs
        val tabs = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = Ui.rounded(this@SignalsActivity, CARD, 16, STROKE)
            setPadding(d(6), d(6), d(6), d(6))
        }
        tabLive = t("\uD83D\uDCE1 Live Signal", 14f, DARK, true).apply { gravity = Gravity.CENTER; setPadding(0, d(12), 0, d(12)) }
        tabBack = t("\uD83D\uDD0D Backtest (gate)", 14f, MINT, true).apply { gravity = Gravity.CENTER; setPadding(0, d(12), 0, d(12)) }
        tabs.addView(tabLive, LinearLayout.LayoutParams(0, -2, 1f))
        tabs.addView(tabBack, LinearLayout.LayoutParams(0, -2, 1f))
        col.addView(tabs, lp(12))

        liveBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        backBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        col.addView(liveBox)
        col.addView(backBox)
        tabLive.setOnClickListener { showTab(true) }
        tabBack.setOnClickListener { showTab(false) }

        buildLive()
        buildBack()
        showTab(true)

        setContentView(ScrollView(this).apply {
            setBackgroundColor(BG)
            addView(col)
        })
    }

    private fun showTab(live: Boolean) {
        liveBox.visibility = if (live) View.VISIBLE else View.GONE
        backBox.visibility = if (live) View.GONE else View.VISIBLE
        tabLive.background = if (live) Ui.gradient(this, CYAN, MINT, 12) else null
        tabBack.background = if (live) null else Ui.gradient(this, CYAN, MINT, 12)
        tabLive.setTextColor(if (live) DARK else MINT)
        tabBack.setTextColor(if (live) MINT else DARK)
        if (!live && !backLoaded) loadBacktest()
    }

    private fun buildLive() {
        // time card
        val tc = newCard()
        tc.addView(t("Timezone: Asia/Kolkata (GMT+5:30)", 12f, MINT))
        dateTv = t("", 12f, MINT)
        tc.addView(dateTv)
        statusTv = t("Loading...", 11f, MUTED)
        tc.addView(statusTv)
        scanTv = t("Waiting for the first scan...", 12f, AMBERC)
        tc.addView(scanTv, lp(6))
        liveBox.addView(tc, lp(12))

        // configuration card
        val cc = newCard()
        cc.addView(title("\u2699 Signal Configuration"))
        cc.addView(label("Asset / Pair"))
        pairSp = spinner(pairLabels)
        cc.addView(pairSp)
        cc.addView(label("Timeframe"))
        tfSp = spinner(tfVals)
        cc.addView(tfSp)

        tgSw = Switch(this)
        switchRow(cc, "\u2708 Telegram alerts (send signals to my Telegram bot)", tgSw)
        strictSw = Switch(this)
        switchRow(cc, "Backtest-qualified pairs only (only 2 combos; off = scan all 22 pairs)", strictSw)
        sessSw = Switch(this)
        switchRow(cc, "London/NY session only (07:00-20:00 UTC)", sessSw)

        runBtn = Ui.button(this, "START BOT", CYAN, MINT, DARK).apply { textSize = 16f }
        cc.addView(runBtn, lp(14))
        ctlStatus = t("", 11f, MUTED)
        cc.addView(ctlStatus, lp(6))

        val settingsBtn = t("\uD83D\uDD11 GitHub token (needed for Start/Stop and Telegram buttons)", 12f, SUB, true)
        cc.addView(settingsBtn, lp(12))
        tokPanel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        tokEt = EditText(this).apply {
            hint = "github_pat_... (Contents: read and write, this repo only)"
            setHintTextColor(MUTED)
            setTextColor(WHITE)
            textSize = 12f
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            background = Ui.rounded(this@SignalsActivity, Color.parseColor("#0F2A47"), 10, STROKE)
            setPadding(d(10), d(10), d(10), d(10))
        }
        tokPanel.addView(tokEt, lp(6))
        val saveTok = Ui.button(this, "SAVE TOKEN", CYAN, MINT, DARK)
        tokPanel.addView(saveTok, lp(8))
        tokPanel.addView(t("Stored only on this phone. Create it at GitHub > Settings > Developer settings > Fine-grained tokens, " +
                "limited to this repository with Contents: Read and write.", 10f, MUTED), lp(6))
        cc.addView(tokPanel)
        settingsBtn.setOnClickListener {
            tokPanel.visibility = if (tokPanel.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            if ((prefs.getString("tok", "") ?: "").isNotEmpty()) tokEt.hint = "Token saved (paste a new one to replace)"
        }
        saveTok.setOnClickListener {
            val v = tokEt.text.toString().trim()
            if (v.isNotEmpty()) {
                prefs.edit().putString("tok", v).apply()
                tokEt.setText("")
                tokPanel.visibility = View.GONE
                ctlStatus.text = "Token saved \u2713"
            }
        }
        liveBox.addView(cc, lp(12))

        runBtn.setOnClickListener {
            val c = JSONObject(ctl.toString())
            c.put("running", !ctl.optBoolean("running", true))
            saveCtl(c, if (c.getBoolean("running")) "Bot started" else "Bot stopped")
        }
        tgSw.setOnClickListener {
            val c = JSONObject(ctl.toString())
            c.put("telegram", tgSw.isChecked)
            saveCtl(c, if (tgSw.isChecked) "Telegram alerts ON" else "Telegram alerts OFF (app only)")
        }
        strictSw.setOnClickListener {
            val c = JSONObject(ctl.toString())
            c.put("strict", strictSw.isChecked)
            saveCtl(c, if (strictSw.isChecked) "Qualified pairs only" else "All pairs enabled (unproven setups)")
        }
        sessSw.setOnClickListener {
            val c = JSONObject(ctl.toString())
            c.put("session_filter", sessSw.isChecked)
            saveCtl(c, if (sessSw.isChecked) "Session filter ON" else "Session filter OFF (24h scan)")
        }
        val sel = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                if (!touched) return
                touched = false
                val c = JSONObject(ctl.toString())
                c.put("pairs", pairVals[pairSp.selectedItemPosition])
                c.put("timeframes", tfVals[tfSp.selectedItemPosition])
                saveCtl(c, "Filter updated")
            }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
        pairSp.onItemSelectedListener = sel
        tfSp.onItemSelectedListener = sel

        // Telegram-style message (same content as the Telegram bot sends)
        val bub = Color.parseColor("#212F3D")
        tgCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.rounded(this@SignalsActivity, bub, 14, bub)
            setPadding(d(6), d(6), d(6), d(12))
        }
        val chartBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.rounded(this@SignalsActivity, Color.parseColor("#05070D"), 8, Color.parseColor("#05070D"))
            setPadding(d(8), d(8), d(8), d(8))
        }
        tgChartTitle = t("", 10f, WHITE, true)
        chartBox.addView(tgChartTitle)
        tgChart = CandleView(this)
        chartBox.addView(tgChart, LinearLayout.LayoutParams(-1, d(200)).apply { topMargin = d(4) })
        tgCard.addView(chartBox)
        val inner = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(d(8), d(10), d(8), 0) }
        inner.addView(t("\uD83D\uDD37 CWRV QUOTEX SIGNAL BOT", 17f, WHITE, true))
        inner.addView(t("\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500", 12f, MUTED), lp(4))
        tgBody = t("", 15f, WHITE)
        inner.addView(tgBody, lp(4))
        inner.addView(t("\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500", 12f, MUTED), lp(4))
        tgRec = t("", 15f, WHITE)
        inner.addView(tgRec, lp(4))
        tgCard.addView(inner)
        liveBox.addView(tgCard, lp(12))
        resCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.rounded(this@SignalsActivity, bub, 14, bub)
            setPadding(d(14), d(12), d(14), d(12))
        }
        resBody = t("", 15f, WHITE)
        resCard.addView(resBody)
        liveBox.addView(resCard, lp(6))
        tgCard.visibility = View.GONE
        resCard.visibility = View.GONE

        // signal card
        val sc = newCard()
        sc.addView(title("\uD83D\uDCCA CWRV Signal"))
        dirTv = t("WAIT", 30f, MUTED, true).apply { gravity = Gravity.CENTER }
        sc.addView(dirTv, lp(14))
        subTv = t("Scanning...", 15f, MINT, true).apply { gravity = Gravity.CENTER }
        sc.addView(subTv, lp(8))
        confTv = t("", 13f, WHITE).apply { gravity = Gravity.CENTER }
        sc.addView(confTv, lp(2))
        confBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            progressTintList = ColorStateList.valueOf(GREEN)
        }
        sc.addView(confBar, lp(8))
        sigTimeTv = t("", 11f, MUTED).apply { gravity = Gravity.CENTER }
        sc.addView(sigTimeTv, lp(4))
        liveBox.addView(sc, lp(12))

        // gate card
        val gc = newCard().apply { background = Ui.rounded(this@SignalsActivity, Color.parseColor("#06241C"), 16, GREEN, 2) }
        gateTv = t("Waiting for a setup that passes the gate", 16f, MUTED, true).apply { gravity = Gravity.CENTER }
        gc.addView(gateTv)
        gateSub = t("", 12f, MINT).apply { gravity = Gravity.CENTER }
        gc.addView(gateSub, lp(4))
        liveBox.addView(gc, lp(12))

        // trade monitor
        val mc = newCard()
        mc.addView(title("\uD83D\uDCB0 Trade Monitor"))
        openTv = t("Open Price: --", 13f, WHITE)
        mc.addView(openTv, lp(10))
        monStatus = t("Waiting for trade start", 12f, WHITE).apply { gravity = Gravity.CENTER }
        mc.addView(monStatus, lp(10))
        timerTv = t("--", 24f, MINT, true).apply { gravity = Gravity.CENTER }
        mc.addView(timerTv, lp(2))
        liveBox.addView(mc, lp(12))

        // confirmation factors
        val fc = newCard()
        fc.addView(title("\u2705 Confirmation Factors"))
        fc.addView(label("Signal Explanation"))
        explainTv = t("--", 12f, MINT)
        fc.addView(explainTv)
        fc.addView(label("Support / Resistance"))
        srTv = t("--", 12f, MINT)
        fc.addView(srTv)
        fc.addView(label("Supply / Demand"))
        volTv = t("--", 12f, MINT)
        fc.addView(volTv)
        fc.addView(label("Indicator Confirmations"))
        indTv = t("--", 12f, MINT)
        fc.addView(indTv)
        liveBox.addView(fc, lp(12))

        // last 3 candles
        val lc = newCard()
        lc.addView(title("\uD83D\uDCC8 Last 3 Candles"))
        candleView = CandleView(this)
        lc.addView(candleView, LinearLayout.LayoutParams(-1, d(170)).apply { topMargin = d(8) })
        candleDetails = t("--", 11f, WHITE)
        lc.addView(candleDetails, lp(8))
        liveBox.addView(lc, lp(12))

        // history
        val hc = newCard()
        histTitle = title("\uD83D\uDCCB Signal History")
        hc.addView(histTitle)
        hc.addView(row(listOf("TIME", "PAIR", "SIGNAL", "TF", "RESULT"), List(5) { SUB }, true), lp(10))
        histBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        hc.addView(histBox)
        liveBox.addView(hc, lp(12))
    }

    private fun buildBack() {
        val bc = newCard()
        bc.addView(title("\uD83D\uDD0D Backtest (gate)"))
        bc.addView(t("Pairs and timeframes that passed the train + out-of-sample test. Only these send signals " +
                "while \"Backtest-qualified pairs only\" is on.", 11f, MUTED), lp(6))
        backTv = t("Loading...", 11f, WHITE).apply { typeface = Typeface.MONOSPACE }
        bc.addView(HorizontalScrollView(this).apply { addView(backTv) }, lp(10))
        backBox.addView(bc, lp(12))
    }

    private fun row(cells: List<String>, colors: List<Int>, bold: Boolean = false): LinearLayout {
        val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val w = floatArrayOf(1.2f, 1.3f, 0.9f, 0.7f, 0.8f)
        for ((i, s) in cells.withIndex()) {
            r.addView(t(s, 12f, colors[i], bold), LinearLayout.LayoutParams(0, -2, w[i]))
        }
        return r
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
                val tok = prefs.getString("tok", "") ?: ""
                val st = Api.readJson("signal-bot/state.json", tok)
                val c = try { Api.readJson("signal-bot/control.json", tok) } catch (e: Exception) { null }
                runOnUiThread {
                    if (c != null && System.currentTimeMillis() - saveAt > 45000) {
                        ctl = c
                        applyCtl()
                    }
                    render(st)
                }
            } catch (e: Exception) {
                runOnUiThread { statusTv.text = "Offline - retrying (${e.message})" }
            }
        }
    }

    private fun applyCtl() {
        val on = ctl.optBoolean("running", true)
        runBtn.text = if (on) "\u23F9 STOP BOT" else "\u25B6 START BOT"
        runBtn.background = if (on) Ui.gradient(this, RED, Color.parseColor("#FF8A65"), 14) else Ui.gradient(this, CYAN, MINT, 14)
        runBtn.setTextColor(if (on) Color.WHITE else DARK)
        tgSw.isChecked = ctl.optBoolean("telegram", false)
        strictSw.isChecked = ctl.optBoolean("strict", false)
        sessSw.isChecked = ctl.optBoolean("session_filter", false)
        val pi = pairVals.indexOf(ctl.optString("pairs", "ALL"))
        val ti = tfVals.indexOf(ctl.optString("timeframes", "ALL"))
        pairSp.setSelection(if (pi < 0) 0 else pi)
        tfSp.setSelection(if (ti < 0) 0 else ti)
    }

    private fun saveCtl(newCtl: JSONObject, note: String) {
        val tok = prefs.getString("tok", "") ?: ""
        if (tok.isEmpty()) {
            Toast.makeText(this, "Add your GitHub token first (GitHub token section)", Toast.LENGTH_LONG).show()
            tokPanel.visibility = View.VISIBLE
            applyCtl()
            return
        }
        ctlStatus.text = "Saving..."
        thread {
            try {
                Api.writeControl(tok, newCtl)
                runOnUiThread {
                    ctl = newCtl
                    saveAt = System.currentTimeMillis()
                    applyCtl()
                    ctlStatus.text = "$note \u2713  (bot applies it within ~10 s)"
                }
            } catch (e: Exception) {
                runOnUiThread {
                    applyCtl()
                    ctlStatus.text = "Save failed: ${e.message} - check the token permissions"
                }
            }
        }
    }

    private fun render(j: JSONObject) {
        statusTv.text = "Updated " + fmt("HH:mm:ss", Date()) + " IST"
        showScan(j.optJSONObject("scan"))
        showTg(j)
        val s = j.getJSONObject("stats")
        val w = s.getInt("win")
        val l = s.getInt("loss")
        val rate = if (w + l > 0) "  (${100 * w / (w + l)}%)" else ""
        histTitle.text = "\uD83D\uDCCB Signal History   ${w}W / ${l}L$rate"

        val a = j.optJSONObject("active")
        if (a != null) {
            val pair = a.getString("pair")
            val tf = a.getString("tf")
            val buy = a.getString("dir") == "BUY"
            val score = a.getDouble("score").toInt()
            val minScore = a.optInt("min_score", 85)
            dirTv.text = if (buy) "BUY" else "SELL"
            dirTv.setTextColor(if (buy) GREEN else RED)
            subTv.text = pair.replace("_", "/") + " \u00B7 " + tf
            confTv.text = "Confidence: ${score}%  \u00B7  Rule: " + a.optString("rule", "-")
            confBar.progress = score
            confBar.progressTintList = ColorStateList.valueOf(if (buy) GREEN else RED)
            val entryMs = isoMs(a.getString("entry_time"))
            sigTimeTv.text = "IST: " + fmt("HH:mm:ss", Date(entryMs)) + if (a.optBoolean("tg")) "  \u00B7  sent to Telegram" else "  \u00B7  app only"
            gateTv.text = "\u2705 GATE PASSED \u2014 Signal confidence ${score}% \u2265 ${minScore}% threshold"
            gateTv.setTextColor(GREEN)
            gateSub.text = "Trade starts at " + fmt("HH:mm:ss", Date(entryMs)) + " IST - place it with a " + tf.substring(1) + " min timer"
            openTv.text = "Open Price: " + px(a.getDouble("entry"), pair)
            expiryMs = try { isoMs(a.getString("expiry")) } catch (e: Exception) { 0L }
            startMs = try { isoMs(a.optString("start", a.getString("entry_time"))) } catch (e: Exception) { 0L }
            explainTv.text = a.optString("rule", "-") + "\n" + a.optString("explain", "")
            srTv.text = a.optString("sr", "--")
            volTv.text = a.optString("vol", "--")
            indTv.text = a.optString("ind", "--")
            showCandles(a, pair)
            val key = pair + a.getString("entry_time")
            if (key != lastKey && !firstLoad) vibrate()
            lastKey = key
        } else {
            expiryMs = 0L
            dirTv.text = "WAIT"
            dirTv.setTextColor(MUTED)
            subTv.text = if (ctl.optBoolean("running", true)) "Scanning pairs one by one..." else "Bot is stopped"
            confTv.text = ""
            confBar.progress = 0
            sigTimeTv.text = ""
            gateTv.text = "\u23F3 Waiting for a setup that passes the gate"
            gateTv.setTextColor(MUTED)
            gateSub.text = ""
            openTv.text = "Open Price: --"
            monStatus.text = "Waiting for trade start"
            timerTv.text = "--"
        }
        firstLoad = false

        histBox.removeAllViews()
        if (a != null) {
            histBox.addView(row(listOf(fmt("HH:mm:ss", Date(isoMs(a.getString("entry_time")))), a.getString("pair").replace("_", "/"),
                a.getString("dir"), a.getString("tf"), "\u231B"), List(5) { WHITE }), lp(6))
        }
        val h = j.getJSONArray("history")
        for (i in h.length() - 1 downTo maxOf(0, h.length() - 15)) {
            val x = h.getJSONObject(i)
            val res = x.getString("result")
            val icon = when (res) { "win" -> "\u2705"; "loss" -> "\u274C"; else -> "\u26AA" }
            val c = if (x.getString("dir") == "BUY") GREEN else RED
            histBox.addView(row(listOf(fmt("HH:mm:ss", Date(isoMs(x.getString("time")))), x.getString("pair").replace("_", "/"),
                x.getString("dir"), x.getString("tf"), icon), listOf(WHITE, WHITE, c, WHITE, WHITE)), lp(6))
        }
    }

    private fun showTg(j: JSONObject) {
        val active = j.optJSONObject("active")
        val src = active ?: j.optJSONObject("last")
        if (src == null) {
            tgCard.visibility = View.GONE
            resCard.visibility = View.GONE
            return
        }
        tgCard.visibility = View.VISIBLE
        val pair = src.getString("pair")
        val tf = src.getString("tf")
        val buy = src.getString("dir") == "BUY"
        val st = j.getJSONObject("stats")
        tgChartTitle.text = pair.replace("_", "/") + " | TF: " + tf
        val arr = src.optJSONArray("chart") ?: src.optJSONArray("candles")
        if (arr != null) {
            val list = ArrayList<DoubleArray>()
            for (i in 0 until arr.length()) {
                val e = arr.get(i)
                if (e is org.json.JSONArray) list.add(doubleArrayOf(e.getDouble(0), e.getDouble(1), e.getDouble(2), e.getDouble(3)))
                else if (e is JSONObject) list.add(doubleArrayOf(e.getDouble("o"), e.getDouble("h"), e.getDouble("l"), e.getDouble("c")))
            }
            tgChart.point = if (pair.contains("JPY")) 0.001 else 0.00001
            tgChart.candles = list
        }
        val entryMs = isoMs(src.getString("entry_time"))
        tgBody.text = "\uD83D\uDCCA Asset: " + pair.replace("_", "/") + "\n" +
            "\uD83D\uDD50 Entry Time: " + fmt("HH:mm:ss", Date(entryMs)) + " IST\n" +
            "\u23F3 Expiry: " + tf.substring(1) + " Minutes\n" +
            "\uD83C\uDFAF Signal: " + (if (buy) "\uD83D\uDFE2 CALL (BUY)" else "\uD83D\uDD34 PUT (SELL)") + "\n" +
            "\uD83D\uDCB2 Entry ref: " + src.getDouble("entry") + "\n" +
            "\uD83E\uDDE0 Analysis: " + src.optString("explain", "") + "\n" +
            "\uD83D\uDCC8 Confidence: " + src.getDouble("score").toInt() + "/100 \u00B7 " + src.optString("rule", "")
        tgRec.text = "Record: " + src.optString("rec", "${st.getInt("win")}W / ${st.getInt("loss")}L")

        val res = if (active == null) src.optString("result", "") else ""
        if (res.isNotEmpty()) {
            val icon = when (res) { "win" -> "Profit \u2705"; "loss" -> "Loss \u274C"; else -> "Draw \u26AA" }
            val w = st.getInt("win")
            val l = st.getInt("loss")
            val rate = if (w + l > 0) " (${100 * w / (w + l)}%)" else ""
            resBody.text = "\uD83D\uDCC5 " + pair.replace("_", "/") + " (" + tf.substring(1) + "m " + src.getString("dir") + ") " + icon + "\n" +
                "Entry " + src.getDouble("entry") + " \u2192 Exit " + src.getDouble("exit") + "\n" +
                "Record: ${w}W / ${l}L / ${st.getInt("draw")}D$rate"
            resCard.visibility = View.VISIBLE
        } else {
            resCard.visibility = View.GONE
        }
    }

    private fun showScan(sc: JSONObject?) {
        if (sc == null) {
            scanTv.text = "No scan reported yet. The bot starts a scan at every candle close."
            return
        }
        val ageMin = (System.currentTimeMillis() - isoMs(sc.getString("time"))) / 60000
        val tfs = sc.optJSONArray("tfs")
        val tfText = if (tfs != null && tfs.length() > 0) (0 until tfs.length()).joinToString("/") { tfs.getString(it) } else "-"
        val setups = sc.optJSONArray("setups")?.length() ?: 0
        val sb = StringBuilder("Last scan " + fmt("HH:mm:ss", Date(isoMs(sc.getString("time")))) + " IST (" + ageMin + " min ago)")
        sb.append("\n$tfText \u00B7 ${sc.optInt("checked")} pair/timeframe checks \u00B7 $setups setup(s)")
        if (sc.optInt("stale") > 0) sb.append("\n${sc.optInt("stale")} checks had no fresh candle (market closed or quiet)")
        if (ageMin > 25) sb.append("\n\u26A0 Bot has not scanned for $ageMin min. Open GitHub > Actions > Signal Bot > Run workflow.")
        scanTv.text = sb.toString()
        scanTv.setTextColor(if (ageMin > 25) RED else MINT)
    }

    private fun showCandles(a: JSONObject, pair: String) {
        val arr = a.optJSONArray("candles") ?: return
        val list = ArrayList<DoubleArray>()
        val sb = StringBuilder()
        val point = if (pair.contains("JPY")) 0.001 else 0.00001
        for (i in 0 until arr.length()) {
            val k = arr.getJSONObject(i)
            val o = k.getDouble("o")
            val hi = k.getDouble("h")
            val lo = k.getDouble("l")
            val c = k.getDouble("c")
            list.add(doubleArrayOf(o, hi, lo, c))
            val up = c >= o
            val delta = ((c - o) / point).toInt()
            sb.append("Candle ${i + 1} (${if (up) "Bullish \uD83D\uDFE2" else "Bearish \uD83D\uDD34"}) \u00B7 ")
                .append(fmt("dd/MM/yyyy, HH:mm:ss", Date(isoMs(k.getString("t"))))).append("\n")
                .append("O:${px(o, pair)} H:${px(hi, pair)} L:${px(lo, pair)} C:${px(c, pair)} Vol:${k.optInt("v")} \u0394:${if (delta >= 0) "+" else ""}$delta\n\n")
        }
        candleView.point = point
        candleView.candles = list
        candleDetails.text = sb.toString().trim()
    }

    private fun loadBacktest() {
        backLoaded = true
        thread {
            try {
                val rep = Api.get(Api.raw("signal-bot/backtest_report.md"))
                val sb = StringBuilder()
                for (line in rep.lines()) {
                    if (line.startsWith("|")) {
                        val c = line.split("|").map { it.trim() }.filter { it.isNotEmpty() }
                        if (c.size >= 7 && c[0] != "Pair" && !c[0].startsWith("---")) {
                            sb.append("%-8s %-4s n=%-4s win %-5s%% %s\n".format(c[0].replace("_", "/"), c[1], c[2], c[3], if (c[6] == "yes") "\u2705" else ""))
                        }
                    } else if (line.isNotBlank() && !line.startsWith("#")) {
                        sb.append(line).append("\n")
                    }
                }
                runOnUiThread { backTv.text = sb.toString().trim() }
            } catch (e: Exception) {
                backLoaded = false
                runOnUiThread { backTv.text = "Could not load the report (${e.message})" }
            }
        }
    }

    private fun vibrate() {
        try {
            val v = getSystemService(Vibrator::class.java)
            v?.vibrate(VibrationEffect.createOneShot(500, VibrationEffect.DEFAULT_AMPLITUDE))
        } catch (e: Exception) { }
    }
}

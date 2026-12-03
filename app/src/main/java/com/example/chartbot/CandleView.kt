package com.example.chartbot

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View

/** Draws up to three candles (o, h, l, c) with the body size in points written inside each one. */
class CandleView(ctx: Context) : View(ctx) {
    var candles: List<DoubleArray> = emptyList()
        set(value) {
            field = value
            invalidate()
        }
    var point: Double = 0.00001

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#04111F")
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (candles.isEmpty()) return
        val hi = candles.maxOf { it[1] }
        val lo = candles.minOf { it[2] }
        val range = if (hi - lo <= 0.0) 1e-9 else hi - lo
        val padY = height * 0.1f
        val usable = height - 2 * padY
        val slot = width / candles.size.toFloat()
        val many = candles.size > 5
        label.textSize = slot * 0.14f
        for ((i, k) in candles.withIndex()) {
            val cx = slot * i + slot / 2f
            val up = k[3] >= k[0]
            paint.color = if (up) Color.parseColor("#00E676") else Color.parseColor("#FF5252")
            paint.strokeWidth = if (many) 2f else 5f
            val yHigh = (padY + (hi - k[1]) / range * usable).toFloat()
            val yLow = (padY + (hi - k[2]) / range * usable).toFloat()
            val yTop = (padY + (hi - maxOf(k[0], k[3])) / range * usable).toFloat()
            var yBot = (padY + (hi - minOf(k[0], k[3])) / range * usable).toFloat()
            if (yBot - yTop < (if (many) 3f else 10f)) yBot = yTop + (if (many) 3f else 10f)
            canvas.drawLine(cx, yHigh, cx, yLow, paint)
            val half = if (many) slot * 0.32f else slot * 0.2f
            canvas.drawRect(cx - half, yTop, cx + half, yBot, paint)
            if (!many) {
                val delta = ((k[3] - k[0]) / point).toInt()
                val txt = (if (delta >= 0) "+" else "") + delta
                canvas.drawText(txt, cx, (yTop + yBot) / 2f + label.textSize / 3f, label)
            }
        }
    }
}

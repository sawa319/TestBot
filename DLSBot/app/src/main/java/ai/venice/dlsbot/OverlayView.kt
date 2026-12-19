package ai.venice.dlsbot

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View

class OverlayView(ctx: Context) : View(ctx) {
    private val bg = Paint().apply { color = Color.argb(150, 0, 0, 0) }
    private val frame = Paint().apply {
        style = Paint.Style.STROKE; strokeWidth = 2f; color = Color.parseColor("#44FF88")
    }
    private val tp = Paint().apply {
        color = Color.parseColor("#7CFFB2"); textSize = 21f; isAntiAlias = true
    }
    private var text = ""

    fun set(t: String) { text = t; invalidate() }

    override fun onMeasure(w: Int, h: Int) {
        setMeasuredDimension(resolveSize(380, w), resolveSize(150, h))
    }

    override fun onDraw(c: Canvas) {
        c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bg)
        c.drawRect(1f, 1f, width - 1f, height - 1f, frame)
        text.split('\n').forEachIndexed { i, l -> c.drawText(l, 10f, 26f + i * 25f, tp) }
    }
}
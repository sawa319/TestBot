package ai.venice.dlsbot

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View

object Flags {
    @Volatile var debugDraw = false
    @Volatile var wantSnapshot = false
}

class DebugView(ctx: Context) : View(ctx) {
    private val ball = Paint().apply { color = Color.YELLOW; style = Paint.Style.STROKE; strokeWidth = 3f }
    private val me = Paint().apply { color = Color.GREEN; style = Paint.Style.STROKE; strokeWidth = 4f }
    private val mate = Paint().apply { color = Color.CYAN; style = Paint.Style.STROKE; strokeWidth = 3f }
    private val opp = Paint().apply { color = Color.RED; style = Paint.Style.STROKE; strokeWidth = 3f }
    private val marker = Paint().apply { color = Color.parseColor("#3399FF"); style = Paint.Style.STROKE; strokeWidth = 3f }
    private val txt = Paint().apply { color = Color.WHITE; textSize = 18f; isAntiAlias = true }
    private var f: Frame? = null

    fun update(frame: Frame?) { f = frame; invalidate() }

    override fun onDraw(c: Canvas) {
        val fr = f ?: return
        fr.ball?.let { c.drawCircle(it.x, it.y, 14f, ball) }
        fr.mates.forEach { c.drawCircle(it.x, it.y, 20f, mate) }
        fr.opps.forEach { c.drawCircle(it.x, it.y, 20f, opp) }
        fr.me?.let { c.drawCircle(it.x, it.y, 26f, me); c.drawText("ME", it.x + 30f, it.y, txt) }
        c.drawText(fr.debugg, 10f, height - 14f, txt)
    }
}
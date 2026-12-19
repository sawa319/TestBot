package ai.venice.dlsbot

import android.util.Log
import kotlin.math.*

enum class State { POSSESS, CONTEST, DEFEND, IDLE }

private enum class Act { SHOOT, PASS_LONG, PASS_SHORT, DRIBBLE }

/**
 * Máy trạng thái quyết định. Toạ độ làm việc = không gian màn hình full-res.
 */
class Fsm(private val inj: TouchInjector) {

    private var lastAct = 0L
    private var lastStick = 0L
    private var lastDir = Vec(0f, 0f)
    private var attackRight = true
    private var state = State.IDLE
    var debug = ""

    fun reset() { inj.releaseStick(); state = State.IDLE; lastDir = Vec(0f, 0f) }

    fun tick(f: Frame) {
        if (f.paused) { inj.releaseStick(); state = State.IDLE; return }
        f.ourGkMinX?.let { gkLeft -> attackRight = !gkLeft }

        val me = f.me ?: run { inj.releaseStick(); state = State.IDLE; return }
        val ball = f.ball ?: run { inj.releaseStick(); state = State.IDLE; return }

        val meV = me.v()
        val ballV = ball.v()
        val dMe = meV.distTo(ballV)
        val oppNearMe = f.opps.minOfOrNull { it.distTo(me) } ?: 999f

        state = when {
            dMe < Config.POSSESS_D && oppNearMe > 28f -> State.POSSESS
            dMe < Config.CONTEST_D -> State.CONTEST
            else -> State.DEFEND
        }
        debug = "st=$state d=${dMe.toInt()} oN=${oppNearMe.toInt()}"

        when (state) {
            State.POSSESS -> possess(f, meV, ballV)
            State.CONTEST -> contest(f, meV, ballV, oppNearMe)
            State.DEFEND -> defend(f, meV, ballV)
            State.IDLE -> inj.releaseStick()
        }
    }

    private fun goalV() = Vec(if (attackRight) Config.W.toFloat() else 0f, Config.H / 2f)

    private fun possess(f: Frame, me: Vec, ball: Vec) {
        val goal = goalV()
        val goalDir = (goal - ball).norm()
        val goalDist = ball.distTo(goal)

        val oppsAhead = f.opps.map { it.v() }.count { o ->
            val rel = o - ball
            rel.len < Config.SHOOT_D * 0.9f && rel.norm().let { it.x * goalDir.x + it.y * goalDir.y } > 0.6f
        }
        val shootScore = 120f - goalDist * 0.45f - oppsAhead * 22f +
                if (goalDist < Config.SHOOT_D) 40f else 0f

        var passScore = -999f; var passTarget: Vec? = null
        for (m in f.mates) {
            val mv = m.v()
            if (mv.distTo(ball) < 60f) continue
            val gain = if (attackRight) mv.x - ball.x else ball.x - mv.x
            val oppD = f.opps.minOfOrNull { it.distTo(m) } ?: 400f
            val laneBlock = f.opps.count { o ->
                val ov = o.v(); val seg = mv - ball
                val t = ((ov - ball).x * seg.x + (ov - ball).y * seg.y) / max(seg.x * seg.x + seg.y * seg.y, 1f)
                t in 0.1f..0.9f && distPointSeg(ov, ball, mv) < 34f
            }
            val s = gain * 0.5f + oppD * 1.4f - laneBlock * 45f - mv.distTo(ball) * 0.12f
            if (s > passScore) { passScore = s; passTarget = mv }
        }

        val nearestOpp = f.opps.minByOrNull { it.v().distTo(me) }?.v()
        val escape = if (nearestOpp != null && nearestOpp.distTo(me) < 55f) {
            (me - nearestOpp).norm() + goalDir.scale(0.6f)
        } else goalDir
        val dribbleScore = if (nearestOpp != null) 60f - nearestOpp.distTo(me) * 0.9f else 45f

        val pick = listOf(
            Act.SHOOT to shootScore,
            Act.PASS_LONG to passScore + 6f,
            Act.PASS_SHORT to passScore,
            Act.DRIBBLE to dribbleScore
        ).maxByOrNull { it.second }!!

        val now = System.currentTimeMillis()
        when (pick.first) {
            Act.SHOOT -> { steer(goalDir); if (now - lastAct > Config.ACTION_CD && goalDist < Config.SHOOT_D + 60f) { inj.tapA(); lastAct = now } }
            Act.PASS_LONG -> { steer(goalDir); if (now - lastAct > Config.ACTION_CD && passTarget != null) { inj.tapC(); lastAct = now } }
            Act.PASS_SHORT -> { steer(goalDir); if (now - lastAct > Config.ACTION_CD && passTarget != null) { inj.tapB(); lastAct = now } }
            Act.DRIBBLE -> steer(escape)
        }
    }

    private fun contest(f: Frame, me: Vec, ball: Vec, oppNearMe: Float) {
        steer((ball - me).norm())
        val now = System.currentTimeMillis()
        if (oppNearMe < Config.TACKLE_D && now - lastAct > Config.ACTION_CD) {
            inj.tapA(); lastAct = now
        }
    }

    private fun defend(f: Frame, me: Vec, ball: Vec) {
        // điểm cắt: chiếu ta lên đường bóng → goal nhà
        val ownGoal = Vec(if (attackRight) 0f else Config.W.toFloat(), Config.H / 2f)
        val seg = ownGoal - ball
        val t = (((me - ball).x * seg.x + (me - ball).y * seg.y) / max(seg.x * seg.x + seg.y * seg.y, 1f)).coerceIn(0.08f, 0.85f)
        val target = ball + seg.scale(t)
        steer((target - me).norm())

        val nearestOppToBall = f.opps.minOfOrNull { it.distTo(Pt(ball.x, ball.y)) } ?: 999f
        val now = System.currentTimeMillis()
        if (ball.distTo(me) < 70f && nearestOppToBall < 45f && now - lastAct > Config.ACTION_CD) {
            inj.tapA(); lastAct = now
        }
    }

    private fun steer(dir: Vec) {
        val now = System.currentTimeMillis()
        if (now - lastStick < Config.STICK_CD && (dir - lastDir).len < 0.35f) return
        lastStick = now; lastDir = dir
        inj.stick(dir)
    }

    private fun distPointSeg(p: Vec, a: Vec, b: Vec): Float {
        val ab = b - a
        val t = (((p - a).x * ab.x + (p - a).y * ab.y) / max(ab.x * ab.x + ab.y * ab.y, 1f)).coerceIn(0f, 1f)
        return p.distTo(a + ab.scale(t))
    }
}
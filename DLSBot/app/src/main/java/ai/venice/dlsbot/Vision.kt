package ai.venice.dlsbot

import android.graphics.Bitmap
import org.opencv.android.Utils
import org.opencv.core.*
import org.opencv.imgproc.Imgproc
import kotlin.math.*

data class Frame(
    val ball: Pt?,
    val me: Pt?,
    val mates: List<Pt>,
    val opps: List<Pt>,
    val paused: Boolean,
    val ourGkMinX: Boolean?,   // true = GK ta ở nửa trái
    val debugg: String
)

/**
 * Pipeline thị giác. Chạy ở nửa độ phân giải (480x270), trả toạ độ full-res.
 */
class Vision {
    private val hsv = Mat(); private val lab = Mat()
    private val grass = Mat(); private val filled = Mat()
    private val onPitch = Mat(); private val white = Mat()
    private val cyan = Mat(); private val tmp = Mat()
    private val kernel = Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, Size(5.0, 5.0))

    var kitUs: FloatArray? = null
    var kitThem: FloatArray? = null
    private val prevBall = ArrayDeque<Pt>()
    private var bootCount = 0

    fun process(src: Bitmap): Frame {
        val full = Mat(); Utils.bitmapToMat(src, full)
        val m = Mat(); Imgproc.resize(full, m, Size(480.0, 270.0), 0.0, 0.0, Imgproc.INTER_AREA)
        Imgproc.cvtColor(m, hsv, Imgproc.COLOR_RGB2HSV)
        Imgproc.cvtColor(m, lab, Imgproc.COLOR_RGB2Lab)

        Core.inRange(hsv, Scalar(35.0, 60.0, 40.0), Scalar(85.0, 255.0, 255.0), grass)
        Imgproc.morphologyEx(grass, grass, Imgproc.MORPH_OPEN, kernel)

        // vùng sân = contour cỏ lớn nhất, tô đặc
        val gc = ArrayList<MatOfPoint>()
        Imgproc.findContours(grass.clone(), gc, Mat(), Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE)
        val pitch = gc.maxByOrNull { Imgproc.contourArea(it) }
            ?: return Frame(null, null, emptyList(), emptyList(), true, null, "no_pitch")
        filled.setTo(Scalar(0.0))
        Imgproc.drawContours(filled, listOf(pitch), -1, Scalar(255.0), -1)
        Core.subtract(filled, grass, onPitch)

        val paused = detectPause()
        val ball = detectBall(onPitch)
        val marker = detectMarker()

        // cầu thủ
        val pc = ArrayList<MatOfPoint>()
        Imgproc.findContours(onPitch.clone(), pc, Mat(), Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE)
        val mates = ArrayList<Pt>(); val opps = ArrayList<Pt>()
        var bestMe: Pt? = null; var bestMeD = 60f

        for (c in pc) {
            val a = Imgproc.contourArea(c).toInt()
            if (a < Config.MIN_BLOB || a > Config.MAX_BLOB) continue
            val r = Imgproc.boundingRect(c)
            val ar = r.height.toFloat() / max(r.width, 1)
            if (ar < 1.2f || ar > 4.5f) continue
            val ctr = Pt(r.x + r.width / 2f, r.y + r.height / 2f)
            val mean = meanLab(c) ?: continue
            val du = kitUs?.let { labDist(it, mean) } ?: 999f
            val dt = kitThem?.let { labDist(it, mean) } ?: 999f
            val p = Pt(ctr.x * 2f, ctr.y * 2f)

            if (du < Config.KIT_DIST && du <= dt) mates.add(p)
            else if (dt < Config.KIT_DIST) opps.add(p)
            else if (kitThem == null && kitUs != null && du > 60f) opps.add(p)

            if (marker != null) {
                val d = hypot(ctr.x - marker.x, ctr.y - marker.y)
                if (d < bestMeD && ctr.y > marker.y) { bestMeD = d; bestMe = p }
            }
        }

        // bootstrap kit ta từ marker xanh
        if (kitUs == null && marker != null && bestMe != null) {
            bootCount++
            val sx = (bestMe.x / 2f).toInt().coerceIn(0, 479)
            val sy = ((bestMe.y + 22) / 2f).toInt().coerceIn(0, 269)
            val v = labAt(sx, sy)
            if (v != null) kitUs = v
        }
        // kit đối thủ = màu phổ biến trong các blob chưa phân loại, xa kit ta
        if (kitThem == null && kitUs != null) {
            val cand = pc.asSequence()
                .filter { Imgproc.contourArea(it) in Config.MIN_BLOB.toDouble()..Config.MAX_BLOB.toDouble() }
                .mapNotNull { meanLab(it) }
                .filter { labDist(kitUs!!, it) > 55f }
                .toList()
            if (cand.size >= 3) kitThem = medianLab(cand)
        }

        // GK ta trên minimap → hướng tấn công
        val ourGkLeft = gkSide(mates)

        val dbg = "ball=${ball?.x?.toInt()},${ball?.y?.toInt()} me=${bestMe != null} " +
                "m=${mates.size} o=${opps.size} kit=${kitUs != null}/${kitThem != null}"

        return Frame(ball, bestMe, mates, opps, paused, ourGkLeft, dbg)
    }

    private fun detectPause(): Boolean {
        // pause icon sáng trên nền tối ở góc trên-trái
        val px = (Config.PAUSE_X / 2); val py = (Config.PAUSE_Y / 2)
        val r = Rect(px - 8, py - 8, 16, 16)
        val roi = Mat(hsv, r)
        val w = Mat(); Core.inRange(roi, Scalar(0.0, 0.0, 150.0), Scalar(180.0, 90.0, 255.0), w)
        return Core.countNonZero(w) > 14
    }

    private fun detectBall(onPitch: Mat): Pt? {
        Core.inRange(hsv, Scalar(0.0, 0.0, 168.0), Scalar(180.0, 62.0, 255.0), white)
        Core.bitwise_and(white, onPitch, white)
        Imgproc.morphologyEx(white, white, Imgproc.MORPH_OPEN, kernel)
        val cs = ArrayList<MatOfPoint>()
        Imgproc.findContours(white.clone(), cs, Mat(), Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE)

        var best: Pt? = null; var bestScore = -1.0
        for (c in cs) {
            val a = Imgproc.contourArea(c)
            if (a < 2.5 || a > 60.0) continue
            val r = Imgproc.boundingRect(c)
            if (r.y * 2 < Config.PITCH_T) continue
            val per = Imgproc.arcLength(MatOfPoint2f(*c.toArray()), true)
            if (per <= 0.0) continue
            val circ = 4 * Math.PI * a / (per * per)
            if (circ < 0.55) continue
            val p = Pt((r.x + r.width / 2f) * 2f, (r.y + r.height / 2f) * 2f)
            var s = circ * 10 - a * 0.05
            if (prevBall.size >= 2) {
                val v = p.distTo(prevBall.last())
                if (v < 120f) s += 4.0 else s -= 3.0
            }
            if (s > bestScore) { bestScore = s; best = p }
        }
        if (best != null) {
            prevBall.addLast(best); while (prevBall.size > 4) prevBall.removeFirst()
        } else prevBall.clear()
        return best
    }

    private fun detectMarker(): Pt? {
        Core.inRange(hsv, Scalar(85.0, 110.0, 130.0), Scalar(112.0, 255.0, 255.0), cyan)
        val cs = ArrayList<MatOfPoint>()
        Imgproc.findContours(cyan.clone(), cs, Mat(), Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE)
        var best: Pt? = null; var bestA = 18.0
        for (c in cs) {
            val a = Imgproc.contourArea(c)
            if (a < 12.0 || a > 260.0) continue
            if (a > bestA) { bestA = a; val r = Imgproc.boundingRect(c); best = Pt((r.x + r.width / 2f) * 2f, (r.y + r.height / 2f) * 2f) }
        }
        return best
    }

    private fun meanLab(c: MatOfPoint): FloatArray? {
        val mask = Mat.zeros(lab.size(), CvType.CV_8U)
        Imgproc.drawContours(mask, listOf(c), -1, Scalar(255.0), -1)
        val mv = Core.mean(lab, mask)
        return floatArrayOf(mv.`val`[0].toFloat(), mv.`val`[1].toFloat(), mv.`val`[2].toFloat())
    }

    private fun labAt(x: Int, y: Int): FloatArray? {
        if (x < 0 || y < 0 || x >= lab.cols() || y >= lab.rows()) return null
        val d = lab.get(y, x) ?: return null
        if (d.size < 3) return null
        return floatArrayOf(d[0].toFloat(), d[1].toFloat(), d[2].toFloat())
    }

    private fun medianLab(list: List<FloatArray>): FloatArray =
        FloatArray(3) { i -> list.map { it[i] }.sorted()[list.size / 2] }

    private fun labDist(a: FloatArray, b: FloatArray) =
        sqrt((a[0] - b[0]).pow(2) + (a[1] - b[1]).pow(2) + (a[2] - b[2]).pow(2))

    /** Đọc minimap: dot của ta ở nửa nào → GK ta ở nửa đó. */
    private fun gkSide(mates: List<Pt>): Boolean? {
        if (mates.isEmpty()) return null
        val xs = mates.map { it.x }
        val leftCount = xs.count { it < Config.MAP_L + 10 }
        val rightCount = xs.count { it > Config.MAP_R - 10 }
        return when {
            leftCount > rightCount -> true
            rightCount > leftCount -> false
            else -> null
        }
    }
}
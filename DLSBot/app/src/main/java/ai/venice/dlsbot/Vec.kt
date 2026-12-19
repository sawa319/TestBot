package ai.venice.dlsbot

import kotlin.math.hypot
import kotlin.math.sqrt

data class Vec(val x: Float, val y: Float) {
    val len get() = hypot(x, y)
    fun norm(): Vec { val l = len; return if (l < 0.001f) Vec(0f, 0f) else Vec(x / l, y / l) }
    fun scale(k: Float) = Vec(x * k, y * k)
    operator fun plus(o: Vec) = Vec(x + o.x, y + o.y)
    operator fun minus(o: Vec) = Vec(x - o.x, y - o.y)
}

fun Vec.distTo(o: Vec) = hypot(x - o.x, y - o.y)

data class Pt(val x: Float, val y: Float) {
    fun v() = Vec(x, y)
    fun distTo(o: Pt) = hypot(x - o.x, y - o.y)
}
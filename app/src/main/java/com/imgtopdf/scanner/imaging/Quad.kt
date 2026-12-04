package com.imgtopdf.scanner.imaging

import kotlin.math.hypot

/** Helpers for 4-corner quads stored as FloatArray(8): TL, TR, BR, BL. */
object Quad {
    fun order(xs: DoubleArray, ys: DoubleArray): FloatArray {
        val idx = xs.indices
        val tl = idx.minBy { xs[it] + ys[it] }
        val br = idx.maxBy { xs[it] + ys[it] }
        val tr = idx.minBy { ys[it] - xs[it] }
        val bl = idx.maxBy { ys[it] - xs[it] }
        return floatArrayOf(
            xs[tl].toFloat(), ys[tl].toFloat(), xs[tr].toFloat(), ys[tr].toFloat(),
            xs[br].toFloat(), ys[br].toFloat(), xs[bl].toFloat(), ys[bl].toFloat(),
        )
    }

    fun inset(w: Int, h: Int, frac: Float = 0.04f): FloatArray {
        val dx = w * frac; val dy = h * frac
        return floatArrayOf(dx, dy, w - dx, dy, w - dx, h - dy, dx, h - dy)
    }

    fun full(w: Int, h: Int) = floatArrayOf(0f, 0f, w.toFloat(), 0f, w.toFloat(), h.toFloat(), 0f, h.toFloat())

    fun scaled(q: FloatArray, s: Float) = FloatArray(8) { q[it] * s }

    fun isConvex(q: FloatArray): Boolean {
        var sign = 0
        for (i in 0 until 4) {
            val ax = q[2 * i]; val ay = q[2 * i + 1]
            val bx = q[2 * ((i + 1) % 4)]; val by = q[2 * ((i + 1) % 4) + 1]
            val cx = q[2 * ((i + 2) % 4)]; val cy = q[2 * ((i + 2) % 4) + 1]
            val cross = (bx - ax) * (cy - by) - (by - ay) * (cx - bx)
            val s = if (cross > 0) 1 else if (cross < 0) -1 else 0
            if (s == 0) return false
            if (sign == 0) sign = s else if (s != sign) return false
        }
        return true
    }

    fun area(q: FloatArray): Float {
        var a = 0f
        for (i in 0 until 4) {
            val j = (i + 1) % 4
            a += q[2 * i] * q[2 * j + 1] - q[2 * j] * q[2 * i + 1]
        }
        return kotlin.math.abs(a) / 2f
    }

    fun maxCornerDistance(a: FloatArray, b: FloatArray): Float {
        var m = 0f
        for (i in 0 until 4) m = maxOf(m, hypot(a[2 * i] - b[2 * i], a[2 * i + 1] - b[2 * i + 1]))
        return m
    }
}

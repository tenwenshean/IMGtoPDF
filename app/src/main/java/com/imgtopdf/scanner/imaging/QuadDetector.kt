package com.imgtopdf.scanner.imaging

import org.opencv.core.Core
import org.opencv.core.Mat
import org.opencv.core.MatOfInt
import org.opencv.core.MatOfPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.max
import kotlin.math.min

/**
 * Finds the page outline in a grayscale image. Tries several edge maps
 * (adaptive Canny, fixed Canny, Otsu threshold, morphological gradient) and
 * keeps the largest convex 4-corner hull.
 */
object QuadDetector {

    /** @return ordered quad (TL,TR,BR,BL) in [gray] pixel coords, or null. */
    fun detect(gray: Mat, minAreaFrac: Double = 0.12): FloatArray? {
        val scale = min(1.0, 500.0 / max(gray.cols(), gray.rows()))
        val small = Mat()
        if (scale < 1.0) Imgproc.resize(gray, small, Size(), scale, scale, Imgproc.INTER_AREA) else gray.copyTo(small)
        Imgproc.GaussianBlur(small, small, Size(5.0, 5.0), 0.0)
        val area = small.total().toDouble()
        val mean = Core.mean(small).`val`[0]
        val kernel = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(3.0, 3.0))
        val edges = Mat()
        var found: FloatArray? = null
        try {
            for (pass in 0 until 4) {
                when (pass) {
                    0 -> Imgproc.Canny(small, edges, max(10.0, 0.5 * mean), min(255.0, 1.25 * mean))
                    1 -> Imgproc.Canny(small, edges, 25.0, 75.0)
                    2 -> Imgproc.threshold(small, edges, 0.0, 255.0, Imgproc.THRESH_BINARY + Imgproc.THRESH_OTSU)
                    3 -> {
                        Imgproc.morphologyEx(small, edges, Imgproc.MORPH_GRADIENT, Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, Size(5.0, 5.0)))
                        Imgproc.threshold(edges, edges, 0.0, 255.0, Imgproc.THRESH_BINARY + Imgproc.THRESH_OTSU)
                    }
                }
                if (pass < 2) {
                    Imgproc.dilate(edges, edges, kernel)
                    Imgproc.morphologyEx(edges, edges, Imgproc.MORPH_CLOSE, kernel)
                }
                found = findQuad(edges, area, minAreaFrac)
                if (found != null) break
            }
        } finally {
            small.release(); edges.release(); kernel.release()
        }
        return found?.let { q -> FloatArray(8) { (q[it] / scale).toFloat() } }
    }

    private fun findQuad(bin: Mat, area: Double, minAreaFrac: Double): FloatArray? {
        val contours = ArrayList<MatOfPoint>()
        val hier = Mat()
        Imgproc.findContours(bin.clone(), contours, hier, Imgproc.RETR_LIST, Imgproc.CHAIN_APPROX_SIMPLE)
        hier.release()
        val hulls = contours.mapNotNull { c ->
            if (c.total() < 4) return@mapNotNull null
            val idx = MatOfInt()
            Imgproc.convexHull(c, idx)
            val pts = c.toArray()
            val hull = MatOfPoint(*idx.toArray().map { pts[it] }.toTypedArray())
            idx.release()
            hull to Imgproc.contourArea(hull)
        }.sortedByDescending { it.second }.take(8)
        contours.forEach { it.release() }

        // Reject hulls that hug the whole frame border (usually the table/background).
        val maxArea = area * 0.98
        for ((hull, a) in hulls) {
            if (a < area * minAreaFrac) break
            if (a > maxArea) continue
            val h2 = MatOfPoint2f(*hull.toArray())
            val peri = Imgproc.arcLength(h2, true)
            for (eps in doubleArrayOf(0.02, 0.03, 0.045, 0.06)) {
                val approx = MatOfPoint2f()
                Imgproc.approxPolyDP(h2, approx, eps * peri, true)
                if (approx.total() == 4L) {
                    val p: Array<Point> = approx.toArray()
                    val q = Quad.order(DoubleArray(4) { p[it].x }, DoubleArray(4) { p[it].y })
                    if (Quad.isConvex(q)) return q
                }
                if (approx.total() < 4) break
            }
        }
        return null
    }

}

package com.imgtopdf.scanner.imaging

import android.graphics.Bitmap
import com.imgtopdf.scanner.data.FilterMode
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfDouble
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * The scan pipeline:
 *  1. perspective-warp the selected quad to a flat page
 *  2. upscale small captures so text has enough pixels
 *  3. measure blur (variance of Laplacian) and, if needed, deconvolve it
 *     (Richardson–Lucy with a Gaussian PSF sized from the blur score) + unsharp mask
 *  4. filter: shadow/illumination removal → white paper, crisp ink ("computer-generated" look)
 */
object DocProcessor {

    const val TARGET_LONG_SIDE = 2400.0

    class Prepared(val rgb: Mat, val blurScore: Double, val deblurSigma: Double) {
        fun release() = rgb.release()
    }

    fun bitmapToRgb(b: Bitmap): Mat {
        val rgba = Mat()
        Utils.bitmapToMat(b, rgba)
        val rgb = Mat()
        Imgproc.cvtColor(rgba, rgb, Imgproc.COLOR_RGBA2RGB)
        rgba.release()
        return rgb
    }

    fun matToBitmap(m: Mat): Bitmap {
        val bmp = Bitmap.createBitmap(m.cols(), m.rows(), Bitmap.Config.ARGB_8888)
        Utils.matToBitmap(m, bmp)
        return bmp
    }

    fun detectInBitmap(b: Bitmap): FloatArray? {
        val rgb = bitmapToRgb(b)
        val gray = Mat()
        Imgproc.cvtColor(rgb, gray, Imgproc.COLOR_RGB2GRAY)
        rgb.release()
        return try { QuadDetector.detect(gray) } finally { gray.release() }
    }

    fun warp(src: Mat, q: FloatArray): Mat {
        val w = max(hypot(q[2] - q[0], q[3] - q[1]), hypot(q[4] - q[6], q[5] - q[7])).toDouble()
        val h = max(hypot(q[6] - q[0], q[7] - q[1]), hypot(q[4] - q[2], q[5] - q[3])).toDouble()
        val srcPts = MatOfPoint2f(
            Point(q[0].toDouble(), q[1].toDouble()), Point(q[2].toDouble(), q[3].toDouble()),
            Point(q[4].toDouble(), q[5].toDouble()), Point(q[6].toDouble(), q[7].toDouble()),
        )
        val dstPts = MatOfPoint2f(Point(0.0, 0.0), Point(w - 1, 0.0), Point(w - 1, h - 1), Point(0.0, h - 1))
        val m = Imgproc.getPerspectiveTransform(srcPts, dstPts)
        val out = Mat()
        Imgproc.warpPerspective(src, out, m, Size(max(w, 8.0), max(h, 8.0)), Imgproc.INTER_CUBIC, Core.BORDER_REPLICATE)
        m.release(); srcPts.release(); dstPts.release()
        return out
    }

    /** Variance of the Laplacian on a 1200px-normalised gray copy. Higher = sharper. */
    fun blurScore(img: Mat): Double {
        val gray = Mat()
        if (img.channels() == 3) Imgproc.cvtColor(img, gray, Imgproc.COLOR_RGB2GRAY) else img.copyTo(gray)
        val s = 1200.0 / max(gray.cols(), gray.rows())
        Imgproc.resize(gray, gray, Size(), s, s, if (s < 1) Imgproc.INTER_AREA else Imgproc.INTER_LINEAR)
        val score = laplacianVariance(gray)
        gray.release()
        return score
    }

    fun laplacianVariance(gray: Mat): Double {
        val lap = Mat()
        Imgproc.Laplacian(gray, lap, CvType.CV_64F)
        val mean = MatOfDouble(); val std = MatOfDouble()
        Core.meanStdDev(lap, mean, std)
        val v = std.toArray()[0].pow(2)
        lap.release(); mean.release(); std.release()
        return v
    }

    /** Estimated Gaussian blur radius at 1200px scale from the Laplacian variance. */
    fun sigmaForScore(score: Double): Double = when {
        score < 40 -> 2.0
        score < 90 -> 1.6
        score < 180 -> 1.2
        score < 400 -> 0.9
        else -> 0.6 // always a light crisping pass for the "printed" look
    }

    fun prepare(src: Bitmap, quad: FloatArray, deblur: Boolean): Prepared {
        val rgb = bitmapToRgb(src)
        var page = warp(rgb, quad)
        rgb.release()

        val score = blurScore(page)

        val longSide = max(page.cols(), page.rows()).toDouble()
        val up = min(2.5, TARGET_LONG_SIDE / longSide)
        if (up > 1.05 || up < 0.95) {
            val r = Mat()
            Imgproc.resize(page, r, Size(), up, up, if (up > 1) Imgproc.INTER_CUBIC else Imgproc.INTER_AREA)
            page.release(); page = r
        }

        var sigma = 0.0
        if (deblur) {
            sigma = sigmaForScore(score) * max(page.cols(), page.rows()) / 1200.0
            val d = deblurRgb(page, sigma)
            page.release(); page = d
        }
        return Prepared(page, score, sigma)
    }

    /** Deconvolve luminance only (avoids colour ringing), then a light unsharp mask. */
    fun deblurRgb(rgb: Mat, sigma: Double): Mat {
        val ycc = Mat()
        Imgproc.cvtColor(rgb, ycc, Imgproc.COLOR_RGB2YCrCb)
        val ch = ArrayList<Mat>()
        Core.split(ycc, ch)
        val iters = if (sigma > 3.0) 14 else 10
        val y = richardsonLucy(ch[0], sigma, iters)
        unsharp(y, 1.0 * max(1.0, sigma / 2), 0.6)
        ch[0].release(); ch[0] = y
        Core.merge(ch, ycc)
        val out = Mat()
        Imgproc.cvtColor(ycc, out, Imgproc.COLOR_YCrCb2RGB)
        ch.forEach { it.release() }; ycc.release()
        return out
    }

    /** Richardson–Lucy deconvolution with a Gaussian point-spread function. */
    fun richardsonLucy(y8: Mat, sigma: Double, iterations: Int): Mat {
        val obs = Mat()
        y8.convertTo(obs, CvType.CV_32F, 1.0 / 255.0)
        Core.add(obs, Scalar(0.01), obs)
        val est = obs.clone()
        val conv = Mat(); val ratio = Mat()
        val k = Size(0.0, 0.0)
        repeat(iterations) {
            Imgproc.GaussianBlur(est, conv, k, sigma)
            Core.max(conv, Scalar(1e-4), conv)
            Core.divide(obs, conv, ratio)
            Imgproc.GaussianBlur(ratio, ratio, k, sigma)
            Core.multiply(est, ratio, est)
        }
        Core.subtract(est, Scalar(0.01), est)
        val out = Mat()
        est.convertTo(out, CvType.CV_8U, 255.0)
        obs.release(); est.release(); conv.release(); ratio.release()
        return out
    }

    private fun unsharp(m: Mat, sigma: Double, amount: Double) {
        val blur = Mat()
        Imgproc.GaussianBlur(m, blur, Size(0.0, 0.0), sigma)
        Core.addWeighted(m, 1 + amount, blur, -amount, 0.0, m)
        blur.release()
    }

    /** Divide by an estimated paper background → removes shadows/uneven lighting. */
    fun flattenIllumination(ch: Mat): Mat {
        val small = Mat()
        Imgproc.resize(ch, small, Size(), 0.25, 0.25, Imgproc.INTER_AREA)
        var k = max(small.cols(), small.rows()) / 50
        if (k % 2 == 0) k++
        k = k.coerceIn(5, 41)
        val kernel = Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, Size(k.toDouble(), k.toDouble()))
        Imgproc.dilate(small, small, kernel)
        Imgproc.medianBlur(small, small, (2 * k + 1).coerceAtMost(81))
        Imgproc.GaussianBlur(small, small, Size(0.0, 0.0), k / 2.0)
        val bg = Mat()
        Imgproc.resize(small, bg, ch.size(), 0.0, 0.0, Imgproc.INTER_LINEAR)
        val out = Mat()
        Core.divide(ch, bg, out, 255.0)
        small.release(); bg.release(); kernel.release()
        return out
    }

    private fun levelsLut(lo: Int, hi: Int, gamma: Double): Mat {
        val lut = Mat(1, 256, CvType.CV_8UC1)
        val bytes = ByteArray(256) { i ->
            val t = ((i - lo).toDouble() / (hi - lo)).coerceIn(0.0, 1.0)
            (t.pow(gamma) * 255).toInt().coerceIn(0, 255).toByte()
        }
        lut.put(0, 0, bytes)
        return lut
    }

    fun applyFilter(prepared: Mat, mode: FilterMode, rotation: Int): Bitmap {
        val out: Mat = when (mode) {
            FilterMode.ORIGINAL -> prepared.clone()
            FilterMode.MAGIC -> {
                val ch = ArrayList<Mat>()
                Core.split(prepared, ch)
                val flat = ch.map { flattenIllumination(it) }
                ch.forEach { it.release() }
                val merged = Mat()
                Core.merge(flat, merged)
                flat.forEach { it.release() }
                val lut = levelsLut(45, 228, 1.35)
                Core.LUT(merged, lut, merged)
                lut.release()
                merged
            }
            FilterMode.GRAY -> {
                val g = Mat()
                Imgproc.cvtColor(prepared, g, Imgproc.COLOR_RGB2GRAY)
                val flat = flattenIllumination(g)
                g.release()
                val lut = levelsLut(40, 230, 1.4)
                Core.LUT(flat, lut, flat)
                lut.release()
                flat
            }
            FilterMode.BW -> {
                val g = Mat()
                Imgproc.cvtColor(prepared, g, Imgproc.COLOR_RGB2GRAY)
                val flat = flattenIllumination(g)
                g.release()
                var block = max(flat.cols(), flat.rows()) / 60
                if (block % 2 == 0) block++
                block = block.coerceAtLeast(15)
                val bw = Mat()
                Imgproc.adaptiveThreshold(flat, bw, 255.0, Imgproc.ADAPTIVE_THRESH_GAUSSIAN_C, Imgproc.THRESH_BINARY, block, 14.0)
                flat.release()
                // Smooth jagged edges slightly so text looks typeset, not pixelated.
                Imgproc.GaussianBlur(bw, bw, Size(0.0, 0.0), 0.7)
                bw
            }
        }
        when (((rotation % 360) + 360) % 360) {
            90 -> Core.rotate(out, out, Core.ROTATE_90_CLOCKWISE)
            180 -> Core.rotate(out, out, Core.ROTATE_180)
            270 -> Core.rotate(out, out, Core.ROTATE_90_COUNTERCLOCKWISE)
        }
        val bmp = matToBitmap(out)
        out.release()
        return bmp
    }
}

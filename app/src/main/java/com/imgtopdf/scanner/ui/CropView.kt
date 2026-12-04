package com.imgtopdf.scanner.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import com.imgtopdf.scanner.imaging.Quad
import kotlin.math.hypot
import kotlin.math.min

/**
 * Shows the captured photo with a draggable 4-corner crop polygon.
 * Corners move individually; edge handles move a whole side. A magnifier loupe
 * appears while dragging for pixel-precise placement.
 */
class CropView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {

    private val d = resources.displayMetrics.density
    private var bitmap: Bitmap? = null
    private val q = FloatArray(8) // in bitmap coordinates
    private val imgRect = RectF()
    private var scale = 1f
    private var active = -1 // 0..3 corners, 4..7 edges
    private var lastX = 0f; private var lastY = 0f
    private var touchX = 0f; private var touchY = 0f

    var onChanged: (() -> Unit)? = null

    private val bmpPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val shade = Paint().apply { color = Color.argb(150, 0, 0, 0) }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2.5f * d }
    private val handleFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val handleRing = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3 * d }
    private val loupeRing = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3 * d; color = Color.WHITE }
    private val cross = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(0, 200, 83); strokeWidth = 1.5f * d }
    private val path = Path()

    fun setImage(bmp: Bitmap, quad: FloatArray) {
        bitmap = bmp
        quad.copyInto(q)
        layoutImage()
        invalidate()
    }

    fun setQuad(quad: FloatArray) { quad.copyInto(q); invalidate(); onChanged?.invoke() }
    fun getQuad(): FloatArray = q.copyOf()
    fun isValid(): Boolean {
        val b = bitmap ?: return false
        return Quad.isConvex(q) && Quad.area(q) > b.width * b.height * 0.02f
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) { layoutImage() }

    private fun layoutImage() {
        val b = bitmap ?: return
        if (width == 0) return
        val pad = 24 * d
        scale = min((width - 2 * pad) / b.width, (height - 2 * pad) / b.height)
        val w = b.width * scale; val h = b.height * scale
        imgRect.set((width - w) / 2, (height - h) / 2, (width + w) / 2, (height + h) / 2)
    }

    private fun vx(bx: Float) = imgRect.left + bx * scale
    private fun vy(by: Float) = imgRect.top + by * scale

    override fun onDraw(canvas: Canvas) {
        val b = bitmap ?: return
        canvas.drawBitmap(b, null, imgRect, bmpPaint)
        path.reset()
        path.fillType = Path.FillType.EVEN_ODD
        path.addRect(imgRect, Path.Direction.CW)
        path.moveTo(vx(q[0]), vy(q[1]))
        for (i in 1 until 4) path.lineTo(vx(q[2 * i]), vy(q[2 * i + 1]))
        path.close()
        canvas.drawPath(path, shade)

        val color = if (isValid()) Color.rgb(30, 144, 255) else Color.rgb(255, 61, 61)
        line.color = color; handleRing.color = color
        path.reset()
        path.moveTo(vx(q[0]), vy(q[1]))
        for (i in 1 until 4) path.lineTo(vx(q[2 * i]), vy(q[2 * i + 1]))
        path.close()
        canvas.drawPath(path, line)

        // edge handles
        for (e in 0 until 4) {
            val (mx, my) = edgeMid(e)
            canvas.drawCircle(vx(mx), vy(my), 7 * d, handleFill)
            canvas.drawCircle(vx(mx), vy(my), 7 * d, handleRing)
        }
        // corner handles
        for (i in 0 until 4) {
            val r = if (active == i) 16 * d else 12 * d
            canvas.drawCircle(vx(q[2 * i]), vy(q[2 * i + 1]), r, handleFill)
            canvas.drawCircle(vx(q[2 * i]), vy(q[2 * i + 1]), r, handleRing)
        }
        if (active >= 0) drawLoupe(canvas, b)
    }

    private fun edgeMid(e: Int): Pair<Float, Float> {
        val a = e; val c = (e + 1) % 4
        return (q[2 * a] + q[2 * c]) / 2 to (q[2 * a + 1] + q[2 * c + 1]) / 2
    }

    private fun drawLoupe(canvas: Canvas, b: Bitmap) {
        val (fx, fy) = if (active < 4) q[2 * active] to q[2 * active + 1] else edgeMid(active - 4)
        val r = 60 * d
        val cx = if (touchX < width / 2) width - r - 16 * d else r + 16 * d
        val cy = r + 16 * d
        val zoom = 2.5f * scale
        canvas.save()
        path.reset(); path.addCircle(cx, cy, r, Path.Direction.CW)
        canvas.clipPath(path)
        canvas.drawColor(Color.BLACK)
        canvas.translate(cx - fx * zoom, cy - fy * zoom)
        canvas.scale(zoom, zoom)
        canvas.drawBitmap(b, 0f, 0f, bmpPaint)
        canvas.restore()
        canvas.drawLine(cx - 12 * d, cy, cx + 12 * d, cy, cross)
        canvas.drawLine(cx, cy - 12 * d, cx, cy + 12 * d, cross)
        canvas.drawCircle(cx, cy, r, loupeRing)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val b = bitmap ?: return false
        touchX = e.x; touchY = e.y
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                active = hit(e.x, e.y)
                lastX = e.x; lastY = e.y
                parent?.requestDisallowInterceptTouchEvent(active >= 0)
                invalidate()
                return active >= 0
            }
            MotionEvent.ACTION_MOVE -> {
                if (active < 0) return false
                val dx = (e.x - lastX) / scale; val dy = (e.y - lastY) / scale
                lastX = e.x; lastY = e.y
                if (active < 4) move(active, dx, dy, b)
                else { val a = active - 4; move(a, dx, dy, b); move((a + 1) % 4, dx, dy, b) }
                invalidate()
                onChanged?.invoke()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { active = -1; invalidate() }
        }
        return true
    }

    private fun move(i: Int, dx: Float, dy: Float, b: Bitmap) {
        q[2 * i] = (q[2 * i] + dx).coerceIn(0f, b.width.toFloat())
        q[2 * i + 1] = (q[2 * i + 1] + dy).coerceIn(0f, b.height.toFloat())
    }

    private fun hit(x: Float, y: Float): Int {
        val slop = 36 * d
        var best = -1; var bestD = slop
        for (i in 0 until 4) {
            val dd = hypot(vx(q[2 * i]) - x, vy(q[2 * i + 1]) - y)
            if (dd < bestD) { bestD = dd; best = i }
        }
        if (best >= 0) return best
        for (e in 0 until 4) {
            val (mx, my) = edgeMid(e)
            val dd = hypot(vx(mx) - x, vy(my) - y)
            if (dd < bestD) { bestD = dd; best = 4 + e }
        }
        return best
    }
}

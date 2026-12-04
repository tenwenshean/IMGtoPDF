package com.imgtopdf.scanner.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View
import kotlin.math.abs

/** Draws the live document box over the camera preview, smoothly animated. */
class DocOverlayView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {

    enum class State(val color: Int) {
        DETECTED(Color.rgb(30, 144, 255)),
        BLURRY(Color.rgb(255, 171, 0)),
        READY(Color.rgb(0, 200, 83)),
    }

    private val d = resources.displayMetrics.density
    private var target: FloatArray? = null
    private val cur = FloatArray(8)
    private var hasCur = false
    private var state = State.DETECTED
    private val path = Path()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3 * d; strokeJoin = Paint.Join.ROUND }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = Color.WHITE }

    fun setQuad(q: FloatArray?, st: State) {
        target = q
        state = st
        if (q == null) hasCur = false
        else if (!hasCur) { q.copyInto(cur); hasCur = true }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val t = target ?: return
        if (!hasCur) return
        var moving = false
        for (i in 0 until 8) {
            val delta = t[i] - cur[i]
            if (abs(delta) > 0.5f) moving = true
            cur[i] += delta * 0.35f
        }
        path.reset()
        path.moveTo(cur[0], cur[1]); path.lineTo(cur[2], cur[3]); path.lineTo(cur[4], cur[5]); path.lineTo(cur[6], cur[7]); path.close()
        fill.color = state.color; fill.alpha = 60
        stroke.color = state.color
        canvas.drawPath(path, fill)
        canvas.drawPath(path, stroke)
        for (i in 0 until 4) {
            canvas.drawCircle(cur[2 * i], cur[2 * i + 1], 7 * d, dot)
            stroke.strokeWidth = 2 * d
            canvas.drawCircle(cur[2 * i], cur[2 * i + 1], 7 * d, stroke)
            stroke.strokeWidth = 3 * d
        }
        if (moving) postInvalidateOnAnimation()
    }
}

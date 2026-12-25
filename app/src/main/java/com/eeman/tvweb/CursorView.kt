package com.eeman.tvweb

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.view.View

/** The on-screen arrow pointer. Fades out after a few seconds without movement. */
class CursorView(context: Context) : View(context) {

    var px = 0f
        private set
    var py = 0f
        private set

    private val density = resources.displayMetrics.density
    private val arrow = Path().apply {
        val s = 26f * density
        moveTo(0f, 0f)
        lineTo(0f, s)
        lineTo(s * 0.28f, s * 0.74f)
        lineTo(s * 0.48f, s * 1.12f)
        lineTo(s * 0.64f, s * 1.04f)
        lineTo(s * 0.45f, s * 0.68f)
        lineTo(s * 0.80f, s * 0.68f)
        close()
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK; style = Paint.Style.STROKE; strokeWidth = 2.5f * density
        strokeJoin = Paint.Join.ROUND
    }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(200, 60, 150, 255); style = Paint.Style.STROKE; strokeWidth = 4f * density
    }

    private var visible = true
    private var pulseUntil = 0L
    private val uiHandler = Handler(Looper.getMainLooper())
    private val hider = Runnable { visible = false; invalidate() }

    init {
        isClickable = false
        isFocusable = false
    }

    fun centre() {
        post {
            px = width / 2f
            py = height / 2f
            show()
        }
    }

    /** Moves the pointer; returns true if it was pushed against the top or bottom edge. */
    fun moveBy(dx: Float, dy: Float): Boolean {
        val nx = (px + dx).coerceIn(0f, width - 1f)
        val ny = (py + dy).coerceIn(0f, height - 1f)
        val pushed = dy != 0f && ny == py && (ny <= 0f || ny >= height - 1f)
        px = nx
        py = ny
        show()
        return pushed
    }

    fun show() {
        visible = true
        uiHandler.removeCallbacks(hider)
        uiHandler.postDelayed(hider, HIDE_AFTER_MS)
        invalidate()
    }

    fun hideNow() {
        uiHandler.removeCallbacks(hider)
        visible = false
        invalidate()
    }

    fun pulse() {
        pulseUntil = System.currentTimeMillis() + 180
        show()
        postDelayed({ invalidate() }, 200)
    }

    override fun onDraw(canvas: Canvas) {
        if (!visible) return
        if (System.currentTimeMillis() < pulseUntil) canvas.drawCircle(px, py, 18f * density, ring)
        canvas.save()
        canvas.translate(px, py)
        canvas.drawPath(arrow, fill)
        canvas.drawPath(arrow, stroke)
        canvas.restore()
    }

    companion object {
        private const val HIDE_AFTER_MS = 5000L
    }
}

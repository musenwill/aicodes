package io.github.musenwill.pedesis

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.view.MotionEvent
import android.view.View
import androidx.core.view.ViewCompat
import io.github.musenwill.pedesis.core.FadingStroke
import io.github.musenwill.pedesis.core.HitSound
import io.github.musenwill.pedesis.core.Params
import io.github.musenwill.pedesis.core.Polyline
import io.github.musenwill.pedesis.core.Session
import io.github.musenwill.pedesis.core.Tool
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * The screen as an adapter around a [Session]: MotionEvents go in, each draw runs one frame on
 * the clock, and what the session shows is painted. Nothing is decided here; this class only
 * translates events, caches paths and draws. The line shown is the very polyline the physics
 * uses, stroked at the same width the walls were built with, so ink and wall coincide exactly.
 */
class BallView(context: Context) : View(context) {
    /** The logic; read-only for tests and the curious. */
    lateinit var session: Session
        private set

    private val ownExecutor: ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(r, "settle").apply { isDaemon = true }
    }

    /** The hit sound; tests replace it, before or after the session exists. */
    var hitSound: HitSound = HitSound.None
        set(value) {
            field = value
            if (::session.isInitialized) session.sound = value
        }

    /** Where the judge runs; tests replace it with a direct executor. */
    var settleExecutor: Executor = ownExecutor
        set(value) {
            field = value
            if (::session.isInitialized) session.settleExecutor = value
        }

    /** Monotonic nanoseconds; tests replace it to render a chosen moment. */
    var clock: () -> Long = System::nanoTime

    // Painting. Paths are kept across frames and only appended to, so the frame loop allocates nothing.
    private val inkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val ballPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = BALL }
    private val linePath = Path()                 // the stroke on display: growing, frozen or kept ink
    private var lineSerial = 0                    // the stroke linePath was started for
    private var linePoints = 0                    // points of that stroke already in linePath
    private val fades = ArrayList<FadingStroke>()
    private val fadePaths = ArrayList<Path>()

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return
        val density = resources.displayMetrics.density.toDouble()
        if (::session.isInitialized) {
            session.resize(w, h)
        } else {
            // The verdict changes what the canvas shows while no touch is down: ask for the frame that shows it.
            session = Session(Params.fromScreen(w, h, density), hitSound, settleExecutor, { post { it(); invalidate() } })
            inkPaint.strokeWidth = (2 * session.params.lineHalfWidth).toFloat()
        }
        val band = (GESTURE_BAND_DP * density).toInt()
        ViewCompat.setSystemGestureExclusionRects(this, listOf(Rect(0, 0, band, h), Rect(w - band, 0, w, h)))
    }

    // ---------------------------------------------------------------- events

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val s = session
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val taken = s.pointerDown(event.getPointerId(0), event.x.toDouble(), event.y.toDouble(), tool(event, 0))
                if (taken) invalidate()
                return taken
            }
            MotionEvent.ACTION_MOVE -> for (i in 0 until event.pointerCount) {
                s.pointerMove(event.getPointerId(i), event.getX(i).toDouble(), event.getY(i).toDouble())
            }
            MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_UP -> s.pointerUp(event.getPointerId(event.actionIndex))
            MotionEvent.ACTION_CANCEL -> s.pointerCancel()
        }
        invalidate()
        return true
    }

    private fun tool(event: MotionEvent, index: Int): Tool = when (event.getToolType(index)) {
        MotionEvent.TOOL_TYPE_FINGER -> Tool.FINGER
        MotionEvent.TOOL_TYPE_STYLUS -> Tool.STYLUS
        MotionEvent.TOOL_TYPE_MOUSE -> Tool.MOUSE
        MotionEvent.TOOL_TYPE_ERASER -> Tool.ERASER
        else -> Tool.UNKNOWN
    }

    /** The clear button. */
    fun clear() {
        session.clear()
        invalidate()
    }

    /** Leaving the foreground: same as clearing, since nothing is ever saved. */
    fun leaveForeground() = clear()

    fun release() {
        session.release()
        ownExecutor.shutdown()
    }

    // ---------------------------------------------------------------- drawing

    /** One frame on the clock, then paint; the session says whether another frame must follow. */
    override fun onDraw(canvas: Canvas) {
        val nowNs = clock()
        val again = session.frame(nowNs)
        drawScene(canvas, nowNs / 1_000_000)
        if (again) postInvalidateOnAnimation()
    }

    private fun drawScene(canvas: Canvas, nowMs: Long) {
        canvas.drawColor(Color.WHITE)
        val model = session.model

        // Fading failures first, so a fresh stroke draws above them. One path per fading stroke, built once.
        val current = model.fadingStrokes(nowMs)
        if (current.size != fades.size || current.indices.any { current[it] !== fades[it] }) {
            fades.clear()
            fades.addAll(current)
            fadePaths.clear()
            for (f in current) fadePaths.add(pathOf(f.stroke))
        }
        for (i in fades.indices) {
            inkPaint.alpha = (fades[i].alpha(nowMs) * 255).toInt()
            canvas.drawPath(fadePaths[i], inkPaint)
        }
        inkPaint.alpha = 255

        // The stroke on display grows point by point under one serial (promote.md 5.3); a new serial, or
        // a line gone empty, means the path starts over.
        val n = model.linePoints
        if (lineSerial != model.strokeSerial || n < linePoints) {
            linePath.rewind()
            lineSerial = model.strokeSerial
            linePoints = 0
        }
        for (i in linePoints until n) {
            val x = model.lineX(i).toFloat()
            val y = model.lineY(i).toFloat()
            if (i == 0) linePath.moveTo(x, y) else linePath.lineTo(x, y)
        }
        linePoints = n
        canvas.drawPath(linePath, inkPaint)

        val ball = model.ball
        if (ball != null) canvas.drawCircle(ball.x.toFloat(), ball.y.toFloat(), session.params.ballRadius.toFloat(), ballPaint)
    }

    private fun pathOf(stroke: Polyline): Path = Path().also {
        it.moveTo(stroke.xs[0].toFloat(), stroke.ys[0].toFloat())
        for (i in 1 until stroke.size) it.lineTo(stroke.xs[i].toFloat(), stroke.ys[i].toFloat())
    }

    private companion object {
        const val GESTURE_BAND_DP = 24.0
        const val BALL = 0xFFE53935.toInt()
    }
}

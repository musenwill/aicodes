package io.github.musenwill.pedesis.core

import java.util.Random
import kotlin.math.PI

/**
 * Lets at most one sound through every [minIntervalMs]; anything sooner is dropped, never queued.
 * Times are nanoseconds from any monotonic clock.
 */
class SoundGate(val minIntervalMs: Long) {
    private var lastNs = Long.MIN_VALUE / 4

    fun offer(nowNs: Long): Boolean {
        if (nowNs - lastNs >= minIntervalMs * 1_000_000L) {
            lastNs = nowNs
            return true
        }
        return false
    }

    fun reset() { lastNs = Long.MIN_VALUE / 4 }
}

/**
 * Everything the user can do to the app and what it shows for it, as one state machine
 * (promote.md 4.2). Pure Kotlin and free of side effects: [Session] feeds the stroke events in
 * and reads the line, ball and fading strokes out. Settling runs elsewhere; the model only
 * hands the stroke over and takes the verdict back, dropping any verdict that arrives after a clear.
 */
class Model(var params: Params, val random: Random = Random()) {
    enum class State { BLANK, DRAWING, SETTLING, RUNNING }

    var state: State = State.BLANK
        private set

    /** Bumped by every clear; a verdict tagged with an older generation is stale. */
    var generation: Int = 0
        private set

    private var smoother: StrokeSmoother? = null
    private var frozen: Polyline? = null
    private var settleHandedOver = false
    private var inkPoly: Polyline? = null
    private val running = ArrayList<Physics>()      // one ball per qualifying region (6.3)
    private val gates = ArrayList<SoundGate>()      // each ball's own 50 ms gate (8)
    private val fades = ArrayList<FadingStroke>()

    /** The stroke that stayed after a success. */
    val ink: Polyline? get() = inkPoly
    /** The balls on the canvas, one per qualifying region; empty unless running. */
    val balls: List<Physics> = running

    /** The stroke being drawn or settled; null otherwise. */
    val wet: Polyline?
        get() = when (state) {
            State.DRAWING -> smoother!!.polyline()
            State.SETTLING -> frozen
            else -> null
        }

    /** Counts strokes. The line on display carries its stroke's number from the first point to the kept ink, so a renderer can cache it by number and only append. */
    var strokeSerial: Int = 0
        private set

    /** The line on display, whatever the state: the points published so far while drawing, the frozen stroke while settling, the kept ink (bridge included) while running. Empty otherwise. */
    val linePoints: Int
        get() = when (state) {
            State.DRAWING -> smoother!!.size
            State.SETTLING -> frozen!!.size
            State.RUNNING -> inkPoly!!.size
            State.BLANK -> 0
        }

    fun lineX(i: Int): Double = when (state) {
        State.DRAWING -> smoother!!.x(i)
        State.SETTLING -> frozen!!.xs[i]
        State.RUNNING -> inkPoly!!.xs[i]
        State.BLANK -> throw IndexOutOfBoundsException("no line on display")
    }

    fun lineY(i: Int): Double = when (state) {
        State.DRAWING -> smoother!!.y(i)
        State.SETTLING -> frozen!!.ys[i]
        State.RUNNING -> inkPoly!!.ys[i]
        State.BLANK -> throw IndexOutOfBoundsException("no line on display")
    }


    fun touchDown(x: Double, y: Double) {
        if (state != State.BLANK) return          // second finger, settling or running: ignored
        strokeSerial++
        smoother = StrokeSmoother(params.lineHalfWidth / 2).also { it.add(x, y) }
        state = State.DRAWING
    }

    fun touchMove(x: Double, y: Double) {
        if (state == State.DRAWING) smoother!!.add(x, y)
    }

    /** Finger lifted, or the system took the touch away: freeze the stroke and wait for the verdict. */
    fun touchUp() {
        if (state != State.DRAWING) return
        val s = smoother!!
        s.finish()
        frozen = s.polyline()
        smoother = null
        settleHandedOver = false
        state = State.SETTLING
    }

    /** The stroke to judge; null unless the model is settling and nobody took it yet. */
    fun takeStrokeToSettle(): Polyline? {
        if (state != State.SETTLING || settleHandedOver) return null
        settleHandedOver = true
        return frozen
    }

    /** Verdict from the judge. Must carry the generation read when the stroke was taken. */
    fun onSettled(gen: Int, result: Judgement) {
        if (gen != generation || state != State.SETTLING) return
        if (result.success) {
            inkPoly = result.stroke
            val index = SegmentIndex(result.stroke, 32.0)           // one index for all the balls
            for (spawn in result.spawns) {                           // every qualifying region gets its ball, however many there are
                val dir = random.nextDouble() * 2 * PI
                running.add(Physics(result.stroke, params, spawn.x, spawn.y, dir, shared = index))
                gates.add(SoundGate(SOUND_INTERVAL_MS))
            }
            frozen = null
            state = State.RUNNING
        } else {
            fades.add(FadingStroke(result.stroke))
            frozen = null
            state = State.BLANK
        }
    }

    /** The clear button, or leaving the foreground. */
    fun clear() {
        generation++
        smoother = null
        frozen = null
        inkPoly = null
        running.clear()
        gates.clear()
        fades.clear()
        state = State.BLANK
    }

    fun leaveForeground() = clear()

    /** Failed strokes still fading; each one's clock starts the first time it is asked about. */
    fun fadingStrokes(nowMs: Long): List<FadingStroke> {
        for (f in fades) if (f.startMs < 0) f.startMs = nowMs
        fades.removeAll { nowMs - it.startMs > FADE_MS }
        return fades
    }

    /** Runs every ball for one frame; returns how many hit sounds to play, gated per ball. */
    fun advance(dt: Double, nowNs: Long): Int {
        var sounds = 0
        for (i in running.indices) {
            val gate = gates[i]
            running[i].advance(dt) { if (gate.offer(nowNs)) sounds++ }
        }
        return sounds
    }

    private companion object {
        const val SOUND_INTERVAL_MS = 50L
        const val FADE_MS = 300L
    }
}

/** A failed stroke on its way out: alpha runs linearly from 1 to 0 over 300 ms from the first frame it is shown. */
class FadingStroke(val stroke: Polyline) {
    var startMs: Long = -1
        internal set

    fun alpha(nowMs: Long): Double {
        if (startMs < 0) startMs = nowMs
        val t = (nowMs - startMs).toDouble() / 300.0
        return if (t <= 0.0) 1.0 else if (t >= 1.0) 0.0 else 1.0 - t
    }
}

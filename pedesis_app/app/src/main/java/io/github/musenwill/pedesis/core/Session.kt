package io.github.musenwill.pedesis.core

import java.util.Random
import java.util.concurrent.Executor
import kotlin.math.max

/** What touched the screen (promote.md 6.1). Fingers and styluses draw; UNKNOWN is let through too so that no touch panel can be left unable to draw. */
enum class Tool(val draws: Boolean) {
    FINGER(true), STYLUS(true), MOUSE(false), ERASER(false), UNKNOWN(true);
}

/**
 * One foreground session: everything the UI can do (touch, clear, leave, one frame) over a
 * [Model], with the side effects the model deliberately has none of: the hit sound, and the
 * judge running somewhere else and its verdict coming back. Pure Kotlin; the Android layer
 * only translates events, keeps path caches and draws what [model] shows.
 */
class Session(
    params: Params,
    var sound: HitSound = HitSound.None,
    var settleExecutor: Executor,
    private val deliver: (() -> Unit) -> Unit,
    random: Random = Random(),
) {
    val model = Model(params, random)

    /** The judge's view of the canvas; [resize] is the only thing that changes it. */
    var params: Params = params
        private set

    private var drawingPointer = NO_POINTER
    private var lastTickNs = 0L          // 0 while no frame loop runs

    // ---------------------------------------------------------------- input (4.2, 6.1)

    /** A pointer touched the canvas. False tells the UI this touch is not ours and it may pass it on. */
    fun pointerDown(id: Int, x: Double, y: Double, tool: Tool): Boolean {
        if (!tool.draws) return false
        // Only a blank canvas starts a stroke; the other states consume the touch and do nothing.
        if (model.state == Model.State.BLANK) {
            drawingPointer = id
            model.touchDown(x, y)
        }
        return true
    }

    fun pointerMove(id: Int, x: Double, y: Double) {
        if (id == drawingPointer) model.touchMove(x, y)
    }

    /** A pointer lifted; only the one that draws matters, and it matters even if others stay down. */
    fun pointerUp(id: Int) {
        if (id == drawingPointer) finishStroke()
    }

    /** The system took the whole touch away: that counts as lifting the drawing finger. */
    fun pointerCancel() {
        if (drawingPointer != NO_POINTER) finishStroke()
    }

    private fun finishStroke() {
        drawingPointer = NO_POINTER
        model.touchUp()
        settle()
    }

    /** Runs the judge on [settleExecutor] and hands the verdict back through [deliver]; the model drops a stale one. */
    private fun settle() {
        val gen = model.generation
        val stroke = model.takeStrokeToSettle() ?: return
        val p = params
        settleExecutor.execute {
            val verdict = Judge.settle(stroke, p)
            deliver { model.onSettled(gen, verdict) }
        }
    }

    // ---------------------------------------------------------------- clear, leave, release (4.3, 6.5)

    /** The clear button, or leaving the foreground: blank at once, a running judge voided, the sound cut off. */
    fun clear() {
        model.clear()
        drawingPointer = NO_POINTER
        sound.stop()
    }

    fun leaveForeground() = clear()

    fun release() {
        sound.release()
    }

    /** Split screen or freeform: only the canvas bounds change; whatever runs keeps running. */
    fun resize(widthPx: Int, heightPx: Int) {
        params = params.copy(width = widthPx.toDouble(), height = heightPx.toDouble())
        model.params = params
    }

    // ---------------------------------------------------------------- frame loop (4.1)

    /**
     * One frame: physics, hit sounds, fades. Returns true while frames must keep coming,
     * that is while drawing, while a ball runs or while a failure is fading; a settling
     * canvas with nothing fading needs none. The first frame after a pause never moves anything.
     */
    fun frame(nowNs: Long): Boolean {
        val fades = model.fadingStrokes(nowNs / 1_000_000)      // also starts and ends their clocks
        val s = model.state
        if (s != Model.State.DRAWING && s != Model.State.RUNNING && fades.isEmpty()) {
            lastTickNs = 0L
            return false
        }
        val dt = if (lastTickNs == 0L) 0.0 else max(0L, nowNs - lastTickNs) / 1e9
        lastTickNs = nowNs
        repeat(model.advance(dt, nowNs)) { sound.play() }
        return true
    }

    private companion object {
        const val NO_POINTER = -1
    }
}

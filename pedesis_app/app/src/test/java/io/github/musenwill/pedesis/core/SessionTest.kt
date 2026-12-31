package io.github.musenwill.pedesis.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

/**
 * The logic the Android layer used to carry (promote.md 4.1 frame loop, 4.2 input rules,
 * 6.2 settling off the caller's thread, 6.5 and 8 side effects), now in plain Kotlin.
 * The judge and the delivery of its verdict are queued by the rig, so threading is decided by the test.
 */
class SessionTest {
    private val circle = T.circle(540.0, 1200.0, 400.0)
    private val open = T.polylineOf(100.0, 100.0, 300.0, 100.0, 300.0, 400.0, 100.0, 400.0)   // a U: no region

    private class RecordingSound : HitSound {
        var plays = 0
        var stops = 0
        var releases = 0
        override fun play() { plays++ }
        override fun stop() { stops++ }
        override fun release() { releases++ }
    }

    private class Rig {
        val judge = ArrayList<Runnable>()
        val main = ArrayList<() -> Unit>()
        val sound = RecordingSound()
        val session = Session(T.P, sound, { judge.add(it) }, { main.add(it) }, Random(7L))
        fun runJudge() = judge.removeAt(0).run()
        fun deliver() = main.removeAt(0).invoke()
    }

    private fun Rig.draw(poly: Polyline, pointer: Int = 1) {
        session.pointerDown(pointer, poly.xs[0], poly.ys[0], Tool.FINGER)
        for (i in 1 until poly.size) session.pointerMove(pointer, poly.xs[i], poly.ys[i])
        session.pointerUp(pointer)
    }

    /** Draws a circle and lets the verdict through: a ball is running afterwards. */
    private fun running(): Rig = Rig().also { it.draw(circle); it.runJudge(); it.deliver() }

    // ---------------------------------------------------------------- input rules (4.2, 6.1)

    @Test fun `a finger down on a blank canvas starts the stroke and the touch counts as consumed`() {
        val s = Rig().session
        assertTrue(s.pointerDown(7, 100.0, 200.0, Tool.FINGER))
        assertEquals(Model.State.DRAWING, s.model.state)
        assertEquals(1, s.model.strokeSerial)
        s.pointerMove(7, 150.0, 200.0); s.pointerMove(7, 200.0, 200.0)
        assertTrue("the line follows the finger", s.model.linePoints >= 1)
        assertEquals("the stroke starts exactly where the finger landed", 100.0, s.model.lineX(0), 0.0)
        assertEquals(200.0, s.model.lineY(0), 0.0)
    }

    @Test fun `a stylus and an unknown tool draw like a finger`() {
        for (tool in listOf(Tool.STYLUS, Tool.UNKNOWN)) {
            val s = Rig().session
            assertTrue(s.pointerDown(0, 10.0, 10.0, tool))
            assertEquals(Model.State.DRAWING, s.model.state)
        }
    }

    @Test fun `a mouse or an eraser does not draw and the touch is left alone`() {
        val s = Rig().session
        for (tool in listOf(Tool.MOUSE, Tool.ERASER)) assertFalse(s.pointerDown(1, 100.0, 200.0, tool))
        assertEquals(Model.State.BLANK, s.model.state)
        assertEquals(0, s.model.linePoints)
    }

    @Test fun `only the pointer that started the stroke draws`() {
        val s = Rig().session
        s.pointerDown(1, 100.0, 100.0, Tool.FINGER)
        s.pointerMove(1, 200.0, 100.0)
        val n = s.model.linePoints
        s.pointerDown(2, 500.0, 500.0, Tool.FINGER)
        s.pointerMove(2, 600.0, 500.0)
        assertEquals(n, s.model.linePoints)
        assertEquals("no second stroke", 1, s.model.strokeSerial)
        s.pointerUp(2)                                      // the other finger lifts: nothing happens
        assertEquals(Model.State.DRAWING, s.model.state)
        s.pointerMove(1, 300.0, 100.0)
        assertTrue("the first finger keeps drawing", s.model.linePoints > n)
    }

    @Test fun `lifting the drawing finger while another stays down finishes the stroke and the rest draws nothing`() {
        val r = Rig()
        val s = r.session
        s.pointerDown(1, circle.xs[0], circle.ys[0], Tool.FINGER)
        for (i in 1 until circle.size) s.pointerMove(1, circle.xs[i], circle.ys[i])
        s.pointerDown(2, 500.0, 500.0, Tool.FINGER)
        s.pointerUp(1)
        assertEquals(Model.State.SETTLING, s.model.state)
        r.runJudge(); r.deliver()
        assertEquals(Model.State.RUNNING, s.model.state)
        val inkPoints = s.model.linePoints
        s.pointerMove(2, 10.0, 10.0); s.pointerUp(2)        // the finger that is still down
        assertEquals(Model.State.RUNNING, s.model.state)
        assertEquals(inkPoints, s.model.linePoints)
        assertEquals(1, s.model.strokeSerial)
    }

    @Test fun `the system cancelling the touch finishes the stroke`() {
        val r = Rig()
        val s = r.session
        s.pointerDown(1, circle.xs[0], circle.ys[0], Tool.FINGER)
        for (i in 1 until circle.size) s.pointerMove(1, circle.xs[i], circle.ys[i])
        s.pointerCancel()
        assertEquals(Model.State.SETTLING, s.model.state)
        val frozen = s.model.linePoints
        s.pointerMove(1, 0.0, 0.0)
        assertEquals("no longer drawing", frozen, s.model.linePoints)
        r.runJudge(); r.deliver()
        assertEquals(Model.State.RUNNING, s.model.state)
    }

    @Test fun `touches are ignored while settling and while a ball runs but still count as consumed`() {
        for (running in listOf(false, true)) {
            val r = Rig()
            val s = r.session
            if (running) { r.draw(circle); r.runJudge(); r.deliver() } else r.draw(circle)
            val state = s.model.state
            val points = s.model.linePoints
            val serial = s.model.strokeSerial
            val queued = r.judge.size
            assertTrue(s.pointerDown(9, 10.0, 10.0, Tool.FINGER))
            s.pointerMove(9, 20.0, 20.0); s.pointerUp(9)
            assertEquals(state, s.model.state)
            assertEquals(points, s.model.linePoints)
            assertEquals(serial, s.model.strokeSerial)
            assertEquals("nothing new to judge", queued, r.judge.size)
        }
    }

    // ---------------------------------------------------------------- settling (6.2)

    @Test fun `the judge runs on the settle executor and the verdict comes back through the deliverer`() {
        val r = Rig()
        r.draw(circle)
        assertEquals(Model.State.SETTLING, r.session.model.state)
        assertEquals(1, r.judge.size)
        assertEquals("nothing delivered yet", 0, r.main.size)
        r.runJudge()
        assertEquals("the verdict waits for delivery", Model.State.SETTLING, r.session.model.state)
        assertEquals(1, r.main.size)
        r.deliver()
        assertEquals(Model.State.RUNNING, r.session.model.state)
        assertEquals(1, r.session.model.balls.size)
        assertEquals(0, r.judge.size); assertEquals(0, r.main.size)
    }

    @Test fun `clearing while the judge runs voids the verdict`() {
        val r = Rig()
        r.draw(circle)
        r.session.clear()
        r.runJudge(); r.deliver()
        assertEquals(Model.State.BLANK, r.session.model.state)
        assertTrue(r.session.model.balls.isEmpty())
        assertEquals("not even a fade", 0, r.session.model.fadingStrokes(0).size)
    }

    @Test fun `a failed stroke comes back as a fade and the canvas is drawable again`() {
        val r = Rig()
        r.draw(open)
        r.runJudge(); r.deliver()
        assertEquals(Model.State.BLANK, r.session.model.state)
        assertEquals(1, r.session.model.fadingStrokes(0).size)
        assertTrue(r.session.pointerDown(3, 10.0, 10.0, Tool.FINGER))
        assertEquals(Model.State.DRAWING, r.session.model.state)
        assertEquals(2, r.session.model.strokeSerial)
    }

    // ---------------------------------------------------------------- frame loop (4.1)

    @Test fun `a blank canvas and a settling canvas without fades need no frames`() {
        val r = Rig()
        assertFalse(r.session.frame(1_000_000_000L))
        r.draw(circle)
        assertFalse(r.session.frame(1_000_000_000L))
        r.session.clear()
        assertTrue("a stroke being drawn animates", r.session.pointerDown(1, 5.0, 5.0, Tool.FINGER))
        assertTrue(r.session.frame(1L))
    }

    @Test fun `the first frame of a loop never moves the ball and later frames pass the elapsed time`() {
        val s = running().session
        val b = s.model.balls.single()
        val x0 = b.x; val y0 = b.y
        var now = 1_000_000_000L
        assertTrue(s.frame(now))
        assertEquals("first frame: no time passes", x0, b.x, 0.0)
        assertEquals(y0, b.y, 0.0)
        // A straight simulation of the same ball in the same (smoothed) ink, with the same velocity bit for bit,
        // since a bounce amplifies the smallest difference.
        val reference = Physics(s.model.ink!!, T.P, x0, y0, 0.0).apply { vx = b.vx; vy = b.vy }
        repeat(59) {                                    // one more second at 60 fps
            now += 16_666_667L
            assertTrue(s.frame(now))
            reference.advance(16_666_667.0 / 1e9)
        }
        assertEquals("the same sub-steps a straight simulation takes", reference.subSteps, b.subSteps)
        assertEquals(reference.x, b.x, 1e-9)
        assertEquals(reference.y, b.y, 1e-9)
    }

    @Test fun `a clock that goes backwards does not move the ball`() {
        val s = running().session
        val b = s.model.balls.single()
        s.frame(10_000_000_000L); s.frame(10_500_000_000L)
        val steps = b.subSteps
        assertTrue(s.frame(10_400_000_000L))
        assertEquals(steps, b.subSteps)
    }

    @Test fun `once the loop has stopped the next first frame does not jump`() {
        val r = running()
        val s = r.session
        s.frame(1_000_000_000L); s.frame(1_016_666_667L); s.frame(1_033_333_334L)
        s.clear()
        assertFalse(s.frame(2_000_000_000L))
        r.draw(circle); r.runJudge(); r.deliver()
        val b = s.model.balls.single()
        val x0 = b.x
        assertTrue(s.frame(900_000_000_000L))           // long after: still no jump
        assertEquals(x0, b.x, 0.0)
    }

    @Test fun `a failed stroke keeps the frames coming until its 300 ms are over`() {
        val r = Rig()
        r.draw(open); r.runJudge(); r.deliver()
        val s = r.session
        assertTrue(s.frame(5_000_000_000L))
        assertTrue(s.frame(5_000_000_000L + 299_000_000L))
        assertFalse(s.frame(5_000_000_000L + 301_000_000L))
    }

    // ---------------------------------------------------------------- side effects (6.5, 8)

    @Test fun `every collision the gate lets through is played once`() {
        val r = running()
        val b = r.session.model.balls.single()
        var now = 1_000_000_000L
        repeat(240) { now += 16_666_667L; r.session.frame(now) }      // 4 s
        assertTrue("bounces ${b.collisions}", b.collisions >= 4)
        assertEquals(b.collisions, r.sound.plays)
    }

    @Test fun `clearing and leaving the foreground stop the sound and blank the canvas`() {
        val r = running()
        r.session.clear()
        assertEquals(1, r.sound.stops)
        assertEquals(Model.State.BLANK, r.session.model.state)
        assertTrue(r.session.model.balls.isEmpty())
        r.session.leaveForeground()
        assertEquals(2, r.sound.stops)
        assertEquals(Model.State.BLANK, r.session.model.state)
    }

    @Test fun `release releases the sound`() {
        val r = running()
        r.session.release()
        assertEquals(1, r.sound.releases)
    }

    @Test fun `a resize only changes the canvas bounds`() {
        val s = running().session
        s.resize(720, 1600)
        assertEquals(720.0, s.params.width, 0.0)
        assertEquals(1600.0, s.params.height, 0.0)
        assertEquals(720.0, s.model.params.width, 0.0)
        assertEquals("density-based lengths stay", T.P.ballRadius, s.params.ballRadius, 0.0)
        assertEquals(Model.State.RUNNING, s.model.state)
    }
}

class ParamsTest {
    @Test fun `from screen converts every dp length by the density`() {
        val p = Params.fromScreen(1080, 2400, 3.0)
        assertEquals(1080.0, p.width, 0.0)
        assertEquals(2400.0, p.height, 0.0)
        assertEquals(12.0, p.lineHalfWidth, 0.0)        // 8dp line
        assertEquals(42.0, p.ballRadius, 0.0)           // 28dp ball
        assertEquals(1800.0, p.speed, 0.0)              // 600dp/s
        assertEquals(72.0, p.bridgeMax, 0.0)            // 24dp
        assertEquals(84.0, p.minClearance, 0.0)         // d
        assertEquals(2.0, p.gridCell, 0.0)
        assertEquals("the reference phone of the core tests", T.P, p)
        assertEquals(8.0, Params.fromScreen(786, 1746, 2.0).lineHalfWidth, 0.0)
    }
}

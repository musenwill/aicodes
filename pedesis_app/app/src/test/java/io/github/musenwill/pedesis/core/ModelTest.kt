package io.github.musenwill.pedesis.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** promote.md 4.2 (state table), 6.5 (clear), 8 (sound spacing). */
class SoundGateTest {
    @Test fun `first sound plays and the next ones wait 50 ms`() {
        val g = SoundGate(50)
        assertTrue(g.offer(1_000_000_000L))
        assertFalse(g.offer(1_000_000_000L + 49_999_999L))
        assertTrue(g.offer(1_000_000_000L + 50_000_000L))        // exactly 50 ms is allowed
        assertFalse(g.offer(1_000_000_000L + 50_000_001L))
        assertTrue(g.offer(1_000_000_000L + 100_000_000L))
    }

    @Test fun `reset lets the next sound through`() {
        val g = SoundGate(50)
        assertTrue(g.offer(0))
        g.reset()
        assertTrue(g.offer(1))
    }
}

class ModelTest {
    private val p = T.P
    private val circle = T.circle(540.0, 1200.0, 400.0)

    /** Feeds a closed circle as if drawn, then lifts the finger. */
    private fun drawLoop(m: Model, poly: Polyline) {
        m.touchDown(poly.xs[0], poly.ys[0])
        for (i in 1 until poly.size) m.touchMove(poly.xs[i], poly.ys[i])
        m.touchUp()
    }

    private fun settleSync(m: Model, poly: Polyline) {
        drawLoop(m, poly)
        val gen = m.generation
        val toJudge = m.takeStrokeToSettle()
        assertNotNull(toJudge)
        m.onSettled(gen, Judge.settle(toJudge!!, p))
    }

    @Test fun `blank then finger down starts drawing`() {
        val m = Model(p)
        assertEquals(Model.State.BLANK, m.state)
        m.touchDown(100.0, 100.0)
        assertEquals(Model.State.DRAWING, m.state)
        m.touchMove(110.0, 100.0); m.touchMove(120.0, 100.0)
        assertTrue("wet stroke grows", m.wet!!.size >= 2)
        assertNull(m.ink); assertTrue(m.balls.isEmpty())
    }

    @Test fun `finger up hands the stroke to the judge and a success starts the ball`() {
        val m = Model(p, Random(1L))
        m.touchDown(circle.xs[0], circle.ys[0])
        for (i in 1 until circle.size) m.touchMove(circle.xs[i], circle.ys[i])
        m.touchUp()
        assertEquals(Model.State.SETTLING, m.state)
        assertTrue("no ball before the verdict", m.balls.isEmpty())
        val toJudge = m.takeStrokeToSettle()
        assertNotNull(toJudge)
        assertNull("only one take", m.takeStrokeToSettle())
        val gen = m.generation
        m.onSettled(gen, Judge.settle(toJudge!!, p))
        assertEquals(Model.State.RUNNING, m.state)
        assertNotNull(m.ink)
        assertEquals(toJudge.size, m.ink!!.size)
        val b = m.balls.single()
        assertEquals(p.speed, hypot(b.vx, b.vy), p.speed * 1e-12)
        assertTrue(hypot(b.x - 540.0, b.y - 1200.0) < 0.01)
    }

    @Test fun `a failed stroke fades out for 300 ms and drawing is free again at once`() {
        val m = Model(p)
        val arc = T.polylineOf(100.0, 100.0, 300.0, 100.0, 300.0, 400.0, 100.0, 400.0)   // open U: no region
        m.touchDown(arc.xs[0], arc.ys[0]); for (i in 1 until arc.size) m.touchMove(arc.xs[i], arc.ys[i]); m.touchUp()
        val gen = m.generation
        val toJudge = m.takeStrokeToSettle()!!
        m.onSettled(gen, Judge.settle(toJudge, p))
        assertEquals(Model.State.BLANK, m.state)
        assertTrue(m.balls.isEmpty()); assertNull(m.ink)
        val now = 5_000L
        val fading = m.fadingStrokes(now)
        assertEquals(1, fading.size)
        assertEquals(1.0, fading[0].alpha(now), 1e-9)
        assertEquals(0.5, m.fadingStrokes(now + 150)[0].alpha(now + 150), 1e-9)
        assertEquals(0.0, m.fadingStrokes(now + 300)[0].alpha(now + 300), 1e-9)
        // drawing again immediately works and the old stroke keeps fading
        m.touchDown(50.0, 50.0)
        assertEquals(Model.State.DRAWING, m.state)
        assertEquals(1, m.fadingStrokes(now + 250).size)
        assertEquals("gone after 300 ms", 0, m.fadingStrokes(now + 301).size)
    }

    @Test fun `while the ball runs the canvas ignores touches`() {
        val m = Model(p)
        settleSync(m, circle)
        m.touchDown(10.0, 10.0); m.touchMove(20.0, 20.0); m.touchUp()
        assertEquals(Model.State.RUNNING, m.state)
        assertNull(m.wet)
        assertNull(m.takeStrokeToSettle())
    }

    @Test fun `a touch during settling is ignored`() {
        val m = Model(p)
        drawLoop(m, circle)
        val frozenSize = m.wet!!.size
        m.touchDown(10.0, 10.0); m.touchMove(30.0, 30.0); m.touchUp()
        assertEquals(Model.State.SETTLING, m.state)
        assertEquals("the wet line stays as it was", frozenSize, m.wet!!.size)
    }

    @Test fun `clear from any state returns to blank and voids a pending verdict`() {
        for (start in 0 until 4) {
            val m = Model(p)
            when (start) {
                1 -> { m.touchDown(10.0, 10.0); m.touchMove(20.0, 20.0) }
                2 -> drawLoop(m, circle)
                3 -> settleSync(m, circle)
            }
            val gen = m.generation
            m.clear()
            assertEquals(Model.State.BLANK, m.state)
            assertNull(m.ink); assertTrue(m.balls.isEmpty()); assertNull(m.wet)
            assertEquals(0, m.fadingStrokes(0).size)
            if (start == 2) {
                // the judge finishes late: the verdict must be dropped
                m.onSettled(gen, Judge.settle(circle, p))
                assertEquals(Model.State.BLANK, m.state)
                assertTrue(m.balls.isEmpty())
            }
            assertTrue(m.generation > gen)
        }
    }

    @Test fun `leaving the foreground clears`() {
        val m = Model(p)
        settleSync(m, circle)
        m.leaveForeground()
        assertEquals(Model.State.BLANK, m.state)
        assertTrue(m.balls.isEmpty())
    }

    @Test fun `the line on display grows while drawing freezes while settling and keeps its prefix as ink`() {
        val m = Model(p)
        assertEquals(0, m.linePoints)
        m.touchDown(circle.xs[0], circle.ys[0])
        for (i in 1 until 180) m.touchMove(circle.xs[i], circle.ys[i])
        val n = m.linePoints
        assertTrue(n > 0)
        val xs = DoubleArray(n) { m.lineX(it) }
        val ys = DoubleArray(n) { m.lineY(it) }
        for (i in 180 until circle.size) m.touchMove(circle.xs[i], circle.ys[i])
        m.touchUp()
        assertEquals(Model.State.SETTLING, m.state)
        assertTrue("lifting publishes the rest", m.linePoints >= n)
        for (i in 0 until n) { assertEquals(xs[i], m.lineX(i), 0.0); assertEquals(ys[i], m.lineY(i), 0.0) }
        val gen = m.generation
        m.onSettled(gen, Judge.settle(m.takeStrokeToSettle()!!, p))
        assertEquals(Model.State.RUNNING, m.state)
        assertEquals(m.ink!!.size, m.linePoints)
        for (i in 0 until n) { assertEquals(xs[i], m.lineX(i), 0.0); assertEquals(ys[i], m.lineY(i), 0.0) }
        assertEquals("one serial from the first point to the kept ink", 1, m.strokeSerial)
        m.clear()
        assertEquals(0, m.linePoints)
    }

    @Test fun `each stroke has its own serial`() {
        val m = Model(p)
        assertEquals(0, m.strokeSerial)
        val arc = T.polylineOf(100.0, 100.0, 300.0, 100.0, 300.0, 400.0, 100.0, 400.0)
        m.touchDown(arc.xs[0], arc.ys[0]); for (i in 1 until arc.size) m.touchMove(arc.xs[i], arc.ys[i]); m.touchUp()
        assertEquals(1, m.strokeSerial)
        val gen = m.generation
        m.onSettled(gen, Judge.settle(m.takeStrokeToSettle()!!, p))
        m.touchDown(50.0, 50.0)
        assertEquals(2, m.strokeSerial)
        m.touchDown(60.0, 60.0)                           // ignored: a stroke is being drawn
        assertEquals(2, m.strokeSerial)
    }

    @Test fun `second finger down while drawing does not start a new stroke`() {
        val m = Model(p)
        m.touchDown(100.0, 100.0); m.touchMove(150.0, 100.0)
        val n = m.wet!!.size
        m.touchDown(500.0, 500.0)
        assertEquals(n, m.wet!!.size)
        m.touchMove(160.0, 100.0)
        assertTrue("the first finger keeps drawing", m.wet!!.size > n)
    }

    @Test fun `advance moves the ball and sounds are spaced by 50 ms`() {
        val m = Model(p, Random(3L))
        settleSync(m, circle)
        val b = m.balls.single()
        val x0 = b.x; val y0 = b.y
        var now = 0L
        var sounds = 0
        for (f in 0 until 120) {                                     // 2 s at 60 fps
            now += 16_666_667L
            sounds += m.advance(1.0 / 60, now)
            assertTrue(hypot(b.x - x0, b.y - y0) > 0.0 || f == 0)
        }
        assertTrue("collisions happened", b.collisions >= 3)
        assertTrue("sounded $sounds of ${b.collisions} collisions", sounds >= 2 && sounds <= b.collisions)
    }

    @Test fun `initial direction is uniform`() {
        // A tiny canvas keeps 4000 settles fast; only the direction draw is under test here.
        val small = p.copy(width = 200.0, height = 400.0, minClearance = 40.0)
        val tiny = T.circle(100.0, 200.0, 80.0, 120)
        val m = Model(small, Random(42L))
        val quad = IntArray(4)
        repeat(4000) {
            m.clear()
            m.touchDown(tiny.xs[0], tiny.ys[0]); for (i in 1 until tiny.size) m.touchMove(tiny.xs[i], tiny.ys[i]); m.touchUp()
            val gen = m.generation
            val toJudge = m.takeStrokeToSettle()!!
            m.onSettled(gen, Judge.settle(toJudge, small))
            assertEquals(Model.State.RUNNING, m.state)
            val a = Math.atan2(m.balls.single().vy, m.balls.single().vx)   // (-pi, pi]
            val q = (((a + 2 * PI) % (2 * PI)) / (PI / 2)).toInt()
            quad[q]++
        }
        for (q in 0 until 4) assertEquals("quadrant $q", 0.25, quad[q] / 4000.0, 0.03)
    }

    /** Two loops of radius 300 in one stroke: the upper one runs from its bottom point round to it, the lower starts there. */
    private fun figureOfEight(): Polyline {
        fun arc(cx: Double, cy: Double, r: Double, a0: Double, a1: Double): Polyline {
            val n = 360
            val xs = DoubleArray(n + 1) { cx + r * cos(Math.toRadians(a0 + (a1 - a0) * it / n)) }
            val ys = DoubleArray(n + 1) { cy + r * sin(Math.toRadians(a0 + (a1 - a0) * it / n)) }
            return Polyline(xs, ys)
        }
        val top = arc(540.0, 900.0, 300.0, 90.0, 450.0)
        val bottom = arc(540.0, 1500.0, 300.0, 270.0, 630.0)
        return Polyline(top.xs + bottom.xs, top.ys + bottom.ys)
    }

    @Test fun `a stroke with two qualifying regions gets two balls, one in each`() {
        val m = Model(p, Random(5L))
        settleSync(m, figureOfEight())
        assertEquals(2, m.balls.size)
        assertTrue("a ball in the upper loop", m.balls.any { hypot(it.x - 540.0, it.y - 900.0) < 0.01 })
        assertTrue("a ball in the lower loop", m.balls.any { hypot(it.x - 540.0, it.y - 1500.0) < 0.01 })
        for (b in m.balls) assertEquals(p.speed, hypot(b.vx, b.vy), p.speed * 1e-12)
    }

    @Test fun `each ball has its own 50 ms gate`() {
        val m = Model(p, Random(5L))
        settleSync(m, figureOfEight())
        for (b in m.balls) { b.vx = p.speed; b.vy = 0.0 }             // identical balls: they hit at the same instants
        var now = 0L
        var loudest = 0
        repeat(60) {                                                // 1 s at 60 fps: several hits each
            now += 16_666_667L
            loudest = maxOf(loudest, m.advance(1.0 / 60, now))
        }
        assertEquals("two balls hitting together sound twice", 2, loudest)
    }

    @Test fun `clear removes every ball`() {
        val m = Model(p, Random(5L))
        settleSync(m, figureOfEight())
        assertEquals(2, m.balls.size)
        m.clear()
        assertTrue(m.balls.isEmpty()); assertNull(m.ink)
        assertEquals(0, m.advance(1.0 / 60, 1L))
    }

    @Test fun `the balls directions are independent and uniform`() {
        val m = Model(p, Random(42L))
        val quad = IntArray(4)
        var sameQuadrant = 0
        val trials = 2000
        repeat(trials) {
            m.clear()
            settleSync(m, figureOfEight())
            val q = m.balls.map { b -> (((Math.atan2(b.vy, b.vx) + 2 * PI) % (2 * PI)) / (PI / 2)).toInt() }
            for (k in q) quad[k]++
            if (q[0] == q[1]) sameQuadrant++
        }
        for (k in 0 until 4) assertEquals("quadrant $k", 0.25, quad[k] / (2.0 * trials), 0.03)
        assertEquals("independent: same quadrant a quarter of the time", 0.25, sameQuadrant / trials.toDouble(), 0.03)
    }
}

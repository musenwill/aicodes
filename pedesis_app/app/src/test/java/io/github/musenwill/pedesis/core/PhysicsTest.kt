package io.github.musenwill.pedesis.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** promote.md section 7: constant speed, exact specular reflection, never through a wall, never stuck. */
class PhysicsTest {
    private val p = T.P            // r = 42, v0 = 1800 px/s, ink half width 12
    private val r = p.ballRadius
    private val v0 = p.speed

    private fun rectangle(innerW: Double, innerH: Double): Polyline {
        val hw = innerW / 2 + p.lineHalfWidth; val hh = innerH / 2 + p.lineHalfWidth
        return T.polylineOf(540.0 - hw, 1200.0 - hh, 540.0 + hw, 1200.0 - hh, 540.0 + hw, 1200.0 + hh, 540.0 - hw, 1200.0 + hh, 540.0 - hw, 1200.0 - hh)
    }

    private fun startFor(stroke: Polyline, dirDeg: Double): Physics {
        val j = Judge.settle(stroke, p)
        assertTrue("stroke must qualify", j.success)
        val a = Math.toRadians(dirDeg)
        return Physics(j.stroke, p, j.spawns[0].x, j.spawns[0].y, a)
    }

    /** Runs sub-steps until the first collision (or `limit` steps); returns the steps used. */
    private fun runUntilFirstCollision(ph: Physics, limit: Int = 100000): Int {
        var n = 0
        while (ph.collisions == 0 && n < limit) { ph.step(); n++ }
        return n
    }

    @Test fun `speed and initial direction are set exactly`() {
        val ph = startFor(rectangle(800.0, 600.0), 30.0)
        assertEquals(v0, hypot(ph.vx, ph.vy), v0 * 1e-12)
        assertEquals(cos(Math.toRadians(30.0)), ph.vx / v0, 1e-12)
        assertEquals(sin(Math.toRadians(30.0)), ph.vy / v0, 1e-12)
        assertEquals(r / 4, ph.subStepDistance, 0.0)
    }

    @Test fun `horizontal wall reflects straight back`() {
        val ph = startFor(rectangle(800.0, 600.0), -90.0)          // straight up toward the top wall
        val steps = runUntilFirstCollision(ph)
        assertEquals(1, ph.collisions)
        assertEquals(0.0, ph.vx, 1e-9)
        assertEquals(v0, ph.vy, v0 * 1e-12)
        // Inner top edge is at y = 900; the centre touches at 942 and is pushed out a hair before continuing.
        assertTrue("y after bounce ${ph.y}", ph.y >= 900 + r && ph.y <= 900 + r + 0.5 + ph.subStepDistance)
        assertTrue("first hit within a second, took $steps steps", steps * ph.subStepTime < 1.0)
    }

    @Test fun `slanted walls reflect by the exact mirror formula`() {
        for (deg in doubleArrayOf(0.0, 30.0, 45.0, 120.0)) {
            val th = Math.toRadians(deg)
            val dx = cos(th); val dy = sin(th)
            val wall = T.line(540.0 - 2000 * dx, 1200.0 - 2000 * dy, 540.0 + 2000 * dx, 1200.0 + 2000 * dy)
            val nx = -dy; val ny = dx                              // unit normal, ball starts on this side
            val start = Physics(wall, p, 540.0 + nx * (r + 30), 1200.0 + ny * (r + 30), 0.0)
            // incoming: toward the wall, 20 degrees off the normal
            val inAngle = Math.toRadians(200.0)                    // = -n rotated by 20 degrees
            val ux = -nx; val uy = -ny
            val c20 = cos(Math.toRadians(20.0)); val s20 = sin(Math.toRadians(20.0))
            start.vx = v0 * (ux * c20 - uy * s20); start.vy = v0 * (ux * s20 + uy * c20)
            runUntilFirstCollision(start)
            assertEquals("wall $deg: one bounce", 1, start.collisions)
            val dot = start.vx * nx + start.vy * ny                // should have flipped sign
            assertTrue("wall $deg: moving away", dot > 0)
            // Reflection is an involution: applying the formula to the outgoing velocity gives the incoming one.
            val voutDot = start.vx * nx + start.vy * ny
            val expX = start.vx - 2 * voutDot * nx; val expY = start.vy - 2 * voutDot * ny
            assertEquals(ux * c20 - uy * s20, expX / v0, 1e-6)
            assertEquals(ux * s20 + uy * c20, expY / v0, 1e-6)
            assertEquals(v0, hypot(start.vx, start.vy), v0 * 1e-12)
        }
    }

    @Test fun `round end cap reflects about the radial direction`() {
        val e = 560.0 to 1200.0
        val wall = T.polylineOf(540.0, 1200.0, e.first, e.second)   // short segment; its right end is a round cap
        val ph = Physics(wall, p, e.first + 30.0, e.second + 52.0, PI)   // 60 px from the cap centre, moving left
        runUntilFirstCollision(ph)
        assertEquals(1, ph.collisions)
        // Contact on the horizontal line y = 1252 at distance r + 12 from the cap centre.
        val reach = r + p.lineHalfWidth
        val cx = e.first + Math.sqrt(reach * reach - 52.0 * 52.0)
        val nx = (cx - e.first) / reach; val ny = 52.0 / reach
        val vinDot = -v0 * nx
        val expX = (-v0) - 2 * vinDot * nx; val expY = 0.0 - 2 * vinDot * ny
        assertEquals(expX / v0, ph.vx / v0, 1e-9)
        assertEquals(expY / v0, ph.vy / v0, 1e-9)
        assertTrue(ph.clearance() >= r - 1e-6)
    }

    @Test fun `circle region keeps the ball on a diameter through the centre`() {
        val poly = T.regularPolygon(540.0, 1200.0, 500.0, 720)
        val half = PI / 720
        val ph = startFor(poly, 0.0)
        ph.vx = v0 * sin(half); ph.vy = -v0 * cos(half)            // from the centre toward the midpoint of side 0
        var minCentre = Double.MAX_VALUE
        var minClear = Double.MAX_VALUE
        var offAxis = 0.0
        val ax = sin(half); val ay = -cos(half)
        var guard = 0
        while (ph.collisions < 1000 && guard++ < 2_000_000) {
            ph.step()
            minCentre = minOf(minCentre, hypot(ph.x - 540.0, ph.y - 1200.0))
            minClear = minOf(minClear, ph.clearance())
            offAxis = maxOf(offAxis, abs(ph.x * ay - ph.y * ax - (540.0 * ay - 1200.0 * ax)))
        }
        assertTrue("reached 1000 bounces", ph.collisions >= 1000)
        assertTrue("passes through the centre (min $minCentre px)", minCentre <= ph.subStepDistance / 2 + 0.5)
        assertEquals(0, ph.fallbacks)
        assertTrue("never inside the wall (min clearance $minClear)", minClear >= r - 1e-6)
        assertTrue("stays on the diameter (off axis $offAxis px)", offAxis <= 1.0)     // 1 mm
        assertEquals(v0, hypot(ph.vx, ph.vy), v0 * 1e-9)
    }

    @Test fun `acute wedges are resolved at the apex without the fallback`() {
        // The 10 degree wedge needs 1000 px sides: its inscribed ball sits 619 px from the apex, further than a 500 px side reaches.
        for ((apexDeg, side) in listOf(30.0 to 500.0, 10.0 to 1000.0)) {
            val w = T.wedge(apexDeg = apexDeg, side = side)
            val inscribed = (r + p.lineHalfWidth) / sin(Math.toRadians(apexDeg / 2))   // apex to centre when both sides are touched
            val startY = 2100.0 - inscribed - 100.0                                     // inside the wedge, above that point
            val ph = Physics(w, p, 540.0, startY, Math.toRadians(90.0))                // straight down along the bisector
            val events = ArrayList<Collision>()
            var minClear = Double.MAX_VALUE
            var lowest = 0.0
            var guard = 0
            while (events.size < 8 && guard++ < (10.0 / ph.subStepTime).toInt()) {
                ph.step { events.add(it.copy()) }
                minClear = minOf(minClear, ph.clearance())
                lowest = maxOf(lowest, ph.y)
                assertEquals(v0, hypot(ph.vx, ph.vy), v0 * 1e-9)
            }
            assertEquals("apex $apexDeg: eight events", 8, events.size)
            // Symmetric entry: the very first contact is the apex, resolved by rule 1 in 180/alpha reflections, straight back.
            assertEquals(Collision.UNSTACK, events[0].kind)
            assertEquals(1, events[0].rule)
            assertEquals((180.0 / apexDeg).toInt(), events[0].bounces)
            assertEquals(2100.0 - inscribed, events[0].y, 1e-9)
            assertEquals(540.0, events[0].x, 1e-9)
            assertEquals(0, ph.fallbacks)
            assertTrue("apex $apexDeg: inside wall, min clearance $minClear", minClear >= r - 1e-9)
            assertTrue("apex $apexDeg: centre never within r of the apex, lowest y $lowest", lowest <= 2100.0 - r)
            assertEquals("apex $apexDeg: no sliding, no channel", 0, ph.ruleHits[2] + ph.ruleHits[3])
            // Later visits come back off the bisector: a few mirror reflections each, never more than the alternation needs.
            var visit = 0
            for (e in events.drop(1)) {
                if (e.y < 2100.0 - 2 * inscribed) { visit = 0; continue }           // a bounce off the scoop
                assertTrue("apex $apexDeg: no sliding at the apex", e.kind != Collision.SLIDE)
                visit += e.bounces
                assertTrue("apex $apexDeg: bounces in one visit $visit", visit <= (180.0 / apexDeg).toInt() + 1)
            }
        }
    }

    @Test fun `frame rate does not change the trajectory`() {
        val stroke = T.circle(540.0, 1200.0, 400.0)
        val a = startFor(stroke, 17.0); val b = startFor(stroke, 17.0); val c = startFor(stroke, 17.0)
        for (f in 0 until 600) a.advance(1.0 / 60)            // 10 s at 60 fps
        for (f in 0 until 1200) b.advance(1.0 / 120)          // 10 s at 120 fps
        for (f in 0 until 900) c.advance(1.0 / 90)            // 10 s at 90 fps
        assertEquals(a.subSteps.toDouble(), b.subSteps.toDouble(), 1.0)
        assertEquals(a.subSteps.toDouble(), c.subSteps.toDouble(), 1.0)
        // Compare at the same point of the one and only sub-step sequence.
        while (b.subSteps < a.subSteps) b.step()
        while (c.subSteps < a.subSteps) c.step()
        while (a.subSteps < b.subSteps) a.step()
        while (a.subSteps < c.subSteps) a.step()
        assertEquals(a.x, b.x, 1e-9); assertEquals(a.y, b.y, 1e-9)
        assertEquals(a.x, c.x, 1e-9); assertEquals(a.y, c.y, 1e-9)
        assertTrue("some bounces happened", a.collisions > 10)
    }

    @Test fun `a long frame is clamped so the ball never teleports`() {
        val ph = startFor(rectangle(800.0, 600.0), 0.0)
        val x0 = ph.x; val y0 = ph.y
        ph.advance(1.0)
        val moved = hypot(ph.x - x0, ph.y - y0)
        assertTrue("moved $moved", moved <= v0 * 0.05 + ph.subStepDistance + 1.0)
    }

    @Test fun `collision times are reported inside the frame`() {
        val ph = startFor(rectangle(800.0, 600.0), -90.0)
        val times = ArrayList<Double>()
        val dt = 1.0 / 60
        for (f in 0 until 60) ph.advance(dt) { times.add(it.timeOffset) }
        assertTrue(times.size >= 2)
        for (t in times) assertTrue("t=$t", t >= 0.0 && t <= dt)
    }

    @Test fun `ball rolling along a wall at arm's length never bounces`() {
        val wall = T.line(0.0, 1000.0, 1080.0, 1000.0)
        val ph = Physics(wall, p, 100.0, 1000.0 + r + p.lineHalfWidth + 1.0, 0.0)
        repeat(1000) { ph.step() }
        assertEquals(0, ph.collisions)
        assertEquals(0, ph.fallbacks)
        assertEquals(100.0 + 1000 * ph.subStepDistance, ph.x, 1e-6)
    }

    @Test fun `random hand-drawn loops half an hour each never leak never stall never slow`() {
        for (seed in 0 until 3) {
            val radius = 330.0 + 90 * seed
            val raw = T.noisyCircleSamples(540.0, 1200.0, radius, 1800, 10.0, Random(seed.toLong()))
            val s = StrokeSmoother(6.0)
            var i = 0
            while (i < raw.size) { s.add(raw[i], raw[i + 1]); i += 2 }
            s.finish()
            val dir = Random(100L + seed).nextDouble() * 2 * PI
            val ph = startFor(s.polyline(), 0.0)
            ph.vx = v0 * cos(dir); ph.vy = v0 * sin(dir)
            val frames = (1800.0 * 60).toInt()          // 30 minutes at 60 fps
            val samples = ArrayList<DoubleArray>()
            var minClear = Double.MAX_VALUE
            for (f in 0 until frames) {
                ph.advance(1.0 / 60)
                minClear = minOf(minClear, ph.clearance())
                assertEquals(v0, hypot(ph.vx, ph.vy), v0 * 1e-9)
                if (f % 6 == 0) samples.add(doubleArrayOf(ph.x, ph.y))   // every 0.1 s
            }
            assertEquals("seed $seed: fallback used", 0, ph.fallbacks)
            assertTrue("seed $seed: clearance $minClear", minClear >= r - 1e-6)
            // Any one-second window (11 samples) spans at least one ball diameter.
            var minSpan = Double.MAX_VALUE
            for (k in 10 until samples.size) {
                var span = 0.0
                for (a in k - 10..k) for (b in k - 10..k) span = maxOf(span, hypot(samples[a][0] - samples[b][0], samples[a][1] - samples[b][1]))
                minSpan = minOf(minSpan, span)
            }
            assertTrue("seed $seed: min span over a second is $minSpan px", minSpan >= 2 * r)
            assertTrue("seed $seed: bounced ${ph.collisions}", ph.collisions > 1000)
        }
    }

    @Test fun `balls may share one segment index`() {
        val stroke = T.circle(540.0, 1200.0, 400.0)
        val shared = SegmentIndex(stroke, 32.0)
        val alone = Physics(stroke, p, 540.0, 1200.0, 0.3)
        val a = Physics(stroke, p, 540.0, 1200.0, 0.3, shared = shared)
        val b = Physics(stroke, p, 540.0, 1200.0, 1.1, shared = shared)     // another ball, stepped in between
        repeat(3000) {
            a.step(); b.step(); alone.step()
            assertEquals("step $it", alone.x, a.x, 0.0); assertEquals("step $it", alone.y, a.y, 0.0)
            assertEquals("step $it", alone.vx, a.vx, 0.0); assertEquals("step $it", alone.vy, a.vy, 0.0)
        }
    }
}

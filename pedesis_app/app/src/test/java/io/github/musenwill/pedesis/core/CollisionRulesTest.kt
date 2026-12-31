package io.github.musenwill.pedesis.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * promote.md 7.3 and 7.5 (the collision rules) on extreme shapes, and 10.1 items 25 to 31.
 * Every shape is built by hand and the ball is placed by hand, so each expectation is analytic.
 */
class CollisionRulesTest {
    private val p = T.P            // r = 42, v0 = 1800, ink half width 12: a wall is R = 54 from its centreline
    private val r = p.ballRadius
    private val v0 = p.speed
    private val R = r + p.lineHalfWidth

    /** Copies of the events, since the physics hands out one reused object. */
    private class Log : (Collision) -> Unit {
        val events = ArrayList<Collision>()
        override fun invoke(e: Collision) { events.add(e.copy()) }
    }

    /** Runs sub-steps until [done] holds; returns the smallest clearance seen at sub-step ends. */
    private inline fun run(ph: Physics, log: Log, limit: Int, done: () -> Boolean): Double {
        var minClear = Double.MAX_VALUE
        var n = 0
        while (!done() && n++ < limit) {
            ph.step(log)
            minClear = minOf(minClear, ph.clearance())
        }
        assertTrue("did not finish within $limit sub-steps", done())
        return minClear
    }

    /** A closed thin rectangle: a channel along x whose inner width is 2 * innerHalf, centred on y = 1200. */
    private fun channel(innerHalf: Double): Polyline {
        val top = 1200.0 - innerHalf - p.lineHalfWidth
        val bot = 1200.0 + innerHalf + p.lineHalfWidth
        return T.polylineOf(100.0, top, 1000.0, top, 1000.0, bot, 100.0, bot, 100.0, top)
    }


    // ---------------------------------------------------------------- 25

    @Test fun `25 the contact point the normal and the reflected velocity are the analytic ones`() {
        for (deg in doubleArrayOf(0.0, 30.0, 45.0, 120.0)) {
            val th = Math.toRadians(deg)
            val dx = cos(th); val dy = sin(th)
            val wall = T.line(540.0 - 2000 * dx, 1200.0 - 2000 * dy, 540.0 + 2000 * dx, 1200.0 + 2000 * dy)
            val nx = -dy; val ny = dx
            val sx = 540.0 + nx * (R + 30); val sy = 1200.0 + ny * (R + 30)
            val ph = Physics(wall, p, sx, sy, 0.0)
            val c20 = cos(Math.toRadians(20.0)); val s20 = sin(Math.toRadians(20.0))
            val inX = -nx * c20 + ny * s20          // toward the wall, 20 degrees off its normal
            val inY = -ny * c20 - nx * s20
            ph.vx = v0 * inX; ph.vy = v0 * inY
            val log = Log()
            run(ph, log, 100) { log.events.isNotEmpty() }
            assertEquals("wall $deg: one bounce", 1, log.events.size)
            val e = log.events[0]
            val t = 30.0 / c20                       // travelled until the inner edge is r away
            assertEquals("wall $deg: contact x", sx + inX * t, e.x, 1e-9)
            assertEquals("wall $deg: contact y", sy + inY * t, e.y, 1e-9)
            assertEquals("wall $deg: R from the centreline", R, abs((e.x - 540.0) * nx + (e.y - 1200.0) * ny), 1e-9)
            assertEquals("wall $deg: normal x", nx, e.nx, 1e-12)
            assertEquals("wall $deg: normal y", ny, e.ny, 1e-12)
            val d = inX * nx + inY * ny
            assertEquals("wall $deg: out x", inX - 2 * d * nx, ph.vx / v0, 1e-9)
            assertEquals("wall $deg: out y", inY - 2 * d * ny, ph.vy / v0, 1e-9)
            assertEquals(Collision.REFLECT, e.kind); assertEquals(0, e.rule); assertEquals(1, e.bounces)
            assertEquals(0, ph.ruleHits.sum()); assertEquals(0, ph.fallbacks)
        }
        // A round end cap: the contact lies on the circle of radius R around the cap centre, the normal is radial.
        val cap = T.polylineOf(540.0, 1200.0, 560.0, 1200.0)
        val ph = Physics(cap, p, 590.0, 1252.0, PI)
        val log = Log()
        run(ph, log, 100) { log.events.isNotEmpty() }
        assertEquals(1, log.events.size)
        val e = log.events[0]
        val cx = 560.0 + sqrt(R * R - 52.0 * 52.0)
        assertEquals(cx, e.x, 1e-9); assertEquals(1252.0, e.y, 1e-9)
        assertEquals(R, hypot(e.x - 560.0, e.y - 1200.0), 1e-9)
        assertEquals((cx - 560.0) / R, e.nx, 1e-12); assertEquals(52.0 / R, e.ny, 1e-12)
        // incoming (-v0, 0) mirrored in the radial normal: (-v0 + 2 v0 nx², 2 v0 nx ny)
        assertEquals(v0 * (2 * e.nx * e.nx - 1.0), ph.vx, 1e-9)
        assertEquals(2 * v0 * e.nx * e.ny, ph.vy, 1e-9)
    }

    // ---------------------------------------------------------------- 26, 27

    @Test fun `26 asymmetric entry into a 30 degree wedge ends with the alternating reflections`() {
        val w = T.wedge(apexDeg = 30.0)
        val bisectorX = 540.0; val insideY = 2000.0
        val nL = T.inwardNormal(w.xs[0], w.ys[0], w.xs[1], w.ys[1], bisectorX, insideY)
        val nR = T.inwardNormal(w.xs[363], w.ys[363], w.xs[364], w.ys[364], bisectorX, insideY)
        assertEquals("the walls' normals enclose 150 degrees", -cos(Math.toRadians(30.0)), nL[0] * nR[0] + nL[1] * nR[1], 1e-12)
        val inAngle = Math.toRadians(90.0 + 7.0)          // down towards the apex, leaning to the left wall
        val inX = cos(inAngle); val inY = sin(inAngle)
        assertTrue("leaning left", inX < 0.0)
        val ph = Physics(w, p, 540.0, 1800.0, inAngle)
        val expected = T.alternate(inX, inY, nL, nR, 7)    // the left wall first: that is where the lean goes
        val bounces = expected[2].toInt()
        assertTrue("the alternation converges: ${expected[0]}", bounces in 1..6)
        val log = Log()
        var wentDown = false
        val minClear = run(ph, log, 2000) {
            wentDown = wentDown || ph.y > 1800.0 + r
            wentDown && ph.y < 1800.0                     // back out of the wedge
        }
        assertTrue("total bounces ${log.events.sumOf { it.bounces }}", log.events.sumOf { it.bounces } <= 6)
        assertTrue("at least one bounce", log.events.isNotEmpty())
        assertEquals(expected[0], ph.vx / v0, 1e-9)
        assertEquals(expected[1], ph.vy / v0, 1e-9)
        assertEquals("rule 4 never fires in a wedge", 0, ph.ruleHits[3])
        assertEquals(0, ph.fallbacks)
        assertTrue("min clearance $minClear", minClear >= r - 1e-9)
        assertEquals(v0, hypot(ph.vx, ph.vy), v0 * 1e-12)
    }

    @Test fun `27 symmetric entry into a 30 degree wedge unstacks at the apex and sends the ball straight back`() {
        val w = T.wedge(apexDeg = 30.0)
        val ph = Physics(w, p, 540.0, 1800.0, Math.toRadians(90.0))
        val log = Log()
        run(ph, log, 100) { log.events.isNotEmpty() }
        assertEquals("the first contact is the apex itself", 1, log.events.size)
        val e = log.events[0]
        assertEquals(Collision.UNSTACK, e.kind)
        assertEquals("rule 1", 1, e.rule)
        assertEquals("six mirror reflections folded into one event", 6, e.bounces)
        val d = R / sin(Math.toRadians(15.0))            // inscribed in the inked wedge: r from each edge, i.e. R from each centreline
        assertEquals(540.0, e.x, 1e-9)
        assertEquals(2100.0 - d, e.y, 1e-9)
        assertEquals(0.0, ph.vx / v0, 1e-9)
        assertEquals("straight back: -v", -1.0, ph.vy / v0, 1e-9)
        assertEquals(1, ph.ruleHits[0]); assertEquals(0, ph.ruleHits[1]); assertEquals(0, ph.ruleHits[2]); assertEquals(0, ph.ruleHits[3])
        assertEquals(0, ph.fallbacks)
        assertTrue(ph.clearance() >= r - 1e-9)
    }

    // ---------------------------------------------------------------- 28

    @Test fun `28 a channel of width 2r plus a hundredth of a dp is handled by plain reflections alone`() {
        val half = r + 0.01 * 3.0 / 2                    // 0.01dp at density 3 is 0.03px in total
        // Head-on: 10.5 px per sub-step over 0.03 px per bounce is 350 bounces.
        run {
            val ph = Physics(channel(half), p, 300.0, 1200.0, Math.toRadians(90.0))
            val log = Log()
            val perStep = ArrayList<Int>()
            var minClear = Double.MAX_VALUE
            repeat(5) {
                val before = log.events.size
                ph.step(log)
                perStep.add(log.events.size - before)
                minClear = minOf(minClear, ph.clearance())
            }
            for (n in perStep) assertTrue("bounces in one sub-step: $n", n in 349..351)
            assertEquals("no advance along the channel", 300.0, ph.x, 1e-9)
            assertTrue("y stays inside the channel: ${ph.y}", abs(ph.y - 1200.0) <= half - r + 1e-9)
            assertEquals(v0, hypot(ph.vx, ph.vy), v0 * 1e-12)
            assertEquals("no rule fires", 0, ph.ruleHits.sum())
            assertEquals(0, ph.fallbacks)
            assertTrue("min clearance $minClear", minClear >= r - 1e-9)
            for (e in log.events) { assertEquals(Collision.REFLECT, e.kind); assertEquals(0, e.rule); assertEquals(1, e.bounces) }
        }
        // At 45 degrees the zigzag advances 10.5 cos 45° along the channel per sub-step, 0.03px per bounce.
        run {
            val ph = Physics(channel(half), p, 300.0, 1200.0, Math.toRadians(45.0))
            repeat(10) { ph.step() }
            assertEquals(300.0 + 10 * 10.5 * cos(Math.toRadians(45.0)), ph.x, 1e-9)
            assertTrue("y stays inside the channel: ${ph.y}", abs(ph.y - 1200.0) <= half - r + 1e-9)
            assertEquals(v0, hypot(ph.vx, ph.vy), v0 * 1e-12)
            assertEquals("about 2475 bounces", 2475.0, ph.collisions.toDouble(), 3.0)
            assertEquals("no rule fires", 0, ph.ruleHits.sum())
            assertEquals(0, ph.fallbacks)
            assertTrue(ph.clearance() >= r - 1e-9)
        }
    }

    // ---------------------------------------------------------------- 29

    @Test fun `29 a channel of exactly 2r wedges the ball, which then slides along the centre line`() {
        val ph = Physics(channel(r), p, 300.0, 1200.0, 1e-3)     // along the channel, a thousandth of a radian off
        val log = Log()
        repeat(10) { ph.step(log) }
        assertEquals("one event: the slide starts, then silence", 1, log.events.size)
        val e = log.events[0]
        assertEquals(Collision.SLIDE, e.kind)
        assertEquals("rule 4", 4, e.rule)
        assertEquals(1, ph.ruleHits[3]); assertEquals(0, ph.ruleHits[0]); assertEquals(0, ph.ruleHits[1]); assertEquals(0, ph.ruleHits[2])
        assertEquals("velocity along the channel at v0", v0, ph.vx, v0 * 1e-12)
        assertEquals(0.0, ph.vy, v0 * 1e-12)
        assertEquals(300.0 + 10 * 10.5, ph.x, 1e-4)
        assertEquals("on the centre line", 1200.0, ph.y, 1e-9)
        assertTrue(ph.clearance() >= r - 1e-9)
        assertEquals(0, ph.fallbacks)
    }

    // ---------------------------------------------------------------- 30

    @Test fun `30 grazing an arc of very short segments the ball slides along the wall until a third wall stops it`() {
        val cx = 540.0; val cy = 1200.0; val rho = 500.0
        val a0 = Math.toRadians(255.0); val a1 = Math.toRadians(285.0)
        val facets = ceil(rho * (a1 - a0) / 0.019).toInt()            // 0.019 px facets: bounces land under 0.02 px apart
        val xs = DoubleArray(facets + 2); val ys = DoubleArray(facets + 2)
        for (i in 0..facets) {
            val a = a0 + (a1 - a0) * i / facets
            xs[i] = cx + rho * cos(a); ys[i] = cy + rho * sin(a)
        }
        xs[facets + 1] = cx + 400 * cos(a1); ys[facets + 1] = cy + 400 * sin(a1)   // third wall: radially inward from the arc's end
        val stroke = Polyline(xs, ys)

        val start = Math.toRadians(270.0)                               // the bottom of the arc
        val ph = Physics(stroke, p, cx + (rho - R) * cos(start), cy + (rho - R) * sin(start), 0.0)
        val beta = Math.toRadians(0.001)
        ph.vx = v0 * cos(beta); ph.vy = -v0 * sin(beta)                 // along the arc, 0.001 degrees into the wall

        val log = Log()
        var maxRadialOff = 0.0
        var minClear = Double.MAX_VALUE
        var n = 0
        while (log.events.size < 6 && n++ < 60) {
            ph.step(log)
            minClear = minOf(minClear, ph.clearance())
            if (log.events.size == 4) maxRadialOff = maxOf(maxRadialOff, abs(hypot(ph.x - cx, ph.y - cy) - rho))   // while it slides
        }
        // Three bounces bring the cascade, the slide is silent, the third wall reflects, the arc reflects once more (14 degrees off), then the ball leaves.
        assertEquals("R R R S R R", log.events.joinToString(" ") { if (it.kind == Collision.SLIDE) "S" else "R" })
        assertEquals(0, ph.ruleHits[0]); assertEquals(0, ph.ruleHits[1])
        assertEquals("rule 3 once", 1, ph.ruleHits[2]); assertEquals(0, ph.ruleHits[3])
        assertEquals(0, ph.fallbacks)
        assertTrue("min clearance $minClear", minClear >= r - 1e-9)

        val slideStart = log.events[3]
        val wallHit = log.events[4]
        assertEquals(Collision.SLIDE, slideStart.kind); assertEquals(3, slideStart.rule)
        assertEquals(Collision.REFLECT, wallHit.kind); assertEquals(0, wallHit.rule)
        val travelled = hypot(wallHit.x - slideStart.x, wallHit.y - slideStart.y)
        assertTrue("the slide was long and silent: $travelled px", travelled > 50.0)
        assertTrue("the slide hugged the arc: $maxRadialOff", maxRadialOff <= R + 1e-6)
        // The contact with the third wall is R from it, with its normal.
        val ex = xs[facets + 1] - xs[facets]; val ey = ys[facets + 1] - ys[facets]
        val t = ((wallHit.x - xs[facets]) * ex + (wallHit.y - ys[facets]) * ey) / (ex * ex + ey * ey)
        assertTrue("foot on the third wall's side", t > 0.0 && t < 1.0)
        assertEquals(R, hypot(wallHit.x - (xs[facets] + t * ex), wallHit.y - (ys[facets] + t * ey)), 1e-9)
        assertEquals(sin(a1), wallHit.nx, 1e-9); assertEquals(-cos(a1), wallHit.ny, 1e-9)
        // Both reflections are mirrors: the slide direction off the third wall, that off the arc.
        // The slide follows the facets, which differ from the circle's tangent by up to half a facet (1e-5 rad).
        val theta = Math.atan2(wallHit.y - cy, wallHit.x - cx)
        val inX = -sin(theta); val inY = cos(theta)
        val d1 = inX * wallHit.nx + inY * wallHit.ny
        val v1x = inX - 2 * d1 * wallHit.nx; val v1y = inY - 2 * d1 * wallHit.ny
        val arcHit = log.events[5]
        val d2 = v1x * arcHit.nx + v1y * arcHit.ny
        assertEquals((v1x - 2 * d2 * arcHit.nx) * v0, ph.vx, 1e-4 * v0)
        assertEquals((v1y - 2 * d2 * arcHit.ny) * v0, ph.vy, 1e-4 * v0)
        assertEquals(v0, hypot(ph.vx, ph.vy), v0 * 1e-12)
        // Then the ball is gone: at 14 degrees off the arc it recedes 2.5 px per sub-step at first (the arc bends
        // towards its path, so a little less later on), and touches nothing for the next ten sub-steps.
        val clear = ph.clearance()
        repeat(10) { ph.step(log) }
        assertEquals("no further contact", 6, log.events.size)
        assertTrue("leaving the wall: clearance ${ph.clearance()}", ph.clearance() > clear + 10.0)
    }

    // ---------------------------------------------------------------- 38

    @Test fun `38 the physics keeps the last 256 contacts, newest first, with direction, normals and outcome`() {
        val ph = Physics(channel(r + 0.015), p, 300.0, 1200.0, PI / 2)      // head-on in a channel: 0.03 px between bounces
        val log = Log()
        repeat(10) { ph.step(log) }
        val h = ph.history
        assertEquals(256, h.count)
        assertEquals("every contact is kept and every kept one is a collision", log.events.size, ph.collisions)
        assertTrue(ph.collisions > 256)
        for (i in 0 until 256) {
            val c = h[i]
            val e = log.events[log.events.size - 1 - i]                      // the events, newest last
            assertTrue("record $i", c.real); assertEquals(Collision.REFLECT, c.kind); assertEquals(0, c.rule); assertEquals(1, c.bounces)
            assertEquals(e.x, c.x, 0.0); assertEquals(e.y, c.y, 0.0); assertEquals(e.timeOffset, c.time, 0.0)
            assertEquals("one wall, the one of the event", 1, c.walls.count)
            assertEquals(e.nx, c.walls[0].nx, 0.0); assertEquals(e.ny, c.walls[0].ny, 0.0)
            val nx = c.walls[0].nx; val ny = c.walls[0].ny
            assertEquals("0.03 px from the bounce before", 0.03, c.disp, 1e-9)
            assertEquals("arrives into the wall", -1.0, (c.ivx * nx + c.ivy * ny) / v0, 1e-9)
            assertEquals("leaves it the mirror way", 1.0, (c.ovx * nx + c.ovy * ny) / v0, 1e-9)
            assertEquals(c.ivx, c.ovx, 1e-9); assertEquals(-c.ivy, c.ovy, 1e-9)
        }
        for (i in 0 until 255) assertEquals("floor and ceiling alternate, records $i and ${i + 1}", -h[i].walls[0].ny, h[i + 1].walls[0].ny, 0.0)
        assertEquals("the newest record is the last event", log.events.last().y, h.latest.y, 0.0)
    }

    @Test fun `39 a corner resolved analytically is one record with the folded reflections and the departure straight back`() {
        val w = T.wedge(apexDeg = 30.0)
        val ph = Physics(w, p, 540.0, 1800.0, Math.toRadians(90.0))
        val log = Log()
        run(ph, log, 100) { log.events.isNotEmpty() }
        val c = ph.history.latest
        assertEquals(1, ph.history.count)
        assertTrue(c.real); assertEquals(Collision.UNSTACK, c.kind); assertEquals(1, c.rule); assertEquals(6, c.bounces)
        assertEquals("both walls of the apex are touched at once", 2, c.walls.count)
        assertEquals("a corner, 150 degrees between the normals", -cos(Math.toRadians(30.0)), c.walls[0].nx * c.walls[1].nx + c.walls[0].ny * c.walls[1].ny, 1e-9)
        assertEquals(0.0, c.ivx / v0, 1e-9); assertEquals(1.0, c.ivy / v0, 1e-9)      // arrived straight down
        assertEquals(0.0, c.ovx / v0, 1e-9); assertEquals(-1.0, c.ovy / v0, 1e-9)     // sent straight back
        assertEquals("the first contact ever", Double.POSITIVE_INFINITY, c.disp, 0.0)
        assertEquals(540.0, c.x, 1e-9); assertEquals(2100.0 - R / sin(Math.toRadians(15.0)), c.y, 1e-9)
        assertEquals(log.events[0].bounces, c.bounces)
    }

    @Test fun `40 a graze past an endpoint, nothing headed into, is kept as a false contact`() {
        val ph = Physics(T.line(0.0, 0.0, 500.0, 0.0), p, 100.0, R, 0.0)     // exactly R above the wall, moving along it towards its end
        val log = Log()
        var n = 0
        while (ph.x < 500.0 && n++ < 100) ph.step(log)
        assertEquals("no event", 0, log.events.size)
        assertEquals(0, ph.collisions)
        val c = ph.history.latest
        assertEquals(1, ph.history.count)
        assertEquals(500.0, c.x, 0.0); assertEquals(R, c.y, 0.0)
        assertEquals(1, c.walls.count); assertFalse("the end cap, not the side", c.walls[0].interior)
        assertEquals(0.0, c.walls[0].nx, 0.0); assertEquals(1.0, c.walls[0].ny, 0.0)
        assertEquals(v0, c.ivx, 0.0); assertEquals(0.0, c.ivy, 0.0)
        assertFalse(c.real); assertEquals(0, c.rule); assertEquals(0, c.bounces)
        assertEquals("nothing acted", c.ivx, c.ovx, 0.0); assertEquals(c.ivy, c.ovy, 0.0)
        assertEquals("and it carries on past", 509.5, ph.x, 1e-9)
        assertTrue(ph.clearance() >= r - 1e-9)
    }

    @Test fun `41 a rule list can be extended, and every contact goes through it`() {
        val probe = object : Rule(0) {
            var asked = 0
            override fun claims(h: History): Boolean { asked++; return false }
            override fun resolve(h: History, body: Body, out: Collision) = false
        }
        val ph = Physics(channel(r + 0.015), p, 300.0, 1200.0, PI / 2, rules = listOf(probe) + defaultRules())
        val log = Log()
        repeat(3) { ph.step(log) }
        assertEquals("asked once per contact", log.events.size, probe.asked)
        assertEquals(1050, ph.collisions)
        assertEquals(4, ph.ruleHits.size)
    }

    @Test fun `42 an empty rule list is accepted, with nothing to count`() {
        val ph = Physics(channel(r + 0.015), p, 300.0, 1200.0, PI / 2, rules = emptyList())
        assertEquals(0, ph.ruleHits.size)
    }

    // ---------------------------------------------------------------- 31

    @Test fun `31 performance report`() {
        val circle = T.circle(540.0, 1200.0, 400.0)
        val index = SegmentIndex(circle, 32.0)
        val hit = SegmentIndex.RayHit()
        val fromX = 540.0 + 400.0 - p.lineHalfWidth - r - 6.0          // 6 px from touching the right wall
        repeat(200_000) { index.raycast(fromX, 1200.0, 1.0, 0.0, 10.5, R, null, 0, hit) }
        val n = 2_000_000
        val t0 = System.nanoTime()
        repeat(n) { index.raycast(fromX, 1200.0, 1.0, 0.0, 10.5, R, null, 0, hit) }
        val nsPerRay = (System.nanoTime() - t0) / n

        val zigzag = Physics(channel(r + 0.015), p, 300.0, 1200.0, PI / 2)
        repeat(1000) { zigzag.step() }                 // long enough for the JIT: 20 sub-steps still measured the interpreter
        val t1 = System.nanoTime()
        repeat(1000) { zigzag.step() }
        val msPerZigzagStep = (System.nanoTime() - t1) / 1000 / 1e6

        val report = "pedesis collision benchmark (this JVM, single thread)%n".format() +
            String.format("%-52s %6d ns%n", "ray against a 361-segment loop, 6 px from the wall", nsPerRay) +
            String.format("%-52s %6.2f ms%n", "sub-step with 350 reflections in a channel", msPerZigzagStep) +
            String.format("%-52s %6d%n", "reflections in that sub-step", zigzag.collisions / 2000)
        println(report)
        File("build/reports").mkdirs()
        File("build/reports/collision-benchmark.txt").writeText(report)
        assertTrue("a ray cast takes $nsPerRay ns", nsPerRay < 20_000)
        assertTrue("the busiest sub-step takes $msPerZigzagStep ms", msPerZigzagStep < 20.0)
    }
}

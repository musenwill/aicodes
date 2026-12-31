package io.github.musenwill.pedesis.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** promote.md 6.2 / 6.3: what happens when the finger lifts. */
class JudgeTest {
    private val p = T.P   // ink half width 12, bridge max 72, min clearance 84 (= d), cell 2
    private val d = p.ballRadius * 2

    private fun arc(cx: Double, cy: Double, r: Double, a0: Double, a1: Double, n: Int = 360): Polyline {
        val xs = DoubleArray(n + 1) { cx + r * cos(Math.toRadians(a0 + (a1 - a0) * it / n)) }
        val ys = DoubleArray(n + 1) { cy + r * sin(Math.toRadians(a0 + (a1 - a0) * it / n)) }
        return Polyline(xs, ys)
    }

    /** Loop whose endpoints sit `endGap` px apart. */
    private fun loopWithGap(r: Double, endGap: Double): Polyline {
        val half = Math.toDegrees(Math.asin(endGap / 2 / r))
        return arc(540.0, 1200.0, r, -90.0 + half, 270.0 - half)
    }

    /** Rectangle loop; `innerW` x `innerH` is the free area inside the ink. */
    private fun rectangle(innerW: Double, innerH: Double): Polyline {
        val hw = innerW / 2 + p.lineHalfWidth; val hh = innerH / 2 + p.lineHalfWidth
        return T.polylineOf(540.0 - hw, 1200.0 - hh, 540.0 + hw, 1200.0 - hh, 540.0 + hw, 1200.0 + hh, 540.0 - hw, 1200.0 + hh, 540.0 - hw, 1200.0 - hh)
    }

    /** Brute-force farthest point: analytic clearance sampled every pixel over a box, then polished by a fine local scan. */
    private fun bruteFarthest(stroke: Polyline, x0: Double, y0: Double, x1: Double, y1: Double): DoubleArray {
        val idx = SegmentIndex(stroke, 32.0)
        val out = DoubleArray(2)
        var best = -1.0; var bx = 0.0; var by = 0.0
        var y = y0
        while (y <= y1) {
            var x = x0
            while (x <= x1) {
                val c = idx.distance(x, y) - p.lineHalfWidth
                if (c > best) { best = c; bx = x; by = y }
                x += 1.0
            }
            y += 1.0
        }
        // polish: shrink step down to 1e-3 px
        var step = 0.5
        while (step > 1e-3) {
            var improved = false
            for (d in 0 until 16) {
                val a = 2 * PI * d / 16
                val nx = bx + step * cos(a); val ny = by + step * sin(a)
                val c = idx.distance(nx, ny) - p.lineHalfWidth
                if (c > best) { best = c; bx = nx; by = ny; improved = true }
            }
            if (!improved) step /= 2.0
        }
        out[0] = bx; out[1] = by
        return out
    }

    @Test fun `single point fails`() {
        val j = Judge.settle(T.polylineOf(100.0, 100.0), p)
        assertFalse(j.success)
        assertEquals(0, j.regionCount)
    }

    @Test fun `closed circle succeeds with the ball at the centre`() {
        val j = Judge.settle(T.circle(540.0, 1200.0, 400.0), p)
        assertTrue(j.success)
        assertFalse(j.bridgeApplied)
        assertEquals(1, j.regionCount)
        val spawn = j.spawns.single()
        assertTrue("spawn (${spawn.x}, ${spawn.y})", hypot(spawn.x - 540.0, spawn.y - 1200.0) < 0.01)
        val expected = 400.0 * cos(PI / 360) - p.lineHalfWidth      // centre of a 360-gon to its edges
        assertEquals(expected, spawn.clearance, 1e-3)
    }

    @Test fun `open arc fails and leaves the stroke untouched`() {
        val arc = arc(540.0, 1200.0, 400.0, 0.0, 300.0)
        val j = Judge.settle(arc, p)
        assertFalse(j.success)
        assertEquals(0, j.regionCount)
        assertFalse(j.bridgeApplied)
        assertEquals(arc.size, j.stroke.size)
    }

    @Test fun `end gap within the bridge limit is closed and the bridge is part of the stroke`() {
        val loop = loopWithGap(400.0, 70.0)
        val j = Judge.settle(loop, p)
        assertTrue(j.success)
        assertTrue(j.bridgeApplied)
        assertEquals(loop.size + 1, j.stroke.size)   // the start is appended as the new end
        assertEquals(loop.xs[0], j.stroke.xs[j.stroke.size - 1], 0.0)
        assertEquals(loop.ys[0], j.stroke.ys[j.stroke.size - 1], 0.0)
    }

    @Test fun `end gap beyond the bridge limit stays open`() {
        val j = Judge.settle(loopWithGap(400.0, 74.0), p)
        assertFalse(j.success)
        assertFalse(j.bridgeApplied)
    }

    @Test fun `region qualifies exactly at d`() {
        assertTrue(Judge.settle(T.circle(540.0, 1200.0, d + 12.0 + 2.0), p).success)
        assertFalse(Judge.settle(T.circle(540.0, 1200.0, d + 12.0 - 2.0), p).success)
    }

    @Test fun `narrow corridor fails wide corridor passes`() {
        assertFalse("inner width under 2d", Judge.settle(rectangle(160.0, 1400.0), p).success)
        val wide = Judge.settle(rectangle(200.0, 1400.0), p)
        assertTrue(wide.success)
        // Every point of the vertical centre line is a farthest point; the spawn must sit on that line.
        assertTrue("spawn x ${wide.spawns[0].x}", abs(wide.spawns[0].x - 540.0) < 0.01)
        assertEquals(100.0, wide.spawns[0].clearance, 1e-3)
    }

    @Test fun `two qualifying loops each get a spawn`() {
        // Top loop (r 300) ends at its bottom point, which is where the bottom loop (r 400) starts.
        val top = arc(540.0, 900.0, 300.0, 90.0, 450.0)
        val bottom = arc(540.0, 1600.0, 400.0, 270.0, 630.0)
        val xs = DoubleArray(top.size + bottom.size) { if (it < top.size) top.xs[it] else bottom.xs[it - top.size] }
        val ys = DoubleArray(top.size + bottom.size) { if (it < top.size) top.ys[it] else bottom.ys[it - top.size] }
        val j = Judge.settle(Polyline(xs, ys), p)
        assertTrue(j.success)
        assertEquals(2, j.regionCount)
        assertEquals("one spawn per qualifying region", 2, j.spawns.size)
        assertTrue("spawn in the top loop", j.spawns.any { hypot(it.x - 540.0, it.y - 900.0) < 0.01 })
        assertTrue("spawn in the bottom loop", j.spawns.any { hypot(it.x - 540.0, it.y - 1600.0) < 0.01 })
    }

    /** Two loops drawn one after the other, the second touching the first where the first ends. */
    private fun twoLoops(rTop: Double, rBottom: Double): Polyline {
        val top = arc(540.0, 900.0, rTop, 90.0, 450.0)
        val bottom = arc(540.0, 900.0 + rTop + rBottom, rBottom, 270.0, 630.0)
        val xs = DoubleArray(top.size + bottom.size) { if (it < top.size) top.xs[it] else bottom.xs[it - top.size] }
        val ys = DoubleArray(top.size + bottom.size) { if (it < top.size) top.ys[it] else bottom.ys[it - top.size] }
        return Polyline(xs, ys)
    }

    @Test fun `a loop too small for a ball does not count`() {
        val j = Judge.settle(twoLoops(400.0, 80.0), p)
        assertTrue(j.success)
        // Only regions large enough to possibly qualify are counted; the small loop is not one of them.
        assertEquals(1, j.regionCount)
        assertEquals(1, j.spawns.size)
        assertTrue("spawn (${j.spawns[0].x}, ${j.spawns[0].y})", hypot(j.spawns[0].x - 540.0, j.spawns[0].y - 900.0) < 0.01)
    }

    @Test fun `a loop of radius 150 counts under the d line`() {
        val j = Judge.settle(twoLoops(400.0, 150.0), p)                   // clearance 138 = 1.6d: failed under 3d
        assertEquals(2, j.spawns.size)
        assertTrue(j.spawns.any { hypot(it.x - 540.0, it.y - 1450.0) < 0.01 })
    }

    @Test fun `a spiral of two turns gets a spawn in the core and one in the ring`() {
        val core = arc(540.0, 1200.0, 100.0, 0.0, 360.0)                 // clearance 88: just over d
        val xs = core.xs + doubleArrayOf(540.0 + 360.0)
        val ys = core.ys + doubleArrayOf(1200.0)                         // out along a radius to the outer ring
        val ring = arc(540.0, 1200.0, 360.0, 0.0, 360.0)
        val j = Judge.settle(Polyline(xs + ring.xs, ys + ring.ys), p)
        assertEquals(2, j.spawns.size)
        val inCore = j.spawns.single { hypot(it.x - 540.0, it.y - 1200.0) < 100.0 }
        assertTrue("core spawn at the centre", hypot(inCore.x - 540.0, inCore.y - 1200.0) < 0.01)
        val inRing = j.spawns.single { it !== inCore }
        val mid = (100.0 - 12.0 + 360.0 + 12.0) / 2                       // midway between the two ink edges
        assertEquals(mid, hypot(inRing.x - 540.0, inRing.y - 1200.0), 1.0)
        assertTrue("clear of the radial cut", inRing.clearance >= p.minClearance)
    }

    @Test fun `a grid of 60 cells gets 60 spawns, one at each cell centre`() {
        val cols = 5; val rows = 12; val inner = 170.0                     // 2d + 2 px
        val pitch = inner + 2 * p.lineHalfWidth
        val j = Judge.settle(T.grid(p, cols, rows, inner), p)
        assertTrue(j.success)
        assertEquals(60, j.regionCount)
        assertEquals(60, j.spawns.size)
        for (r in 0 until rows) for (c in 0 until cols) {
            val cx = p.lineHalfWidth + (c + 0.5) * pitch; val cy = p.lineHalfWidth + (r + 0.5) * pitch
            assertTrue("cell ($c, $r): ${j.spawns.map { "(${it.x}, ${it.y})" }}", j.spawns.any { hypot(it.x - cx, it.y - cy) <= 1.0 })
        }
        assertTrue(j.spawns.all { it.clearance >= p.minClearance })
    }

    @Test fun `spawn point is the farthest point compared with a brute-force scan`() {
        val rnd = Random(21L)
        for (seed in 0 until 6) {
            val r = 330.0 + 120 * rnd.nextDouble()
            val raw = T.noisyCircleSamples(540.0, 1200.0, r, 1800, 8.0, Random(seed.toLong()))
            val s = StrokeSmoother(6.0)
            var i = 0
            while (i < raw.size) { s.add(raw[i], raw[i + 1]); i += 2 }
            s.finish()
            val stroke = s.polyline()
            val j = Judge.settle(stroke, p)
            assertTrue("seed $seed", j.success)
            val spawn = j.spawns.single()
            val brute = bruteFarthest(j.stroke, 540.0 - r, 1200.0 - r, 540.0 + r, 1200.0 + r)
            val dist = hypot(spawn.x - brute[0], spawn.y - brute[1])
            assertTrue("seed $seed: spawn is $dist px from the brute-force farthest point", dist <= 1.0)
            assertTrue(spawn.clearance >= p.minClearance)
        }
    }

    @Test fun `no area requirement beyond the inscribed circle`() {
        // A d + 13 radius circle is about 0.7% of the canvas; it qualifies on its own.
        val j = Judge.settle(T.circle(540.0, 1200.0, d + 12.0 + 1.0), p)
        assertTrue(j.success)
    }

    @Test fun `short stroke and a straight line both fail`() {
        assertFalse(Judge.settle(T.line(100.0, 100.0, 140.0, 100.0), p).success)     // 40px long, end within bridge limit -> a closed sliver only
        assertFalse(Judge.settle(T.line(100.0, 100.0, 900.0, 100.0), p).success)
    }

    @Test fun `result is deterministic`() {
        val stroke = loopWithGap(400.0, 50.0)
        val a = Judge.settle(stroke, p); val b = Judge.settle(stroke, p)
        assertEquals(a.spawns.map { it.x to it.y to it.clearance }, b.spawns.map { it.x to it.y to it.clearance })
    }
}

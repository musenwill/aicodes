package io.github.musenwill.pedesis.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

class StrokeSmootherTest {
    private val spacing = 6.0     // resampling step, px

    private fun feed(s: StrokeSmoother, pts: DoubleArray) {
        var i = 0
        while (i < pts.size) { s.add(pts[i], pts[i + 1]); i += 2 }
    }

    @Test fun `first and last raw points are kept`() {
        val rnd = Random(1L)
        val s = StrokeSmoother(spacing)
        feed(s, T.noisyCircleSamples(540.0, 1200.0, 300.0, 2000, 0.6, rnd))
        s.finish()
        val p = s.polyline()
        assertEquals(540.0 + 300.0, p.xs[0], 1e-12); assertEquals(1200.0, p.ys[0], 1e-12)
        assertEquals(540.0 + 300.0, p.xs[p.size - 1], 1e-12); assertEquals(1200.0, p.ys[p.size - 1], 1e-12)
    }

    @Test fun `output points are spaced by the resampling step`() {
        val s = StrokeSmoother(spacing)
        var x = 0.0
        while (x <= 600.0) { s.add(x, 0.0); x += 0.5 }
        s.finish()
        val p = s.polyline()
        assertTrue("enough points, got ${p.size}", p.size > 90)
        for (i in 1 until p.size - 1) {
            assertEquals("gap $i", spacing, hypot(p.xs[i] - p.xs[i - 1], p.ys[i] - p.ys[i - 1]), 1e-6)
        }
        assertTrue("last gap", hypot(p.xs[p.size - 1] - p.xs[p.size - 2], p.ys[p.size - 1] - p.ys[p.size - 2]) <= spacing + 1e-6)
    }

    @Test fun `jitter on a straight line is flattened to half its energy`() {
        val rnd = Random(2L)
        val s = StrokeSmoother(spacing)
        var rawSq = 0.0; var rawN = 0
        var x = 0.0
        while (x <= 600.0) {
            val y = (rnd.nextDouble() * 2 - 1) * 0.6
            rawSq += y * y; rawN++
            s.add(x, y); x += 0.5
        }
        s.finish()
        val rawRms = Math.sqrt(rawSq / rawN)
        var sq = 0.0; var maxAbs = 0.0
        val p = s.polyline()
        for (i in 1 until p.size - 1) { sq += p.ys[i] * p.ys[i]; maxAbs = max(maxAbs, abs(p.ys[i])) }
        val rms = Math.sqrt(sq / (p.size - 2))
        assertTrue("raw rms $rawRms, smoothed rms $rms", rms < rawRms * 0.5)
        assertTrue("worst smoothed point is $maxAbs px off the line", maxAbs < 0.5)
    }

    @Test fun `a drawn circle stays on the circle`() {
        val rnd = Random(3L)
        val raw = T.noisyCircleSamples(540.0, 1200.0, 300.0, 2000, 0.6, rnd)
        val s = StrokeSmoother(spacing)
        feed(s, raw)
        s.finish()
        val p = s.polyline()
        for (i in 1 until p.size - 1) {
            val r = hypot(p.xs[i] - 540.0, p.ys[i] - 1200.0)
            assertTrue("point $i radius $r", abs(r - 300.0) < 0.6)
        }
    }

    @Test fun `path length is preserved within half a percent`() {
        val raw = T.noisyCircleSamples(540.0, 1200.0, 300.0, 2000, 0.0, Random(4L))
        val s = StrokeSmoother(spacing)
        feed(s, raw)
        s.finish()
        val expected = 2 * Math.PI * 300.0
        assertEquals(expected, s.polyline().length(), expected * 0.005)
    }

    @Test fun `emitted points never change as more samples arrive`() {
        val rnd = Random(5L)
        val s = StrokeSmoother(spacing)
        var seenX = DoubleArray(0); var seenY = DoubleArray(0)
        val raw = T.noisyCircleSamples(540.0, 1200.0, 300.0, 600, 0.6, rnd)
        var i = 0
        while (i < raw.size) {
            s.add(raw[i], raw[i + 1]); i += 2
            val p = s.polyline()
            assertTrue("prefix length only grows: ${seenX.size} -> ${p.size}", p.size >= seenX.size)
            for (k in seenX.indices) {
                assertEquals("x[$k] changed", seenX[k], p.xs[k], 0.0)
                assertEquals("y[$k] changed", seenY[k], p.ys[k], 0.0)
            }
            seenX = p.xs.copyOf(); seenY = p.ys.copyOf()
        }
        s.finish()
        val p = s.polyline()
        for (k in seenX.indices) { assertEquals(seenX[k], p.xs[k], 0.0); assertEquals(seenY[k], p.ys[k], 0.0) }
    }

    @Test fun `a sharp corner stays within a quarter line width`() {
        // L shape: along y=0 to (400,0), then straight up to (400,400); raw step 0.5px
        val s = StrokeSmoother(spacing)
        var x = 0.0
        while (x <= 400.0) { s.add(x, 0.0); x += 0.5 }
        var y = 0.0
        while (y <= 400.0) { s.add(400.0, y); y += 0.5 }
        s.finish()
        val p = s.polyline()
        val quarterLine = T.P.lineHalfWidth / 2
        for (i in 0 until p.size) {
            val d = T.bruteDistance(T.polylineOf(0.0, 0.0, 400.0, 0.0, 400.0, 400.0), p.xs[i], p.ys[i])
            assertTrue("point $i is $d px off the L (limit $quarterLine)", d <= quarterLine)
        }
        assertEquals(0.0, p.xs[0], 0.0); assertEquals(0.0, p.ys[0], 0.0)
        assertEquals(400.0, p.xs[p.size - 1], 0.0); assertEquals(400.0, p.ys[p.size - 1], 0.0)
    }

    @Test fun `degenerate inputs`() {
        val empty = StrokeSmoother(spacing).also { it.finish() }
        assertEquals(0, empty.polyline().size)
        val dot = StrokeSmoother(spacing).also { it.add(10.0, 20.0); it.finish() }
        assertEquals(1, dot.polyline().size)
        assertEquals(10.0, dot.polyline().xs[0], 0.0)
        val dup = StrokeSmoother(spacing)
        repeat(50) { dup.add(10.0, 20.0) }     // a finger resting still
        dup.add(11.0, 20.0)
        dup.finish()
        assertEquals(2, dup.polyline().size)
    }
}

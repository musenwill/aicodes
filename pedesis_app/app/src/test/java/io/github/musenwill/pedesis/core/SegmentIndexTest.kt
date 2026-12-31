package io.github.musenwill.pedesis.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

class SegmentIndexTest {
    private val eps = 1e-9

    @Test fun `point on the centreline has zero distance`() {
        val idx = SegmentIndex(T.line(0.0, 0.0, 100.0, 0.0), 32.0)
        assertEquals(0.0, idx.distance(40.0, 0.0), eps)
    }

    @Test fun `distance to a segment interior is the perpendicular distance`() {
        val idx = SegmentIndex(T.line(0.0, 0.0, 100.0, 0.0), 32.0)
        assertEquals(30.0, idx.distance(50.0, 30.0), eps)
        assertEquals(30.0, idx.distance(50.0, -30.0), eps)
    }

    @Test fun `beyond a segment end the distance goes to the end point`() {
        val idx = SegmentIndex(T.line(0.0, 0.0, 100.0, 0.0), 32.0)
        assertEquals(50.0, idx.distance(130.0, 40.0), eps)
    }

    @Test fun `nearest segment is picked among far apart segments`() {
        val p = T.polylineOf(0.0, 0.0, 100.0, 0.0, 200.0, 200.0, 300.0, 200.0)
        val idx = SegmentIndex(p, 32.0)
        assertEquals(10.0, idx.distance(250.0, 210.0), eps)
        val out = DoubleArray(2)
        idx.nearest(250.0, 210.0, out)
        assertEquals(250.0, out[0], eps)
        assertEquals(200.0, out[1], eps)
    }

    @Test fun `nearest point switches segments around a concave corner`() {
        val p = T.polylineOf(0.0, 0.0, 100.0, 0.0, 100.0, 100.0)
        val idx = SegmentIndex(p, 16.0)
        val out = DoubleArray(2)
        idx.nearest(90.0, -5.0, out)
        assertEquals(90.0, out[0], eps); assertEquals(0.0, out[1], eps)
        idx.nearest(105.0, 10.0, out)
        assertEquals(100.0, out[0], eps); assertEquals(10.0, out[1], eps)
        // exactly in front of the corner: the corner itself
        idx.nearest(110.0, -10.0, out)
        assertEquals(100.0, out[0], eps); assertEquals(0.0, out[1], eps)
    }

    @Test fun `grid index agrees with brute force on random polylines whatever the cell size`() {
        val rnd = Random(7L)
        for (cell in doubleArrayOf(1.0, 8.0, 64.0, 1e6)) {
            val xs = DoubleArray(300) { 500 + rnd.nextDouble() * 400 }
            val ys = DoubleArray(300) { 500 + rnd.nextDouble() * 1200 }
            val p = T.polyline(xs, ys)
            val idx = SegmentIndex(p, cell)
            val out = DoubleArray(2)
            for (k in 0 until 2000) {
                val x = rnd.nextDouble() * 1080.0
                val y = rnd.nextDouble() * 2400.0
                val expected = T.bruteDistance(p, x, y)
                assertEquals("cell=$cell point $k", expected, idx.distance(x, y), 1e-9)
                val d = idx.nearest(x, y, out)
                assertEquals(expected, d, 1e-9)
                assertEquals(expected, T.hypot(x - out[0], y - out[1]), 1e-9)
                // the reported nearest point really lies on the polyline (distance to it equals the answer)
                assertTrue(T.bruteDistance(p, out[0], out[1]) <= 1e-9)
            }
        }
    }

    @Test fun `two walls at the same distance the one the motion heads into wins`() {
        // Concave corner: x-axis (wall A, region above) meets x = 100 (wall B, region to its left).
        val p = T.polylineOf(0.0, 0.0, 100.0, 0.0, 100.0, 100.0)
        val idx = SegmentIndex(p, 16.0)
        val out = DoubleArray(2)
        // (60, 40) is 40 from A and 40 from B.
        idx.nearestToward(60.0, 40.0, 1.0, 0.0, out)       // heading into B
        assertEquals(100.0, out[0], eps); assertEquals(40.0, out[1], eps)
        idx.nearestToward(60.0, 40.0, 0.0, -1.0, out)      // heading into A
        assertEquals(60.0, out[0], eps); assertEquals(0.0, out[1], eps)
        // Without motion the plain nearest call still works and agrees on distance.
        assertEquals(40.0, idx.nearest(60.0, 40.0, out), eps)
    }

    @Test fun `degenerate polylines`() {
        val single = SegmentIndex(T.polylineOf(5.0, 5.0), 32.0)
        assertEquals(5.0, single.distance(5.0, 10.0), eps)
        val zero = SegmentIndex(T.polylineOf(), 32.0)
        assertEquals(Double.POSITIVE_INFINITY, zero.distance(1.0, 1.0), 0.0)
        val dot = SegmentIndex(T.polylineOf(3.0, 4.0, 3.0, 4.0), 32.0)   // zero-length segment
        assertEquals(5.0, dot.distance(6.0, 8.0), eps)
    }
}

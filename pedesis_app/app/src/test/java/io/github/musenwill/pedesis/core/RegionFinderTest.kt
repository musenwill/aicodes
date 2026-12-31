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
import kotlin.math.sqrt

/** Region detection on the raster: what counts as closed, how many regions, how far from the walls. */
class RegionFinderTest {
    private val p = T.P   // 1080 x 2400 px, cell 2 px, ink half width 12 px

    private fun regions(poly: Polyline) = RegionFinder.find(Rasterizer.rasterize(poly, p))

    /** Circle of radius r centred at (cx, cy) drawn from angle a0 to a1 (degrees); endpoints exactly on the circle. */
    private fun arc(cx: Double, cy: Double, r: Double, a0: Double, a1: Double, n: Int = 360): Polyline {
        val xs = DoubleArray(n + 1) { cx + r * cos(Math.toRadians(a0 + (a1 - a0) * it / n)) }
        val ys = DoubleArray(n + 1) { cy + r * sin(Math.toRadians(a0 + (a1 - a0) * it / n)) }
        return Polyline(xs, ys)
    }

    /** Closed loop whose two endpoints sit `endGap` px apart (centre to centre), so the ink gap is endGap - 24 px. */
    private fun loopWithGap(cx: Double, cy: Double, r: Double, endGap: Double): Polyline {
        val half = Math.toDegrees(Math.asin(endGap / 2 / r))
        return arc(cx, cy, r, -90.0 + half, 270.0 - half)
    }

    @Test fun `a straight line marks one band of wall cells and nothing else`() {
        val r = Rasterizer.rasterize(T.line(100.0, 400.0, 980.0, 400.0), p)
        val rows = (0 until r.rows).filter { row -> (0 until r.cols).any { c -> r.wall[row * r.cols + c] != 0.toByte() } }
        assertTrue("band rows ${rows.size}", rows.size in 12..14)
        assertEquals("band is contiguous", rows.first(), rows.last() - rows.size + 1)
        for (row in rows) for (c in 0 until r.cols) {
            if (r.wall[row * r.cols + c] != 0.toByte()) {
                val x = (c + 0.5) * p.gridCell; val y = (row + 0.5) * p.gridCell
                assertTrue("wall at x=$x", x >= 100.0 - 14.0 && x <= 980.0 + 14.0)
                assertTrue("wall at y=$y", abs(y - 400.0) <= 12.0 + 2.0)
            }
        }
    }

    @Test fun `closed circle yields exactly one region of about the enclosed area`() {
        val regions = regions(T.circle(540.0, 1200.0, 400.0))
        assertEquals(1, regions.count)
        val innerR = 400.0 - 12.0
        val expected = PI * innerR * innerR / (p.gridCell * p.gridCell)
        assertEquals(expected, regions.cells(1).toDouble(), expected * 0.03)
    }

    @Test fun `open arc yields no region`() {
        assertEquals(0, regions(arc(540.0, 1200.0, 400.0, 0.0, 300.0)).count)
    }

    @Test fun `ink gap of one cell is sealed`() {
        assertEquals(1, regions(loopWithGap(540.0, 1200.0, 400.0, 26.0)).count)
    }

    @Test fun `ink gap of three cells keeps the loop open`() {
        assertEquals(0, regions(loopWithGap(540.0, 1200.0, 400.0, 30.0)).count)
    }

    @Test fun `figure of eight yields two regions`() {
        // Left loop starts and ends at its rightmost point, which is the right loop's leftmost point.
        val left = arc(400.0, 1200.0, 140.0, 0.0, 360.0)
        val right = arc(680.0, 1200.0, 140.0, 180.0, 540.0)
        val xs = DoubleArray(left.size + right.size) { if (it < left.size) left.xs[it] else right.xs[it - left.size] }
        val ys = DoubleArray(left.size + right.size) { if (it < left.size) left.ys[it] else right.ys[it - left.size] }
        val regions = regions(Polyline(xs, ys))
        assertEquals(2, regions.count)
        assertEquals(regions.cells(1), regions.cells(2))
    }

    @Test fun `a U shape open to the canvas border is not a region`() {
        val u = T.polylineOf(0.0, 600.0, 0.0, 1800.0, 500.0, 1800.0, 500.0, 600.0)
        assertEquals(0, regions(u).count)
    }

    @Test fun `nested loops yield the annulus and the inner disc`() {
        val outer = T.circle(540.0, 1200.0, 400.0)
        val inner = T.circle(540.0, 1200.0, 200.0)
        val xs = DoubleArray(outer.size + inner.size) { if (it < outer.size) outer.xs[it] else inner.xs[it - outer.size] }
        val ys = DoubleArray(outer.size + inner.size) { if (it < outer.size) outer.ys[it] else inner.ys[it - outer.size] }
        val regions = regions(Polyline(xs, ys))
        assertEquals(2, regions.count)
        val (big, small) = if (regions.cells(1) > regions.cells(2)) 1 to 2 else 2 to 1
        val annulus = discArea(400.0) - holeArea(200.0)
        assertEquals(annulus, regions.cells(big).toDouble(), annulus * 0.02)
        assertEquals(discArea(200.0), regions.cells(small).toDouble(), discArea(200.0) * 0.02)
    }

    /** Cells enclosed by a loop of radius r: the ink plus the raster's half-cell dilation are subtracted from r. */
    private fun discArea(r: Double): Double {
        val rr = r - p.lineHalfWidth - dilation()
        return PI * rr * rr / (p.gridCell * p.gridCell)
    }

    /** Cells a loop of radius r excludes from the region around it (the loop plus its wall). */
    private fun holeArea(r: Double): Double {
        val rr = r + p.lineHalfWidth + dilation()
        return PI * rr * rr / (p.gridCell * p.gridCell)
    }

    private fun dilation() = p.gridCell * (Math.sqrt(0.5) + 0.5)

    @Test fun `labels are positive inside regions and zero elsewhere`() {
        val r = Rasterizer.rasterize(T.circle(540.0, 1200.0, 400.0), p)
        val regions = RegionFinder.find(r)
        fun label(x: Double, y: Double): Int {
            val c = (x / p.gridCell).toInt(); val row = (y / p.gridCell).toInt()
            return regions.label[row * r.cols + c]
        }
        assertEquals(1, label(540.0, 1200.0))
        assertEquals(0, label(540.0, 1200.0 + 450.0))   // outside
        assertEquals(0, label(540.0, 1200.0 + 400.0))   // on the ink
        assertEquals(0, label(0.0, 0.0))
    }

    @Test fun `distance transform peaks at the centre of a circle`() {
        val r = Rasterizer.rasterize(T.circle(540.0, 1200.0, 400.0), p)
        val regions = RegionFinder.find(r)
        val dt = DistanceTransform.compute(r)             // distance to the nearest wall cell centre, in cells
        var best = -1; var bestIdx = -1
        for (i in dt.indices) if (regions.label[i] == 1 && dt[i] > best) { best = dt[i].toInt(); bestIdx = i }
        val bx = (bestIdx % r.cols + 0.5) * p.gridCell; val by = (bestIdx / r.cols + 0.5) * p.gridCell
        assertTrue("peak at ($bx, $by)", hypot(bx - 540.0, by - 1200.0) <= 2 * p.gridCell)
        val expectedCells = (400.0 - 12.0) / p.gridCell
        assertEquals(expectedCells, dt[bestIdx].toDouble(), 2.0)
    }

    @Test fun `distance transform agrees with brute force on a small random raster`() {
        val rnd = Random(11L)
        val cols = 37; val rows = 23
        val r = Raster(cols, rows, 2.0)
        for (i in r.wall.indices) r.wall[i] = if (rnd.nextDouble() < 0.08) 1 else 0
        val dt = DistanceTransform.compute(r)
        for (row in 0 until rows) for (c in 0 until cols) {
            if (r.wall[row * cols + c] != 0.toByte()) { assertEquals(0f, dt[row * cols + c], 0f); continue }
            var best = Double.MAX_VALUE
            for (rr in 0 until rows) for (cc in 0 until cols) {
                if (r.wall[rr * cols + cc] == 0.toByte()) continue
                best = minOf(best, hypot((rr - row).toDouble(), (cc - c).toDouble()))
            }
            assertEquals("cell ($row,$c)", best, dt[row * cols + c].toDouble(), 1e-3)
        }
    }

    @Test fun `empty raster has no walls no regions and infinite clearance`() {
        val r = Rasterizer.rasterize(T.polylineOf(), p)
        val regions = RegionFinder.find(r)
        assertEquals(0, regions.count)
        val dt = DistanceTransform.compute(r)
        assertTrue(dt[0] > 1e6f)
    }
}

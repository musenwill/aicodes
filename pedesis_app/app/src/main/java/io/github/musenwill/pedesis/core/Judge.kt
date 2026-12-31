package io.github.musenwill.pedesis.core

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** Outcome of lifting the finger; see promote.md 6.2. */
class Judgement(
    val success: Boolean,
    /** The stroke as it stands after settling: the bridge segment, if any, is appended as the last segment. */
    val stroke: Polyline,
    val bridgeApplied: Boolean,
    val regionCount: Int,
    /** Ball birthplace and its exact distance to the ink edge; NaN / 0 when not successful. */
    val spawnX: Double,
    val spawnY: Double,
    val clearance: Double,
)

object Judge {
    /** Candidates kept per region after non-maximum suppression. */
    private const val CANDIDATES = 4
    /** Cells of distance-transform slack below a region's peak within which competing peaks are still considered. */
    private const val PEAK_BAND_CELLS = 3.0
    /** Minimum separation between two candidates of the same region, in cells. */
    private const val NMS_CELLS = 8

    fun settle(stroke: Polyline, params: Params): Judgement {
        // 1. Bridge: close a small end-to-start gap with one drawn segment.
        var s = stroke
        var bridge = false
        if (stroke.size >= 2) {
            val gap = hypot(stroke.xs[stroke.size - 1] - stroke.xs[0], stroke.ys[stroke.size - 1] - stroke.ys[0])
            if (gap > 0.0 && gap <= params.bridgeMax) {
                s = Polyline(stroke.xs + stroke.xs[0], stroke.ys + stroke.ys[0])
                bridge = true
            }
        }
        if (s.segments < 1) return Judgement(false, s, bridge, 0, Double.NaN, Double.NaN, 0.0)

        // 2. Topology from the raster.
        val raster = Rasterizer.rasterize(s, params)
        val regions = RegionFinder.find(raster)
        if (regions.count == 0) return Judgement(false, s, bridge, 0, Double.NaN, Double.NaN, 0.0)
        val dt = DistanceTransform.compute(raster)

        // 3. Geometry from the analytic distance to the stroke.
        val index = SegmentIndex(s, 32.0)
        val clearance = Clearance(index, params.lineHalfWidth)

        var bestRegion = 0
        var bestX = 0.0; var bestY = 0.0; var bestRho = Double.NEGATIVE_INFINITY
        var substantial = 0
        for (id in 1..regions.count) {
            // The raster peak is within a couple of cells of the true clearance: a region whose peak
            // cannot come near the limit (hairline pockets included) is skipped without refinement.
            if (regionPeak(dt, regions, id) * raster.cell + 3.0 * raster.cell < params.minClearance) continue
            substantial++
            val peak = refinePeak(index, dt, regions, id, clearance)
            if (peak[2] < params.minClearance) continue
            val better = peak[2] > bestRho + 1e-9 ||
                (Math.abs(peak[2] - bestRho) <= 1e-9 && regions.cells(id) > regions.cells(bestRegion))
            if (better) { bestRho = peak[2]; bestX = peak[0]; bestY = peak[1]; bestRegion = id }
        }
        if (bestRegion == 0) return Judgement(false, s, bridge, substantial, Double.NaN, Double.NaN, 0.0)
        return Judgement(true, s, bridge, substantial, bestX, bestY, bestRho)
    }

    private fun regionPeak(dt: FloatArray, regions: Regions, id: Int): Float {
        var maxDt = 0f
        for (i in regions.label.indices) if (regions.label[i] == id && dt[i] > maxDt) maxDt = dt[i]
        return maxDt
    }

    /** Farthest point of region `id`: the distance transform proposes peaks, the analytic distance polishes them. */
    private fun refinePeak(index: SegmentIndex, dt: FloatArray, regions: Regions, id: Int, clearance: Clearance): DoubleArray {
        val raster = regions.raster
        val cols = raster.cols; val rows = raster.rows
        val label = regions.label
        val maxDt = regionPeak(dt, regions, id)
        val band = maxDt - PEAK_BAND_CELLS
        val cand = ArrayList<Int>()
        for (r in 0 until rows) for (c in 0 until cols) {
            val i = r * cols + c
            if (label[i] != id || dt[i] < band) continue
            var isPeak = true
            for (dr in -1..1) for (dc in -1..1) {
                if (dr == 0 && dc == 0) continue
                val rr = r + dr; val cc = c + dc
                if (rr < 0 || cc < 0 || rr >= rows || cc >= cols) continue
                val j = rr * cols + cc
                if (label[j] == id && dt[j] > dt[i]) isPeak = false
            }
            if (isPeak) cand.add(i)
        }
        cand.sortByDescending { dt[it] }
        val picked = ArrayList<Int>()
        for (i in cand) {
            var near = false
            for (q in picked) {
                val dr = i / cols - q / cols; val dc = i % cols - q % cols
                if (hypot(dc.toDouble(), dr.toDouble()) < NMS_CELLS) { near = true; break }
            }
            if (!near) { picked.add(i); if (picked.size == CANDIDATES) break }
        }
        var bx = 0.0; var by = 0.0; var best = Double.NEGATIVE_INFINITY
        for (i in picked) {
            val x = (i % cols + 0.5) * raster.cell; val y = (i / cols + 0.5) * raster.cell
            val rho = climb(clearance, x, y)
            if (rho.clearance > best) { best = rho.clearance; bx = rho.x; by = rho.y }
        }
        return doubleArrayOf(bx, by, best)
    }

    /** Steepest-ascent pattern search on the exact clearance; step halves whenever no direction improves. */
    internal fun climb(f: Clearance, x0: Double, y0: Double, step0: Double = 2.0): Peak {
        var x = x0; var y = y0
        var best = f.at(x, y)
        var step = step0
        while (step > 1e-4) {
            var nx = x; var ny = y; var nb = best
            for (d in 0 until 8) {
                val cx = x + step * COS[d]; val cy = y + step * SIN[d]
                val c = f.at(cx, cy)
                if (c > nb) { nb = c; nx = cx; ny = cy }
            }
            if (nb > best) { x = nx; y = ny; best = nb } else step *= 0.5
        }
        return Peak(x, y, best)
    }

    private val COS = DoubleArray(8) { cos(PI * it / 4) }
    private val SIN = DoubleArray(8) { sin(PI * it / 4) }

    internal class Peak(val x: Double, val y: Double, val clearance: Double)
}

/** Exact distance from a point to the ink edge: distance to the stroke centreline minus the half line width. */
class Clearance(private val index: SegmentIndex, private val halfWidth: Double) {
    fun at(x: Double, y: Double): Double = index.distance(x, y) - halfWidth
}

package io.github.musenwill.pedesis.core

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** Where a ball is born: the farthest point of its region, and the exact distance to the ink edge there. */
class Spawn(val x: Double, val y: Double, val clearance: Double)

/** Outcome of lifting the finger; see promote.md 6.2 and 6.3. */
class Judgement(
    val success: Boolean,
    /** The stroke as it stands after settling: the bridge segment, if any, is appended as the last segment. */
    val stroke: Polyline,
    val bridgeApplied: Boolean,
    /** Regions that could qualify: large enough for their raster peak to come near the line. */
    val regionCount: Int,
    /** One per qualifying region, in the order the raster found them: where its ball is born. Empty when not successful. */
    val spawns: List<Spawn>,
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
        if (s.segments < 1) return Judgement(false, s, bridge, 0, emptyList())

        // 2. Topology from the raster.
        val raster = Rasterizer.rasterize(s, params)
        val regions = RegionFinder.find(raster)
        if (regions.count == 0) return Judgement(false, s, bridge, 0, emptyList())
        val dt = DistanceTransform.compute(raster)

        // 3. Geometry from the analytic distance to the stroke.
        val index = SegmentIndex(s, 32.0)
        val clearance = Clearance(index, params.lineHalfWidth)

        // Two passes over the raster, whatever the number of regions: the first finds every region's
        // peak, the second collects the candidate cells of the regions whose peak can come near the
        // limit. A region whose peak cannot (hairline pockets included) is skipped without refinement.
        val label = regions.label
        val peaks = FloatArray(regions.count + 1)
        for (i in label.indices) { val id = label[i]; if (id > 0 && dt[i] > peaks[id]) peaks[id] = dt[i] }
        val near = BooleanArray(peaks.size) { it > 0 && peaks[it] * raster.cell + 3.0 * raster.cell >= params.minClearance }
        val candidates = arrayOfNulls<ArrayList<Int>>(peaks.size)
        for (i in label.indices) {
            val id = label[i]
            if (!near[id] || dt[i] < peaks[id] - PEAK_BAND_CELLS) continue
            val list = candidates[id] ?: ArrayList<Int>().also { candidates[id] = it }
            list.add(i)
        }

        var substantial = 0
        val spawns = ArrayList<Spawn>()
        for (id in 1..regions.count) {
            if (!near[id]) continue
            substantial++
            val peak = refinePeak(index, dt, regions, candidates[id]!!, clearance)
            if (peak[2] < params.minClearance) continue
            spawns.add(Spawn(peak[0], peak[1], peak[2]))          // every qualifying region gets a ball, however many there are
        }
        return Judgement(spawns.isNotEmpty(), s, bridge, substantial, spawns)
    }

    /** Farthest point of a region from its candidate cells: the distance transform proposes peaks, the analytic distance polishes them. */
    private fun refinePeak(index: SegmentIndex, dt: FloatArray, regions: Regions, cand: List<Int>, clearance: Clearance): DoubleArray {
        val raster = regions.raster
        val cols = raster.cols; val rows = raster.rows
        val label = regions.label
        val peaks = ArrayList<Int>()
        for (i in cand) {
            val r = i / cols; val c = i % cols
            var isPeak = true
            for (dr in -1..1) for (dc in -1..1) {
                if (dr == 0 && dc == 0) continue
                val rr = r + dr; val cc = c + dc
                if (rr < 0 || cc < 0 || rr >= rows || cc >= cols) continue
                val j = rr * cols + cc
                if (label[j] == label[i] && dt[j] > dt[i]) isPeak = false
            }
            if (isPeak) peaks.add(i)
        }
        peaks.sortByDescending { dt[it] }
        val picked = ArrayList<Int>()
        for (i in peaks) {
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

package io.github.musenwill.pedesis.core

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Exact nearest-point queries against a polyline, answered in near-constant time.
 *
 * Segments are bucketed by bounding box into a uniform grid. A query scans
 * rings of cells outwards from the query point and stops once the best
 * distance found is no larger than the closest possible distance to any
 * segment not scanned yet, so the answer is exactly the brute-force one.
 */
class SegmentIndex(polyline: Polyline, val cellSize: Double) {
    private val xs = polyline.xs
    private val ys = polyline.ys
    private val n = polyline.size
    private val cell = cellSize

    private var originX = 0.0
    private var originY = 0.0
    private var cols = 0
    private var rows = 0
    private val cells: Array<IntArray?>
    private val stamp: IntArray
    private var curStamp = 0
    /** A polyline made only of coincident points behaves as a single point. */
    private val pointOnly: Boolean
    private val scratch = DoubleArray(2)

    // Query state, valid only inside a query.
    private var qx = 0.0; private var qy = 0.0
    private var best = Double.POSITIVE_INFINITY
    private var bx = 0.0; private var by = 0.0

    init {
        require(cellSize > 0.0) { "cellSize must be positive" }
        if (n == 0) {
            cells = emptyArray(); stamp = IntArray(0); pointOnly = false
        } else {
            var minX = Double.POSITIVE_INFINITY; var minY = Double.POSITIVE_INFINITY
            var maxX = Double.NEGATIVE_INFINITY; var maxY = Double.NEGATIVE_INFINITY
            for (i in 0 until n) {
                minX = min(minX, xs[i]); maxX = max(maxX, xs[i])
                minY = min(minY, ys[i]); maxY = max(maxY, ys[i])
            }
            originX = minX; originY = minY
            cols = max(1, ceil((maxX - minX) / cell).toInt() + 1)
            rows = max(1, ceil((maxY - minY) / cell).toInt() + 1)
            val lists = arrayOfNulls<ArrayList<Int>>(cols * rows)
            var any = false
            for (i in 0 until n - 1) {
                if (xs[i] == xs[i + 1] && ys[i] == ys[i + 1]) continue   // zero-length segment: its points are covered by the neighbours
                any = true
                val c0 = colOf(min(xs[i], xs[i + 1])); val c1 = colOf(max(xs[i], xs[i + 1]))
                val r0 = rowOf(min(ys[i], ys[i + 1])); val r1 = rowOf(max(ys[i], ys[i + 1]))
                for (r in r0..r1) for (c in c0..c1) {
                    val k = r * cols + c
                    val list = lists[k] ?: ArrayList<Int>().also { lists[k] = it }
                    list.add(i)
                }
            }
            cells = Array(cols * rows) { lists[it]?.toIntArray() }
            stamp = IntArray(max(1, n))
            pointOnly = n >= 2 && !any
        }
    }

    private fun colOf(x: Double) = floor((x - originX) / cell).toInt().coerceIn(0, cols - 1)
    private fun rowOf(y: Double) = floor((y - originY) / cell).toInt().coerceIn(0, rows - 1)

    /** Distance from (x, y) to the polyline centreline: exactly the brute-force minimum. */
    fun distance(x: Double, y: Double): Double = nearest(x, y, scratch)

    /** Closest point on the centreline: written to out[0], out[1]. Returns the distance. */
    fun nearest(x: Double, y: Double, out: DoubleArray): Double {
        val d = rings(x, y, null)
        out[0] = bx; out[1] = by
        return d
    }

    /**
     * Like [nearest], but when two stretches of the polyline are equally close (within a tiny
     * tolerance, i.e. the ball touches a corner), the one the motion (vx, vy) heads into is chosen.
     * The returned distance is still the exact minimum.
     */
    fun nearestToward(x: Double, y: Double, vx: Double, vy: Double, out: DoubleArray): Double {
        val d = rings(x, y, null)
        // Second pass: among stretches within TIE of the minimum, take the one headed into most.
        rings(x, y, doubleArrayOf(vx, vy, d))
        out[0] = bx; out[1] = by
        return d
    }

    /** Ring scan around (x, y). With tie == null: exact nearest. With tie = [vx, vy, dmin]: pick by most negative v.n among those within TIE of dmin. */
    private fun rings(x: Double, y: Double, tie: DoubleArray?): Double {
        if (n == 0) return Double.POSITIVE_INFINITY
        if (n == 1 || pointOnly) { bx = xs[0]; by = ys[0]; return hypot(x - xs[0], y - ys[0]) }
        val s = ++curStamp
        qx = x; qy = y
        val tiePass = tie != null
        if (tie != null) { qvx = tie[0]; qvy = tie[1]; dmin = tie[2]; bestVn = 0.0 } else { best = Double.POSITIVE_INFINITY }
        val cx = colOf(x); val cy = rowOf(y)
        val ox = x - (originX + cx * cell); val oy = y - (originY + cy * cell)
        // Anything outside the square of rings 0..k is at least k*cell + delta away.
        val delta = min(min(ox, oy), min(cell - ox, cell - oy))
        val lastRing = max(max(cx, cols - 1 - cx), max(cy, rows - 1 - cy))
        var k = 0
        while (k <= lastRing) {
            if (k == 0) {
                scan(cx, cy, s, tiePass)
            } else {
                for (d in -k..k) {
                    scan(cx + d, cy - k, s, tiePass)
                    scan(cx + d, cy + k, s, tiePass)
                }
                for (d in -k + 1 until k) {
                    scan(cx - k, cy + d, s, tiePass)
                    scan(cx + k, cy + d, s, tiePass)
                }
            }
            val reached = if (tiePass) best + TIE <= k * cell + delta else best <= k * cell + delta
            if (reached) break
            k++
        }
        return best
    }

    private var qvx = 0.0; private var qvy = 0.0; private var dmin = 0.0; private var bestVn = 0.0

    private fun scan(c: Int, r: Int, s: Int, tiePass: Boolean) {
        if (c < 0 || r < 0 || c >= cols || r >= rows) return
        val list = cells[r * cols + c] ?: return
        for (i in list) {
            if (stamp[i] == s) continue
            stamp[i] = s
            val ax = xs[i]; val ay = ys[i]; val dx = xs[i + 1] - ax; val dy = ys[i + 1] - ay
            val t = (((qx - ax) * dx + (qy - ay) * dy) / (dx * dx + dy * dy)).coerceIn(0.0, 1.0)
            val px = ax + t * dx; val py = ay + t * dy
            val ex = qx - px; val ey = qy - py
            val d = hypot(ex, ey)
            if (!tiePass) {
                if (d < best) { best = d; bx = px; by = py }
            } else if (d <= dmin + TIE) {
                val vn = (ex * qvx + ey * qvy) / d
                if (vn < bestVn) { bestVn = vn; bx = px; by = py }
            }
        }
    }

    /** A wall the ball touches, seen from the ball's centre. */
    class Wall {
        var seg = -1
        var nx = 0.0; var ny = 0.0          // unit normal from the wall towards the centre
        var qx = 0.0; var qy = 0.0          // nearest point on the centreline
        var d = 0.0                         // distance from the centre to the centreline
        var interior = false                // the nearest point lies inside the segment, not on an endpoint

        fun set(seg: Int, x: Double, y: Double, qx: Double, qy: Double, interior: Boolean) {
            this.seg = seg; this.qx = qx; this.qy = qy; this.interior = interior
            val ex = x - qx; val ey = y - qy
            d = hypot(ex, ey)
            if (d > 0.0) { nx = ex / d; ny = ey / d }
        }

        fun set(w: Wall) { seg = w.seg; nx = w.nx; ny = w.ny; qx = w.qx; qy = w.qy; d = w.d; interior = w.interior }
    }

    /**
     * Up to [capacity] walls, reused across queries. A slot is filled the first time it is asked
     * for, so a contact record, of which every ball keeps 256, holds only as many walls as it
     * ever touched instead of the full capacity.
     */
    class Walls(capacity: Int = 16) {
        private val slots = arrayOfNulls<Wall>(capacity)
        val capacity: Int get() = slots.size
        var count = 0
        /** The i-th wall; created on first use. */
        operator fun get(i: Int): Wall = slots[i] ?: Wall().also { slots[i] = it }
        fun set(i: Int, wall: Wall) { slots[i] = wall }
    }

    class RayHit { var t = 0.0; var seg = -1 }

    /** Unit direction of segment [i]. */
    fun direction(i: Int, out: DoubleArray) {
        val dx = xs[i + 1] - xs[i]; val dy = ys[i + 1] - ys[i]
        val inv = 1.0 / hypot(dx, dy)
        out[0] = dx * inv; out[1] = dy * inv
    }

    /** Whether two segments share an endpoint. */
    fun shareVertex(i: Int, j: Int): Boolean =
        (xs[i] == xs[j] && ys[i] == ys[j]) || (xs[i] == xs[j + 1] && ys[i] == ys[j + 1]) ||
            (xs[i + 1] == xs[j] && ys[i + 1] == ys[j]) || (xs[i + 1] == xs[j + 1] && ys[i + 1] == ys[j + 1])

    /**
     * Every segment whose centreline passes within `maxDist` of (x, y), with the geometry of the
     * touch, in no particular order. Exactly the brute-force set; returns the count.
     */
    fun within(x: Double, y: Double, maxDist: Double, out: Walls): Int {
        out.count = 0
        if (n == 0) return 0
        if (n == 1 || pointOnly) {
            if (out.capacity > 0) {
                val d = hypot(x - xs[0], y - ys[0])
                if (d <= maxDist) { out[0].set(0, x, y, xs[0], ys[0], false); out.count = 1 }
            }
            return out.count
        }
        val s = ++curStamp
        val cx = colOf(x); val cy = rowOf(y)
        val ox = x - (originX + cx * cell); val oy = y - (originY + cy * cell)
        val delta = min(min(ox, oy), min(cell - ox, cell - oy))
        val lastRing = max(max(cx, cols - 1 - cx), max(cy, rows - 1 - cy))
        var k = 0
        while (k <= lastRing) {
            if (k == 0) {
                collect(cx, cy, s, x, y, maxDist, out)
            } else {
                for (d in -k..k) {
                    collect(cx + d, cy - k, s, x, y, maxDist, out)
                    collect(cx + d, cy + k, s, x, y, maxDist, out)
                }
                for (d in -k + 1 until k) {
                    collect(cx - k, cy + d, s, x, y, maxDist, out)
                    collect(cx + k, cy + d, s, x, y, maxDist, out)
                }
            }
            if (k * cell + delta > maxDist) break
            k++
        }
        return out.count
    }

    private fun collect(c: Int, r: Int, s: Int, x: Double, y: Double, maxDist: Double, out: Walls) {
        if (c < 0 || r < 0 || c >= cols || r >= rows) return
        val list = cells[r * cols + c] ?: return
        for (i in list) {
            if (stamp[i] == s) continue
            stamp[i] = s
            if (out.count == out.capacity) continue
            val ax = xs[i]; val ay = ys[i]; val dx = xs[i + 1] - ax; val dy = ys[i + 1] - ay
            val t = (((x - ax) * dx + (y - ay) * dy) / (dx * dx + dy * dy)).coerceIn(0.0, 1.0)
            val px = ax + t * dx; val py = ay + t * dy
            if (hypot(x - px, y - py) <= maxDist) out[out.count++].set(i, x, y, px, py, t > 0.0 && t < 1.0)
        }
    }

    /**
     * The first entry of the ray from (x, y) along the unit vector (ux, uy) into any segment's
     * capsule (the centreline inflated by `radius`), within maxT; segments listed in `skip` are
     * left out. The entry parameter is exact (a quadratic per segment) and always more than 1e-12.
     */
    fun raycast(x: Double, y: Double, ux: Double, uy: Double, maxT: Double, radius: Double, skip: IntArray?, skipCount: Int, out: RayHit): Boolean {
        if (n == 0) return false
        if (n == 1 || pointOnly) {
            val t = diskEntry(x - xs[0], y - ys[0], ux, uy, radius)
            if (t >= maxT) return false
            out.t = t; out.seg = 0
            return true
        }
        // Any segment that can be hit within maxT has its capsule through the swept box, hence its cells.
        val ex = x + ux * maxT; val ey = y + uy * maxT
        val c0 = colOf(min(x, ex) - radius); val c1 = colOf(max(x, ex) + radius)
        val r0 = rowOf(min(y, ey) - radius); val r1 = rowOf(max(y, ey) + radius)
        val s = ++curStamp
        var best = maxT; var bestSeg = -1
        for (r in r0..r1) for (c in c0..c1) {
            val list = cells[r * cols + c] ?: continue
            for (i in list) {
                if (stamp[i] == s) continue
                stamp[i] = s
                var skipped = false
                for (k in 0 until skipCount) if (skip!![k] == i) { skipped = true; break }
                if (skipped) continue
                val t = capsuleEntry(x, y, ux, uy, i, radius)
                if (t < best) { best = t; bestSeg = i }
            }
        }
        if (bestSeg < 0) return false
        out.t = best; out.seg = bestSeg
        return true
    }

    /** Smallest parameter where the ray enters the capsule of segment [i], or infinity. */
    private fun capsuleEntry(x: Double, y: Double, ux: Double, uy: Double, i: Int, radius: Double): Double {
        val ax = xs[i]; val ay = ys[i]
        val dx = xs[i + 1] - ax; val dy = ys[i + 1] - ay
        val inv = 1.0 / hypot(dx, dy)
        val alx = dx * inv; val aly = dy * inv        // along the segment
        val nX = -aly; val nY = alx                     // across it
        val wx = x - ax; val wy = y - ay
        val uAlong = ux * alx + uy * aly
        val uNorm = ux * nX + uy * nY
        val q0 = wx * nX + wy * nY
        var best = Double.POSITIVE_INFINITY
        // Through the side: entering the band |q| <= radius from outside it, between the two endpoints.
        if (uNorm != 0.0) {
            val t = if (q0 < -radius) { if (uNorm > 0.0) (-radius - q0) / uNorm else Double.POSITIVE_INFINITY }
                    else if (q0 > radius) { if (uNorm < 0.0) (radius - q0) / uNorm else Double.POSITIVE_INFINITY }
                    else Double.POSITIVE_INFINITY
            if (t < best && t > T_MIN) {
                val s = wx * alx + wy * aly + uAlong * t
                if (s >= 0.0 && s <= 1.0 / inv) best = t
            }
        }
        // Through an end cap: the first crossing of the circle around an endpoint, from outside it.
        best = min(best, diskEntry(wx, wy, ux, uy, radius))
        best = min(best, diskEntry(x - xs[i + 1], y - ys[i + 1], ux, uy, radius))
        return best
    }

    /** First crossing of the circle of radius `radius` around the origin by the ray from (wx, wy); infinity if it starts inside or misses. */
    private fun diskEntry(wx: Double, wy: Double, ux: Double, uy: Double, radius: Double): Double {
        val c = wx * wx + wy * wy - radius * radius
        if (c <= 0.0) return Double.POSITIVE_INFINITY
        val b = wx * ux + wy * uy
        val disc = b * b - c
        if (disc < 0.0) return Double.POSITIVE_INFINITY
        val t = -b - sqrt(disc)
        return if (t > T_MIN) t else Double.POSITIVE_INFINITY
    }

    private companion object {
        /** Two wall points closer than this count as equally close (tie-breaking only). */
        const val TIE = 1e-7
        /** A ray entry closer than this to its start is the start itself (promote.md 7.3), px. */
        const val T_MIN = 1e-12
    }
}

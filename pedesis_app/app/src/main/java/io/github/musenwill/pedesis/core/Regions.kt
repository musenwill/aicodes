package io.github.musenwill.pedesis.core

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * The raster used to decide what is enclosed: [cols] x [rows] cells of [cell] px covering the canvas.
 * A cell is wall when its centre square is touched by the ink band, so the raster wall is the ink
 * as the eye sees it (hairline gaps below one cell are sealed, visible ones stay open).
 */
class Raster(val cols: Int, val rows: Int, val cell: Double) {
    val wall = ByteArray(cols * rows)

    fun isWall(c: Int, r: Int) = wall[r * cols + c] != 0.toByte()
    fun index(c: Int, r: Int) = r * cols + c
    fun centreX(c: Int) = (c + 0.5) * cell
    fun centreY(r: Int) = (r + 0.5) * cell
}

object Rasterizer {
    private val SQRT_HALF = sqrt(0.5)

    fun rasterize(polyline: Polyline, params: Params): Raster {
        val cell = params.gridCell
        val cols = max(1, ceil(params.width / cell).toInt())
        val rows = max(1, ceil(params.height / cell).toInt())
        val r = Raster(cols, rows, cell)
        // Half the cell diagonal on top of the ink half width: any cell whose square the band touches.
        val thr = params.lineHalfWidth + cell * SQRT_HALF
        val thr2 = thr * thr
        val xs = polyline.xs; val ys = polyline.ys
        for (i in 0 until polyline.segments) {
            val ax = xs[i]; val ay = ys[i]; val bx = xs[i + 1]; val by = ys[i + 1]
            if (ax == bx && ay == by) continue
            val dx = bx - ax; val dy = by - ay
            val len2 = dx * dx + dy * dy
            val c0 = floor((min(ax, bx) - thr) / cell).toInt().coerceIn(0, cols - 1)
            val c1 = floor((max(ax, bx) + thr) / cell).toInt().coerceIn(0, cols - 1)
            val r0 = floor((min(ay, by) - thr) / cell).toInt().coerceIn(0, rows - 1)
            val r1 = floor((max(ay, by) + thr) / cell).toInt().coerceIn(0, rows - 1)
            for (row in r0..r1) {
                val py = (row + 0.5) * cell - ay
                val base = row * cols
                for (c in c0..c1) {
                    val px = (c + 0.5) * cell - ax
                    val t = ((px * dx + py * dy) / len2).coerceIn(0.0, 1.0)
                    val ex = px - t * dx; val ey = py - t * dy
                    if (ex * ex + ey * ey <= thr2) r.wall[base + c] = 1
                }
            }
        }
        return r
    }
}

/** Connected components of the enclosed free cells. Labels are 1..[count]; walls and the outside are 0. */
class Regions(val raster: Raster, val label: IntArray, val count: Int, private val sizes: IntArray) {
    fun cells(id: Int): Int = sizes[id]
    fun labelAt(c: Int, r: Int): Int = label[r * raster.cols + c]
}

object RegionFinder {
    /**
     * Flood-fills from every free cell on the canvas border to mark the outside, then labels
     * what is left. The canvas border is not a wall, so a loop open to the border stays outside.
     */
    fun find(raster: Raster): Regions {
        val cols = raster.cols; val rows = raster.rows; val n = cols * rows
        val wall = raster.wall
        val seen = ByteArray(n)
        val label = IntArray(n)
        val queue = IntArray(n)
        var tail = 0

        // Floods from a free, unseen cell. With id > 0 labels the flooded cells; returns how many were flooded.
        fun flood(startIdx: Int, id: Int): Int {
            val start = tail
            seen[startIdx] = 1; queue[tail++] = startIdx
            var head = start
            while (head < tail) {
                val i = queue[head++]
                val c = i % cols; val r = i / cols
                if (c > 0) { val j = i - 1; if (wall[j] == 0.toByte() && seen[j] == 0.toByte()) { seen[j] = 1; queue[tail++] = j } }
                if (c < cols - 1) { val j = i + 1; if (wall[j] == 0.toByte() && seen[j] == 0.toByte()) { seen[j] = 1; queue[tail++] = j } }
                if (r > 0) { val j = i - cols; if (wall[j] == 0.toByte() && seen[j] == 0.toByte()) { seen[j] = 1; queue[tail++] = j } }
                if (r < rows - 1) { val j = i + cols; if (wall[j] == 0.toByte() && seen[j] == 0.toByte()) { seen[j] = 1; queue[tail++] = j } }
            }
            if (id > 0) for (k in start until tail) label[queue[k]] = id
            return tail - start
        }

        for (c in 0 until cols) {
            if (wall[c] == 0.toByte() && seen[c] == 0.toByte()) flood(c, 0)
            val b = (rows - 1) * cols + c
            if (wall[b] == 0.toByte() && seen[b] == 0.toByte()) flood(b, 0)
        }
        for (r in 0 until rows) {
            if (wall[r * cols] == 0.toByte() && seen[r * cols] == 0.toByte()) flood(r * cols, 0)
            val e = r * cols + cols - 1
            if (wall[e] == 0.toByte() && seen[e] == 0.toByte()) flood(e, 0)
        }

        val sizes = ArrayList<Int>()
        sizes.add(0)
        var id = 0
        for (i in 0 until n) {
            if (wall[i] != 0.toByte() || seen[i] != 0.toByte()) continue
            id++
            sizes.add(flood(i, id))
        }
        return Regions(raster, label, id, sizes.toIntArray())
    }
}

/** Exact Euclidean distance transform (Felzenszwalb & Huttenlocher): distance from every free cell to the nearest wall cell, in cells. */
object DistanceTransform {
    private const val INF = 1e20

    fun compute(raster: Raster): FloatArray {
        val cols = raster.cols; val rows = raster.rows; val n = cols * rows
        val g = DoubleArray(n)
        for (i in 0 until n) g[i] = if (raster.wall[i] != 0.toByte()) 0.0 else INF

        val lineLen = max(cols, rows)
        val f = DoubleArray(lineLen); val d = DoubleArray(lineLen)
        val v = IntArray(lineLen); val z = DoubleArray(lineLen + 1)

        // Pass 1: transform each column (over rows). Pass 2: each row (over columns).
        for (c in 0 until cols) {
            for (r in 0 until rows) f[r] = g[r * cols + c]
            edt1d(f, d, v, z, rows)
            for (r in 0 until rows) g[r * cols + c] = d[r]
        }
        for (r in 0 until rows) {
            val base = r * cols
            for (c in 0 until cols) f[c] = g[base + c]
            edt1d(f, d, v, z, cols)
            for (c in 0 until cols) g[base + c] = d[c]
        }
        return FloatArray(n) { sqrt(g[it]).toFloat() }
    }

    /** 1D squared distance transform of f[0..n) into d[0..n). */
    private fun edt1d(f: DoubleArray, d: DoubleArray, v: IntArray, z: DoubleArray, n: Int) {
        var k = 0
        v[0] = 0
        z[0] = -INF
        z[1] = INF
        for (q in 1 until n) {
            var s: Double
            while (true) {
                val vk = v[k].toDouble()
                s = ((f[q] + q.toDouble() * q) - (f[v[k]] + vk * vk)) / (2 * q - 2 * v[k])
                if (s <= z[k]) k-- else break
            }
            k++
            v[k] = q
            z[k] = s
            z[k + 1] = INF
        }
        k = 0
        for (q in 0 until n) {
            while (z[k + 1] < q) k++
            val dq = q - v[k]
            d[q] = dq * dq + f[v[k]]
        }
    }
}

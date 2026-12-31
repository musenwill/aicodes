package io.github.musenwill.pedesis.core

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/** Shared fixtures for the core tests: reference parameters and stroke shapes. */
object T {
    /** Reference phone: 1080 x 2400 px at density 3 (1dp = 3px). */
    val P = Params(
        width = 1080.0, height = 2400.0,
        lineHalfWidth = 4.0 * 3,      // 8dp line
        ballRadius = 14.0 * 3,        // 28dp ball
        speed = 600.0 * 3,            // 600dp/s
        bridgeMax = 24.0 * 3,
        minClearance = 28.0 * 3,      // d: the inscribed circle must be one ball diameter in radius
        gridCell = 2.0,
    )

    fun polyline(xs: DoubleArray, ys: DoubleArray) = Polyline(xs, ys)

    fun line(ax: Double, ay: Double, bx: Double, by: Double) = polyline(doubleArrayOf(ax, bx), doubleArrayOf(ay, by))

    fun polylineOf(vararg pts: Double): Polyline {
        require(pts.size % 2 == 0)
        val xs = DoubleArray(pts.size / 2) { pts[2 * it] }
        val ys = DoubleArray(pts.size / 2) { pts[2 * it + 1] }
        return Polyline(xs, ys)
    }

    /** Closed loop of n segments approximating a circle; starts at angle 0 and ends exactly where it started. */
    fun circle(cx: Double, cy: Double, r: Double, n: Int = 360): Polyline {
        val xs = DoubleArray(n + 1) { cx + r * cos(2 * PI * it / n) }
        val ys = DoubleArray(n + 1) { cy + r * sin(2 * PI * it / n) }
        return Polyline(xs, ys)
    }

    /** Regular even polygon with n sides; vertex 0 is at the top (so the side midpoints are where a diameter can hit squarely). */
    fun regularPolygon(cx: Double, cy: Double, r: Double, n: Int): Polyline {
        val xs = DoubleArray(n + 1) { cx + r * sin(2 * PI * it / n) }
        val ys = DoubleArray(n + 1) { cy - r * cos(2 * PI * it / n) }
        return Polyline(xs, ys)
    }

    /** Raw samples along a noisy circle: n samples plus the exact closing point. */
    fun noisyCircleSamples(cx: Double, cy: Double, r: Double, n: Int, noise: Double, rnd: java.util.Random): DoubleArray {
        val out = DoubleArray(2 * (n + 1))
        for (i in 0..n) {
            val a = 2 * PI * i / n
            val rr = if (i == 0 || i == n) r else r + (rnd.nextDouble() * 2 - 1) * noise
            out[2 * i] = cx + rr * cos(a)
            out[2 * i + 1] = cy + rr * sin(a)
        }
        return out
    }

    /**
     * Two straight sides meeting at the bottom in an angle of `apexDeg`, closed by a circular scoop
     * of radius `scoop` through their far ends: an acute wedge opening upward with a round body above it.
     */
    fun wedge(apexX: Double = 540.0, apexY: Double = 2100.0, apexDeg: Double, side: Double = 500.0, scoop: Double = 300.0): Polyline {
        val half = Math.toRadians(apexDeg / 2)
        val lx = apexX - side * sin(half); val ly = apexY - side * cos(half)
        val rx = apexX + side * sin(half); val ry = apexY - side * cos(half)
        val chord = hypot(rx - lx, ry - ly)
        val cyScoop = ly - sqrt(scoop * scoop - (chord / 2) * (chord / 2))
        val a0 = Math.toDegrees(Math.atan2(ly - cyScoop, lx - apexX))     // second quadrant, e.g. 115
        val a1 = Math.toDegrees(Math.atan2(ry - cyScoop, rx - apexX))     // first quadrant, e.g. 65
        val xs = DoubleArray(5 + 361); val ys = DoubleArray(5 + 361)
        xs[0] = apexX; ys[0] = apexY; xs[1] = lx; ys[1] = ly
        for (i in 0..360) {
            val a = Math.toRadians(a0 + (360.0 + a1 - a0) * i / 360.0)
            xs[2 + i] = apexX + scoop * cos(a); ys[2 + i] = cyScoop + scoop * sin(a)
        }
        xs[363] = rx; ys[363] = ry; xs[364] = apexX; ys[364] = apexY
        return Polyline(xs.copyOf(365), ys.copyOf(365))
    }

    /** Unit normal of the segment a -> b pointing to the side (tx, ty) lies on. */
    fun inwardNormal(ax: Double, ay: Double, bx: Double, by: Double, tx: Double, ty: Double): DoubleArray {
        val dx = bx - ax; val dy = by - ay
        val len = hypot(dx, dy)
        var nx = -dy / len; var ny = dx / len
        if ((tx - ax) * nx + (ty - ay) * ny < 0) { nx = -nx; ny = -ny }
        return doubleArrayOf(nx, ny)
    }

    /** A hand-like scribble: a random walk with momentum, sampled every `step` px, inside the canvas. */
    fun handLikeStroke(rnd: java.util.Random, startTheta: Double, turns: Double, radius: Double, cx: Double, cy: Double, wobble: Double, step: Double): DoubleArray {
        val pts = ArrayList<Double>()
        var x = cx + radius * cos(startTheta)
        var y = cy + radius * sin(startTheta)
        var theta = startTheta
        val total = turns * 2 * PI
        var a = 0.0
        var r = radius
        var dr = 0.0
        pts.add(x); pts.add(y)
        while (a < total) {
            val dTheta = step / r
            a += dTheta
            theta += dTheta
            dr += (rnd.nextDouble() * 2 - 1) * wobble * 0.3
            dr *= 0.9
            r += dr
            r = r.coerceIn(radius * 0.55, radius * 1.45)
            x = cx + r * cos(theta)
            y = cy + r * sin(theta)
            pts.add(x); pts.add(y)
        }
        return pts.toDoubleArray()
    }

    /**
     * A grid of closed cells, each `inner` px wide inside the ink, drawn as one stroke: the border,
     * then every inner horizontal wall from the left border and back, then every inner vertical
     * wall from the bottom border and back. Walking back over drawn ink is allowed.
     */
    fun grid(p: Params, cols: Int, rows: Int, inner: Double): Polyline {
        val w = 2 * p.lineHalfWidth
        val pitch = inner + w
        val x0 = w / 2; val y0 = w / 2
        val x1 = x0 + cols * pitch; val y1 = y0 + rows * pitch
        val xs = ArrayList<Double>(); val ys = ArrayList<Double>()
        fun lineTo(x: Double, y: Double) { xs.add(x); ys.add(y) }
        lineTo(x0, y0); lineTo(x1, y0); lineTo(x1, y1); lineTo(x0, y1); lineTo(x0, y0)   // the border
        for (r in 1 until rows) {                            // inner horizontal walls
            val y = y0 + r * pitch
            lineTo(x0, y); lineTo(x1, y); lineTo(x0, y)
        }
        lineTo(x0, y1)                                       // down the left border
        for (c in 1 until cols) {                            // inner vertical walls
            val x = x0 + c * pitch
            lineTo(x, y1); lineTo(x, y0); lineTo(x, y1)
        }
        return Polyline(xs.toDoubleArray(), ys.toDoubleArray())
    }

    /** Brute-force distance from (x, y) to the polyline centreline; the oracle for SegmentIndex. */
    fun bruteDistance(p: Polyline, x: Double, y: Double): Double {
        var best = Double.POSITIVE_INFINITY
        for (i in 0 until p.segments) {
            val d = distToSegment(x, y, p.xs[i], p.ys[i], p.xs[i + 1], p.ys[i + 1])
            if (d < best) best = d
        }
        return if (p.size == 1) hypot(x - p.xs[0], y - p.ys[0]) else best
    }

    fun distToSegment(px: Double, py: Double, ax: Double, ay: Double, bx: Double, by: Double): Double {
        val dx = bx - ax
        val dy = by - ay
        val len2 = dx * dx + dy * dy
        val t = if (len2 == 0.0) 0.0 else (((px - ax) * dx + (py - ay) * dy) / len2).coerceIn(0.0, 1.0)
        return hypot(px - (ax + t * dx), py - (ay + t * dy))
    }

    fun hypot(a: Double, b: Double) = Math.hypot(a, b)

    /** Walls through the origin with these normal directions (degrees), each [d] from a ball at the origin: what a contact there touches. */
    fun walls(vararg normalDeg: Double, d: Double = 100.0): SegmentIndex.Walls {
        val w = SegmentIndex.Walls(normalDeg.size)
        for (i in normalDeg.indices) {
            val a = Math.toRadians(normalDeg[i])
            w[i].set(i, d * cos(a), d * sin(a), 0.0, 0.0, true)
        }
        w.count = normalDeg.size
        return w
    }

    /** Alternating mirror reflections off n1, then n2, then n1, ... until the velocity leaves both walls: [ux, uy, reflections], 0 reflections if it never does within [cap]. */
    fun alternate(ux0: Double, uy0: Double, n1: DoubleArray, n2: DoubleArray, cap: Int): DoubleArray {
        var ux = ux0; var uy = uy0
        var a = n1; var b = n2
        for (k in 1..cap) {
            val d = ux * a[0] + uy * a[1]
            ux -= 2 * d * a[0]; uy -= 2 * d * a[1]
            if (ux * n1[0] + uy * n1[1] >= 0.0 && ux * n2[0] + uy * n2[1] >= 0.0) return doubleArrayOf(ux, uy, k.toDouble())
            val t = a; a = b; b = t
        }
        return doubleArrayOf(Double.NaN, Double.NaN, 0.0)
    }

    /** Adds a contact at (x, y) to [h]: arrived at with (vx, vy), touching [walls]; a real collision unless told otherwise. */
    fun contact(h: History, x: Double, y: Double, vx: Double, vy: Double, walls: SegmentIndex.Walls, real: Boolean = true): Contact =
        h.push(x, y, 0.0, vx, vy, walls, walls.count).also { it.real = real }

    /** A history whose contacts, each [step] px above the one before along y, touched these walls in this order, oldest first; all real. */
    fun chain(step: Double = 1e-12, vararg walls: SegmentIndex.Walls): History {
        val h = History()
        for (i in walls.indices) contact(h, 0.0, i * step, 0.0, -1.0, walls[i])
        return h
    }

    /** One real contact touching all of [walls], arrived at with (vx, vy). */
    fun touch(vx: Double, vy: Double, vararg walls: SegmentIndex.Walls): History {
        val all = SegmentIndex.Walls(16)
        var n = 0
        for (w in walls) for (i in 0 until w.count) all[n++].set(w[i])
        all.count = n
        return History().also { contact(it, 0.0, 0.0, vx, vy, all) }
    }
}

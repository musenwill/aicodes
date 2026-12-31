package io.github.musenwill.pedesis.core

import kotlin.math.hypot

/**
 * Turns raw touch samples into the polyline that is both drawn and used as the wall.
 *
 * Two stages, both online so the line follows the finger without ever being redrawn:
 *  1. resample by arc length every `spacing` px;
 *  2. average each resampled point with its `window` neighbours on either side.
 *
 * A point is published only once its whole window exists, so published points never
 * change afterwards. The first and the last raw sample are published untouched.
 */
class StrokeSmoother(val spacing: Double, val window: Int = 2) {
    init {
        require(spacing > 0.0) { "spacing must be positive" }
        require(window >= 0) { "window must not be negative" }
    }

    private val rx = Buf(); private val ry = Buf()        // resampled points, including unpublished ones
    private val ox = Buf(); private val oy = Buf()        // published (smoothed) points
    private var published = 0                             // number of resampled points already smoothed into ox/oy

    private var haveFirst = false
    private var prevX = 0.0; private var prevY = 0.0       // last raw sample
    private var remain = spacing                          // distance until the next resampled point

    /** Feeds one raw touch sample, in canvas pixels. */
    fun add(x: Double, y: Double) {
        if (!haveFirst) {
            haveFirst = true
            prevX = x; prevY = y; remain = spacing
            rx.add(x); ry.add(y)
            return
        }
        var dx = x - prevX; var dy = y - prevY
        var d = hypot(dx, dy)
        while (d >= remain && d > 0.0) {
            val t = remain / d
            prevX += t * dx; prevY += t * dy
            rx.add(prevX); ry.add(prevY)
            remain = spacing
            dx = x - prevX; dy = y - prevY
            d = hypot(dx, dy)
        }
        remain -= d
        prevX = x; prevY = y
        publishReady()
    }

    /** Finger lifted: publish the rest, ending exactly at the last raw sample. */
    fun finish() {
        if (!haveFirst) return
        // If the last resampled point already is the raw end, keep that one untouched as the final point.
        val m = rx.size
        val endIsResampled = hypot(prevX - rx.a[m - 1], prevY - ry.a[m - 1]) <= 1e-9
        val limit = if (endIsResampled) m - 1 else m
        while (published < limit) publishOne(limit - 1)
        if (ox.size == 0) { ox.add(rx.a[0]); oy.add(ry.a[0]) }
        val lx = ox.a[ox.size - 1]; val ly = oy.a[oy.size - 1]
        if (hypot(prevX - lx, prevY - ly) > 1e-9) { ox.add(prevX); oy.add(prevY) }
    }

    val size: Int get() = ox.size
    fun x(i: Int) = ox.a[i]
    fun y(i: Int) = oy.a[i]

    /** Copy of the published points. */
    fun polyline(): Polyline = Polyline(ox.a.copyOf(ox.size), oy.a.copyOf(ox.size))

    private fun publishReady() {
        // Resampled point i needs points i-window .. i+window; it is final once i+window exists.
        while (published + window < rx.size) publishOne(rx.size - 1)
    }

    /**
     * Smooths resampled point `published` into the output. Where the window sticks out
     * past either end (0 or `lastIdx`) the missing neighbours are mirrored about that end,
     * which keeps a straight line straight and evenly spaced right from the very first gap.
     */
    private fun publishOne(lastIdx: Int) {
        val i = published
        if (i == 0) { ox.add(rx.a[0]); oy.add(ry.a[0]); published = 1; return }
        var sx = 0.0; var sy = 0.0
        val lo = i - window; val hi = i + window
        for (k in lo..hi) {
            val j: Int; val flip: Boolean
            if (k < 0) { j = -k; flip = true } else if (k > lastIdx) { j = 2 * lastIdx - k; flip = true } else { j = k; flip = false }
            if (flip) {
                val endIdx = if (k < 0) 0 else lastIdx
                sx += 2 * rx.a[endIdx] - rx.a[j]; sy += 2 * ry.a[endIdx] - ry.a[j]
            } else {
                sx += rx.a[j]; sy += ry.a[j]
            }
        }
        val m = (hi - lo + 1).toDouble()
        ox.add(sx / m); oy.add(sy / m)
        published = i + 1
    }

    /** Growable double array; small and allocation-free while growing within capacity. */
    private class Buf {
        var a = DoubleArray(256)
        var size = 0
        fun add(v: Double) {
            if (size == a.size) a = a.copyOf(size * 2)
            a[size++] = v
        }
    }
}

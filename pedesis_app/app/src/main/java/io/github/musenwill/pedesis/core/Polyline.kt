package io.github.musenwill.pedesis.core

/** A polyline as two parallel coordinate arrays; the one geometry used for both drawing and physics. */
class Polyline(val xs: DoubleArray, val ys: DoubleArray) {
    init {
        require(xs.size == ys.size) { "xs and ys must have the same length" }
    }

    val size: Int get() = xs.size
    val segments: Int get() = if (xs.size > 1) xs.size - 1 else 0

    /** Total centreline length, px. */
    fun length(): Double {
        var sum = 0.0
        for (i in 1 until xs.size) sum += hypot(xs[i] - xs[i - 1], ys[i] - ys[i - 1])
        return sum
    }

    private fun hypot(a: Double, b: Double) = Math.hypot(a, b)
}

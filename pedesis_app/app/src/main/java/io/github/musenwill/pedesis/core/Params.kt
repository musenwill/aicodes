package io.github.musenwill.pedesis.core

/**
 * Everything the core needs to know about the screen, already converted to
 * canvas pixels. The Android layer builds it from dp; tests build it by hand.
 */
data class Params(
    val width: Double,          // canvas size, px
    val height: Double,
    val lineHalfWidth: Double,  // half the ink line width, px
    val ballRadius: Double,     // ball radius r, px
    val speed: Double,          // ball speed, px/s
    val bridgeMax: Double,      // bridge is drawn when end-to-start distance is within this, px
    val minClearance: Double,   // a region qualifies when its inscribed circle radius is at least this, px
    val gridCell: Double,       // raster cell size for region detection, px
) {
    companion object {
        // promote.md 3: every length in dp, so all screens get the same physical proportions.
        const val LINE_HALF_DP = 4.0          // line width 8dp
        const val BALL_RADIUS_DP = 14.0       // ball diameter 28dp
        const val SPEED_DP_S = 600.0
        const val BRIDGE_DP = 24.0
        const val MIN_CLEARANCE_DP = 28.0     // one ball diameter: the least an inscribed circle needs
        const val GRID_CELL_PX = 2.0

        /** A canvas of widthPx x heightPx at `density` px per dp. */
        fun fromScreen(widthPx: Int, heightPx: Int, density: Double) = Params(
            width = widthPx.toDouble(), height = heightPx.toDouble(),
            lineHalfWidth = LINE_HALF_DP * density,
            ballRadius = BALL_RADIUS_DP * density,
            speed = SPEED_DP_S * density,
            bridgeMax = BRIDGE_DP * density,
            minClearance = MIN_CLEARANCE_DP * density,
            gridCell = GRID_CELL_PX,
        )
    }
}

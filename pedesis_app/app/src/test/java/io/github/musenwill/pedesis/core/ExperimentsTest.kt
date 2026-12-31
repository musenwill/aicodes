package io.github.musenwill.pedesis.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Random
import javax.imageio.ImageIO
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * The three experiments promised before coding started (promote.md section 10), plus demo frames.
 * They report what they find; only generous sanity bounds are asserted.
 */
class ExperimentsTest {
    private val p = T.P

    private companion object {
        /** A region smaller than this (in reference pixels) is a hairline pocket, not a region anyone could see. */
        const val SUBSTANTIAL_PX = 40
    }

    // ---------------------------------------------------------------- experiment 1: farthest point near 3d

    /** Outline of the union of two overlapping discs of radii rL and rR, centres 300 px apart at y = 1200. */
    private fun peanut(rL: Double, rR: Double): Polyline {
        val y = 1200.0; val xl = 540.0 - 150.0; val xr = 540.0 + 150.0; val d = 300.0
        val a = (d * d + rL * rL - rR * rR) / (2 * d)                 // from the left centre to the chord
        val h = Math.sqrt(rL * rL - a * a)
        val left = Math.toDegrees(Math.atan2(-h, a))                  // angle of the top intersection point on the left circle
        val right = Math.toDegrees(Math.atan2(-h, a - d))             // ... on the right circle
        val pts = ArrayList<Double>()
        fun arc(cx: Double, r: Double, a0: Double, a1: Double, n: Int) {
            for (i in 0..n) { val t = Math.toRadians(a0 + (a1 - a0) * i / n); pts.add(cx + r * cos(t)); pts.add(y + r * sin(t)) }
        }
        arc(xl, rL, left, -left - 360.0, 240)                          // around the left lobe: top intersection, round the left, to the bottom one
        arc(xr, rR, -right, right, 240)                               // around the right lobe back to the top intersection
        return Polyline(DoubleArray(pts.size / 2) { pts[2 * it] }, DoubleArray(pts.size / 2) { pts[2 * it + 1] })
    }

    @Test fun `two lobes of nearly equal clearance the bigger one wins whichever side it is on`() {
        for ((rL, rR) in listOf(265.0 to 267.0, 267.0 to 265.0, 266.0 to 266.0)) {
            val j = Judge.settle(peanut(rL, rR), p)
            assertTrue("($rL,$rR) qualifies", j.success)
            val spawn = j.spawns.single()                                        // one region, two lobes: one ball, in the wider lobe
            if (rR > rL) assertTrue("($rL,$rR) spawn x ${spawn.x}", spawn.x > 540.0)
            if (rL > rR) assertTrue("($rL,$rR) spawn x ${spawn.x}", spawn.x < 540.0)
            val idx = SegmentIndex(j.stroke, 32.0)
            val brute = bruteFarthest(idx, 540.0 - 420.0, 1200.0 - 300.0, 540.0 + 420.0, 1200.0 + 300.0, 1.0)
            assertTrue("($rL,$rR) clearance ${spawn.clearance} vs brute ${brute[2]}", spawn.clearance >= brute[2] - 1e-3)
        }
    }

    /** Farthest point by a step-px scan over a box plus a fine polish. Returns [x, y, clearance]. */
    private fun bruteFarthest(idx: SegmentIndex, x0: Double, y0: Double, x1: Double, y1: Double, step: Double): DoubleArray {
        var best = -1.0; var bx = 0.0; var by = 0.0
        var y = y0
        while (y <= y1) { var x = x0; while (x <= x1) { val c = idx.distance(x, y) - p.lineHalfWidth; if (c > best) { best = c; bx = x; by = y }; x += step }; y += step }
        var s = step / 2
        while (s > 1e-3) {
            var improved = false
            for (d in 0 until 16) {
                val a = 2 * PI * d / 16; val nx = bx + s * cos(a); val ny = by + s * sin(a)
                val c = idx.distance(nx, ny) - p.lineHalfWidth
                if (c > best) { best = c; bx = nx; by = ny; improved = true }
            }
            if (!improved) s /= 2.0
        }
        return doubleArrayOf(bx, by, best)
    }

    // ---------------------------------------------------------------- experiment 2: raster verdict vs a 1-px reference

    /** Independent oracle: 1-px raster over the stroke's bounding box clipped to the canvas, flood from the box border, component sizes in px. */
    private fun referenceRegionSizes(stroke: Polyline, thr: Double): List<Int> {
        val idx = SegmentIndex(stroke, 32.0)
        var minX = Double.MAX_VALUE; var minY = Double.MAX_VALUE; var maxX = -Double.MAX_VALUE; var maxY = -Double.MAX_VALUE
        for (i in 0 until stroke.size) { minX = minOf(minX, stroke.xs[i]); maxX = maxOf(maxX, stroke.xs[i]); minY = minOf(minY, stroke.ys[i]); maxY = maxOf(maxY, stroke.ys[i]) }
        val m = thr + 3.0
        minX = maxOf(0.0, minX - m); minY = maxOf(0.0, minY - m); maxX = minOf(p.width, maxX + m); maxY = minOf(p.height, maxY + m)
        val w = (maxX - minX).toInt() + 1; val h = (maxY - minY).toInt() + 1
        val wall = ByteArray(w * h)
        for (ry in 0 until h) for (cx in 0 until w) if (idx.distance(minX + cx + 0.5, minY + ry + 0.5) <= thr) wall[ry * w + cx] = 1
        val seen = ByteArray(w * h); val q = IntArray(w * h)
        var tail = 0
        val sizes = ArrayList<Int>()
        fun flood(s: Int) {
            seen[s] = 1; q[tail++] = s; var head = tail - 1
            while (head < tail) {
                val i = q[head++]; val c = i % w; val r = i / w
                for (j in intArrayOf(i - 1, i + 1, i - w, i + w)) {
                    val ok = when (j) { i - 1 -> c > 0; i + 1 -> c < w - 1; i - w -> r > 0; else -> r < h - 1 }
                    if (ok && wall[j] == 0.toByte() && seen[j] == 0.toByte()) { seen[j] = 1; q[tail++] = j }
                }
            }
        }
        for (c in 0 until w) { if (wall[c] == 0.toByte() && seen[c] == 0.toByte()) flood(c); val b = (h - 1) * w + c; if (wall[b] == 0.toByte() && seen[b] == 0.toByte()) flood(b) }
        for (r in 0 until h) { if (wall[r * w] == 0.toByte() && seen[r * w] == 0.toByte()) flood(r * w); val e = r * w + w - 1; if (wall[e] == 0.toByte() && seen[e] == 0.toByte()) flood(e) }
        var floodStart = 0
        for (i in wall.indices) if (wall[i] == 0.toByte() && seen[i] == 0.toByte()) { floodStart = tail; flood(i); sizes.add(tail - floodStart) }
        return sizes
    }

    private fun referenceRegionCount(stroke: Polyline, thr: Double): Int =
        referenceRegionSizes(stroke, thr).count { it >= SUBSTANTIAL_PX }

    /** Production regions of at least ten cells (hairline pockets of a cell or two do not count). */
    private fun productionRegionCount(stroke: Polyline): Int {
        val regions = RegionFinder.find(Rasterizer.rasterize(stroke, p))
        return (1..regions.count).count { regions.cells(it) >= SUBSTANTIAL_PX / 4 }
    }

    /** Left half: production regions tinted; right half: 1-px reference wall at the same threshold. Diagnostics only. */
    private fun dump(stroke: Polyline, file: File, thr: Double) {
        val raster = Rasterizer.rasterize(stroke, p)
        val regions = RegionFinder.find(raster)
        val idx = SegmentIndex(stroke, 32.0)
        val scale = 0.25
        val w = (p.width * scale).toInt(); val h = (p.height * scale).toInt()
        val img = java.awt.image.BufferedImage(2 * w, h, java.awt.image.BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.color = java.awt.Color.WHITE; g.fillRect(0, 0, 2 * w, h)
        for (r in 0 until raster.rows) for (c in 0 until raster.cols) {
            val l = regions.label[r * raster.cols + c]
            if (l > 0) { g.color = if (l == 1) java.awt.Color(0xBB, 0xDE, 0xFB) else java.awt.Color(0xF8, 0xBB, 0xD0); g.fillRect((c * raster.cell * scale).toInt(), (r * raster.cell * scale).toInt(), 1, 1) }
        }
        g.color = java.awt.Color.BLACK
        for (i in 0 until stroke.size) g.fillOval((stroke.xs[i] * scale - 1).toInt(), (stroke.ys[i] * scale - 1).toInt(), 2, 2)
        for (y in 0 until h) for (x in 0 until w) if (idx.distance(x / scale, y / scale) <= thr) { g.color = java.awt.Color.BLACK; g.fillRect(w + x, y, 1, 1) }
        g.dispose()
        ImageIO.write(img, "png", file)
        println("EXPERIMENT mismatch dumped to ${file.path}: production regions " + (1..regions.count).map { regions.cells(it) })
    }

    @Test fun `region verdict agrees with a one pixel reference on hand-like strokes up to hairline gaps`() {
        val rnd = Random(2024L)
        var strokes = 0; var hairline = 0; var enclosed = 0
        for (k in 0 until 24) {
            val turns = doubleArrayOf(0.9, 1.0, 1.1, 1.5, 2.0)[k % 5]
            val radius = 150.0 + rnd.nextDouble() * 150.0                      // stays inside the canvas: at most 1.45 x 300 = 435 px
            val cx = 470.0 + rnd.nextDouble() * 140.0; val cy = 600.0 + rnd.nextDouble() * 1200.0
            val pts = T.handLikeStroke(rnd, rnd.nextDouble() * 2 * PI, turns, radius, cx, cy, 3.0 + rnd.nextDouble() * 10.0, 6.0)
            val stroke = Polyline(DoubleArray(pts.size / 2) { pts[2 * it] }, DoubleArray(pts.size / 2) { pts[2 * it + 1] })
            val prod = productionRegionCount(stroke)
            val ref = referenceRegionCount(stroke, p.lineHalfWidth)
            strokes++
            enclosed += prod
            if (prod != ref) {
                // Legitimate only when the topology flips within the half-cell band: a hairline gap or seal.
                val refDilated = referenceRegionCount(stroke, p.lineHalfWidth + p.gridCell * 0.71 + 0.5)
                val refEroded = referenceRegionCount(stroke, p.lineHalfWidth - 0.5)
                val ok = prod == refDilated || prod == refEroded || refDilated != refEroded
                if (!ok) {
                    val out = File("build/reports/frames"); out.mkdirs()
                    dump(stroke, File(out, "mismatch-$k.png"), p.lineHalfWidth + p.gridCell * 0.71)
                }
                assertTrue("stroke $k: production says $prod, reference $ref (dilated $refDilated, eroded $refEroded)", ok)
                hairline++
            }
        }
        println("EXPERIMENT raster-vs-reference: $strokes strokes, $enclosed enclosed regions found, $hairline differ from the reference only at hairline scale")
        assertTrue("too many hairline cases: $hairline/$strokes", hairline * 4 <= strokes)
        assertTrue("the sample should contain enclosed loops", enclosed >= 12)
    }

    @Test fun `ink gaps up to two and a half pixels are sealed and gaps of six pixels stay open`() {
        for (inkGap in doubleArrayOf(0.0, 1.0, 2.0, 2.5, 3.0, 4.0, 5.0, 6.0, 10.0)) {
            val r = 400.0; val endGap = inkGap + 2 * p.lineHalfWidth
            val half = Math.toDegrees(Math.asin(endGap / 2 / r))
            val n = 360
            val xs = DoubleArray(n + 1) { 540.0 + r * cos(Math.toRadians(-90.0 + half + (360.0 - 2 * half) * it / n)) }
            val ys = DoubleArray(n + 1) { 1200.0 + r * sin(Math.toRadians(-90.0 + half + (360.0 - 2 * half) * it / n)) }
            val stroke = Polyline(xs, ys)
            val prod = productionRegionCount(stroke)
            println("EXPERIMENT gap: ink gap ${inkGap}px -> production $prod region(s)")
            if (inkGap <= 2.5) assertEquals("ink gap ${inkGap}px must be sealed", 1, prod)
            if (inkGap >= 6.0) assertEquals("ink gap ${inkGap}px must stay open", 0, prod)
        }
    }

    // ---------------------------------------------------------------- experiment 3: performance

    @Test fun `performance benchmark`() {
        val sb = StringBuilder()
        fun bench(label: String, block: () -> Unit): Long {
            // warm up once, then best of three
            block()
            var bestMs = Long.MAX_VALUE
            repeat(3) { val t0 = System.nanoTime(); block(); bestMs = minOf(bestMs, (System.nanoTime() - t0) / 1_000_000) }
            sb.append(String.format("%-52s %6d ms%n", label, bestMs))
            println("EXPERIMENT $label: $bestMs ms")
            return bestMs
        }
        val rnd = Random(9L)
        val big = p.copy(width = 1440.0, height = 3200.0)
        // Exact segment counts come from clean circles; cost does not depend on how wobbly the stroke is.
        val s1k = T.circle(540.0, 1200.0, 400.0, 1000)
        val s5k = T.circle(540.0, 1200.0, 400.0, 5000)
        val s30k = T.circle(540.0, 1200.0, 400.0, 30000)
        assertEquals(1000, s1k.segments); assertEquals(5000, s5k.segments); assertEquals(30000, s30k.segments)
        val settle1k = bench("settle, 1000 segments, 1080x2400") { Judge.settle(s1k, p) }
        val settle5k = bench("settle, 5000 segments, 1080x2400") { Judge.settle(s5k, p) }
        val settle30k = bench("settle, 30000 segments, 1080x2400") { Judge.settle(s30k, p) }
        val settleBig = bench("settle, 1000 segments, 1440x3200") { Judge.settle(s1k, big) }
        // physics: one second of simulated time inside the 1000-segment loop (~170 sub-steps, a few bounces)
        val j = Judge.settle(s1k, p)
        val phys = bench("physics, 1 s simulated, 1000-segment loop") { val ph = Physics(j.stroke, p, j.spawns[0].x, j.spawns[0].y, 0.3); repeat(180) { ph.step() } }
        val phys30k = bench("physics, 1 s simulated, 30000-segment loop") { val ph = Physics(Judge.settle(s30k, p).stroke, p, 540.0, 1200.0, 0.3); repeat(180) { ph.step() } }
        val raster = bench("rasterize + regions + EDT only, 1000 segs") { DistanceTransform.compute(Rasterizer.rasterize(s1k, p)); RegionFinder.find(Rasterizer.rasterize(s1k, p)) }
        // many regions: a grid of 60 cells filling the reference screen, each just over the line (promote.md 10.1 item 48)
        val grid = T.grid(p, 5, 12, 170.0)
        val settleGrid = bench("settle, grid of 60 regions, 1080x2400") { Judge.settle(grid, p) }
        val jg = Judge.settle(grid, p)
        assertEquals(60, jg.spawns.size)
        val walls = SegmentIndex(jg.stroke, 32.0)
        fun balls(n: Int, angle: Double) = jg.spawns.take(n).map { Physics(jg.stroke, p, it.x, it.y, angle, shared = walls) }
        val physGrid1 = bench("physics, 1 s simulated, 1 ball on the grid") { for (b in balls(1, 0.3)) repeat(180) { b.step() } }
        val physGrid60 = bench("physics, 1 s simulated, 60 balls on the grid") { for (b in balls(60, 0.3)) repeat(180) { b.step() } }
        sb.insert(0, "pedesis core benchmark (this JVM, single thread)\n")
        File("build/reports").mkdirs()
        File("build/reports/benchmark.txt").writeText(sb.toString())
        assertTrue("settle 30k segments took $settle30k ms", settle30k < 5000)
        assertTrue("settle 1440p took $settleBig ms", settleBig < 2000)
        assertTrue("physics 1 s took $phys ms", phys < 500)
        assertTrue("physics 30k took $phys30k ms", phys30k < 500)
        assertTrue("settle of 60 regions took $settleGrid ms", settleGrid < 2000)
        assertTrue("60 balls for 1 s took $physGrid60 ms", physGrid60 < 2000)
        assertTrue("60 balls cost more than 20 times one ball on the same grid: $physGrid60 vs $physGrid1", physGrid60 > 20 * physGrid1)
    }

    // ---------------------------------------------------------------- demo frames

    @Test fun `renders demo frames`() {
        val rnd = Random(77L)
        val raw = T.noisyCircleSamples(540.0, 1200.0, 400.0, 1800, 8.0, rnd)
        val s = StrokeSmoother(6.0); var i = 0
        while (i < raw.size) { s.add(raw[i], raw[i + 1]); i += 2 }
        s.finish()
        val j = Judge.settle(s.polyline(), p)
        assertTrue(j.success)
        val raster = Rasterizer.rasterize(j.stroke, p)
        val regions = RegionFinder.find(raster)
        val dir = File("build/reports/frames"); dir.mkdirs()
        val scale = 0.5
        fun frame(name: String, time: Double) {
            val img = java.awt.image.BufferedImage((p.width * scale).toInt(), (p.height * scale).toInt(), java.awt.image.BufferedImage.TYPE_INT_RGB)
            val g = img.createGraphics()
            g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON)
            g.color = java.awt.Color.WHITE; g.fillRect(0, 0, img.width, img.height)
            // region tint
            g.color = java.awt.Color(0xE3, 0xF2, 0xFD)
            for (r in 0 until raster.rows) for (c in 0 until raster.cols) if (regions.label[r * raster.cols + c] == 1) g.fillRect((c * raster.cell * scale).toInt(), (r * raster.cell * scale).toInt(), 1, 1)
            // ink
            g.color = java.awt.Color.BLACK; g.stroke = java.awt.BasicStroke((p.lineHalfWidth * 2 * scale).toFloat(), java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND)
            val path = java.awt.geom.Path2D.Double(); path.moveTo(j.stroke.xs[0] * scale, j.stroke.ys[0] * scale)
            for (k in 1 until j.stroke.size) path.lineTo(j.stroke.xs[k] * scale, j.stroke.ys[k] * scale)
            g.draw(path)
            // spawn marker and trajectory
            val ph = Physics(j.stroke, p, j.spawns[0].x, j.spawns[0].y, 0.9)
            val steps = (time / ph.subStepTime).toInt()
            g.color = java.awt.Color(0x1E, 0x88, 0xE5); g.stroke = java.awt.BasicStroke(1.0f)
            var prevX = ph.x; var prevY = ph.y
            repeat(steps) { ph.step(); g.draw(java.awt.geom.Line2D.Double(prevX * scale, prevY * scale, ph.x * scale, ph.y * scale)); prevX = ph.x; prevY = ph.y }
            g.color = java.awt.Color(0xE5, 0x39, 0x35)
            g.fill(java.awt.geom.Ellipse2D.Double(ph.x * scale - p.ballRadius * scale, ph.y * scale - p.ballRadius * scale, 2 * p.ballRadius * scale, 2 * p.ballRadius * scale))
            g.color = java.awt.Color(0x9E, 0x9E, 0x9E)
            g.fill(java.awt.geom.Ellipse2D.Double(j.spawns[0].x * scale - 3.0, j.spawns[0].y * scale - 3.0, 6.0, 6.0))
            ImageIO.write(img, "png", File(dir, name))
            println("EXPERIMENT frame $name: $steps sub-steps, ${ph.collisions} bounces, fallbacks ${ph.fallbacks}, final clearance ${"%.3f".format(ph.clearance())}")
        }
        frame("frame-02s.png", 2.0)
        frame("frame-10s.png", 10.0)
        frame("frame-60s.png", 60.0)
    }

    private fun clearanceMin(ph: Physics): Double = ph.clearance()
}

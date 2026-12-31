package io.github.musenwill.pedesis.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * The collision rules as strategies over the contact array (promote.md 7.5, 13.33): every rule is
 * asked the same way and reads the history as far back as it needs. The histories are built by hand,
 * so each trigger is pinned down on its own, without geometry that happens to produce it.
 */
class RuleTest {
    private val p = T.P
    private val v0 = p.speed
    private val up = T.walls(90.0)            // a wall below the ball
    private val right = T.walls(0.0)          // a wall to the left of the ball
    private val down = T.walls(270.0)         // a wall above the ball

    // ---------------------------------------------------------------- rule 4, the channel

    @Test fun `rule 4 claims two walls touched at once whose normals are anti-parallel, whatever the velocity`() {
        assertTrue(Channel.claims(T.touch(0.0, -1.0, up, down)))               // 180 degrees
        assertTrue(Channel.claims(T.touch(0.0, -1.0, up, T.walls(269.0))))     // 179
        assertFalse("172 degrees is not a channel", Channel.claims(T.touch(0.0, -1.0, up, T.walls(262.0))))
        assertFalse("90 degrees is a corner", Channel.claims(T.touch(0.0, -1.0, up, right)))
        assertFalse(Channel.claims(T.touch(0.0, -1.0, up)))
        assertTrue("along the channel", Channel.claims(T.touch(1.0, 0.0, up, down)))
    }

    // ---------------------------------------------------------------- rule 1, the corner seen geometrically

    @Test fun `rule 1 claims two walls touched at once when the arrival heads into both`() {
        assertTrue(Corner.claims(T.touch(-1.0, -1.0, up, right)))
        assertTrue("of three walls, two headed into", Corner.claims(T.touch(-1.0, -1.0, up, right, down)))
        assertFalse("only one headed into", Corner.claims(T.touch(-1.0, 1.0, up, right)))
        assertFalse("none headed into", Corner.claims(T.touch(1.0, 1.0, up, right)))
        assertFalse(Corner.claims(T.touch(-1.0, -1.0, up)))
        assertFalse("a cascade on one wall is no corner", Corner.claims(T.chain(walls = arrayOf(up, up, up, up))))
    }

    @Test fun `rule 1 reads the newest contact only`() {
        val h = T.chain(walls = arrayOf(up, up, up))                            // a run of contacts on the floor
        T.contact(h, 0.0, 3e-12, -1.0, -1.0, T.walls(90.0, 0.0))                // and now a corner, wherever the run stands
        assertTrue(Corner.claims(h))
        val first = History()
        T.contact(first, 0.0, 0.0, -1.0, -1.0, T.walls(90.0, 0.0))              // the very first contact
        assertTrue(Corner.claims(first))
    }

    // ---------------------------------------------------------------- rule 2, the corner seen from the displacements

    @Test fun `rule 2 claims three real contacts within 1e-9 on two different walls`() {
        assertTrue(CornerCascade.claims(T.chain(walls = arrayOf(up, right, up, right))))
        assertTrue(CornerCascade.claims(T.chain(walls = arrayOf(up, right, up, right, up, right, up, right))))
        assertFalse("one wall", CornerCascade.claims(T.chain(walls = arrayOf(up, up, up, up))))
        assertFalse("two contacts", CornerCascade.claims(T.chain(walls = arrayOf(up, right, up))))
        assertFalse("a false contact is not a collision", CornerCascade.claims(T.chain(walls = arrayOf(up, right, up, right)).also { it[1].real = false }))
        assertFalse("small, but not tiny", CornerCascade.claims(T.chain(step = 0.01, walls = arrayOf(up, right, up, right))))
        assertFalse("free travel in between", CornerCascade.claims(T.chain(walls = arrayOf(up, right, up, right)).also { T.contact(it, 0.0, 0.5, 0.0, -1.0, up); T.contact(it, 0.0, 0.5 + 1e-12, 0.0, -1.0, right); T.contact(it, 0.0, 0.5 + 2e-12, 0.0, -1.0, up) }))
    }

    @Test fun `rule 2 unstacks the ball with the alternating reflections off the wall it is on and the other`() {
        val w = T.wedge(apexDeg = 30.0)
        val nL = T.inwardNormal(w.xs[0], w.ys[0], w.xs[1], w.ys[1], 540.0, 2000.0)
        val nR = T.inwardNormal(w.xs[363], w.ys[363], w.xs[364], w.ys[364], 540.0, 2000.0)
        val body = Physics(w, p, 540.0, 1000.0, 0.0)                           // a real body; the history is built by hand
        val inAngle = Math.toRadians(90.0 + 7.0)
        val inX = cos(inAngle); val inY = sin(inAngle)
        body.vx = v0 * inX; body.vy = v0 * inY
        val left = T.walls(Math.toDegrees(Math.atan2(nL[1], nL[0])))
        val rightW = T.walls(Math.toDegrees(Math.atan2(nR[1], nR[0])))
        val h = T.chain(walls = arrayOf(left, rightW, left, rightW))           // the newest contact is on the right wall
        h.latest.ivx = body.vx; h.latest.ivy = body.vy
        assertTrue(CornerCascade.claims(h))
        val out = Collision()
        assertTrue(CornerCascade.resolve(h, body, out))
        val expected = T.alternate(inX, inY, nR, nL, 7)                        // off the right wall first, then the left, ...
        assertEquals(expected[2].toInt(), out.bounces)
        assertTrue("a handful of reflections", out.bounces in 1..7)
        assertEquals(expected[0], body.vx / v0, 1e-9); assertEquals(expected[1], body.vy / v0, 1e-9)
        assertEquals(Collision.UNSTACK, out.kind); assertEquals(2, out.rule)
        assertEquals(nR[0], out.nx, 1e-12); assertEquals(nR[1], out.ny, 1e-12)
        assertEquals(v0, hypot(body.vx, body.vy), v0 * 1e-12)
        assertTrue("leaving both walls", body.vx * nL[0] + body.vy * nL[1] >= 0.0 && body.vx * nR[0] + body.vy * nR[1] >= 0.0)
    }

    // ---------------------------------------------------------------- rule 3, the cascade along one wall

    @Test fun `rule 3 claims three real contacts within 0_02 px on one wall`() {
        assertTrue(WallCascade.claims(T.chain(walls = arrayOf(up, up, up, up))))
        assertTrue("0.019 px apart is under the limit", WallCascade.claims(T.chain(step = 0.019, walls = arrayOf(up, up, up, up))))
        assertTrue("tiny displacements are small as well", WallCascade.claims(T.chain(step = 1e-13, walls = arrayOf(up, up, up, up))))
        assertFalse("0.021 px apart is over the limit", WallCascade.claims(T.chain(step = 0.021, walls = arrayOf(up, up, up, up))))
        assertFalse("two walls is a corner", WallCascade.claims(T.chain(walls = arrayOf(up, right, up, up))))
        assertFalse("two contacts", WallCascade.claims(T.chain(walls = arrayOf(up, up, up))))
        assertFalse("a false contact is not a collision", WallCascade.claims(T.chain(walls = arrayOf(up, up, up, up)).also { it[1].real = false }))
        assertTrue("the contact before the three is another wall: still one wall", WallCascade.claims(T.chain(walls = arrayOf(right, up, up, up))))
        assertFalse("the newest touches two walls itself", WallCascade.claims(T.chain(walls = arrayOf(up, up, up)).also { T.contact(it, 0.0, 3e-12, 0.0, -1.0, T.walls(90.0, 0.0)) }))
    }

    // ---------------------------------------------------------------- rule 5, the plain reflection

    @Test fun `rule 5 claims whatever wall the arrival heads into`() {
        assertTrue(Mirror.claims(T.touch(0.0, -1.0, up)))
        assertTrue(Mirror.claims(T.touch(-1.0, -1.0, up, right)))
        assertFalse("nothing headed into: a false contact", Mirror.claims(T.touch(0.0, 1.0, up)))
        assertFalse(Mirror.claims(T.touch(1.0, 0.0, up)))
    }

    // ---------------------------------------------------------------- the order

    @Test fun `the rules are asked in the order of promote_md 7_5`() {
        assertEquals(listOf(4, 1, 2, 3, 0), defaultRules().map { it.number })
        assertSame(Channel, defaultRules().first { it.claims(T.touch(-1.0, -1.0, up, down)) })   // a channel, judged before any corner
        assertSame(Corner, defaultRules().first { it.claims(T.touch(-1.0, -1.0, up, right)) })
        assertSame(CornerCascade, defaultRules().first { it.claims(T.chain(walls = arrayOf(up, right, up, right))) })
        assertSame(WallCascade, defaultRules().first { it.claims(T.chain(walls = arrayOf(up, up, up, up))) })
        assertSame(Mirror, defaultRules().first { it.claims(T.touch(0.0, -1.0, up)) })
        assertTrue("nothing claims a graze", defaultRules().none { it.claims(T.touch(0.0, 1.0, up)) })
    }
}

package io.github.musenwill.pedesis.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The contact array every collision rule is judged on (promote.md 7.5, 13.32): the last 256 contacts,
 * newest first, each with the direction of arrival, the walls touched and what was done.
 */
class HistoryTest {
    private val up = T.walls(90.0)            // a wall below the ball
    private val right = T.walls(0.0)          // a wall to the left of the ball
    private val e = 1e-12

    @Test fun `the newest contact is first and the older ones follow`() {
        val h = History()
        T.contact(h, 1.0, 1.0, 0.0, -1.0, up)
        T.contact(h, 2.0, 2.0, 0.0, -1.0, up)
        assertEquals(2, h.count)
        assertEquals(2.0, h[0].x, 0.0); assertEquals(1.0, h[1].x, 0.0)
        assertSame(h[0], h.latest)
    }

    @Test fun `a contact starts unresolved, with its direction of arrival`() {
        val h = History()
        val c = T.contact(h, 0.0, 0.0, 3.0, -4.0, up, real = false)
        assertFalse(c.real); assertEquals(0, c.rule); assertEquals(0, c.bounces)
        assertEquals(3.0, c.ivx, 0.0); assertEquals(-4.0, c.ivy, 0.0)         // arrived heading down-right
        assertEquals(3.0, c.ovx, 0.0); assertEquals(-4.0, c.ovy, 0.0)         // nothing has acted yet
        assertEquals(1, c.walls.count)
        assertEquals(0.0, c.walls[0].nx, 1e-12); assertEquals(1.0, c.walls[0].ny, 1e-12)   // the wall's normal, towards the ball
    }

    @Test fun `the capacity is 256 and only the newest are kept`() {
        assertEquals(256, History().capacity)
        val h = History(capacity = 4)
        for (i in 0 until 6) T.contact(h, i.toDouble(), 0.0, 0.0, -1.0, up)
        assertEquals(4, h.count)
        for (back in 0 until 4) assertEquals((5 - back).toDouble(), h[back].x, 0.0)
    }

    @Test fun `a history holds at least one contact`() {
        val error = runCatching { History(0) }.exceptionOrNull()
        assertTrue("capacity 0: $error", error is IllegalArgumentException)
    }

    @Test fun `displacement is the distance to the previous real contact`() {
        val h = History()
        val first = T.contact(h, 10.0, 10.0, 0.0, -1.0, up)
        assertEquals(Double.POSITIVE_INFINITY, first.disp, 0.0)
        val graze = T.contact(h, 13.0, 14.0, 0.0, -1.0, up, real = false)
        assertEquals(5.0, graze.disp, 0.0)                                     // measured all the same, for the trace
        val next = T.contact(h, 16.0, 18.0, 0.0, -1.0, up)
        assertEquals(10.0, next.disp, 1e-12)                                    // hypot(6, 8): from the real one at (10, 10), not from the graze
    }

    @Test fun `walls within 10 degrees are one wall and the deepest comes first`() {
        fun wall(i: Int, deg: Double, d: Double): SegmentIndex.Wall {
            val a = Math.toRadians(deg)
            return SegmentIndex.Wall().also { it.set(i, d * Math.cos(a), d * Math.sin(a), 0.0, 0.0, true) }
        }
        val touched = SegmentIndex.Walls(4)
        touched.list[0] = wall(0, 90.0, 50.0)                                 // normal up, 50 deep
        touched.list[1] = wall(1, 95.0, 50.0)                                 // 5 degrees off the first: the same wall
        touched.list[2] = wall(2, 0.0, 40.0)                                 // normal right, deeper
        touched.list[3] = wall(3, 78.0, 50.0)                                 // 12 degrees off both: a third wall
        touched.count = 4
        val c = History().push(0.0, 0.0, 0.0, 0.0, -1.0, touched, 4)
        assertEquals("three walls", 3, c.walls.count)
        assertEquals("deepest first", 2, c.walls[0].seg)
        assertEquals(1.0, c.walls[0].nx, 1e-12); assertEquals(0.0, c.walls[0].ny, 1e-12)
        assertEquals("the others keep their order", 0, c.walls[1].seg); assertEquals(3, c.walls[2].seg)
        assertTrue(c.apart(0, 1)); assertTrue(c.apart(1, 2)); assertFalse(c.apart(0, 0))
    }

    // ---------------------------------------------------------------- cascades, what rules 2 and 3 read

    /** An anchor at the origin, then [n] contacts up the y axis, [e] apart, alternating walls [b] and [a]. */
    private fun alternating(a: SegmentIndex.Walls, b: SegmentIndex.Walls, n: Int): History {
        val h = History()
        T.contact(h, 0.0, 0.0, 0.0, -1.0, a)
        for (i in 1..n) T.contact(h, 0.0, i * e, 0.0, -1.0, if (i % 2 == 1) b else a)
        return h
    }

    /** A further contact on [walls], [e] above the newest. */
    private fun History.oneMore(walls: SegmentIndex.Walls) = T.contact(this, 0.0, latest.y + e, 0.0, -1.0, walls)

    @Test fun `a cascade is the three newest real contacts, each within the limit of the one before`() {
        val two = alternating(up, right, 3)                                    // newest first: right, up, right
        assertEquals(History.TWO_WALLS, two.cascade(TINY))
        assertEquals(History.TWO_WALLS, two.cascade(SMALL))
        val one = alternating(up, up, 3)                                       // up, up, up
        assertEquals(History.ONE_WALL, one.cascade(SMALL))
        assertEquals(History.ONE_WALL, one.cascade(TINY))                       // tiny displacements are small as well
    }

    @Test fun `the cascade is a window of three, a second wall further back does not count`() {
        val h = alternating(up, right, 4)                                      // newest first: up, right, up, right
        assertEquals(History.TWO_WALLS, h.cascade(TINY))
        h.oneMore(right)                                                       // right, up, right, up, right
        assertEquals(History.TWO_WALLS, h.cascade(TINY))
        h.oneMore(right)                                                       // right, right, up, right, up
        assertEquals(History.TWO_WALLS, h.cascade(TINY))
        h.oneMore(right)                                                       // right, right, right, up, up, right: one wall, though all are within the limit
        assertEquals(History.ONE_WALL, h.cascade(TINY))
        assertEquals(8, h.count)
    }

    @Test fun `an anchor on another wall does not make the three a corner`() {
        val h = History()
        T.contact(h, 0.0, 0.0, 0.0, -1.0, right)                               // the contact before: wall B
        T.contact(h, 0.0, e, 0.0, -1.0, up)                                    // then three on wall A
        T.contact(h, 0.0, 2 * e, 0.0, -1.0, up)
        T.contact(h, 0.0, 3 * e, 0.0, -1.0, up)
        assertEquals(History.ONE_WALL, h.cascade(SMALL))
    }

    @Test fun `false contacts are not part of a cascade`() {
        val h = History()
        T.contact(h, 0.0, 0.0, 0.0, -1.0, up)                                  // the anchor
        T.contact(h, 0.0, e, 0.0, -1.0, right)
        T.contact(h, 0.0, 2 * e, 0.0, -1.0, up, real = false)                   // skipped
        T.contact(h, 0.0, 3 * e, 0.0, -1.0, up)                                // 2e from the right one before the graze
        assertEquals("two real contacts only", History.NONE, h.cascade(TINY))
        T.contact(h, 0.0, 4 * e, 0.0, -1.0, right)                             // right, up, [false], right: three real ones
        assertEquals(History.TWO_WALLS, h.cascade(TINY))
        assertEquals("but not under a limit of e", History.NONE, h.cascade(e))
    }

    @Test fun `a contact that touched no wall is no cascade`() {
        val h = alternating(up, up, 3)                                         // a run of three on the floor
        T.contact(h, 0.0, 4 * e, 0.0, -1.0, T.walls())                         // then a contact the index found no wall for, at the same spot
        assertEquals("no wall, nothing to judge", History.NONE, h.cascade(SMALL))
        assertEquals(History.NONE, h.cascade(TINY))
        assertFalse(CornerCascade.claims(h)); assertFalse(WallCascade.claims(h))
    }

    @Test fun `free travel ends the cascade and fewer than three is none`() {
        val h = alternating(up, up, 2)
        assertEquals(History.NONE, h.cascade(SMALL))
        h.oneMore(up)
        assertEquals(History.ONE_WALL, h.cascade(SMALL))
        T.contact(h, 0.0, 0.5, 0.0, -1.0, up)                                  // 0.5 px away: the statistics start over
        assertEquals(History.NONE, h.cascade(SMALL))
        assertEquals(History.NONE, History().cascade(SMALL))
        assertEquals("the displacements are 1e-12, over a limit of 1e-13", History.NONE, alternating(up, up, 3).cascade(1e-13))
    }

    @Test fun `displacements either side of the limit`() {
        val over = History()                                                   // 2e-9 apart: over TINY, under SMALL
        for (y in doubleArrayOf(8e-9, 6e-9, 4e-9, 2e-9)) T.contact(over, 0.0, y, 0.0, -1.0, up)
        assertEquals(History.NONE, over.cascade(TINY))
        assertEquals(History.ONE_WALL, over.cascade(SMALL))
        val under = History()                                                  // 5e-10 apart
        for (y in doubleArrayOf(2e-9, 1.5e-9, 1e-9, 0.5e-9)) T.contact(under, 0.0, y, 0.0, -1.0, up)
        assertEquals(History.ONE_WALL, under.cascade(TINY))
    }

    @Test fun `the other wall of a cascade is found newest first`() {
        val two = alternating(up, right, 3)                                    // newest first: right, up, right
        val other = two.cascadeWallApartFrom(two.latest.walls[0], TINY)!!
        assertEquals(0.0, other.nx, 1e-12); assertEquals(1.0, other.ny, 1e-12)  // up
        val one = alternating(up, up, 3)
        assertNull(one.cascadeWallApartFrom(one.latest.walls[0], TINY))
        assertNull(one.cascadeWallApartFrom(one.latest.walls[0], 0.0))          // no cascade under that limit
        val both = History()                                                   // the newest contact touches both walls itself
        T.contact(both, 0.0, 0.0, 0.0, -1.0, up)
        T.contact(both, 0.0, e, 0.0, -1.0, right)
        T.contact(both, 0.0, 2 * e, 0.0, -1.0, up)
        T.contact(both, 0.0, 3 * e, 0.0, -1.0, T.walls(0.0, 90.0))
        assertEquals(1, both.cascadeWallApartFrom(both.latest.walls[0], TINY)!!.seg)
        assertEquals(0, both.cascadeWallApartFrom(both.latest.walls[1], TINY)!!.seg)
    }
}

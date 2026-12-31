package io.github.musenwill.pedesis.core

/** What a rule may do to the ball; implemented by the physics. */
interface Body {
    /** A mirror reflection off [wall] (7.3, step 6). */
    fun bounce(wall: SegmentIndex.Wall)

    /**
     * Rules 1 and 2: mirror reflections off [a], then [b], then [a], ... until the velocity leaves
     * both walls. Returns how many that took, or 0 if it never does within the cap; the velocity
     * changes only on success.
     */
    fun unstack(a: SegmentIndex.Wall, b: SegmentIndex.Wall): Int

    /** Rule 3: slide along the offset curve of [wall], exactly r from the ink edge. */
    fun slideAlong(wall: SegmentIndex.Wall)

    /** Rule 4: slide along the centre line of the channel between [a] and [b]. */
    fun slideBetween(a: SegmentIndex.Wall, b: SegmentIndex.Wall)

    /** A false contact (7.3, step 5): the ball keeps its direction, and [touched] are left out for the rest of the leg. */
    fun giveWay(touched: SegmentIndex.Walls)
}

/**
 * One way of dealing with a contact (promote.md 7.5). The rules are asked in a fixed order, and
 * at each contact the first whose [claims] holds is asked to [resolve] it. A rule reads as much
 * of the [History] as it needs: the geometric rules the newest contact only, the cascade rules the
 * three newest real ones. A new situation is a new [Rule], put where it belongs in the order.
 */
abstract class Rule(val number: Int) {
    /** Whether this rule takes the newest contact. Reads the history and changes nothing. */
    abstract fun claims(h: History): Boolean

    /**
     * Acts on the ball through [body] and describes what was done in [out]. False when the rule
     * cannot after all; the next rule is asked then.
     */
    abstract fun resolve(h: History, body: Body, out: Collision): Boolean
}

/** The rules in the order promote.md 7.5 asks them: 4, 1, 2, 3, then the plain reflection. */
fun defaultRules(): List<Rule> = listOf(Channel, Corner, CornerCascade, WallCascade, Mirror)

private infix fun SegmentIndex.Wall.antiParallel(o: SegmentIndex.Wall): Boolean = nx * o.nx + ny * o.ny < COS_CHANNEL

private fun Collision.describe(kind: Int, rule: Int, bounces: Int, wall: SegmentIndex.Wall) {
    this.kind = kind; this.rule = rule; this.bounces = bounces; nx = wall.nx; ny = wall.ny
}

/** 4. Wedged in a channel exactly 2r wide: two walls touched at once, their normals anti-parallel. Travel along it. */
object Channel : Rule(4) {
    override fun claims(h: History): Boolean = h.latest.walls.firstOfChannel() >= 0

    override fun resolve(h: History, body: Body, out: Collision): Boolean {
        val w = h.latest.walls
        val i = w.firstOfChannel()
        if (i < 0) return false
        val j = w.antiParallelAfter(i)
        body.slideBetween(w[i], w[j])
        out.describe(Collision.SLIDE, number, 1, w[i])
        return true
    }
}

/** The first wall that has an anti-parallel partner among the walls after it; -1 when none has. */
private fun SegmentIndex.Walls.firstOfChannel(): Int {
    for (i in 0 until count) if (antiParallelAfter(i) >= 0) return i
    return -1
}

/** The first wall after [i] whose normal is anti-parallel to the normal of walls[i]; -1 when there is none. */
private fun SegmentIndex.Walls.antiParallelAfter(i: Int): Int {
    for (j in i + 1 until count) if (this[i] antiParallel this[j]) return j
    return -1
}

/** 1. A corner met head-on: two walls touched at once, both headed into. Leave both at once by the alternating reflections. */
object Corner : Rule(1) {
    override fun claims(h: History): Boolean {
        val first = h.latest.mostHeaded()
        return first >= 0 && h.latest.mostHeaded(first) >= 0
    }

    override fun resolve(h: History, body: Body, out: Collision): Boolean {
        val c = h.latest
        val first = c.mostHeaded()
        if (first < 0) return false
        val second = c.mostHeaded(first)
        if (second < 0) return false
        val k = body.unstack(c.walls[first], c.walls[second])
        if (k == 0) return false
        out.describe(Collision.UNSTACK, number, k, c.walls[first])
        return true
    }
}

/** 2. A corner the intersection did not resolve: the three newest real contacts within 1e-9 px, on two walls. */
object CornerCascade : Rule(2) {
    override fun claims(h: History): Boolean = h.cascade(TINY) == History.TWO_WALLS

    override fun resolve(h: History, body: Body, out: Collision): Boolean {
        val on = h.latest.walls[0]                            // the wall this contact is on
        val other = h.cascadeWallApartFrom(on, TINY) ?: return false
        val k = body.unstack(on, other)
        if (k == 0) return false
        out.describe(Collision.UNSTACK, number, k, on)
        return true
    }
}

/** 3. A degenerate cascade along one wall: the three newest real contacts within 0.02 px, all on it. Slide along it. */
object WallCascade : Rule(3) {
    override fun claims(h: History): Boolean = h.cascade(SMALL) == History.ONE_WALL

    override fun resolve(h: History, body: Body, out: Collision): Boolean {
        val on = h.latest.walls[0]
        body.slideAlong(on)
        out.describe(Collision.SLIDE, number, 1, on)
        return true
    }
}

/** 5. A plain mirror reflection off the wall headed into most; asked when no other rule claims the contact. */
object Mirror : Rule(0) {
    override fun claims(h: History): Boolean = h.latest.mostHeaded() >= 0

    override fun resolve(h: History, body: Body, out: Collision): Boolean {
        val w = h.latest.mostHeaded()
        if (w < 0) return false
        body.bounce(h.latest.walls[w])
        out.describe(Collision.REFLECT, number, 1, h.latest.walls[w])
        return true
    }
}

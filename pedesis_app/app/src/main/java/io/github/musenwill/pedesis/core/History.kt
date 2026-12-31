package io.github.musenwill.pedesis.core

import kotlin.math.hypot

// How contacts are classified (promote.md 7.5). Shared by the history and the rules.
/** Two walls whose normals enclose less than 10 degrees are one wall. */
internal const val COS_SAME = 0.984807753012208          // cos 10 degrees
/** Two walls whose normals enclose more than 178 degrees form a channel (rule 4). */
internal const val COS_CHANNEL = -0.999390827019096      // cos 178 degrees
/** A wall is headed into only when v.n is more negative than this, in units of v0. */
internal const val HEADING_EPS = 1e-12
/** Contacts closer than this are the same point, px (rule 2). */
internal const val TINY = 1e-9
/** Contacts closer than this belong to one cascade, px (rule 3). */
internal const val SMALL = 0.02

/**
 * One contact of the ball with the ink, kept for the rules to read: where and when it happened,
 * the direction of arrival, the walls touched with their normals, how far it was from the contact
 * before, and what the rule that took it did. A contact nothing was headed into is kept too, with
 * [real] false: it is not a collision and no cascade counts it, but a trace of a sub-step would
 * be incomplete without it.
 */
class Contact {
    /** Where the ball touched. A slide start then moves the ball onto the offset curve by at most a contact tolerance; the event reports that later point. */
    var x = 0.0; var y = 0.0
    var time = 0.0                           // seconds into the frame, as the collision event reports
    var ivx = 0.0; var ivy = 0.0             // velocity on arrival
    var ovx = 0.0; var ovy = 0.0             // velocity after the rule acted; the arrival velocity for a false contact
    /** Distance to the real contact before, px; infinite for the first. */
    var disp = Double.POSITIVE_INFINITY
    /** The walls touched here, those within 10 degrees of each other merged into one; `walls[0]` is the one deepest in the ball. */
    val walls = SegmentIndex.Walls(History.MAX_WALLS)
    /** False until a rule takes the contact, and for good when nothing was headed into: not a collision, no cascade counts it. */
    var real = false
    var kind = Collision.REFLECT             // for a real contact, what was done
    /** The rule that acted: 0 for a plain reflection. */
    var rule = 0
    var bounces = 0

    /** The wall the arrival velocity heads into most, apart from walls[not]; -1 when none is headed into. */
    fun mostHeaded(not: Int = -1): Int {
        var best = -1
        var bestVn = -HEADING_EPS
        for (i in 0 until walls.count) {
            if (i == not) continue
            val w = walls[i]
            val vn = ivx * w.nx + ivy * w.ny
            if (vn < bestVn) { bestVn = vn; best = i }
        }
        return best
    }

    /** Whether walls i and j are different walls: normals 10 degrees apart or more. */
    fun apart(i: Int, j: Int): Boolean {
        val a = walls[i]; val b = walls[j]
        return a.nx * b.nx + a.ny * b.ny <= COS_SAME
    }

    override fun toString(): String = buildString {
        append("(%.3f, %.3f)".format(x, y))
        append("  in (%.3f, %.3f)".format(ivx, ivy))
        if (real) append("  $kind rule $rule bounces $bounces out (%.3f, %.3f)".format(ovx, ovy)) else append("  false")
        append("  disp %.3g".format(disp))
        for (i in 0 until walls.count) append("  n(%.3f, %.3f)".format(walls[i].nx, walls[i].ny))
    }
}

/**
 * The last [capacity] contacts, newest first. Every collision rule is judged on this array and
 * nothing else, each reading as far back as it needs: the geometric rules the newest record only,
 * the cascade rules the three newest real ones. The capacity is for the trace, not for the rules:
 * when a sub-step fails there is nothing else to go on. Preallocated; adding a contact allocates nothing.
 */
class History(val capacity: Int = CAPACITY) {
    init { require(capacity > 0) { "capacity must be positive: $capacity" } }

    private val records = Array(capacity) { Contact() }
    private var head = -1                    // slot of the newest record

    /** Contacts kept so far, at most [capacity]. */
    var count = 0
        private set

    /** The [back]-th newest contact, [0] the newest. */
    operator fun get(back: Int): Contact {
        require(back in 0 until count) { "no contact $back back: $count kept" }
        val i = head - back
        return records[if (i < 0) i + capacity else i]
    }

    val latest: Contact get() = this[0]

    /**
     * Adds the contact at (x, y), reached at [time] with velocity (vx, vy) and touching the first
     * [n] of [touched]. Walls within 10 degrees of one already kept are the same wall; the one
     * deepest in the ball comes first. The record stays unresolved until the physics settles it.
     */
    fun push(x: Double, y: Double, time: Double, vx: Double, vy: Double, touched: SegmentIndex.Walls, n: Int): Contact {
        val before = previousReal()
        head = if (head + 1 == capacity) 0 else head + 1
        if (count < capacity) count++
        val c = records[head]
        c.x = x; c.y = y; c.time = time
        c.ivx = vx; c.ivy = vy; c.ovx = vx; c.ovy = vy
        c.disp = if (before == null) Double.POSITIVE_INFINITY else hypot(x - before.x, y - before.y)
        c.real = false; c.kind = Collision.REFLECT; c.rule = 0; c.bounces = 0
        val w = c.walls
        w.count = 0
        for (i in 0 until n) {
            val t = touched[i]
            var same = false
            for (j in 0 until w.count) if (t.nx * w[j].nx + t.ny * w[j].ny > COS_SAME) { same = true; break }
            if (!same) {
                if (w.count == w.list.size) break
                w.list[w.count++].set(t)
            }
        }
        var deep = 0
        for (j in 1 until w.count) if (w[j].d < w[deep].d) deep = j
        val first = w.list[0]; w.list[0] = w.list[deep]; w.list[deep] = first
        return c
    }

    private fun previousReal(): Contact? {
        for (back in 0 until count) if (this[back].real) return this[back]
        return null
    }

    // ---------------------------------------------------------------- cascades, what rules 2 and 3 read

    /**
     * The cascade under way at the newest contact (promote.md 7.5, rules 2 and 3): the three newest
     * real contacts, each less than [limit] from the one before. [NONE] when there is no such run;
     * otherwise whether the walls they touch are all one wall or two. The contact before the three
     * plays no part.
     */
    fun cascade(limit: Double): Int {
        if (count == 0) return NONE
        val newest = latest
        // A contact the index found no wall for has nothing to judge; its wall slots still hold an older record's.
        if (newest.walls.count == 0 || !(newest.disp < limit)) return NONE
        val first = newest.walls[0]
        var walls = ONE_WALL
        val run = walkCascade(limit) { c ->
            for (i in 0 until c.walls.count) if (apart(c.walls[i], first)) walls = TWO_WALLS
            false
        }
        return if (run == CASCADE) walls else NONE
    }

    /** A wall of that cascade other than [w], looked for in the newest contact first; null when the cascade is all one wall or there is none. */
    fun cascadeWallApartFrom(w: SegmentIndex.Wall, limit: Double): SegmentIndex.Wall? {
        var wall: SegmentIndex.Wall? = null
        walkCascade(limit) { c ->
            var found = false
            for (i in 0 until c.walls.count) if (apart(c.walls[i], w)) { wall = c.walls[i]; found = true; break }
            found
        }
        return wall
    }

    /**
     * Visits the cascade from the newest contact back: the contact being judged, then the real
     * contacts before it, while each is less than [limit] from the one before. Stops when [visit]
     * returns true. Returns how many were visited, at most [CASCADE].
     */
    private inline fun walkCascade(limit: Double, visit: (Contact) -> Boolean): Int {
        var real = 0
        for (back in 0 until count) {
            val c = this[back]
            if (back > 0 && !c.real) continue             // false contacts are not collisions
            if (!(c.disp < limit)) return real            // free travel before: the statistics start over
            real++
            if (visit(c) || real == CASCADE) return real
        }
        return real
    }

    /** The contacts, newest first, one per line. */
    override fun toString(): String = (0 until count).joinToString("\n") { "$it back: ${this[it]}" }

    companion object {
        const val CAPACITY = 256
        /** Walls a single contact can touch. The physics asks the index for exactly this many, so none is left out. */
        const val MAX_WALLS = 16
        /** How many consecutive contacts make a cascade (promote.md 7.5, rules 2 and 3). */
        const val CASCADE = 3
        const val NONE = 0
        const val ONE_WALL = 1
        const val TWO_WALLS = 2
    }
}

private fun apart(a: SegmentIndex.Wall, b: SegmentIndex.Wall): Boolean = a.nx * b.nx + a.ny * b.ny <= COS_SAME

package io.github.musenwill.pedesis.core

import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.min

/**
 * One collision event (promote.md 7.5 "事件"). The physics hands out one reused object; copy it to keep it.
 * [bounces] is the number of mirror reflections folded into the event: 1 for a plain reflection,
 * several for an analytic unstack.
 */
class Collision {
    var timeOffset = 0.0
    /** Contact point. */
    var x = 0.0; var y = 0.0
    /** Normal of the wall dealt with, from the wall towards the ball. */
    var nx = 0.0; var ny = 0.0
    var kind = REFLECT
    /** 0 for a plain reflection, otherwise the rule of promote.md 7.5 that acted. */
    var rule = 0
    var bounces = 1

    fun copy(): Collision = Collision().also { c ->
        c.timeOffset = timeOffset; c.x = x; c.y = y; c.nx = nx; c.ny = ny; c.kind = kind; c.rule = rule; c.bounces = bounces
    }

    companion object {
        const val REFLECT = 0
        const val UNSTACK = 1
        const val SLIDE = 2
    }
}

/**
 * The ball: a disc of radius r moving at constant speed inside one region, reflected like
 * light off the ink edge (promote.md 7). Geometry comes from [SegmentIndex] in double precision:
 * every contact is the exact entry of a ray into a wall's capsule, so the contact point, the
 * normal and the reflected velocity match the closed-form values to ~1e-15.
 *
 * Time advances in fixed sub-steps of r/4 each; a frame only decides how many sub-steps run.
 * Inside a sub-step (7.3) the ball walks from contact to contact. Each contact is added to the
 * [history], the last 256 contacts newest first, and judged by the [rules] of 7.5 in their fixed
 * order: a channel exactly 2r wide (rule 4), a corner (rules 1 and 2, resolved analytically at
 * once), a degenerate cascade along one wall (rule 3, sliding), and otherwise a plain mirror
 * reflection. The rules decide; this class does the geometry they ask for through [Body].
 * Sliding survives sub-steps.
 */
class Physics(stroke: Polyline, val params: Params, spawnX: Double, spawnY: Double, direction: Double,
              /** Asked in this order at every contact. */
              val rules: List<Rule> = defaultRules(),
              /** The index over the stroke, when several balls share one; otherwise built here. Queries are not re-entrant, so balls on one index advance one after another. */
              shared: SegmentIndex? = null) : Body {
    private val index = shared ?: SegmentIndex(stroke, 32.0)
    private val halfW = params.lineHalfWidth
    private val r = params.ballRadius
    private val v0 = params.speed
    /** The walls of the region, as the ball sees them: the centreline inflated by this. */
    private val R = r + halfW

    var x = spawnX; private set
    var y = spawnY; private set
    var vx = v0 * Math.cos(direction)
    var vy = v0 * Math.sin(direction)

    /** Collision events so far. */
    var collisions = 0; private set
    /** How often the defensive fallback fired; must stay 0. */
    var fallbacks = 0; private set
    var subSteps = 0; private set
    /** ruleHits[i - 1]: how often the rule numbered i acted. */
    val ruleHits = IntArray(rules.maxOfOrNull { it.number } ?: 0)
    /** The last contacts, newest first: all that the rules are judged on. */
    val history = History()
    /** The most contacts, turns and slide steps any one sub-step has needed so far. */
    var busiestStep = 0; private set

    val subStepDistance = r / 4
    val subStepTime = subStepDistance / v0

    private var carry = 0.0
    private var remaining = 0.0
    private val event = Collision()
    private val hit = SegmentIndex.RayHit()
    private val walls = SegmentIndex.Walls(History.MAX_WALLS)
    private val dir = DoubleArray(2)
    private val near = DoubleArray(2)

    // Walls written off as false contacts on the current leg.
    private val skip = IntArray(64)
    private var skipCount = 0

    // The sliding state of rules 3 and 4; kept across sub-steps.
    private var sliding = false
    private var slideSeg = -1                                     // the wall slid along, or -1 for a channel
    private var slideWallNx = 0.0; private var slideWallNy = 0.0   // its normal where the slide is
    private var slideDx = 0.0; private var slideDy = 0.0           // direction of travel along it

    /** Distance from the ball centre to the ink edge. */
    fun clearance(): Double = index.distance(x, y) - halfW

    /**
     * Advances by dt seconds (capped at [MAX_FRAME_DT] so a stalled frame never teleports the ball).
     * Every collision is reported through [onCollision] with its time offset inside this frame.
     * Returns the number of collision events.
     */
    fun advance(dt: Double, onCollision: ((Collision) -> Unit)? = null): Int {
        carry += min(dt, MAX_FRAME_DT)
        var n = 0
        var k = 0
        while (carry >= subStepTime) {
            n += step(subStepTime * k, onCollision)
            carry -= subStepTime
            k++
        }
        return n
    }

    /** One sub-step; returns the number of collision events in it. */
    fun step(onCollision: ((Collision) -> Unit)? = null): Int = step(0.0, onCollision)

    private fun step(timeOffset: Double, onCollision: ((Collision) -> Unit)?): Int {
        remaining = subStepDistance
        var n = 0
        var budget = MAX_STEPS
        var work = 0
        subSteps++
        while (remaining > LENGTH_EPS) {
            if (budget-- <= 0) { fallback(); break }
            work++
            if (sliding) {
                when (slideStep()) {
                    SLIDE_FREE -> break                                   // the rest of the sub-step is clear
                    SLIDE_TURN -> continue                                // the wall bent; follow it
                    SLIDE_WALL_END -> { sliding = false; continue }       // the wall ran out: normal flying from here
                    else -> { sliding = false; n += judge(timeOffset, onCollision); continue }   // another wall
                }
            }
            if (!approach()) break                                        // reached the end of the sub-step freely
            n += judge(timeOffset, onCollision)
        }
        if (work > busiestStep) busiestStep = work
        return n
    }

    // ---------------------------------------------------------------- 7.3, steps 1 and 2

    /**
     * Walks up to the first contact along the velocity. False when the rest of the sub-step
     * is clear (the ball is moved to its end). Otherwise the ball stands on the contact point.
     */
    private fun approach(): Boolean {
        val ux = vx / v0; val uy = vy / v0
        if (!index.raycast(x, y, ux, uy, remaining, R, skip, skipCount, hit)) {
            val ex = x + ux * remaining; val ey = y + uy * remaining
            if (index.distance(ex, ey) - halfW >= r - TOUCH) { x = ex; y = ey; remaining = 0.0; return false }
            // No entry found, yet the end is inside a wall: the ray starts on a wall it heads into,
            // or the quadratic degenerated. Fall back to bisection.
            hit.t = bisect(ux, uy)
            hit.seg = -1
        }
        x += ux * hit.t; y += uy * hit.t
        remaining -= hit.t
        return true
    }

    /** First point along the leg that is more than TOUCH inside a wall; returns the last point before it. */
    private fun bisect(ux: Double, uy: Double): Double {
        var lo = 0.0; var hi = remaining
        while (hi - lo > CONTACT_TOL) {
            val mid = 0.5 * (lo + hi)
            val inside = index.distance(x + ux * mid, y + uy * mid) - halfW < r - TOUCH
            if (inside) hi = mid else lo = mid
        }
        return lo
    }

    // ---------------------------------------------------------------- 7.5, the order of judgement

    /** Judges the contact the ball stands on and acts. Returns the number of events. */
    private fun judge(timeOffset: Double, onCollision: ((Collision) -> Unit)?): Int {
        val nw = index.within(x, y, R + TANGENT_TOL, walls)
        val c = history.push(x, y, timeOffset + (subStepDistance - remaining) / v0, vx, vy, walls, nw)
        for (rule in rules) {
            if (!rule.claims(history)) continue
            if (rule.resolve(history, this, event)) {
                settle(c, onCollision)
                return 1
            }
        }
        // Nothing is headed into (7.3, step 5): a false contact. Not a collision: carry on past these walls.
        giveWay(c.walls)
        return 0
    }

    /** A rule has acted: count the collision, complete the record and report it. */
    private fun settle(c: Contact, onCollision: ((Collision) -> Unit)?) {
        collisions++
        if (event.rule in 1..ruleHits.size) ruleHits[event.rule - 1]++
        event.timeOffset = c.time; event.x = x; event.y = y
        c.real = true; c.kind = event.kind; c.rule = event.rule; c.bounces = event.bounces
        c.ovx = vx; c.ovy = vy
        onCollision?.invoke(event)
    }

    // ---------------------------------------------------------------- the actions, for the rules to ask for

    override fun bounce(wall: SegmentIndex.Wall) {
        val vn = vx * wall.nx + vy * wall.ny
        vx -= 2.0 * vn * wall.nx
        vy -= 2.0 * vn * wall.ny
        renormalize()
        skipCount = 0
    }

    override fun unstack(a: SegmentIndex.Wall, b: SegmentIndex.Wall): Int {
        val alpha = Math.acos(-(a.nx * b.nx + a.ny * b.ny))     // the concave angle between the walls
        if (!(alpha > 0.0) || alpha >= PI) return 0
        val cap = ceil(PI / alpha).toInt() + 1
        var ux = vx; var uy = vy
        var ax = a.nx; var ay = a.ny
        var bx = b.nx; var by = b.ny
        for (k in 1..cap) {
            val d = ux * ax + uy * ay
            ux -= 2.0 * d * ax; uy -= 2.0 * d * ay
            if (ux * a.nx + uy * a.ny >= 0.0 && ux * b.nx + uy * b.ny >= 0.0) {
                vx = ux; vy = uy
                renormalize()
                skipCount = 0
                return k
            }
            val tx = ax; ax = bx; bx = tx
            val ty = ay; ay = by; by = ty
        }
        return 0
    }

    override fun slideBetween(a: SegmentIndex.Wall, b: SegmentIndex.Wall) {
        var dx = -a.ny; var dy = a.nx
        if (vx * dx + vy * dy < 0.0) { dx = -dx; dy = -dy }
        vx = v0 * dx; vy = v0 * dy
        val centre = (b.d - a.d) / 2.0                   // at most a contact tolerance: exactly between the walls
        x += a.nx * centre; y += a.ny * centre
        sliding = true
        slideSeg = -1
        slideDx = dx; slideDy = dy
        skipCount = 0
    }

    override fun slideAlong(wall: SegmentIndex.Wall) {
        val onto = R - wall.d                            // at most a contact tolerance: exactly on the offset curve
        x += wall.nx * onto; y += wall.ny * onto
        index.direction(wall.seg, dir)
        val sign = if (vx * dir[0] + vy * dir[1] >= 0.0) 1.0 else -1.0
        slideSeg = wall.seg
        slideWallNx = wall.nx; slideWallNy = wall.ny
        slideDx = sign * dir[0]; slideDy = sign * dir[1]
        vx = v0 * slideDx; vy = v0 * slideDy
        sliding = true
        skipCount = 0
    }

    override fun giveWay(touched: SegmentIndex.Walls) {
        if (touched.count == 0) {
            skipHit()                             // the index found no wall: drop the segment the ray cast hit
        } else {
            for (i in 0 until touched.count) skipWall(touched[i].seg)
        }
    }

    // ---------------------------------------------------------------- sliding: the four checks of rule 3

    private companion object {
        const val SLIDE_FREE = 0
        const val SLIDE_TURN = 1
        const val SLIDE_WALL_END = 2
        const val SLIDE_CONTACT = 3

        const val MAX_FRAME_DT = 0.05
        /** Successive reflections or slide steps allowed in one sub-step (promote.md 7.5). */
        const val MAX_STEPS = 4096
        /** Penetration below this still counts as touching, px. */
        const val TOUCH = 1e-9
        /** Resolution of the bisection fallback, px. */
        const val CONTACT_TOL = 1e-9
        /** A wall this much farther than R still counts as touched at a contact point. */
        const val TANGENT_TOL = 1e-8
        const val LENGTH_EPS = 1e-12
        /** Clearance restored by the fallback, px. */
        const val FALLBACK_EPS = 0.5
    }

    /**
     * One slide step: follow the tangent until the sub-step ends, the wall bends (follow it),
     * the wall runs out (leave it) or another wall is met (judge that contact like any other).
     * The offset curve guarantees the wall slid along stays exactly r away, so anything the
     * ray meets besides it is another wall.
     */
    private fun slideStep(): Int {
        val found = index.raycast(x, y, slideDx, slideDy, remaining, R, skip, skipCount, hit)
        if (!found) {
            x += slideDx * remaining; y += slideDy * remaining
            remaining = 0.0
            return SLIDE_FREE
        }
        x += slideDx * hit.t; y += slideDy * hit.t
        remaining -= hit.t
        val nw = index.within(x, y, R + TANGENT_TOL, walls)
        if (nw == 0) return SLIDE_FREE
        // Everything but the wall slid along; at a kink both sides of it are exactly R away, so there can be one.
        var other: SegmentIndex.Wall? = null
        var others = 0
        for (i in 0 until nw) if (slideSeg < 0 || walls[i].seg != slideSeg) { other = walls[i]; others++ }
        if (others == 0) return SLIDE_WALL_END
        // The wall bent by less than 10 degrees and nothing else is near: turn with it; not a collision.
        val w = other!!
        if (slideSeg >= 0 && others == 1 && w.interior && index.shareVertex(w.seg, slideSeg) &&
            w.nx * slideWallNx + w.ny * slideWallNy > COS_SAME) {
            index.direction(w.seg, dir)
            val sign = if (dir[0] * slideDx + dir[1] * slideDy >= 0.0) 1.0 else -1.0
            slideSeg = w.seg
            slideWallNx = w.nx; slideWallNy = w.ny
            slideDx = sign * dir[0]; slideDy = sign * dir[1]
            vx = v0 * slideDx; vy = v0 * slideDy
            return SLIDE_TURN
        }
        return SLIDE_CONTACT
    }

    // ---------------------------------------------------------------- housekeeping

    private fun renormalize() {
        val s = v0 / hypot(vx, vy)
        vx *= s; vy *= s
    }

    private fun skipWall(seg: Int) {
        if (seg >= 0 && skipCount < skip.size) skip[skipCount++] = seg
    }

    private fun skipHit() { if (hit.seg >= 0) skipWall(hit.seg) }

    /** The true fallback (7.5): a sub-step could not be finished. Back the ball out along the nearest wall's normal and carry on. */
    private fun fallback() {
        index.nearest(x, y, near)
        val ex = x - near[0]; val ey = y - near[1]
        val len = hypot(ex, ey)
        val push = r + FALLBACK_EPS - (len - halfW)
        if (push > 0.0 && len > 0.0) { x += ex / len * push; y += ey / len * push }
        sliding = false
        skipCount = 0
        fallbacks++
    }
}

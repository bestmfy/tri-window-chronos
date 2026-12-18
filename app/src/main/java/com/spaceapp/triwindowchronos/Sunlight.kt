package com.spaceapp.triwindowchronos

import com.spaceapp.triwindowchronos.Era.*
import com.spaceapp.triwindowchronos.Piece.*

data class Point(val x: Int, val y: Int)
data class Ray(val path: List<Point>, val lit: Boolean, val heating: Boolean, val stopped: Boolean)

/** The renderer reads these very segments. A ledge is an edge between sockets, not an invalid combination. */
object Sunlight {
    data class Lens(val source: Point, val exit: Point, val heater: Point? = null, val ledge: Point? = null)
    private val first = Lens(Point(1, -1), Point(3, 1))
    private val second = Lens(Point(-1, 0), Point(3, 2), ledge = Point(1, 1))
    private val last = Lens(Point(1, -1), Point(0, 3), Point(3, 0), Point(1, 0))
    private val tower = Lens(Point(2, -1), Point(1, 3), Point(0, 3), Point(2, 1))

    // The elevator brings a lantern to the upper landing and shutters the sun above it.
    private val beacon = Lens(Point(3, 2), Point(-1, 0), ledge = Point(0, 0))

    fun lens(w: RelayWorld, day: Era) = when {
        w.finale && w.robotEra == FUTURE -> beacon
        w.finale -> tower
        day == PAST -> first
        day == PRESENT -> second
        else -> last
    }

    fun trace(w: RelayWorld, day: Era): Ray = trace(lens(w, day), w[day], w.thawed)

    fun trace(lens: Lens, room: Room, thawed: Boolean): Ray {
        val path = mutableListOf(lens.source)
        var p = lens.source
        var dx = when (p.x) { -1 -> 1; 3 -> -1; else -> 0 }
        var dy = if (dx == 0) 1 else 0
        // At most four incident directions per socket. Limit even a malformed closed loop.
        repeat(37) {
            val q = Point(p.x + dx, p.y + dy)
            if (dy != 0 && lens.ledge == Point(p.x, minOf(p.y, q.y)) && (lens != last || !thawed)) {
                path.add(q)
                return Ray(path, false, false, true)
            }
            path.add(q)
            if (q.x !in 0..2 || q.y !in 0..2) {
                val iced = lens.heater != null && !thawed
                return Ray(path, q == lens.exit && !iced, q == lens.heater && iced, false)
            }
            val n = q.x + q.y * 3
            val mirror = when (n) {
                room.brass.site.socket -> room.brass
                room.glass.site.socket -> room.glass
                else -> null
            }
            if (mirror != null) {
                val sign = if (mirror.slash) -1 else 1
                val oldX = dx
                dx = sign * dy
                dy = sign * oldX
            }
            p = q
        }
        return Ray(path, false, false, true)
    }

    fun mate(id: Piece) = if (id == BRASS) GLASS else BRASS

    /** Pick up and remount. A displaced mirror trades holes, never identities or angles. */
    fun mount(r: Room, id: Piece, slot: Site, carried: Item? = null): Room? {
        val other = mate(id)
        val old = r.get(id)
        val moving = carried ?: old.takeIf { it.exists } ?: return null
        if (slot == Site.SPIN) return r.with(id, moving.copy(form = if (moving.slash) Form.BACKSLASH else Form.SLASH))
        val hit = r.get(other)
        val clear = if (hit.site == slot) {
            // A mirror returning from its stand cannot trade an unoccupied socket.
            if (old.site.socket < 0) return null
            r.with(other, hit.copy(site = old.site))
        } else r
        return clear.with(id, moving.copy(site = slot))
    }

    /**
     * Only solve the current physical 3x3 rack, never search the product of three histories.
     * The thawed state is a one-way catch. Favor short repairs that preserve already useful turns.
     */
    fun next(w: RelayWorld, day: Era): RelayCommand {
        val start = w[day]
        val held = w.vault
        if (held?.id?.mirror == true) {
            val home = if (!w.item(held.id, day).exists) day else held.sourceEra
            val room = w[home]
            val hole = Site.sockets.first { room.brass.site != it && room.glass.site != it }
            return RelayCommand(home, held.id, hole, true)
        }
        val lens = lens(w, day)
        val mirrors = listOf(BRASS, GLASS)
        val need = if (lens == first) 1 else 2
        if (mirrors.count { start.get(it).exists } < need) {
            for (m in mirrors) if (!start.get(m).exists) {
                val source = Era.entries.firstOrNull { w.item(m, it).exists } ?: continue
                return RelayCommand(source, m, Site.VAULT)
            }
        }
        val queue = ArrayDeque<Pair<Room, RelayCommand?>>()
        queue.add(start to null)
        val seen = mutableSetOf(start)
        while (queue.isNotEmpty()) {
            val (r, firstMove) = queue.removeFirst()
            for (id in mirrors) {
                if (!r.get(id).exists) continue
                for (slot in turns) {
                    // A pinch on the tray picks a mirror up. The same pinch in a
                    // socket turns it. Always suggest mounting it before rotating.
                    if (slot == Site.SPIN && r.get(id).site.socket < 0) continue
                    val moved = mount(r, id, slot) ?: continue
                    if (!seen.add(moved)) continue
                    val via = firstMove ?: RelayCommand(day, id, slot)
                    val result = trace(lens, moved, w.thawed)
                    if (result.heating || result.lit) return via
                    queue.add(moved to via)
                }
            }
        }
        error("Unreachable light rack $day $start")
    }

    private val turns = listOf(Site.SPIN) + Site.sockets
}

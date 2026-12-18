package com.spaceapp.triwindowchronos.content

import com.pico.spatial.core.math.Vector3
import com.spaceapp.triwindowchronos.*

/** The hand starts at a grip, never at the user's controller or the world origin. A null day is the box. */
internal data class Pick(val day: Era?, val id: Piece)
internal data class Seat(val day: Era, val site: Site)
internal data class Landing(val command: RelayCommand, val point: Vector3, val distance: Float)

/** A far pinch typically reports zero depth. Compare the projected centres and allow a near
 * hand to use the full depth of the room. Both hover and release call this same resolver. */
internal object PropDrop {
    private val g = StageGeometry

    fun source(w: RelayWorld, pick: Pick, rooms: Map<Era, EraAnimState>): Vector3 {
        val day = pick.day ?: return g.vaultItemPos(w.level)
        if (!SeasonMechanisms.visible(w, day, pick.id)) return g.vaultItemPos(w.level)
        return g.localToStage(rooms.getValue(day), g.origin(w, day, pick.id))
    }

    fun aim(w: RelayWorld, c: RelayCommand, rooms: Map<Era, EraAnimState>): Vector3 {
        if (c.stores) return g.vaultItemPos(w.level)
        val room = rooms.getValue(c.era)
        if (c.id.switch || c.target == Site.SPIN) return source(w, Pick(c.era,c.id), rooms)
        return g.localToStage(room, g.point(w, c.era, c.target))
    }

    fun command(pick: Pick, target: Seat): RelayCommand? {
        if (pick.day != null && target.site != Site.VAULT && pick.day != target.day) return null
        val day = if (target.site == Site.VAULT) pick.day ?: return null else target.day
        return RelayCommand(day, pick.id, target.site, pick.day == null)
    }

    /** A short pinch is the accessible equivalent of lifting the seedling. */
    fun transplant(w: RelayWorld) = RelayCommand(Era.PAST, Piece.SEED, if (w.planted) Site.DISH else Site.POT)

    fun find(w: RelayWorld, pick: Pick, rooms: Map<Era, EraAnimState>, hand: Vector3,
             parked: Int? = null): Landing? {
        val id = pick.id
        if (id.switch) return null
        val from = parked?.let { g.trayPoint(it,id,w.level) } ?: source(w,pick,rooms)
        if (id == Piece.SEED && pick.day == Era.PAST && w.planted &&
            g.uprooted(from, hand, rooms.getValue(Era.PAST), w.level)) {
            val command = transplant(w)
            val dish = aim(w,command,rooms)
            return Landing(command, dish, g.screenDist(hand,dish))
        }
        if (pick.day != null && id.portable && g.isVaultDrop(hand, w.level) &&
            g.touchesDepth(from,hand,g.vaultItemPos(w.level),.081f)) {
            val pos = g.vaultItemPos(w.level)
            return Landing(RelayCommand(pick.day, id, Site.VAULT), pos, g.screenDist(hand,pos))
        }
        var nearest: Landing? = null
        for ((day, room) in rooms) {
            if (pick.day != null && pick.day != day) continue
            for (site in SeasonMechanisms.sites(w.level, day, id)) {
                if (pick.day != null && parked == null && w.item(id, day).site == site) continue
                val c = RelayCommand(day, id, site, pick.day == null)
                val point = aim(w, c, rooms)
                val distance = g.screenDist(hand, point)
                val radius = g.snapRadius(id, site)*room.scale
                if (distance < (nearest?.distance ?: Float.MAX_VALUE) && g.approaches(from,hand,point,radius)) {
                    nearest = Landing(c, point, distance)
                }
            }
        }
        return nearest
    }
}

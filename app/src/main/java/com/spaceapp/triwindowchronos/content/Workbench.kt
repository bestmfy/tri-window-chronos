package com.spaceapp.triwindowchronos.content

import com.spaceapp.triwindowchronos.*

/** A tray is a physical extension of a room's neutral rest. Only the violet
 * vault can protect an object from a rewrite or change its day. */
internal data class TrayMove(val slot: Int, val local: Pick, val command: RelayCommand?)

internal class Workbench {
    private data class Entry(val pick: Pick, val item: Item)
    private val entries = arrayOfNulls<Entry>(2)

    fun clear() = entries.fill(null)
    fun slot(pick: Pick): Int? = entries.indexOfFirst { it?.pick == pick }.takeIf { it >= 0 }
    fun occupant(slot: Int) = entries[slot]?.pick

    /** Rewrites create a fresh object, even when its value happens to be the same.
     * Walking, sounds and unrelated actions keep the original instance. */
    fun reconcile(w: RelayWorld) {
        for (i in entries.indices) {
            val entry = entries[i] ?: continue
            val (day,id) = entry.pick
            if (w.item(id,checkNotNull(day)) !== entry.item) entries[i] = null
        }
    }

    fun plan(w: RelayWorld, pick: Pick, requested: Int, hasToy: (Int) -> Boolean = { false }): TrayMove? {
        if (w.won || w.onMove || pick.id.switch || requested !in entries.indices) return null
        if (w.finale && (pick.id.mirror || pick.day?.let { w.item(pick.id,it).frozen }==true)) return null
        val id = pick.id
        val day = pick.day ?: w.vault?.takeIf { it.id == id }?.sourceEra ?: return null
        val to = SeasonMechanisms.rest(id)
        if (to !in SeasonMechanisms.sites(w.level,day,id)) return null
        if (pick.day != null && !SeasonMechanisms.visible(w,day,id)) return null
        val local = Pick(day,id)
        fun available(i: Int) = occupant(i) == null || occupant(i) == local
        val other = 1-requested
        val chosen = when {
            available(requested) && !hasToy(requested) -> requested
            available(other) && !hasToy(other) -> other
            available(requested) -> requested
            available(other) -> other
            else -> return null
        }
        val c = if (pick.day == null || w.item(id,day).site != to)
            RelayCommand(day,id,to,unbox = pick.day == null) else null
        return TrayMove(chosen,local,c)
    }

    /** Call only after the command is accepted, so an occupied axle or a basket
     * can't remain driven by the object that was lifted off it. */
    fun place(w: RelayWorld, move: TrayMove) {
        reconcile(w)
        val (day,id) = move.local
        val item = w.item(id,checkNotNull(day))
        check(item.site == SeasonMechanisms.rest(id))
        check(occupant(move.slot) == null || occupant(move.slot) == move.local)
        remove(move.local)
        entries[move.slot] = Entry(move.local,item)
    }

    fun remove(pick: Pick) {
        slot(pick)?.let { entries[it] = null }
    }

    fun isReturn(c: RelayCommand) = !c.unbox && slot(Pick(c.era,c.id)) != null &&
        c.target == SeasonMechanisms.rest(c.id)
}

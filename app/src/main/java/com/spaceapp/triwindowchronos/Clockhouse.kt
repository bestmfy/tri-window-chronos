package com.spaceapp.triwindowchronos

import com.spaceapp.triwindowchronos.Era.*
import com.spaceapp.triwindowchronos.Piece.*
import com.spaceapp.triwindowchronos.RelayLevel.*
import com.spaceapp.triwindowchronos.Site.*

internal object Clockhouse {
    const val SETTLE = 720L
    const val BOARD_LIFT_MS = 3_080L
    const val LIFT_TOP_MS = 4_890L
    // Take up the slack, board, ride and let the car dock before the first step off.
    const val TENSION_END = 660L
    const val BOARD_START = 940L
    const val RIDE_START = 1_850L
    const val RIDE_END = 3_050L
    const val STEP_OFF = 3_290L

    fun walkMs(level: RelayLevel, day: Era) = when (level) {
        GEAR -> 5_420L
        HUB -> when (day) {
            PAST -> 3_750L
            PRESENT -> 5_960L
            FUTURE -> 6_160L
        }
        else -> 3_360L
    }
}

/** A plan, not a script. Every suggestion is derived from whatever the player has actually left behind. */
internal object WinterPlan {
    fun next(w: RelayWorld): RelayCommand? {
        val d = w.robotEra
        val vault = w.vault
        fun move(day: Era, id: Piece, target: Site) = RelayCommand(day, id, target)
        fun save(day: Era, id: Piece) = move(day, id, VAULT)
        fun send(day: Era, to: Site) = RelayCommand(day, checkNotNull(vault).id, to, true)
        fun first(id: Piece) = Era.entries.firstOrNull { w.item(id, it).exists }
        fun change() = move(PAST, TROUGH, PRESS)
        fun clear(): RelayCommand {
            val v = checkNotNull(vault)
            return send(v.sourceEra, when (v.id) {
                APPLE -> SHELF
                JUG -> STAND
                COG -> RACK
                else -> error("Racked mirrors are handled by the optics planner")
            })
        }
        fun transfer(id: Piece, toDay: Era, place: Site): RelayCommand {
            if (vault != null) {
                if (vault.id == id && !w.item(id, toDay).exists) return send(toDay, place)
                return clear()
            }
            if (w.item(id, toDay).exists) return move(toDay, id, place)
            return save(checkNotNull(first(id)), id)
        }
        fun weight(): RelayCommand {
            if (vault?.id == JUG && w.finale && !w[PRESENT].jug.exists) return send(PRESENT, if (vault.item.wet) LOAD else STAND)
            if (vault?.id == JUG && vault.item.wet && !w[PRESENT].jug.exists) return send(PRESENT, LOAD)
            if (!w.finale && vault?.id == JUG && !vault.item.wet && !w[PAST].jug.exists) return send(PAST, DRIP)
            if (vault != null) return clear()
            if (w[PRESENT].jug.wet) return move(PRESENT, JUG, LOAD)
            val wet = Era.entries.firstOrNull { w[it].jug.wet }
            if (wet != null && !w[PRESENT].jug.exists) return save(wet, JUG)
            if (wet == PAST) return save(PAST, JUG)
            if (w.finale && !w[PRESENT].jug.exists) return save(checkNotNull(first(JUG)), JUG)
            if (w.finale) return change()
            return transfer(JUG, PAST, DRIP)
        }

        /** Either harvest can survive a rewrite. Never make a player undo a successful crossing. */
        fun floatBridge(): RelayCommand {
            val end = w[FUTURE]
            val wet = Era.entries.firstOrNull { w[it].jug.wet }
            val golden = first(APPLE)
            if (vault?.id == JUG) {
                if (!vault.item.wet && !w[PRESENT].jug.exists) return send(PRESENT, STAND)
                if (!vault.item.wet || end.jug.exists) return clear()
                if (!end.fruit.exists) return change()
                if (end.fruit.site != DRAIN) return move(FUTURE, APPLE, DRAIN)
                return send(FUTURE, WELL)
            }
            if (vault?.id == APPLE) {
                if (wet == null && !w[PRESENT].jug.exists) return clear()
                if (wet == null && !end.water) return change()
                return send(FUTURE, DRAIN)
            }
            if (vault != null) return clear()
            if (wet == null && !w[PRESENT].jug.exists && !end.water) {
                return save(checkNotNull(first(JUG)), JUG)
            }
            if (wet == null && !end.water) return if (golden == null) change() else save(golden, APPLE)
            if (golden == null) return save(checkNotNull(wet), JUG)
            if (!end.fruit.exists) return save(golden, APPLE)
            if (end.fruit.site != DRAIN) return move(FUTURE, APPLE, DRAIN)
            if (end.jug.wet) return move(FUTURE, JUG, WELL)
            return save(checkNotNull(wet), JUG)
        }

        return when (w.level) {
            ORCHARD -> when {
                vault != null && w.planted -> move(PAST, SEED, DISH)
                vault != null && w[d].fruit.exists -> clear()
                vault != null -> send(d, BASKET)
                first(APPLE) == null -> move(PAST, SEED, POT)
                w.planted || !w[d].fruit.exists -> save(checkNotNull(first(APPLE)), APPLE)
                else -> move(d, APPLE, BASKET)
            }
            SNOW -> when {
                w[d].folded -> move(d, BOARD, PRESS)
                d == PRESENT -> change()
                else -> floatBridge()
            }
            GEAR -> when {
                d == FUTURE -> move(FUTURE, BRAKE, PRESS)
                d == PRESENT && w[d].cog.site == AXLE -> move(d, COG, RACK)
                d == PRESENT -> weight()
                vault?.id == COG && vault.item.frozen && w[PAST].cog.exists -> clear()
                vault?.id == COG && vault.item.frozen -> send(PAST, FIRE)
                w[PAST].cog.frozen -> move(PAST, COG, FIRE)
                w[d].cog.frozen && w[PAST].cog.exists ->
                    move(PAST, COG, if (w[PAST].cog.site == AXLE) RACK else AXLE)
                !w.thawed || w[d].cog.frozen -> transfer(COG, PAST, FIRE)
                w[d].cog.site != AXLE -> transfer(COG, d, AXLE)
                d == PAST -> move(PAST, WHEEL, PRESS)
                else -> weight()
            }
            LIGHT -> Sunlight.next(w, d)
            HUB -> when (d) {
                PAST -> when {
                    vault?.id == APPLE && !w.diverted -> change()
                    vault?.id == APPLE && !w[PAST].fruit.exists -> send(PAST, BASKET)
                    vault != null -> clear()
                    first(APPLE) == null -> change()
                    else -> transfer(APPLE, PAST, BASKET)
                }
                PRESENT -> when {
                    !w.diverted && vault?.id == APPLE -> change()
                    !w.diverted && vault != null -> clear()
                    !w.diverted && first(APPLE) != null -> save(checkNotNull(first(APPLE)), APPLE)
                    !w.diverted -> change()
                    vault?.id == APPLE -> send(FUTURE, DRAIN)
                    !w.thawed -> Sunlight.next(w, FUTURE)
                    w[PRESENT].cog.site != AXLE -> transfer(COG, PRESENT, AXLE)
                    else -> weight()
                }
                FUTURE -> if (!w[d].water) floatBridge() else Sunlight.next(w, FUTURE)
            }
        }
    }
}

package com.spaceapp.triwindowchronos

import com.spaceapp.triwindowchronos.Era.*
import com.spaceapp.triwindowchronos.Piece.*
import com.spaceapp.triwindowchronos.RelayLevel.*
import com.spaceapp.triwindowchronos.Site.*

/** Single source for visible handles, receiving surfaces, the interpreter and the adversarial tests. */
object SeasonMechanisms {
    fun controls(level: RelayLevel, day: Era): List<Piece> = when (level) {
        ORCHARD -> if (day == PAST) listOf(SEED, APPLE) else listOf(APPLE)
        SNOW -> if (day == PAST) listOf(TROUGH, BOARD, JUG, APPLE) else listOf(BOARD, JUG, APPLE)
        GEAR -> when (day) {
            PAST -> listOf(COG, JUG, WHEEL)
            PRESENT -> listOf(COG, JUG)
            FUTURE -> listOf(COG, JUG, BRAKE)
        }
        LIGHT -> listOf(BRASS, GLASS)
        HUB -> when (day) {
            PAST -> listOf(SEED, APPLE, TROUGH)
            PRESENT -> listOf(JUG, COG)
            FUTURE -> listOf(APPLE, JUG, COG, BRASS, GLASS)
        }
    }

    /** An object on the shared physical tray remains part of its day. These
     * unpowered rests are also where it stands after the player tidies the tray. */
    fun rest(id: Piece): Site = when (id) {
        SEED -> DISH
        APPLE -> SHELF
        JUG -> STAND
        COG -> RACK
        BRASS -> GOLD_REST
        GLASS -> BLUE_REST
        else -> error("A fixed control cannot leave the room")
    }

    fun sites(level: RelayLevel, day: Era, id: Piece): List<Site> {
        if (id !in controls(level, day)) return emptyList()
        return when (id) {
            SEED -> listOf(POT, DISH)
            APPLE -> when {
                level == ORCHARD || (level == HUB && day == PAST) -> listOf(BASKET, SHELF)
                day == FUTURE -> listOf(DRAIN, SHELF)
                else -> listOf(SHELF)
            }
            JUG -> when {
                day == PAST && level == GEAR -> listOf(STAND, DRIP)
                day == PRESENT && level != SNOW -> listOf(STAND, LOAD)
                day == FUTURE && level != GEAR -> listOf(STAND, WELL)
                else -> listOf(STAND)
            }
            COG -> when {
                level == HUB && day == FUTURE -> listOf(RACK)
                day == PAST -> listOf(RACK, FIRE, AXLE)
                else -> listOf(RACK, AXLE)
            }
            BRASS, GLASS -> if (level==LIGHT) Site.sockets + rest(id) else Site.sockets
            else -> emptyList()
        }
    }

    fun visible(w: RelayWorld, d: Era, id: Piece): Boolean =
        id in controls(w.level, d) && (id.switch || w.item(id, d).exists)

    fun commands(w: RelayWorld): Sequence<RelayCommand> = sequence {
        for (day in Era.entries) {
            for (id in controls(w.level, day)) {
                if (visible(w, day, id)) {
                    if (id.switch) yield(RelayCommand(day, id, PRESS))
                    if (id.mirror) yield(RelayCommand(day, id, SPIN))
                    if (id.portable && w.vault == null) yield(RelayCommand(day, id, VAULT))
                    for (place in sites(w.level, day, id)) yield(RelayCommand(day, id, place))
                }
            }
            val held = w.vault ?: continue
            for (place in sites(w.level, day, held.id)) yield(RelayCommand(day, held.id, place, true))
        }
    }

    /** Dawn replicates only the moved object. Do not re-create an object already held outside time. */
    private fun RelayWorld.protect(): RelayWorld {
        val held = vault ?: return this
        return writeFrom(held.sourceEra) { _, r -> r.with(held.id, Item.missing) }
    }

    private fun RelayWorld.awaken(): RelayWorld {
        if (thawed || (level != LIGHT && level != HUB) || !Sunlight.trace(this, FUTURE).heating) return this
        return copy(thawed = true).edit(FUTURE) { r ->
            if (r.cog.frozen) r.copy(cog = r.cog.copy(form = Form.DRY)) else r
        }
    }

    private fun RelayWorld.snowfall(): RelayWorld {
        val cup = !diverted
        // The tower has one spout and one jug stand. The roots, upper cistern and
        // counterweight are independent: turning the gutter cannot uproot a tree.
        if (finale) return copy(diverted = cup).edit(PRESENT) { room ->
            if (room.jug.site != STAND) room else room.copy(jug = Item(STAND, if (cup) Form.FULL else Form.DRY))
        }
        return copy(diverted = cup).writeFrom(PAST) { d, r ->
            r.copy(
                fruit = if (!cup && d == FUTURE) Item(TREE) else Item.missing,
                jug = when {
                    !r.jug.exists -> Item.missing
                    cup && d == PRESENT -> Item(STAND, Form.FULL)
                    else -> Item(STAND)
                },
                water = d == PAST || d == PRESENT && cup,
            )
        }
    }

    private fun RelayWorld.placeFruit(day: Era, to: Site): RelayWorld = writeFrom(day) { d, r ->
        val place = when {
            !finale || d == day -> to
            // The two storeys share one actual hanging basket and a single upper drain.
            else -> AWAY
        }
        r.with(APPLE, Item(place))
    }

    private fun RelayWorld.placeJug(day: Era, to: Site, full: Boolean): RelayWorld = writeFrom(day) { d, r ->
        val bySpout = finale && day == PRESENT && to == STAND && diverted
        val form = if (day == d && (full || bySpout)) Form.FULL else Form.DRY
        r.copy(jug = Item(if (d == day) to else STAND, form))
    }

    private fun RelayWorld.placeCog(day: Era, to: Site, cold: Boolean): RelayWorld {
        val melted = cold && to == FIRE
        return copy(thawed = thawed || melted).writeFrom(day) { d, r ->
            if (d != day && finale) return@writeFrom r.copy(cog = Item.missing)
            val pos = if (d != day && to == FIRE) RACK else to
            val cog = Item(pos, if (cold && !melted) Form.FROZEN else Form.DRY)
            val jug = if (melted && d == PAST && r.jug.exists) Item(STAND, Form.FULL) else r.jug
            r.copy(cog = cog, jug = jug)
        }
    }

    /** This one loose mirror can pass another in a later room. Preserve both identities. */
    private fun RelayWorld.reflect(c: RelayCommand, fromBox: Item?): RelayWorld? {
        val id = c.id
        val current = this[c.era]
        val first = Sunlight.mount(current, id, c.target, fromBox) ?: return null
        return writeFrom(c.era) { day, r ->
            val mirror = r.get(id)
            when {
                day == c.era -> first
                c.target == SPIN -> if (mirror.exists) r.with(id, mirror.copy(form = first.get(id).form)) else r
                else -> {
                    val source = fromBox ?: mirror.takeIf { it.exists } ?: current.get(id)
                    Sunlight.mount(r, id, c.target, source) ?: run {
                        val mate = Sunlight.mate(id)
                        val fallback = first.get(mate).site.takeIf { it.socket >= 0 && it != c.target }
                            ?: Site.sockets.first { it != c.target }
                        r.with(mate, r.get(mate).copy(site = fallback)).with(id, source.copy(site = c.target))
                    }
                }
            }
        }
    }

    fun move(w: RelayWorld, c: RelayCommand): RelayResult {
        val (day, id, to, boxed) = c
        val v = w.vault
        fun blocked(message: String? = null) = RelayResult(w, false, message)
        fun accept(board: RelayWorld, cue: SoundCue, feedback: String? = null): RelayResult {
            val changed = board.protect().awaken()
            if (changed == w) return blocked()
            val thaw = changed.thawed && !w.thawed
            return RelayResult(changed.sound(if (thaw) SoundCue.ICE_CRACK else cue, day), true,
                when {
                    thaw && w.finale -> "冰化了。铜齿轮松动了。"
                    thaw && w.level == GEAR -> if (changed[PAST].jug.wet)
                        "冰化了，壶里多了水。" else "融水流进了炉边的滴槽。"
                    thaw -> "冰闩滑开了，光能往下走了。"
                    else -> feedback
                })
        }
        if (id !in controls(w.level, day)) return blocked("这间屋里没有能接住它的地方。")
        if (boxed) {
            if (v?.id != id || c.stores || !id.portable) return blocked()
            if (day != v.sourceEra && w.item(id, day).exists) return blocked("${w.location(day)}已经有一件了。可以放回${w.location(v.sourceEra)}。")
        } else if (!visible(w, day, id)) return blocked()
        val item = if (boxed) checkNotNull(v).item else w.item(id, day)
        if (c.stores) {
            if (!id.portable || !item.exists) return blocked()
            if (v != null) return blocked("箱里只能放一件东西。")
            if (w.finale && id == COG && item.frozen) return blocked("冰和底座冻在了一起。")
            // In the finale both mirrors are screwed to the clock face, separate from the lift.
            if (w.finale && id.mirror) return blocked("镜子只能沿着钟面上的孔位移动。")
            return accept(w.copy(vault = RelayVaulted(id, item, day)), SoundCue.TRANSFER)
        }
        if (id.switch) {
            if (boxed || to != PRESS) return blocked()
            return when (id) {
                TROUGH -> accept(w.snowfall(), SoundCue.SPLASH)
                BOARD -> accept(w.writeFrom(day) { _, r -> r.copy(folded = !w[day].folded) }, SoundCue.KNOCK)
                WHEEL -> when {
                    w[day].cog.site != AXLE -> blocked("手柄在空转，右边的轮子没跟着动。")
                    w.wound -> blocked("棘爪已卡进中间一格。")
                    else -> accept(w.copy(wound = true), SoundCue.REWRITE)
                }
                BRAKE -> if (w.robotEra != FUTURE) blocked("棘爪还没挂到顶端。")
                    else accept(w.copy(lowered = true), SoundCue.KNOCK)
                else -> blocked()
            }
        }
        if (to !in sites(w.level, day, id) && !(id.mirror && !boxed && to == SPIN)) return blocked()
        if (!boxed && item.site == to) return blocked()
        val base = if (boxed) w.copy(vault = null) else w
        val setDown = if (boxed) SoundCue.TRANSFER else SoundCue.KNOCK
        return when (id) {
            SEED -> {
                val alive = to == POT
                val orchard = base.copy(planted = alive).writeFrom(PAST) { d, r ->
                    r.with(APPLE, if (alive && d == FUTURE) Item(TREE) else Item.missing)
                }
                accept(orchard, if (alive) SoundCue.GROW else SoundCue.REWRITE)
            }
            APPLE -> accept(base.placeFruit(day, to), setDown)
            JUG -> {
                if (to == DRIP) {
                    if (!w.thawed) return blocked("冰还没化，槽里是干的。")
                    return accept(base.placeJug(PAST, STAND, true), SoundCue.SPLASH)
                }
                if (to == WELL) {
                    if (!item.wet) return blocked("壶是空的。")
                    val sealed = base[day].fruit.site == DRAIN
                    val poured = base.placeJug(day, STAND, false).edit(day) { it.copy(water = sealed) }
                    accept(poured, SoundCue.SPLASH, if (sealed) null else "水从井底的圆孔漏走了。")
                } else accept(base.placeJug(day, to, item.wet), setDown)
            }
            COG -> {
                if (item.frozen && (w.finale || to == AXLE)) return blocked("冰壳比轴孔大。")
                val melt = to == FIRE && item.frozen
                accept(base.placeCog(day, to, item.frozen), if (melt) SoundCue.ICE_CRACK else setDown)
            }
            BRASS, GLASS -> {
                val reflected = base.reflect(c, if (boxed) item else null) ?: return blocked("先找一个空镜座。")
                accept(reflected, if (to == SPIN) SoundCue.INTERACT else setDown)
            }
            else -> blocked()
        }
    }
}

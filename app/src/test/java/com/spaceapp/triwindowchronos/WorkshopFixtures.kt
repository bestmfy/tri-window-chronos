package com.spaceapp.triwindowchronos

import com.spaceapp.triwindowchronos.Era.*
import com.spaceapp.triwindowchronos.Piece.*
import com.spaceapp.triwindowchronos.Site.*

internal val machine = RelayEngine()
internal fun RelayWorld.act(era: Era, id: Piece, to: Site = PRESS, unbox: Boolean = false): RelayWorld =
    applyCommand(RelayCommand(era,id,to,unbox))

internal fun RelayWorld.applyCommand(cmd: RelayCommand): RelayWorld {
    val result = machine.execute(this,cmd)
    check(result.accepted) { "Unexpected rejection of $cmd (${result.message}) in $this" }
    return result.world
}

internal fun RelayWorld.cross(): RelayWorld {
    val after = machine.advance(this,65_535)
    check(after.robotEra != robotEra || after.won && !won) { "No crossing for $this" }
    return after
}

internal fun RelayWorld.finish(limit: Int = 42, verify: (RelayWorld) -> Unit = {}): List<RelayCommand> {
    val visited = HashSet<RelayWorld>()
    val sequence = ArrayList<RelayCommand>()
    var w = this
    repeat(limit) {
        verify(w)
        if (w.won) return sequence
        check(visited.add(w.copy(lastSound=null))) { "Hint loop $w from $this after $sequence" }
        w = if (w.clearPath) {
            check(machine.hint(w)==null)
            w.cross()
        } else {
            val hint = checkNotNull(machine.hint(w)) { "No response for $w" }
            sequence += hint.command
            w.applyCommand(hint.command)
        }
    }
    error("No exit $w from $this, tried $sequence")
}

internal fun RelayWorld.assertSoundBoard() {
    val w = this
    check(rooms.size == 3)
    check(!won || robotEra==FUTURE && robotWalkMs==0L)
    check(robotWalkMs in 0 until Clockhouse.walkMs(level,robotEra))
    if (onMove) check(isDayOpen(robotEra))
    vault?.let { v ->
        check(v.id.portable && v.item.exists)
        for (d in Era.entries.drop(v.sourceEra.ordinal)) check(!w[d].get(v.id).exists)
        if (!won && !onMove) {
            val choices = SeasonMechanisms.sites(level,v.sourceEra,v.id)
            check(choices.any { to -> machine.execute(w,RelayCommand(v.sourceEra,v.id,to,true)).accepted }) {
                "No return to ${v.sourceEra} for $v from $w"
            }
        }
    }
    for (d in Era.entries) {
        val r = w[d]
        check(r.cog.site!=AXLE || !r.cog.frozen)
        check(r.brass.site!=r.glass.site || !r.brass.exists)
        check(!r.brass.exists || r.brass.site.socket in 0..8 || level==RelayLevel.LIGHT && r.brass.site==GOLD_REST)
        check(!r.glass.exists || r.glass.site.socket in 0..8 || level==RelayLevel.LIGHT && r.glass.site==BLUE_REST)
        check(d!=FUTURE || !r.water || r.fruit.site==DRAIN)
        for (id in listOf(APPLE,JUG,COG,BRASS,GLASS)) {
            val o = r.get(id)
            if (!o.exists) continue
            check(id in SeasonMechanisms.controls(level,d)) { "Detached $id $d $w" }
            check(o.site==TREE || o.site in SeasonMechanisms.sites(level,d,id)) { "Invalid $id at $d $o $w" }
            check(o.wet == (id==JUG && o.form==Form.FULL))
        }
    }
    if (level==RelayLevel.LIGHT || finale) check(Sunlight.trace(w,FUTURE).path.size<38)
}

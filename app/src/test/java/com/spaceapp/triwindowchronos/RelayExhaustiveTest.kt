package com.spaceapp.triwindowchronos

import com.spaceapp.triwindowchronos.Era.*
import com.spaceapp.triwindowchronos.Piece.*
import com.spaceapp.triwindowchronos.RelayLevel.*
import com.spaceapp.triwindowchronos.RulesFingerprint.Companion.command
import com.spaceapp.triwindowchronos.RulesFingerprint.Companion.gates
import com.spaceapp.triwindowchronos.RulesFingerprint.Companion.item
import com.spaceapp.triwindowchronos.RulesFingerprint.Companion.key
import com.spaceapp.triwindowchronos.RulesFingerprint.Companion.octets
import com.spaceapp.triwindowchronos.Site.*
import java.util.PriorityQueue
import org.junit.Test

/**
 * Explore all input orders, including last-second changes before the first walk tick.
 * The optical combinatorics are factored out: exhaust each two-mirror rack independently,
 * then run the entire non-optical tower with realizable sequences for heating/lighting.
 * The adversarial timed tests put the factors back together.
 */
class RelayExhaustiveTest {
    private data class Node(val w:RelayWorld, val cost:Int)
    private val tick = octets(3,0,0,0)
    private val heat = octets(3,1,0,0)
    private val aim = octets(3,2,0,0)
    private val away = octets(3,3,0,0)

    private fun verifyRecovery(start: RelayWorld, solved: MutableSet<String>) {
        if (key(start) in solved) return
        var w = start
        val path = mutableSetOf<String>()
        while (!w.won && key(w) !in solved) {
            check(path.add(key(w)) && path.size<42) { "Recovery loop from $start at $w" }
            w = if (w.clearPath) w.cross()
            else w.applyCommand(checkNotNull(machine.hint(w)) { "No recovery for $w" }.command)
        }
        solved.addAll(path)
    }

    private fun graph(l:RelayLevel) {
        val first = machine.start(l)
        val reached = hashSetOf<String>()
        val solved = hashSetOf<String>()
        val report = RulesFingerprint(l.name)
        val costs = hashMapOf(key(first) to 0)
        val todo = PriorityQueue<Node>(compareBy { it.cost })
        todo.add(Node(first,0))
        var shortest = Int.MAX_VALUE
        var wins = 0
        while (todo.isNotEmpty()) {
            val (w,cost) = todo.remove()
            val from = key(w)
            if (!reached.add(from)) continue
            check(w.robotWalkMs==0L)
            w.assertSoundBoard()
            verifyRecovery(w,solved)
            val edges = mutableListOf<String>()
            fun step(label:String,after:RelayWorld,price:Int=1) {
                val to = key(after)
                check(from!=to) { "Self edge $w" }
                edges.add(label+to)
                if ((costs[to] ?: Int.MAX_VALUE)>cost+price) {
                    costs[to]=cost+price
                    todo.add(Node(after.copy(lastSound=null),cost+price))
                }
            }
            if (w.won) {
                shortest = minOf(shortest,cost)
                wins++
            } else {
                if (w.clearPath) step(tick,w.cross(),0)
                for (c in SeasonMechanisms.commands(w)) {
                    if (c.id.mirror) continue
                    val r = machine.execute(w,c)
                    if (r.accepted) step(command(c),r.world)
                    else check(w===r.world)
                }
                if (l==HUB) {
                    // The rack has no vault access and a one-way thermal latch. Only these two
                    // outputs can affect the other mechanisms. Use real moves for both.
                    when {
                        !w.thawed -> {
                            check(w.robotEra!=FUTURE)
                            val h = w.act(FUTURE,BRASS,SPIN).act(FUTURE,BRASS,NW)
                            check(h.thawed && h[FUTURE].cog.exists && !h[FUTURE].cog.frozen)
                            step(heat,h,2)
                        }
                        w[FUTURE].brass.site==NW -> {
                            val change = w.act(FUTURE,BRASS,SPIN).act(FUTURE,BRASS,SE).act(FUTURE,GLASS,SPIN)
                            check(Sunlight.trace(change.copy(robotEra=FUTURE),FUTURE).lit)
                            step(aim,change,3)
                        }
                        else -> step(away,w.act(FUTURE,GLASS,SPIN).act(FUTURE,BRASS,NW).act(FUTURE,BRASS,SPIN),3)
                    }
                }
            }
            report.add(from,gates(w),edges)
        }
        check(wins>0)
        when (l) {
            ORCHARD -> check(shortest==3)
            SNOW -> check(shortest==6)
            GEAR -> check(shortest==8)
            HUB -> check(shortest == 16) { "Tower representative path length: $shortest" }
            else -> error("Unfactored optics")
        }
        println("SEARCH $l states=${reached.size} wins=$wins min=$shortest certified=${solved.size}")
        report.report()
    }

    @Test fun everyOrchardBoard() = graph(ORCHARD)
    @Test fun everySnowBoard() = graph(SNOW)
    @Test fun everyMillBoard() = graph(GEAR)
    @Test fun allTowerPropsAndThermalAndBeaconOutcomes() = graph(HUB)

    @Test fun everySingleRackAndAllFourDirectionsOfReflection() {
        val report = RulesFingerprint("OPTICS")
        var states = 0
        for (idx in 0..4) {
            val day = if (idx<3) Era.entries[idx] else FUTURE
            val seed = machine.start(if (idx<3) LIGHT else HUB).copy(robotEra=if (idx==4) FUTURE else PAST)
            val lens = Sunlight.lens(seed,day)
            fun positions(id: Piece) = SeasonMechanisms.sites(seed.level,day,id)
            fun configs(id: Piece) = buildList {
                add(Item.missing)
                for (s in positions(id)) for (f in listOf(Form.SLASH,Form.BACKSLASH)) add(Item(s,f))
            }
            for (a in configs(BRASS)) for (b in configs(GLASS)) {
                if (a.exists && a.site==b.site) continue
                val r = Room(brass=a,glass=b)
                val edges = mutableListOf<String>()
                for (id in listOf(BRASS,GLASS)) for (to in positions(id) + SPIN) {
                    val updated = Sunlight.mount(r,id,to) ?: continue
                    if (r==updated) continue
                    check(!updated.brass.exists || updated.brass.site!=updated.glass.site)
                    edges.add(octets(id.ordinal,to.ordinal,item(updated.brass),item(updated.glass)))
                }
                for (hot in listOf(false,true)) {
                    val ray = Sunlight.trace(lens,r,hot)
                    check(ray.path.first() == lens.source && ray.path.size < 38)
                    check(!ray.heating || !hot && !ray.lit)
                    for ((p,q) in ray.path.zipWithNext()) {
                        check(kotlin.math.abs(p.x-q.x)+kotlin.math.abs(p.y-q.y)==1)
                    }
                    val flags = (if (ray.lit) 1 else 0) + (if (ray.heating) 2 else 0) + (if (ray.stopped) 4 else 0)
                    val points = ray.path.joinToString("") { octets(it.x+1,it.y+1) }
                    report.add(octets(idx,if (hot) 1 else 0,item(a),item(b)),octets(flags,ray.path.size)+points,edges)
                    states++
                }
            }
        }
        check(states==3_730) // 3 × 405 and 2 × 325 rack configurations, each in two heat states.
        report.report()
    }
}

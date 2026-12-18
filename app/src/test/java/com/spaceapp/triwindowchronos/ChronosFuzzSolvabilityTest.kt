package com.spaceapp.triwindowchronos

import com.spaceapp.triwindowchronos.Era.*
import com.spaceapp.triwindowchronos.RelayLevel.*
import org.junit.Test
import kotlin.random.Random

/** Deliberately attack both the vault and the transition between "can move" and "has moved". */
class ChronosFuzzSolvabilityTest {
    private fun fuzz(level: RelayLevel, games:Int, time:Boolean, seed:Int) {
        val rng = Random(seed)
        var moves=0
        var walked=0
        var failedDrops=0
        var won=0
        repeat(games) { n ->
            var w=machine.start(level)
            val log=ArrayDeque<String>()
            try {
                for (step in 0 until rng.nextInt(9,64)) {
                    w.assertSoundBoard()
                    if(w.won) break
                    if (time && w.clearPath && (rng.nextInt(4)!=0 || w.onMove)) {
                        val t=when(rng.nextInt(7)) {
                            0 -> 1L
                            1 -> Clockhouse.SETTLE-1
                            2 -> 99999L
                            3 -> Clockhouse.walkMs(level,w.robotEra)-w.robotWalkMs-1
                            else -> rng.nextLong(1,4_952)
                        }
                        val old=w
                        w=machine.advance(w,t)
                        if (old.robotEra!=w.robotEra) walked++
                        log.add("t$t")
                        if (w.onMove) {
                            val fake=RelayCommand(PAST,Piece.TROUGH,Site.PRESS)
                            val ignored=machine.execute(w,fake)
                            check(!ignored.accepted && ignored.world===w)
                        }
                        continue
                    }
                    val seq=SeasonMechanisms.commands(w).toMutableList()
                    seq.shuffle(rng)
                    val assist = time && step%5==0
                    if (assist) machine.hint(w)?.let { seq.add(0,it.command) }
                    val bogus=RelayCommand(Era.entries.random(rng),Piece.entries.random(rng),
                        Site.entries.random(rng),rng.nextBoolean())
                    if (rng.nextInt(4)==0) seq.add(0,bogus)
                    for (c in seq) {
                        val result=machine.execute(w,c)
                        if (!result.accepted) {
                            check(result.world===w)
                            failedDrops++
                            continue
                        }
                        val next=result.world
                        check(next.robotEra==w.robotEra)
                        for (day in Era.entries.take(c.era.ordinal)) check(w[day]==next[day])
                        if (c.stores) {
                            check(next.vault==RelayVaulted(c.id,w.item(c.id,c.era),c.era))
                        }
                        if (c.unbox) check(next.vault==null)
                        log.add(c.toString())
                        w=next
                        moves++
                        break
                    }
                }
                w.finish(verify=RelayWorld::assertSoundBoard)
                won++
            } catch(e:Throwable) {
                throw AssertionError("$level game $n seed $seed time=$time $log last $w",e)
            }
        }
        check(won==games && moves>=games && failedDrops>0)
        if (time) check(walked>0)
        println("FUZZ $level timed=$time games=$won moves=$moves blocked=$failedDrops crossings=$walked")
    }

    @Test fun thousandShuffledClockhouseRuns() = fuzz(HUB,1_000,false,121803)
    @Test fun twoThousandClockhouseRunsWithMidCrossingCommands() = fuzz(HUB,2_000,true,121817)
    @Test fun playableChaptersAlsoRecoverFromArbitraryControlOrder() {
        for (l in RelayLevel.mainRooms) fuzz(l,500,true,612900+l.number)
    }
}

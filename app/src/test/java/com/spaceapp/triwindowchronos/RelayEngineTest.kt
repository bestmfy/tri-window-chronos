package com.spaceapp.triwindowchronos

import com.spaceapp.triwindowchronos.Era.*
import com.spaceapp.triwindowchronos.Piece.*
import com.spaceapp.triwindowchronos.RelayLevel.*
import com.spaceapp.triwindowchronos.Site.*
import org.junit.Assert.*
import org.junit.Test

class RelayEngineTest {
    private fun RelayWorld.block(d: Era, id: Piece, to: Site, boxed: Boolean = false) {
        val response = machine.execute(this,RelayCommand(d,id,to,boxed))
        assertFalse(response.accepted)
        assertSame(this,response.world)
    }

    @Test fun allChaptersStartYesterdayAndEachGateMakesOneAndOnlyOneCrossing() {
        val lengths = mapOf(ORCHARD to 3, SNOW to 6, GEAR to 8, LIGHT to 8, HUB to 16)
        for (level in RelayLevel.entries) {
            val start = machine.start(level)
            assertFalse(start.clearPath)
            assertSame(start,machine.advance(start,5_000))
            val days = mutableListOf<Era>()
            val steps = start.finish { w ->
                w.assertSoundBoard()
                if (w.clearPath) {
                    days += w.robotEra
                    val duration = Clockhouse.walkMs(level,w.robotEra)
                    assertSame(w,machine.advance(w,0))
                    assertSame(w,machine.advance(w,-10))
                    val walking = machine.advance(w,duration-1)
                    assertEquals(w.robotEra,walking.robotEra)
                    assertTrue(walking.onMove)
                    assertFalse(walking.won)
                    assertNull(machine.hint(walking))
                    for (cmd in SeasonMechanisms.commands(walking)) {
                        assertSame(walking,machine.execute(walking,cmd).world)
                    }
                    assertEquals(w.cross(),machine.advance(walking,1))
                    assertEquals(w.cross(),machine.advance(walking,Long.MAX_VALUE))
                }
                if (w.won) {
                    assertEquals(FUTURE,w.robotEra)
                    assertEquals(SoundCue.VICTORY,w.lastSound?.cue)
                    assertSame(w,machine.advance(w,1))
                    for (cmd in SeasonMechanisms.commands(w)) assertSame(w,machine.execute(w,cmd).world)
                }
            }
            assertEquals(Era.entries,days)
            assertEquals(lengths.getValue(level),steps.size)
        }
    }

    @Test fun yesterdayCanEraseTheFruitButNeverEraseWhatIsInTheVault() {
        val start = machine.start(ORCHARD)
        assertEquals(TREE,start[FUTURE].fruit.site)
        start.block(PAST,SEED,VAULT)
        val bare = start.act(PAST,SEED,DISH)
        assertTrue(bare.rooms.none { it.fruit.exists })
        bare.block(FUTURE,APPLE,VAULT)
        val again = bare.act(PAST,SEED,POT)
        assertEquals(start.rooms,again.rooms)
        val saved = again.act(FUTURE,APPLE,VAULT).act(PAST,SEED,DISH)
        assertEquals(RelayVaulted(APPLE,Item(TREE),FUTURE),saved.vault)
        assertTrue(saved.rooms.none { it.fruit.exists })
        val route = saved.act(PAST,APPLE,BASKET,true)
        assertTrue(Era.entries.all(route::isDayOpen))
        assertTrue(route.cross().cross().cross().won)
        // Undoing the cause after removing the paradoxical fruit from protection destroys it.
        val early = start.act(FUTURE,APPLE,VAULT).act(PAST,APPLE,BASKET,true)
        assertTrue(early.isDayOpen(PAST))
        assertFalse(early.isDayOpen(PRESENT))
        assertTrue(early.act(PAST,SEED,DISH).rooms.none { it.fruit.exists })
    }

    @Test fun aStoredFutureCopyCannotOverwriteEarlierHistoryOrClogTheOnlySlot() {
        val w = machine.start(SNOW).act(FUTURE,JUG,VAULT)
        assertTrue(w[PAST].jug.exists && w[PRESENT].jug.exists && !w[FUTURE].jug.exists)
        w.block(PRESENT,JUG,STAND,true)
        w.block(PAST,JUG,STAND,true)
        w.block(FUTURE,APPLE,VAULT)
        w.block(PAST,TROUGH,PRESS,true)
        w.block(FUTURE,JUG,VAULT,true)
        val filled = w.act(PAST,TROUGH)
        assertTrue(filled[PRESENT].jug.wet)
        assertFalse(filled[FUTURE].jug.exists)
        val back = filled.act(FUTURE,JUG,STAND,true)
        assertNull(back.vault)
        assertTrue(back[PRESENT].jug.wet)
        assertFalse(back[FUTURE].jug.wet)
    }

    @Test fun noWaterInTomorrowUntilThePlayerPreservesAndDeliversIt() {
        val start = machine.start(SNOW)
        assertTrue(start.rooms.all { it.jug==Item(STAND) })
        val fed = start.act(PAST,BOARD).cross().act(PAST,TROUGH)
        assertFalse(fed[FUTURE].fruit.exists)
        assertTrue(fed[PRESENT].jug.wet)
        assertFalse(fed[FUTURE].jug.wet)
        fed.block(FUTURE,JUG,WELL)
        val dry = fed.cross().act(PRESENT,JUG,VAULT).act(PAST,TROUGH)
        assertTrue(dry.vault!!.item.wet)
        assertFalse(dry[PRESENT].water)
        val leak = dry.act(FUTURE,JUG,WELL,true)
        assertFalse(leak[FUTURE].water)
        assertFalse(leak[FUTURE].jug.wet)
        assertFalse(leak.clearPath)
        assertTrue(leak.finish().isNotEmpty())
        val pond = dry.act(FUTURE,APPLE,DRAIN).act(FUTURE,JUG,WELL,true)
        assertTrue(pond.clearPath)
        assertFalse(pond.act(FUTURE,APPLE,SHELF)[FUTURE].water)
        assertTrue(pond.cross().won)
    }

    @Test fun eitherTheWaterOrTheAppleCanSurviveTheSingleSnowfall() {
        val saved = machine.start(SNOW).act(FUTURE,APPLE,VAULT)
            .act(PAST,BOARD).cross().act(PAST,TROUGH).cross()
        val placed = saved.act(FUTURE,APPLE,DRAIN,true)
        val full = placed.act(PRESENT,JUG,VAULT).act(FUTURE,JUG,WELL,true)
        assertTrue(full.diverted)
        assertTrue(full.cross().won)
    }

    private fun thaw() = machine.start(GEAR).act(PRESENT,COG,VAULT).act(PAST,COG,FIRE,true)

    @Test fun aFrozenGearIsTooLargeForTheAxleAndMeltWaterEvaporates() {
        val w = machine.start(GEAR)
        w.block(PAST,WHEEL,PRESS)
        w.block(FUTURE,BRAKE,PRESS)
        w.block(PRESENT,COG,AXLE)
        w.block(PAST,JUG,DRIP)
        val frozen = w.act(PRESENT,COG,VAULT)
        frozen.block(PAST,COG,AXLE,true)
        val fire = thaw()
        assertTrue(fire.thawed)
        assertTrue(fire[PAST].jug.wet)
        assertTrue(fire.rooms.none { it.cog.frozen })
        assertFalse(fire[PRESENT].jug.wet || fire[FUTURE].jug.wet)
        val engaged = fire.act(PAST,COG,AXLE).act(PAST,WHEEL).cross()
        val dry = engaged.act(PRESENT,JUG,LOAD)
        assertFalse(dry.clearPath)
        val locked = dry.act(PAST,JUG,VAULT).act(PRESENT,JUG,LOAD,true)
        assertTrue(locked[PRESENT].jug.wet)
        assertFalse(locked.clearPath)
        val freed = locked.act(PRESENT,COG,RACK)
        assertEquals(AXLE,freed[PAST].cog.site)
        assertTrue(freed.clearPath)
        assertTrue(freed.cross().act(FUTURE,BRAKE).cross().won)
    }

    @Test fun catchTheDripIfTheJugWasNotAtTheStove() {
        val w = machine.start(GEAR).act(PRESENT,COG,VAULT).act(PAST,COG,RACK,true)
            .act(PAST,JUG,VAULT).act(PAST,COG,FIRE)
        assertTrue(w.thawed)
        assertTrue(w.rooms.none { it.jug.exists })
        assertFalse(w.vault!!.item.wet)
        val refilled = w.act(PAST,JUG,DRIP,true)
        assertTrue(refilled[PAST].jug.wet)
        assertFalse(refilled[PRESENT].jug.wet)
    }

    @Test fun theLightRackSwapsOccupiedHolesAndRemembersBothAngles() {
        val w = machine.start(LIGHT)
        val exchanged = w.act(FUTURE,BRASS,NE)
        assertEquals(Item(NE,Form.BACKSLASH),exchanged[FUTURE].brass)
        assertEquals(Item(SW,Form.SLASH),exchanged[FUTURE].glass)
        assertEquals(w[PRESENT],exchanged[PRESENT])
        val box = exchanged.act(FUTURE,GLASS,VAULT)
        box.block(FUTURE,GLASS,NE,true)
        val reset = box.act(FUTURE,GLASS,SW,true)
        assertEquals(exchanged.rooms,reset.rooms)
        val past = w.act(PAST,BRASS,M)
        assertTrue(Sunlight.trace(past,PAST).lit)
        assertFalse(Sunlight.trace(past,PRESENT).lit)
        assertTrue(Sunlight.trace(past,FUTURE).stopped)
        val moved = past.act(FUTURE,GLASS,VAULT).act(PRESENT,GLASS,NW,true)
        assertFalse(moved[PAST].glass.exists)
        assertEquals(moved[PRESENT].glass,moved[FUTURE].glass)
    }

    @Test fun aHeatedCatchStaysOpenAfterTheBeamMovesAway() {
        val heated = machine.start(LIGHT).act(FUTURE,GLASS,SE).act(FUTURE,BRASS,N)
        assertTrue(heated.thawed)
        assertEquals(SoundCue.ICE_CRACK,heated.lastSound?.cue)
        val free = heated.act(FUTURE,BRASS,S)
        assertTrue(free.thawed)
        assertFalse(Sunlight.trace(free,FUTURE).stopped)
        assertFalse(free.isDayOpen(FUTURE))
        assertTrue(free.finish().isNotEmpty())
    }

    @Test fun towerSproutAndSpoutHaveSeparateEffectsAndTheBasketDoesNotTeleport() {
        val start = machine.start(HUB)
        assertEquals(POT, start.item(SEED,PAST).site)
        assertTrue(SeasonMechanisms.visible(start,PAST,SEED))
        assertFalse(start.item(SEED,PRESENT).exists || start.item(SEED,FUTURE).exists)
        start.block(PAST,SEED,VAULT)
        val wet = start.act(PAST,TROUGH)
        assertTrue(wet.grown && wet[PRESENT].jug.wet)
        assertEquals(start[FUTURE].fruit,wet[FUTURE].fruit)
        val bare = wet.act(PAST,SEED,DISH)
        assertFalse(bare.grown)
        assertTrue(bare.rooms.none { it.fruit.exists })
        assertEquals(wet[PRESENT].jug,bare[PRESENT].jug)
        val restored = bare.act(PAST,SEED,POT)
        assertEquals(wet.rooms,restored.rooms)
        val saved = restored.act(FUTURE,APPLE,VAULT).act(PAST,SEED,DISH)
        assertEquals(APPLE,saved.vault?.id)
        assertTrue(saved.rooms.none { it.fruit.exists })
        val misplaced = start.act(PRESENT,JUG,LOAD).act(PAST,TROUGH)
        assertEquals(Item(LOAD),misplaced[PRESENT].jug)
        assertTrue(misplaced.act(PRESENT,JUG,STAND)[PRESENT].jug.wet)
        saved.finish()
        misplaced.finish()
    }

    @Test fun towerLiftBlockedOnlyByBranchesCanRecoverEvenIfTheHarvestWasLost() {
        val blocked = machine.start(HUB).act(FUTURE,APPLE,VAULT).act(PAST,APPLE,BASKET,true).cross()
            .act(PAST,TROUGH).act(FUTURE,BRASS,SPIN).act(FUTURE,BRASS,NW)
            .act(FUTURE,COG,VAULT).act(PRESENT,COG,AXLE,true).act(PRESENT,JUG,LOAD)
        assertTrue(blocked.loaded(blocked[PRESENT]))
        assertFalse(blocked.clearPath)
        val saved = blocked.act(PAST,APPLE,VAULT).act(PAST,SEED,DISH)
        assertTrue(saved.clearPath)
        saved.cross().finish()
        val lost = blocked.act(PAST,SEED,DISH)
        assertTrue(lost.clearPath)
        assertFalse(lost.clue().contains("种回"))
        assertFalse(lost.guideLine(true).contains("种回"))
        assertEquals(RelayCommand(PAST,SEED,POT),lost.cross().finish().first())
    }

    @Test fun theLiftChangesTheSourceAndReusesTheFruitAndTheWaterBelow() {
        var w = machine.start(HUB)
        w.block(FUTURE,BRASS,VAULT)
        w.block(FUTURE,COG,VAULT)
        w = w.act(FUTURE,APPLE,VAULT).act(PAST,TROUGH).act(PAST,APPLE,BASKET,true).cross()
        assertTrue(w.grown)
        w = w.act(PAST,APPLE,VAULT).act(PAST,SEED,DISH).act(PAST,APPLE,BASKET,true)
        assertFalse(w.grown)
        assertTrue(w[PRESENT].jug.wet)
        w = w.act(FUTURE,BRASS,SPIN).act(FUTURE,BRASS,NW)
        assertTrue(w.thawed)
        assertFalse(w[FUTURE].cog.frozen)
        w = w.act(FUTURE,COG,VAULT).act(PRESENT,COG,AXLE,true).act(PRESENT,JUG,LOAD)
        assertTrue(w.clearPath)
        assertFalse(w[FUTURE].cog.exists)
        val roof = Sunlight.lens(w,FUTURE)
        w = w.cross()
        assertNotEquals(roof,Sunlight.lens(w,FUTURE))
        assertFalse(w.clearPath)
        w = w.act(PAST,APPLE,VAULT).act(FUTURE,APPLE,DRAIN,true)
            .act(PRESENT,JUG,VAULT).act(FUTURE,JUG,WELL,true)
        assertTrue(w[FUTURE].water)
        assertFalse(w.isDayOpen(PAST))
        assertFalse(w.isDayOpen(PRESENT))
        assertFalse(w.clearPath)
        assertEquals(3,w.finish().size)
    }
}

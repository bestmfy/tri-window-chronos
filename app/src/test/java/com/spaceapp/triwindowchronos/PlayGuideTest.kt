package com.spaceapp.triwindowchronos

import com.spaceapp.triwindowchronos.Era.*
import com.spaceapp.triwindowchronos.Piece.*
import com.spaceapp.triwindowchronos.RelayLevel.*
import com.spaceapp.triwindowchronos.Site.*
import org.junit.Assert.*
import org.junit.Test

class PlayGuideTest {
    @Test fun towerUsesSpatialNamesEvenWhenWalkingCarryingAndRequestingAHint() {
        val dates = listOf("昨天","今天","明天","跨天")
        machine.start(HUB).finish { w ->
            val lines = mutableListOf(w.guideLine(true),w.clue(),machine.hint(w)?.label.orEmpty())
            if (w.clearPath) lines += machine.advance(w,25L).guideLine(false)
            for (day in Era.entries) {
                lines += w.location(day)
                for (id in SeasonMechanisms.controls(HUB,day)) {
                    if (SeasonMechanisms.visible(w,day,id)) lines += w.describe(id,day)
                }
            }
            for (line in lines) assertFalse(line,dates.any { line.contains(it) })
        }
        assertEquals("昨天",machine.start(ORCHARD).location(PAST))
    }

    @Test fun observationAndExactCommandAreTwoSeparateChoices() {
        val session=ChronosSession()
        session.loadedLevel=ORCHARD
        assertFalse(session.hintVisible)
        session.toggleHint()
        assertEquals(Help.IDEA,session.help)
        assertFalse(session.hintVisible)
        val observation=session.world.clue()
        assertTrue("绳" in observation)
        assertFalse("保管" in observation)
        session.dragInstruction="旧选中"
        session.toggleHint()
        assertTrue(session.hintVisible)
        assertNull(session.dragInstruction)
        val hint=checkNotNull(session.hint)
        assertEquals(RelayCommand(FUTURE,APPLE,VAULT),hint.command)
        assertTrue(hint.label.contains("明天"))
        assertTrue(session.execute(hint.command).accepted)
        assertEquals(Help.OFF,session.help)
        assertTrue(session.controlsSeen)
        assertTrue(session.world.guideLine(true).contains("箱"))
        assertFalse(session.hintVisible)
    }

    @Test fun hintsNameAnActualVisibleControlAndNeverRunDuringTravel() {
        for (l in RelayLevel.entries) {
            var w=machine.start(l)
            val commands=mutableSetOf<String>()
            while (!w.won) {
                if (w.clearPath) {
                    assertNull(machine.hint(w))
                    assertNull(machine.hint(machine.advance(w,1)))
                    w=w.cross()
                } else {
                    val hint=machine.hint(w)!!
                    assertTrue(w.clue().isNotBlank())
                    assertTrue(hint.label.isNotBlank())
                    assertTrue(commands.add("${w.robotEra}${w.rooms}${w.vault}${w.thawed}${hint.label}"))
                    val c=hint.command
                    assertEquals(c.label(w),hint.label)
                    if(c.unbox) assertEquals(w.vault?.id,c.id) else {
                        assertTrue(SeasonMechanisms.visible(w,c.era,c.id))
                        assertTrue(w.describe(c.id,c.era).isNotBlank())
                    }
                    assertTrue(SeasonMechanisms.commands(w).contains(c))
                    w=w.applyCommand(c)
                }
                assertTrue(commands.size<=30)
            }
            assertNull(machine.hint(w))
        }
    }

    @Test fun noImaginaryBasketAfterTheFruitWasRewritten() {
        val w=machine.start(HUB).act(PAST,SEED,DISH).copy(robotEra=FUTURE)
        assertFalse(w.rooms.any { it.fruit.exists })
        assertTrue(w.clue().contains("树"))
        assertFalse(w.clue().contains("篮"))
    }

    @Test fun eyesCanTellIceAndDryAndFullApart() {
        var w=machine.start(GEAR)
        assertTrue("空" in w.describe(JUG,PAST))
        assertTrue("冰" in w.describe(COG,PRESENT))
        w=w.act(PRESENT,COG,VAULT).act(PAST,COG,FIRE,true)
        assertTrue("满" in w.describe(JUG,PAST))
        assertTrue("空" in w.describe(JUG,PRESENT))
        assertTrue("铜齿轮" in w.describe(COG,PAST))
        assertTrue("转向" in machine.start(LIGHT).describe(BRASS,PAST))
    }
}

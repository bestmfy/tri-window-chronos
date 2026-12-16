package com.spaceapp.triwindowchronos.content

import com.pico.spatial.core.math.Vector3
import com.spaceapp.triwindowchronos.Era
import com.spaceapp.triwindowchronos.RelayLevel
import com.spaceapp.triwindowchronos.RelayPropId
import com.spaceapp.triwindowchronos.RelaySlot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

/** Geometry invariants for the v2 relay stage (see StageGeometry.kt). */
class StageGeometryTest {
    private fun dist2D(a: Vector3, b: Vector3): Float {
        val dx = a.x - b.x
        val dz = a.z - b.z
        return sqrt(dx * dx + dz * dz)
    }

    @Test
    fun stageLocalRoundTripIsIdentityForEveryEraAndFocusScale() {
        for (active in Era.entries) {
            for (scale in listOf(1.0f, 1.55f, 1.9f)) {
                val anim = StageGeometry.computeTargetAnim(Era.PRESENT, active, scale)
                for (p in listOf(Vector3(0f, 0f, 0f), Vector3(0.1f, 0.05f, -0.04f), Vector3(-0.09f, 0.02f, 0.07f))) {
                    val back = StageGeometry.stageToLocal(anim, StageGeometry.localToStage(anim, p))
                    assertEquals(p.x, back.x, 1e-4f)
                    assertEquals(p.y, back.y, 1e-4f)
                    assertEquals(p.z, back.z, 1e-4f)
                }
            }
        }
    }

    @Test
    fun cabinsNeverOverlapAndFocusedOneHasFocusScale() {
        for (active in Era.entries) {
            for (scale in listOf(1.0f, 1.55f, 1.9f)) {
                val anims = Era.entries.map { StageGeometry.computeTargetAnim(it, active, scale) }
                for (i in anims.indices) for (j in i + 1 until anims.size) {
                    assertTrue(abs(anims[i].x - anims[j].x) >= 0.165f * (anims[i].scale + anims[j].scale) - 1e-4f)
                }
                val focused = anims[active.ordinal]
                assertEquals(scale, focused.scale, 1e-4f)
                assertEquals(0f, focused.yaw, 1e-4f)
            }
        }
    }

    @Test
    fun vaultDropZoneNeverOverlapsTheFocusedCabinFloor() {
        for (scale in listOf(1.0f, 1.55f, 1.9f)) {
            val anim = StageGeometry.computeTargetAnim(Era.PRESENT, Era.PRESENT, scale)
            for (x in listOf(-0.118f, 0f, 0.118f)) for (z in listOf(-0.058f, 0.07f)) {
                val stage = StageGeometry.localToStage(anim, Vector3(x, StageGeometry.FLOOR_Y, z))
                assertFalse("floor point ($x,$z) at scale $scale is in the vault zone", StageGeometry.isVaultDrop(stage))
            }
        }
        assertTrue(StageGeometry.isVaultDrop(StageGeometry.VAULT_ITEM_POS))
        assertTrue(StageGeometry.isVaultDrop(StageGeometry.VAULT_POS))
        assertFalse(StageGeometry.isVaultDrop(Vector3(0.33f, -0.22f, 0.24f)))
        assertFalse(StageGeometry.isVaultDrop(Vector3(0f, -0.1f, 0.24f)))
    }

    @Test
    fun theGoldFruitAndThePressurePlateHaveDistinctTargets() {
        val plate = StageGeometry.slotPosition(RelaySlot.PLATE, RelayLevel.TREE)!!
        assertTrue(StageGeometry.dist2D(plate, StageGeometry.FRUIT_ON_TREE) > StageGeometry.SNAP_RADIUS)
        assertTrue(StageGeometry.FRUIT_ON_TREE.z > StageGeometry.POT_POS.z)
        for (level in listOf(RelayLevel.KETTLE, RelayLevel.HUB)) {
            val kettle = StageGeometry.defaultRestPos(level, RelayPropId.KETTLE)
            assertTrue(StageGeometry.dist2D(kettle, StageGeometry.platePosition(level)) > 0.08f)
        }
    }

    @Test
    fun quickTapThresholds() {
        assertTrue(StageGeometry.isQuickTap(0.010f, 10_000L))
        assertTrue(StageGeometry.isQuickTap(0.020f, 300L))
        assertFalse(StageGeometry.isQuickTap(0.020f, 450L))
        assertFalse(StageGeometry.isQuickTap(0.05f, 50L))
    }

    @Test
    fun settleFreeDropStaysOnFloorAndOffFurnitureChasmAndOtherProps() {
        val obstacles = listOf(StageObstacle(-0.104f, 0.044f, 0.030f), StageObstacle(0.096f, 0.054f, 0.026f))
        for (prop in RelayPropId.entries) {
            val out = StageGeometry.settleFreeDrop(prop, Vector3(0.9f, 0.0f, -0.9f), obstacles, avoidChasm = true, others = emptyList())
            assertTrue(out.x in StageGeometry.FLOOR_MIN_X - 1e-4f..StageGeometry.FLOOR_MAX_X + 1e-4f)
            assertTrue(out.z in StageGeometry.FLOOR_MIN_Z - 1e-4f..StageGeometry.FLOOR_MAX_Z + 1e-4f)
            assertEquals(StageGeometry.FLOOR_Y, out.y, 1e-5f)
            for (o in obstacles) assertTrue(dist2D(out, Vector3(o.x, 0f, o.z)) >= o.r + StageGeometry.PROP_RADIUS - 1e-3f)
            if (prop != RelayPropId.PLANK) {
                assertFalse(out.x > StageGeometry.CHASM_MIN_X - StageGeometry.PROP_RADIUS && out.x < StageGeometry.CHASM_MAX_X + StageGeometry.PROP_RADIUS)
            }
        }
        val first = StageGeometry.settleFreeDrop(RelayPropId.KETTLE, Vector3(0.0f, 0f, 0.03f), obstacles, avoidChasm = false, others = emptyList())
        val second = StageGeometry.settleFreeDrop(RelayPropId.KETTLE, Vector3(0.0f, 0f, 0.03f), obstacles, avoidChasm = false, others = listOf(first))
        assertTrue(dist2D(first, second) >= StageGeometry.PROP_SPACING - 1e-3f)
    }

    @Test
    fun nearestSlotSnapsToTargetsAndNullFarAway() {
        val slots = listOf(RelaySlot.POT to StageGeometry.POT_POS, RelaySlot.PLATE to StageGeometry.PLATE_POS)
        assertEquals(RelaySlot.POT, StageGeometry.nearestSlot(slots, StageGeometry.POT_POS))
        assertEquals(RelaySlot.PLATE, StageGeometry.nearestSlot(slots, StageGeometry.PLATE_POS))
        assertNull(StageGeometry.nearestSlot(slots, Vector3(-0.1f, 0f, 0.06f)))
    }

    @Test
    fun furnitureAndRestingSpotsStayOnTheLedgesNotOverTheChasm() {
        val inChasmBand = { v: Vector3 -> v.x > StageGeometry.CHASM_MIN_X && v.x < StageGeometry.CHASM_MAX_X }
        // Furniture of the house: pot and weight plate on the right ledge, fireplace and hearth on the left
        assertFalse(inChasmBand(StageGeometry.POT_POS))
        assertFalse(inChasmBand(StageGeometry.PLATE_POS))
        assertFalse(inChasmBand(StageGeometry.FIREPLACE_POS))
        assertFalse(inChasmBand(StageGeometry.HEARTH_GRATE_POS))
        assertTrue(StageGeometry.dist2D(StageGeometry.POT_POS, StageGeometry.PLATE_POS) >= 0.024f + 0.030f)
        // Every prop's default floor spot is on a ledge, never over the chasm
        for (level in com.spaceapp.triwindowchronos.RelayLevel.entries) {
            for (prop in RelayPropId.entries) {
                val pos = StageGeometry.defaultRestPos(level, prop)
                assertFalse("$level $prop rest position lies over the chasm: $pos", inChasmBand(pos))
                assertTrue(StageGeometry.dist2D(pos, StageGeometry.ROBOT_START) >= 0.036f)
            }
        }
        // The pot rests on a ledge in every level where it exists, and so do its sprout and tree
        val potLocal = StageGeometry.slotPosition(RelaySlot.POT)!!
        assertFalse(inChasmBand(potLocal))
        val treePos = StageGeometry.computeLocalPosition(
            com.spaceapp.triwindowchronos.RelayLevel.BRIDGE,
            RelayPropId.PLANT,
            com.spaceapp.triwindowchronos.RelayPlacement(RelaySlot.POT, com.spaceapp.triwindowchronos.RelayState.TREE),
            null,
        )
        assertFalse(inChasmBand(treePos))
        assertEquals(StageGeometry.FRUIT_ON_TREE, StageGeometry.computeLocalPosition(
            com.spaceapp.triwindowchronos.RelayLevel.BRIDGE,
            RelayPropId.FRUIT,
            com.spaceapp.triwindowchronos.RelayPlacement(RelaySlot.ON_TREE, com.spaceapp.triwindowchronos.RelayState.GREEN),
            null,
        ))
    }

}

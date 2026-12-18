package com.spaceapp.triwindowchronos.content

import com.spaceapp.triwindowchronos.*
import com.spaceapp.triwindowchronos.RelayLevel.*

internal object CabinModels {
    private val common = setOf("wall_clock.glb","clockwork_robot.glb")
    private val garden = setOf("apple_tree.glb","sprout.glb","planter_pot_wet.glb","planter_pot.glb","golden_fruit.glb")
    val gallery = common + garden + setOf("jigsaw_pedestal.glb","chronos_crystal.glb",
        "stage_aura_gold.glb","stage_aura_cyan.glb","target_aura_green.glb")

    fun stage(world: RelayWorld) = buildSet {
        addAll(common)
        addAll(listOf("time_vault.glb","target_aura_violet.glb","gaze_aura_cyan.glb","target_aura_green.glb"))
        addAll(listOf("stage_aura_gold.glb","stage_aura_cyan.glb"))
        val level = world.level
        if (level == ORCHARD || level == SNOW || level == HUB) addAll(garden)
        if (level == HUB) addAll(listOf("chronos_crystal.glb","fireplace_fire.glb","fireplace_ash.glb"))
        for (day in Era.entries) for (seat in StageGeometry.toys(level, day)) {
            when (seat.toy) {
                Toy.PINWHEEL, Toy.GLOBE, Toy.BIRD, Toy.MUSIC_BOX, Toy.ROCKER, Toy.TOP, Toy.PRISM -> Unit
                Toy.BELL -> add("bell.glb")
                Toy.CUP -> add("teacup.glb")
                Toy.WHEEL -> add("corrupted_gear.glb")
                Toy.LAMP -> addAll(listOf("oil_lamp.glb","oil_lamp_lit.glb"))
            }
        }
    }
}

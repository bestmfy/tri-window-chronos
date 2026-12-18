package com.spaceapp.triwindowchronos.content

import com.pico.spatial.core.math.Vector3
import com.spaceapp.triwindowchronos.*
import com.spaceapp.triwindowchronos.Era.*
import com.spaceapp.triwindowchronos.RelayLevel.*
import kotlin.math.*

/** Stage-space path for all four rooms of the finale. Height is defined once for each floor. */
internal object ClockhousePath {
    private val g get() = StageGeometry
    const val SCALE = .925f
    const val COLUMN = .245f
    const val BELOW = -.424f
    const val ABOVE = .023f
    const val LIFT_X = .455f
    const val PENDULUM_ARM = .174f
    const val MAX_ANGLE = 8f
    const val END_X = -COLUMN - .008f
    const val GAP = COLUMN - 1.914f * StageGeometry.UNIT * SCALE
    private const val LANDING = COLUMN - 1.504f * StageGeometry.UNIT * SCALE
    private const val TOP = COLUMN + 1.504f * StageGeometry.UNIT * SCALE
    private val lane = g.localToStage(EraAnimState(0f,0f,-.088f,0f,SCALE), Vector3(0f,g.FLOOR_Y,g.LANE))
    val laneZ = lane.z
    val lowY = BELOW + lane.y
    val highY = ABOVE + lane.y
    const val LANTERN_HEIGHT = .090f
    val lantern = Vector3(LIFT_X+.038f,highY+LANTERN_HEIGHT,laneZ+.006f)
    val drain = Vector3(-.045f,highY - .075f,.141f)
    val well = Vector3(-.141f,highY - .050f,.137f)

    val basinFloor = highY-.084f
    val inlet = listOf(
        Vector3(well.x,well.y-.011f,well.z),
        Vector3(well.x,well.y-.021f,well.z),
        Vector3(-GAP*.74f,basinFloor+.013f,laneZ+.062f),
        Vector3(-GAP*.66f,basinFloor+.010f,laneZ+.035f),
    )
    fun waterDrop(sealed:Boolean,fraction:Float):Vector3 {
        val t = fraction.coerceIn(0f,1f)
        if (!sealed) return Vector3(drain.x,drain.y-.009f-.082f*t*t,drain.z+.012f*t)
        return when {
            t<.18f -> g.lerp(inlet[0],inlet[1],t/.18f)
            t<.82f -> g.lerp(inlet[1],inlet[2],(t-.18f)/.64f)
            else -> g.lerp(inlet[2],inlet[3],(t-.82f)/.18f)
        }
    }

    fun room(day: Era) = EraAnimState(if (day == PAST) -COLUMN else COLUMN,
        if (day == FUTURE) ABOVE else BELOW, -.088f,0f,SCALE)

    fun liftY(era: Era, ms: Long) = when (era) {
        PAST -> lowY
        PRESENT -> g.mix(lowY,highY,g.ramp(g.between(ms,Clockhouse.BOARD_LIFT_MS,Clockhouse.LIFT_TOP_MS)))
        FUTURE -> highY
    }

    private fun walk(a: Float,b: Float,y: Float,t: Float): Vector3 {
        val x = g.mix(a,b,t)
        val sill = .0023f*g.ramp((.026f - abs(abs(abs(x)-COLUMN) - 1.904f*StageGeometry.UNIT*SCALE))/.012f)
        val steps = (abs(b-a)/.036f).roundToInt()
        return Vector3(x,y+sill+abs(sin(PI.toFloat()*steps*t))*.0028f,laneZ)
    }

    fun feet(day: Era, ms: Long) = when (day) {
        PAST -> walk(-TOP,LANDING,lowY,g.between(ms,Clockhouse.SETTLE,Clockhouse.walkMs(HUB,PAST)))
        PRESENT -> when {
            ms < Clockhouse.BOARD_LIFT_MS -> walk(LANDING,LIFT_X,lowY,g.between(ms,Clockhouse.SETTLE,Clockhouse.BOARD_LIFT_MS))
            ms <= Clockhouse.LIFT_TOP_MS -> Vector3(LIFT_X,liftY(day,ms),laneZ)
            else -> walk(LIFT_X,TOP,highY,g.between(ms,Clockhouse.LIFT_TOP_MS,Clockhouse.walkMs(HUB,PRESENT)))
        }
        FUTURE -> walk(TOP,END_X,highY,g.between(ms,Clockhouse.SETTLE,Clockhouse.walkMs(HUB,FUTURE)))
    }
}

internal data class Footstep(val point: Vector3, val size: Float, val stepping: Boolean)

internal object CabinPath {
    private val g get() = StageGeometry
    const val DOOR = 1.910f*StageGeometry.UNIT
    const val START = -1.51f*StageGeometry.UNIT
    private const val END = 1.51f*StageGeometry.UNIT

    fun progress(w: RelayWorld, day: Era): Float = when {
        w.won || w.robotEra > day -> 1f
        day != w.robotEra -> 0f
        else -> g.ramp(g.between(w.robotWalkMs,Clockhouse.RIDE_START,Clockhouse.RIDE_END))
    }

    fun lift(w: RelayWorld, day: Era) =
        g.mix(g.entry(GEAR,day),g.exit(GEAR,day),progress(w,day))

    /** The same points are used to lay the connector and to move the robot across it. */
    fun lip(level: RelayLevel, day: Era, room: EraAnimState, right: Boolean): Vector3 =
        g.localToStage(room,Vector3(if (right) DOOR else -DOOR,
            if (right) g.exit(level, day) else g.entry(level, day),g.lane(level)))

    fun feet(w: RelayWorld, rooms: Map<Era,EraAnimState>): Footstep {
        val d = w.robotEra
        val room = rooms.getValue(d)
        val gear = w.level == GEAR
        val endTime = Clockhouse.walkMs(w.level,d)
        val ms = if (w.won) endTime else w.robotWalkMs
        val outTime = if (d == FUTURE) endTime else endTime - 930
        val lane = g.lane(w.level)
        fun local(x: Float, y: Float, active: Boolean, current: EraAnimState = room): Footstep {
            val sill = 0f
            return Footstep(g.localToStage(current,Vector3(x,y+sill,lane)),current.scale,active)
        }
        if (ms <= outTime) {
            val end = if (d == FUTURE) END else DOOR
            if (gear) return when {
                ms < Clockhouse.RIDE_START -> local(g.mix(START,0f,g.between(ms,Clockhouse.BOARD_START,Clockhouse.RIDE_START)),g.entry(GEAR,d), ms > Clockhouse.BOARD_START)
                ms <= Clockhouse.STEP_OFF -> local(0f,lift(w,d),false)
                else -> local(g.mix(0f,end,g.between(ms,Clockhouse.STEP_OFF,outTime)),g.exit(GEAR,d), !w.won)
            }
            return local(g.mix(START,end,g.between(ms,Clockhouse.SETTLE,outTime)),g.FLOOR_Y,ms > Clockhouse.SETTLE && !w.won)
        }
        val next = rooms.getValue(checkNotNull(d.next))
        val t = g.between(ms,outTime,endTime)
        if (t < .73f) {
            val a = local(DOOR,g.exit(w.level,d),true).point
            val b = local(-DOOR,g.exit(w.level,d),true,next).point
            return Footstep(g.lerp(a,b,t/.73f),g.mix(room.scale,next.scale,t/.73f),true)
        }
        return local(g.mix(-DOOR,START,(t-.73f)/.27f),g.exit(w.level,d),true,next)
    }
}

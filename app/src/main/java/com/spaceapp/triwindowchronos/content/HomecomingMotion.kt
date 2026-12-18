package com.spaceapp.triwindowchronos.content

import com.pico.spatial.core.math.Vector3
import com.spaceapp.triwindowchronos.Homecoming
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** All positions are in the tower's local metres. Seeking or resuming never advances a particle twice. */
internal object HomecomingMotion {
    private val g = StageGeometry
    private val tower = ClockhousePath
    private const val PI_F = PI.toFloat()
    val notes = listOf(Homecoming.YESTERDAY, Homecoming.TODAY, Homecoming.TOMORROW, Homecoming.HOME)
    val medallion = g.pt(0f,5.05f,.64f)
    val gables = notes.indices.map { room ->
        val x = if (room==0 || room==3) -tower.COLUMN else tower.COLUMN
        val y = if (room<2) tower.BELOW else tower.ABOVE
        g.localToStage(EraAnimState(x,y,-.088f,0f,tower.SCALE),medallion)
    }
    private val crystal = Vector3(0f,tower.highY-.020f-tower.PENDULUM_ARM,.017f)
    private val departures = longArrayOf(100,1_460,2_970,4_970)

    /** A single spark retraces the route. Its tail samples the same curve with a short delay. */
    fun spark(ms:Long):Vector3? {
        val i = notes.indices.firstOrNull { ms in departures[it]..notes[it].atMs } ?: return null
        val t = g.between(ms,departures[i],notes[i].atMs)
        val p = g.lerp(if (i==0) crystal else gables[i-1],gables[i],g.ramp(t))
        val arc = sin(PI_F*t)
        return Vector3(p.x + (if (i==2) .202f*arc else 0f),
            p.y + (if (i==3) .077f else .115f)*arc,p.z+.155f*arc)
    }

    fun reveal(elapsed:Long):Float {
        val t = (elapsed/580f).coerceIn(0f,1f)
        return g.ramp(t) + .32f * sin(PI_F*t) * t
    }

    fun lights(ms:Long,room:Int,pair:Int):Float {
        val elapsed = ms-notes[room].atMs-pair*74
        if (elapsed<=0) return 0f
        return g.ramp(elapsed/220f) * (1f+.11f*sin(.006f*elapsed+room))
    }

    // Keep the previous physical burst diameters and let each bank follow its outer wall.
    // The table scales from .77036 to 1.427 at full size, but the window stops at 2700 dp.
    const val SKY_SCALE = .54f
    fun wingOffset(x:Float) = if (x<0f) -.197f else .197f
    fun bankOrigin(b:Burst) = Vector3(wingOffset(b.x),b.y*(1f-SKY_SCALE),.139f*(1f-SKY_SCALE))

    const val RAYS = 24
    const val FLIGHT = 415L
    const val FALL = 1_340L

    enum class Pattern { PEONY, HEART, SNOW }

    /** The last pair signs off with the two halves of "Bring winter home". */
    class Burst(val at:Long,val x:Float,val y:Float,val radius:Float,val pattern:Pattern = Pattern.PEONY) {
        private val directions = List(RAYS) { ray ->
            when (pattern) {
                Pattern.PEONY -> {
                    val inner = ray>=16
                    val step = if (inner) 8 else 16
                    val angle = (ray%step+.13f)*2f*PI_F/step+at*.002f
                    val depth = .58f*sin(angle*3f)
                    val planar = 1f-.42f*depth*depth
                    val r = if (inner) .54f else 1f
                    Vector3(r*planar*cos(angle),r*planar*sin(angle),r*depth)
                }
                Pattern.HEART -> {
                    // Evenly spaced pearls along the two lobes, with the notch and point shared.
                    val i = minOf(ray,RAYS-ray)
                    val u = heartX[i] * (if (ray<12) 1f else -1f)
                    Vector3(u,heartY[i],.15f*cos(ray*PI_F/6f))
                }
                Pattern.SNOW -> {
                    val angle = PI_F*(.5f+(ray/4)/3f)
                    val length = when (ray%4) { 0 -> .50f; 1 -> 1f; else -> .745f }
                    val wing = when (ray%4) { 2 -> .225f; 3 -> -.225f; else -> 0f }
                    Vector3(length*cos(angle)-wing*sin(angle),length*sin(angle)+wing*cos(angle),wing)
                }
            }
        }

        fun launch(t:Float):Vector3 {
            val start = if (x<0f) -.385f else .385f
            return Vector3(g.mix(start,x,t),g.mix(-.094f,y,t*(2f-t)),.073f+.066f*t)
        }

        fun star(ray:Int,t:Float):Vector3 {
            val d = directions[ray]
            val spread = radius*(1f-(1f-t)*(1f-t)*(1f-t))
            return Vector3(x+spread*d.x,y+spread*d.y-.130f*t*t,.139f+spread*d.z)
        }

        fun tail(ray:Int,t:Float):Vector3 = when {
            pattern==Pattern.SNOW && ray%4==0 -> Vector3(x,y-.130f*t*t,.139f)
            pattern==Pattern.SNOW -> star(ray-ray%4,t)
            pattern==Pattern.HEART -> g.lerp(star(ray,(t-.135f).coerceAtLeast(0f)),
                star((ray+1)%RAYS,t),g.ramp((t-.19f)/.21f))
            else -> star(ray,(t-.23f).coerceAtLeast(0f))
        }
    }
    private val heartX = floatArrayOf(0f,.166f,.38f,.63f,.85f,.98f,1f,.928f,.78f,.602f,.406f,.20f,0f)
    private val heartY = floatArrayOf(.39f,.604f,.739f,.75f,.638f,.425f,.174f,-.074f,-.29f,-.48f,-.65f,-.811f,-.986f)
    val bursts = listOf(
        listOf(Burst(6_920,-.670f,.231f,.224f),Burst(8_790,-.715f,-.013f,.208f),
            Burst(10_640,-.706f,.234f,.264f,Pattern.HEART)),
        listOf(Burst(7_200,.686f,.200f,.239f),Burst(9_000,.751f,.004f,.197f),
            Burst(10_760,.706f,.208f,.261f,Pattern.SNOW)),
    )

    const val FLAKES = 24
    /** Near flakes pass outside the cabinets. The far layer falls behind them. */
    fun flake(i:Int,ms:Long):Vector3 {
        val seconds = ms*.001f
        val side = if (i%2==0) -1f else 1f
        val lane = ((i*7)%23)/23f
        val period = 3.4f + .41f*(i%6)
        val t = (seconds/period + i*.618034f)%1f
        val near = i%3!=2
        val x = if (near) .544f+.327f*lane else .055f+.64f*lane
        val drift = side*(x+.056f*sin(seconds*1.7f+i))
        return Vector3(if (near) wingOffset(drift)+drift*SKY_SCALE else drift,
            .473f-.887f*t, if (near) .18f+.085f*sin(seconds+i) else -.239f)
    }

    fun snowSize(i:Int,ms:Long,y:Float):Float {
        val start = if (i<6) Homecoming.TODAY.atMs else Homecoming.HOME.atMs
        val end = Homecoming.DONE.atMs
        val visible = g.ramp((ms-start-(i%6)*124L)/640f)*g.ramp((end-ms)/950f)
        val edges = g.ramp((.473f-y)/.074f)*g.ramp((y+.414f)/.078f)
        return (if (i%3==2) 1.06f else 1.76f+.26f*(i%4))*visible*edges
    }
}

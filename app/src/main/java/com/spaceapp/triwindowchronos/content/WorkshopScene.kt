package com.spaceapp.triwindowchronos.content

import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.spaceapp.triwindowchronos.*
import com.spaceapp.triwindowchronos.Era.*
import com.spaceapp.triwindowchronos.Piece.*
import com.spaceapp.triwindowchronos.RelayLevel.*
import com.spaceapp.triwindowchronos.Site.*
import kotlin.math.*

/** Per-chapter mechanical assemblies. Static meshes and model variants are created once per visit.
 * Reactors run on physical changes only. Clock callbacks never rebuild the site graph. */
internal class WorkshopScene(
    private val art: CabinScene,
    private val grip: (Pick, Entity) -> Unit,
) {
    private val g = StageGeometry
    private val changes = mutableListOf<(RelayWorld) -> Unit>()
    private val frames = mutableListOf<(RelayWorld,Float,Float) -> Unit>()
    private var previous: RelayWorld? = null
    private val bounces = FloatArray(3)

    fun bounce(day: Era) { bounces[day.ordinal] = .52f }
    fun reset() { previous = null; bounces.fill(0f) }
    fun tick(w: RelayWorld, dt: Float, time: Float) {
        val old = previous
        if (old == null || old.rooms !== w.rooms || old.robotEra != w.robotEra ||
            old.won != w.won || old.lastSound !== w.lastSound) changes.forEach { it(w) }
        previous = w
        for (i in bounces.indices) bounces[i] = (bounces[i]-dt).coerceAtLeast(0f)
        frames.forEach { it(w,dt,time) }
    }

    private fun slide(t:Float, target:Float, dt:Float, rate:Float = 3f) =
        if (dt <= 0) target else t + (target-t).coerceIn(-dt*rate, dt*rate)

    private fun Entity.line(x:Float,z:Float,lo:Float,hi:Float) {
        units(x,(lo+hi)*.5f,z)
        transform.setScaleVector(Vector3(1f,max(.003f,hi-lo),1f))
    }

    suspend fun build(r: Entity, d: Era, world: RelayWorld, house: Assembly) = with(art) {
        val l = world.level
        val tower = world.finale
        val controls = SeasonMechanisms.controls(l,d)
        if (l == ORCHARD || tower && d == PAST) gate(d,house,world)
        if (l == SNOW || tower && d == PAST) gutter(r,d,house,tower)
        if (l == SNOW) pond(r,d,house)
        if (l == GEAR || tower && d == PRESENT) mill(r,d,house,world)
        if (l == LIGHT || tower && d == FUTURE) opticalRack(r,d,world,house)

        // Leave actual seats behind when a player removes an item. Short brass lips surround loose pieces.
        fun perch(key: Site,below:Float,radius:Float) {
            val c = g.point(world,d,key)
            val bottom = c.y - g.UNIT*below
            disc(r,c.x,bottom-.002f,c.z,radius,brassConduit,false)
            disc(r,c.x,bottom,c.z,radius*.81f,shadow,false)
        }
        if (SEED in controls) {
            val dish = g.point(world,d,DISH)
            val surface = dish.y - g.UNIT*.277f
            disc(r,dish.x,surface-.003f,dish.z,.022f,brassConduit,false)
            disc(r,dish.x,surface-.001f,dish.z,.019f,snow,false)
            disc(r,dish.x,surface,dish.z,.014f,timber,false)
        }
        if (APPLE in controls) perch(SHELF,.259f,.021f)
        if (JUG in controls) perch(STAND,.333f,.027f)
        if (l == LIGHT) {
            // Separate wall brackets sit visibly outside the optical grid.
            for (key in listOf(GOLD_REST,BLUE_REST)) {
                val p = g.point(world,d,key)
                val trim = if (key==GOLD_REST) brassConduit else iceBlue
                r.box(p.x,p.y-.023f,p.z-.016f,.044f,.005f,.052f,timber)
                r.box(p.x,p.y-.021f,p.z+.011f,.045f,.005f,.004f,trim)
                r.box(p.x,p.y,p.z-.024f,.009f,.046f,.009f,trim)
            }
        }
        if (tower && d == FUTURE) {
            perch(RACK,.345f,.029f)
            val gold = g.point(world,d,SHELF)
            r.box(.057f,gold.y-.027f,.148f,.225f,.010f,.066f,timber)
            r.box(.057f,gold.y-.024f,.181f,.226f,.004f,.004f,brassConduit)
            garden(house,"wet",.72f)
        }
        if (JUG in controls && d == FUTURE || l == GEAR && d == PRESENT) {
            val hot = g.point(world,d,STAND)
            val wisps = List(3) { r.sphere(0f,0f,0f,.003f,snow) }
            frames += { w,_,time ->
                val evaporates = w[d].jug.let { it.site == STAND && !it.wet } &&
                    (if (l==GEAR) w.thawed else w.diverted)
                wisps.forEachIndexed { i,e ->
                    e.enabled = evaporates
                    if (evaporates) {
                        val f = (time*.64f+i*.33f)%1f
                        e.move(hot.x+.010f*(i-1)+.004f*sin(f*7f),hot.y+.030f+.032f*f,hot.z)
                        val k = max(.0003f,.00195f*sin(f*PI.toFloat()))
                        e.transform.setScaleVector(Vector3(k,2.1f*k,k))
                    }
                }
            }
        }
        house.find("door")?.let { door ->
            var open = 0f
            frames += { w,dt,_ ->
                val arriving = w.won || w.robotEra == FUTURE &&
                    w.robotWalkMs > Clockhouse.walkMs(l,FUTURE)-900L
                open = slide(open,if (arriving) 1f else 0f,dt)
                door.turn(yaw=-99f*g.ramp(open))
                house["flare"].enabled = arriving
            }
        }
    }

    private fun garden(h: Assembly,key:String,initial:Float=1f) {
        val tree = h.find(key) ?: return
        val dry = h.find("dry")
        var grow = 0f
        frames += { w,dt,_ ->
            grow = slide(grow,if (w.grown) 1f else 0f,dt,2.42f)
            dry?.enabled = grow < .16f
            tree.enabled = grow > .006f
            if (tree.enabled) tree.size(initial*max(.002f,g.ramp(grow)))
        }
    }

    private fun gate(d:Era,h:Assembly,initial:RelayWorld) {
        garden(h,"tree")
        var opening = g.shutterTravel(initial,d)
        var goal = opening
        changes += { w ->
            val next = g.shutterTravel(w,d)
            if (goal != next && next in .01f.. .25f) bounce(d)
            goal = next
        }
        frames += { _,dt,_ ->
            opening = slide(opening,goal,dt,2.87f)
            val jolt = bounces[d.ordinal]
            val y = opening + if (goal>0) .065f*jolt*sin(23f*jolt) else 0f
            h["shutter"].units(0f,1.572f+y,1.044f)
            h["basket"].units(.984f,3.718f-y,1.018f)
            h["pull"].line(-.074f,1.019f,2.554f+y,4.122f)
            h["drop"].line(.984f,1.019f,4.102f-y,4.128f)
        }
    }

    private fun gutter(r:Entity,d:Era,h:Assembly,tower:Boolean) = with(art) {
        val beam = h["arm"]
        if (d == PAST) grip(Pick(d,TROUGH),beam)
        val k = if (tower) .615f else 1f
        val base = g.switchPoint(d,TROUGH,if (tower) HUB else SNOW)
        val drops = List(4) { r.sphere(0f,0f,0f,.0039f*k,waterBlue) }
        var slope = 1f
        if (tower) {
            // The spout leads to a low brass catchment, shared with the cup in today's workshop.
            val p = g.pt(-.076f,3.176f,.159f)
            disc(r,p.x,p.y,p.z,.014f,brassConduit,false)
            r.box(0f,0f,0f,.001f,.001f,.001f,brassConduit).join(p,g.pt(-.076f,2.914f,.159f),.006f)
        }
        frames += { w,dt,t ->
            slope = slide(slope,if (w.diverted) -1f else 1f,dt,7.2f)
            beam.turn(roll=15.52f*slope)
            drops.forEachIndexed { i,e ->
                val f = (t*1.06f+i*.25f)%1f
                e.enabled = d == PAST && (i == 0 || abs(slope)>.94f)
                if (e.enabled) {
                    val x = if (i==0) 0f else -1.056f*slope
                    val y = if (i==0) .489f*(1-f*f) else -.316f-1.09f*f*f
                    e.move(base.x+g.UNIT*k*x,base.y+g.UNIT*k*y,base.z)
                }
            }
        }
    }

    private fun pond(r:Entity,d:Era,h:Assembly) = with(art) {
        val base = h["float"]
        val fold = h["fold"]
        // The trigger turns about the hinge with the plank. Its centre follows the brass handle.
        val handle = fold.group(0f,0f,0f).apply {
            at(g.boardGrip)
            for (side in listOf(-1f,1f))
                sphere(.018f*side,0f,.0035f,.0034f,honey)
        }
        grip(Pick(d,BOARD),handle)
        if (d==PAST) h["wet"].enabled=false else garden(h,"wet")
        val overflow = List(4) { r.sphere(0f,0f,0f,.0038f,waterBlue) }
        var raised = 0f
        var folded = 1f
        var leak = 0f
        changes += { w ->
            if (w.lastSound?.cue == SoundCue.SPLASH && w.lastSound.era==d && d==FUTURE && !w[d].water) leak=1f
        }
        frames += { w,dt,t ->
            folded = slide(folded,if (w[d].folded) 1f else 0f,dt,2.96f)
            raised = slide(raised,if (w[d].water) 1f else 0f,dt,1.97f)
            leak=slide(leak,0f,dt,.78f)
            val lift = max(g.ramp(raised),.32f*sin(PI.toFloat()*leak))
            fold.turn(pitch=g.FOLD_ANGLE*g.ramp(folded))
            base.units(0f,g.FLOAT_BASE+g.FLOAT_TRAVEL*lift,.952f)
            h["lake"].enabled = lift>.005f
            if (lift>.005f) h["lake"].transform.setScaleVector(Vector3(1f,lift,1f))
            overflow.forEachIndexed { i,e ->
                val f = (t*1.27f+.25f*i)%1f
                e.enabled = d==PRESENT && w.diverted || leak>0f
                if (e.enabled) {
                    if (d==PRESENT) e.units(1.036f-.39f*f*f,2.065f-.69f*f,.368f+1.171f*f)
                    else e.units(0f,.729f-.35f*f,1.824f+.23f*f)
                }
            }
        }
    }

    private suspend fun mill(r:Entity,d:Era,h:Assembly,w0:RelayWorld) = with(art) {
        val tower = w0.finale
        val wheel = h["drive"]
        val pawl = h.find("pawl")
        val tray = h.find("millpool")
        val car = h.find("car")
        val rope = h.find("cord")
        val winch = h["winch"]
        val paddle = h.find("paddle")
        if (d == PAST) {
            // A raised red crank, unlike the passive wheels upstairs and tomorrow.
            wheel.box(0f,.028f,.009f,.009f,.019f,.010f,brassConduit)
            wheel.sphere(0f,.034f,.019f,.010f,cherry)
            grip(Pick(d,WHEEL),wheel)
        }
        if (d == FUTURE && pawl != null) {
            val end = pawl.group(0f,0f,0f).apply {
                at(g.brakeGrip)
                sphere(0f,0f,.003f,.0101f,cherry)
            }
            grip(Pick(d,BRAKE),end)
        }
        if (tower) garden(h,"tree",.85f)
        if (d == PRESENT) {
            val cradle = joinery.piece(r,"cradle").root
            cradle.transform.setScaleVector(Vector3(1.47f,1.24f,1.47f))
            val hang = r.box(0f,0f,0f,.001f,.001f,.001f,brassConduit)
            val pulley = g.pt(1.202f,4.036f,.450f)
            disc(r,pulley.x,pulley.y,pulley.z,.010f,brassConduit)
            disc(r,pulley.x,pulley.y,pulley.z+.006f,.005f,shadow)
            r.box(0f,0f,0f,.001f,.001f,.001f,brassConduit).join(
                g.pt(.336f,4.036f,.633f),pulley,.0034f)
            frames += { w,_,_ ->
                val p = g.loadPoint(w)
                val j = bounces[d.ordinal]
                val y = p.y+.003f*sin(j*25f)*j
                cradle.move(p.x,y-.033f,p.z)
                hang.join(pulley,Vector3(p.x,y+.005f,p.z),.0035f)
            }
        }
        if (d == PAST) {
            // Drain condensate from the hearth through a copper tube into yesterday's cup.
            for ((first,last) in g.meltPipe.zipWithNext()) {
                r.box(0f,0f,0f,.001f,.001f,.001f,brassConduit).join(first,last,.005f)
                r.sphere(last.x,last.y,last.z,.0044f,brassConduit)
            }
            val tap = g.meltPipe.last()
            disc(r,tap.x,tap.y,tap.z,.0065f,brassConduit,false)
            val bead = r.sphere(0f,0f,0f,.0048f,waterBlue)
            var surge = 0f
            var hot = w0.thawed
            changes += { w ->
                if (w.thawed && !hot) surge=1.15f
                hot=w.thawed
            }
            frames += { w,dt,t ->
                surge=max(0f,surge-dt)
                bead.enabled = w.thawed && (surge>0f || !w[PAST].jug.wet)
                if (bead.enabled) {
                    val f = if (surge>0f) 1f-surge/1.15f else t%1f
                    bead.at(g.meltDrop(f))
                }
            }
        }
        var push = 0f
        frames += { w,dt,_ ->
            val y = if (tower) 0f else CabinPath.lift(w,d)/g.UNIT
            car?.units(0f,y,1.101f)
            rope?.line(.003f,.668f,y+1.087f,3.716f)
            val spin = g.millAngle(w,d)
            val shake = bounces[d.ordinal]
            val drive = if (w[d].cog.site==AXLE) spin else 0f
            wheel.turn(roll=-drive+89f*shake*sin(20f*shake))
            paddle?.turn(roll=-drive+89f*shake*sin(20f*shake))
            winch.turn(roll=-spin)
            push=slide(push,if (w.lowered && d==FUTURE) 1f else 0f,dt,3.3f)
            pawl?.turn(roll=-39f*push)
            tray?.enabled=w.thawed && d==PAST && !w[d].jug.wet
        }
    }

    private suspend fun opticalRack(r:Entity,day:Era,world:RelayWorld,h:Assembly) = with(art) {
        val tower = world.finale
        val rack = r.group(0f,0f,0f)
        for (i in 0..2) for (j in 0..2) {
            val p = g.rack(i.toFloat(),j.toFloat())
            val socket = joinery.piece(rack,"socket").root
            socket.move(p.x,p.y,p.z-.004f)
            socket.turn(pitch=-13.3f)
            rack.box(0f,0f,0f,.001f,.001f,.001f,brassConduit).join(
                Vector3(p.x,p.y,-.058f),Vector3(p.x,p.y,p.z-.016f),.006f)
        }
        val sun = joinery.piece(rack,"sun").root
        val iris = joinery.piece(rack,"target").root
        val fire = star(iris,0f,0f,.013f,.012f,honey)
        if (!tower) {
            var lift = 0f
            var bright = false
            changes += { w -> bright=w.isDayOpen(day) }
            frames += { _,dt,_ ->
                lift=slide(lift,if (bright) 1f else 0f,dt,2.41f)
                val shift=g.ramp(lift)
                h["shutter"].units(0f,1.572f+.968f*shift,1.061f)
                h["shutter"].transform.setScaleVector(Vector3(1f,1f-.967f*shift,1f))
            }
        }

        val lead = rack.box(0f,0f,0f,.001f,.001f,.001f,brassConduit)
        val sideRay = rack.box(0f,0f,0f,.001f,.001f,.001f,honey)
        val heat = rack.group(0f,0f,0f)
        disc(heat,0f,0f,0f,.013f,iceBlue)
        for (i in 0..2) heat.box(0f,0f,.005f,.0028f,.020f,.003f,snow).turn(roll=i*60f)
        val freeze = rack.box(0f,0f,0f,.001f,.001f,.001f,iceBlue)
        val ledge = rack.group(0f,0f,0f)
        val melts = !tower && day == FUTURE
        ledge.box(0f,0f,0f,.037f,.006f,.023f,if (melts) iceBlue else timber)
        for (i in -1..1) ledge.box(.013f*i,-.001f,.012f,.004f,.009f,.004f,if (melts) snow else brassConduit)
        val rays = List(12) { rack.box(0f,0f,0f,.001f,.001f,.001f,honey) }
        val spot = rack.sphere(0f,0f,0f,.005f,snow)
        val tip = rack.sphere(0f,0f,0f,.005f,candle)
        var points = emptyList<Vector3>()
        changes += { w ->
            val lens = Sunlight.lens(w,day)
            val beam = Sunlight.trace(w,day)
            val source = g.rack(lens.source)
            val end = g.rack(lens.exit)
            val block = lens.ledge
            val cold = lens.heater
            val upstairs = tower && w.robotEra == FUTURE
            sun.at(source)
            iris.at(end)
            fire.enabled = beam.lit
            ledge.enabled = block != null && (!melts || !w.thawed)
            if (block != null) ledge.at(g.rack(block.x.toFloat(),block.y+.5f))
            val iced = cold != null && !w.thawed
            heat.enabled = iced
            freeze.enabled = iced
            if (cold != null) {
                val stopper = g.rack(cold)
                heat.at(stopper)
                val ice = if (tower) g.point(w,day,RACK) else g.rack(1f,.5f)
                freeze.join(stopper,Vector3(ice.x,ice.y,ice.z-.015f),.0035f)
            }
            iris.enabled = !tower || upstairs
            lead.enabled = !tower || upstairs
            val hinge = if (tower) g.stageToLocal(ClockhousePath.room(day),
                Vector3(ClockhousePath.GAP,ClockhousePath.highY,ClockhousePath.laneZ))
                else g.pt(.624f,2.53f,1.155f)
            lead.join(Vector3(end.x,end.y,end.z-.004f),hinge,.0035f)
            sideRay.enabled = upstairs
            if (upstairs) sideRay.join(source,g.stageToLocal(ClockhousePath.room(day),ClockhousePath.lantern),.004f)
            val chain = beam.path.map {
                val point = g.rack(it)
                Vector3(point.x,point.y,point.z+.007f)
            }.toMutableList()
            if (beam.stopped) chain[chain.lastIndex] = g.lerp(chain[chain.lastIndex-1],chain.last(),.5f)
            points = chain
            tip.at(chain.last())
            rays.forEachIndexed { i,e ->
                // Ancestors are hidden during staging. enabled can read as false at that point.
                val active = i+1 < chain.size
                if (active) e.join(chain[i],chain[i+1],.0033f)
                e.enabled = active
            }
        }
        frames += { _,_,time ->
            if (points.size > 1) {
                val part = (time*3.35f) % (points.size-1)
                val i = part.toInt().coerceIn(0,points.size-2)
                val p = g.lerp(points[i],points[i+1],part-i)
                spot.move(p.x,p.y,p.z+.005f)
            }
        }
    }
}

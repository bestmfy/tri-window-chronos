package com.spaceapp.triwindowchronos.content

import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.spaceapp.triwindowchronos.*
import com.spaceapp.triwindowchronos.RelayLevel.*
import kotlin.math.*

internal val waterBlue = Color4(.060f,.620f,.865f,1f)
internal val iceBlue = Color4(.46f,.855f,1f,1f)
internal val cherry = Color4(.91f,.217f,.115f,1f)
internal val honey = Color4(1f,.805f,.33f,1f)
internal val pistachio = Color4(.568f,.827f,.316f,1f)
internal val shadow = Color4(.115f,.084f,.087f,1f)
internal val iris = Color4(.48f,.24f,.55f,1f)

internal fun Entity.at(p: Vector3) = move(p.x,p.y,p.z)
internal fun Entity.size(k: Float) = transform.setScaleVector(Vector3(k))

/** A unit beam with Z as its long axis, suitable for sloped connectors as well as copper piping. */
internal fun Entity.join(a: Vector3,b: Vector3,width: Float, height: Float = width) {
    val dx = b.x-a.x
    val dy = b.y-a.y
    val dz = b.z-a.z
    val r = 180f/PI.toFloat()
    move((a.x+b.x)/2,(a.y+b.y)/2,(a.z+b.z)/2)
    turn(pitch = -atan2(dy,hypot(dx,dz))*r, yaw = atan2(dx,dz)*r)
    transform.setScaleVector(Vector3(width,height,hypot(dx,hypot(dy,dz)).coerceAtLeast(.0001f)))
}

internal fun CabinScene.disc(p: Entity,x:Float,y:Float,z:Float,r:Float,color:Color4,face:Boolean = true): Entity =
    p.sphere(x,y,z,r,color).apply {
        transform.setScaleVector(if (face) Vector3(r,r,r*.23f) else Vector3(r,r*.18f,r))
    }

internal fun CabinScene.star(p:Entity,x:Float,y:Float,z:Float,r:Float,color:Color4):Entity =
    p.group(x,y,z).apply {
        box(0f,0f,0f,r*.42f,r*2,r*.23f,color)
        box(0f,0f,0f,r*1.68f,r*.4f,r*.25f,color)
        box(0f,0f,0f,r*.96f,r*.96f,r*.3f,color).turn(roll=45f)
    }

internal fun CabinScene.wheel(p: Entity, x: Float, y: Float, z: Float, r: Float, rim: Color4): Entity =
    p.group(x,y,z).apply {
        disc(this,0f,0f,0f,r*.91f,rim)
        repeat(5) { box(0f,0f,0f,r*.30f,r*2.11f,r*.25f,rim).turn(roll=it*36f) }
        disc(this,0f,0f,r*.18f,r*.68f,timber)
        for (i in 0..2) box(0f,0f,r*.32f,r*.12f,r*1.35f,r*.18f,rim).turn(roll=60f*i)
        sphere(0f,0f,r*.4f,r*.23f,honey)
    }

/** Brass inlay on the drawer rim. Local line segments remain legible from oblique viewpoints. */
internal fun CabinScene.datePlate(parent: Entity, day: Era, y: Float, z: Float) = with(parent) {
    val base = group(0f,y,z).apply { size(.81f) }
    val gold = Color4(1f,.861f,.577f,1f)
    fun glyph(x: Float, vararg strokes: String) {
        for (stroke in strokes) {
            for (i in 0 until stroke.length-2 step 2) {
                fun v(n: Int) = (stroke[n]-'0').toFloat()
                val ax = x + (v(i)-4.5f)*.002f
                val ay = (.5f*9-v(i+1))*.002f
                val dx = (v(i+2)-v(i))*.002f
                val dy = (v(i+1)-v(i+3))*.002f
                base.box(ax+dx*.5f,ay+dy*.5f,.0045f,hypot(dx,dy)+.0014f,.00165f,.0013f,gold)
                    .turn(roll=atan2(dy,dx)*180f/PI.toFloat())
            }
        }
    }
    fun sun(x: Float, right: Int) {
        glyph(x, "01${right}1${right}80801", "04${right}4")
    }
    when (day) {
        Era.PAST -> { sun(-.014f,3); glyph(-.014f,"6044","5292","6269","6494","6696") }
        Era.PRESENT -> glyph(-.014f,"044094","3455","168649")
        Era.FUTURE -> { sun(-.014f,3); glyph(-.014f,"496661919979","6393","6696") }
    }
    glyph(.014f,"1181","0494","41453709","546799")
}

internal fun souvenirDay(level: RelayLevel) = when (level) {
    ORCHARD,LIGHT -> Era.FUTURE
    SNOW -> Era.PRESENT
    GEAR -> Era.PAST
    HUB -> error("The tower is assembled from the four keepsakes")
}

internal class RoomDetails(private val a: CabinScene) {
    private val g = StageGeometry

    suspend fun shell(root: Entity,day: Era,level: RelayLevel):Assembly = with(a) {
        val room = joinery.house(root,level,day)
        if (level.isMainRoom && level!=SNOW) {
            // The sill is deep enough to support toys all along its edge.
            root.box(0f,g.TRAY_Y-.006f,g.TRAY_Z-.002f,g.RAIL_WIDTH,.010f,.061f,timber)
            root.box(0f,g.TRAY_Y-.005f,g.TRAY_Z+.029f,g.RAIL_WIDTH,.003f,.002f,brassConduit)
            root.box(0f,.024f,.188f,.078f,.025f,.010f,midnight)
            datePlate(root,day,.024f,.191f)
        } else if (level==SNOW) {
            datePlate(root,day,.297f*g.UNIT,1.862f*g.UNIT)
        }
        if (level==SNOW) {
            root.box(g.windowX,g.windowY-.005f,g.windowZ-.002f,.065f,.009f,.052f,timber)
            root.box(g.windowX,g.windowY-.003f,g.windowZ+.025f,.065f,.004f,.003f,brassConduit)
        }
        for (seat in g.toys(level,day)) {
            if (seat.hanging) {
                root.box(seat.x,g.HOOK_Y,1.82f*g.UNIT,.005f,.005f,.037f,brassConduit)
                root.sphere(seat.x,g.HOOK_Y,g.HOOK_Z,.004f,honey)
            } else {
                val s = root.group(seat.x,g.TRAY_Y-.004f,g.TRAY_Z)
                s.box(0f,-.002f,-.005f,.065f,.007f,.058f,timber)
                disc(s,0f,.003f,0f,.029f,brassConduit,false)
                disc(s,0f,.004f,0f,.026f,midnight,false)
            }
        }
        room
    }

    /** The collected model is the same woodwork as its chapter. Its moving parts rest at show positions. */
    suspend fun souvenir(r: Entity,level:RelayLevel) = with(a) {
        val table = r.group(0f,0f,-.005f).apply { size(.466f) }
        val d = souvenirDay(level)
        val piece = joinery.house(table,level,d)
        val u = g.UNIT
        piece.find("door")?.turn(yaw=-81f)
        piece.find("flare")?.enabled = true
        when (level) {
            ORCHARD -> {
                joinery.piece(table,"apple").root.units(-.864f,3.437f,.684f)
                piece["pull"].units(-.074f,3.34f,1.019f)
                piece["pull"].transform.setScaleVector(Vector3(1f,1.565f,1f))
                piece["drop"].transform.setScaleVector(Vector3(1f,.07f,1f))
            }
            SNOW -> {
                piece["dry"].enabled = false
                piece["arm"].turn(roll=-15.5f)
                piece["float"].units(0f,1.535f,.952f)
                joinery.piece(table,"cup").root.units(1.084f,2.164f,-.015f)
            }
            GEAR -> {
                piece["car"].units(0f,1.541f,1.101f)
                piece["cord"].units(.003f,3.17f,.668f)
                joinery.piece(table,"gear").root.units(-.349f,3.716f,.640f)
                joinery.piece(table,"cup").root.units(-1.183f,2.317f,.082f)
            }
            LIGHT -> {
                for (i in 0..8) joinery.piece(table,"socket").root.at(g.rack((i%3).toFloat(),(i/3).toFloat()))
                val light = g.rack(1f,0f)
                val end = g.rack(0f,0f)
                joinery.piece(table,"mirror").root.apply { at(light); turn(roll=45f) }
                joinery.piece(table,"blue").root.apply { at(end); turn(roll=45f) }
                 joinery.piece(table,"sun").root.apply { units(0f,4.52f,.2f) }
                table.box(0f,0f,0f,.001f,.001f,.001f,honey).join(light,end,.006f)
                table.box(0f,0f,0f,.001f,.001f,.001f,honey).join(end,g.rack(0f,2.5f),.006f)
                piece["shutter"].enabled = false
            }
            HUB -> error("No fifth puzzle piece")
        }
        val actor = joinery.piece(table,"actor").root
        actor.move(-1.51f*u,g.entry(level,d),g.lane(level))
        actor.turn(yaw=39f)
        // A broad tab lets the player grab a small room without pinching the roof.
        r.box(0f,-.003f,0f,.276f,.009f,.145f,timber)
        r.box(0f,-.007f,0f,.281f,.003f,.147f,brassConduit)
        for (i in 0 until level.number)
            r.box((i-(level.number-1)*.5f)*.019f,.006f,.072f,.010f,.010f,.004f,honey).turn(roll=45f)
    }
}

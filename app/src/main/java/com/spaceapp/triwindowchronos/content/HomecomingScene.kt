package com.spaceapp.triwindowchronos.content

import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.spaceapp.triwindowchronos.Homecoming
import kotlin.math.sin

/** The four gables, the clock and its moving decorations belong to this instance of the tower.
 * Replaying only drives the existing transforms. Nothing in the show has a collider. */
internal class HomecomingScene(private val art:CabinScene) {
    private val motion = HomecomingMotion
    private val g = StageGeometry
    private class Gable(val root:Entity,val medal:Entity,val bulbs:List<Entity>,val panes:Entity?)
    private class Salute(
        val root:Entity, val trail:Entity, val flash:Entity, val fragments:Entity,
        val rays:List<Entity>, val tips:List<Entity>,
    )
    private val gables = mutableListOf<Gable>()
    private val comet = mutableListOf<Entity>()
    private val banks = mutableListOf<Salute>()
    private val flakes = mutableListOf<Entity>()
    private lateinit var sky:Entity
    private lateinit var stand:Entity
    private lateinit var clock:Entity
    private lateinit var gear:Entity
    private lateinit var hour:Entity
    private lateinit var minute:Entity
    private var last:Long? = null

    suspend fun build(stage:Entity,rooms:List<Entity>) = with(art) {
        for ((i,room) in rooms.withIndex()) gables += buildGable(room,i)
        sky = stage.group(0f,0f,0f).apply { enabled = false }
        repeat(8) { i ->
            comet += sky.sphere(0f,0f,0f,.016f-.0018f*i,if(i%3==0) snow else candle)
        }
        buildClock()
        val rose = Color4(1f,.32f,.24f,1f)
        val mint = Color4(.29f,1f,.80f,1f)
        banks += salute(listOf(candle,rose,Color4(1f,.58f,.34f,1f),honey))
        banks += salute(listOf(iceBlue,mint,snow,Color4(.36f,.68f,1f,1f)))
        repeat(motion.FLAKES) {
            flakes += sky.group(0f,0f,0f).apply {
                if (placeGlb("snowflake.glb",0f,-.011f,0f)==null) sphere(0f,0f,0f,.005f,snow)
            }
        }
    }

    private suspend fun buildGable(room:Entity,index:Int):Gable = with(art) {
        val root = room.group(0f,0f,0f).apply { enabled=false }
        val medal = root.group(0f,0f,0f).apply {
            at(motion.medallion)
            disc(this,0f,0f,0f,.036f,brassConduit)
            disc(this,0f,0f,.003f,.0335f,honey)
            disc(this,0f,0f,.006f,.030f,if(index%2==0) holly else midnight)
            when (index) {
                0 -> joinery.piece(this,"apple").root.move(0f,-.021f,.022f)
                1 -> placeGlb("snowflake.glb",0f,-.022f,.017f,2f)
                2 -> joinery.piece(this,"gear").root.apply { move(0f,0f,.014f);size(.78f) }
                else -> joinery.piece(this,"sun").root.apply { move(0f,0f,.022f);size(1.08f) }
            }
        }
        // Match the twelve brass studs on the pitched eaves of tower.json, from ridge to corners.
        val bulbs = List(12) { i ->
            val n = i/2
            val side = if (i%2==0) -1f else 1f
            val p = g.pt(side*(.24082f+.31970f*n),5.45664f-.17571f*n,.591f)
            root.sphere(p.x,p.y,p.z,.0073f,if ((n+index)%3==0) snow else candle)
        }
        // Only the ground floor has glass windows. Warm the glass behind its actual wooden mullions.
        val panes = if (index>1) null else root.group(0f,3.196f*g.UNIT,0f).apply {
            for (x in listOf(-1.183f,.795f))
                box(x*g.UNIT,.0344f,-.647f*g.UNIT,.0435f,.0688f,.00055f,candle)
        }
        Gable(root,medal,bulbs,panes)
    }

    private suspend fun buildClock() = with(art) {
        // The gallery clock telescopes out of the working pendulum's pivot.
        stand = sky.group(0f,ClockhousePath.highY,.017f).apply {
            val height = .307f-ClockhousePath.highY
            box(0f,height/2f,0f,.033f,height,.034f,timber)
            box(0f,height/2f,.018f,.008f,height,.003f,brassConduit)
            box(0f,.007f,0f,.070f,.014f,.052f,holly)
            for (y in listOf(.017f,height-.074f))
                box(0f,y,0f,.044f,.009f,.041f,honey)
        }
        clock = sky.group(0f,0f,0f)
        gear = joinery.piece(clock,"gear").root.apply { size(2.72f) }
        clock.placeGlb("wall_clock.glb",0f,-.0696f,.045f,2.9f)
        hour = clock.group(0f,0f,.065f)
        hour.box(0f,.017f,0f,.007f,.042f,.003f,midnight)
        minute = clock.group(0f,0f,.069f)
        minute.box(0f,.024f,0f,.004f,.055f,.003f,cranberry)
        clock.sphere(0f,0f,.074f,.006f,brassConduit)
    }

    private fun salute(palette:List<Color4>):Salute = with(art) {
        val root = sky.group(0f,0f,0f).apply { size(motion.SKY_SCALE) }
        val trail = root.box(0f,0f,0f,.001f,.001f,.001f,candle)
        val flash = root.group(0f,0f,0f)
        flash.sphere(0f,0f,0f,.026f,palette.first())
        flash.sphere(.005f,.005f,.013f,.016f,snow)
        val fragments = root.group(0f,0f,0f)
        val rays = List(motion.RAYS) { i -> fragments.box(0f,0f,0f,.001f,.001f,.001f,palette[i%4]) }
        val tips = List(motion.RAYS) { i -> fragments.sphere(0f,0f,0f,.008f,if (i%2==0) palette.first() else palette[i%4]) }
        Salute(root,trail,flash,fragments,rays,tips)
    }

    fun update(ms:Long?) {
        val previous = last
        if (previous==ms) return
        last=ms
        sky.enabled=ms!=null
        for ((i,house) in gables.withIndex()) {
            val elapsed = (ms ?: 0L)-motion.notes[i].atMs
            house.root.enabled=elapsed>0
            if (elapsed<=0 || ms==null) continue
            val previousElapsed = (previous ?: 0L)-motion.notes[i].atMs
            if (elapsed<710L || previousElapsed<710L) {
                val k=motion.reveal(elapsed)
                house.medal.size(k.coerceAtLeast(.001f))
                house.medal.turn(yaw=74f*(1f-k))
                house.panes?.transform?.setScaleVector(Vector3(1f,g.ramp(elapsed/710f).coerceAtLeast(.001f),1f))
            }
            for (n in house.bulbs.indices step 2) {
                val light = motion.lights(ms,i,n/2)
                for (j in n..n+1) {
                    val bulb = house.bulbs[j]
                    if (elapsed<500L || previousElapsed<500L) bulb.enabled = light>0f
                    if (light>0f) bulb.size(.0073f*light)
                }
            }
        }
        if (ms==null) return
        comet.forEachIndexed { i,e ->
            val pos = motion.spark(ms-i*28L)
            e.enabled = pos!=null
            if (pos!=null) e.at(pos)
        }
        val open = g.ramp(g.between(ms,Homecoming.HOME.atMs,Homecoming.THANKS.atMs))
        stand.enabled = open>0f
        clock.enabled = open>0f
        if (open>0f && (open<1f || (previous ?: 0L)<Homecoming.THANKS.atMs)) {
            stand.transform.setScaleVector(Vector3(1f,open.coerceAtLeast(.001f),1f))
            clock.move(0f,g.mix(ClockhousePath.highY,.307f,open),.046f)
            clock.size(open.coerceAtLeast(.001f))
            gear.turn(roll=open*124f)
            hour.turn(roll=56f+60f*(1f-open))
            minute.turn(roll=-60f+720f*(1f-open))
        }
        for ((n,bank) in banks.withIndex()) {
            val burst = motion.bursts[n].firstOrNull { ms-it.at in -motion.FLIGHT..motion.FALL }
            bank.root.enabled = burst!=null
            if (burst!=null) {
                bank.root.at(motion.bankOrigin(burst))
                fire(bank,burst,ms-burst.at)
            }
        }
        flakes.forEachIndexed { i,e ->
            val pos=motion.flake(i,ms)
            val size=motion.snowSize(i,ms,pos.y)
            e.enabled=size>.012f
            if (size>.012f) {
                e.at(pos)
                e.turn(yaw=33f*sin(ms*.002f+i),roll=i*25f+ms*(if(i%2==0) .053f else -.041f))
                e.size(size*motion.SKY_SCALE)
            }
        }
    }

    private fun fire(bank:Salute,b:HomecomingMotion.Burst,elapsed:Long) {
        val rising=elapsed<0L
        bank.trail.enabled=rising
        val t=(elapsed.toFloat()/motion.FALL).coerceIn(0f,1f)
        val lead=1f+elapsed.toFloat()/motion.FLIGHT
        if (rising) bank.trail.join(b.launch((lead-.17f).coerceAtLeast(0f)),b.launch(lead),.006f)
        bank.flash.at(if (rising) b.launch(lead) else b.launch(1f))
        bank.flash.size(if (rising) .46f else 1f-.98f*g.ramp(t*3.4f))
        bank.flash.enabled = t<.29f
        val k = 1f-g.ramp((t-.55f)/.45f)
        val visible = !rising && k>.02f
        bank.fragments.enabled = visible
        if (!visible) return
        val width = if (b.pattern==HomecomingMotion.Pattern.SNOW) .010f else .007f
        val pearl = if (b.pattern==HomecomingMotion.Pattern.HEART) .011f else .009f
        for (i in bank.rays.indices) {
            val ray = bank.rays[i]
            val tip = bank.tips[i]
            val head=b.star(i,t)
            ray.join(b.tail(i,t),head,width*k)
            tip.at(head)
            tip.size(pearl*k)
        }
    }
}

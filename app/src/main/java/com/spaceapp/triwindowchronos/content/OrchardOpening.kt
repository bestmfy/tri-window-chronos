package com.spaceapp.triwindowchronos.content

import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.math.Vector3
import com.spaceapp.triwindowchronos.*
import com.spaceapp.triwindowchronos.Era.*
import com.spaceapp.triwindowchronos.Opening.*

/** Read-only staging of a legal transfer. No hint, saved move or player-owned object is used. */
internal object OpeningMotion {
    private val g = StageGeometry
    val orchard = RelayEngine().start(RelayLevel.ORCHARD)
    private val rooms = Era.entries.associateWith { g.computeTargetAnim(it,PAST,1f) }
    private fun at(day:Era,site:Site) = g.localToStage(rooms.getValue(day),g.point(orchard,day,site))
    val dish = at(PAST,Site.DISH)
    val pot = at(PAST,Site.POT)
    val branch = at(FUTURE,Site.TREE)
    val vault = g.vaultItemPos(RelayLevel.ORCHARD)
    val shelf = at(PAST,Site.SHELF)
    private val canopy = at(PRESENT,Site.TREE)
    const val LAND_MS = 13_980L

    private fun curve(a:Vector3,b:Vector3,c:Vector3,d:Vector3,t:Float):Vector3 {
        val middle = g.lerp(b,c,t)
        return g.lerp(g.lerp(g.lerp(a,b,t),middle,t),g.lerp(middle,g.lerp(c,d,t),t),t)
    }

    fun seed(ms:Long):Vector3 {
        val t = g.ramp(g.between(ms,SEED.atMs+200,TREE.atMs-320))
        return curve(dish,Vector3(dish.x,dish.y+.086f,.06f),Vector3(pot.x,pot.y+.086f,.05f),pot,t)
    }

    fun growth(day:Era,ms:Long):Float {
        val start = if (day==PRESENT) TREE.atMs else FRUIT.atMs-240
        return g.ramp(g.between(ms,start,start+820))
    }

    fun fruit(ms:Long):Vector3 = when {
        ms < STORE.atMs+430 -> branch
        ms < KEEP.atMs -> curve(branch,Vector3(branch.x,.231f,.278f),Vector3(vault.x,.121f,.30f),
            vault,g.ramp(g.between(ms,STORE.atMs+430,KEEP.atMs)))
        ms < RETURN.atMs+280 -> vault
        else -> curve(vault,Vector3(vault.x,.091f,.27f),Vector3(shelf.x,shelf.y+.05f,.185f),
            shelf,g.ramp(g.between(ms,RETURN.atMs+280,LAND_MS)))
    }

    fun fruitSize(ms:Long) = g.ramp(g.between(ms,FRUIT.atMs+420,FRUIT.atMs+890)) *
        (1f-g.ramp(g.between(ms,READY.atMs-290,READY.atMs)))

    // Hide the landing ring before it covers the fruit.
    fun destination(ms:Long):Vector3? = when (Opening.at(ms)) {
        STORE -> vault.takeIf { g.screenDist(fruit(ms),it)>.118f }
        RETURN -> shelf.takeIf { g.screenDist(fruit(ms),it)>.091f }
        else -> null
    }

    fun focus(ms:Long):Vector3? = when {
        ms < SEED.atMs -> null
        ms < TREE.atMs -> seed(ms)
        ms < FRUIT.atMs -> canopy
        else -> fruit(ms)
    }
}

/** Both layers are owned by the orchard's stage. Only the live layer has input targets. */
internal class OrchardOpening(private val art:CabinScene) {
    private val g = StageGeometry
    private val motion = OpeningMotion
    private val trees = mutableMapOf<Era,Assembly>()
    private lateinit var demo:Entity
    private lateinit var live:Entity
    private lateinit var seed:Entity
    private lateinit var fruit:Entity
    private lateinit var lid:Entity
    private var glow:Entity? = null
    private var showing = false

    fun bind(day:Era,house:Assembly) {
        if (day!=PAST) trees[day] = house
    }

    suspend fun build(stage:Entity):Entity = with(art) {
        live = stage.group(0f,0f,0f)
        demo = stage.group(0f,0f,0f).apply { enabled=false }
        seed = demo.group(0f,0f,0f)
        joinery.piece(seed,"seed").root.units(0f,-.277f,0f)
        fruit = demo.group(0f,0f,0f)
        joinery.piece(fruit,"apple").root.units(0f,-.259f,0f)
        val safe = joinery.piece(demo,"safe")
        safe.root.at(g.VAULT_POS)
        lid = safe["lid"]
        val p = g.VAULT_POS
        glow = demo.placeGlb("target_aura_violet.glb",p.x,p.y+.049f,p.z,.14f)
        live
    }

    fun show(ms:Long) {
        if (!showing) {
            live.enabled = false
            demo.enabled = true
            showing = true
        }
        for ((day,house) in trees) {
            val k = motion.growth(day,ms)
            house.find("dry")?.enabled = k < .04f
            house["tree"].apply {
                enabled = k>.001f
                if (k>.001f) size(k)
            }
        }
        seed.at(motion.seed(ms))
        seed.turn(pitch=g.TABLE_PITCH)
        val k = motion.fruitSize(ms)
        fruit.enabled = k>.001f
        if (k>.001f) {
            fruit.at(motion.fruit(ms))
            val carry = g.ramp(g.between(ms,STORE.atMs,STORE.atMs+440)) *
                (1f-g.ramp(g.between(ms,OpeningMotion.LAND_MS-400,OpeningMotion.LAND_MS)))
            fruit.turn(pitch=g.TABLE_PITCH*(1f-carry),yaw=carry*ms*.082f)
            fruit.size(k*(1f+.17f*carry))
        }
        val closed = g.ramp(g.between(ms,KEEP.atMs-200,KEEP.atMs+230)) *
            (1f-g.ramp(g.between(ms,RETURN.atMs,RETURN.atMs+280)))
        lid.turn(pitch=g.mix(-109.61f,-81.3f,closed))
        glow?.enabled = ms in STORE.atMs..motion.LAND_MS
        if (closed>0f) glow?.size(.143f+.018f*kotlin.math.sin(ms*.005f))
    }

    fun hide():Boolean {
        if (!showing) return false
        demo.enabled = false
        live.enabled = true
        showing = false
        return true
    }
}

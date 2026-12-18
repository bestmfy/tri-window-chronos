package com.spaceapp.triwindowchronos.content

import android.content.Context
import android.util.Log
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelFormat
import com.spaceapp.triwindowchronos.Era
import com.spaceapp.triwindowchronos.RelayLevel
import com.spaceapp.triwindowchronos.RelayLevel.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

private const val DEG = 57.2957795f
private fun JSONArray.point() = WoodPoint(getDouble(0).toFloat(),getDouble(1).toFloat(),getDouble(2).toFloat())
private fun JSONObject.f(key: String, default: Float = 0f) = optDouble(key,default.toDouble()).toFloat()

/** Static batches belong to one moving frame only. Named pivots are kept outside those batches. */
private class FramePlan(val key: String, val at: WoodPoint, val angles: WoodPoint, val scale: Float) {
    class Model(val asset: String, val frame: WoodFrame, val height: Float, val hide: List<String>)
    val models = ArrayList<Model>()
    val parts = ArrayList<FramePlan>()
    val batches = linkedMapOf<String,VignetteMesh>()

    fun parse(list: JSONArray) {
        for (i in 0 until list.length()) parseOne(list.getJSONObject(i),null)
    }

    private fun parseOne(o: JSONObject,parent: WoodFrame?) {
        val name = o.optString("name","")
        val at = o.getJSONArray("at").point()
        val rot = WoodPoint(o.f("rx"),o.f("ry"),o.f("rz"))
        val scale = o.f("scale",1f)
        if (name.isNotBlank()) {
            val child = FramePlan(name,parent?.map(at) ?: at,rot,scale)
            parts += child
            child.emit(o,null)
        } else emit(o,WoodFrame(at,rot,scale,parent))
    }

    private fun emit(o: JSONObject, parent: WoodFrame?) {
        val kind = o.getString("kind")
        if (kind == "group") {
            val list = o.getJSONArray("kids")
            for (j in 0 until list.length()) parseOne(list.getJSONObject(j),parent)
            return
        }
        val frame = parent ?: WoodFrame()
        val size = o.getJSONArray("size")
        if (kind == "model") {
            val remove = o.optJSONArray("remove")
            models += Model(o.getString("assetId"),frame,size.getDouble(0).toFloat(),
                if (remove==null) emptyList() else List(remove.length()) { remove.getString(it) })
            return
        }
        val mat = o.getString("mat")
        val vertices = o.optJSONArray("points")
        batches.getOrPut(mat) { VignetteMesh() }.add(kind,frame,
            FloatArray(size.length()) { size.getDouble(it).toFloat() },
            o.optInt("segments",24),o.optBoolean("open",false),
            if (vertices==null) emptyList() else List(vertices.length()) { vertices.getJSONArray(it).point() })
    }
}

internal class Assembly(val root: Entity) {
    private val members = mutableMapOf<String,Entity>()
    fun attach(name: String, node: Entity) { check(members.put(name,node)==null) { "Duplicate moving part $name" } }
    operator fun get(name: String) = checkNotNull(members[name]) { "Missing moving part $name" }
    fun find(name: String) = members[name]
}

internal fun Entity.units(x:Float,y:Float,z:Float) = at(StageGeometry.pt(x,y,z))

/**
 * Native interpreter for the game's original Y-up wooden room layout. No browser, raster
 * stand-ins or imported UI. CPU geometry is prepared away from the UI thread. The scene owns
 * all uploaded batches, independent of the reusable GLB template cache.
 */
internal class Woodwork(private val context: Context, private val art: CabinScene) {
    private val g = StageGeometry
    private val books = mutableMapOf<String,JSONObject>()
    // Never attach this template directly. Its clones share material instances until release.
    private var source: Entity? = null
    private var templates: Map<String,Part> = emptyMap()
    private var disposed = false
    private class Part(val key:String,val at:WoodPoint,val rotation:WoodPoint,val scale:Float,
                       val node:String?,val glbs:List<FramePlan.Model>,val children:List<Part>)

    private fun read(book: String) = books.getOrPut(book) {
        context.assets.open("woodwork/$book.json").bufferedReader().use { JSONObject(it.readText()) }
    }

    private fun book(l:RelayLevel) = if (l==HUB) "tower" else l.name.lowercase()

    private fun pack(level: RelayLevel?): Pair<Map<String,Part>,ByteArray> {
        val buffer = WoodBuffer(read("objects").getJSONObject("paints"))
        fun group(plan: FramePlan): Part = Part(plan.key,plan.at,plan.angles,plan.scale,
            buffer.group(plan.batches),plan.models,plan.parts.map(::group))
        val parts = mutableMapOf<String,Part>()
        fun add(book:String,key:String) {
            val plan = FramePlan("",WoodPoint.ZERO,WoodPoint.ZERO,1f)
            plan.parse(read(book).getJSONArray(key))
            parts["${book}_$key"] = group(plan)
        }
        if (level == null) {
            for (l in RelayLevel.entries) if (l!=HUB) add(book(l),souvenirDay(l).ordinal.toString())
        } else {
            for (day in Era.entries) add(book(level),day.ordinal.toString())
            if (level==HUB) add("tower","home")
        }
        val pieces = buildSet {
            add("actor")
            if (level!=null) add("safe")
            if (level!=null && level!=HUB) add("link")
            if (level==ORCHARD) addAll(listOf("seed","horse"))
            if (level==GEAR) add("top")
            if (level==LIGHT) add("prism")
            if (level!=GEAR && level!=LIGHT) add("apple")
            if (level!=LIGHT && level!=ORCHARD) add("cup")
            if (level==null || level==GEAR || level==HUB) addAll(listOf("gear","cradle","ice"))
            if (level==null || level==LIGHT || level==HUB) addAll(listOf("socket","sun","target","mirror","blue"))
            if (level==HUB) addAll(listOf("hatch","seed"))
        }
        for (p in pieces) add("objects",p)
        return parts to buffer.stream()
    }

    /** Null selects the four keepsakes in the gallery. All Entity work stays on Main. */
    suspend fun prepare(level: RelayLevel?) {
        check(source == null)
        val (plans,bytes) = withContext(Dispatchers.Default) { pack(level) }
        if (disposed) return
        // Complete ownership transfer even if a tab change cancelled the loading coroutine.
        withContext(NonCancellable) {
            val scene = bytes.inputStream().use { Entity.loadSuspend(it,ModelFormat.GLTF) }
            if (disposed) scene.destroy()
            else {
                source = scene
                templates = plans
            }
        }
        currentCoroutineContext().ensureActive()
    }

    private suspend fun place(parent: Entity, root: Part, a: Assembly) {
        val base = if (root.key.isEmpty()) parent else with(art) {
            val p = root.at.vector(g.UNIT)
            parent.group(p.x,p.y,p.z).also { e ->
                if (root.rotation != WoodPoint.ZERO)
                    e.turn(root.rotation.x*DEG,root.rotation.y*DEG,root.rotation.z*DEG)
                if (root.scale!=1f) e.size(root.scale)
                a.attach(root.key,e)
            }
        }
        if (root.node != null) {
            val model = checkNotNull(source?.findEntity(root.node)) { "Missing rigid part ${root.node}" }
            val instance = model.clone(Entity.CloneOptions(recursive=true,shouldShareMaterialInstance=true))
            base.addChild(checkNotNull(instance) { "Could not copy ${root.node}" })
        }
        for (obj in root.glbs) {
            val pose = obj.frame
            val p = pose.map(WoodPoint.ZERO).vector(g.UNIT)
            val original = books.getValue("objects").getJSONObject("heights").f(obj.asset)
            val file = obj.asset.replace('-','_')+".glb"
            val model = with(art) { base.placeGlb(file,p.x,p.y,p.z,g.UNIT*obj.height*pose.scale/original) }
            if (model==null) {
                Log.w("ChronosStage","Unavailable model $file")
                continue
            }
            if (pose.angles!=WoodPoint.ZERO) model.turn(pose.angles.x*DEG,pose.angles.y*DEG,pose.angles.z*DEG)
            for (node in obj.hide) model.findEntity(node)?.enabled = false
        }
        for (child in root.children) place(base,child,a)
    }

    private suspend fun assemble(parent:Entity,book:String,key:String):Assembly {
        val graph = templates.getValue("${book}_$key")
        val node = with(art) { parent.group(0f,0f,0f) }
        return Assembly(node).also { place(node,graph,it) }
    }
    suspend fun piece(parent:Entity,id:String) = assemble(parent,"objects",id)
    suspend fun house(parent:Entity,l: RelayLevel,d: Era) =
        assemble(parent,book(l),d.ordinal.toString())
    suspend fun home(parent:Entity) = assemble(parent,"tower","home")
    fun release() {
        templates = emptyMap()
        source?.destroy()
        source = null
    }
    fun destroy() {
        disposed = true
        release()
    }
}

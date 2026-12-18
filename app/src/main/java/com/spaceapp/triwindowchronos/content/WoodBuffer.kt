package com.spaceapp.triwindowchronos.content

import com.pico.spatial.core.math.Vector3
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.pow

/**
 * One transient glTF input stream for the native renderer per stage. A separate synchronous
 * MeshResource upload for every colour can stall a cold headset for many display frames.
 * A mesh here is one rigid piece. Its primitives keep their original enamel/wood finishes.
 * Positions are already in metres and local to the hinge. No files or textures are written.
 */
internal class WoodBuffer(private val paints: JSONObject) {
    private val geometry = ByteArrayOutputStream(512 * 1024)
    private val nodes = JSONArray()
    private val meshes = JSONArray()
    private val views = JSONArray()
    private val accessors = JSONArray()
    private val materials = JSONArray()
    private val inks = mutableMapOf<String,Int>()
    private fun JSONArray.appendIndex(value: JSONObject): Int = length().also { put(value) }
    private fun vec(a: Float, b: Float, c: Float) = JSONArray().put(a.toDouble()).put(b.toDouble()).put(c.toDouble())

    private fun paint(name: String): Int = inks.getOrPut(name) {
        val ink = paints.getJSONObject(name)
        val color = ink.getString("hex").removePrefix("#").toInt(16)
        val alpha = ink.optDouble("opacity",1.0)
        val glow = (.067 + ink.optDouble("emissive",0.0)*.84).toFloat()
        fun tint(gain: Float): JSONArray {
            fun channel(offset: Int) = ((((color shr offset) and 255)/255f).pow(1.93f)*gain).coerceIn(0f,1f)
            return vec(channel(16),channel(8),channel(0))
        }
        val pbr = JSONObject()
            .put("baseColorFactor",tint(1.08f).put(alpha))
            .put("metallicFactor",ink.optDouble("metalness",0.0)*.82)
            .put("roughnessFactor",ink.optDouble("roughness",.68))
        materials.appendIndex(JSONObject().put("name",name).put("pbrMetallicRoughness",pbr)
            .put("emissiveFactor",tint(glow)).put("alphaMode",if (alpha<1.0) "BLEND" else "OPAQUE"))
    }

    private fun view(bytes: ByteBuffer, target: Int): Int {
        val index = views.appendIndex(JSONObject().put("buffer",0).put("byteOffset",geometry.size())
            .put("byteLength",bytes.position()).put("target",target))
        geometry.write(bytes.array(),0,bytes.position())
        while (geometry.size()%4 != 0) geometry.write(0)
        return index
    }

    private fun triples(points: List<Vector3>, position: Boolean): Int {
        val bytes = ByteBuffer.allocate(points.size*12).order(ByteOrder.LITTLE_ENDIAN)
        var lx = Float.POSITIVE_INFINITY
        var ly = lx
        var lz = lx
        var hx = -lx
        var hy = hx
        var hz = hx
        for (p in points) {
            bytes.putFloat(p.x).putFloat(p.y).putFloat(p.z)
            if (position) {
                lx = minOf(lx,p.x)
                ly = minOf(ly,p.y)
                lz = minOf(lz,p.z)
                hx = maxOf(hx,p.x)
                hy = maxOf(hy,p.y)
                hz = maxOf(hz,p.z)
            }
        }
        val record = JSONObject().put("bufferView",view(bytes,34962)).put("componentType",5126)
            .put("count",points.size).put("type","VEC3")
        if (position) record.put("min",vec(lx,ly,lz)).put("max",vec(hx,hy,hz))
        return accessors.appendIndex(record)
    }

    private fun elements(triangles: List<Int>, vertexCount: Int): Int {
        val compact = vertexCount <= 65535
        val bytes = ByteBuffer.allocate(triangles.size * (if (compact) 2 else 4)).order(ByteOrder.LITTLE_ENDIAN)
        for (i in triangles) if (compact) bytes.putShort(i.toShort()) else bytes.putInt(i)
        return accessors.appendIndex(JSONObject().put("bufferView",view(bytes,34963))
            .put("componentType",if (compact) 5123 else 5125).put("count",triangles.size).put("type","SCALAR"))
    }

    fun group(parts: Map<String,VignetteMesh>): String? {
        val primitives = JSONArray()
        for ((name,batch) in parts) {
            if (batch.triangles == 0) continue
            val mesh = batch.model()
            val attributes = JSONObject().put("POSITION",triples(mesh.positions,true))
                .put("NORMAL",triples(checkNotNull(mesh.normals),false))
            primitives.put(JSONObject().put("attributes",attributes)
                .put("indices",elements(mesh.triangleIndices,batch.vertexCount)).put("material",paint(name)))
        }
        if (primitives.length()==0) return null
        val id = "workpiece_${nodes.length()}"
        val mesh = meshes.appendIndex(JSONObject().put("primitives",primitives))
        nodes.put(JSONObject().put("name",id).put("mesh",mesh))
        return id
    }

    fun stream(): ByteArray {
        val roots = JSONArray()
        repeat(nodes.length()) { roots.put(it) }
        val header = JSONObject().put("asset",JSONObject().put("version","2.0"))
            .put("scene",0).put("scenes",JSONArray().put(JSONObject().put("nodes",roots)))
            .put("nodes",nodes).put("meshes",meshes).put("materials",materials)
            .put("buffers",JSONArray().put(JSONObject().put("byteLength",geometry.size())))
            .put("bufferViews",views).put("accessors",accessors).toString().toByteArray()
        val jsonLength = (header.size+3) and -4
        val length = 28+jsonLength+geometry.size()
        val out = ByteBuffer.allocate(length).order(ByteOrder.LITTLE_ENDIAN)
        out.putInt(0x46546c67).putInt(2).putInt(length)
        out.putInt(jsonLength).putInt(0x4e4f534a).put(header)
        while (out.position()%4 != 0) out.put(0x20.toByte())
        out.putInt(geometry.size()).putInt(0x004e4942).put(geometry.toByteArray())
        return out.array()
    }
}

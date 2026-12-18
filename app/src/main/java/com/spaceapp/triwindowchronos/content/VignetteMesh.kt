package com.spaceapp.triwindowchronos.content

import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.math.Vector3
import kotlin.math.*

/**
 * The wooden theatre uses the coordinates from the playable design. All joinery sharing
 * a paint and a moving parent becomes one indexed surface. Small nail heads do not need
 * the tessellation of a hand-sized pulley. Work in the design's Y-up space until upload.
 */
internal data class WoodPoint(val x: Float, val y: Float, val z: Float) {
    operator fun plus(o: WoodPoint) = WoodPoint(x+o.x,y+o.y,z+o.z)
    operator fun minus(o: WoodPoint) = WoodPoint(x-o.x,y-o.y,z-o.z)
    operator fun times(k: Float) = WoodPoint(x*k,y*k,z*k)
    operator fun unaryMinus() = this * -1f
    infix fun dot(o: WoodPoint) = x*o.x+y*o.y+z*o.z
    infix fun cross(o: WoodPoint) = WoodPoint(y*o.z-z*o.y,z*o.x-x*o.z,x*o.y-y*o.x)
    fun unit(): WoodPoint {
        val n = this dot this
        return if (n < 1e-13f) UP else this*(1f/sqrt(n))
    }
    fun vector(s: Float=1f) = Vector3(x*s,y*s,z*s)
    companion object {
        val ZERO = WoodPoint(0f,0f,0f)
        val UP = WoodPoint(0f,1f,0f)
        val RIGHT = WoodPoint(1f,0f,0f)
        val FRONT = WoodPoint(0f,0f,1f)
    }
}

private const val tau = 6.283185307f
internal class WoodFrame(
    val at: WoodPoint = WoodPoint.ZERO,
    val angles: WoodPoint = WoodPoint.ZERO,
    val scale: Float = 1f,
    private val parent: WoodFrame? = null,
) {
    private val sx = sin(angles.x)
    private val cx = cos(angles.x)
    private val sy = sin(angles.y)
    private val cy = cos(angles.y)
    private val sz = sin(angles.z)
    private val cz = cos(angles.z)
    private fun rotate(v: WoodPoint): WoodPoint {
        if (angles == WoodPoint.ZERO) return v
        val a = v.x*cz-v.y*sz
        val b = v.x*sz+v.y*cz
        val c = v.z*cy-a*sy
        return WoodPoint(a*cy+v.z*sy,b*cx-c*sx,c*cx+b*sx)
    }
    fun map(v: WoodPoint): WoodPoint {
        val p = at+rotate(v)*scale
        return parent?.map(p) ?: p
    }
    fun normal(v: WoodPoint): WoodPoint {
        val n = rotate(v)
        return parent?.normal(n) ?: n
    }
}

internal class VignetteMesh {
    private val vertices = ArrayList<Vector3>()
    private val normals = ArrayList<Vector3>()
    private val indices = ArrayList<Int>()
    private val x = WoodPoint.RIGHT
    private val y = WoodPoint.UP
    private val z = WoodPoint.FRONT
    private var basis = WoodFrame()
    val vertexCount get() = vertices.size
    val triangles get() = indices.size/3

    fun model() = MeshModel(positions=vertices,triangleIndices=indices,normals=normals)

    private fun vertex(at: WoodPoint, n: WoodPoint): Int {
        val index = vertices.size
        vertices.add(basis.map(at).vector(StageGeometry.UNIT))
        normals.add(basis.normal(n).vector())
        return index
    }

    // Orient each triangle by its own supplied normal. Supports mirrored box faces and either cap.
    private fun tri(a: Int,b: Int,c: Int) {
        val p = vertices[a]
        val q = vertices[b]
        val r = vertices[c]
        val n = normals[a]
        val ux = q.x-p.x
        val uy = q.y-p.y
        val uz = q.z-p.z
        val vx = r.x-p.x
        val vy = r.y-p.y
        val vz = r.z-p.z
        val facing = (uy*vz-uz*vy)*n.x+(uz*vx-ux*vz)*n.y+(ux*vy-uy*vx)*n.z
        if (abs(facing) < 1e-14f) return
        indices.add(a)
        indices.add(if (facing > 0) b else c)
        indices.add(if (facing > 0) c else b)
    }
    private fun quad(a: Int,b: Int,c: Int,d: Int) {
        tri(a,b,c)
        tri(a,c,d)
    }
    private fun face(a: WoodPoint,b: WoodPoint,c: WoodPoint,d: WoodPoint,n: WoodPoint) =
        quad(vertex(a,n),vertex(b,n),vertex(c,n),vertex(d,n))

    fun add(kind: String, frame: WoodFrame, size: FloatArray, segments: Int, open: Boolean, points: List<WoodPoint>) {
        basis = frame
        val a = size[0]
        val b = size.getOrNull(1) ?: 0f
        val c = size.getOrNull(2) ?: 0f
        val d = size.getOrNull(3) ?: 0f
        when (kind) {
            "block" -> block(a,b,c,d)
            "round" -> ellipse(a,b,c)
            "rim" -> torus(a,b)
            "taper" -> taper(a,b,c,segments,open)
            "pipe" -> pipe(points,a)
            "gable" -> polygon(listOf(x*(-a/2),y*b,x*(a/2)),c,0f,false)
            "star" -> polygon(List(10) { i ->
                val ang = tau*i/10f
                WoodPoint(sin(ang),cos(ang),0f)*(if (i%2 == 0) a else b)
            },c,0f,false)
            "gear" -> {
                val part = tau/b
                val outer = ArrayList<WoodPoint>()
                for (i in 0 until b.toInt()) {
                    for (f in floatArrayOf(-.26f,-.164f,.164f,.26f)) {
                        val ang = (i+f)*part
                        outer.add(WoodPoint(cos(ang),sin(ang),0f)*(a + if (abs(f)<.2f) .94f*d else -d))
                    }
                }
                polygon(outer,c,a*.638f,true)
            }
            else -> error("Unknown woodwork primitive $kind")
        }
    }

    private fun block(w:Float,h:Float,d:Float,fillet:Float) {
        val small = minOf(w,h,d)
        val bevel = if (small < .065f || fillet < .011f) 0f else min(fillet,small*.44f)
        fun side(n: WoodPoint,u: WoodPoint,v: WoodPoint,a: Float,b: Float,c:Float) {
            val origin = n*(a/2)
            val half = u*(b/2)
            val high = v*(c/2)
            if (bevel == 0f) {
                face(origin-half-high,origin+half-high,origin+half+high,origin-half+high,n)
                return
            }
            val start = vertices.size
            val cu = b/2-bevel
            val cv = c/2-bevel
            val anchor = origin - n*bevel
            for (j in 0..3) for (i in 0..3) {
                val du = if (i<2) -cu else cu
                val dv = if (j<2) -cv else cv
                val normal = (n+u*(if(i==0) -1f else if(i==3) 1f else 0f)+
                    v*(if(j==0) -1f else if(j==3) 1f else 0f)).unit()
                val k = vertex(anchor+u*du+v*dv+normal*bevel,normal)
                if (i>0 && j>0) quad(k-5,k-4,k,k-1)
            }
            check(vertices.size == start+16)
        }
        for (s in listOf(1f,-1f)) {
            side(x*s,y,z,w,h,d)
            side(y*s,x,z,h,w,d)
            side(z*s,x,y,d,w,h)
        }
    }

    private fun strip(start: Int, count: Int) {
        for (i in 0 until count) {
            val a = start+i
            val b = start+(i+1)%count
            quad(a,b,b+count,a+count)
        }
    }

    private fun ellipse(a:Float,b:Float,c:Float) {
        val radius = maxOf(a,b,c)
        val m = if (radius>.13f) 14 else if (radius>.056f) 10 else 7
        val bands = if (m>10) 8 else 5
        val start = vertices.size
        for (j in 0..bands) {
            val phi = tau*(j.toFloat()/bands-.5f)*.5f
            for (i in 0 until m) {
                val t = tau*i/m
                val u = cos(phi)*cos(t)
                val v = sin(phi)
                val w = cos(phi)*sin(t)
                vertex(WoodPoint(u*a,v*b,w*c),WoodPoint(u/a,v/b,w/c).unit())
            }
            if (j>0) strip(start+(j-1)*m,m)
        }
    }

    private fun taper(top: Float,bottom: Float,h:Float,segments:Int,open:Boolean) {
        val radius = max(top,bottom)
        val n = min(segments,when {radius>.39f -> 28; radius>.149f -> 19; radius>.06f -> 13; else -> 8}).coerceAtLeast(3)
        val rings = vertices.size
        for (k in 0..1) for (i in 0 until n) {
            val t = tau*i/n
            val radial = WoodPoint(sin(t),0f,cos(t))
            val normal = (radial*h+y*(bottom-top)).unit()
            vertex(radial*(if (k==0) bottom else top)+y*((k-.5f)*h),normal)
        }
        strip(rings,n)
        if (!open) for (k in 0..1) {
            val cap = y*((k-.5f)*h)
            val r = if (k==0) bottom else top
            if (r <= 0f) continue
            val normal = if (k==0) -y else y
            val root = vertices.size
            for (i in 0 until n) {
                val t = tau*i/n
                val p = vertex(cap+WoodPoint(sin(t)*r,0f,cos(t)*r),normal)
                if (i>1) tri(root,p-1,p)
            }
        }
    }

    private fun torus(a:Float,b:Float) {
        val n = if (a>.26f) 28 else if (a>.09f) 19 else 12
        val sides = if (b>.026f) 7 else 5
        val start = vertices.size
        for (i in 0..n) {
            val t = tau*i/n
            val radial = WoodPoint(cos(t),sin(t),0f)
            for (j in 0 until sides) {
                val phi = tau*j/sides
                val normal = radial*cos(phi)+z*sin(phi)
                vertex(radial*a+normal*b,normal)
            }
            if (i>0) strip(start+(i-1)*sides,sides)
        }
    }

    private fun pipe(points: List<WoodPoint>,r:Float) {
        check(points.size>1)
        val samples = ArrayList<WoodPoint>()
        for (i in 0 until points.lastIndex) {
            val a = points[max(0,i-1)]
            val b = points[i]
            val c = points[i+1]
            val d = points[min(points.lastIndex,i+2)]
            val count = if (points.size==2) 1 else 4
            for (k in 0 until count) {
                val t = k.toFloat()/count
                samples.add(b+((c-a)*t+(a*2f-b*5f+c*4f-d)*(t*t)+(b*3f-a-c*3f+d)*(t*t*t))*.5f)
            }
        }
        samples.add(points.last())
        val sides = if (r>.045f) 9 else 6
        val start = vertices.size
        var axis = z
        for ((i,p) in samples.withIndex()) {
            val along = (samples[min(i+1,samples.lastIndex)]-samples[max(0,i-1)]).unit()
            if (abs(along dot axis)>.95f) axis = if (abs(along.x)<.8f) x else y
            val up = (along cross axis).unit()
            axis = (up cross along).unit()
            for (j in 0 until sides) {
                val t = tau*j/sides
                val normal = axis*cos(t)+up*sin(t)
                vertex(p+normal*r,normal)
            }
            if (i>0) strip(start+(i-1)*sides,sides)
        }
    }

    private fun polygon(rim: List<WoodPoint>,depth:Float,hole:Float,centered:Boolean) {
        val z0 = if (centered) -.5f*depth else 0f
        val lo = z*z0
        val hi = z*(z0+depth)
        val mid = rim.reduce { a,b -> a+b }*(1f/rim.size)
        val clockwise = ((rim[0]-mid) cross (rim[1]-mid)).z < 0
        for ((i,a) in rim.withIndex()) {
            val b = rim[(i+1)%rim.size]
            val axis = if (clockwise) -z else z
            val outer = ((b-a) cross axis).unit()
            face(a+lo,b+lo,b+hi,a+hi,outer)
            if (hole>0f) {
                val p = a.unit()*hole
                val q = b.unit()*hole
                face(p+lo,q+lo,q+hi,p+hi,((q-p) cross -axis).unit())
                face(a+lo,b+lo,q+lo,p+lo,-z)
                face(a+hi,b+hi,q+hi,p+hi,z)
            } else {
                tri(vertex(a+lo,-z),vertex(b+lo,-z),vertex(mid+lo,-z))
                tri(vertex(a+hi,z),vertex(b+hi,z),vertex(mid+hi,z))
            }
        }
    }
}

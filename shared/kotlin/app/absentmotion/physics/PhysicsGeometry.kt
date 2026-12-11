package app.absentmotion.physics

import kotlin.math.*

internal data class PVertex(val x:Double,val y:Double)
internal enum class ColliderMode { Bounds, Hull, Detailed }
internal data class PhysicsContour(val points:List<PVertex>,val hole:Boolean=false)
internal data class PhysicsMesh(val parts:List<List<PVertex>>,val fallback:Boolean=false) {
    val centre: PVertex by lazy {
        var area=0.0;var x=0.0;var y=0.0
        for(part in parts) for(i in part.indices) {
            val p=part[i];val q=part[(i+1)%part.size];val cross=p.x*q.y-q.x*p.y
            area+=cross; x+=(p.x+q.x)*cross; y+=(p.y+q.y)*cross
        }
        if(abs(area)<1e-12) PVertex(0.0,0.0) else PVertex(x/(3*area),y/(3*area))
    }
    val edges: List<Pair<PVertex,PVertex>> by lazy {
        val edges=mutableSetOf<Pair<PVertex,PVertex>>()
        val horizontal=mutableMapOf<Double,MutableList<Double>>()
        for(part in parts) for(i in part.indices) {
            val a=part[i];val b=part[(i+1)%part.size]
            if(abs(a.y-b.y)<1e-8) horizontal.getOrPut(a.y){mutableListOf()}.apply { add(a.x);add(b.x) }
            else { val edge=if(a.y<b.y) a to b else b to a;if(!edges.add(edge)) edges.remove(edge) }
        }
        for((y,ends) in horizontal) for(pair in ends.sorted().chunked(2)) if(pair.size==2 && pair[1]-pair[0]>1e-8)
            edges+=PVertex(pair[0],y) to PVertex(pair[1],y)
        edges.toList()
    }
    fun contains(x:Double,y:Double) = parts.any { poly ->
        val p=PVertex(x,y)
        poly.indices.all { i -> turn(poly[i],poly[(i+1)%poly.size],p) >= -1e-9 }
    }
}
private fun turn(a:PVertex,b:PVertex,c:PVertex) = (b.x-a.x)*(c.y-a.y)-(b.y-a.y)*(c.x-a.x)
internal fun polyArea(poly:List<PVertex>) = abs(poly.indices.sumOf { i -> val a=poly[i];val b=poly[(i+1)%poly.size];a.x*b.y-b.x*a.y })/2

private data class MeshEdge(val a:PVertex,val b:PVertex,val ring:Int) {
    fun x(y:Double)=a.x+(y-a.y)*(b.x-a.x)/(b.y-a.y)
}
private fun hull(points:List<PVertex>):List<PVertex> {
    val sorted=points.distinct().sortedWith(compareBy<PVertex>{it.x}.thenBy { it.y })
    fun half(input:List<PVertex>):List<PVertex> {
        val out=ArrayList<PVertex>()
        for (p in input) { while(out.size>=2 && turn(out[out.size-2],out.last(),p)<=1e-9) out.removeAt(out.lastIndex); out+=p }
        return out
    }
    return if(sorted.size<3) emptyList() else half(sorted).dropLast(1)+half(sorted.asReversed()).dropLast(1)
}
internal fun physicsMesh(contours:List<PhysicsContour>,mode:ColliderMode,precision:Int):PhysicsMesh? {
    val points=contours.flatMap { it.points }
    if(points.size<3 || points.any { !validPhysicsPose(it.x,false) || !validPhysicsPose(it.y,false) }) return null
    val l=points.minOf { it.x };val r=points.maxOf { it.x };val t=points.minOf { it.y };val b=points.maxOf { it.y }
    if(r-l<1e-7 || b-t<1e-7) return null
    val box=listOf(PVertex(l,t),PVertex(r,t),PVertex(r,b),PVertex(l,b))
    val budget=128*precision.coerceIn(1,4)
    fun simple(fallback:Boolean):PhysicsMesh {
        val polygon=if(points.size<=budget*4 && mode!=ColliderMode.Bounds) hull(points) else box
        return PhysicsMesh(listOf(if(polygon.size in 3..64) polygon else box),fallback || mode==ColliderMode.Hull && (points.size>budget*4 || polygon.size !in 3..64))
    }
    if(mode!=ColliderMode.Detailed || points.size>budget) return simple(mode==ColliderMode.Detailed)
    val edges=contours.flatMapIndexed { j,c -> c.points.indices.mapNotNull { i ->
        val a=c.points[i]; val v=c.points[(i+1)%c.points.size]; if(a==v) null else MeshEdge(a,v,j)
    } }
    val breaks=points.mapTo(sortedSetOf()) { it.y }
    for(i in edges.indices) for(j in i+1 until edges.size) {
        val e=edges[i];val f=edges[j]
        val ux=e.b.x-e.a.x;val uy=e.b.y-e.a.y;val vx=f.b.x-f.a.x;val vy=f.b.y-f.a.y
        val den=ux*vy-uy*vx
        if(abs(den)<1e-9) continue
        val dx=f.a.x-e.a.x;val dy=f.a.y-e.a.y
        val u=(dx*vy-dy*vx)/den;val v=(dx*uy-dy*ux)/den
        if(u>1e-9 && u<1-1e-9 && v>1e-9 && v<1-1e-9) {
            if(e.ring==f.ring) return simple(true)
            breaks+=e.a.y+u*uy
            if(breaks.size>budget*2) return simple(true)
        }
    }
    val pieces=mutableListOf<List<PVertex>>()
    for((lo,hi) in breaks.zipWithNext()) {
        if(hi-lo<1e-8) continue
        val mid=(lo+hi)/2
        val crossings=edges.filter { mid>min(it.a.y,it.b.y) && mid<max(it.a.y,it.b.y) }.sortedBy { it.x(mid) }
        val inside=BooleanArray(contours.size)
        var positive=0;var negative=0;var left:MeshEdge?=null;var i=0
        while(i<crossings.size) {
            val edge=crossings[i];val at=edge.x(mid);val was=positive>0 && negative==0
            while(i<crossings.size && abs(crossings[i].x(mid)-at)<1e-8) {
                val ring=crossings[i++].ring
                inside[ring]=!inside[ring]
                val delta=if(inside[ring]) 1 else -1
                if(contours[ring].hole) negative+=delta else positive+=delta
            }
            val filled=positive>0 && negative==0
            if(!was && filled) left=edge
            else if(was && !filled && left!=null) {
                val poly=hull(listOf(PVertex(left.x(lo),lo),PVertex(edge.x(lo),lo),PVertex(edge.x(hi),hi),PVertex(left.x(hi),hi)))
                if(poly.size>=3 && polyArea(poly)>1e-8) pieces+=poly
                if(pieces.size>budget) return simple(true)
                left=null
            }
        }
    }
    return if(pieces.isEmpty()) null else PhysicsMesh(pieces)
}

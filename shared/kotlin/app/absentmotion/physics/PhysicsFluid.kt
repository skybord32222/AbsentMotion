package app.absentmotion.physics

import kotlin.math.*
import org.dyn4j.geometry.Circle
import org.dyn4j.geometry.Convex
import org.dyn4j.geometry.Polygon
import org.dyn4j.geometry.Vector2

internal data class FluidSettings(val enabled:Boolean=false,val density:Double=1.0,val drag:Double=1.0,val lift:Double=0.0) {
    init { require(density.isFinite() && density in 0.001..10000.0 && drag.isFinite() && drag in 0.0..100.0 && lift.isFinite() && lift in 0.0..100.0) }
}
internal data class WetArea(val area:Double,val x:Double,val y:Double)
internal fun fluidOutline(shape:Convex):List<Vector2> = when(shape) {
    is Polygon -> shape.vertices.map { it.copy() }
    is Circle -> List(64) { i -> val a=i*2.0*Math.PI/64;Vector2(shape.center.x+shape.radius*cos(a),shape.center.y+shape.radius*sin(a)) }
    else -> emptyList()
}
internal fun wetIntersection(subject:List<Vector2>,clip:List<Vector2>,visit:()->Unit):WetArea? {
    if(subject.size<3 || clip.size<3) return null
    var points=subject
    for(i in clip.indices) {
        visit()
        val a=clip[i];val b=clip[(i+1)%clip.size];val dx=b.x-a.x;val dy=b.y-a.y
        fun side(p:Vector2)=dx*(p.y-a.y)-dy*(p.x-a.x)
        val next=ArrayList<Vector2>()
        if(points.isEmpty()) return null
        var prev=points.last();var prevSide=side(prev)
        for(p in points) {
            visit()
            val d=side(p)
            if((d>=0)!=(prevSide>=0)) {
                val f=prevSide/(prevSide-d)
                next+=Vector2(prev.x+(p.x-prev.x)*f,prev.y+(p.y-prev.y)*f)
            }
            if(d>=0) next+=p
            prev=p;prevSide=d
        }
        points=next
    }
    if(points.size<3) return null
    val base=points.first()
    var twice=0.0;var mx=0.0;var my=0.0
    for(i in 1 until points.lastIndex) {
        val b=points[i];val c=points[i+1]
        val x=b.x-base.x;val y=b.y-base.y;val u=c.x-base.x;val v=c.y-base.y
        val cross=x*v-y*u
        twice+=cross;mx+=(x+u)*cross;my+=(y+v)*cross
    }
    if(twice<=1e-14) return null
    return WetArea(twice/2,base.x+mx/(3*twice),base.y+my/(3*twice))
}

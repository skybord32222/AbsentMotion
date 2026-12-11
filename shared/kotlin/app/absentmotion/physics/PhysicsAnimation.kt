package app.absentmotion.physics

import app.absentmotion.model.Easing
import kotlin.math.*

internal enum class PhysicsCurve { Linear, Smooth, Hold }
internal data class PhysicsKey(val frame:Int,val value:Double,val curve:PhysicsCurve=PhysicsCurve.Linear)
internal typealias PhysicsTracks=Map<PhysicsProperty,List<PhysicsKey>>
internal enum class PhysicsProperty(val low:Double,val high:Double,val world:Boolean=false,val discrete:Boolean=false) {
    Density(0.001,10000.0,false),
    Friction(0.0,10.0,false),
    Bounce(0.0,1.0,false),
    LinearDrag(0.0,100.0,false),
    AngularDrag(0.0,100.0,false),
    BodyGravity(-100.0,100.0,false),
    Tension(0.0,60.0,false),
    Damping(0.0,4.0,false),
    MagneticStrength(0.0,1000.0,false),
    MagneticRange(0.0,10000000.0,false),
    FluidDensity(0.001,10000.0,false),
    FluidDrag(0.0,100.0,false),
    FluidLift(0.0,100.0,false),
    Fixed(0.0,1.0,false,true),
    Mode(0.0,2.0,false,true),
    Group(0.0,4.0,false,true),
    Mask(0.0,31.0,false,true),
    Gravity(0.0,1000.0,true),
    Direction(-36000.0,36000.0,true),
    Response(0.0,1.0,true,true),
    ;
    fun valid(value:Double)=value.isFinite() && value in low..high && (!discrete || floor(value)==value)
}
private const val MAX_TRACK_KEYS=16000
internal fun validTracks(tracks:PhysicsTracks,world:Boolean)=tracks.all { (p,keys) ->
    p.world==world && keys.isNotEmpty() && keys.size<=MAX_TRACK_KEYS && keys.all { it.frame>=0 && p.valid(it.value) } &&
        keys.indices.drop(1).all { keys[it].frame>keys[it-1].frame }
}
internal fun PhysicsTracks.putKey(p:PhysicsProperty,k:PhysicsKey):PhysicsTracks {
    require(k.frame>=0 && p.valid(k.value))
    val existing=this[p].orEmpty()
    if(existing.size>=MAX_TRACK_KEYS && existing.binarySearchBy(k.frame) { it.frame }<0) return this
    return this + (p to (existing.filterNot { it.frame==k.frame }+k).sortedBy { it.frame })
}
internal fun PhysicsTracks.deleteKey(p:PhysicsProperty,f:Int):PhysicsTracks {
    val remaining=this[p].orEmpty().filterNot { it.frame==f }
    return if(remaining.isEmpty()) this-p else this+(p to remaining)
}
internal fun PhysicsTracks.resetKeys(p:PhysicsProperty)=this-p
internal fun PhysicsTracks.moveKey(p:PhysicsProperty,from:Int,to:Int):PhysicsTracks {
    val k=this[p]?.firstOrNull { it.frame==from } ?: return this
    require(to==from || this[p].orEmpty().none { it.frame==to })
    return deleteKey(p,from).putKey(p,k.copy(frame=to))
}
private val physicsEase=Easing("cubicBezier",listOf(0.42f,0f,0.58f,1f))
internal fun List<PhysicsKey>.sample(p:PhysicsProperty,time:Double):Double {
    if(time<=first().frame)return first().value
    if(time>=last().frame)return last().value
    var lo=0;var hi=lastIndex
    while(hi-lo>1) { val m=(lo+hi)/2;if(get(m).frame<=time)lo=m else hi=m }
    val a=get(lo);val b=get(hi)
    if(p.discrete || b.curve==PhysicsCurve.Hold)return a.value
    val u=(time-a.frame)/(b.frame-a.frame)
    val factor=if(b.curve==PhysicsCurve.Smooth) physicsEase.at(u.toFloat()).toDouble() else u
    val d=if(p==PhysicsProperty.Direction) Math.IEEEremainder(b.value-a.value,360.0) else b.value-a.value
    return (a.value+factor*d).coerceIn(p.low,p.high)
}
internal fun BodySettings.value(p:PhysicsProperty):Double=when(p) {
    PhysicsProperty.Density -> density
    PhysicsProperty.Friction -> friction
    PhysicsProperty.Bounce -> bounce
    PhysicsProperty.LinearDrag -> linearDrag
    PhysicsProperty.AngularDrag -> angularDrag
    PhysicsProperty.BodyGravity -> gravityScale
    PhysicsProperty.Tension -> tension
    PhysicsProperty.Damping -> damping
    PhysicsProperty.MagneticStrength -> fields.strength
    PhysicsProperty.MagneticRange -> fields.reach
    PhysicsProperty.FluidDensity -> fluid.density
    PhysicsProperty.FluidDrag -> fluid.drag
    PhysicsProperty.FluidLift -> fluid.lift
    PhysicsProperty.Fixed -> if(fixedRotation) 1.0 else 0.0
    PhysicsProperty.Mode -> mode.ordinal.toDouble()
    PhysicsProperty.Group -> group.toDouble()
    PhysicsProperty.Mask -> mask.toDouble()
    else -> error("Wrong property scope")
}
internal fun BodySettings.set(p:PhysicsProperty,v:Double):BodySettings {
    require(p.valid(v))
    return when(p) {
        PhysicsProperty.Density -> copy(density=v)
        PhysicsProperty.Friction -> copy(friction=v)
        PhysicsProperty.Bounce -> copy(bounce=v)
        PhysicsProperty.LinearDrag -> copy(linearDrag=v)
        PhysicsProperty.AngularDrag -> copy(angularDrag=v)
        PhysicsProperty.BodyGravity -> copy(gravityScale=v)
        PhysicsProperty.Tension -> copy(tension=v)
        PhysicsProperty.Damping -> copy(damping=v)
        PhysicsProperty.MagneticStrength -> copy(fields=fields.copy(strength=v))
        PhysicsProperty.MagneticRange -> copy(fields=fields.copy(reach=v))
        PhysicsProperty.FluidDensity -> copy(fluid=fluid.copy(density=v))
        PhysicsProperty.FluidDrag -> copy(fluid=fluid.copy(drag=v))
        PhysicsProperty.FluidLift -> copy(fluid=fluid.copy(lift=v))
        PhysicsProperty.Fixed -> copy(fixedRotation=v!=0.0)
        PhysicsProperty.Mode -> copy(mode=CollisionMode.entries[v.toInt()])
        PhysicsProperty.Group -> copy(group=v.toInt())
        PhysicsProperty.Mask -> copy(mask=v.toInt())
        else -> error("Wrong property scope")
    }
}
internal fun BodySettings.at(time:Double):BodySettings = if(keys.isEmpty()) this else keys.entries.fold(copy(keys=emptyMap())) { settings,(p,track) -> settings.set(p,track.sample(p,time)) }
internal fun WorldSettings.value(p:PhysicsProperty):Double=when(p) {
    PhysicsProperty.Gravity -> gravity
    PhysicsProperty.Direction -> direction
    PhysicsProperty.Response -> if(response) 1.0 else 0.0
    else -> error("Wrong property scope")
}
internal fun WorldSettings.set(p:PhysicsProperty,v:Double):WorldSettings {
    require(p.valid(v))
    return when(p) {
        PhysicsProperty.Gravity -> copy(gravity=v)
        PhysicsProperty.Direction -> copy(direction=v)
        PhysicsProperty.Response -> copy(response=v!=0.0)
        else -> error("Wrong property scope")
    }
}
internal fun WorldSettings.at(time:Double):WorldSettings = if(keys.isEmpty()) this else keys.entries.fold(copy(keys=emptyMap())) { settings,(p,track) -> settings.set(p,track.sample(p,time)) }

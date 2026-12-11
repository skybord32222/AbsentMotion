package app.absentmotion.physics

internal enum class VelocitySource { OwnInitial, OwnCurrent, DestinationInitial, DestinationCurrent }
internal data class JumpSettings(val enabled:Boolean=false,val begin:Boolean=true,val target:Long?=null,val initialPosition:Boolean=false,
    val linear:VelocitySource=VelocitySource.OwnCurrent,val angular:VelocitySource=VelocitySource.OwnCurrent,
    val factor:Double=1.0,val resetRotation:Boolean=false) {
    init { require(factor.isFinite() && factor in -100.0..100.0) }
}
internal data class PortalSettings(val enabled:Boolean=false,val target:Long?=null,val invert:Boolean=false)
internal data class PortalMotion(val x:Double,val y:Double,val angle:Double,val vx:Double,val vy:Double,val spin:Double)
internal fun resolveJump(o:JumpSettings,invert:Boolean,ownStart:PortalMotion,ownNow:PortalMotion,destStart:PortalMotion,destNow:PortalMotion):PortalMotion {
    fun motion(s:VelocitySource)=when(s) {
        VelocitySource.OwnInitial -> ownStart;VelocitySource.OwnCurrent -> ownNow
        VelocitySource.DestinationInitial -> destStart;VelocitySource.DestinationCurrent -> destNow
    }
    val p=if(o.initialPosition) destStart else destNow
    val v=motion(o.linear)
    return PortalMotion(p.x,p.y,if(o.resetRotation) ownStart.angle else ownNow.angle,v.vx*o.factor,v.vy*o.factor,
        motion(o.angular).spin*o.factor*(if(invert) -1 else 1))
}

internal val BodySettings.effectiveMode:CollisionMode get() = if((portal.enabled || fluid.enabled) && mode!=CollisionMode.Disabled) CollisionMode.Sensor else mode

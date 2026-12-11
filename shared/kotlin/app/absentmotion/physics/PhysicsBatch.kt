package app.absentmotion.physics

internal fun WorkspaceSetup.batch(ids:Set<Long>,edit:(Long,BodySettings)->BodySettings):WorkspaceSetup {
    if(ids.isEmpty())return this
    val changed=properties.toMutableMap()
    for(id in ids.sorted()) changed[id]=edit(id,properties[id] ?: BodySettings())
    return copy(properties=changed)
}

internal fun WorkspaceSetup.vary(ids:Set<Long>,p:PhysicsProperty,low:Double,high:Double,seed:Long,frame:Int?=null):WorkspaceSetup {
    require(!p.world && !p.discrete && p.valid(low) && p.valid(high) && low<=high)
    val random=java.util.Random(seed)
    return batch(ids) { _,b ->
        val value=low+(high-low)*random.nextDouble()
        if(frame!=null && p in b.keys) b.copy(keys=b.keys.putKey(p,PhysicsKey(frame,value))) else b.set(p,value)
    }
}

internal fun BodySettings.cleanRefs(available:Set<Long>,sensors:Set<Long> = available,self:Long?=null):BodySettings {
    val sensor=triggerSensor?.takeIf { it in sensors && it!=self }
    val fixedJump=if(jump.target!=null && jump.target !in available) jump.copy(enabled=false,target=null) else jump
    val fixedPortal=if(portal.target!=null && portal.target !in available) portal.copy(enabled=false,target=null) else portal
    return copy(triggerSensor=sensor,jump=fixedJump,portal=fixedPortal)
}

internal fun bodyApplicable(p:PhysicsProperty,b:BodySettings,fixed:Boolean)=when(p) {
    PhysicsProperty.Tension, PhysicsProperty.Damping -> !fixed && b.behavior==BodyBehavior.Driven
    PhysicsProperty.MagneticRange, PhysicsProperty.MagneticStrength -> b.fields.magnet!=Magnet.Off
    PhysicsProperty.FluidDensity, PhysicsProperty.FluidDrag, PhysicsProperty.FluidLift -> b.fluid.enabled
    PhysicsProperty.LinearDrag, PhysicsProperty.AngularDrag, PhysicsProperty.BodyGravity, PhysicsProperty.Fixed -> !fixed
    else -> !p.world
}

internal fun WorkspaceSetup.varyMany(ids:Set<Long>,ranges:Map<PhysicsProperty,Pair<Double,Double>>,seed:Long,frame:Int):WorkspaceSetup {
    val rng=java.util.Random(seed)
    return ranges.entries.sortedBy { it.key.ordinal }.fold(this) { data,(p,bounds) ->
        require(!p.world && !p.discrete)
        val eligible=ids.filterTo(sortedSetOf()) { it in data.enabled && bodyApplicable(p,data.properties[it] ?: BodySettings(),data.enabled[it]==true) }
        data.vary(eligible,p,bounds.first,bounds.second,rng.nextLong(),frame)
    }
}

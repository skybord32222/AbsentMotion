package app.absentmotion.physics

import org.dyn4j.collision.CategoryFilter
import org.dyn4j.collision.narrowphase.Gjk
import org.dyn4j.dynamics.ContinuousDetectionMode
import org.dyn4j.dynamics.Body
import org.dyn4j.geometry.Geometry
import org.dyn4j.geometry.MassType
import org.dyn4j.world.World
import org.dyn4j.world.DetectFilter
import org.dyn4j.dynamics.BodyFixture
import org.dyn4j.geometry.Vector2
import kotlin.math.*

internal enum class PhysicsShape { Box, Circle, Mesh }

internal data class PhysicsBody(
    val id: Long, val shape: PhysicsShape, val width: Double, val height: Double,
    val x: Double, val y: Double, val angle: Double, val first: Int, val last: Int, val fixed: Boolean, val settings: BodySettings = BodySettings(), val mesh: PhysicsMesh? = null, val frozen: Boolean = false, val source: ((Double) -> PhysicsPose)? = null, val lastSourceKey: Int = first, val authoredFrames: List<Int> = emptyList(),
)

internal fun BodySettings.followAnchor(mesh:PhysicsMesh?):PVertex = if(anchorExplicit || anchorX!=0.0 || anchorY!=0.0) PVertex(anchorX,anchorY) else mesh?.centre ?: PVertex(0.0,0.0)

internal data class PhysicsPose(val x: Double, val y: Double, val angle: Double, val discontinuity:Boolean=false)

internal fun simulatePhysics(
    bodies: List<PhysicsBody>, first: Int, last: Int, fps: Int,
    config: WorldSettings = WorldSettings(),
    onContact: ((PhysicsContact) -> Unit)? = null,
    checkpoint: () -> Unit = {},
    onMissingDestination: (Long,Long)->Unit = { _,_ -> },
    onFrame: (Int, Map<Long, PhysicsPose>) -> Unit,
) {
    require(first >= 0 && last >= first && fps > 0)
    require(bodies.distinctBy { it.id }.size == bodies.size)
    require(bodies.all { it.first <= it.last && it.width > 0 && it.height > 0 &&
        listOf(it.width, it.height, it.x, it.y, it.angle).all(Double::isFinite) &&
        (it.shape != PhysicsShape.Circle || it.width == it.height) })
    val metre = config.pixelsPerMetre
    val step = 1.0 / (config.substeps * fps.toDouble() * config.divider)
    val world = World<Body>().apply {
        val a = Math.toRadians(config.direction)
        setGravity(config.gravity * kotlin.math.cos(a), config.gravity * kotlin.math.sin(a))
        settings.continuousDetectionMode = if (config.continuous) ContinuousDetectionMode.ALL else ContinuousDetectionMode.NONE
        settings.velocityConstraintSolverIterations = config.iterations
    }
    val wallBit = 1L shl 10
    val thickness = 1.0
    val wallIds = mutableMapOf<Body, Boundary>()
    for (side in config.walls.sortedBy { it.ordinal }) {
        val w = config.width / metre
        val h = config.height / metre
        val horizontal = side == Boundary.Top || side == Boundary.Bottom
        val wall = Body().apply {
            val shape = if (horizontal) Geometry.createRectangle(w + 2 * thickness, thickness)
                else Geometry.createRectangle(thickness, h + 2 * thickness)
            addFixture(shape, 1.0, 0.5, 0.3).filter = CategoryFilter(wallBit, 31L)
            setMass(MassType.INFINITE)
            translate(when (side) { Boundary.Left -> -thickness/2; Boundary.Right -> w + thickness/2; else -> w/2 },
                when (side) { Boundary.Top -> -thickness/2; Boundary.Bottom -> h + thickness/2; else -> h/2 })
        }
        wallIds[wall] = side
        world.addBody(wall)
    }
    val sorted = bodies.sortedBy { it.id }
    val specs=sorted.associateBy { it.id }.toMutableMap()
    val animated=sorted.filter { it.settings.keys.isNotEmpty() }
    var currentWorld=config.at(first.toDouble())
    val sleeping=mutableSetOf<Long>()
    val triggers=mutableMapOf<Long,TriggerPlayback>()
    val pendingTriggers=linkedSetOf<Long>()
    val followers=bodies.filter { !it.fixed && it.settings.behavior==BodyBehavior.Triggered }.groupBy { it.settings.triggerSensor }
    for ((sensor,users) in followers) {
        val trigger=bodies.find { it.id == sensor }
        if(trigger == null || trigger.settings.effectiveMode!=CollisionMode.Sensor && trigger.settings.keys[PhysicsProperty.Mode].orEmpty().none { it.value==CollisionMode.Sensor.ordinal.toDouble() }) throw PhysicsTriggerProblem(users.first().id,false)
        users.forEach {
            if(it.id==trigger.id || maxOf(first,it.first,trigger.first)>minOf(last,it.last,trigger.last)) throw PhysicsTriggerProblem(it.id,false)
            if(it.authoredFrames.size<2 || it.source==null) throw PhysicsTriggerProblem(it.id,true)
        }
    }
    val kinematic=mutableSetOf<Long>()
    fun releaseAt(spec: PhysicsBody):Double = when(spec.settings.handoff) {
        Handoff.Never -> Double.POSITIVE_INFINITY
        Handoff.Frame -> spec.settings.handoffFrame.toDouble()
        Handoff.LastKey -> spec.lastSourceKey.toDouble()
    }
    val authoredOffsets=mutableMapOf<Long,PhysicsPose>()
    fun target(spec:PhysicsBody,t:Double):PhysicsPose {
        val value=spec.source?.invoke(t) ?: PhysicsPose(spec.x,spec.y,spec.angle)
        val offset=authoredOffsets[spec.id] ?: return value
        return PhysicsPose(value.x+offset.x,value.y+offset.y,value.angle+offset.angle)
    }
    fun arm(p:PhysicsPose, offset:Vector2):Vector2 {
        val a=Math.toRadians(p.angle)
        return Vector2(p.x/metre + cos(a)*offset.x-sin(a)*offset.y, p.y/metre + sin(a)*offset.x+cos(a)*offset.y)
    }
    fun speed(body:Body, a:PhysicsPose,b:PhysicsPose,dt:Double) {
        val p=arm(a,body.mass.center);val q=arm(b,body.mass.center)
        body.setLinearVelocity((q.x-p.x)/dt,(q.y-p.y)/dt);body.angularVelocity=Math.toRadians(b.angle-a.angle)/dt
    }
    fun dynamic(body:Body,spec:PhysicsBody) {
        body.setMass(if (spec.settings.fixedRotation) MassType.FIXED_ANGULAR_VELOCITY else MassType.NORMAL)
        body.gravityScale=spec.settings.gravityScale
        body.setAtRest(false)
    }
    fun inherit(body:Body,spec:PhysicsBody,t:Double) {
        val dt=1.0/config.substeps
        val left=if(t<=spec.first) t else t-dt
        speed(body,target(spec,left),target(spec,left+dt),step)
        if(spec.settings.fixedRotation)body.angularVelocity=0.0
    }
    val active = linkedMapOf<Long, Body>()
    val angles = mutableMapOf<Long, Double>()
    val previous = mutableMapOf<Long, Double>()
    val ids = mutableMapOf<Body, Long>()
    val initial=mutableMapOf<Long,PortalMotion>()
    val requests=linkedMapOf<Long,Long?>()
    val blocked=mutableMapOf<Long,MutableSet<ContactPair>>()
    val travelers=bodies.any { !it.fixed && it.settings.jump.enabled }
    fun contactJump(p:ContactPair,begin:Boolean) {
        for(id in listOfNotNull(p.body,p.partner)) {
            val spec=specs[id] ?: continue
            if(!spec.settings.jump.enabled || spec.fixed || id !in active) continue
            val ignored=blocked[id]
            if(ignored!=null && p in ignored) { if(!begin) ignored.remove(p); continue }
            if(spec.settings.jump.begin!=begin) continue
            val partner=if(id==p.body) p.partner else p.body
            if(id !in requests) requests[id]=partner
        }
    }
    fun motion(id:Long):PortalMotion {
        val body=active.getValue(id)
        return PortalMotion(body.transform.translationX*metre,body.transform.translationY*metre,angles.getValue(id),
            body.linearVelocity.x,body.linearVelocity.y,body.angularVelocity)
    }
    var touching: Set<ContactPair> = emptySet()
    val overlap = Gjk()
    var visits = 0
    fun checkedVisit() {
        visits++
        if (visits and 63 == 0) checkpoint()
    }
    val fixedPairs = mutableSetOf<ContactPair>()
    fun contacts(frame: Int, added: List<Body> = emptyList()) {
        if (onContact == null && sleeping.isEmpty() && triggers.isEmpty() && !travelers) return
        val now = linkedSetOf<ContactPair>()
        fun addPair(pair: ContactPair) {
            now += pair
            if (now.size > 100_000) throw PhysicsPreviewLimit()
        }
        fun pair(id: Long, other: Body): ContactPair? {
            val otherId = ids[other]
            return if (otherId != null) ContactPair(minOf(id, otherId), maxOf(id, otherId))
            else wallIds[other]?.let { ContactPair(id, boundary = it) }
        }
        val entering = added.toHashSet()
        for (body in added) {
            checkedVisit()
            val id = ids.getValue(body)
            val a = body.getFixture(0)
            val candidates = world.detectIterator(body.createAABB(), DetectFilter<Body, BodyFixture>(false, true, a.filter))
            while (candidates.hasNext()) {
                checkedVisit()
                val candidate = candidates.next()
                val other = candidate.body
                if (body === other || (other in entering && id > ids.getValue(other))) continue
                val key = pair(id, other) ?: continue
                if (key in now) continue
                val b = candidate.fixture
                if (body.fixtures.any { fixture ->
                    checkedVisit()
                    fixture.filter.isAllowed(b.filter) && b.filter.isAllowed(fixture.filter) &&
                        overlap.detect(fixture.shape, body.transform, b.shape, other.transform)
                }) {
                    addPair(key)
                    if (body.isStatic && other.isStatic) fixedPairs += key
                }
            }
        }
        fixedPairs.forEach { checkedVisit(); addPair(it) }
        for ((id, body) in active) {
            checkedVisit()
            for (other in world.getInContactBodies(body, true)) {
                checkedVisit()
                if(body.getFixture(0).filter.isAllowed(other.getFixture(0).filter) && other.getFixture(0).filter.isAllowed(body.getFixture(0).filter)) pair(id, other)?.let(::addPair)
            }
        }
        if(sleeping.isNotEmpty() && currentWorld.response) {
            val woke=mutableSetOf<Long>()
            for(contact in now) {
                val one=specs.getValue(contact.body)
                val two=contact.partner?.let(specs::get)
                if(one.settings.effectiveMode != CollisionMode.Solid || (two!=null && two.settings.effectiveMode!=CollisionMode.Solid))continue
                for(id in listOfNotNull(contact.body,contact.partner)) if(sleeping.remove(id)) {
                    dynamic(active.getValue(id),specs.getValue(id));woke+=id
                }
            }
            fixedPairs.removeAll { it.body in woke || it.partner in woke }
        }
        val order = compareBy<ContactPair>({ it.body }, { it.partner }, { it.boundary?.ordinal })
        for (pair in (touching - now).sortedWith(order)) { onContact?.invoke(PhysicsContact(frame, pair, false)); if(travelers) contactJump(pair,false) }
        for (pair in (now - touching).sortedWith(order)) {
            onContact?.invoke(PhysicsContact(frame, pair, true))
            if(travelers) contactJump(pair,true)
            for(sensor in listOfNotNull(pair.body,pair.partner)) if(specs[sensor]?.settings?.effectiveMode==CollisionMode.Sensor) followers[sensor]?.forEach { follower ->
                checkedVisit()
                if(follower.id in triggers) pendingTriggers+=follower.id
            }
        }
        if(travelers) blocked.values.removeAll { suppressed ->
            suppressed.removeAll { pair -> checkedVisit(); pair !in now }
            suppressed.isEmpty()
        }
        touching = now
    }
    fun updateAngles() {
        for ((id, body) in active) {
            val radians = body.transform.rotationAngle
            val lastAngle = previous.getValue(id)
            angles[id] = angles.getValue(id) + Math.toDegrees(Math.IEEEremainder(radians - lastAngle, 2.0 * Math.PI))
            previous[id] = radians
        }
    }
    fun filterFor(opt:BodySettings):CategoryFilter {
        val group=1L shl opt.group;val mask=opt.mask.toLong()
        return when(opt.effectiveMode) {
            CollisionMode.Disabled -> CategoryFilter(0,0)
            CollisionMode.Sensor -> CategoryFilter(group shl 5,mask or (mask shl 5))
            CollisionMode.Solid -> CategoryFilter(group,wallBit or (mask shl 5) or (if(currentWorld.response) mask else 0L))
        }
    }
    var evaluatedAt:Double?=null
    fun properties(time:Double,frame:Int) {
        if(evaluatedAt==time || (animated.isEmpty() && config.keys.isEmpty()))return
        evaluatedAt=time
        val nextWorld=config.at(time);val globalFilter=currentWorld.response!=nextWorld.response
        currentWorld=nextWorld
        val radians=Math.toRadians(nextWorld.direction)
        world.setGravity(nextWorld.gravity*cos(radians),nextWorld.gravity*sin(radians))
        var topology=globalFilter
        val visit=if(globalFilter) sorted else animated
        for(base in visit) {
            checkedVisit()
            val prev=specs.getValue(base.id).settings
            val opt=base.settings.at(time)
            if(opt==prev && !globalFilter)continue
            specs[base.id]=base.copy(settings=opt)
            val body=active[base.id] ?: continue
            val filter=globalFilter || prev.effectiveMode!=opt.effectiveMode || prev.mask!=opt.mask || prev.group!=opt.group
            topology=topology || filter
            for(fixture in body.fixtures) {
                checkedVisit()
                if(filter) { fixture.filter=filterFor(opt);fixture.isSensor=opt.effectiveMode==CollisionMode.Sensor }
                if(prev.density!=opt.density)fixture.density=opt.density
                if(prev.friction!=opt.friction)fixture.friction=opt.friction
                if(prev.bounce!=opt.bounce)fixture.restitution=opt.bounce
            }
            if(prev.density!=opt.density || prev.fixedRotation!=opt.fixedRotation) {
                val fixed=base.fixed || base.id in kinematic || base.id in triggers || base.id in sleeping && opt.wait==DormantWait.Fixed
                body.setMass(if(fixed) MassType.INFINITE else if(opt.fixedRotation) MassType.FIXED_ANGULAR_VELOCITY else MassType.NORMAL)
                if(!fixed && opt.fixedRotation && !prev.fixedRotation)body.angularVelocity=0.0
            }
            if(base.id !in sleeping && base.id !in kinematic && base.id !in triggers)body.gravityScale=opt.gravityScale
            body.linearDamping=opt.linearDrag;body.angularDamping=opt.angularDrag
            body.setAtRest(false)
        }
        if(topology) { fixedPairs.clear();world.isUpdateRequired=true;contacts(frame,active.values.toList()) }
    }
    val regions=sorted.filter { it.settings.fluid.enabled }
    val outlines=mutableMapOf<BodyFixture,List<Vector2>>()
    fun fluidForces() {
        if(regions.isEmpty())return
        val chosen=sortedMapOf<Long,Pair<Long,WetArea>>()
        val current=mutableMapOf<BodyFixture,List<Vector2>>()
        fun outline(body:Body,fixture:BodyFixture)=current.getOrPut(fixture) {
            outlines.getOrPut(fixture) { fluidOutline(fixture.shape) }.map(body.transform::getTransformed)
        }
        for(spec in regions) {
            checkedVisit()
            val region=active[spec.id] ?: continue
            if(specs.getValue(spec.id).settings.effectiveMode==CollisionMode.Disabled)continue
            val nearby=world.detectIterator(region.createAABB(),DetectFilter<Body,BodyFixture>(false,true,region.getFixture(0).filter))
            val candidates=sortedSetOf<Long>()
            while(nearby.hasNext()) { checkedVisit();ids[nearby.next().body]?.let(candidates::add) }
            for(id in candidates) {
                checkedVisit()
                val body=active.getValue(id);val opt=specs.getValue(id).settings
                if(id==spec.id || body.mass.isInfinite || opt.fluid.enabled || opt.effectiveMode!=CollisionMode.Solid)continue
                var total=0.0;var x=0.0;var y=0.0
                for(a in region.fixtures) for(b in body.fixtures) {
                    checkedVisit()
                    if(!a.filter.isAllowed(b.filter) || !b.filter.isAllowed(a.filter))continue
                    if(!a.shape.createAABB(region.transform).overlaps(b.shape.createAABB(body.transform))) continue
                    val wet=wetIntersection(outline(body,b),outline(region,a),::checkedVisit) ?: continue
                    total+=wet.area;x+=wet.area*wet.x;y+=wet.area*wet.y
                }
                if(total<=1e-12)continue
                val old=chosen[id]
                if(old==null || total*specs.getValue(spec.id).settings.fluid.density > old.second.area*specs.getValue(old.first).settings.fluid.density)
                    chosen[id]=spec.id to WetArea(total,x/total,y/total)
            }
        }
        for((id,pair) in chosen) {
            checkedVisit()
            val (rid,wet)=pair;val body=active.getValue(id);val region=active.getValue(rid)
            val fluid=specs.getValue(rid).settings.fluid;val mass=body.mass.mass
            val point=Vector2(wet.x,wet.y);val flow=region.getLinearVelocity(point).difference(body.getLinearVelocity(point))
            val displaced=fluid.density*wet.area
            val buoyancy=world.gravity.product(-displaced)
            val speed=flow.magnitude
            val dv=if(speed<1e-9) Vector2() else {
                val response=displaced*fluid.drag*step/mass
                val drag=flow.product(mass/step*(response/(1+response)))
                val theta=atan2(flow.y,flow.x)-body.transform.rotationAngle
                val lift=displaced*fluid.lift*sin(2*theta)
                val liftLimit=mass/step
                drag.add(Vector2(-flow.y,flow.x).multiply(lift.coerceIn(-liftLimit,liftLimit)))
            }
            val force=buoyancy.add(dv);val cap=mass*1000
            if(force.magnitude>cap) force.setMagnitude(cap)
            body.applyForce(force,point)
        }
    }
    val emitters=sorted.filter { it.settings.fields.magnet!=Magnet.Off }
    val impulses=sorted.filter { it.settings.fields.pulse }
    val fired=mutableSetOf<Long>()
    fun magnetism() {
        for(spec in emitters) {
            checkedVisit()
            val origin=active[spec.id]?.worldCenter ?: continue
            val field=specs.getValue(spec.id).settings.fields
            if(field.strength==0.0 || field.reach==0.0) continue
            val r=field.reach/metre
            val bounds=org.dyn4j.geometry.AABB(origin.x-r,origin.y-r,origin.x+r,origin.y+r)
            val hits=world.detectIterator(bounds,DetectFilter<Body,BodyFixture>(false,true,null))
            val found=sortedSetOf<Long>()
            while(hits.hasNext()) { checkedVisit(); ids[hits.next().body]?.let(found::add) }
            for(id in found) {
                checkedVisit()
                val body=active.getValue(id)
                if(id==spec.id || body.mass.isInfinite || !specs.getValue(id).settings.fields.accept) continue
                val delta=origin.difference(body.worldCenter)
                val length=delta.magnitude
                if(length<=1e-9 || length>=r) continue
                val edge=1-length/r
                val acceleration=field.strength*edge*edge*(if(field.magnet==Magnet.Attract) 1 else -1)
                body.applyForce(delta.multiply(body.mass.mass*acceleration/length))
            }
        }
    }
    fun pulse(t:Double) {
        for(spec in impulses) {
            checkedVisit()
            val opt=spec.settings.fields
            if(spec.id in fired || opt.pulseFrame < maxOf(first,spec.first) || opt.pulseFrame>spec.last || t+1e-9<opt.pulseFrame) continue
            val emitter=active[spec.id] ?: continue
            fired+=spec.id
            if(opt.pulseReach==0.0 || opt.impulse==0.0) continue
            val origin=emitter.worldCenter;val reach=opt.pulseReach/metre
            val kicks=sortedMapOf<Long,Vector2>()
            for(i in 0 until opt.rays) {
                checkedVisit()
                val angle=2*Math.PI*i/opt.rays
                val dir=Vector2(cos(angle),sin(angle))
                val hits=world.raycastIterator(org.dyn4j.geometry.Ray(origin,dir),reach,DetectFilter<Body,BodyFixture>(true,true,null))
                var nearest=Double.POSITIVE_INFINITY;var winner=Long.MAX_VALUE
                while(hits.hasNext()) {
                    checkedVisit()
                    val hit=hits.next(); val id=ids[hit.body] ?: Long.MIN_VALUE
                    if(hit.body===emitter || (id!=Long.MIN_VALUE && specs.getValue(id).settings.effectiveMode!=CollisionMode.Solid)) continue
                    val d=hit.raycast.distance
                    if(d<nearest || (d==nearest && id<winner)) { nearest=d;winner=id }
                }
                val target=active[winner] ?: continue
                if(target.mass.isInfinite) continue
                val kick=opt.impulse*(1-nearest/reach).coerceIn(0.0,1.0)/opt.rays
                kicks.getOrPut(winner) { Vector2() }.add(dir.multiply(kick))
            }
            for((id,kick) in kicks) active.getValue(id).applyImpulse(kick)
        }
    }
    for (frame in first..last) {
        checkpoint()
        if (frame > first) repeat(config.substeps) { sub ->
            checkpoint()
            val t=frame-1.0+sub.toDouble()/config.substeps
            properties(t,frame)
            val after=t+1.0/config.substeps
            val prescribed=mutableMapOf<Long,PhysicsPose>()
            for((id,body) in active) {
                checkedVisit()
                val spec=specs.getValue(id);val opt=spec.settings
                val playback = triggers[id]
                if(playback!=null) {
                    val a=playback.pose(t);val b=playback.pose(after)
                    speed(body,a,b,step);prescribed[id]=b
                } else if(id in kinematic) {
                    if(t>=releaseAt(spec)-1e-9) {
                        kinematic.remove(id);dynamic(body,spec);inherit(body,spec,t)
                    } else {
                        val a=target(spec,t);val b=target(spec,after)
                        speed(body,a,b,step);prescribed[id]=b
                    }
                } else if(!spec.fixed && opt.behavior==BodyBehavior.Driven && opt.tension>0) {
                    val a=target(spec,t);val b=target(spec,after)
                    val local=opt.followAnchor(spec.mesh)
                    val offset=Vector2(local.x/metre,local.y/metre)
                    val anchor=body.getWorldPoint(offset);val velocity=body.getLinearVelocity(anchor)
                    val old=arm(a,offset);val desired=arm(b,offset)
                    val omega=opt.tension
                    val kd=2*opt.damping*omega;val kp=omega*omega;val den=1+kd*step+kp*step*step
                    fun acceleration(err:Double,v:Double) = ((kp*err+kd*v)/den).coerceIn(-300.0,300.0)
                    val ax=acceleration(desired.x-anchor.x,(desired.x-old.x)/step-velocity.x)
                    val ay=acceleration(desired.y-anchor.y,(desired.y-old.y)/step-velocity.y)
                    body.applyForce(Vector2(body.mass.mass*ax,body.mass.mass*ay),anchor)
                    if(!opt.fixedRotation) {
                        val angle=Math.toRadians(b.angle-angles.getValue(id))
                        val angular=Math.toRadians(b.angle-a.angle)/step-body.angularVelocity
                        body.applyTorque(body.mass.inertia*acceleration(angle,angular))
                    }
                }
            }
            pulse(t);magnetism();fluidForces();world.updatev(step);updateAngles()
            for((id,b) in prescribed) {
                val body=active.getValue(id)
                body.transform.setRotation(Math.toRadians(b.angle));body.transform.setTranslation(b.x/metre,b.y/metre)
                previous[id]=body.transform.rotationAngle;angles[id]=b.angle
            }
            contacts(frame)
        }
        val expired = sorted.filter { it.last < frame && active.containsKey(it.id) }
        for (spec in expired) {
            val removed = active.remove(spec.id)!!
            world.removeBody(removed)
            initial.remove(spec.id);authoredOffsets.remove(spec.id);blocked.remove(spec.id);requests.remove(spec.id);triggers.remove(spec.id);ids.remove(removed);sleeping.remove(spec.id);kinematic.remove(spec.id)

            angles.remove(spec.id)
            previous.remove(spec.id)
        }
        if (expired.isNotEmpty()) {
            val gone = expired.mapTo(hashSetOf()) { it.id }
            fixedPairs.removeAll { checkedVisit(); it.body in gone || it.partner in gone }
        }
        properties(frame.toDouble(),frame)
        val added = mutableListOf<Body>()
        for (base in sorted) if (frame == maxOf(first, base.first) && frame <= base.last) {
            val spec=specs.getValue(base.id)
            checkedVisit()
            val shapes = when (spec.shape) {
                PhysicsShape.Circle -> listOf(Geometry.createCircle(spec.width / (2.0 * metre)))
                PhysicsShape.Box -> listOf(Geometry.createRectangle(spec.width / metre, spec.height / metre))
                PhysicsShape.Mesh -> requireNotNull(spec.mesh).parts.map { part ->
                    org.dyn4j.geometry.Polygon(*part.map { org.dyn4j.geometry.Vector2(it.x / metre, it.y / metre) }.toTypedArray())
                }
            }
            val body = Body().apply {
                val opt = spec.settings
                for (shape in shapes) {
                    val fixture = addFixture(shape, opt.density, opt.friction, opt.bounce)
                    fixture.isSensor = opt.effectiveMode == CollisionMode.Sensor
                    fixture.filter = filterFor(opt)
                }
                setMass(when { spec.fixed -> MassType.INFINITE; opt.fixedRotation -> MassType.FIXED_ANGULAR_VELOCITY; else -> MassType.NORMAL })
                angularDamping = opt.angularDrag
                linearDamping = opt.linearDrag
                gravityScale = opt.gravityScale
                isBullet = config.continuous && !spec.fixed
                if (!spec.fixed) {
                    val dir = Math.toRadians(opt.direction)
                    setLinearVelocity(opt.speed * kotlin.math.cos(dir), opt.speed * kotlin.math.sin(dir))
                    angularVelocity = if (opt.fixedRotation) 0.0 else Math.toRadians(opt.spin)
                }
                rotate(Math.toRadians(spec.angle))
                translate(spec.x / metre, spec.y / metre)
            }
            if(!spec.fixed) {
                when(spec.settings.behavior) {
                    BodyBehavior.Triggered -> {
                        val keys=spec.authoredFrames
                        val player=TriggerPlayback(spec.settings.triggerPolicy,keys.first().toDouble(),keys[keys.lastIndex-1].toDouble(),keys.last().toDouble()) { t -> target(spec,t) }
                        triggers[spec.id]=player
                        val initial=player.pose(frame.toDouble())
                        body.transform.setRotation(Math.toRadians(initial.angle));body.transform.setTranslation(initial.x/metre,initial.y/metre)
                        body.setMass(MassType.INFINITE);body.gravityScale=0.0;body.setLinearVelocity(0.0,0.0);body.angularVelocity=0.0
                    }
                    BodyBehavior.Kinematic -> {
                        val start=target(spec,frame.toDouble())
                        body.transform.setRotation(Math.toRadians(start.angle));body.transform.setTranslation(start.x/metre,start.y/metre)
                        if(frame<releaseAt(spec)) {
                            kinematic+=spec.id;body.setMass(MassType.INFINITE);body.gravityScale=0.0
                            speed(body,start,target(spec,frame+1.0/config.substeps),step)
                        } else { dynamic(body,spec);inherit(body,spec,frame.toDouble()) }
                    }
                    BodyBehavior.Dormant -> {
                        sleeping+=spec.id;body.gravityScale=0.0
                        if(spec.settings.wait==DormantWait.Fixed) { body.setMass(MassType.INFINITE);body.setLinearVelocity(0.0,0.0);body.angularVelocity=0.0 }
                    }
                    else -> Unit
                }
            }
            ids[body] = spec.id
            world.addBody(body)
            active[spec.id] = body
            added += body
            previous[spec.id] = body.transform.rotationAngle
            angles[spec.id] = if(!spec.fixed && spec.settings.behavior==BodyBehavior.Kinematic) target(spec,frame.toDouble()).angle else triggers[spec.id]?.pose(frame.toDouble())?.angle ?: spec.angle
            if(travelers) initial[spec.id]=motion(spec.id)
        }
        if (expired.isNotEmpty() || added.isNotEmpty()) contacts(frame, added)
        for(id in pendingTriggers) {
            checkedVisit()
            val player=triggers[id] ?: continue
            player.begin(frame.toDouble())
            val body=active.getValue(id);val q=player.pose(frame.toDouble())
            body.transform.setRotation(Math.toRadians(q.angle));body.transform.setTranslation(q.x/metre,q.y/metre)
            previous[id]=body.transform.rotationAngle;angles[id]=q.angle
        }
        pendingTriggers.clear()
        val jumped=mutableSetOf<Long>()
        val before=if(requests.isEmpty()) emptyMap() else active.keys.associateWith(::motion)
        for((id,partner) in requests.toSortedMap()) {
            checkedVisit()
            val body=active[id] ?: continue
            val spec=specs.getValue(id);val o=spec.settings.jump
            val portal=partner?.let(specs::get)?.settings?.portal?.takeIf { it.enabled }
            val targetId=portal?.target ?: o.target ?: id
            val dest=before[targetId]
            if(dest==null) { onMissingDestination(id,targetId); continue }
            val q=resolveJump(o,portal?.invert==true,initial.getValue(id),before.getValue(id),initial.getValue(targetId),dest)
            val from=before.getValue(id)
            if(id in kinematic || id in triggers || spec.settings.behavior==BodyBehavior.Driven) {
                val old=authoredOffsets[id] ?: PhysicsPose(0.0,0.0,0.0)
                authoredOffsets[id]=PhysicsPose(old.x+q.x-from.x,old.y+q.y-from.y,old.angle+q.angle-from.angle)
            }
            body.transform.setRotation(Math.toRadians(q.angle));body.transform.setTranslation(q.x/metre,q.y/metre)
            body.setLinearVelocity(q.vx,q.vy);body.angularVelocity=if(spec.settings.fixedRotation) 0.0 else q.spin
            body.setAtRest(false);previous[id]=body.transform.rotationAngle;angles[id]=q.angle;jumped+=id
            fixedPairs.removeAll { it.body==id || it.partner==id }
            val ignore=blocked.getOrPut(id){ mutableSetOf() }
            ignore+=touching.filter { it.body==id || it.partner==id }
            val candidates=world.detectIterator(body.createAABB(),DetectFilter<Body,BodyFixture>(false,true,body.getFixture(0).filter))
            while(candidates.hasNext()) {
                checkedVisit()
                val c=candidates.next();val other=c.body
                if(other===body || body.fixtures.none { a -> checkedVisit(); a.filter.isAllowed(c.fixture.filter) &&
                    c.fixture.filter.isAllowed(a.filter) && overlap.detect(a.shape,body.transform,c.fixture.shape,other.transform) }) continue
                val partnerId=ids[other]
                val pair=if(partnerId!=null) ContactPair(minOf(id,partnerId),maxOf(id,partnerId)) else wallIds[other]?.let { ContactPair(id,boundary=it) }
                if(pair!=null) ignore+=pair
            }
        }
        requests.clear()
        pulse(frame.toDouble())
        onFrame(frame, active.mapValues { (id, body) ->
            val x = body.transform.translationX * metre
            val y = body.transform.translationY * metre
            val angle = angles.getValue(id)
            check(x.isFinite() && y.isFinite() && angle.isFinite()) { "Non-finite physics result for layer $id at frame $frame" }
            PhysicsPose(x, y, angle,id in jumped)
        })
    }
}

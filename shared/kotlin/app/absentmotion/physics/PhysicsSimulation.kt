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
    val x: Double, val y: Double, val angle: Double, val first: Int, val last: Int, val fixed: Boolean, val settings: BodySettings = BodySettings(), val mesh: PhysicsMesh? = null, val frozen: Boolean = false, val source: ((Double) -> PhysicsPose)? = null, val lastSourceKey: Int = first,
)

internal data class PhysicsPose(val x: Double, val y: Double, val angle: Double)

internal fun simulatePhysics(
    bodies: List<PhysicsBody>, first: Int, last: Int, fps: Int,
    config: WorldSettings = WorldSettings(),
    onContact: ((PhysicsContact) -> Unit)? = null,
    checkpoint: () -> Unit = {},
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
    val specs=sorted.associateBy { it.id }
    val sleeping=mutableSetOf<Long>()
    val kinematic=mutableSetOf<Long>()
    fun releaseAt(spec: PhysicsBody):Double = when(spec.settings.handoff) {
        Handoff.Never -> Double.POSITIVE_INFINITY
        Handoff.Frame -> spec.settings.handoffFrame.toDouble()
        Handoff.LastKey -> spec.lastSourceKey.toDouble()
    }
    fun target(spec: PhysicsBody,t:Double) = spec.source?.invoke(t) ?: PhysicsPose(spec.x,spec.y,spec.angle)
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
    var touching: Set<ContactPair> = emptySet()
    val overlap = Gjk()
    var visits = 0
    fun checkedVisit() {
        visits++
        if (visits and 63 == 0) checkpoint()
    }
    val fixedPairs = mutableSetOf<ContactPair>()
    fun contacts(frame: Int, added: List<Body> = emptyList()) {
        if (onContact == null && sleeping.isEmpty()) return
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
                pair(id, other)?.let(::addPair)
            }
        }
        if(sleeping.isNotEmpty() && config.response) {
            val woke=mutableSetOf<Long>()
            for(contact in now) {
                val one=specs.getValue(contact.body)
                val two=contact.partner?.let(specs::get)
                if(one.settings.mode != CollisionMode.Solid || (two!=null && two.settings.mode!=CollisionMode.Solid))continue
                for(id in listOfNotNull(contact.body,contact.partner)) if(sleeping.remove(id)) {
                    dynamic(active.getValue(id),specs.getValue(id));woke+=id
                }
            }
            fixedPairs.removeAll { it.body in woke || it.partner in woke }
        }
        val order = compareBy<ContactPair>({ it.body }, { it.partner }, { it.boundary?.ordinal })
        for (pair in (touching - now).sortedWith(order)) onContact?.invoke(PhysicsContact(frame, pair, false))
        for (pair in (now - touching).sortedWith(order)) onContact?.invoke(PhysicsContact(frame, pair, true))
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
    for (frame in first..last) {
        checkpoint()
        if (frame > first) repeat(config.substeps) { sub ->
            checkpoint()
            val t=frame-1.0+sub.toDouble()/config.substeps
            val after=t+1.0/config.substeps
            val prescribed=mutableMapOf<Long,PhysicsPose>()
            for((id,body) in active) {
                checkedVisit()
                val spec=specs.getValue(id);val opt=spec.settings
                if(id in kinematic) {
                    if(t>=releaseAt(spec)-1e-9) {
                        kinematic.remove(id);dynamic(body,spec);inherit(body,spec,t)
                    } else {
                        val a=target(spec,t);val b=target(spec,after)
                        speed(body,a,b,step);prescribed[id]=b
                    }
                } else if(!spec.fixed && opt.behavior==BodyBehavior.Driven && opt.tension>0) {
                    val a=target(spec,t);val b=target(spec,after)
                    val offset=Vector2(opt.anchorX/metre,opt.anchorY/metre)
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
            world.updatev(step);updateAngles()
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
            ids.remove(removed);sleeping.remove(spec.id);kinematic.remove(spec.id)

            angles.remove(spec.id)
            previous.remove(spec.id)
        }
        if (expired.isNotEmpty()) {
            val gone = expired.mapTo(hashSetOf()) { it.id }
            fixedPairs.removeAll { checkedVisit(); it.body in gone || it.partner in gone }
        }
        val added = mutableListOf<Body>()
        for (spec in sorted) if (frame == maxOf(first, spec.first) && frame <= spec.last) {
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
                    fixture.isSensor = opt.mode == CollisionMode.Sensor
                    val groupBit = 1L shl opt.group
                    val allowed = opt.mask.toLong()
                    fixture.filter = when (opt.mode) {
                        CollisionMode.Disabled -> CategoryFilter(0, 0)
                        CollisionMode.Sensor -> CategoryFilter(groupBit shl 5, allowed or (allowed shl 5))
                        CollisionMode.Solid -> CategoryFilter(groupBit, wallBit or (allowed shl 5) or (if (config.response) allowed else 0L))
                    }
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
            angles[spec.id] = if(!spec.fixed && spec.settings.behavior==BodyBehavior.Kinematic) target(spec,frame.toDouble()).angle else spec.angle
        }
        if (expired.isNotEmpty() || added.isNotEmpty()) contacts(frame, added)
        onFrame(frame, active.mapValues { (id, body) ->
            val x = body.transform.translationX * metre
            val y = body.transform.translationY * metre
            val angle = angles.getValue(id)
            check(x.isFinite() && y.isFinite() && angle.isFinite()) { "Non-finite physics result for layer $id at frame $frame" }
            PhysicsPose(x, y, angle)
        })
    }
}

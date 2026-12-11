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

internal enum class PhysicsShape { Box, Circle, Mesh }

internal data class PhysicsBody(
    val id: Long, val shape: PhysicsShape, val width: Double, val height: Double,
    val x: Double, val y: Double, val angle: Double, val first: Int, val last: Int, val fixed: Boolean, val settings: BodySettings = BodySettings(), val mesh: PhysicsMesh? = null, val frozen: Boolean = false,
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
        if (onContact == null) return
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
        val order = compareBy<ContactPair>({ it.body }, { it.partner }, { it.boundary?.ordinal })
        for (pair in (touching - now).sortedWith(order)) onContact(PhysicsContact(frame, pair, false))
        for (pair in (now - touching).sortedWith(order)) onContact(PhysicsContact(frame, pair, true))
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
        if (frame > first) repeat(config.substeps) { checkpoint(); world.updatev(step); updateAngles(); contacts(frame) }
        val expired = sorted.filter { it.last < frame && active.containsKey(it.id) }
        for (spec in expired) {
            val removed = active.remove(spec.id)!!
            world.removeBody(removed)
            ids.remove(removed)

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
            ids[body] = spec.id
            world.addBody(body)
            active[spec.id] = body
            added += body
            previous[spec.id] = body.transform.rotationAngle
            angles[spec.id] = spec.angle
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

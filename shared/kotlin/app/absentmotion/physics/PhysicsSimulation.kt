package app.absentmotion.physics

import org.dyn4j.dynamics.Body
import org.dyn4j.geometry.Geometry
import org.dyn4j.geometry.MassType
import org.dyn4j.world.World

internal enum class PhysicsShape { Box, Circle }

internal data class PhysicsBody(
    val id: Long, val shape: PhysicsShape, val width: Double, val height: Double,
    val x: Double, val y: Double, val angle: Double, val first: Int, val last: Int, val fixed: Boolean,
)

internal data class PhysicsPose(val x: Double, val y: Double, val angle: Double)

internal fun simulatePhysics(
    bodies: List<PhysicsBody>, first: Int, last: Int, fps: Int,
    onFrame: (Int, Map<Long, PhysicsPose>) -> Unit,
) {
    require(first >= 0 && last >= first && fps > 0)
    require(bodies.distinctBy { it.id }.size == bodies.size)
    require(bodies.all { it.first <= it.last && it.width > 0 && it.height > 0 &&
        listOf(it.width, it.height, it.x, it.y, it.angle).all(Double::isFinite) &&
        (it.shape != PhysicsShape.Circle || it.width == it.height) })
    val metre = 100.0
    val step = 1.0 / (2.0 * fps)
    val world = World<Body>().apply { setGravity(0.0, 9.81) }
    val sorted = bodies.sortedBy { it.id }
    val active = linkedMapOf<Long, Body>()
    val angles = mutableMapOf<Long, Double>()
    val previous = mutableMapOf<Long, Double>()
    fun updateAngles() {
        for ((id, body) in active) {
            val radians = body.transform.rotationAngle
            val lastAngle = previous.getValue(id)
            angles[id] = angles.getValue(id) + Math.toDegrees(Math.IEEEremainder(radians - lastAngle, 2.0 * Math.PI))
            previous[id] = radians
        }
    }
    for (frame in first..last) {
        if (frame > first) repeat(2) { world.updatev(step); updateAngles() }
        val expired = sorted.filter { it.last < frame && active.containsKey(it.id) }
        for (spec in expired) {
            world.removeBody(active.remove(spec.id)!!)
            angles.remove(spec.id)
            previous.remove(spec.id)
        }
        for (spec in sorted) if (frame == maxOf(first, spec.first) && frame <= spec.last) {
            val shape = when (spec.shape) {
                PhysicsShape.Circle -> Geometry.createCircle(spec.width / (2.0 * metre))
                PhysicsShape.Box -> Geometry.createRectangle(spec.width / metre, spec.height / metre)
            }
            val body = Body().apply {
                addFixture(shape, 1.0, 0.5, 0.3)
                setMass(if (spec.fixed) MassType.INFINITE else MassType.NORMAL)
                angularDamping = 0.0
                linearDamping = 0.0
                isBullet = !spec.fixed
                rotate(Math.toRadians(spec.angle))
                translate(spec.x / metre, spec.y / metre)
            }
            world.addBody(body)
            active[spec.id] = body
            previous[spec.id] = body.transform.rotationAngle
            angles[spec.id] = spec.angle
        }
        onFrame(frame, active.mapValues { (id, body) ->
            val x = body.transform.translationX * metre
            val y = body.transform.translationY * metre
            val angle = angles.getValue(id)
            check(x.isFinite() && y.isFinite() && angle.isFinite()) { "Non-finite physics result for layer $id at frame $frame" }
            PhysicsPose(x, y, angle)
        })
    }
}

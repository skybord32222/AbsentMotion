package app.absentmotion.physics

import org.junit.Assert.*
import org.junit.Test

class PhysicsSettingsTest {
    private val left = PhysicsBody(1, PhysicsShape.Circle, 30.0, 30.0, 60.0, 100.0, 0.0, 0, 90, false)
    private val right = left.copy(id = 2, x = 150.0, fixed = true)
    private val launch = BodySettings(speed = 2.0, direction = 0.0)
    private fun run(a: BodySettings, b: BodySettings = BodySettings(), w: WorldSettings = WorldSettings(gravity = 0.0)): PhysicsPose {
        var end: PhysicsPose? = null
        simulatePhysics(listOf(left.copy(settings = a), right.copy(settings = b)), 0, 90, 30, w) { _, poses -> end = poses.getValue(1L) }
        return end!!
    }

    @Test fun gravityAndInitialMotionFollowTheChosenWorldClock() {
        val reversed = run(BodySettings(gravityScale = -1.0), w = WorldSettings(gravity = 2.0))
        assertTrue(reversed.y < -500)
        val normal = run(BodySettings(speed = 1.0, direction = 90.0, spin = 30.0))
        val slow = run(BodySettings(speed = 1.0, direction = 90.0, spin = 30.0), w = WorldSettings(gravity = 0.0, divider = 2.0))
        assertEquals(400.0, normal.y, 0.01)
        assertEquals(250.0, slow.y, 0.01)
        assertEquals(90.0, normal.angle, 0.01)
        assertTrue(run(BodySettings(spin = 180.0, fixedRotation = true)).angle == 0.0)
    }

    @Test fun sensorsFiltersAndGlobalResponseDoNotBecomeUnintendedWalls() {
        assertTrue(run(launch).x < 150.0)
        assertTrue(run(launch, BodySettings(mode = CollisionMode.Sensor)).x > 400.0)
        assertTrue(run(launch, BodySettings(mode = CollisionMode.Disabled)).x > 400.0)
        assertTrue(run(launch.copy(mask = 1), BodySettings(group = 1)).x > 400.0)
        assertTrue(run(launch, BodySettings(mask = 0)).x > 400.0)
        assertTrue(run(launch, w = WorldSettings(gravity = 0.0, response = false)).x > 400.0)
        val w = WorldSettings(gravity = 0.0, response = false, width = 260.0, height = 240.0, walls = setOf(Boundary.Right))
        assertTrue(run(launch, w = w).x < 260.0)
        assertTrue(run(launch.copy(mode = CollisionMode.Sensor), w = w).x > 400.0)
    }
    @Test fun logicalSensorContactsAreStableAndHonorBothMasks() {
        fun events(mode: CollisionMode, mask: Int): List<PhysicsContact> = buildList {
            val bodies = listOf(left.copy(settings = launch), right.copy(settings = BodySettings(mode = mode, mask = mask)))
            simulatePhysics(bodies, 0, 90, 30, WorldSettings(gravity = 0.0, response = false), { add(it) }) { _, _ -> }
        }
        val observed = events(CollisionMode.Sensor, 31)
        assertEquals(listOf(true, false), observed.map { it.began })
        assertTrue(observed.first().frame < observed.last().frame)
        assertTrue(observed.all { it.pair == ContactPair(1, 2) })
        assertEquals(observed, events(CollisionMode.Sensor, 31))
        assertTrue(events(CollisionMode.Sensor, 0).isEmpty())
        assertTrue(events(CollisionMode.Disabled, 31).isEmpty())
    }

    @Test fun dampingFrictionRestitutionAndMassChangeTheMotion() {
        val mover = left.copy(shape = PhysicsShape.Box, width = 24.0, height = 24.0)
        val ground = right.copy(shape = PhysicsShape.Box, width = 1000.0, height = 20.0, x = 200.0, y = 150.0)
        fun path(bodies: List<PhysicsBody>, w: WorldSettings): List<PhysicsPose> = buildList {
            simulatePhysics(bodies, 0, 90, 30, w) { _, poses -> add(poses.getValue(1L)) }
        }
        fun sliding(mu: Double): Double {
            val opt = launch.copy(friction = mu, bounce = 0.0, fixedRotation = true)
            return path(listOf(mover.copy(settings = opt), ground.copy(settings = opt)), WorldSettings()).last().x
        }
        assertTrue(sliding(0.0) > sliding(1.0) + 150.0)
        fun bounce(e: Double): Double {
            val opt = BodySettings(bounce = e)
            return path(listOf(left.copy(y = 10.0, settings = opt), ground.copy(settings = opt)), WorldSettings()).drop(20).minOf { it.y }
        }
        assertTrue(bounce(1.0) < bounce(0.0) - 40.0)
        val free = WorldSettings(gravity = 0.0)
        fun impact(density: Double) = path(listOf(left.copy(settings = launch.copy(density = density)), right.copy(fixed = false)), free).last().x
        assertTrue(impact(10.0) > impact(0.2) + 150.0)
        val damped = path(listOf(left.copy(settings = launch.copy(spin = 90.0, angularDrag = 2.0, linearDrag = 2.0))), free).last()
        assertTrue(damped.x < 250.0 && damped.angle in 10.0..90.0)
    }

    @Test fun sensorsOverlappingFromActivationReportTheActualFrameEvenWhenBothAreStatic() {
        val sensor = left.copy(fixed = true, settings = BodySettings(mode = CollisionMode.Sensor))
        val target = right.copy(x = sensor.x, first = 5, last = 8)
        val observed = mutableListOf<PhysicsContact>()
        simulatePhysics(listOf(sensor, target), 0, 10, 30, WorldSettings(gravity = 0.0), observed::add) { _, _ -> }
        assertEquals(listOf(5 to true, 9 to false), observed.map { it.frame to it.began })
    }

    @Test fun projectFramesScaleAndDirectionAreIndependentOfUiRefresh() {
        for (fps in listOf(24, 30, 60)) {
            var last: PhysicsPose? = null
            simulatePhysics(listOf(left.copy(settings = launch.copy(direction = 180.0))), 0, fps, fps,
                WorldSettings(gravity = 0.0, pixelsPerMetre = 50.0, substeps = 4)) { _, poses -> last = poses.getValue(1L) }
            assertEquals(-40.0, last!!.x, 1e-8)
            assertEquals(100.0, last!!.y, 1e-8)
        }
    }

    @Test fun twoBoxesStackOnAStaticFloorWithoutSinking() {
        val a = left.copy(shape = PhysicsShape.Box, width = 80.0, y = 220.0, last = 180, settings = BodySettings(bounce = 0.0))
        val b = a.copy(id = 2, y = 184.0)
        val floor = right.copy(id = 3, x = a.x, y = 250.0, shape = PhysicsShape.Box, width = 400.0, height = 20.0, last = 180)
        var result = emptyMap<Long, PhysicsPose>()
        simulatePhysics(listOf(a,b,floor), 0, 180, 30) { _, p -> result = p }
        assertEquals(225.0, result.getValue(1).y, 2.0)
        assertEquals(195.0, result.getValue(2).y, 2.5)
    }

    @Test fun fastBodyCannotTunnelThroughThinWallWithContinuousDetection() {
        val bullet = left.copy(shape = PhysicsShape.Circle, width = 6.0, height = 6.0, x = 30.0, settings = launch.copy(speed = 40.0, bounce = 0.0))
        val barrier = right.copy(shape = PhysicsShape.Box, x = 110.0, width = 2.0, height = 200.0, settings = BodySettings(bounce = 0.0))
        fun furthest(continuous: Boolean): Double {
            var x = bullet.x
            simulatePhysics(listOf(bullet, barrier), 0, 3, 30, WorldSettings(gravity = 0.0, substeps = 1, continuous = continuous)) { _, p ->
                x = maxOf(x, p.getValue(1).x)
            }
            return x
        }
        assertTrue(furthest(true) < barrier.x + 1.0)
        assertTrue(furthest(false) > barrier.x + 100.0)
    }

    @Test fun largeActivationCanCancelBeforeFirstFrameIsPublished() {
        val many = (1L..600L).map { id -> left.copy(id = id, x = 100.0 * id, fixed = true) }
        var checks = 0
        var emitted = false
        try {
            simulatePhysics(many, 0, 1, 30, WorldSettings(), {}, {
                if (++checks == 12) throw InterruptedException()
            }) { _, _ -> emitted = true }
            fail("Activation should have been cancelled")
        } catch (_: InterruptedException) { }
        assertFalse(emitted)
    }

}

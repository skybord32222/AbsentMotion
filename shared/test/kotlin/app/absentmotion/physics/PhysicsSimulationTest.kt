package app.absentmotion.physics

import org.junit.Assert.*
import org.junit.Test

class PhysicsSimulationTest {
    private val ball = PhysicsBody(1, PhysicsShape.Circle, 40.0, 40.0, 100.0, 20.0, 0.0, 2, 90, false)
    private val floor = PhysicsBody(3, PhysicsShape.Box, 500.0, 20.0, 150.0, 250.0, 0.0, 0, 90, true)
    private val box = PhysicsBody(2, PhysicsShape.Box, 40.0, 40.0, 220.0, 40.0, 15.0, 0, 80, false)

    @Test fun dropHitsFloorAndRestartsWithoutDependingOnInputOrder() {
        val bodies = listOf(ball, floor, box)
        fun run(input: List<PhysicsBody>) = buildMap {
            simulatePhysics(input, 0, 90, 30) { frame, poses -> put(frame, poses) }
        }
        val frames = run(bodies)
        assertEquals(frames, run(bodies.reversed()))
        assertFalse(frames.getValue(1).containsKey(ball.id))
        assertEquals(20.0, frames.getValue(2).getValue(ball.id).y, 0.00001)
        assertTrue(frames.getValue(15).getValue(ball.id).y > 65.0)
        assertTrue(frames.values.mapNotNull { it[ball.id] }.all { it.y < 225.0 })
        assertEquals(220.0, frames.getValue(90).getValue(ball.id).y, 2.0)
        assertEquals(250.0, frames.getValue(90).getValue(floor.id).y, 0.00001)
        assertTrue(frames.getValue(45).getValue(box.id).y > 175.0)
        assertFalse(frames.getValue(81).containsKey(box.id))
    }
    @Test fun singleFrameObstacleParticipatesForItsOneActiveFrame() {
        val moving = ball.copy(y = 95.0, first = 0, last = 2)
        val obstacle = floor.copy(y = 110.0, first = 0, last = 0)
        fun run(specs: List<PhysicsBody>) = buildMap {
            simulatePhysics(specs, 0, 2, 30) { frame, poses -> put(frame, poses) }
        }
        val free = run(listOf(moving))
        val blocked = run(listOf(moving, obstacle))
        assertTrue(blocked.getValue(0).containsKey(obstacle.id))
        assertFalse(blocked.getValue(1).containsKey(obstacle.id))
        assertTrue(blocked.getValue(1).getValue(moving.id).y < free.getValue(1).getValue(moving.id).y - 0.1)
    }

}

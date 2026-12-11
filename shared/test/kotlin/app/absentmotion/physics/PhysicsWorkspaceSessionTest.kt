package app.absentmotion.physics

import org.junit.Assert.*
import org.junit.Test
import kotlinx.coroutines.launch

class PhysicsWorkspaceSessionTest {
    @Test fun editingThenUndoRestoresPhysicsWithoutRewindingNavigation() {
        val original = WorkspaceSetup(WorldSettings())
        val first = PhysicsHistory(original).edit(original.copy(poses = mapOf(2L to Placement(10.0, 0.0, 30.0))))
        val second = first.edit(first.current.copy(world = first.current.world.copy(gravity = 3.0)))
        assertEquals(first.current, second.undo().current)
        assertEquals(original, second.undo().undo().current)
        assertEquals(second.current, second.undo().redo().current)
        assertFalse(second.undo().edit(original.copy(world = WorldSettings(gravity = 4.0))).canRedo)
        assertSame(second, second.edit(second.current))
    }
    @Test fun playRestartStepAndLoopUseCachedCompositionFrames() {
        val range = 12..14
        assertEquals(12, previewStep(12, -1, range, false))
        assertEquals(14, previewStep(14, 1, range, false))
        assertEquals(12, previewStep(14, 1, range, true))
        assertEquals(14, previewStep(12, -1, range, true))
        assertEquals(13, previewStep(12, 1, range, true))
    }

    @Test fun pickUsesRotatedBodyCoordinatesAndViewportRoundTrips() {
        val box = PhysicsBody(9, PhysicsShape.Box, 40.0, 10.0, 100.0, 80.0, 90.0, 0, 5, false)
        val pose = PhysicsPose(box.x, box.y, box.angle)
        assertTrue(box.hit(pose, 100.0, 96.0))
        assertFalse(box.hit(pose, 116.0, 80.0))
        val view = ViewTransform.fit(200,160,640,360,2.0,15.0,-21.0)
        assertEquals(116.0, view.toX(view.x(116.0)), 1e-9)
        assertEquals(80.0, view.toY(view.y(80.0)), 1e-9)
        val moved = box.placed(Placement(-5.0, 10.0, 25.0))
        assertEquals(95.0, moved.x, 0.0)
        assertEquals(115.0, moved.angle, 0.0)
        assertEquals(100.0, box.x, 0.0)
    }

    @Test fun stoppingBakeRetainsDraftAndAllowsRetryAfterCleanup() = kotlinx.coroutines.runBlocking {
        val gate=PhysicsSessionGate()
        val draft=PhysicsHistory(WorkspaceSetup(WorldSettings())).edit(WorkspaceSetup(WorldSettings(gravity=4.0)))
        var committed=false
        assertTrue(gate.beginBake())
        val job=kotlinx.coroutines.CoroutineScope(coroutineContext).launch(start=kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            try { kotlinx.coroutines.delay(10000); committed=true } finally { gate.endBake() }
        }
        assertTrue(gate.stopBake { job.cancel() }); job.join()
        assertFalse(committed); assertEquals(4.0,draft.current.world.gravity,0.0)
        assertTrue(draft.canUndo); assertTrue(gate.beginBake());gate.endBake()
        assertFalse(gate.stopBake { fail("Idle draft incorrectly canceled") })
    }

    @Test fun lateDragCannotChangeCapturedBakeOrDismissedSession() {
        val gate = PhysicsSessionGate()
        var edits = 0
        val queued = { gate.edit { edits++ } }
        queued()
        assertTrue(gate.beginBake()); assertFalse(gate.beginBake()); queued()
        assertEquals(1, edits)
        gate.endBake(); queued()
        assertEquals(2, edits)
        assertTrue(gate.beginBake()); gate.dismiss(); gate.endBake(); queued(); assertFalse(gate.beginBake())
        assertEquals(2, edits)
        assertFalse(validPhysicsPose(Double.MAX_VALUE, false))
        assertFalse(validPhysicsPose(36001.0, true))
        assertTrue(validPhysicsPose(-5000.0, false))
    }
}

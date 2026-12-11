package app.absentmotion.editor

import app.absentmotion.model.*
import app.absentmotion.physics.*
import org.junit.Assert.*
import org.junit.Test

class PhysicsBakeTest {
    private fun primitive(id: Long, shape: String, x: Float, y: Float, w: Float, h: Float) =
        Layer(XmlNode("shape", mapOf("id" to "$id", "s" to shape, "startTime" to "0", "endTime" to "2999")))
            .withTransform("location", x, y, 17f).withProp("size", "vec2", w/2, h/2)

    @Test fun teleportUsesAnEditableNativeHoldEvenBetweenDisplayFrames() {
        val layer=primitive(7,".circle",12f,18f,20f,20f)
        val scene=Scene(Scene.create("Jump",320,240,30,0).node.with("totalTime","2999").copy(children=listOf(layer.node)))
        val samples=(0..10).associateWith { f -> mapOf(7L to if(f<5) PhysicsPose(12.0,18.0,15.0) else PhysicsPose(180.0,110.0,75.0,discontinuity=f==5)) }
        val built=bakePhysics(scene,samples,setOf(7),PhysicsBakeOptions(optimise=true,positionError=99.0,angleError=99.0))
        val saved=Scene.parse(transferPhysicsBake(scene,built,setOf(7),0..10){}.toXml())
        val output=saved.layer(7)!!
        val t5=layer.at(scene.frameTime(5),30).t
        for(ref in listOf(PropRef.Location,PropRef.Rotation)) assertEquals(HoldEasing,output.keyframes(ref).minBy { kotlin.math.abs(it.t-t5) }.e)
        for(ms in scene.frameTime(4) until scene.frameTime(5)) {
            val at=output.at(ms,30)
            assertEquals(12f,at.location[0],0.01f); assertEquals(15f,at.transform("rotation",0f)[0],0.01f)
        }
        assertEquals(180f,output.at(scene.frameTime(5),30).location[0],0.01f)
        assertEquals(75f,output.at(scene.frameTime(5),30).transform("rotation",0f)[0],0.01f)
    }

    @Test fun nativeKinematicTrackKeepsItsOriginalEditableKeysWhenNeverReleased() {
        val base = primitive(7, ".circle", 50f, 50f, 20f, 20f)
        val keys = listOf(Keyframe(0f,"50,50,17"), Keyframe(1f,"110,75,17"))
        val layer = base.withElement(PropRef.Location, base.element(PropRef.Location)!!.withKeyframes(keys))
        val scene = Scene(Scene.create("Authored",400,400,30,0).node.with("totalTime","2999").copy(children=listOf(layer.node)))
        val body = physicsBody(scene,layer,0,50,false,BodySettings(behavior=BodyBehavior.Kinematic,handoff=Handoff.Never))!!
        assertTrue(body.lastSourceKey >= 80)
        val samples = buildMap { simulatePhysics(listOf(body),0,50,scene.fps) { f,p -> put(f,p) } }
        for ((f,p) in samples) {
            val xy = layer.at(scene.frameTime(f),scene.fps).location
            assertEquals(xy[0].toDouble(),p.getValue(7).x,0.001)
            assertEquals(xy[1].toDouble(),p.getValue(7).y,0.001)
        }
        val changed = transferPhysicsBake(scene,bakePhysics(scene,samples,setOf(7)),setOf(7),0..50) {}
        assertEquals(layer.element(PropRef.Location),changed.layer(7)!!.element(PropRef.Location))
    }

    @Test fun ordinaryEditorTracksMatchCollisionPreviewAndUndoAsOneChange() {
        val originalBall = primitive(1, ".circle", 100f, 20f, 40f, 40f).withTransform("opacity", 0.3f)
        val ball = originalBall.withElement(PropRef.Location, originalBall.element(PropRef.Location)!!.with("loop", "repeat").with("loopPause", "0"))
        val ground = primitive(2, ".rect", 120f, 250f, 500f, 20f)
        val locked = primitive(3, ".circle", 90f, 90f, 20f, 20f).withLock("all")
        val source = Scene(Scene.create("Drop", 400, 400, 30, 0).node.with("totalTime", "2999").copy(children = listOf(ball.node, ground.node, locked.node)))
        val bodies = listOf(physicsBody(source, ball, 5, 75, false)!!, physicsBody(source, ground, 5, 75, true)!!)
        assertNull(physicsBody(source, locked, 5, 75, false))
        val samples = buildMap { simulatePhysics(bodies, 5, 75, source.fps) { f, p -> put(f, p) } }
        assertTrue(source.layer(1)!!.keyframes(PropRef.Location).isEmpty())
        val baked = bakePhysics(source, samples, setOf(1L))
        val moving = baked.layer(1)!!
        assertTrue(moving.keyframes(PropRef.Location).size > 1)
        assertNull(moving.element(PropRef.Location)!!["loop"])
        assertNull(moving.element(PropRef.Location)!!["loopPause"])
        for ((frame, poses) in samples) {
            val at = moving.at(source.frameTime(frame), source.fps)
            assertEquals(poses.getValue(1L).y, at.location[1].toDouble(), 0.02)
            assertEquals(17f, at.location[2], 0.001f)
            assertEquals(0.3f, at.opacity, 0.001f)
        }
        for (f in listOf(0,4,76,89)) assertEquals(20f, moving.at(source.frameTime(f), source.fps).location[1], 0.01f)
        assertEquals(ground.node, baked.layer(2)!!.node)
        assertEquals(locked.node, baked.layer(3)!!.node)
        var current = source
        val history = EditHistory({ current }) { next, _ -> current = next }
        history.edit(null, baked)
        history.undo()
        assertEquals(source, current)
        history.redo()
        assertEquals(baked, current)
    }
    @Test fun offCentrePivotAndRotatingBoxBakeInScreenCoordinates() {
        val box = primitive(1, ".rect", 110f, 42f, 64f, 30f)
            .withTransform("pivot", 7f, -4f, 0f).withTransform("rotation", 24f)
        val floor = primitive(2, ".rect", 120f, 250f, 500f, 20f)
        val scene = Scene(Scene.create("Spin", 400, 400, 30, 0).node.with("totalTime", "2999").copy(children = listOf(box.node, floor.node)))
        val bodies = listOf(physicsBody(scene, box, 0, 80, false)!!, physicsBody(scene, floor, 0, 80, true)!!)
        val input = buildMap { simulatePhysics(bodies, 0, 80, scene.fps) { f, p -> put(f, p) } }
        val result = bakePhysics(scene, input, setOf(1L)).layer(1)!!
        assertTrue(result.keyframes(PropRef.Rotation).isNotEmpty())
        for ((frame, poses) in input) {
            val pose = poses.getValue(1L)
            val at = result.at(scene.frameTime(frame), scene.fps)
            val theta = Math.toRadians(at.transform("rotation", 0f)[0].toDouble())
            val centreX = at.location[0] - 7 * kotlin.math.cos(theta) - 4 * kotlin.math.sin(theta)
            val centreY = at.location[1] - 7 * kotlin.math.sin(theta) + 4 * kotlin.math.cos(theta)
            assertEquals(pose.x, centreX, 0.03)
            assertEquals(pose.y, centreY, 0.03)
            assertEquals(pose.angle, Math.toDegrees(theta), 0.01)
        }
    }

    @Test fun dismissedOrStaleSessionCannotCommitAlreadyQueuedResults() {
        val source = Scene.create("Pending", 400, 400, 30, 0)
        var applied = 0
        val dismissed = PhysicsApplyGuard(source)
        val queued = { dismissed.applyIfCurrent(source) { applied++ } }
        dismissed.dismiss()
        assertFalse(queued())
        val live = PhysicsApplyGuard(source)
        assertFalse(live.applyIfCurrent(source.withTitle("Edited")) { applied++ })
        assertEquals(0, applied)
        assertTrue(live.applyIfCurrent(source) { applied++ })
        assertEquals(1, applied)
    }


    @Test fun optimizedRangeMatchesDenseEvaluationKeepsProtectedFramesAndNativeBlur() {
        val box = primitive(9, ".rect", 30f, 45f, 20f, 14f)
        val scene = Scene(Scene.create("Output", 400, 300, 30, 0).node.with("totalTime", "2999").copy(children = listOf(box.node)))
        val points = (8..40).associateWith { f -> mapOf(9L to PhysicsPose(30.0 + f * 2.0, 45.0, f * 12.0)) }
        val dense = bakePhysics(scene, points, setOf(9L))
        val packed = bakePhysics(scene, points, setOf(9L), PhysicsBakeOptions(true, 0.5, 0.1, setOf(21), true))
        val a = dense.layer(9)!!; val b = packed.layer(9)!!
        assertTrue(b.keyframes(PropRef.Location).size < a.keyframes(PropRef.Location).size)
        assertTrue(b.node.children.any { it.name == "effect" && it["id"] == "absent.motionblur" })
        assertFalse(a.node.children.any { it.name == "effect" })
        val event = b.at(scene.frameTime(21), scene.fps).t
        assertTrue(b.keyframes(PropRef.Location).any { kotlin.math.abs(it.t - event) < 0.000001f })
        for (f in 0..scene.lastFrame) {
            val x = a.at(scene.frameTime(f),scene.fps); val y = b.at(scene.frameTime(f),scene.fps)
            assertEquals(x.location[0], y.location[0], 0.5f)
            assertEquals(x.transform("rotation",0f)[0], y.transform("rotation",0f)[0], 0.1f)
        }
    }
}

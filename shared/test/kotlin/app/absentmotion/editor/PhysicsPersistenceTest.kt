package app.absentmotion.editor

import app.absentmotion.model.*
import app.absentmotion.physics.*
import org.junit.Assert.*
import org.junit.Test

class PhysicsPersistenceTest {
    private fun box(id: Long) = Layer(XmlNode("shape", mapOf("id" to "$id", "s" to ".rect", "startTime" to "0", "endTime" to "999")))
        .withTransform("location", 50f, 25f, 7f).withProp("size", "vec2", 10f, 12f)
    private fun scene() = Scene(Scene.create("Input", 320, 200, 30, 0).node.with("totalTime", "999").copy(children = listOf(box(3).node)))
    @Test fun userRangeHasNoClipBoundButRejectsInvalidOrUnrepresentableFrames() {
        assertEquals(80..130, physicsFrameRange(80, 130, 30))
        assertEquals(80..80, physicsFrameRange(80, 80, 30))
        assertNull(physicsFrameRange(-1, 100, 30))
        assertNull(physicsFrameRange(80, 79, 30))
        assertNull(physicsFrameRange(80, 500_080, 30))
        assertNull(physicsFrameRange(Int.MAX_VALUE - 1, Int.MAX_VALUE - 1, 30))
        assertNull(physicsFrameRange(100_000_000, 100_000_001, 30))
    }

    @Test fun optInExtensionBakesBeyondSceneAndKeepsOtherClipsAndAbsoluteKeys() {
        val authored = box(3).withTimes(100, 999)
            .withElement(PropRef.Location, XmlNode("location").withKeyframes(listOf(
                Keyframe(0.20f, "50,25,7"), Keyframe(0.80f, "80,25,7"))))
        val other = box(4)
        val locked = box(5).withLock("timing")
        val input = scene().withLayers(listOf(authored, other, locked))
        val range = 0..43
        assertTrue(input.lastFrame < range.last)
        assertEquals(29, physicsBody(input, authored, range.first, range.last, false)!!.last)
        val extended = physicsExtendedScene(input, setOf(3L, 5L), range)
        val extendedBody = extended.layer(3)!!
        assertEquals(0, extendedBody.startTime)
        assertEquals(43, extended.lastFrame)
        assertEquals(other.node, extended.layer(4)!!.node)
        assertEquals(locked.node, extended.layer(5)!!.node)
        assertEquals(authored.keyframes(PropRef.Location).map { authored.timeOf(it.t) },
            extendedBody.keyframes(PropRef.Location).map { extendedBody.timeOf(it.t) })

        val body = physicsBody(extended, extendedBody, range.first, range.last, false)!!
        assertEquals(range.first, body.first)
        assertEquals(range.last, body.last)
        val samples = buildMap { simulatePhysics(listOf(body), range.first, range.last, extended.fps) { f, poses -> put(f, poses) } }
        val result = Scene.parse(transferPhysicsBake(extended, bakePhysics(extended, samples, setOf(3)), setOf(3), range) {}.toXml())
        assertEquals(43, result.lastFrame)
        for (f in range) {
            val actual = result.layer(3)!!.at(result.frameTime(f), result.fps)
            val expected = samples.getValue(f).getValue(3)
            assertEquals(expected.x, actual.location[0].toDouble(), 0.02)
            assertEquals(expected.y, actual.location[1].toDouble(), 0.02)
        }
        assertEquals(other.node, result.layer(4)!!.node)
        assertEquals(locked.node, result.layer(5)!!.node)
    }

    @Test fun explicitExtensionRangeCanBeSavedBeforeTheCompositionIsChanged() {
        val original = scene()
        val setting = PhysicsRecord(WorkspaceSetup(WorldSettings()), 80, 100, emptyMap(), extendClips = true)
        val restored = Scene.parse(original.withPhysicsRecord(setting).toXml())
        assertEquals(setting, restored.physicsRecord().record)
        assertEquals(original.lastFrame, restored.lastFrame)
        assertEquals(original.layers, restored.layers)
        assertFalse(Scene.parse(original.withPhysicsRecord(setting.copy(extendClips = false)).toXml())
            .physicsRecord().record!!.extendClips)
    }

    @Test fun dormantAndDrivenProduceEditableOrdinaryTracksMatchingEveryPreviewFrame() {
        val original=scene()
        for(mode in listOf(BodyBehavior.Dormant,BodyBehavior.Driven)) {
            val settings=BodySettings(behavior=mode,tension=8.0)
            val body=physicsBody(original,original.layer(3)!!,0,25,false,settings)!!
            val incoming=body.copy(id=4,x=body.x-42,settings=BodySettings(speed=1.2,direction=0.0,gravityScale=0.0),source=null)
            val bodies=if(mode==BodyBehavior.Dormant) listOf(body,incoming) else listOf(body.copy(source={ f->PhysicsPose(body.x+f*3,body.y+f,f*2) }))
            val samples=buildMap { simulatePhysics(bodies,0,25,30,WorldSettings(gravity=if(mode==BodyBehavior.Dormant) 3.0 else 0.0)) { f,poses->put(f,poses) } }
            val baked=Scene.parse(bakePhysics(original,samples,setOf(3)).toXml())
            val layer=baked.layer(3)!!
            for(ref in listOf(PropRef.Location,PropRef.Rotation)) assertTrue(layer.keyframes(ref).size>=2)
            assertTrue(samples.getValue(25).getValue(3).x>body.x+1)
            for((frame,poses) in samples) {
                val expected=poses.getValue(3)
                val evaluated=layer.at(baked.frameTime(frame),baked.fps)
                assertEquals(expected.x,evaluated.location[0].toDouble(),0.01)
                assertEquals(expected.y,evaluated.location[1].toDouble(),0.01)
                assertEquals(expected.angle,baked.place(layer,baked.frameTime(frame)).rot.toDouble(),0.01)
            }
        }
    }

    @Test fun stableIdSurvivesEditorReorderingAndDuplicationWhileRegroupOrDeleteWarn() {
        val source=scene()
        val id=3L
        val original=source.layer(id)!!
        val setup=WorkspaceSetup(WorldSettings(),enabled=mapOf(id to false))
        val record=PhysicsRecord(setup,0,20,mapOf(id to capturePhysicsInput(original)),mapOf(id to physicsInputStamp(original)))
        val saved=source.withPhysicsRecord(record)
        val copy=copyLayers(listOf(original),preserveOutsideParents=true,newId=saved.freeLayerIds()).single()
        val duplicated=saved.addAbove(copy,id)
        val reordered=duplicated.reorder(id,duplicated.layers.indexOfFirst { it.id==copy.id })
        assertNotEquals(duplicated.layers.map { it.id },reordered.layers.map { it.id })
        for(state in listOf(duplicated,reordered,reordered.update(id) { it.withLabel("renamed") })) {
            val loaded=Scene.parse(state.toXml()).physicsRecord()
            assertFalse(loaded.warning);assertEquals(record,loaded.record)
            assertFalse(copy.id in loaded.record!!.inputs)
        }
        val grouped=reordered.grouped(setOf(id),null,500L,"group")
        assertNotNull(grouped.layer(500L)!!.nested!!.layer(id))
        for(state in listOf(grouped,reordered.remove(id))) {
            val loaded=Scene.parse(state.toXml()).physicsRecord()
            assertTrue(loaded.warning);assertEquals(record,loaded.record)
            assertFalse(copy.id in loaded.record!!.inputs)
        }
    }

    @Test fun automaticAndExplicitZeroAnchorsRemainDistinctAfterReopening() {
        for(explicit in listOf(false,true)) {
            val body=BodySettings(behavior=BodyBehavior.Driven,anchorExplicit=explicit)
            val setup=WorkspaceSetup(WorldSettings(),properties=mapOf(3L to body))
            val stored=scene().withPhysicsRecord(PhysicsRecord(setup,0,20,emptyMap())).toXml()
            assertEquals(explicit,Scene.parse(stored).physicsRecord().record!!.setup.properties.getValue(3L).anchorExplicit)
            val legacy=stored.replace(" anchorExplicit=\"$explicit\"","")
            assertTrue(Scene.parse(legacy).physicsRecord().record!!.setup.properties.getValue(3L).anchorExplicit)
        }
    }

    @Test fun animationAndPortablePresetsSurviveReopenWithoutProjectReferences() {
        val keys=mapOf(PhysicsProperty.Bounce to listOf(PhysicsKey(1,0.1),PhysicsKey(9,0.9,PhysicsCurve.Smooth)))
        val world=WorldSettings(width=320.0,height=200.0,walls=setOf(Boundary.Bottom),keys=mapOf(PhysicsProperty.Gravity to listOf(PhysicsKey(0,1.5))))
        val body=BodySettings(keys=keys,jump=JumpSettings(true,target=3),triggerSensor=3)
        val setup=WorkspaceSetup(world,properties=mapOf(3L to body))
        val project=scene().withPhysicsRecord(PhysicsRecord(setup,0,20,emptyMap()))
        assertEquals(setup,Scene.parse(project.toXml()).physicsRecord().record!!.setup)
        val dir=java.nio.file.Files.createTempDirectory("physics-preset-test").toFile()
        try {
            val file=dir.resolve("presets.xml")
            val store=app.absentmotion.library.PhysicsPresetStore(file)
            store.save(app.absentmotion.library.PhysicsPreset("Jump",body=body))
            store.save(app.absentmotion.library.PhysicsPreset("Pool",world=world))
            val reopened=app.absentmotion.library.PhysicsPresetStore(file).list()
            assertEquals(body.copy(triggerSensor=null,jump=body.jump.copy(enabled=false,target=null)),reopened.single { it.name=="Jump" }.body)
            val savedWorld=reopened.single { it.name=="Pool" }.world!!
            assertEquals(world.keys,savedWorld.keys);assertEquals(world.walls,savedWorld.walls)
            assertFalse(file.readText().contains("input"));assertFalse(file.readText().contains("id="))
            store.delete(reopened.first());assertEquals(1,store.list().size)
        } finally { dir.deleteRecursively() }
    }
    @Test fun saveOnlyRoundTripsAllSettingsAndKeepsOrdinaryLayersUnchanged() {
        val scene = scene()
        val setup = WorkspaceSetup(WorldSettings(width=320.0,height=200.0,gravity=4.0,walls=setOf(Boundary.Bottom)),
            enabled=mapOf(3L to false), properties=mapOf(3L to BodySettings(bounce=0.83, mask=7, behavior=BodyBehavior.Driven, handoff=Handoff.Frame, handoffFrame=13, wait=DormantWait.GravityFree, tension=5.25, damping=0.55, anchorX=-7.5, anchorY=2.5, triggerSensor=4L, triggerPolicy=TriggerPolicy.Offset, exportContacts=true, jump=JumpSettings(true,false,7,true,VelocitySource.OwnInitial,VelocitySource.DestinationCurrent,-2.5,true),portal=PortalSettings(true,9,true),fields=FieldSettings(Magnet.Repel,2.5,51.0,false,true,12.5,82.0,4.5,90),fluid=FluidSettings(true,1.25,0.55,0.75))),
            poses=mapOf(3L to Placement(1.25,-2.5,30.0)), hidden=setOf(3L), colours=mapOf(3L to 2))
        val saved = scene.withPhysicsRecord(PhysicsRecord(setup, 4, 24, mapOf(3L to capturePhysicsInput(box(3)))))
        val loaded = Scene.parse(saved.toXml())
        val record = checkNotNull(loaded.physicsRecord().record)
        assertEquals(setup, record.setup)
        assertEquals(4, record.first)
        assertEquals(24, record.last)
        assertEquals(scene.layers.map { it.node }, loaded.layers.map { it.node })
        assertFalse(saved.toXml().contains("cache"))
        assertEquals(1, loaded.node.children.count { it.name == "amPhysics" })
    }
    @Test fun contactOnlyExportRoundTripsBothPartnersAndWallsWithoutEditingTransforms() {
        val initial=scene()
        val events=listOf(PhysicsContact(2,ContactPair(1,3),true),PhysicsContact(5,ContactPair(1,3),false),
            PhysicsContact(7,ContactPair(3,boundary=Boundary.Left),true))
        val baked=initial.writeContactTracks(setOf(3),0..10,events) {}
        val stored=Scene.parse(baked.toXml()).layer(3)!!
        assertEquals(listOf(ContactMark(2,1,null,true),ContactMark(5,1,null,false),ContactMark(7,null,Boundary.Left,true)),stored.contactTrack())
        assertEquals(initial.layer(3)!!.node.child("transform"),stored.node.child("transform"))
        assertEquals(baked, baked.writeContactTracks(setOf(3),0..10,events) {})
        val trimmed=baked.writeContactTracks(setOf(3),4..6,emptyList()) {}
        assertEquals(listOf(2,7),trimmed.layer(3)!!.contactTrack().map { it.frame })
        assertEquals(initial,initial.writeContactTracks(emptySet(),0..10,events) {})
    }
    @Test fun restoredSourceIsOriginalNotPreviousBakeAndKeepsUnrelatedAppearance() {
        val scene = scene()
        val old = capturePhysicsInput(box(3))
        val setup = WorkspaceSetup(WorldSettings(), enabled=mapOf(3L to false))
        val generated = scene.update(3) { it.withTransform("location", 220f, 180f, 7f).withTransform("opacity", 0.42f) }
        val stored = generated.withPhysicsRecord(PhysicsRecord(setup, 0, 20, mapOf(3L to old)))
        val input = physicsInputScene(stored, stored.physicsRecord().record!!.inputs)
        assertEquals(50f, input.layer(3)!!.location[0], 0f)
        assertEquals(0.42f, input.layer(3)!!.opacity, 0f)
        assertEquals(220f, stored.layer(3)!!.location[0], 0f)
    }
    @Test fun unknownAndCorruptMetadataArePreservedAndOrdinarySceneRemainsReadable() {
        for (node in listOf(XmlNode("amPhysics", mapOf("version" to "42")), XmlNode("amPhysics", mapOf("version" to "1"), listOf(XmlNode("broken"))))) {
            val input = scene(); val mixed = Scene(input.node.withChild("amPhysics", node))
            val restored = Scene.parse(mixed.toXml())
            assertTrue(restored.physicsRecord().warning)
            assertNull(restored.physicsRecord().record)
            assertEquals(node, restored.node.child("amPhysics"))
            assertEquals(input.layers.map { it.node }, restored.layers.map { it.node })
        }
    }

    @Test fun secondBakeUsesSavedSourceNotLastBakeAndRecaptureIsUndoable() {
        val live = scene()
        val captured = mapOf(3L to capturePhysicsInput(live.layer(3)!!))
        val settings = WorkspaceSetup(WorldSettings(width=320.0,height=200.0), enabled=mapOf(3L to false))
        fun run(source: Scene, inputs: Map<Long,XmlNode>): Scene {
            val simulation = physicsSimulationSource(source,inputs,0)
            val body = physicsBody(simulation,simulation.layer(3)!!,0,25,false)!!
            val samples = buildMap { simulatePhysics(listOf(body),0,25,30) { f,p -> put(f,p) } }
            val result = transferPhysicsBake(source,bakePhysics(simulation,samples,setOf(3)),setOf(3),0..25) {}
            return result.withPhysicsRecord(PhysicsRecord(settings,0,25,inputs,mapOf(3L to physicsInputStamp(result.layer(3)!!))))
        }
        val one = run(live,captured)
        val restored = Scene.parse(one.toXml())
        val parsed = restored.physicsRecord()
        assertFalse(parsed.warning)
        val inputs = parsed.record!!.inputs
        val two = run(restored,inputs)
        for (f in 0..29) assertEquals(one.layer(3)!!.at(live.frameTime(f),30).location[1],two.layer(3)!!.at(live.frameTime(f),30).location[1],0.01f)
        val changed = restored.update(3) { it.withElement(PropRef.Location, XmlNode("location",mapOf("value" to "10,90,7"))) }
        assertTrue(changed.physicsRecord().warning)
        val before = PhysicsDraft(settings,inputs)
        val replacement = mapOf(3L to capturePhysicsInput(changed.layer(3)!!))
        val history = PhysicsHistory(before).edit(before.copy(inputs=replacement))
        assertEquals(inputs, history.undo().current.inputs)
        assertEquals(90f, physicsSimulationSource(changed,history.current.inputs,0).layer(3)!!.location[1],0f)
        assertEquals(25f, physicsSimulationSource(changed,history.undo().current.inputs,0).layer(3)!!.location[1],0f)
        val renamed = restored.update(3) { it.withLabel("New name") }
        assertFalse(renamed.physicsRecord().warning)
        assertTrue(restored.remove(3).physicsRecord().warning)
        assertTrue(Scene(restored.node.copy(children=restored.node.children + box(4).node)).physicsRecord().record!!.setup.enabled.keys == setOf(3L))
    }

    @Test fun savedBakeOptionsRoundTripAndOlderRecordsUseDefaults() {
        val source = scene()
        val record = PhysicsRecord(WorkspaceSetup(WorldSettings()), 2, 22, emptyMap(), outputFirst=8,
            optimise=false,blur=true,positionError=2.3,angleError=3.1)
        val saved = source.withPhysicsRecord(record)
        assertEquals(record,Scene.parse(saved.toXml()).physicsRecord().record)
        var legacy = saved.node.child("amPhysics")!!
        for (key in listOf("optimise","blur","positionError","angleError","outputFirst")) legacy = legacy.with(key,null)
        val defaults = Scene(saved.node.withChild("amPhysics",legacy)).physicsRecord().record!!
        assertTrue(defaults.optimise); assertFalse(defaults.blur)
        assertEquals(0.5,defaults.positionError,0.0); assertEquals(0.1,defaults.angleError,0.0)
        assertEquals(2, defaults.outputFirst)
    }
    @Test fun croppedSecondBakePreservesEveryOutsideFrameAndItsOriginalKeys() {
        val original = scene()
        val inputs = mapOf(3L to capturePhysicsInput(original.layer(3)!!))
        fun samples(range: IntRange, shift: Double) = range.associateWith { f -> mapOf(3L to PhysicsPose(
            50.0 + shift + f * f * 0.11, 25.0 + f * 3.0, shift + f * 4.0)) }
        val first = bakePhysics(original,samples(0..29,0.0),setOf(3),PhysicsBakeOptions(true,1.0,0.1))
        val input = physicsSimulationSource(first,inputs,0)
        val replacement = bakePhysics(input,samples(10..17,80.0),setOf(3))
        val next = transferPhysicsBake(first,replacement,setOf(3),10..17) {}
        fun loc(s:Scene,f:Int) = s.layer(3)!!.at(s.frameTime(f),s.fps)
        for (f in 0..29) {
            val expected = loc(if (f in 10..17) replacement else first,f)
            val actual = loc(next,f)
            assertArrayEquals(expected.location,actual.location,0.003f)
            assertEquals(expected.rotation,actual.rotation,0.003f)
        }
        val lo=loc(first,10).t; val hi=loc(first,17).t
        for (ref in listOf(PropRef.Location,PropRef.Rotation)) {
            val old = first.layer(3)!!.keyframes(ref).filter { it.t < lo - 0.000001f || it.t > hi + 0.000001f }
            assertTrue(next.layer(3)!!.keyframes(ref).containsAll(old))
        }
    }
}

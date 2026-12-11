package app.absentmotion.pc

import app.absentmotion.editor.*
import app.absentmotion.model.*
import app.absentmotion.physics.*
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class PhysicsReleaseProbeTest {
    @Test fun editorCommitsOneDurableChangeOnlyAfterSuccessfulInstallation() {
        val dir=java.nio.file.Files.createTempDirectory("physics-in-place-editor").toFile()
        val prior=System.getProperty("am.data")
        System.setProperty("am.data",dir.absolutePath)
        val executor=java.util.concurrent.Executors.newSingleThreadScheduledExecutor()
        val engine=app.absentmotion.engine.EngineThread(0).apply { close() }
        try {
            val source=Scene.create("Source",240,160,24,0)
            val store=app.absentmotion.library.ProjectStore(dir.resolve("data"));val id=store.create(source)
            val recovery=app.absentmotion.library.Recovery(dir.resolve("recover"))
            val saver=app.absentmotion.library.ProjectSaver(id,store,recovery,{},executor)
            val state=EditorState(id,source,store,engine,app.absentmotion.library.AppSettings(android.content.Context()),saver)
            val root=state.project
            val candidate=state.physicsCandidate(root,emptyList(),state.scene.withTitle("Baked"))
            val target=store.sceneFile(id)
            val failed=app.absentmotion.library.PhysicsInPlace.prepare(target,candidate)
            failed.stage.delete()
            assertTrue(runCatching { state.installPhysicsCandidate(root,emptyList(),candidate,failed::install) }.isFailure)
            assertEquals("Source",state.scene.title);assertFalse(state.canUndo);assertEquals("Source",store.load(id)!!.title)
            val ready=app.absentmotion.library.PhysicsInPlace.prepare(target,candidate)
            state.installPhysicsCandidate(root,emptyList(),candidate,ready::install)
            assertEquals("Baked",store.load(id)!!.title);assertEquals("Baked",state.scene.title)
            state.undo();saver.flush().get();assertEquals("Source",store.load(id)!!.title);assertFalse(state.canUndo)
            state.redo();saver.flush().get();assertEquals("Baked",store.load(id)!!.title);assertFalse(state.canRedo)
        } finally {
            executor.shutdownNow();engine.close()
            if(prior==null) System.clearProperty("am.data") else System.setProperty("am.data",prior)
            dir.deleteRecursively()
        }
    }

    @Test fun importableDropBakesAndReopensWithNormalEditableTracks() {
        val input=listOf(File("testdata/physics/drop-and-bake.xml"),File("../testdata/physics/drop-and-bake.xml")).first { it.isFile }
        val xml=input.readText()
        val scene=Scene.parse(xml)
        val bodies=scene.layers.map { physicsBody(scene,it,0,89,it.id==3L)!! }
        val contacts=mutableListOf<PhysicsContact>()
        val frames=buildMap { simulatePhysics(bodies,0,89,30,onContact=contacts::add) { f,p->put(f,p) } }
        assertTrue(contacts.any { it.began && it.pair==ContactPair(1,3) })
        val out=Scene.parse(bakePhysics(scene,frames,setOf(1L,2L)).toXml())
        assertEquals(scene.layer(3)!!.node,out.layer(3)!!.node)
        for(id in listOf(1L,2L)) for((f,poses) in frames) {
            val layer=out.layer(id)!!
            assertTrue(layer.keyframes(PropRef.Location).isNotEmpty())
            assertEquals(poses.getValue(id).y,layer.at(scene.frameTime(f),scene.fps).location[1].toDouble(),0.03)
        }
        assertEquals(xml,input.readText())
    }

    @Test fun measureRepresentativeScenesWhenRequested() {
        org.junit.Assume.assumeTrue(System.getenv("AM_PHYSICS_PROFILE")=="1")
        val rect=listOf(PVertex(-6.0,-6.0),PVertex(6.0,-6.0),PVertex(6.0,0.0),PVertex(0.0,0.0),PVertex(0.0,6.0),PVertex(-6.0,6.0))
        val mesh=physicsMesh(listOf(PhysicsContour(rect)),ColliderMode.Detailed,2)!!
        val runs=listOf(listOf(1,24,48,0),listOf(50,30,60,0),listOf(51,60,120,1),listOf(200,30,60,0),listOf(201,24,48,1),listOf(500,30,60,0),listOf(501,30,60,0),listOf(5,60,1800,1))
        for((count,fps,frames,detailed) in runs) {
            val children=(1..count).map { id ->
                Layer(XmlNode("shape", mapOf("id" to "$id","s" to ".rect","startTime" to "0","endTime" to "65000")))
                    .withTransform("location",((id%32)*20+10).toFloat(),((id/32)*20+10).toFloat(),0f).withProp("size","vec2",6f,6f).node
            }
            val scene=Scene(Scene.create("Fixture",1024,1024,fps,0).node.with("totalTime","65000").copy(children=children))
            val bodies=scene.layers.map { physicsBody(scene,it,0,frames-1,false)!!.let { b->if(detailed==1)b.copy(shape=PhysicsShape.Mesh,mesh=mesh) else b } }
            val start=System.nanoTime()
            val samples=buildMap { simulatePhysics(bodies,0,frames-1,fps,onContact={}) { f,p->put(f,p) } }
            val bake=System.nanoTime()
            val sceneOut=bakePhysics(scene,samples,bodies.map { it.id }.toSet(),PhysicsBakeOptions(optimise=true))
            val end=System.nanoTime()
            val keys=sceneOut.layers.sumOf { it.keyframes(PropRef.Location).size+it.keyframes(PropRef.Rotation).size }
            val entries=samples.values.sumOf { it.size }
            assertEquals(count*frames,entries)
            assertTrue(keys>=2*count)
            val bytes=runCatching { Class.forName("SizeAgent").getMethod("bytes",Any::class.java).invoke(null,samples) as Long }.getOrElse { if(System.getenv("AM_PHYSICS_SIZE")=="1") throw it else -1L }
            println("PHYSICS_METRIC $count $fps $frames ${count*(if(detailed==1)mesh.parts.size else 1)} $entries ${(bake-start)/1000000} ${(end-bake)/1000000} $keys $bytes")
        }
    }
}

package app.absentmotion.editor

import app.absentmotion.model.*
import app.absentmotion.physics.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class PhysicsColliderAdapterTest {
    private fun layer(id:Long,shape:String,x:Float,y:Float) = Layer(XmlNode("shape",mapOf("id" to "$id","s" to shape,"startTime" to "0","endTime" to "999")))
        .withTransform("location",x,y,3f).withProp("size","vec2",20f,20f)
    private fun scene(vararg layers:Layer) = Scene(Scene.create("Physics",300,200,30,0).node.with("totalTime","999").copy(children=layers.map { it.node }))
    @Test fun worldBakesRemainParentRelativeIncludingASimulatedParent() {
        val p=layer(1,".rect",100f,70f).withTransform("scale",2f,2f)
        val c=layer(2,".circle",20f,0f).let { it.copy(node=it.node.with("parent","1")) }
        val source=scene(p,c)
        assertEquals(140.0,physicsBody(source,c,0,29,false)!!.x,1e-6)
        val samples=(0..29).associateWith { f ->
            val a=f*14.0;val r=Math.toRadians(a)
            mapOf(1L to PhysicsPose(100.0+f,70.0,a),2L to PhysicsPose(100.0+f+40*cos(r),70.0+40*sin(r),a+f))
        }
        val baked=bakePhysics(source,samples,setOf(1,2))
        for ((frame,values) in samples) {
            val ms=source.frameTime(frame)
            val place=baked.place(baked.layer(2)!!,ms)
            val expected=values.getValue(2)
            assertEquals(expected.x,place.x.toDouble(),0.01);assertEquals(expected.y,place.y.toDouble(),0.01)
            assertEquals(expected.angle,place.rot.toDouble(),0.01);assertEquals(3f,baked.layer(2)!!.at(ms,30).location[2],0f)
        }
        val flat=p.withTransform("scale",0f,1f)
        assertNull(physicsBody(scene(flat,c),c,0,29,false))
        val wouldShear=p.withTransform("scale",2f,1f)
        assertNull(physicsBody(scene(wouldShear,c),c,0,29,false))
    }
    @Test fun detailedNativeArrowKeepsShaftAndHeadInsteadOfCentredBoxThroughBake() {
        val arrow=layer(7,".arrow",120f,80f).withProp("start","vec2",0f,0f).withProp("end","vec2",80f,0f)
            .withProp("lineWidth","float",10f).withProp("headWidth","float",40f).withProp("headLength","float",30f)
            .withTransform("scale",1.5f,1.5f).withTransform("rotation",35f)
        val source=Scene.parse(scene(arrow).toXml())
        val old=ShapeOutlines.native
        try {
            ShapeOutlines.native={ xml,_,rounded ->
                val nativeInput=Scene.parse(xml).layer(7)!!
                assertEquals(".arrow",nativeInput.shape);assertTrue(rounded)
                assertEquals(80f,nativeInput.prop("end")!!.first(),0f)
                "M0 5L50 5L50 20L80 0L50 -20L50 -5L0 -5Z"
            }
            val body=physicsBody(source,source.layer(7)!!,0,20,false,BodySettings(spin=80.0))!!
            val mesh=body.mesh!!
            assertFalse(mesh.fallback)
            assertTrue(mesh.contains(112.5,0.0))
            assertFalse(mesh.contains(30.0,18.0))
            assertEquals(120.0,body.width,0.01)
            val frames=buildMap { simulatePhysics(listOf(body),0,20,30){f,p->put(f,p)} }
            val output=Scene.parse(transferPhysicsBake(source,bakePhysics(source,frames,setOf(7)),setOf(7),0..20){}.toXml())
            val dir=java.nio.file.Files.createTempDirectory("physics-irregular-bake").toFile()
            try {
                val store=app.absentmotion.library.ProjectStore(dir)
                val id=store.create(source)
                val before=store.sceneFile(id).readBytes()
                val copy=store.preparePhysicsCopy(id,output,"Arrow copy")
                val persistedCopy=store.load(copy.id)!!
                copy.accept()
                assertArrayEquals(before,store.sceneFile(id).readBytes())
                val staged=app.absentmotion.library.PhysicsInPlace.prepare(store.sceneFile(id),output)
                staged.install()
                val inPlace=store.load(id)!!
                for(reopened in listOf(persistedCopy,inPlace)) {
                    assertEquals(output.layer(7)!!.node,reopened.layer(7)!!.node)
                    for(f in 0..20) assertEquals(output.place(output.layer(7)!!,output.frameTime(f)),reopened.place(reopened.layer(7)!!,reopened.frameTime(f)))
                }
            } finally {dir.deleteRecursively()}
            for((f,poses) in frames) {
                val transform=output.place(output.layer(7)!!,output.frameTime(f))
                val pose=poses.getValue(7)
                val ang=Math.toRadians(transform.rot.toDouble());val a=Math.toRadians(pose.angle)
                for (point in listOf(0.0 to 5.0,50.0 to 20.0,80.0 to 0.0,50.0 to -20.0)) {
                    val x=point.first*transform.sx;val y=point.second*transform.sy
                    assertEquals(pose.x+1.5*(point.first*cos(a)-point.second*sin(a)),transform.x+x*cos(ang)-y*sin(ang),0.05)
                    assertEquals(pose.y+1.5*(point.first*sin(a)+point.second*cos(a)),transform.y+x*sin(ang)+y*cos(ang),0.05)
                }
            }
        } finally { ShapeOutlines.native=old }
    }
    @Test fun insertedPlusUsesItsNativeConcaveSilhouetteThroughBake() {
        val plus=layer(6,".plus",90f,60f).withProp("size","vec2",40f,30f).withProp("stemSize","float",12f)
        val original=scene(plus); val previous=ShapeOutlines.native
        try {
            ShapeOutlines.native={xml,_,rounded ->
                val input=Scene.parse(xml).layer(6)!!
                assertEquals(".plus",input.shape);assertEquals(12f,input.prop("stemSize")!!.first(),0f);assertTrue(rounded)
                "M-6 -30L6 -30L6 -6L40 -6L40 6L6 6L6 30L-6 30L-6 6L-40 6L-40 -6L-6 -6Z"
            }
            val body=physicsBody(original,plus,0,10,false)!!;val mesh=body.mesh!!
            assertFalse(mesh.fallback);assertTrue(mesh.contains(39.0,0.0));assertTrue(mesh.contains(0.0,-29.0))
            for(x in listOf(-20.0,20.0)) for(y in listOf(-15.0,15.0)) assertFalse(mesh.contains(x,y))
            assertEquals(12.0*(80+60)-144,mesh.parts.sumOf(::polyArea),0.01)
            val samples=mutableMapOf<Int,Map<Long,PhysicsPose>>()
            simulatePhysics(listOf(body),0,10,30) { f,poses->samples[f]=poses }
            val baked=Scene.parse(bakePhysics(original,samples,setOf(6L)).toXml())
            val layer=baked.layer(6)!!
            assertEquals(plus.shape,layer.shape);assertEquals(plus.prop("stemSize")!!.toList(),layer.prop("stemSize")!!.toList())
            for((f,frame) in samples) { val p=baked.place(layer,baked.frameTime(f));val expected=frame.getValue(6)
                assertEquals(expected.x,p.x.toDouble(),0.05);assertEquals(expected.y,p.y.toDouble(),0.05);assertEquals(expected.angle,p.rot.toDouble(),0.05)
            }
        } finally {ShapeOutlines.native=previous}
    }
    @Test fun curvedNativePresetsKeepTheirRecessesAndHandleMissingOutline() {
        val old=ShapeOutlines.native
        try {
            val paths=mapOf(".teardrop" to "M20 0C20 -11.0457 8 -24 2 -60L-2 -60C-8 -24 -20 -11.0457 -20 0C-20 11.0457 -11.0457 20 2.38498e-07 20C11.0457 20 20 11.0457 20 -3.49691e-06Z",".multifoil" to "M11.7557 -16.1803C11.7557 -16.1803 12.5664 -40 -1.74846e-06 -40C-12.5664 -40 -11.7557 -16.1803 -11.7557 -16.1803C-11.7557 -16.1803 -34.159 -24.312 -38.0423 -12.3607C-41.9255 -0.409351 -19.0211 6.18034 -19.0211 6.18034C-19.0211 6.18034 -33.6778 24.9744 -23.5114 32.3607C-13.345 39.747 2.38498e-07 20 2.38498e-07 20C2.38498e-07 20 13.345 39.747 23.5114 32.3607C33.6778 24.9743 19.0211 6.18034 19.0211 6.18034C19.0211 6.18034 41.9255 -0.409364 38.0423 -12.3607C34.159 -24.312 11.7557 -16.1803 11.7557 -16.1803Z")
            for((name,path) in paths) {
                val outline=layer(1,name,100f,100f)
                val scene=scene(outline)
                ShapeOutlines.native={_,_,_->path}
                val body=physicsBody(scene,outline,0,3,false)!!
                val mesh=body.mesh!!
                assertFalse(name,mesh.fallback)
                assertTrue(mesh.contains(0.0,0.0))
                if(name==".teardrop") {
                    assertTrue(mesh.contains(0.0,-52.0));assertFalse(mesh.contains(16.0,-52.0))
                } else {
                    assertTrue(mesh.contains(0.0,-37.0));assertFalse(mesh.contains(0.0,30.0))
                }
                var frames=0
                simulatePhysics(listOf(body),0,3,30) { _,poses->assertTrue(poses.getValue(1).y.isFinite());frames++ }
                assertEquals(4,frames)
                ShapeOutlines.native={_,_,_->null}
                assertTrue(physicsBody(scene,outline,0,3,false)!!.mesh!!.fallback)
            }
        } finally { ShapeOutlines.native=old }
    }
    @Test fun actualStarEllipseGroupAndGlyphContoursHaveUsefulCollisionGeometry() {
        val star=layer(1,".star",100f,100f).withProp("outerRadius","float",24f).withProp("innerRadius","float",8f)
        val ellipse=layer(2,".circle",40f,40f).withTransform("scale",-2f,1f)
        val content=scene(star,ellipse)
        val shape=physicsBody(content,star,0,29,false)!!
        assertEquals(PhysicsShape.Mesh,shape.shape);assertFalse(shape.mesh!!.fallback)
        assertEquals(80.0,physicsBody(content,ellipse,0,29,false)!!.width,0.01)
        val group=Layer(XmlNode("embedScene",mapOf("id" to "30","startTime" to "0","endTime" to "999"),listOf(content.node)))
        val gs=scene(group)
        assertTrue(physicsBody(gs,group,0,29,false)!!.mesh!!.parts.size>1)
        val glyph=Layer(XmlNode("text",mapOf("id" to "5","size" to "18","wrapWidth" to "50","startTime" to "0","endTime" to "999"))).withContent("O")
        val gs2=scene(glyph)
        val path=parseSvgPath("M -10 -10 L 10 -10 L 10 10 L -10 10 Z M -4 -4 L -4 4 L 4 4 L 4 -4 Z").withHoles()
        val gb=physicsBody(gs2,glyph,0,29,false,BodySettings(),path)!!
        assertFalse(gb.mesh!!.contains(0.0,0.0));assertTrue(gb.mesh.contains(9.0,0.0))
        assertTrue(physicsBody(gs2,glyph,0,29,false)!!.mesh!!.fallback)
    }
}

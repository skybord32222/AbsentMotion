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

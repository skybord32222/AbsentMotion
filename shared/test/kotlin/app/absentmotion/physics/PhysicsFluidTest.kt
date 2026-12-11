package app.absentmotion.physics

import kotlin.math.*
import org.junit.Assert.*
import org.junit.Test

class PhysicsFluidTest {
    private fun square(id:Long,x:Double,y:Double,w:Double,h:Double)=PhysicsBody(id,PhysicsShape.Box,w,h,x,y,0.0,0,30,false)
    private fun run(vararg b:PhysicsBody,world:WorldSettings=WorldSettings(gravity=1.0))=buildMap { simulatePhysics(b.toList(),0,30,30,world){ f,p->put(f,p) } }
    @Test fun holesMasksAndRotatingFlowRespectTheActualRegion() {
        fun contour(r:Double,hole:Boolean)=PhysicsContour(listOf(PVertex(-r,-r),PVertex(r,-r),PVertex(r,r),PVertex(-r,r)),hole)
        val ring=physicsMesh(listOf(contour(90.0,false),contour(30.0,true)),ColliderMode.Detailed,4)!!
        val box=square(1,0.0,0.0,8.0,8.0)
        val pool=square(2,0.0,0.0,180.0,180.0).copy(shape=PhysicsShape.Mesh,mesh=ring,fixed=true,settings=BodySettings(fluid=FluidSettings(true,2.0,0.0,0.0)))
        val world=WorldSettings(gravity=1.0,response=false)
        fun gy(body:PhysicsBody,region:PhysicsBody)=run(body,region,world=world).getValue(6).getValue(1L).y
        assertTrue(gy(box,pool)>1.0)
        val side=box.copy(x=55.0);assertTrue(gy(side,pool)<-1.0)
        assertTrue(gy(side.copy(settings=side.settings.copy(mask=0)),pool)>1.0)
        val rotating=pool.copy(fixed=false,settings=pool.settings.copy(behavior=BodyBehavior.Kinematic,handoff=Handoff.Never,fluid=FluidSettings(true,1.0,4.0,0.0)),
            source={f -> PhysicsPose(0.0,0.0,f*2) })
        val flow=run(side,rotating,world=WorldSettings(gravity=0.0))
        assertTrue(flow.getValue(8).getValue(1L).y>1)
    }

    @Test fun submergedGeometryUsesTheActualOutlineNotItsBoundingBox() {
        fun v(x:Double,y:Double)=org.dyn4j.geometry.Vector2(x,y)
        val square=listOf(v(-1.0,-1.0),v(1.0,-1.0),v(1.0,1.0),v(-1.0,1.0))
        val triangle=listOf(v(-1.0,-1.0),v(1.0,-1.0),v(-1.0,1.0))
        val triangular=wetIntersection(square,triangle) {}!!
        assertEquals(2.0,triangular.area,1e-8)
        assertEquals(-1.0/3,triangular.x,1e-8);assertEquals(-1.0/3,triangular.y,1e-8)
        val circle=fluidOutline(org.dyn4j.geometry.Geometry.createCircle(1.0))
        assertEquals(Math.PI,wetIntersection(circle,square) {}!!.area,0.006)
        assertNull(wetIntersection(square,triangle.map { v(it.x+4,it.y) }) {})
    }
    @Test fun buoyancyUsesDisplacedAreaAndDensityNotDuplicateOverlappingRegions() {
        val box=square(1,0.0,0.0,20.0,20.0)
        val water=square(2,0.0,0.0,300.0,300.0).copy(fixed=true,settings=BodySettings(fluid=FluidSettings(true,2.0,0.0,0.0)))
        fun y(vararg b:PhysicsBody)=run(*b).getValue(8).getValue(1L).y
        val full=y(box,water);val half=y(box,water.copy(y=150.0));val dry=y(box)
        assertTrue(full < -2.0);assertTrue(half>full && half<dry);assertTrue(dry>2)
        assertEquals(full,y(box,water,water.copy(id=3)),0.001)
        assertTrue(y(box.copy(settings=BodySettings(density=4.0)),water)>0.5)
        assertEquals(dry,y(box,water.copy(settings=water.settings.copy(mode=CollisionMode.Disabled))),0.001)
    }
    @Test fun movingFluidDragsAtTheSubmergedPointAndLiftChangesThePath() {
        val box=square(1,0.0,0.0,16.0,8.0).copy(angle=30.0)
        val moving=square(2,0.0,0.0,300.0,200.0).copy(settings=BodySettings(behavior=BodyBehavior.Kinematic,handoff=Handoff.Never,
            fluid=FluidSettings(true,1.0,4.0,0.0)),source={ f->PhysicsPose(f*2,0.0,0.0) })
        val world=WorldSettings(gravity=0.0)
        val dragged=run(box,moving,world=world).getValue(10).getValue(1L)
        val lifted=run(box,moving.copy(settings=moving.settings.copy(fluid=moving.settings.fluid.copy(lift=3.0))),world=world).getValue(10).getValue(1L)
        assertTrue(dragged.x>2);assertTrue(abs(lifted.y-dragged.y)>0.5)
    }
}

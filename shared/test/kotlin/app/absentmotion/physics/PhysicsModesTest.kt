package app.absentmotion.physics

import org.junit.Assert.*
import org.junit.Test

class PhysicsModesTest {
    @Test fun asymmetricDrivenMeshDefaultsToMassCentreButExplicitOriginRemainsDistinct() {
        val mesh=PhysicsMesh(listOf(listOf(PVertex(0.0,0.0),PVertex(60.0,0.0),PVertex(0.0,30.0))))
        val opt=BodySettings(behavior=BodyBehavior.Driven,tension=7.0)
        assertEquals(mesh.centre,opt.followAnchor(mesh))
        val base=PhysicsBody(1,PhysicsShape.Mesh,60.0,30.0,50.0,50.0,0.0,0,30,false,opt,mesh,
            source={f->PhysicsPose(50.0,50.0+f*2,0.0)})
        fun path(settings:BodySettings)=buildList { simulatePhysics(listOf(base.copy(settings=settings)),0,30,30,WorldSettings(gravity=0.0)) { _,p->add(p.getValue(1L)) } }
        val auto=path(opt)
        assertEquals(auto,path(opt.copy(anchorExplicit=true,anchorX=mesh.centre.x,anchorY=mesh.centre.y)))
        val origin=opt.copy(anchorExplicit=true)
        assertEquals(PVertex(0.0,0.0),origin.followAnchor(mesh))
        assertTrue(auto.zip(path(origin)).any { (a,b)->kotlin.math.abs(a.angle-b.angle)>0.1 })
    }

    private fun spec(id:Long,x:Double=0.0,y:Double=0.0) = PhysicsBody(id,PhysicsShape.Box,10.0,10.0,x,y,0.0,0,30,false)
    private fun run(vararg bodies:PhysicsBody, world:WorldSettings=WorldSettings(gravity=0.0), first:Int=0,last:Int=30) =
        buildMap { simulatePhysics(bodies.toList(),first,last,30,world) { f,p -> put(f,p) } }

    @Test fun kinematicWallPushesAndNeverYieldsHandoffInheritsLinearAndAngularMotion() {
        val source: (Double)->PhysicsPose = { t->PhysicsPose(t*3.0,50.0,t*1.5) }
        val wall=spec(1,0.0,50.0).copy(settings=BodySettings(behavior=BodyBehavior.Kinematic,handoff=Handoff.Never),source=source,lastSourceKey=10)
        val other=spec(2,25.0,50.0)
        val all=run(wall,other)
        assertEquals(90.0,all.getValue(30).getValue(1L).x,0.01)
        assertTrue(all.getValue(20).getValue(2L).x>30)
        for (h in listOf(Handoff.Frame,Handoff.LastKey)) {
            val released=wall.copy(settings=wall.settings.copy(handoff=h,handoffFrame=10))
            val poses=run(released,world=WorldSettings(gravity=9.81))
            assertEquals(30.0,poses.getValue(10).getValue(1L).x,0.01)
            assertEquals(15.0,poses.getValue(10).getValue(1L).angle,0.01)
            assertEquals(60.0,poses.getValue(20).getValue(1L).x,0.15)
            assertEquals(30.0,poses.getValue(20).getValue(1L).angle,0.1)
            assertTrue(poses.getValue(20).getValue(1L).y>55)
            val late=released.copy(first=15,x=45.0,y=50.0,angle=22.5)
            assertTrue(run(late).getValue(19).getValue(1L).x>55)
        }
    }
    @Test fun dormantWakesOnSolidOnlyAndBothVariantsResetOnRestart() {
        val incoming=spec(2,-35.0).copy(settings=BodySettings(speed=0.9,direction=0.0))
        for (wait in DormantWait.entries) {
            val dormant=spec(1).copy(settings=BodySettings(behavior=BodyBehavior.Dormant,wait=wait))
            val w=WorldSettings(gravity=1.0,substeps=4)
            val ball=incoming.copy(settings=incoming.settings.copy(gravityScale=0.0))
            val result=run(dormant,ball,world=w)
            assertEquals(0.0,result.getValue(5).getValue(1L).y,0.001)
            assertTrue(result.getValue(30).getValue(1L).y>5)
            assertEquals(result,run(dormant,ball,world=w))
            val sensor=ball.copy(settings=ball.settings.copy(mode=CollisionMode.Sensor))
            assertEquals(0.0,run(dormant,sensor,world=w).getValue(30).getValue(1L).y,0.001)
        }
    }
    @Test fun drivenMaterialChasesTargetButCanBeDeflectedByAStaticWall() {
        val driven=spec(3).copy(settings=BodySettings(behavior=BodyBehavior.Driven,tension=10.0,damping=0.9,anchorX=2.0),
            source={ t->PhysicsPose(t*3,0.0,t*0.4) })
        val wall=spec(2,42.0).copy(width=10.0,height=200.0,fixed=true)
        val free=run(driven).getValue(30).getValue(3L)
        val blocked=run(driven,wall).getValue(30).getValue(3L)
        assertEquals(free,run(driven).getValue(30).getValue(3L))
        val rigid = driven.copy(settings=driven.settings.copy(damping=3.0))
        val loose = driven.copy(settings=driven.settings.copy(damping=0.01))
        val tightPose = run(rigid).getValue(15).getValue(3L)
        val loosePose = run(loose).getValue(15).getValue(3L)
        assertTrue(kotlin.math.abs(tightPose.x-loosePose.x)>0.1)
        assertTrue(free.x>55);assertTrue(blocked.x<40)
        val gentle=driven.copy(settings=driven.settings.copy(tension=1.0))
        assertTrue(run(gentle).getValue(10).getValue(3L).x < run(driven).getValue(10).getValue(3L).x)
    }
}

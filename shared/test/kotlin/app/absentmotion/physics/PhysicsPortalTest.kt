package app.absentmotion.physics

import org.junit.Assert.*
import org.junit.Test

class PhysicsPortalTest {
    @Test fun unsampledLandingOverlapDoesNotBlockAGenuineReturn() {
        fun square(id:Long,x:Double)=PhysicsBody(id,PhysicsShape.Box,4.0,4.0,x,0.0,0.0,0,12,true)
        val initial=square(2,0.0).copy(settings=BodySettings(portal=PortalSettings(true,3)))
        val landing=square(3,100.0).copy(settings=BodySettings(portal=PortalSettings(true,4)))
        val destination=square(4,200.0).copy(settings=BodySettings(mode=CollisionMode.Disabled))
        val traveller=square(1,0.0).copy(fixed=false,settings=BodySettings(behavior=BodyBehavior.Kinematic,handoff=Handoff.Never,jump=JumpSettings(true)),
            source={ f->PhysicsPose(if(f<=2) f*12 else (48-12*f).coerceAtLeast(0.0),0.0,0.0) })
        val jumps=mutableListOf<Int>();val begins=mutableListOf<Int>()
        simulatePhysics(listOf(traveller,initial,landing,destination),0,10,30,WorldSettings(gravity=0.0,substeps=1,continuous=false),
            onContact={ e -> if(e.began && e.pair==ContactPair(1,3)) begins+=e.frame }) { f,p ->
            if(p.getValue(1L).discontinuity) jumps+=f
        }
        assertEquals(listOf(0),jumps.take(1))
        assertTrue("expected a genuine later sensor entry: $begins",begins.any { it>=4 })
        assertEquals("a new entry after the unsampled landing must trigger: $begins", 2,jumps.size)
    }

    @Test fun aRealSeparationRearmsTheSamePortalForTheNextPass() {
        val traveller=PhysicsBody(1,PhysicsShape.Box,8.0,8.0,0.0,0.0,0.0,0,32,false,
            BodySettings(jump=JumpSettings(enabled=true,initialPosition=true)))
        val moving=traveller.copy(id=2,x=-32.0,settings=BodySettings(behavior=BodyBehavior.Kinematic,handoff=Handoff.Never,portal=PortalSettings(enabled=true)),
            source={ f -> PhysicsPose(if(f<16) -32+4*f else 96-4*f,0.0,0.0) })
        val jumps=mutableListOf<Int>()
        simulatePhysics(listOf(traveller,moving),0,32,30,WorldSettings(gravity=0.0)) { f,poses ->
            if(poses.getValue(1L).discontinuity) jumps+=f
        }
        assertEquals(2,jumps.size);assertTrue(jumps.first() in 5..10);assertTrue(jumps.last() in 21..27)
    }

    @Test fun portalOverridesDestinationDoesNotRecurseAndReportsMissingTargets() {
        fun body(id:Long,x:Double)=PhysicsBody(id,PhysicsShape.Box,10.0,10.0,x,0.0,0.0,0,30,false)
        val mover=body(1,-30.0).copy(settings=BodySettings(speed=1.0,jump=JumpSettings(enabled=true,target=2)))
        val portal=body(2,0.0).copy(fixed=true,settings=BodySettings(portal=PortalSettings(enabled=true,target=3)))
        val dest=body(3,180.0).copy(fixed=true,settings=BodySettings(portal=PortalSettings(enabled=true,target=2)))
        val errors=mutableSetOf<Pair<Long,Long>>()
        fun run(list:List<PhysicsBody>)=buildMap { simulatePhysics(list,0,30,30,WorldSettings(gravity=0.0),onMissingDestination={ a,b -> errors+=a to b }) { f,p -> put(f,p.getValue(1L)) } }
        val result=run(listOf(mover,portal,dest))
        val jump=result.values.single { it.discontinuity }
        assertEquals(180.0,jump.x,0.01);assertTrue(result.getValue(30).x>200)
        val end=run(listOf(mover.copy(settings=mover.settings.copy(jump=mover.settings.jump.copy(begin=false))),portal,dest))
        assertTrue(end.entries.first { it.value.discontinuity }.key > result.entries.first { it.value.discontinuity }.key)
        assertTrue(run(listOf(mover,portal)).values.none { it.discontinuity });assertEquals(setOf(1L to 3L),errors)
    }

    @Test fun resolvesVelocityComponentsIndependentlyAndUsesSignedSpin() {
        fun motion(n:Double)=PortalMotion(n,n+1,n+2,n+3,n+4,n+5)
        val states=listOf(motion(1.0),motion(11.0),motion(21.0),motion(31.0))
        for ((i,linear) in VelocitySource.entries.withIndex()) for ((j,spin) in VelocitySource.entries.withIndex()) {
            val settings=JumpSettings(enabled=true,initialPosition=true,linear=linear,angular=spin,factor=-2.0,resetRotation=true)
            val result=resolveJump(settings,true,states[0],states[1],states[2],states[3])
            assertEquals(states[2].x,result.x,0.0);assertEquals(states[2].y,result.y,0.0)
            assertEquals(states[0].angle,result.angle,0.0)
            assertEquals(states[i].vx * -2,result.vx,0.0);assertEquals(states[i].vy * -2,result.vy,0.0)
            assertEquals(states[j].spin * 2,result.spin,0.0)
        }
    }
}

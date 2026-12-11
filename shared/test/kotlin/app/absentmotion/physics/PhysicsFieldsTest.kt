package app.absentmotion.physics

import org.junit.Assert.*
import org.junit.Test

class PhysicsFieldsTest {
    private fun box(id:Long,x:Double,y:Double=0.0)=PhysicsBody(id,PhysicsShape.Box,10.0,10.0,x,y,0.0,0,30,false)
    private fun run(vararg b:PhysicsBody)=buildMap { simulatePhysics(b.toList(),0,30,30,WorldSettings(gravity=0.0)) { f,p -> put(f,p) } }
    @Test fun movingSourceCarriesItsRangeAndAFractionalPulseFiresAtFirstEligibleSubstep() {
        val target=box(1,100.0)
        val source=box(2,0.0).copy(settings=BodySettings(behavior=BodyBehavior.Kinematic,handoff=Handoff.Never,
            mode=CollisionMode.Disabled,fields=FieldSettings(magnet=Magnet.Attract,reach=42.0,strength=2.0)),
            source={ f -> PhysicsPose(3.0*f,0.0,0.0) })
        val attracted=run(target,source)
        assertEquals(100.0,attracted.getValue(14).getValue(1L).x,0.001)
        assertTrue(attracted.getValue(30).getValue(1L).x<99.9)
        val receiver=box(3,35.0).copy(height=18.0)
        val pulse=box(2,0.0).copy(fixed=true,settings=BodySettings(fields=FieldSettings(pulse=true,pulseFrame=2.4,pulseReach=90.0,impulse=0.1,rays=64)))
        val fractional=run(receiver,pulse)
        assertEquals(35.0,fractional.getValue(2).getValue(3L).x,0.001)
        assertTrue(fractional.getValue(3).getValue(3L).x>35.01)
        val initial=run(receiver,pulse.copy(settings=pulse.settings.copy(fields=pulse.settings.fields.copy(pulseFrame=0.0))))
        assertTrue(initial.getValue(1).getValue(3L).x>35.01)
        val angled=receiver.copy(x=25.0,y=25.0,width=4.0,height=4.0)
        val coarse=run(angled,pulse.copy(settings=pulse.settings.copy(fields=pulse.settings.fields.copy(rays=4))))
        val detailed=run(angled,pulse)
        assertEquals(25.0,coarse.getValue(10).getValue(3L).x,0.001)
        assertTrue(detailed.getValue(10).getValue(3L).x>25.01)
    }
    @Test fun magneticSourcesPullAndPushIndependentlyOfCollisionFiltering() {
        val object1=box(1,50.0).copy(settings=BodySettings(mode=CollisionMode.Disabled))
        val source=box(2,0.0).copy(fixed=true,settings=BodySettings(fields=FieldSettings(magnet=Magnet.Attract,strength=10.0,reach=100.0)))
        fun x(vararg bodies:PhysicsBody)=run(*bodies).getValue(10).getValue(1L).x
        assertTrue(x(object1,source)<49.0)
        assertTrue(x(object1,source.copy(settings=source.settings.copy(fields=source.settings.fields.copy(magnet=Magnet.Repel))))>51.0)
        assertEquals(50.0,x(object1,source,source.copy(id=3,x=100.0)),0.01)
        assertEquals(50.0,x(object1.copy(settings=object1.settings.copy(fields=FieldSettings(accept=false))),source),0.01)
        assertEquals(120.0,x(object1.copy(x=120.0),source),0.01)
        assertEquals(0.0,x(object1.copy(x=0.0),source),0.01)
    }
    @Test fun scheduledGraphicalImpulseIsFiniteShieldedOneShotAndReproducible() {
        val object1=box(1,50.0).copy(height=28.0)
        val emitter=box(2,0.0).copy(fixed=true,settings=BodySettings(fields=FieldSettings(pulse=true,pulseFrame=8.0,pulseReach=120.0,impulse=1.0,rays=128)))
        val blocker=box(3,25.0).copy(fixed=true,height=50.0)
        fun x(data:Map<Int,Map<Long,PhysicsPose>>,f:Int)=data.getValue(f).getValue(1L).x
        val a=run(object1,emitter);assertEquals(a,run(object1,emitter))
        assertEquals(50.0,x(a,8),0.001);assertTrue(x(a,20)>52)
        assertEquals(x(a,16)-x(a,12),x(a,20)-x(a,16),0.005)
        assertEquals(50.0,x(run(object1,emitter,blocker),20),0.01)
        assertEquals(50.0,x(run(object1,emitter.copy(first=10)),20),0.01)
        assertEquals(0.0,a.getValue(30).getValue(2L).x,0.001)
        val more=run(object1,emitter.copy(settings=emitter.settings.copy(fields=emitter.settings.fields.copy(rays=512))))
        assertEquals(x(a,20)-50,x(more,20)-50,(x(a,20)-50)*0.25)
    }
}

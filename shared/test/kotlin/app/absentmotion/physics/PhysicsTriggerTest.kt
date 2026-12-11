package app.absentmotion.physics

import org.junit.Assert.*
import org.junit.Test

class PhysicsTriggerTest {
    @Test fun realSensorContactStartsPrescribedMotionEvenWithGlobalResponseDisabled() {
        fun box(id:Long,x:Double) = PhysicsBody(id,PhysicsShape.Box,12.0,12.0,x,0.0,0.0,0,20,false)
        val sensor=box(1,0.0).copy(fixed=true,settings=BodySettings(mode=CollisionMode.Sensor))
        val activator=box(2,-34.0).copy(settings=BodySettings(speed=1.2,direction=0.0))
        val follower=box(3,150.0).copy(source={t -> PhysicsPose(150+t*2,0.0,t) },authoredFrames=listOf(0,4,8),
            settings=BodySettings(behavior=BodyBehavior.Triggered,triggerSensor=1))
        val events=mutableListOf<PhysicsContact>()
        fun run(list:List<PhysicsBody>)=buildMap { simulatePhysics(list,0,20,30,WorldSettings(gravity=0.0,response=false),events::add){ f,p -> put(f,p) } }
        val result=run(listOf(sensor,activator,follower))
        val begin=events.single { it.began && it.pair==ContactPair(1,2) }.frame
        assertTrue(begin in 1..10)
        assertEquals(150.0,result.getValue(begin-1).getValue(3L).x,0.01)
        assertEquals(158.0,result.getValue(begin+4).getValue(3L).x,0.01)
        assertEquals(166.0,result.getValue(20).getValue(3L).x,0.01)
        assertEquals(result,run(listOf(follower,activator,sensor)))
        for((list,missingKeys) in listOf(listOf(follower) to false,listOf(sensor.copy(last=2),follower.copy(first=6)) to false,listOf(sensor,follower.copy(authoredFrames=listOf(2))) to true)) {
            val error=assertThrows(PhysicsTriggerProblem::class.java) { run(list) }
            assertEquals(missingKeys,error.missingKeys); assertEquals(3L,error.bodyId)
        }
    }
    @Test fun replayPoliciesUseFreshContactsAndHoldAfterTheSequence() {
        for (policy in TriggerPolicy.entries) {
            val playback = TriggerPlayback(policy, 1.0, 3.0, 5.0) { f -> PhysicsPose(f*3, f, f*2) }
            assertEquals(3.0,playback.pose(2.0).x,0.0)
            playback.begin(3.0)
            playback.begin(5.0)
            assertEquals(9.0,playback.pose(5.0).x,0.0)
            assertEquals(15.0,playback.pose(7.0).x,0.0)
            if(policy == TriggerPolicy.Continue) {
                playback.begin(10.0)
                assertEquals(24.0,playback.pose(10.0).x,0.0)
            } else {
                assertEquals(15.0,playback.pose(10.0).x,0.0)
                playback.begin(11.0)
                val expected = when(policy) { TriggerPolicy.Cycle -> 6.0; TriggerPolicy.PingPong -> 12.0; else -> 18.0 }
                assertEquals(expected,playback.pose(12.0).x,0.0)
            }
        }
    }
}

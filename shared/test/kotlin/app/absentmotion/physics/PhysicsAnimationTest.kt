package app.absentmotion.physics

import org.junit.Assert.*
import org.junit.Test

class PhysicsAnimationTest {
    @Test fun fullTrackCanReplaceAndMoveButCannotInsert() {
        val p=PhysicsProperty.Friction
        val full=mapOf(p to List(16000) { PhysicsKey(it,0.5) })
        assertSame(full,full.putKey(p,PhysicsKey(16000,0.7)))
        assertEquals(0.7,full.putKey(p,PhysicsKey(100,0.7)).getValue(p)[100].value,0.0)
        val moved=BodySettings(keys=full.moveKey(p,9,16000)).keys.getValue(p)
        assertEquals(16000,moved.size)
        assertEquals(16000,moved.last().frame)
        assertFalse(moved.any { it.frame==9 })
    }

    @Test fun multipleRangesAreReproducibleAndRespectApplicableBodies() {
        val base=WorkspaceSetup(WorldSettings(),enabled=mapOf(1L to false,2L to true),properties=mapOf(1L to BodySettings(fields=FieldSettings(magnet=Magnet.Attract))))
        val ranges=linkedMapOf(PhysicsProperty.Friction to (0.2 to 0.8),PhysicsProperty.MagneticStrength to (2.0 to 3.0))
        val one=base.varyMany(setOf(1,2),ranges,42,0)
        assertEquals(one,base.varyMany(linkedSetOf(2,1),ranges.entries.reversed().associate { it.key to it.value },42,0))
        assertTrue(one.properties.getValue(1L).fields.strength in 2.0..3.0)
        assertEquals(FieldSettings().strength,one.properties.getValue(2L).fields.strength,0.0)
    }

    @Test fun animatedMutualFiltersGenerateTrueEndAndNewBeginWithoutMovingStaticSensors() {
        fun box(id:Long,opt:BodySettings)=PhysicsBody(id,PhysicsShape.Box,12.0,12.0,0.0,0.0,0.0,0,12,true,opt)
        val sensor=box(1,BodySettings(mode=CollisionMode.Sensor,keys=mapOf(PhysicsProperty.Mask to listOf(PhysicsKey(0,31.0),PhysicsKey(4,0.0),PhysicsKey(8,31.0)))))
        val solid=box(2,BodySettings())
        val events=mutableListOf<PhysicsContact>()
        simulatePhysics(listOf(sensor,solid),0,12,30,WorldSettings(gravity=0.0),events::add) { _,_-> }
        assertEquals(listOf(0 to true,4 to false,8 to true),events.map { it.frame to it.began })
    }
    @Test fun seededBatchAndResetCanUndoWithoutAffectingOthers() {
        val key=PhysicsProperty.Friction
        val b=BodySettings(keys=mapOf(key to listOf(PhysicsKey(2,0.4))))
        val setup=WorkspaceSetup(WorldSettings(),properties=mapOf(2L to b))
        val changed=setup.vary(linkedSetOf(8,2),key,0.1,0.9,412,5)
        assertEquals(changed,setup.vary(linkedSetOf(2,8),key,0.1,0.9,412,5))
        assertNotEquals(changed.properties[2L]!!.at(5.0).friction,changed.properties[8L]!!.friction)
        assertEquals(b.friction,changed.properties[2L]!!.friction,0.0)
        assertEquals(listOf(2,5),changed.properties[2L]!!.keys[key]!!.map { it.frame })
        val history=PhysicsHistory(setup).edit(changed)
        val reset=changed.batch(setOf(2)) { _,v -> v.set(key,BodySettings().value(key)).copy(keys=v.keys.resetKeys(key)) }
        assertEquals(changed,history.edit(reset).undo().current)
    }
    @Test fun evaluatedTracksRespectHoldsShortestAnglesAndDocumentEasing() {
        fun track(field:PhysicsProperty,a:Double,b:Double,curve:PhysicsCurve=PhysicsCurve.Linear)=mapOf(field to listOf(PhysicsKey(2,a),PhysicsKey(12,b,curve)))
        val gravity=WorldSettings(keys=track(PhysicsProperty.Direction,350.0,10.0))
        assertEquals(360.0,gravity.at(7.0).direction,0.0001)
        assertEquals(350.0,gravity.at(0.0).direction,0.0001)
        val b=BodySettings(keys=track(PhysicsProperty.Group,1.0,4.0))
        assertEquals(1,b.at(11.9).group);assertEquals(4,b.at(12.0).group)
        val ease=BodySettings(keys=track(PhysicsProperty.Friction,0.0,1.0,PhysicsCurve.Smooth))
        assertTrue(ease.at(4.0).friction in 0.0..0.19)
        val moved=track(PhysicsProperty.Friction,0.0,1.0).moveKey(PhysicsProperty.Friction,12,16)
        assertEquals(listOf(2,16),moved[PhysicsProperty.Friction]!!.map { it.frame })
        assertTrue(moved.deleteKey(PhysicsProperty.Friction,2).resetKeys(PhysicsProperty.Friction).isEmpty())
    }
    @Test fun animatedGravityAndDensityDoNotResetLaunchVelocity() {
        val b=PhysicsBody(1,PhysicsShape.Box,10.0,10.0,0.0,0.0,0.0,0,20,false,BodySettings(speed=1.0,keys=mapOf(PhysicsProperty.Density to listOf(PhysicsKey(0,1.0),PhysicsKey(20,3.0)))))
        val w=WorldSettings(gravity=0.0,keys=mapOf(PhysicsProperty.Gravity to listOf(PhysicsKey(0,0.0),PhysicsKey(10,10.0,PhysicsCurve.Hold))))
        val frames=buildMap { simulatePhysics(listOf(b),0,20,30,w) { f,p -> put(f,p.getValue(1L)) } }
        assertEquals(0.0,frames.getValue(10).y,0.001);assertTrue(frames.getValue(20).y>5)
        assertEquals(20*100.0/30,frames.getValue(20).x,0.02)
    }
}

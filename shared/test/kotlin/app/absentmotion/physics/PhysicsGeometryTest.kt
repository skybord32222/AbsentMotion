package app.absentmotion.physics

import org.junit.Assert.*
import org.junit.Test

class PhysicsGeometryTest {
    private fun rect(l:Double,t:Double,r:Double,b:Double) = listOf(PVertex(l,t),PVertex(r,t),PVertex(r,b),PVertex(l,b))
    @Test fun cutoutHasNoMassAndBodiesCanPassThroughAHole() {
        val shape = physicsMesh(listOf(PhysicsContour(rect(-60.0,-60.0,60.0,60.0)),PhysicsContour(rect(-25.0,-25.0,25.0,25.0),true)), ColliderMode.Detailed,2)!!
        assertEquals(11900.0,shape.parts.sumOf(::polyArea),0.0001)
        assertFalse(shape.contains(0.0,0.0))
        assertTrue(shape.contains(40.0,0.0))
        val ring=PhysicsBody(1,PhysicsShape.Mesh,120.0,120.0,0.0,0.0,0.0,0,3,true,mesh=shape)
        val centre=PhysicsBody(2,PhysicsShape.Circle,4.0,4.0,0.0,0.0,0.0,0,3,false)
        val edge=centre.copy(id=3,x=40.0)
        val contacts=mutableListOf<PhysicsContact>()
        simulatePhysics(listOf(ring,centre,edge),0,3,30,WorldSettings(gravity=0.0),contacts::add) { _,_-> }
        assertFalse(contacts.any { it.pair == ContactPair(1,2) })
        assertEquals(1,contacts.count { it.began && it.pair == ContactPair(1,3) })
    }
    @Test fun concavityAndOverlappingContoursDoNotDoubleCountAndHullFillsTheNotch() {
        val union = listOf(PhysicsContour(rect(0.0,0.0,30.0,10.0)),PhysicsContour(rect(0.0,0.0,10.0,30.0)))
        val exact = physicsMesh(union,ColliderMode.Detailed,2)!!
        assertEquals(500.0,exact.parts.sumOf(::polyArea),0.001)
        assertFalse(exact.contains(18.0,18.0))
        val hull = physicsMesh(union,ColliderMode.Hull,2)!!
        assertTrue(hull.contains(18.0,18.0))
        assertEquals(900.0,physicsMesh(union,ColliderMode.Bounds,2)!!.parts.sumOf(::polyArea),0.001)
    }
    @Test fun degenerateAndSelfIntersectingShapesHaveExplicitFallback() {
        assertNull(physicsMesh(listOf(PhysicsContour(listOf(PVertex(0.0,0.0),PVertex(2.0,0.0)))),ColliderMode.Detailed,2))
        val crossing=listOf(PVertex(0.0,0.0),PVertex(20.0,20.0),PVertex(0.0,20.0),PVertex(20.0,0.0))
        assertTrue(physicsMesh(listOf(PhysicsContour(crossing)),ColliderMode.Detailed,2)!!.fallback)
    }
}

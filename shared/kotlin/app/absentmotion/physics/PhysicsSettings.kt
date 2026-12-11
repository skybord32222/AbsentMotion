package app.absentmotion.physics

internal enum class CollisionMode { Solid, Sensor, Disabled }
internal enum class BodyBehavior { Dynamic, Kinematic, Dormant, Driven, Triggered }
internal enum class Handoff { LastKey, Frame, Never }
internal enum class DormantWait { Fixed, GravityFree }
internal enum class Boundary { Top, Bottom, Left, Right }

internal data class BodySettings(
    val density: Double = 1.0, val friction: Double = 0.5, val bounce: Double = 0.3,
    val speed: Double = 0.0, val direction: Double = 0.0, val spin: Double = 0.0,
    val linearDrag: Double = 0.0, val angularDrag: Double = 0.0,
    val gravityScale: Double = 1.0, val fixedRotation: Boolean = false,
    val mode: CollisionMode = CollisionMode.Solid, val group: Int = 0, val mask: Int = 31,
    val geometry: ColliderMode = ColliderMode.Detailed, val precision: Int = 2,
    val behavior: BodyBehavior = BodyBehavior.Dynamic, val handoff: Handoff = Handoff.LastKey, val handoffFrame: Int = 0,
    val wait: DormantWait = DormantWait.Fixed, val tension: Double = 8.0, val damping: Double = 1.0,
    val anchorX: Double = 0.0,val anchorY: Double = 0.0,
    val triggerSensor: Long? = null, val triggerPolicy: TriggerPolicy = TriggerPolicy.Cycle, val exportContacts: Boolean = false,
    val jump:JumpSettings=JumpSettings(),val portal:PortalSettings=PortalSettings(),val fields:FieldSettings=FieldSettings(),val fluid:FluidSettings=FluidSettings(),val keys:PhysicsTracks=emptyMap(),val anchorExplicit:Boolean=anchorX!=0.0 || anchorY!=0.0,
) {
    init {
        require(validTracks(keys,false))
        require(density.isFinite() && density > 0.0)
        require(listOf(friction, bounce, speed, linearDrag, angularDrag).all { it.isFinite() && it >= 0.0 })
        require(listOf(direction, spin, gravityScale).all(Double::isFinite))
        require(handoffFrame>=0 && tension.isFinite() && tension in 0.0..60.0 && damping.isFinite() && damping in 0.0..4.0 && validPhysicsPose(anchorX,false) && validPhysicsPose(anchorY,false))
        require(group in 0..4 && mask in 0..31 && precision in 1..4)
    }
}

internal data class WorldSettings(
    val gravity: Double = 9.81, val direction: Double = 90.0, val pixelsPerMetre: Double = 100.0,
    val substeps: Int = 2, val divider: Double = 1.0, val response: Boolean = true, val continuous: Boolean = true,
    val iterations: Int = 6, val walls: Set<Boundary> = emptySet(), val width: Double = 0.0, val height: Double = 0.0,val keys:PhysicsTracks=emptyMap(),
) {
    init {
        require(validTracks(keys,true))
        require(gravity.isFinite() && gravity >= 0.0 && direction.isFinite())
        require(pixelsPerMetre.isFinite() && pixelsPerMetre > 0.0 && divider.isFinite() && divider > 0.0)
        require(substeps in 1..16 && iterations in 1..32)
        require(walls.isEmpty() || width.isFinite() && height.isFinite() && width > 0 && height > 0)
    }
}


internal data class ContactPair(val body: Long, val partner: Long? = null, val boundary: Boundary? = null)
internal data class PhysicsContact(val frame: Int, val pair: ContactPair, val began: Boolean)

internal class PhysicsPreviewLimit : RuntimeException()

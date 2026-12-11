package app.absentmotion.physics

internal enum class TriggerPolicy { Cycle, PingPong, Offset, Continue }

internal class TriggerPlayback(
    private val policy: TriggerPolicy, private val first: Double, private val penultimate: Double,
    private val last: Double, private val source: (Double) -> PhysicsPose,
) {
    init { require(first <= penultimate && penultimate < last) }
    private var since: Double? = null
    private var reverse = false
    private var offset = PhysicsPose(0.0,0.0,0.0)
    fun begin(time: Double) {
        val previous = since
        if(previous != null) {
            if(policy == TriggerPolicy.Continue || time < previous + last-first) return
            if(policy == TriggerPolicy.PingPong) reverse = !reverse
            if(policy == TriggerPolicy.Offset) {
                val a = source(first); val b = source(last)
                offset = PhysicsPose(offset.x+b.x-a.x,offset.y+b.y-a.y,offset.angle+b.angle-a.angle)
            }
        }
        since = time
    }
    fun pose(time: Double): PhysicsPose {
        val start = since ?: return source(first)
        val elapsed = (time-start).coerceAtLeast(0.0)
        if(policy == TriggerPolicy.Continue && elapsed > last-first) {
            val a=source(penultimate);val b=source(last);val factor=(elapsed-last+first)/(last-penultimate)
            return PhysicsPose(b.x+(b.x-a.x)*factor,b.y+(b.y-a.y)*factor,b.angle+(b.angle-a.angle)*factor)
        }
        val f=if(reverse) (last-elapsed).coerceAtLeast(first) else (first+elapsed).coerceAtMost(last)
        val q=source(f)
        return PhysicsPose(q.x+offset.x,q.y+offset.y,q.angle+offset.angle)
    }
}

internal class PhysicsTriggerProblem(val bodyId:Long,val missingKeys:Boolean):RuntimeException()

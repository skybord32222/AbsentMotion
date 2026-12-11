package app.absentmotion.physics

import kotlin.math.*

internal data class Placement(val dx: Double = 0.0, val dy: Double = 0.0, val turn: Double = 0.0)

internal data class WorkspaceSetup(
    val world: WorldSettings,
    val enabled: Map<Long, Boolean> = emptyMap(),
    val dead: Set<Long> = emptySet(),
    val properties: Map<Long, BodySettings> = emptyMap(),
    val poses: Map<Long, Placement> = emptyMap(),
    val hidden: Set<Long> = emptySet(),
    val colours: Map<Long, Int> = emptyMap(),
)

internal class PhysicsHistory<T> private constructor(private val previous: List<T>, val current: T, private val next: List<T>) {
    constructor(initial: T) : this(emptyList(), initial, emptyList())
    val canUndo get() = previous.isNotEmpty()
    val canRedo get() = next.isNotEmpty()
    fun edit(value: T): PhysicsHistory<T> = if (value == current) this else PhysicsHistory((previous + current).takeLast(64), value, emptyList())
    fun undo(): PhysicsHistory<T> = if (!canUndo) this else PhysicsHistory(previous.dropLast(1), previous.last(), next + current)
    fun redo(): PhysicsHistory<T> = if (!canRedo) this else PhysicsHistory(previous + current, next.last(), next.dropLast(1))
}

internal fun previewStep(frame: Int, delta: Int, range: IntRange, loop: Boolean): Int {
    val n = frame.toLong() + delta
    val span = range.last.toLong() - range.first + 1
    return if (loop) (range.first + Math.floorMod(n - range.first, span)).toInt()
    else n.coerceIn(range.first.toLong(), range.last.toLong()).toInt()
}

internal fun PhysicsBody.hit(pose: PhysicsPose, x: Double, y: Double): Boolean {
    val rad = Math.toRadians(pose.angle)
    val dx = x - pose.x
    val dy = y - pose.y
    return when (shape) {
        PhysicsShape.Mesh -> mesh?.contains(dx*cos(rad)+dy*sin(rad),-dx*sin(rad)+dy*cos(rad)) == true
        PhysicsShape.Circle -> hypot(dx, dy) <= width / 2
        PhysicsShape.Box -> abs(dx * cos(rad) + dy * sin(rad)) <= width / 2 && abs(-dx * sin(rad) + dy * cos(rad)) <= height / 2
    }
}

internal fun PhysicsBody.placed(p: Placement?) = if (p == null) this else copy(x = x + p.dx, y = y + p.dy, angle = angle + p.turn, source=source?.let { original ->
    { t -> original(t).let { it.copy(x=it.x+p.dx,y=it.y+p.dy,angle=it.angle+p.turn) } }
})

internal data class ViewTransform(val scale: Double, val left: Double, val top: Double) {
    fun toX(pixel: Double) = (pixel - left) / scale
    fun toY(pixel: Double) = (pixel - top) / scale
    fun x(scene: Double) = left + scene * scale
    fun y(scene: Double) = top + scene * scale
    companion object {
        fun fit(width: Int, height: Int, canvasW: Int, canvasH: Int, zoom: Double, panX: Double, panY: Double): ViewTransform {
            val scale = minOf(canvasW.toDouble() / width.coerceAtLeast(1), canvasH.toDouble() / height.coerceAtLeast(1)).coerceAtLeast(1e-6) * zoom
            return ViewTransform(scale, (canvasW - width*scale)/2 + panX, (canvasH - height*scale)/2 + panY)
        }
    }
}

internal class PhysicsSessionGate {
    private var open = true
    private var applying = false
    fun beginBake(): Boolean {
        if (!open || applying) return false
        applying = true
        return true
    }
    fun stopBake(cancel:()->Unit):Boolean { if(!applying) return false; cancel(); return true }
    fun endBake() { applying = false }
    fun dismiss() { open = false }
    fun edit(change: () -> Unit) { if (open && !applying) change() }
}

internal fun validPhysicsPose(value: Double, angle: Boolean): Boolean =
    value.isFinite() && abs(value) <= if (angle) 36_000.0 else 10_000_000.0

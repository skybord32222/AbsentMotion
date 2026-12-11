package app.absentmotion.editor

import app.absentmotion.model.*
import app.absentmotion.physics.*
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

internal fun physicsBody(scene: Scene, layer: Layer, first: Int, last: Int, fixed: Boolean): PhysicsBody? {
    if (layer.hidden || layer.locked || layer.node["parent"] != null || layer.kind != "shape") return null
    if (layer.shape !in setOf(".rect", ".circle")) return null
    val start = maxOf(first, scene.firstShownFrame(layer.startTime))
    val end = minOf(last, scene.lastShownFrame(layer.endTime))
    if (end < start) return null
    val at = layer.at(scene.frameTime(start), scene.fps)
    if (at.tilt.any { it != 0f } || at.skew.any { it != 0f }) return null
    val transforms = layer.node.child("transform")?.children.orEmpty()
    if (transforms.any { it.name in setOf("location", "rotation", "pivot", "scale", "tilt", "skew") && (it.keyframes.isNotEmpty() || it.child("valueLink") != null) }) return null
    val sizeNode = layer.element(PropRef.shape("size"))
    if (sizeNode != null && (sizeNode.keyframes.isNotEmpty() || sizeNode.child("valueLink") != null)) return null
    val size = at.prop("size") ?: floatArrayOf(100f, 100f)
    if (size.size < 2) return null
    val w = abs(2.0 * size[0] * at.scale[0])
    val h = abs(2.0 * size[1] * at.scale[1])
    if (w <= 0 || h <= 0 || !w.isFinite() || !h.isFinite()) return null
    val circle = layer.shape == ".circle"
    if (circle && w != h) return null
    val angle = at.transform("rotation", 0f)[0].toDouble()
    val r = Math.toRadians(angle)
    val dx = at.scale[0] * at.pivot[0]
    val dy = at.scale[1] * at.pivot[1]
    val x = at.location[0] - dx * cos(r) + dy * sin(r)
    val y = at.location[1] - dx * sin(r) - dy * cos(r)
    if (!x.isFinite() || !y.isFinite() || !angle.isFinite()) return null
    return PhysicsBody(layer.id, if (circle) PhysicsShape.Circle else PhysicsShape.Box, w, h, x, y, angle, start, end, fixed)
}

internal data class PhysicsBakeOptions(
    val optimise: Boolean = false, val positionError: Double = 0.5, val angleError: Double = 0.1,
    val protectedFrames: Set<Int> = emptySet(), val motionBlur: Boolean = false,
) {
    init { require(positionError.isFinite() && positionError in 0.0..100.0 && angleError.isFinite() && angleError in 0.0..360.0) }
}

private fun reducedPhysicsKeys(frames: List<Int>, keys: List<Keyframe>, tolerance: Double, guarded: Set<Int>): List<Keyframe> {
    if (keys.size < 3) return keys
    val times = keys.map { it.t }.toFloatArray()
    val values = keys.map { it.v.split(',').map(String::toFloat).toFloatArray() }
    val locks = frames.indices.filter { it == 0 || it == frames.lastIndex || frames[it] in guarded }.toSortedSet()
    val out = sortedSetOf<Int>()
    for ((lo,hi) in locks.zipWithNext()) {
        val local = simplifyKeys(times.copyOfRange(lo,hi+1), values.subList(lo,hi+1), (tolerance/kotlin.math.sqrt(values[0].size.toDouble())).toFloat())
        local.forEach { out += it + lo }
    }
    return out.map(keys::get)
}

internal fun bakePhysics(scene: Scene, samples: Map<Int, Map<Long, PhysicsPose>>, dynamicIds: Set<Long>, options: PhysicsBakeOptions = PhysicsBakeOptions(), checkpoint: () -> Unit = {}): Scene {
    if (samples.isEmpty()) return scene
    val first = samples.keys.min()
    val last = samples.keys.max()
    return dynamicIds.fold(scene) { result, id ->
        checkpoint()
        val layer = scene.layer(id) ?: return@fold result
        val body = physicsBody(scene, layer, first, last, false) ?: return@fold result
        val poses = samples.entries.filter { id in it.value }.sortedBy { it.key }
        if (poses.isEmpty()) return@fold result
        require(poses.size == body.last - body.first + 1 && poses.first().key == body.first && poses.last().key == body.last)
        val frames = mutableListOf<Int>()
        val loc = mutableListOf<Keyframe>()
        val rot = mutableListOf<Keyframe>()
        val originalAngle = layer.transform("rotation", 0f)[0]
        fun key(frame: Int, pose: PhysicsPose?) {
            checkpoint()
            frames += frame
            val at = layer.at(scene.frameTime(frame), scene.fps)
            val p = at.location.copyOf()
            if (pose != null) {
                val r = Math.toRadians(pose.angle)
                val dx = at.scale[0] * at.pivot[0]
                val dy = at.scale[1] * at.pivot[1]
                p[0] = (pose.x + dx * cos(r) - dy * sin(r)).toFloat()
                p[1] = (pose.y + dx * sin(r) + dy * cos(r)).toFloat()
            }
            loc += Keyframe(at.t, formatFloats(p))
            rot += Keyframe(at.t, formatFloats(floatArrayOf(pose?.angle?.toFloat() ?: originalAngle)))
        }
        if (body.first > scene.firstShownFrame(layer.startTime)) key(body.first - 1, null)
        for ((frame, values) in poses) key(frame, values.getValue(id))
        if (body.last < scene.lastShownFrame(layer.endTime)) key(body.last + 1, null)
        result.update(id) { source ->
            var updated = source
            for ((ref, keys) in listOf(PropRef.Location to loc, PropRef.Rotation to rot)) {
                val original = if (ref == PropRef.Location) formatFloats(source.location) else formatFloats(floatArrayOf(originalAngle))
                if (keys.any { it.v != original }) {
                    val protected = options.protectedFrames + setOf(body.first, body.last)
                    val kept = if (options.optimise) reducedPhysicsKeys(frames, keys,
                        if (ref == PropRef.Location) options.positionError else options.angleError, protected) else keys
                    updated = updated.withElement(ref, (source.element(ref) ?: XmlNode(ref.name)).with("loop", null).with("loopPause", null).withKeyframes(kept))
                }
            }
            if (options.motionBlur && poses.size > 1 && poses.any { it.value.getValue(id) != poses.first().value.getValue(id) }) {
                val existing = updated.node.children.filter { it.name == "effect" }.indexOfFirst { it["id"] == "absent.motionblur" || it["id"] == "absent.shutterblur" }
                updated = if (existing >= 0) updated.withEffect(existing) { it.with("hidden", "false") }
                    else updated.addEffect(XmlNode("effect", mapOf("id" to "absent.motionblur", "hidden" to "false")))
            }
            updated
        }
    }
}


internal class PhysicsApplyGuard(private val source: Scene) {
    private var open = true

    fun dismiss() { open = false }

    fun applyIfCurrent(current: Scene, edit: () -> Unit): Boolean {
        if (!open || current.node !== source.node) return false
        edit()
        return true
    }
}

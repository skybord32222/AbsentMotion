package app.absentmotion.editor

import app.absentmotion.model.*
import app.absentmotion.physics.*
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

// Bound the work and keep both the final sample and the following frame edge
// representable in the editor's non-negative Int-millisecond timeline.
internal const val PHYSICS_PREVIEW_BUDGET = 500_000L

internal fun physicsFrameRange(first: Int, last: Int, fps: Int): IntRange? {
    if (fps <= 0 || first < 0 || last < first || last.toLong() - first + 1 > PHYSICS_PREVIEW_BUDGET) return null
    val next = last.toLong() + 1
    if (2 * next + 1 > Int.MAX_VALUE || next * 1000 / fps > Int.MAX_VALUE) return null
    return first..last
}

// Extend with the editor's ordinary trim operation: native keys keep their
// project times instead of being stretched over the added frames.
internal fun physicsExtendedLayer(scene: Scene, layer: Layer, range: IntRange): Layer {
    // Group and video source clocks can have independent limits. The range
    // is still valid, but do not implicitly change those clips' source offsets.
    if (layer.hidden || layer.timingLocked || layer.kind !in setOf("shape", "drawing", "text") || layer.mediaFill?.video == true) return layer
    val activeStart = scene.firstShownFrame(layer.startTime)
    val activeEnd = scene.lastShownFrame(layer.endTime)
    if (range.first >= activeStart && range.last <= activeEnd) return layer
    val first = minOf(range.first, activeStart)
    val last = maxOf(range.last, activeEnd)
    if (physicsFrameRange(first, last, scene.fps) == null) return layer
    val start = if (range.first < activeStart) scene.frameStart(range.first) else layer.startTime
    val end = if (range.last > activeEnd) scene.frameEnd(range.last) else layer.endTime
    return layer.withTimes(start, end)
}

internal fun physicsExtendedScene(scene: Scene, ids: Set<Long>, range: IntRange): Scene {
    if (ids.isEmpty()) return scene
    val changes = scene.layers.filter { it.id in ids }.mapNotNull { layer ->
        val extended = physicsExtendedLayer(scene, layer, range)
        (layer.id to extended).takeIf { extended.node !== layer.node }
    }.toMap()
    return if (changes.isEmpty()) scene else scene.updateAll(changes.keys) { changes.getValue(it.id) }
}

internal fun physicsBody(scene: Scene, layer: Layer, first: Int, last: Int, fixed: Boolean, options: BodySettings = BodySettings(), outline: List<Contour>? = null): PhysicsBody? {
    if (layer.hidden || layer.locked || layer.kind !in setOf("shape","drawing","text","embedScene")) return null
    val start = maxOf(first, scene.firstShownFrame(layer.startTime))
    val end = minOf(last, scene.lastShownFrame(layer.endTime))
    if (end < start) return null
    val ms = scene.frameTime(start)
    val at = layer.at(ms, scene.fps)
    val chain = scene.chain(layer)
    if (chain.size > 16 || chain.map { it.id }.distinct().size != chain.size || chain.last().node["parent"] != null) return null
    if (chain.any { ancestor ->
        val evaluated = ancestor.at(ms,scene.fps)
        evaluated.tilt.any { it != 0f } || evaluated.skew.any { it != 0f } || evaluated.scale.any { !it.isFinite() || it == 0f } ||
            ancestor.node.child("transform")?.children.orEmpty().any { it.name in setOf("location","rotation","scale","pivot","tilt","skew") && it.child("valueLink") != null }
    }) return null
    if(chain.drop(1).any { ancestor ->
        val scale=ancestor.at(ms,scene.fps).scale
        scale[0]*scale[1]<=0f || abs(abs(scale[0])-abs(scale[1]))>0.0001f
    }) return null
    val place = scene.place(layer,ms)
    val dx = place.sx * place.px
    val dy = place.sy * place.py
    val angle = place.rot.toDouble()
    val r = Math.toRadians(angle)
    val x = place.x - dx*cos(r) + dy*sin(r)
    val y = place.y - dx*sin(r) - dy*cos(r)
    if (!x.isFinite() || !y.isFinite() || !angle.isFinite()) return null
    val size = at.prop("size") ?: floatArrayOf(100f,100f)
    val width = abs(2.0 * size.getOrElse(0) { 0f } * place.sx)
    val height = abs(2.0 * size.getOrElse(1) { 0f } * place.sy)
    val frozen = at.isShapeAnimated || layer.node.child("transform")?.child("scale")?.keyframes.orEmpty().isNotEmpty() ||
        layer.node.children.any { it.name == "property" && it.keyframes.isNotEmpty() }
    val source: (Double)->PhysicsPose = { f ->
        val base=kotlin.math.floor(f).toInt().coerceIn(0,scene.lastFrame)
        val t=if(base>=scene.lastFrame) scene.frameTime(base) else scene.frameTime(base) +
            kotlin.math.round((scene.frameTime(base+1)-scene.frameTime(base))*(f-base).coerceIn(0.0,1.0)).toInt()
        val q=scene.place(layer,t)
        val a=Math.toRadians(q.rot.toDouble());val ux=q.sx*q.px;val uy=q.sy*q.py
        PhysicsPose(q.x-ux*cos(a)+uy*sin(a),q.y-ux*sin(a)-uy*cos(a),q.rot.toDouble())
    }
    val authoredFrames=chain.flatMap { target ->
        listOf(PropRef.Location,PropRef.Rotation).flatMap { target.keyframes(it) }.map { scene.frameAt(target.timeOf(it.t)) }
    }.distinct().sorted()
    val lastKey=authoredFrames.lastOrNull() ?: start
    val primitive = if(layer.kind != "shape" || layer.node.child("path") != null) null else when {
        layer.shape == ".rect" -> PhysicsShape.Box
        layer.shape == ".circle" && options.geometry == ColliderMode.Bounds -> PhysicsShape.Box
        layer.shape == ".circle" && abs(width-height)<1e-8 -> PhysicsShape.Circle
        else -> null
    }
    if (primitive != null) {
        if (width <= 0 || height <= 0 || !width.isFinite() || !height.isFinite()) return null
        return PhysicsBody(layer.id,primitive,width,height,x,y,angle,start,end,fixed,options,frozen=frozen,source=source,lastSourceKey=lastKey,authoredFrames=authoredFrames)
    }
    val (contours,approx) = collisionContours(at,place.sx.toDouble(),place.sy.toDouble(),options.precision,ms,scene.fps,outline) ?: return null
    val built = physicsMesh(contours,options.geometry,options.precision) ?: return null
    val mesh = if(approx) built.copy(fallback=true) else built
    val vertices=mesh.parts.flatten()
    return PhysicsBody(layer.id,PhysicsShape.Mesh,vertices.maxOf { it.x }-vertices.minOf { it.x },vertices.maxOf { it.y }-vertices.minOf { it.y },
        x,y,angle,start,end,fixed,options,mesh,frozen,source,lastKey,authoredFrames)
}

private fun physicsPlace(scene: Scene, layer: Layer, ms: Int, poses: Map<Long,PhysicsPose>, depth: Int = 0): Place {
    require(depth<=16)
    val authored = scene.place(layer,ms)
    val parentId = layer.node["parent"]?.toLongOrNull()
    val parent = parentId?.let(scene::layer)
    val base = if(parent == null) authored else {
        val ps=parent.at(ms,scene.fps).scale
        require(ps[0]*ps[1]>0f && abs(abs(ps[0])-abs(ps[1]))<=0.0001f)
        val at=layer.at(ms,scene.fps);val loc=at.location;val piv=at.pivot;val sc=at.scale
        compose(Place(loc[0],loc[1],piv[0],piv[1],sc[0],sc[1],at.transform("rotation",0f)[0],loc[2]),
            physicsPlace(scene,parent,ms,poses,depth+1),layer.pull(ms,scene.fps))
    }
    val pose=poses[layer.id] ?: return base
    val r=Math.toRadians(pose.angle);val dx=base.sx*base.px;val dy=base.sy*base.py
    return base.copy(x=(pose.x+dx*cos(r)-dy*sin(r)).toFloat(),y=(pose.y+dx*sin(r)+dy*cos(r)).toFloat(),rot=pose.angle.toFloat())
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
                val ms=scene.frameTime(frame)
                val values=samples[frame].orEmpty()
                val world=physicsPlace(scene,layer,ms,values)
                val parent=layer.node["parent"]?.toLongOrNull()?.let(scene::layer)
                val local=if(parent==null) world else requireNotNull(decompose(world,physicsPlace(scene,parent,ms,values),layer.pull(ms,scene.fps)))
                p[0]=local.x; p[1]=local.y
                val easing=if(pose.discontinuity) HoldEasing else null
                loc += Keyframe(at.t,formatFloats(p),easing)
                rot += Keyframe(at.t,formatFloats(floatArrayOf(local.rot)),easing)
                return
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
                    val jumps=poses.filter { it.value.getValue(id).discontinuity }.flatMap { listOf(it.key-1,it.key) }
                    val protected = options.protectedFrames + setOf(body.first, body.last) + jumps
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

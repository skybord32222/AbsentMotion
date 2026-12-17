package app.absentmotion.editor

import app.absentmotion.model.*
import app.absentmotion.physics.*

internal data class PhysicsRecord(
    val setup: WorkspaceSetup, val first: Int, val last: Int, val inputs: Map<Long, XmlNode>,
    val observed: Map<Long, String> = emptyMap(), val outputFirst: Int = first,
    val optimise: Boolean = true, val blur: Boolean = false, val positionError: Double = 0.5, val angleError: Double = 0.1,
    val extendClips: Boolean = false,
)

internal data class PhysicsRecordRead(val record: PhysicsRecord?, val warning: Boolean)

private val sourceTracks = setOf("location","rotation","pivot","scale","tilt","skew")
private val sourceAttrs = setOf("parent","s","startTime","endTime","speed","startOffset","timeOffset")
private val physicsGeometryTags = setOf("property","path","stroke","content","path-stroke")

private fun geometrySnapshot(scene: Scene): String {
    fun reduce(node: XmlNode): XmlNode = node.copy(
        attrs = node.attrs.filterKeys { it !in setOf("fillImage","fillVideo","uri","thumbnail") },
        children = node.children.filter { child -> child.name !in setOf("amPhysics","media") }.map(::reduce),
    )
    return Scene(reduce(scene.node)).toXml()
}

internal fun capturePhysicsInput(layer: Layer): XmlNode = XmlNode("input", layer.node.attrs.filterKeys { it in sourceAttrs } + ("kind" to layer.kind),
    listOfNotNull(layer.node.child("transform")?.let { it.copy(children = it.children.filter { child -> child.name in sourceTracks }) },
        layer.element(PropRef.shape("size")),
        XmlNode("geometry", layer.node.attrs.filterKeys { it in setOf("font","size","wrapWidth","align") },
            layer.node.children.filter { it.name in physicsGeometryTags } +
                listOfNotNull(layer.nested?.let { XmlNode("groupInput",text=geometrySnapshot(it)) }))))

internal fun physicsInputStamp(layer: Layer): String {
    val bytes = java.security.MessageDigest.getInstance("SHA-256").digest(capturePhysicsInput(layer).toXml().toByteArray(Charsets.UTF_8))
    val hex = "0123456789abcdef"
    return buildString(64) { for (byte in bytes) { append(hex[(byte.toInt() ushr 4) and 15]); append(hex[byte.toInt() and 15]) } }
}

internal fun physicsInputScene(live: Scene, sources: Map<Long, XmlNode>): Scene = Scene(live.node.copy(children = live.node.children.map { node ->
    val input = if (node.name in Scene.LAYER_TAGS) node["id"]?.toLongOrNull()?.let(sources::get) else null
    if (input == null || input["kind"] != node.name) node else {
        val transforms = (node.child("transform") ?: XmlNode("transform")).let { old ->
            old.copy(children = old.children.filterNot { it.name in sourceTracks } + input.child("transform")?.children.orEmpty())
        }
        val result = node.copy(attrs = node.attrs.filterKeys { it !in sourceAttrs } + input.attrs.filterKeys { it in sourceAttrs }).withChild("transform", transforms)
        val geometry=input.child("geometry")
        if(geometry==null) result.copy(children=result.children.filterNot { it.name=="property" && it["name"]=="size" }+input.children.filter { it.name=="property" })
        else {
            val nested=geometry.child("groupInput")?.let { Scene.parse(it.text).node }
            result.copy(attrs=result.attrs+geometry.attrs,children=result.children.filterNot { it.name in physicsGeometryTags || (nested!=null && it.name=="scene") }
                + geometry.children.filter { it.name in physicsGeometryTags } + listOfNotNull(nested))
        }
    }
}))

private fun attrs(vararg pairs: Pair<String, Any>): Map<String,String> = pairs.associate { it.first to it.second.toString() }

internal fun physicsTrackNodes(keys:PhysicsTracks)=keys.entries.sortedBy { it.key.ordinal }.map { (p,track) ->
    XmlNode("physicsTrack",mapOf("property" to p.name),track.map { k->XmlNode("key",mapOf("frame" to k.frame.toString(),"value" to k.value.toString(),"curve" to k.curve.name)) })
}
private fun XmlNode.physicsTracks(world:Boolean):PhysicsTracks {
    val nodes=children.filter { it.name=="physicsTrack" }
    val tracks=nodes.associate { n ->
        PhysicsProperty.valueOf(requireNotNull(n["property"])) to n.children.map { k ->
            require(k.name=="key")
            PhysicsKey(requireNotNull(k["frame"]).toInt(),requireNotNull(k["value"]).toDouble(),PhysicsCurve.valueOf(requireNotNull(k["curve"])))
        }
    }
    require(tracks.size==nodes.size && validTracks(tracks,world));return tracks
}
internal fun Scene.withPhysicsRecord(record: PhysicsRecord): Scene {
    val s = record.setup
    val w = s.world
    val ids = (s.enabled.keys + s.dead + s.properties.keys + s.poses.keys + s.hidden + s.colours.keys + record.inputs.keys).sorted()
    val world = XmlNode("world", attrs("gravity" to w.gravity,"direction" to w.direction,"scale" to w.pixelsPerMetre,"substeps" to w.substeps,"divider" to w.divider,
        "response" to w.response,"continuous" to w.continuous,"iterations" to w.iterations,"width" to w.width,"height" to w.height,
        "walls" to w.walls.sortedBy { it.ordinal }.joinToString(",") { it.name }),physicsTrackNodes(w.keys))
    val rows = ids.map { id ->
        val a = attrs("id" to id, "mode" to (if (id in s.dead) "dead" else when(s.enabled[id]) { true -> "static"; false -> "dynamic"; null -> "off" }),
            "hidden" to (id in s.hidden)) + s.colours[id]?.let { mapOf("colour" to it.toString()) }.orEmpty()
        val p = s.properties[id]?.let { b -> XmlNode("material", attrs("density" to b.density, "friction" to b.friction, "bounce" to b.bounce, "speed" to b.speed,
            "direction" to b.direction, "spin" to b.spin, "linear" to b.linearDrag, "angular" to b.angularDrag, "gravity" to b.gravityScale,
            "fixed" to b.fixedRotation, "mode" to b.mode.name, "group" to b.group, "mask" to b.mask, "geometry" to b.geometry.name, "precision" to b.precision,
            "behavior" to b.behavior.name,"handoff" to b.handoff.name,"handoffFrame" to b.handoffFrame,"wait" to b.wait.name,
            "tension" to b.tension,"damping" to b.damping,"anchorExplicit" to b.anchorExplicit,"anchorX" to b.anchorX,"anchorY" to b.anchorY,"triggerSensor" to (b.triggerSensor?.toString() ?: ""),"triggerPolicy" to b.triggerPolicy.name,"exportContacts" to b.exportContacts,
            "jump" to b.jump.enabled,"jumpBegin" to b.jump.begin,"jumpTarget" to (b.jump.target?.toString() ?: ""),
            "jumpInitial" to b.jump.initialPosition,"jumpLinear" to b.jump.linear.name,"jumpAngular" to b.jump.angular.name,
            "jumpFactor" to b.jump.factor,"jumpReset" to b.jump.resetRotation,"portal" to b.portal.enabled,
            "portalTarget" to (b.portal.target?.toString() ?: ""),"portalInvert" to b.portal.invert,
            "magnet" to b.fields.magnet.name,"fieldStrength" to b.fields.strength,"fieldReach" to b.fields.reach,
            "fieldAccept" to b.fields.accept,"pulse" to b.fields.pulse,"pulseFrame" to b.fields.pulseFrame,"pulseReach" to b.fields.pulseReach,
            "pulseBudget" to b.fields.impulse,"pulseRays" to b.fields.rays,"waterlike" to b.fluid.enabled,"waterDensity" to b.fluid.density,"waterDrag" to b.fluid.drag,"waterLift" to b.fluid.lift),physicsTrackNodes(b.keys)) }
        val pose = s.poses[id]?.let { XmlNode("placement", attrs("x" to it.dx,"y" to it.dy,"turn" to it.turn)) }
        val observed = record.observed[id]?.let { XmlNode("observed", mapOf("sha256" to it)) }
        XmlNode("body", a, listOfNotNull(p, pose, record.inputs[id], observed))
    }
    return Scene(node.withChild("amPhysics", XmlNode("amPhysics", attrs("version" to 1, "first" to record.first,"last" to record.last, "outputFirst" to record.outputFirst, "optimise" to record.optimise, "blur" to record.blur,
        "positionError" to record.positionError, "angleError" to record.angleError) +
        if (record.extendClips) mapOf("extendClips" to "true") else emptyMap(), listOf(world) + rows)))
}

internal fun Scene.physicsRecord(): PhysicsRecordRead {
    val data = node.child("amPhysics") ?: return PhysicsRecordRead(null, false)
    return try {
        require(node.children.count { it.name == "amPhysics" } == 1 && data["version"] == "1")
        fun XmlNode.v(k:String) = requireNotNull(this[k])
        fun XmlNode.d(k:String, low:Double, high:Double) = v(k).toDouble().also { require(it.isFinite() && it in low..high) }
        fun XmlNode.i(k:String) = v(k).toInt()
        fun XmlNode.b(k:String) = v(k).toBooleanStrict()
        val first = data.i("first"); val last = data.i("last")
        val outputFirst = data["outputFirst"]?.toInt() ?: first
        require(first >= 0 && last >= first && outputFirst in first..last)
        val w = requireNotNull(data.child("world"))
        val world = WorldSettings(w.d("gravity",0.0,1000.0), w.d("direction",-36000.0,36000.0), w.d("scale",1.0,10000.0),
            w.i("substeps"),w.d("divider",0.01,100.0), w.b("response"),w.b("continuous"),w.i("iterations"),
            w.v("walls").split(',').filter { it.isNotEmpty() }.map(Boundary::valueOf).toSet(), w.d("width",0.0,1e7), w.d("height",0.0,1e7),w.physicsTracks(true))
        val enabled = mutableMapOf<Long, Boolean>(); val dead = mutableSetOf<Long>(); val properties = mutableMapOf<Long, BodySettings>()
        val poses = mutableMapOf<Long, Placement>(); val hidden = mutableSetOf<Long>(); val colours = mutableMapOf<Long, Int>()
        val inputs = mutableMapOf<Long, XmlNode>(); val observed = mutableMapOf<Long, String>(); val seen = mutableSetOf<Long>()
        require(data.children.all { it.name == "world" || it.name == "body" } && data.children.count { it.name == "world" } == 1)
        for (row in data.children.filter { it.name == "body" }) {
            val id = row.v("id").toLong(); require(seen.add(id))
            when(row.v("mode")) { "static" -> enabled[id] = true; "dynamic" -> enabled[id] = false; "dead" -> dead += id; "off" -> Unit; else -> error("Invalid body") }
            if (row.b("hidden")) hidden += id
            row["colour"]?.let { colours[id] = it.toInt().also { c -> require(c in 0..5) } }
            row.child("material")?.let { b -> properties[id] = BodySettings(b.d("density",0.001,10000.0),b.d("friction",0.0,10.0),b.d("bounce",0.0,1.0),
                b.d("speed",0.0,1000.0),b.d("direction",-36000.0,36000.0),b.d("spin",-36000.0,36000.0),b.d("linear",0.0,100.0),b.d("angular",0.0,100.0),
                b.d("gravity",-100.0,100.0),b.b("fixed"),CollisionMode.valueOf(b.v("mode")),b.i("group"),b.i("mask"),b["geometry"]?.let(ColliderMode::valueOf) ?: ColliderMode.Detailed,b["precision"]?.toInt() ?: 2,
                b["behavior"]?.let(BodyBehavior::valueOf) ?: BodyBehavior.Dynamic,b["handoff"]?.let(Handoff::valueOf) ?: Handoff.LastKey,
                b["handoffFrame"]?.toInt() ?: 0,b["wait"]?.let(DormantWait::valueOf) ?: DormantWait.Fixed,b["tension"]?.toDouble() ?: 8.0,
                b["damping"]?.toDouble() ?: 1.0,b["anchorX"]?.toDouble() ?: 0.0,b["anchorY"]?.toDouble() ?: 0.0,b["triggerSensor"]?.takeIf { it.isNotEmpty() }?.toLong(),b["triggerPolicy"]?.let(TriggerPolicy::valueOf) ?: TriggerPolicy.Cycle,b["exportContacts"]?.toBooleanStrict() ?: false,
                JumpSettings(b["jump"]?.toBooleanStrict() ?: false,b["jumpBegin"]?.toBooleanStrict() ?: true,b["jumpTarget"]?.takeIf(String::isNotEmpty)?.toLong(),
                    b["jumpInitial"]?.toBooleanStrict() ?: false,b["jumpLinear"]?.let(VelocitySource::valueOf) ?: VelocitySource.OwnCurrent,
                    b["jumpAngular"]?.let(VelocitySource::valueOf) ?: VelocitySource.OwnCurrent,b["jumpFactor"]?.toDouble() ?: 1.0,b["jumpReset"]?.toBooleanStrict() ?: false),
                PortalSettings(b["portal"]?.toBooleanStrict() ?: false,b["portalTarget"]?.takeIf(String::isNotEmpty)?.toLong(),b["portalInvert"]?.toBooleanStrict() ?: false),
                FieldSettings(b["magnet"]?.let(Magnet::valueOf) ?: Magnet.Off,b["fieldStrength"]?.toDouble() ?: 5.0,b["fieldReach"]?.toDouble() ?: 200.0,
                    b["fieldAccept"]?.toBooleanStrict() ?: true,b["pulse"]?.toBooleanStrict() ?: false,b["pulseFrame"]?.toDouble() ?: 0.0,
                    b["pulseReach"]?.toDouble() ?: 200.0,b["pulseBudget"]?.toDouble() ?: 1.0,b["pulseRays"]?.toInt() ?: 128),FluidSettings(b["waterlike"]?.toBooleanStrict() ?: false,b["waterDensity"]?.toDouble() ?: 1.0,b["waterDrag"]?.toDouble() ?: 1.0,b["waterLift"]?.toDouble() ?: 0.0),b.physicsTracks(false),b["anchorExplicit"]?.toBooleanStrict() ?: (b["anchorX"]!=null || b["anchorY"]!=null)) }
            row.child("placement")?.let { p -> poses[id] = Placement(p.d("x",-2e7,2e7),p.d("y",-2e7,2e7),p.d("turn",-72000.0,72000.0)) }
            row.child("input")?.let { item ->
                require(item["kind"] in Scene.LAYER_TAGS)
                item.child("geometry")?.child("groupInput")?.let {
                    require(item["kind"]=="embedScene")
                    Scene.parse(it.text)
                }
                inputs[id]=item
            }
            row.child("observed")?.let { observed[id] = it.v("sha256").also { h -> require(h.length == 64 && h.all { c -> c in '0'..'9' || c in 'a'..'f' }) } }
            require(id !in enabled || id in inputs)
        }
        val setup = WorkspaceSetup(world,enabled,dead,properties,poses,hidden,colours)
        val changed = seen.any { layer(it) == null } || observed.any { (id,v) -> layer(id)?.let(::physicsInputStamp) != v }
        PhysicsRecordRead(PhysicsRecord(setup,first,last,inputs,observed,outputFirst,
            data["optimise"]?.toBooleanStrict() ?: true, data["blur"]?.toBooleanStrict() ?: false,
            if (data["positionError"] == null) 0.5 else data.d("positionError",0.0,100.0),
            if (data["angleError"] == null) 0.1 else data.d("angleError",0.0,360.0),
            data["extendClips"]?.toBooleanStrict() ?: false),changed)
    } catch (_: Exception) { PhysicsRecordRead(null,true) }
}

internal data class PhysicsDraft(val setup: WorkspaceSetup, val inputs: Map<Long, XmlNode>)

internal fun physicsSimulationSource(live: Scene, inputs: Map<Long, XmlNode>, first: Int): Scene {
    return physicsInputScene(live, inputs)
}

internal fun transferPhysicsBake(live: Scene, baked: Scene, ids: Set<Long>, interval: IntRange, checkpoint: () -> Unit): Scene {
    return ids.fold(live) { result, id ->
        val source = live.layer(id)
        val output = baked.layer(id)
        if (source == null || output == null || source.locked) return@fold result
        val first = maxOf(interval.first, live.firstShownFrame(source.startTime))
        val last = minOf(interval.last, live.lastShownFrame(source.endTime))
        if (first > last) return@fold result
        result.update(id) { original ->
            var layer = original
            for (ref in listOf(PropRef.Location,PropRef.Rotation)) {
                val old = original.element(ref)
                val out = output.element(ref)
                if (old == out) continue
                val from = original.at(live.frameTime(first), live.fps).t
                val until = original.at(live.frameTime(last), live.fps).t
                val oldKeys = old?.keyframes.orEmpty()
                if (oldKeys.isEmpty()) {
                    val margin = 0.0000005f
                    fun at(frame: Int, src: Layer): Keyframe {
                        val evaluated = src.at(live.frameTime(frame), live.fps)
                        return Keyframe(original.at(live.frameTime(frame),live.fps).t, formatFloats(
                            if (ref == PropRef.Location) evaluated.location else evaluated.transform("rotation",0f)))
                    }
                    val inner = out?.keyframes.orEmpty().filter { it.t >= from - margin && it.t <= until + margin }
                    val keys = mutableListOf<Keyframe>()
                    if (first > live.firstShownFrame(original.startTime)) keys += at(first-1, original)
                    keys += inner.ifEmpty { listOf(at(first,output), at(last,output)).distinctBy { it.t } }
                    if (last < live.lastShownFrame(original.endTime)) keys += at(last+1, original)
                    val baseline = at(first, original).v
                    if (keys.any { it.v != baseline }) layer = layer.withElement(ref,(old ?: XmlNode(ref.name)).with("loop",null).with("loopPause",null).withKeyframes(keys))
                    continue
                }
                val margin = 0.0000005f
                if (out?.keyframes.orEmpty().none { it.e==HoldEasing } && (first..last).all { frame ->
                    checkpoint()
                    val before = original.at(live.frameTime(frame),live.fps)
                    val after = output.at(live.frameTime(frame),live.fps)
                    val a = if (ref == PropRef.Location) before.location else before.transform("rotation",0f)
                    val b = if (ref == PropRef.Location) after.location else after.transform("rotation",0f)
                    a.size == b.size && a.indices.all { kotlin.math.abs(a[it] - b[it]) <= 0.0002f }
                }) continue
                val outside = oldKeys.filter { it.t < from - margin || it.t > until + margin }
                val keys = outside.toMutableList()
                val previous = outside.lastOrNull { it.t < from }?.t ?: Float.NEGATIVE_INFINITY
                val following = outside.firstOrNull { it.t > until }?.t ?: Float.POSITIVE_INFINITY
                val looping = old?.get("loop") != null
                val outputKeys = out?.keyframes.orEmpty()
                val startMs = original.startTime
                val endMs = original.endTime
                val physicalStart = live.firstShownFrame(startMs)
                val physicalEnd = minOf(live.lastFrame,live.lastShownFrame(endMs))
                require(physicalEnd.toLong() - physicalStart + 1 <= 500_000L)
                for (frame in physicalStart..physicalEnd) {
                    checkpoint()
                    val at = original.at(live.frameTime(frame),live.fps)
                    val crossing = frame < first && at.t >= previous || frame > last && at.t <= following
                    if ((frame !in first..last && (looping || crossing)) || (outputKeys.isEmpty() && (frame == first || frame == last))) {
                        val found = outside.binarySearchBy(at.t) { it.t }
                        val insertion = -found - 1
                        if (found >= 0 || listOfNotNull(outside.getOrNull(insertion - 1), outside.getOrNull(insertion)).any { kotlin.math.abs(it.t - at.t) <= margin }) continue
                        val item = if (frame in first..last) output.at(live.frameTime(frame),live.fps) else at
                        val value = if (ref == PropRef.Location) item.location else item.transform("rotation",0f)
                        keys += Keyframe(at.t,formatFloats(value))
                    }
                }
                keys += outputKeys.filter { it.t >= from - 0.0000005 && it.t <= until + 0.0000005 }
                if (keys.isNotEmpty()) layer = layer.withElement(ref,(old ?: XmlNode(ref.name)).with("loop",null).with("loopPause",null).withKeyframes(keys.sortedBy { it.t }))
            }
            val outBlur = output.effects.firstOrNull { it["id"] in setOf("absent.motionblur", "absent.shutterblur") && it["hidden"] != "true" }
            if (outBlur != null) {
                val index = layer.effects.indexOfFirst { it["id"] == outBlur["id"] }
                layer = if (index >= 0) layer.withEffect(index) { it.with("hidden","false") } else layer.addEffect(outBlur)
            }
            layer
        }
    }
}

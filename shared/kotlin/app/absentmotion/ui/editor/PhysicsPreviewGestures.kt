package app.absentmotion.ui.editor

import androidx.compose.foundation.gestures.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.absentmotion.engine.SnapGuide
import app.absentmotion.physics.*
import app.absentmotion.platform.previewWheel
import app.absentmotion.ui.adaptive.deskLayout
import app.absentmotion.ui.editor.panels.FINE_FACTOR
import app.absentmotion.ui.editor.panels.SnapOther
import app.absentmotion.ui.editor.panels.snapAxes
import kotlin.math.*

internal data class PhysicsDrag(
    val body: PhysicsBody? = null, val pose: PhysicsPose? = null, val settings: BodySettings? = null,
    val world: WorldSettings? = null, val guides: List<SnapGuide> = emptyList(),
) {
    fun commit(setup: WorkspaceSetup): WorkspaceSetup {
        if (world != null) return setup.copy(world = world)
        val b = body ?: return setup
        if (settings != null) return setup.copy(properties = setup.properties + (b.id to settings))
        val p = pose ?: return setup
        if (p.x == b.x && p.y == b.y && p.angle == b.angle) return setup
        val base = setup.poses[b.id] ?: Placement()
        val placement = Placement(base.dx + (p.x - b.x), base.dy + (p.y - b.y), base.turn + (p.angle - b.angle))
        return setup.copy(poses = setup.poses + (b.id to placement))
    }
}

private fun PhysicsBody.snapBounds(p: PhysicsPose): FloatArray {
    val rad = Math.toRadians(p.angle)
    val c = cos(rad)
    val s = sin(rad)
    if (mesh == null) {
        val halfW = (if (shape == PhysicsShape.Circle) width else abs(c) * width + abs(s) * height) / 2
        val halfH = (if (shape == PhysicsShape.Circle) height else abs(s) * width + abs(c) * height) / 2
        return floatArrayOf((p.x - halfW).toFloat(), (p.y - halfH).toFloat(), (p.x + halfW).toFloat(), (p.y + halfH).toFloat())
    }
    var l = Double.POSITIVE_INFINITY
    var r = Double.NEGATIVE_INFINITY
    var t = Double.POSITIVE_INFINITY
    var b = Double.NEGATIVE_INFINITY
    for (part in mesh.parts) for (v in part) {
        val x = p.x + v.x * c - v.y * s
        val y = p.y + v.x * s + v.y * c
        l = min(l, x); r = max(r, x); t = min(t, y); b = max(b, y)
    }
    return floatArrayOf(l.toFloat(), t.toFloat(), r.toFloat(), b.toFloat())
}

private fun PhysicsBody.startPose() = PhysicsPose(x, y, angle)

private fun PhysicsBody.previewAxes(
    world: WorldSettings, bodies: List<PhysicsBody>, at: (PhysicsBody) -> PhysicsPose?, threshold: Float,
) = snapAxes(world.width.toFloat(), world.height.toFloat(), floatArrayOf(x.toFloat(), y.toFloat()), snapBounds(startPose()),
    bodies.mapNotNull { other ->
        if (other.id == id || first !in other.first..other.last) return@mapNotNull null
        val p = at(other) ?: other.startPose()
        SnapOther(p.x.toFloat(), p.y.toFloat(), other.snapBounds(p))
    }, 1f, 1f, threshold)

private fun PhysicsBody.dragAnchor(dx: Double, dy: Double): BodySettings {
    val a = Math.toRadians(angle)
    return settings.copy(anchorExplicit = true,
        anchorX = (dx * cos(a) + dy * sin(a)).coerceIn(-1e7, 1e7),
        anchorY = (-dx * sin(a) + dy * cos(a)).coerceIn(-1e7, 1e7))
}

private fun cameraPan(pan: Offset, centre: Offset, at: Offset, ratio: Float): Offset =
    pinchedPan(pan, at - centre - pan, ratio) * ratio

@Composable
internal fun physicsGestureInput(
    canvas: IntSize, view: ViewTransform, setup: WorkspaceSetup, visible: List<PhysicsBody>,
    tool: PreviewTool, selected: Long?, zoom: Double, pan: Offset, pose: (PhysicsBody) -> PhysicsPose?,
    camera: (Double, Offset) -> Unit, pick: (Long?) -> Unit, pause: () -> Unit, change: (WorkspaceSetup) -> Unit,
    snapTick: () -> Unit, preview: MutableState<PhysicsDrag?>,
): Modifier {
    val nowPose by rememberUpdatedState(pose)
    val currentView by rememberUpdatedState(view)
    val currentZoom by rememberUpdatedState(zoom)
    val currentPan by rememberUpdatedState(pan)
    val onPause by rememberUpdatedState(pause)
    val onChange by rememberUpdatedState(change)
    val world = setup.world
    val centre = Offset(canvas.width / 2f, canvas.height / 2f)
    val wheel = if (!deskLayout) Modifier else previewWheel { delta, at, zoomKey, alt, _ ->
        if (preview.value == null) {
            if (zoomKey || alt) {
                val next = (zoom * exp(-delta.y * 0.1f)).coerceIn(0.01, 64.0)
                camera(next, cameraPan(pan, centre, at, (next / zoom).toFloat()))
            } else camera(zoom, pan - delta * 40f)
        }
    }
    val middlePan = if (!deskLayout) Modifier else Modifier.pointerInput(canvas) {
        awaitPointerEventScope {
            var last: Offset? = null
            var accumulated = Offset.Zero
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val at = event.changes.firstOrNull()?.position ?: continue
                val from = last
                if (from == null) {
                    if (event.type != PointerEventType.Press || !event.buttons.isTertiaryPressed) continue
                    app.absentmotion.platform.dragPastEdgeNow()
                    accumulated = currentPan
                    last = at
                } else if (event.buttons.isTertiaryPressed) {
                    accumulated += at - from
                    camera(currentZoom, accumulated)
                    last = at
                } else last = null
                event.changes.forEach { it.consume() }
            }
        }
    }
    return wheel.then(middlePan).pointerInput(tool, selected, setup, visible, canvas) {
        awaitEachGesture {
            val down = awaitFirstDown()
            val body = visible.firstOrNull { it.id == selected }
            val edit = if (tool == PreviewTool.Pick && body != null) PreviewTool.Move else tool
            val from = down.position
            val v = currentView
            val pivot = if (body == null) centre else Offset(v.x(body.x).toFloat(), v.y(body.y).toFloat())
            val anchorGrab = if (edit == PreviewTool.Anchor && body?.settings?.behavior == BodyBehavior.Driven) {
                val local = body.settings.followAnchor(body.mesh)
                val angle = Math.toRadians(body.angle)
                val x = (local.x * cos(angle) - local.y * sin(angle)) * v.scale
                val y = (local.x * sin(angle) + local.y * cos(angle)) * v.scale
                val offset = pivot + Offset(x.toFloat(), y.toFloat()) - from
                if (offset.getDistance() < 24.dp.toPx()) offset else Offset.Zero
            } else Offset.Zero
            val axes by lazy { body?.previewAxes(world, visible, nowPose, 16.dp.toPx() / v.scale.toFloat()) }
            var turn = 0.0
            var last = from
            var moved = false
            var fine = 1f
            var cameraOnly = tool == PreviewTool.Pan || (body == null && tool != PreviewTool.Gravity && deskLayout)
            var localZoom = currentZoom
            var localPan = currentPan
            var multi = false
            try {
                do {
                    val event = awaitPointerEvent()
                    if (event.type == PointerEventType.Scroll) continue
                    if (event.changes.any { it.isConsumed }) return@awaitEachGesture
                    if (event.changes.none { it.pressed }) break
                    val point = event.changes.first()
                    val at = point.position
                    if (event.changes.size > 1) {
                        multi = true
                        cameraOnly = true
                        preview.value = null
                    }
                    val distance = at - from
                    if (!moved) {
                        if (!multi && distance.getDistance() <= viewConfiguration.touchSlop) continue
                        moved = true
                        if (!cameraOnly) {
                            if (point.uptimeMillis - down.uptimeMillis >= viewConfiguration.longPressTimeoutMillis) fine = FINE_FACTOR
                            if (edit == PreviewTool.Gravity || body != null && when (edit) {
                                PreviewTool.Anchor -> body.settings.behavior == BodyBehavior.Driven
                                PreviewTool.Launch -> !body.fixed
                                else -> true
                            }) onPause()
                        }
                    }
                    if (cameraOnly) {
                        val anchor = event.calculateCentroid(useCurrent = false)
                        val next = (localZoom * event.calculateZoom()).coerceIn(0.01, 64.0)
                        val shift = if (multi) event.calculatePan() else at - last
                        localPan = cameraPan(localPan, centre, if (anchor.isSpecified) anchor else centre, (next / localZoom).toFloat()) + shift
                        localZoom = next
                        camera(localZoom, localPan)
                    } else {
                        val x = v.toX(at.x.toDouble())
                        val y = v.toY(at.y.toDouble())
                        val dx = x - (body?.x ?: 0.0)
                        val dy = y - (body?.y ?: 0.0)
                        val next = when {
                            edit == PreviewTool.Gravity -> {
                                val gx = x - world.width / 2
                                val gy = y - world.height / 2
                                PhysicsDrag(world = world.copy(gravity = (hypot(gx, gy) / (world.pixelsPerMetre * 0.1)).coerceIn(0.0, 1000.0),
                                    direction = Math.toDegrees(atan2(gy, gx))))
                            }
                            body == null -> null
                            edit == PreviewTool.Move -> {
                                val (horizontal, vertical) = checkNotNull(axes)
                                val step = distance * fine / v.scale.toFloat()
                                val mx = horizontal.map(step.x)
                                val my = vertical.map(step.y)
                                val guides = horizontal.guidesAt(mx) + vertical.guidesAt(my)
                                if (guides.any { it !in preview.value?.guides.orEmpty() }) snapTick()
                                PhysicsDrag(body, PhysicsPose(body.x + mx, body.y + my, body.angle), guides = guides)
                            }
                            edit == PreviewTool.Rotate -> {
                                turn -= handleTurn(last - pivot, at - pivot) * fine
                                PhysicsDrag(body, body.startPose().copy(angle = body.angle + turn))
                            }
                            edit == PreviewTool.Launch && !body.fixed -> PhysicsDrag(body, body.startPose(), body.settings.copy(
                                speed = (hypot(dx, dy) / (world.pixelsPerMetre * 0.25)).coerceIn(0.0, 1000.0),
                                direction = Math.toDegrees(atan2(dy, dx))))
                            edit == PreviewTool.Anchor && body.settings.behavior == BodyBehavior.Driven ->
                                PhysicsDrag(body, body.startPose(), body.dragAnchor(dx + anchorGrab.x / v.scale, dy + anchorGrab.y / v.scale))
                            else -> null
                        }
                        preview.value = next
                    }
                    last = at
                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                } while (true)
                if (!moved) {
                    val x = v.toX(from.x.toDouble())
                    val y = v.toY(from.y.toDouble())
                    pick(visible.asReversed().firstOrNull { b -> nowPose(b)?.let { b.hit(it, x, y) } == true }?.id)
                } else preview.value?.commit(setup)?.takeUnless { it == setup }?.let(onChange)
            } finally {
                preview.value = null
            }
        }
    }
}

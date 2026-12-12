package app.absentmotion.ui.editor
import androidx.compose.ui.unit.dp

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.sp
import app.absentmotion.physics.*
import kotlin.math.*

internal enum class PreviewTool { Pick, Pan, Move, Rotate, Launch, Gravity, Anchor }
internal enum class Overlay { Grid, Outline, Centre, Names, Velocity, World, Mesh, Portals, FieldRadius, PulseRadius }

internal val bodyPalette = listOf(Color(0xff53d7ad), Color(0xffe4a44e), Color(0xff65ace8), Color(0xffe283a7), Color(0xffb49bed), Color(0xffa8b5c8))

internal fun WorkspaceSetup.previewColour(id:Long,fixed:Boolean): Color = bodyPalette[colours[id] ?: if(fixed) bodyPalette.lastIndex else Math.floorMod(id,(bodyPalette.size-1).toLong()).toInt()]

@Composable
internal fun PhysicsPreviewCanvas(
    modifier: Modifier, setup: WorkspaceSetup, bodies: List<PhysicsBody>, poses: Map<Long, PhysicsPose>?,
    previous: Map<Long, PhysicsPose>?, fps: Int, frame: Int, labels: Map<Long, String>, tool: PreviewTool, selected: Long?, overlays: Set<Overlay>,
    zoom: Double, pan: Offset, camera: (Double, Offset) -> Unit, pick: (Long?) -> Unit, pause: () -> Unit,
    change: (WorkspaceSetup) -> Unit, editing: Boolean = true,
) {
    var canvas by remember { mutableStateOf(IntSize.Zero) }
    val view = ViewTransform.fit(setup.world.width.toInt(), setup.world.height.toInt(), canvas.width, canvas.height, zoom, pan.x.toDouble(), pan.y.toDouble())
    val visible = bodies.filter { it.id !in setup.hidden }
    fun pose(body: PhysicsBody): PhysicsPose? = poses?.get(body.id) ?: if (frame == body.first) PhysicsPose(body.x,body.y,body.angle) else null
    fun hit(point: Offset) = visible.asReversed().firstOrNull { b -> pose(b)?.let { b.hit(it, view.toX(point.x.toDouble()), view.toY(point.y.toDouble())) } == true }
    val currentView by rememberUpdatedState(view)
    val currentZoom by rememberUpdatedState(zoom)
    val currentPan by rememberUpdatedState(pan)
    val tap by rememberUpdatedState<(Offset)->Unit> { point -> pick(hit(point)?.id) }
    var dragFrom by remember { mutableStateOf<Offset?>(null) }
    var dragTo by remember { mutableStateOf<Offset?>(null) }
    val measurer = rememberTextMeasurer()
    val input = if (!editing) Modifier else when(tool) {
        PreviewTool.Pick -> Modifier.pointerInput(Unit) { detectTapGestures { tap(it) } }
        PreviewTool.Pan -> Modifier.pointerInput(Unit) {
            detectTransformGestures { centre, delta, factor, _ ->
                val nextZoom = (currentZoom*factor).coerceIn(0.2, 12.0)
                val ratio = (nextZoom/currentZoom).toFloat()
                val middle = Offset(size.width/2f, size.height/2f)
                val newPan = (currentPan + middle - centre) * ratio + centre - middle + delta
                camera(nextZoom, newPan)
            }
        }
        else -> Modifier.pointerInput(tool, selected, setup, bodies) {
            val body = bodies.firstOrNull { it.id == selected && it.id !in setup.hidden }
            detectDragGestures(
                onDragStart = { p -> if (body != null || tool == PreviewTool.Gravity) { pause(); dragFrom = p; dragTo = p } },
                onDragCancel = { dragFrom = null; dragTo = null },
                onDragEnd = {
                    val a = dragFrom; val b = dragTo; val v = currentView
                    if (a != null && b != null && (a-b).getDistance() > 1f) {
                        val start = body?.let { setup.poses[it.id] } ?: Placement()
                        val wx = v.toX(b.x.toDouble()); val wy = v.toY(b.y.toDouble())
                        val dx = wx - (body?.x ?: setup.world.width/2)
                        val dy = wy - (body?.y ?: setup.world.height/2)
                        val deg = Math.toDegrees(atan2(dy, dx))
                        when {
                            tool == PreviewTool.Gravity -> {
                                val vx = wx - setup.world.width/2; val vy = wy - setup.world.height/2
                                change(setup.copy(world = setup.world.copy(gravity = (hypot(vx,vy)/(setup.world.pixelsPerMetre*0.1)).coerceAtMost(1000.0), direction = Math.toDegrees(atan2(vy,vx)))))
                            }
                            body != null && tool == PreviewTool.Move -> change(setup.copy(poses = setup.poses + (body.id to start.copy(
                                dx = start.dx + (b.x-a.x)/v.scale, dy = start.dy + (b.y-a.y)/v.scale))))
                            body != null && tool == PreviewTool.Rotate -> {
                                val fromAngle = Math.toDegrees(atan2(v.toY(a.y.toDouble())-body.y, v.toX(a.x.toDouble())-body.x))
                                change(setup.copy(poses = setup.poses + (body.id to start.copy(turn = start.turn + Math.IEEEremainder(deg-fromAngle, 360.0)))))
                            }
                            body != null && tool == PreviewTool.Anchor && body.settings.behavior==BodyBehavior.Driven -> {
                                val a=Math.toRadians(body.angle)
                                change(setup.copy(properties=setup.properties+(body.id to body.settings.copy(
                                    anchorExplicit=true,anchorX=(dx*cos(a)+dy*sin(a)).coerceIn(-1e7,1e7),anchorY=(-dx*sin(a)+dy*cos(a)).coerceIn(-1e7,1e7)))))
                            }
                            body != null && tool == PreviewTool.Launch && !body.fixed -> change(setup.copy(properties = setup.properties + (body.id to body.settings.copy(
                                speed = (hypot(dx,dy)/(setup.world.pixelsPerMetre*0.25)).coerceAtMost(1000.0), direction = deg))))
                        }
                    }
                    dragFrom = null; dragTo = null
                },
            ) { pointer, _ -> if (dragFrom != null) { pointer.consume(); dragTo = pointer.position } }
        }
    }
    Canvas(modifier.clipToBounds().onSizeChanged { canvas = it }.background(Color(0xff202327)).then(input)) {
        val scale = view.scale.toFloat()
        fun point(x:Double,y:Double) = Offset(view.x(x).toFloat(), view.y(y).toFloat())
        val origin = point(0.0,0.0)
        val end = point(setup.world.width, setup.world.height)
        drawRect(Color(0xff303640), origin, Size(end.x-origin.x,end.y-origin.y))
        if(Overlay.Grid in overlays) {
            val spacing=32.dp.toPx()
            val x0=((origin.x % spacing)+spacing)%spacing
            val y0=((origin.y % spacing)+spacing)%spacing
            val ink=Color.White.copy(alpha=0.08f)
            for(i in 0..(size.width/spacing).toInt()) { val x=x0+i*spacing;drawLine(ink,Offset(x,0f),Offset(x,size.height)) }
            for(i in 0..(size.height/spacing).toInt()) { val y=y0+i*spacing;drawLine(ink,Offset(0f,y),Offset(size.width,y)) }
        }
        if (Overlay.World in overlays) {
            for (side in setup.world.walls) {
                val (a,b) = when(side) {
                    Boundary.Top -> origin to Offset(end.x,origin.y)
                    Boundary.Left -> origin to Offset(origin.x,end.y)
                    Boundary.Right -> Offset(end.x,origin.y) to end
                    Boundary.Bottom -> Offset(origin.x,end.y) to end
                }
                drawLine(Color.Yellow, a,b, 3f)
            }
            val c = point(setup.world.width/2,setup.world.height/2)
            val evaluated=setup.world.at(frame.toDouble())
            val theta = Math.toRadians(evaluated.direction)
            val len = evaluated.gravity * setup.world.pixelsPerMetre * 0.1 * scale
            drawLine(Color.Yellow, c, c + Offset((len*cos(theta)).toFloat(), (len*sin(theta)).toFloat()), 3f)
        }
        if(Overlay.Portals in overlays) {
            val active=visible.associateBy { it.id }
            for(body in visible) {
                val portal=body.settings.portal;val jump=body.settings.jump
                val target=if(portal.enabled) portal.target else if(jump.enabled) jump.target else null
                val linked=active[target] ?: continue
                val a=pose(body) ?: continue
                val b=pose(linked) ?: continue
                drawLine(Color.Magenta.copy(alpha=0.65f),point(a.x,a.y),point(b.x,b.y),2f)
                drawCircle(Color.Magenta,4f,point(b.x,b.y))
            }
        }
        for (body in visible) {
            val p = pose(body) ?: continue
            val centre = point(p.x,p.y)
            val w = body.width.toFloat()*scale; val h = body.height.toFloat()*scale
            val color = setup.previewColour(body.id,body.fixed)
            val outline = Overlay.Outline in overlays || Overlay.Mesh in overlays || selected == body.id
            val line = if (selected == body.id) Color.White else Color.Black
            if(body.shape == PhysicsShape.Mesh && body.mesh!=null) rotate(p.angle.toFloat(),centre) {
                for(part in body.mesh.parts) {
                    val path=androidx.compose.ui.graphics.Path()
                    part.forEachIndexed { i,v ->
                        val x=centre.x+v.x.toFloat()*scale;val y=centre.y+v.y.toFloat()*scale
                        if(i==0) path.moveTo(x,y) else path.lineTo(x,y)
                    }
                    path.close();drawPath(path,color)
                    if(Overlay.Mesh in overlays) drawPath(path,line,style=Stroke(1f))
                }
                if(outline) for((a,b) in body.mesh.edges) drawLine(line,centre+Offset(a.x.toFloat()*scale,a.y.toFloat()*scale),centre+Offset(b.x.toFloat()*scale,b.y.toFloat()*scale),2f)
            } else if (body.shape == PhysicsShape.Circle) {
                drawCircle(color,w/2,centre)
                if (outline) drawCircle(line,w/2,centre,style=Stroke(2f))
            } else rotate(p.angle.toFloat(),centre) {
                val o = centre - Offset(w/2,h/2)
                drawRect(color,o,Size(w,h))
                if (outline) drawRect(line,o,Size(w,h),style=Stroke(2f))
            }
            val field=body.settings.at(frame.toDouble()).fields
            val massCentre=body.mesh?.centre
            val pivot=if(massCentre==null) centre else {
                val a=Math.toRadians(p.angle);val sx=massCentre.x;val sy=massCentre.y
                point(p.x+sx*cos(a)-sy*sin(a),p.y+sx*sin(a)+sy*cos(a))
            }
            if(Overlay.FieldRadius in overlays && field.magnet!=Magnet.Off && field.reach>0) drawCircle(Color.Cyan.copy(alpha=0.65f),(field.reach*scale).toFloat(),pivot,style=Stroke(1.5f))
            if(Overlay.PulseRadius in overlays && field.pulse && field.pulseReach>0) drawCircle(Color.Yellow.copy(alpha=0.65f),(field.pulseReach*scale).toFloat(),pivot,style=Stroke(2f))
            if (Overlay.Centre in overlays) rotate(p.angle.toFloat(),centre) {
                val com=body.mesh?.centre ?: PVertex(0.0,0.0)
                drawCircle(Color.White,2.5f,centre+Offset(com.x.toFloat()*scale,com.y.toFloat()*scale))
            }
            if (Overlay.Names in overlays) drawText(measurer.measure(labels[body.id].orEmpty(), TextStyle(color = Color.White, fontSize = 12.sp)), topLeft = centre + Offset(4f,4f))
            if(tool==PreviewTool.Anchor && selected==body.id && body.settings.behavior==BodyBehavior.Driven) rotate(p.angle.toFloat(),centre) {
                val local=body.settings.followAnchor(body.mesh)
                val handle=centre+Offset(local.x.toFloat()*scale,local.y.toFloat()*scale)
                drawLine(Color.Magenta,centre,handle,2f);drawCircle(Color.Magenta,5f,handle)
            }
            if (Overlay.Velocity in overlays && !body.fixed) {
                val last = previous?.get(body.id)
                val angle = Math.toRadians(body.settings.direction)
                val vx = if (last == null) body.settings.speed * setup.world.pixelsPerMetre * cos(angle) else (p.x-last.x)*fps
                val vy = if (last == null) body.settings.speed * setup.world.pixelsPerMetre * sin(angle) else (p.y-last.y)*fps
                drawLine(Color.Cyan, centre, centre + Offset((vx*0.25*scale).toFloat(), (vy*0.25*scale).toFloat()), 2f)
            }
        }
        val a = dragFrom; val b = dragTo
        if (a != null && b != null) drawLine(Color.White,a,b,2f)
    }
}

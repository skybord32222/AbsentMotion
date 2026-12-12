package app.absentmotion.ui.editor
import androidx.compose.ui.unit.dp

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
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
    change: (WorkspaceSetup) -> Unit, editing: Boolean = true, snapTick: () -> Unit = {},
) {
    var canvas by remember { mutableStateOf(IntSize.Zero) }
    val view = ViewTransform.fit(setup.world.width.toInt(), setup.world.height.toInt(), canvas.width, canvas.height, zoom, pan.x.toDouble(), pan.y.toDouble())
    val visible = bodies.filter { it.id !in setup.hidden }
    fun pose(body: PhysicsBody): PhysicsPose? = poses?.get(body.id) ?: if (frame == body.first) PhysicsPose(body.x,body.y,body.angle) else null
    val preview = remember { mutableStateOf<PhysicsDrag?>(null) }
    val measurer = rememberTextMeasurer()
    val input = if (!editing) Modifier else physicsGestureInput(canvas, view, setup, visible, tool, selected, zoom,
        pan, ::pose, camera, pick, pause, change, snapTick, preview)
    Canvas(modifier.clipToBounds().onSizeChanged { canvas = it }.background(Color(0xff202327)).then(input)) {
        val drag = preview.value
        fun shown(body: PhysicsBody) = if (drag?.body?.id == body.id) drag.pose else pose(body)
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
        }
        if (Overlay.World in overlays || drag?.world != null) {
            val c = point(setup.world.width/2,setup.world.height/2)
            val evaluated=drag?.world ?: setup.world.at(frame.toDouble())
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
                val a=shown(body) ?: continue
                val b=shown(linked) ?: continue
                drawLine(Color.Magenta.copy(alpha=0.65f),point(a.x,a.y),point(b.x,b.y),2f)
                drawCircle(Color.Magenta,4f,point(b.x,b.y))
            }
        }
        for (body in visible) {
            val p = shown(body) ?: continue
            val draft = drag?.takeIf { it.body?.id == body.id }
            val settings = draft?.settings ?: body.settings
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
            if (tool == PreviewTool.Rotate && selected == body.id) {
                val radius = (hypot(w, h) / 2 + 12.dp.toPx()).coerceAtLeast(28.dp.toPx())
                val angle = Math.toRadians(p.angle)
                val knob = centre + Offset(cos(angle).toFloat(), sin(angle).toFloat()) * radius
                drawCircle(Color.Black.copy(alpha = 0.5f), radius, centre, style = Stroke(3.dp.toPx()))
                drawCircle(Color.White, radius, centre, style = Stroke(1.dp.toPx()))
                drawCircle(Color.Black, 6.dp.toPx(), knob)
                drawCircle(Color.White, 5.dp.toPx(), knob)
            }
            if(tool==PreviewTool.Anchor && selected==body.id && body.settings.behavior==BodyBehavior.Driven) rotate(p.angle.toFloat(),centre) {
                val local=settings.followAnchor(body.mesh)
                val handle=centre+Offset(local.x.toFloat()*scale,local.y.toFloat()*scale)
                drawLine(Color.Magenta,centre,handle,2f);drawCircle(Color.Magenta,5f,handle)
            }
            if ((Overlay.Velocity in overlays || draft != null && tool == PreviewTool.Launch) && !body.fixed) {
                val last = previous?.get(body.id)?.takeIf { draft == null }
                val angle = Math.toRadians(settings.direction)
                val vx = if (last == null) settings.speed * setup.world.pixelsPerMetre * cos(angle) else (p.x-last.x)*fps
                val vy = if (last == null) settings.speed * setup.world.pixelsPerMetre * sin(angle) else (p.y-last.y)*fps
                drawLine(Color.Cyan, centre, centre + Offset((vx*0.25*scale).toFloat(), (vy*0.25*scale).toFloat()), 2f)
            }
        }
        for (guide in drag?.guides.orEmpty()) {
            val at = guide.at.toDouble()
            val axis = if (guide.vertical) view.x(at).toFloat() else view.y(at).toFloat()
            val start = if (guide.vertical) Offset(axis, 0f) else Offset(0f, axis)
            val stop = if (guide.vertical) Offset(axis, size.height) else Offset(size.width, axis)
            drawLine(Color(0xffff3b30), start, stop, if (guide.wide) 3.dp.toPx() else 1.5.dp.toPx())
        }
    }
}

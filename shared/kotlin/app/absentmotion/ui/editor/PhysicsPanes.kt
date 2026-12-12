package app.absentmotion.ui.editor

import androidx.compose.foundation.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import app.absentmotion.ui.camera.CameraIcons
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.Alignment
import app.absentmotion.physics.PhysicsProperty
import app.absentmotion.ui.theme.Am
import app.absentmotion.R

internal enum class PhysicsPane(val label:Int) { Bodies(R.string.physics_bodies),Properties(R.string.physics_properties),World(R.string.physics_world) }

@Composable
private fun PhysicsTabStrip(count: Int, content: @Composable RowScope.(Boolean) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().background(Am.Field, RoundedCornerShape(8.dp)).padding(3.dp)) {
        val showIcons = maxWidth / count >= 116.dp
        Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(2.dp)) { content(showIcons) }
    }
}

@Composable
private fun RowScope.PhysicsTab(tag: String, label: String, glyph: ImageVector?, active: Boolean, select: () -> Unit) {
    val ink = if (active) Am.OnAccent else Am.OnDark
    Row(
        Modifier.weight(1f).testTag(tag).clip(RoundedCornerShape(6.dp))
            .background(if (active) Am.Accent else Am.Field)
            .selectable(active, role = Role.Tab, onClick = select)
            .heightIn(min = if (app.absentmotion.ui.adaptive.deskLayout) 38.dp else 48.dp).padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (glyph != null) Image(glyph, null, Modifier.size(18.dp), colorFilter = ColorFilter.tint(ink))
        Text(label, color = ink, style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun PhysicsPreviewTabs(mesh: Boolean, change: (Boolean) -> Unit) {
    PhysicsTabStrip(2) { showIcons ->
        PhysicsTab("physics-preview-standard", stringResource(R.string.voice_preview),
            if (showIcons) ChromeIcons.ShapeTab else null, !mesh) { change(false) }
        PhysicsTab("physics-preview-mesh", stringResource(R.string.physics_mesh),
            if (showIcons) CameraIcons.Grid else null, mesh) { change(true) }
    }
}

@Composable
internal fun PhysicsPanes(modifier:Modifier, pane:PhysicsPane, select:(PhysicsPane)->Unit,
    preview:@Composable (Modifier)->Unit, bodies:@Composable (Modifier)->Unit, inspect:@Composable (Modifier,Boolean)->Unit,
    actions:@Composable (Boolean)->Unit={}, previewMode:@Composable ()->Unit={}, selection:String?=null) {
    BoxWithConstraints(modifier) {
        val wide=maxWidth>=920.dp && maxHeight>=460.dp
        val side=wide || maxWidth>=540.dp && maxWidth>maxHeight*1.35f
        val panel:@Composable (Modifier)->Unit={ m->
            Column(m.clip(RoundedCornerShape(8.dp)).background(Am.PanelInset)) {
                val tabs = PhysicsPane.entries.filter { !wide || it != PhysicsPane.Bodies }
                PhysicsTabStrip(tabs.size) { showIcons ->
                    for (p in tabs) {
                        val current = if (wide && pane == PhysicsPane.Bodies) p == PhysicsPane.Properties else p == pane
                        val icon = when (p) {
                            PhysicsPane.Bodies -> DrawingIcons.Layers
                            PhysicsPane.Properties -> DrawingIcons.Tune
                            PhysicsPane.World -> PhysicsIcons.World
                        }
                        PhysicsTab("physics-tab-" + p.name, stringResource(p.label), if (showIcons) icon else null, current) { select(p) }
                    }
                }
                if(!wide && pane==PhysicsPane.Bodies) {
                    bodies(Modifier.fillMaxWidth().weight(1f))
                    if(selection!=null) PhysicsAction(onClick={select(PhysicsPane.Properties)},modifier=Modifier.fillMaxWidth()) {
                        selection+" · "+stringResource(R.string.physics_properties)+" ›"
                    }
                } else inspect(Modifier.fillMaxSize(),pane==PhysicsPane.World)
            }
        }
        val panels:@Composable (Modifier)->Unit={ m->
            if(side) Row(m,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                preview(Modifier.weight(if(wide) 1.75f else 1.3f).fillMaxHeight())
                if(wide) Column(Modifier.weight(1f).fillMaxHeight().background(Am.PanelInset).padding(6.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.physics_bodies),style=MaterialTheme.typography.titleMedium)
                    bodies(Modifier.fillMaxWidth().weight(1f))
                    previewMode()
                    actions(true)
                }
                panel(Modifier.weight(1f).fillMaxHeight())
            } else Column(m) {
                preview(Modifier.fillMaxWidth().weight(1.15f))
                panel(Modifier.fillMaxWidth().weight(1f))
            }
        }
        Column(Modifier.fillMaxSize()) {
            panels(Modifier.fillMaxWidth().weight(1f))
            if(!wide) actions(false)
        }
    }
}

@Composable
internal fun PhysicsFlag(label:String,checked:Boolean,enabled:Boolean=true,change:(Boolean)->Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min=if(app.absentmotion.platform.PlatformFeatures.desktop) 30.dp else 48.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Text(label,Modifier.weight(1f))
        app.absentmotion.ui.editor.panels.ThinSwitch(checked,modifier=Modifier.semantics { contentDescription=label },enabled=enabled,onChange=change)
    }
}

@Composable
internal fun PhysicsVector(direction:Double, magnitude:Double,unit:String) {
    val colour=Am.Accent
    Row(verticalAlignment=Alignment.CenterVertically) {
        Canvas(Modifier.size(48.dp).padding(4.dp)) {
            val len=size.minDimension*0.42f
            val rad=Math.toRadians(direction)
            val v=Offset(kotlin.math.cos(rad).toFloat(),kotlin.math.sin(rad).toFloat())
            drawCircle(colour.copy(alpha=0.3f),len,center,style=Stroke(1.dp.toPx()))
            if(magnitude!=0.0) { drawLine(colour,center,center+v*len,2.dp.toPx());drawCircle(colour,3.dp.toPx(),center+v*len) }
        }
        Text("$magnitude $unit · $direction°")
    }
}

@Composable
internal fun PhysicsInspectorValue(prop:PhysicsProperty,value:Double,enabled:Boolean,commit:(Double)->Unit) {
    val unit=when(prop) {
        PhysicsProperty.Gravity->"m/s²";PhysicsProperty.Direction->"°";PhysicsProperty.Density->"kg/m²"
        PhysicsProperty.LinearDrag,PhysicsProperty.AngularDrag->"s⁻¹";PhysicsProperty.BodyGravity->"×";else->""
    }
    PhysicsNumberEdit(stringResource(prop.label())+" "+unit,value,prop.low..prop.high,enabled,commit=commit)
}

@Composable
internal fun PhysicsNumberEdit(label:String,value:Double,range:ClosedFloatingPointRange<Double>,enabled:Boolean,whole:Boolean=false,commit:(Double)->Unit) {
    var typed by remember(label,value) { mutableStateOf(value.toString()) }
    val next=typed.toDoubleOrNull()?.takeIf { it.isFinite() && it in range && (!whole || it==it.toInt().toDouble()) }
    Row(verticalAlignment=Alignment.CenterVertically) {
        PhysicsField(typed,{typed=it},Modifier.weight(1f),enabled=enabled,singleLine=true,isError=next==null,
            label={Text(label)})
        if(typed!=value.toString()) PhysicsAction(enabled=enabled && next!=null,onClick={next?.let(commit)}) { stringResource(R.string.physics_set_base)}
    }
}

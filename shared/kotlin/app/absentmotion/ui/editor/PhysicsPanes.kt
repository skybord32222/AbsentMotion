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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.Alignment
import app.absentmotion.physics.PhysicsProperty
import app.absentmotion.ui.theme.Am
import app.absentmotion.R

internal enum class PhysicsPane(val label:Int) { Bodies(R.string.physics_bodies),Properties(R.string.physics_properties),World(R.string.physics_world) }

@Composable
internal fun PhysicsPanes(modifier:Modifier, pane:PhysicsPane, select:(PhysicsPane)->Unit,
    preview:@Composable (Modifier)->Unit, bodies:@Composable (Modifier)->Unit, inspect:@Composable (Modifier,Boolean)->Unit,
    actions:@Composable (Boolean)->Unit={}, previewMode:@Composable ()->Unit={}, selection:String?=null) {
    BoxWithConstraints(modifier) {
        val wide=maxWidth>=920.dp && maxHeight>=460.dp
        val side=wide || maxWidth>=540.dp && maxWidth>maxHeight*1.35f
        val panel:@Composable (Modifier)->Unit={ m->
            Column(m.clip(RoundedCornerShape(8.dp)).background(Am.PanelInset)) {
                Row(Modifier.fillMaxWidth().background(Am.Field).selectableGroup()) {
                    for(p in PhysicsPane.entries.filter { !wide || it!=PhysicsPane.Bodies }) {
                        val current=if(wide && pane==PhysicsPane.Bodies) p==PhysicsPane.Properties else p==pane
                        Column(Modifier.weight(1f).testTag("physics-tab-"+p.name).selectable(current,role=Role.Tab){select(p)}.heightIn(min=44.dp),
                            horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
                            Text(stringResource(p.label),color=if(current) Am.AccentLit else Am.OnDark)
                            Spacer(Modifier.height(3.dp))
                            Spacer(Modifier.fillMaxWidth(0.65f).height(2.dp).background(if(current) Am.AccentLit else Am.Field))
                        }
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

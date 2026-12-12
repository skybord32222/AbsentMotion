package app.absentmotion.ui.editor

import androidx.compose.foundation.horizontalScroll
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
    preview:@Composable (Modifier)->Unit, bodies:@Composable (Modifier)->Unit, inspect:@Composable (Modifier,Boolean)->Unit) {
    BoxWithConstraints(modifier) {
        val wide=maxWidth>=920.dp
        val side=wide || maxWidth>=540.dp && maxWidth>maxHeight*1.35f
        val panel:@Composable (Modifier)->Unit={ m->
            Column(m) {
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    for(p in PhysicsPane.entries.filter { !wide || it!=PhysicsPane.Bodies })
                        PhysicsChoice(if(wide && pane==PhysicsPane.Bodies) p==PhysicsPane.Properties else p==pane,{select(p)},{ stringResource(p.label)},modifier=Modifier.testTag("physics-tab-"+p.name))
                }
                if(!wide && pane==PhysicsPane.Bodies) bodies(Modifier.fillMaxSize()) else inspect(Modifier.fillMaxSize(),pane==PhysicsPane.World)
            }
        }
        if(side) Row(Modifier.fillMaxSize(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            preview(Modifier.weight(if(wide) 1.5f else 1.3f).fillMaxHeight())
            if(wide) bodies(Modifier.weight(0.85f).fillMaxHeight())
            panel(Modifier.weight(1f).fillMaxHeight())
        } else Column(Modifier.fillMaxSize()) {
            preview(Modifier.fillMaxWidth().weight(1.15f))
            panel(Modifier.fillMaxWidth().weight(1f))
        }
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
    PhysicsNumberEdit(stringResource(prop.label())+" "+unit,value,prop.low..prop.high,enabled,commit)
}

@Composable
internal fun PhysicsNumberEdit(label:String,value:Double,range:ClosedFloatingPointRange<Double>,enabled:Boolean,commit:(Double)->Unit) {
    var typed by remember(label,value) { mutableStateOf(value.toString()) }
    val next=typed.toDoubleOrNull()?.takeIf { it.isFinite() && it in range }
    Row(verticalAlignment=Alignment.CenterVertically) {
        PhysicsField(typed,{typed=it},Modifier.weight(1f),enabled=enabled,singleLine=true,isError=next==null,
            label={Text(label)})
        if(typed!=value.toString()) PhysicsAction(enabled=enabled && next!=null,onClick={next?.let(commit)}) { stringResource(R.string.physics_set_base)}
    }
}

package app.absentmotion.ui.editor

import androidx.compose.foundation.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalFocusManager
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
import app.absentmotion.physics.*
import app.absentmotion.ui.theme.Am
import app.absentmotion.R

internal enum class PhysicsPane(val label:Int) { Bodies(R.string.physics_bodies),Properties(R.string.physics_properties),World(R.string.physics_world) }

@Composable
private fun Modifier.physicsGroup(): Modifier {
    val colour = Am.Field
    if (!compactPhysics) return clip(RoundedCornerShape(8.dp)).background(colour).padding(3.dp)
    return drawBehind {
        val inset = 5.dp.toPx()
        drawRoundRect(colour, Offset(0f, inset), Size(size.width, (size.height - 2 * inset).coerceAtLeast(0f)), CornerRadius(8.dp.toPx()))
    }.padding(horizontal = 3.dp)
}

@Composable
private fun Modifier.physicsCell(active: Boolean, tab: Boolean, enabled: Boolean = true, choose: () -> Unit): Modifier {
    val target = Modifier.selectable(active, enabled = enabled, role = if (tab) Role.Tab else Role.RadioButton, onClick = choose)
    val face = Modifier.clip(RoundedCornerShape(6.dp)).background(if (active) Am.Accent else Am.Field)
    return if (compactPhysics) then(target).heightIn(min = 48.dp).padding(vertical = 8.dp).then(face)
    else then(face).then(target)
        .heightIn(min = if (tab) 38.dp else 34.dp)
}

@Composable
internal fun PhysicsTabStrip(count: Int, content: @Composable RowScope.(Boolean) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().physicsGroup()) {
        val showIcons = maxWidth / count >= 116.dp
        Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(2.dp)) { content(showIcons) }
    }
}

@Composable
internal fun RowScope.PhysicsTab(tag: String, label: String, glyph: ImageVector?, active: Boolean, select: () -> Unit) {
    val ink = if (active) Am.OnAccent else Am.OnDark
    Row(
        Modifier.weight(1f).testTag(tag).physicsCell(active, tab = true, choose = select).padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (glyph != null) Image(glyph, null, Modifier.size(if (compactPhysics) 16.dp else 18.dp), colorFilter = ColorFilter.tint(ink))
        Text(label, color = ink, style = if (compactPhysics) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun <T> PhysicsSegments(
    tag: String, options: List<T>, selected: T, enabled: Boolean,
    label: @Composable (T) -> String, choose: (T) -> Unit,
) {
    if (options.isEmpty()) return
    val group = Modifier.fillMaxWidth().physicsGroup().selectableGroup().alpha(if (enabled) 1f else DimAlpha)
    val cell: @Composable (T, Modifier) -> Unit = { item, modifier ->
        val active = item == selected
        Box(modifier.testTag("physics-$tag-$item").physicsCell(active, tab = false, enabled = enabled) { choose(item) }
            .padding(horizontal = 4.dp, vertical = if (compactPhysics) 0.dp else 4.dp), contentAlignment = Alignment.Center) {
            Text(label(item), color = if (active) Am.OnAccent else Am.OnDark,
                style = if (compactPhysics) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
    }
    if (options.size > 6) {
        val scroll = rememberLazyListState()
        LaunchedEffect(selected, options) {
            val index = options.indexOf(selected)
            if (index >= 0 && scroll.layoutInfo.visibleItemsInfo.none { it.index == index }) scroll.scrollToItem(index)
        }
        LazyRow(group, state = scroll, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            items(options.size) { cell(options[it], Modifier.widthIn(min = 72.dp, max = 196.dp)) }
        }
    } else BoxWithConstraints(group) {
        val perRow = when {
            options.all { it is Int } -> options.size
            options.size <= 3 -> options.size
            options.size == 4 || maxWidth < 264.dp -> 2
            else -> 3
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            for (line in options.chunked(perRow)) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                for (item in line) cell(item, Modifier.weight(1f))
            }
        }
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
        val mobile = compactPhysics && !wide
        var expanded by remember { mutableStateOf(false) }
        val focus = LocalFocusManager.current
        val panel:@Composable (Modifier)->Unit={ m->
            Column(m.clip(RoundedCornerShape(8.dp)).background(Am.PanelInset)) {
                val tabs = PhysicsPane.entries.filter { !wide || it != PhysicsPane.Bodies }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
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
                    }
                    if (mobile) {
                        val label = stringResource(if (expanded) R.string.physics_collapse_panel else R.string.physics_expand_panel)
                        BarButton(ChromeIcons.ChevronDown, label, Modifier.size(48.dp).testTag("physics-panel-toggle")
                            .rotate(if (expanded) 0f else 180f).semantics { role = Role.Button }) {
                            focus.clearFocus()
                            expanded = !expanded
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
            if (mobile) Box(m) {
                val typing = WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current) > 0
                val full = expanded || (!side && typing)
                if (!full) preview(if (side) Modifier.fillMaxHeight().fillMaxWidth(1.3f / 2.3f).padding(end = 4.dp)
                    else Modifier.fillMaxWidth().fillMaxHeight(1.15f / 2.15f))
                panel(when {
                    full -> Modifier.fillMaxSize()
                    side -> Modifier.align(Alignment.CenterEnd).fillMaxHeight().fillMaxWidth(1f / 2.3f).padding(start = 4.dp)
                    else -> Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(1f / 2.15f)
                })
            } else if(side) Row(m,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                preview(Modifier.weight(if(wide) 1.75f else 1.3f).fillMaxHeight())
                if(wide) Column(Modifier.weight(1f).fillMaxHeight().background(Am.PanelInset).padding(6.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.physics_bodies),style=MaterialTheme.typography.titleMedium)
                    bodies(Modifier.fillMaxWidth().weight(1f))
                    previewMode()
                    actions(true)
                }
                panel(Modifier.weight(1f).fillMaxHeight())
            } else Column(m) {
                val typing = WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current) > 0
                preview(Modifier.fillMaxWidth().then(if (typing) Modifier.height(0.dp) else Modifier.weight(1.15f)))
                panel(Modifier.fillMaxWidth().weight(1f))
            }
        }
        CompositionLocalProvider(LocalPhysicsCompact provides mobile) {
            Column(Modifier.fillMaxSize()) {
                panels(Modifier.fillMaxWidth().weight(1f))
                if(!wide) actions(false)
            }
        }
    }
}

@Composable
internal fun PhysicsFlag(label:String,checked:Boolean,enabled:Boolean=true,modifier:Modifier=Modifier,change:(Boolean)->Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min=if(app.absentmotion.platform.PlatformFeatures.desktop) 30.dp else 48.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Text(label,Modifier.weight(1f))
        app.absentmotion.ui.editor.panels.ThinSwitch(checked,modifier=modifier.semantics { contentDescription=label },enabled=enabled,onChange=change)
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
        PhysicsProperty.LinearDrag,PhysicsProperty.AngularDrag,PhysicsProperty.Tension,PhysicsProperty.FluidDrag,PhysicsProperty.FluidLift->"s⁻¹"
        PhysicsProperty.BodyGravity->"×"; PhysicsProperty.Damping->"ζ"; PhysicsProperty.MagneticStrength->"m/s²"
        PhysicsProperty.MagneticRange->"px"; PhysicsProperty.FluidDensity->"kg/m²"; else->""
    }
    val default = if (prop.world) WorldSettings().value(prop) else BodySettings().value(prop)
    PhysicsNumberEdit(stringResource(prop.label())+" "+unit,value,prop.low..prop.high,enabled,default=default,commit=commit)
}

@Composable
internal fun PhysicsNumberEdit(label:String,value:Double,range:ClosedFloatingPointRange<Double>,enabled:Boolean,whole:Boolean=false,default:Double?=null,commit:(Double)->Unit) {
    var typed by remember(label,value) { mutableStateOf(value.toString()) }
    val next=typed.toDoubleOrNull()?.takeIf { it.isFinite() && it in range && (!whole || it==it.toInt().toDouble()) }
    Row(verticalAlignment=Alignment.CenterVertically) {
        PhysicsField(typed,{typed=it},Modifier.weight(1f),enabled=enabled,singleLine=true,isError=next==null,
            label={Text(label)})
        if (typed != value.toString()) {
            PhysicsAction(enabled = enabled && next != null, modifier = Modifier.widthIn(max = 110.dp), onClick = {
                next?.let { typed = it.toString(); commit(it) }
            }) { stringResource(R.string.physics_set_base) }
        } else if (default != null && value != default) {
            BarButton(ChromeIcons.Undo, stringResource(R.string.audiofx_reset), Modifier.size(48.dp), enabled) { commit(default) }
        }
    }
}

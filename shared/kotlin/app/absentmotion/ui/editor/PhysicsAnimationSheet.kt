package app.absentmotion.ui.editor

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.absentmotion.R
import app.absentmotion.library.*
import app.absentmotion.physics.*
import kotlinx.coroutines.*

internal fun PhysicsProperty.label()=when(this) {
    PhysicsProperty.Density->R.string.physics_density;PhysicsProperty.Friction->R.string.physics_friction;PhysicsProperty.Bounce->R.string.motion_bounce
    PhysicsProperty.LinearDrag->R.string.physics_linear_damping;PhysicsProperty.AngularDrag->R.string.physics_angular_damping;PhysicsProperty.BodyGravity->R.string.physics_gravity_scale
    PhysicsProperty.Tension->R.string.physics_tension;PhysicsProperty.Damping->R.string.bone_damping;PhysicsProperty.MagneticStrength->R.string.physics_field_strength
    PhysicsProperty.MagneticRange->R.string.physics_field_radius;PhysicsProperty.FluidDensity->R.string.physics_fluid_density;PhysicsProperty.FluidDrag->R.string.physics_fluid_drag
    PhysicsProperty.FluidLift->R.string.physics_fluid_lift;PhysicsProperty.Fixed->R.string.physics_fixed_rotation;PhysicsProperty.Mode->R.string.physics_collision
    PhysicsProperty.Group->R.string.structure_group;PhysicsProperty.Mask->R.string.physics_collide_with;PhysicsProperty.Gravity->R.string.physics_gravity
    PhysicsProperty.Direction->R.string.track_direction;PhysicsProperty.Response->R.string.physics_response
}


@Composable
internal fun PhysicsAnimationSheet(
    setup:WorkspaceSetup,names:Map<Long,String>,focus:Long?,initial:Int,range:IntRange,store:PhysicsPresetStore,
    configure:(WorkspaceSetup)->Unit,variationOnly:Boolean=false, openWorld: Boolean = focus == null, close:(Int)->Unit,
) {
    val ids=setup.enabled.keys.intersect(names.keys)
    var selection by remember { mutableStateOf(focus?.takeIf { it in ids }?.let(::setOf) ?: emptySet()) }
    var world by remember { mutableStateOf(!variationOnly && openWorld) }
    var property by remember(world) { mutableStateOf(if(world) PhysicsProperty.Gravity else PhysicsProperty.Density) }
    var frameText by remember { mutableStateOf(initial.toString()) }
    val f=frameText.toIntOrNull()?.takeIf { it in range }
    val now=f ?: initial
    val selected=(selection intersect ids)
    val targets=selected.filterTo(sortedSetOf()) { id->bodyApplicable(property,setup.properties[id] ?: BodySettings(),setup.enabled[id]==true) }
    val values=if(world) listOf(setup.world.at(now.toDouble()).value(property)) else targets.map { id->(setup.properties[id] ?: BodySettings()).at(now.toDouble()).value(property) }
    val common=values.distinct().singleOrNull()
    var valueText by remember(property,now,common,selection) { mutableStateOf(common?.toString().orEmpty()) }
    val numeric=valueText.toDoubleOrNull()?.takeIf(property::valid)
    var curve by remember(property) { mutableStateOf(PhysicsCurve.Linear) }
    var moving by remember(now) { mutableStateOf(now.toString()) }
    var low by remember(property) { mutableStateOf(property.low.toString()) }
    var high by remember(property) { mutableStateOf(property.high.toString()) }
    var ranges by remember { mutableStateOf(emptyMap<PhysicsProperty,Pair<Double,Double>>()) }
    var seed by remember { mutableStateOf("1") }
    var clip by remember { mutableStateOf<BodySettings?>(null) }
    var worldClip by remember { mutableStateOf<WorldSettings?>(null) }
    var name by remember { mutableStateOf("") }
    var notice by remember { mutableIntStateOf(0) }
    var presets by remember { mutableStateOf(emptyList<PhysicsPreset>()) }
    var loading by remember { mutableStateOf(true) }
    val scope=rememberCoroutineScope()
    LaunchedEffect(store) {
        try { presets=withContext(Dispatchers.IO){store.list()} } catch(e:CancellationException){throw e} catch(_:Exception){notice=R.string.physics_failed}
        finally { loading=false }
    }
    fun persist(action:()->Unit) {
        if(loading)return
        loading=true
        scope.launch {
            try { presets=withContext(Dispatchers.IO){action();store.list()} }
            catch(e:CancellationException){throw e} catch(_:Exception){notice=R.string.physics_failed}
            finally { loading=false }
        }
    }
    fun bodyEdit(action:(Long,BodySettings)->BodySettings)=configure(setup.batch(targets,action))
    fun editTracks(action:(PhysicsTracks)->PhysicsTracks) {
        if(world)configure(setup.copy(world=setup.world.copy(keys=action(setup.world.keys))))
        else bodyEdit { _,b->b.copy(keys=action(b.keys)) }
    }
    val tracks=if(world) listOf(setup.world.keys) else targets.map { setup.properties[it]?.keys.orEmpty() }
    val anyKeys=tracks.any { property in it }
    val hasHere=tracks.any { it[property].orEmpty().any { k->k.frame==f } }
    fun paste(body:BodySettings) {
        val sensors=ids.filterTo(hashSetOf()) { (setup.properties[it] ?: BodySettings()).effectiveMode==CollisionMode.Sensor }
        var refs=false
        val changed=setup.batch(selected) { id,_ -> body.cleanRefs(ids,sensors,id).also { if(it!=body)refs=true } }
        if(refs || body.behavior==BodyBehavior.Triggered && body.triggerSensor==null)notice=R.string.physics_preset_refs
        configure(changed)
    }
    fun pasteWorld(w:WorldSettings)=configure(setup.copy(world=w.copy(width=setup.world.width,height=setup.world.height)))
    PhysicsPrompt(onDismissRequest = { close(now) },
        title = { Text(stringResource(if (variationOnly) R.string.physics_randomize else R.string.physics_keys_batch)) },
        confirmButton = { PhysicsAction({ close(now) }, Modifier.testTag("physics-dialog-done"), primary = true) { stringResource(R.string.done) } },
        text = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (!variationOnly) PhysicsTabStrip(2) {
                    PhysicsTab("physics-keys-world", stringResource(R.string.physics_world), null, world) { world = true }
                    PhysicsTab("physics-keys-bodies", stringResource(R.string.physics_bodies), null, !world) { world = false }
                }
                if(!world) {
                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                        PhysicsAction(onClick={selection=ids}) { stringResource(R.string.home_select_all)}
                        PhysicsAction(onClick={selection=emptySet()}) { "∅"}
                        PhysicsAction(onClick={selection=ids.filterTo(hashSetOf()){ setup.enabled[it]==true }}) { stringResource(R.string.physics_static)}
                        for(mode in BodyBehavior.entries) PhysicsAction(onClick={selection=ids.filterTo(hashSetOf()){setup.enabled[it]==false && (setup.properties[it] ?: BodySettings()).behavior==mode}}) { stringResource(behaviorLabel(mode)) }
                        for(group in 0..4) PhysicsAction(onClick={selection=ids.filterTo(hashSetOf()){(setup.properties[it] ?: BodySettings()).group==group}}) { ('A'+group).toString()}
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                        for (id in ids.sorted()) PhysicsCheck(names[id] ?: id.toString(), id in selected, Modifier.testTag("physics-target-$id")) {
                            selection = if (it) selected + id else selected - id
                        }
                    }
                }
                PhysicsSegments("property", PhysicsProperty.entries.filter { it.world == world && (!variationOnly || !it.discrete) },
                    property, true, { stringResource(it.label()) }) { property = it }
                PhysicsField(frameText,{frameText=it},label={Text(stringResource(R.string.layer_tool_frame)+" ${range.first}–${range.last}")},singleLine=true,isError=f==null,modifier=Modifier.testTag("physics-key-frame"))
                if(!variationOnly) {
                if(common==null && values.isNotEmpty()) Text(stringResource(R.string.physics_mixed))
                if(anyKeys) Text("◆ "+tracks.flatMap { it[property].orEmpty() }.map { it.frame }.distinct().sorted().joinToString(", ").take(240))
                PhysicsField(valueText,{valueText=it},label={Text(stringResource(property.label())+" [${property.low}, ${property.high}]")},modifier=Modifier.testTag("physics-key-value"),singleLine=true,isError=valueText.isNotEmpty() && numeric==null)
                if (property == PhysicsProperty.Mode) {
                    val modes = mutableListOf<String>()
                    for (mode in CollisionMode.entries) modes += mode.ordinal.toString() + ": " + stringResource(mode.label())
                    Text(modes.joinToString(" · "))
                }
                if(property==PhysicsProperty.Group) Text("0=A · 1=B · 2=C · 3=D · 4=E")
                if (!property.discrete) PhysicsSegments("curve", PhysicsCurve.entries, curve, true, { stringResource(when (it) {
                    PhysicsCurve.Linear -> R.string.easing_linear
                    PhysicsCurve.Smooth -> R.string.smooth_clip
                    PhysicsCurve.Hold -> R.string.audio_param_hold
                }) }) { curve = it }
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    val ready=f!=null && (world || targets.isNotEmpty())
                    PhysicsAction(enabled=ready && numeric!=null,onClick={
                        val v=numeric ?: return@PhysicsAction
                        if(world)configure(setup.copy(world=setup.world.set(property,v))) else bodyEdit { _,b->b.set(property,v) }
                    }) { stringResource(R.string.physics_set_base)}
                    PhysicsAction(enabled=ready && numeric!=null,onClick={editTracks { it.putKey(property,PhysicsKey(now,numeric!!,curve)) }},modifier=Modifier.testTag("physics-add-key")) { stringResource(R.string.a11y_add_keyframe)}
                    PhysicsAction(enabled=ready && hasHere,onClick={editTracks { it.deleteKey(property,now) }}) { stringResource(R.string.delete)}
                    PhysicsAction(enabled=ready,onClick={
                        if(world)configure(setup.copy(world=setup.world.set(property,WorldSettings().value(property)).copy(keys=setup.world.keys.resetKeys(property))))
                        else bodyEdit { _,b->b.set(property,BodySettings().value(property)).copy(keys=b.keys.resetKeys(property)) }
                    }) { stringResource(R.string.audiofx_reset)}
                }
                if(hasHere) {
                    val destination=moving.toIntOrNull()?.takeIf { it in range }
                    PhysicsField(moving,{moving=it},label={Text(stringResource(R.string.physics_move_key))},singleLine=true)
                    PhysicsAction(enabled=destination!=null && destination!=now && tracks.none { it[property].orEmpty().any { k->k.frame==destination } },onClick={editTracks { it.moveKey(property,now,destination!!) };frameText=destination.toString()}) { stringResource(R.string.physics_move_key)}
                }
                }
                if(!world && !property.discrete) {
                    Row {
                        PhysicsField(low,{low=it},label={Text(stringResource(R.string.physics_min))},modifier=Modifier.weight(1f).testTag("physics-random-low"),singleLine=true)
                        PhysicsField(high,{high=it},label={Text(stringResource(R.string.physics_max))},modifier=Modifier.weight(1f).testTag("physics-random-high"),singleLine=true)
                    }
                    PhysicsField(seed,{seed=it},label={Text(stringResource(R.string.physics_seed))},singleLine=true)
                    val min=low.toDoubleOrNull();val max=high.toDoubleOrNull();val n=seed.toLongOrNull()
                    val valid=min!=null && max!=null && property.valid(min) && property.valid(max) && min<=max
                    PhysicsAction(enabled=valid && targets.isNotEmpty(),onClick={ranges=ranges+(property to (min!! to max!!))}) { "+ "+stringResource(property.label())}
                    for((queued,bounds) in ranges.entries.sortedBy { it.key.ordinal }) PhysicsAction(onClick={ranges=ranges-queued}) { "− "+stringResource(queued.label())+": "+bounds.first+" … "+bounds.second
                    }
                    PhysicsAction(modifier=Modifier.testTag("physics-random-apply"),enabled=selected.isNotEmpty() && f!=null && n!=null && (ranges.isNotEmpty() || valid && targets.isNotEmpty()),
                        onClick={val chosen=ranges.ifEmpty { mapOf(property to (min!! to max!!)) };configure(setup.varyMany(selected,chosen,n!!,now))}) { stringResource(R.string.preset_shuffle)}
                }
                if(!variationOnly) {
                Text(stringResource(R.string.presets),style=MaterialTheme.typography.titleMedium)
                FlowRow {
                    PhysicsAction(enabled=world || selected.size==1,onClick={if(world)worldClip=setup.world else clip=setup.properties[selected.single()] ?: BodySettings()}) { stringResource(R.string.desk_export_copy)}
                    PhysicsAction(enabled=if(world) worldClip!=null else clip!=null && selected.isNotEmpty(),onClick={if(world)pasteWorld(worldClip!!) else paste(clip!!)}) { stringResource(R.string.downloader_paste)}
                }
                PhysicsField(name,{name=it.take(80)},label={Text(stringResource(R.string.desk_name))},singleLine=true)
                PhysicsAction(enabled=!loading && name.isNotBlank() && (world || selected.size==1),onClick={
                    val source=if(world) null else setup.properties[selected.single()] ?: BodySettings()
                    if(source!=null && source.cleanRefs(emptySet())!=source)notice=R.string.physics_preset_refs
                    val preset=if(world) PhysicsPreset(name.trim(),world=setup.world) else PhysicsPreset(name.trim(),body=source)
                    persist {store.save(preset)}
                }) { stringResource(R.string.tools_save)}
                for(p in presets.filter { (it.world!=null)==world }) Row(Modifier.fillMaxWidth()) {
                    PhysicsAction(modifier=Modifier.weight(1f),enabled=world || selected.isNotEmpty(),onClick={if(world)pasteWorld(p.world!!) else paste(p.body!!)}) { p.name}
                    PhysicsAction(enabled=!loading,onClick={persist {store.delete(p)}}) { stringResource(R.string.delete)}
                }
                }
                if(notice!=0)Text(stringResource(notice))
            }
        })
}

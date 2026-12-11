package app.absentmotion.ui.editor

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import app.absentmotion.R
import app.absentmotion.library.*
import app.absentmotion.physics.*
import app.absentmotion.platform.sheetDialogProperties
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
    configure:(WorkspaceSetup)->Unit,variationOnly:Boolean=false,close:(Int)->Unit,
) {
    val ids=setup.enabled.keys.intersect(names.keys)
    var selection by remember { mutableStateOf(focus?.takeIf { it in ids }?.let(::setOf) ?: emptySet()) }
    var world by remember { mutableStateOf(!variationOnly && selection.isEmpty()) }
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
    Dialog(onDismissRequest={close(now)},properties=sheetDialogProperties()) {
        Surface(Modifier.fillMaxSize()) { Column(Modifier.systemBarsPadding().padding(12.dp)) {
            Text(stringResource(if(variationOnly) R.string.physics_randomize else R.string.physics_keys_batch),style=MaterialTheme.typography.titleLarge)
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                if(!variationOnly) Row {
                    FilterChip(world,{world=true},{Text(stringResource(R.string.physics_world))})
                    FilterChip(!world,{world=false},{Text(stringResource(R.string.physics_tool))})
                }
                if(!world) {
                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                        TextButton(onClick={selection=ids}){Text(stringResource(R.string.home_select_all))}
                        TextButton(onClick={selection=emptySet()}){Text("∅")}
                        TextButton(onClick={selection=ids.filterTo(hashSetOf()){ setup.enabled[it]==true }}){Text(stringResource(R.string.physics_static))}
                        for(mode in BodyBehavior.entries) TextButton(onClick={selection=ids.filterTo(hashSetOf()){setup.enabled[it]==false && (setup.properties[it] ?: BodySettings()).behavior==mode}}){Text(mode.name)}
                        for(group in 0..4) TextButton(onClick={selection=ids.filterTo(hashSetOf()){(setup.properties[it] ?: BodySettings()).group==group}}){Text(('A'+group).toString())}
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                        for(id in ids.sorted()) FilterChip(id in selected,{selection=if(id in selected) selected-id else selected+id},{Text(names[id] ?: id.toString())})
                    }
                }
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    for(p in PhysicsProperty.entries.filter { it.world==world && (!variationOnly || !it.discrete) }) FilterChip(p==property,{property=p},{Text(stringResource(p.label()))})
                }
                OutlinedTextField(frameText,{frameText=it},label={Text(stringResource(R.string.layer_tool_frame)+" ${range.first}–${range.last}")},singleLine=true,isError=f==null,modifier=Modifier.testTag("physics-key-frame"))
                if(!variationOnly) {
                if(common==null && values.isNotEmpty()) Text(stringResource(R.string.physics_mixed))
                if(anyKeys) Text("◆ "+tracks.flatMap { it[property].orEmpty() }.map { it.frame }.distinct().sorted().joinToString(", ").take(240))
                OutlinedTextField(valueText,{valueText=it},label={Text(stringResource(property.label())+" [${property.low}, ${property.high}]")},modifier=Modifier.testTag("physics-key-value"),singleLine=true,isError=valueText.isNotEmpty() && numeric==null)
                if(property==PhysicsProperty.Mode) Text(CollisionMode.entries.mapIndexed { i,c -> "$i: ${c.name}" }.joinToString(" · "))
                if(property==PhysicsProperty.Group) Text("0=A · 1=B · 2=C · 3=D · 4=E")
                if(!property.discrete) Row {
                    for((c,label) in listOf(PhysicsCurve.Linear to R.string.easing_linear,PhysicsCurve.Smooth to R.string.smooth_clip,PhysicsCurve.Hold to R.string.audio_param_hold))
                        FilterChip(c==curve,{curve=c},{Text(stringResource(label))})
                }
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    val ready=f!=null && (world || targets.isNotEmpty())
                    TextButton(enabled=ready && numeric!=null,onClick={
                        val v=numeric ?: return@TextButton
                        if(world)configure(setup.copy(world=setup.world.set(property,v))) else bodyEdit { _,b->b.set(property,v) }
                    }) {Text(stringResource(R.string.physics_set_base))}
                    TextButton(enabled=ready && numeric!=null,onClick={editTracks { it.putKey(property,PhysicsKey(now,numeric!!,curve)) }},modifier=Modifier.testTag("physics-add-key")){Text(stringResource(R.string.a11y_add_keyframe))}
                    TextButton(enabled=ready && hasHere,onClick={editTracks { it.deleteKey(property,now) }}){Text(stringResource(R.string.delete))}
                    TextButton(enabled=ready,onClick={
                        if(world)configure(setup.copy(world=setup.world.set(property,WorldSettings().value(property)).copy(keys=setup.world.keys.resetKeys(property))))
                        else bodyEdit { _,b->b.set(property,BodySettings().value(property)).copy(keys=b.keys.resetKeys(property)) }
                    }){Text(stringResource(R.string.audiofx_reset))}
                }
                if(hasHere) {
                    val destination=moving.toIntOrNull()?.takeIf { it in range }
                    OutlinedTextField(moving,{moving=it},label={Text(stringResource(R.string.physics_move_key))},singleLine=true)
                    TextButton(enabled=destination!=null && destination!=now && tracks.none { it[property].orEmpty().any { k->k.frame==destination } },onClick={editTracks { it.moveKey(property,now,destination!!) };frameText=destination.toString()}){Text(stringResource(R.string.physics_move_key))}
                }
                }
                if(!world && !property.discrete) {
                    Row {
                        OutlinedTextField(low,{low=it},label={Text("Min")},modifier=Modifier.weight(1f).testTag("physics-random-low"),singleLine=true)
                        OutlinedTextField(high,{high=it},label={Text("Max")},modifier=Modifier.weight(1f).testTag("physics-random-high"),singleLine=true)
                    }
                    OutlinedTextField(seed,{seed=it},label={Text(stringResource(R.string.physics_seed))},singleLine=true)
                    val min=low.toDoubleOrNull();val max=high.toDoubleOrNull();val n=seed.toLongOrNull()
                    val valid=min!=null && max!=null && property.valid(min) && property.valid(max) && min<=max
                    TextButton(enabled=valid && targets.isNotEmpty(),onClick={ranges=ranges+(property to (min!! to max!!))}){Text("+ "+stringResource(property.label()))}
                    for((queued,bounds) in ranges.entries.sortedBy { it.key.ordinal }) TextButton(onClick={ranges=ranges-queued}) {
                        Text("− "+stringResource(queued.label())+": "+bounds.first+" … "+bounds.second)
                    }
                    TextButton(modifier=Modifier.testTag("physics-random-apply"),enabled=selected.isNotEmpty() && f!=null && n!=null && (ranges.isNotEmpty() || valid && targets.isNotEmpty()),
                        onClick={val chosen=ranges.ifEmpty { mapOf(property to (min!! to max!!)) };configure(setup.varyMany(selected,chosen,n!!,now))}){Text(stringResource(R.string.preset_shuffle))}
                }
                if(!variationOnly) {
                Text(stringResource(R.string.presets),style=MaterialTheme.typography.titleMedium)
                Row {
                    TextButton(enabled=world || selected.size==1,onClick={if(world)worldClip=setup.world else clip=setup.properties[selected.single()] ?: BodySettings()}){Text(stringResource(R.string.desk_export_copy))}
                    TextButton(enabled=if(world) worldClip!=null else clip!=null && selected.isNotEmpty(),onClick={if(world)pasteWorld(worldClip!!) else paste(clip!!)}){Text(stringResource(R.string.downloader_paste))}
                }
                OutlinedTextField(name,{name=it.take(80)},label={Text(stringResource(R.string.desk_name))},singleLine=true)
                TextButton(enabled=!loading && name.isNotBlank() && (world || selected.size==1),onClick={
                    val source=if(world) null else setup.properties[selected.single()] ?: BodySettings()
                    if(source!=null && source.cleanRefs(emptySet())!=source)notice=R.string.physics_preset_refs
                    val preset=if(world) PhysicsPreset(name.trim(),world=setup.world) else PhysicsPreset(name.trim(),body=source)
                    persist {store.save(preset)}
                }){Text(stringResource(R.string.tools_save))}
                for(p in presets.filter { (it.world!=null)==world }) Row {
                    TextButton(enabled=world || selected.isNotEmpty(),onClick={if(world)pasteWorld(p.world!!) else paste(p.body!!)}){Text(p.name)}
                    TextButton(enabled=!loading,onClick={persist {store.delete(p)}}){Text(stringResource(R.string.delete))}
                }
                }
                if(notice!=0)Text(stringResource(notice))
            }
            TextButton(onClick={close(now)}){Text(stringResource(R.string.apply))}
        } }
    }
}

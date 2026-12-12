package app.absentmotion.ui.editor

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.focusable
import androidx.compose.ui.input.key.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import app.absentmotion.ui.theme.Am
import app.absentmotion.R
import app.absentmotion.editor.*
import app.absentmotion.model.shownName
import app.absentmotion.model.parseSvgPath
import app.absentmotion.model.withHoles
import app.absentmotion.physics.*
import app.absentmotion.platform.sheetDialogProperties
import kotlinx.coroutines.*

private fun geometryLabel(mode:ColliderMode)=when(mode) { ColliderMode.Bounds -> R.string.physics_bounds; ColliderMode.Hull -> R.string.physics_hull; ColliderMode.Detailed -> R.string.physics_detailed }
internal fun physicsColliderLabel(active:PhysicsBody?,frame:Int,geometryReady:Boolean,available:Boolean):Int {
        return when {
            !geometryReady -> R.string.about_loading
            !available -> R.string.physics_unavailable
            active==null || active.settings.at(frame.toDouble()).effectiveMode==CollisionMode.Disabled -> R.string.audio_choice_off
            active.mesh?.fallback==true -> R.string.physics_shape_fallback
            active.shape==PhysicsShape.Box -> R.string.shape_name_rectangle
            active.shape==PhysicsShape.Circle -> R.string.shape_name_circle
            else -> geometryLabel(active.settings.geometry)
        }
    }

@Composable
internal fun PhysicsWorkspace(state: EditorState, close: () -> Unit) {
    val openCopy = LocalOpenPhysicsCopy.current
    var toCopy by remember { mutableStateOf(true) }
    val scene = remember { state.scene }
    val saved = remember(scene) { scene.physicsRecord() }
    var saveSettings by remember { mutableStateOf(saved.record != null || !saved.warning) }
    var exitSheet by remember { mutableStateOf(false) }
    var dirty by remember { mutableStateOf(false) }
    val guard = remember { PhysicsApplyGuard(scene) }
    val inputGate = remember { PhysicsSessionGate() }
    var applyJob by remember { mutableStateOf<Job?>(null) }
    fun dismiss() { inputGate.dismiss(); guard.dismiss(); applyJob?.cancel(); close() }
    val first = remember { (saved.record?.first ?: state.frame).coerceIn(0, scene.lastFrame) }
    val last = scene.lastFrame
    var outputSheet by remember { mutableStateOf(false) }
    var from by remember { mutableIntStateOf((saved.record?.outputFirst ?: first).coerceIn(first,last)) }
    var until by remember { mutableIntStateOf((saved.record?.last ?: last).coerceIn(first,last)) }
    var optimise by remember { mutableStateOf(saved.record?.optimise ?: true) }
    var blur by remember { mutableStateOf(saved.record?.blur ?: false) }
    var positionError by remember { mutableDoubleStateOf(saved.record?.positionError ?: 0.5) }
    var angleError by remember { mutableDoubleStateOf(saved.record?.angleError ?: 0.1) }
    val layers = remember(scene) { scene.layers }
    var history by remember { mutableStateOf(PhysicsHistory(PhysicsDraft(
        saved.record?.setup ?: WorkspaceSetup(WorldSettings(width = scene.width.toDouble(), height = scene.height.toDouble())),
        saved.record?.inputs.orEmpty()))) }
    val draft = history.current
    val setup = draft.setup
    val input = remember(scene, draft.inputs, first) { physicsSimulationSource(scene, draft.inputs, first) }
    val geometryOptions = setup.properties.mapValues { it.value.geometry to it.value.precision }
    var available by remember(input, geometryOptions, first, last) { mutableStateOf(emptyMap<Long,PhysicsBody>()) }
    var geometryReady by remember(input, geometryOptions, first, last) { mutableStateOf(false) }
    LaunchedEffect(input, geometryOptions, first, last) {
        available = withContext(Dispatchers.Default) {
            buildMap {
                for (layer in input.layers) {
                    currentCoroutineContext().ensureActive()
                    val live = scene.layer(layer.id)
                    if (live == null || live.kind != layer.kind || live.node["parent"] != layer.node["parent"] || live.startTime != layer.startTime || live.endTime != layer.endTime) continue
                    val option = geometryOptions[layer.id]
                    val native = if (layer.kind=="text" && option?.first!=ColliderMode.Bounds && layer.node.child("content")==live.node.child("content") &&
                        listOf("font","size","wrapWidth","align").all { layer.node[it]==live.node[it] }) {
                        val at=input.frameTime(maxOf(first,input.firstShownFrame(layer.startTime)))
                        try { state.engine.layerOutline(layer.id,at)?.takeIf { it.length <= 200_000 }?.let { parseSvgPath(it).withHoles() } }
                        catch(e: CancellationException) { throw e } catch (_: Exception) { null }
                    } else null
                    try {
                        physicsBody(input,layer,first,last,false,BodySettings(geometry=option?.first ?: ColliderMode.Detailed,precision=option?.second ?: 2),native)?.let { put(layer.id,it) }
                    } catch (e: CancellationException) { throw e } catch (_: IllegalArgumentException) { }
                }
            }
        }
        geometryReady = true
    }
    val selected = setup.enabled
    val dead = setup.dead
    val bodySettings = setup.properties
    val world = setup.world
    var focus by remember { mutableStateOf<Long?>(null) }
    var tool by remember { mutableStateOf(PreviewTool.Pick) }
    var overlays by remember { mutableStateOf(setOf(Overlay.Outline, Overlay.World, Overlay.Grid)) }
    var zoom by remember { mutableDoubleStateOf(1.0) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var loop by remember { mutableStateOf(false) }
    var poseSheet by remember { mutableStateOf<Long?>(null) }
    var pane by remember { mutableStateOf(PhysicsPane.Bodies) }
    var randomize by remember { mutableStateOf(false) }
    val previewFocus = remember { FocusRequester() }
    var showTools by remember { mutableStateOf(app.absentmotion.platform.PlatformFeatures.desktop) }
    var animationSheet by remember { mutableStateOf(false) }
    var worldSheet by remember { mutableStateOf(false) }
    var bodySheet by remember { mutableStateOf<Long?>(null) }
    var frame by remember { mutableIntStateOf(first) }
    var playing by remember { mutableStateOf(false) }
    var baking by remember { mutableStateOf(false) }
    var limited by remember { mutableStateOf(false) }
    var triggerProblem by remember { mutableStateOf<PhysicsTriggerProblem?>(null) }
    var failed by remember { mutableStateOf(false) }
    fun configure(next: WorkspaceSetup) = inputGate.edit {
        if (setup.poses !== next.poses && next.poses.any { (id, placement) ->
            available[id]?.placed(placement)?.let { !validPhysicsPose(it.x, false) || !validPhysicsPose(it.y, false) || !validPhysicsPose(it.angle, true) } == true
        }) return@edit
        playing = false
        val additions = next.enabled.keys.flatMap { id -> scene.chain(scene.layer(id)) }.distinctBy { it.id }.filter { it.id !in draft.inputs }
            .associate { it.id to capturePhysicsInput(it) }
        dirty = true
        history = history.edit(PhysicsDraft(next, draft.inputs + additions))
    }
    val scope = rememberCoroutineScope()
    val bodies = remember(selected, bodySettings, setup.poses, available) { selected.mapNotNull { (id, fixed) -> available[id]?.copy(fixed = fixed, settings = bodySettings[id] ?: BodySettings())?.placed(setup.poses[id]) } }
    val bodiesById = remember(bodies) { bodies.associateBy { it.id } }
    fun colliderLabel(id:Long)=physicsColliderLabel(bodiesById[id],frame,geometryReady,id in available)
    var cache by remember(bodies, world) { mutableStateOf<Pair<Map<Int, Map<Long, PhysicsPose>>, Map<Int, List<PhysicsContact>>>?>(null) }
    val computed = remember(bodies, world) { java.util.concurrent.atomic.AtomicInteger(0) }
    var missingDest by remember(bodies,world) { mutableStateOf(emptySet<Pair<Long,Long>>()) }
    var progress by remember(bodies, world) { mutableFloatStateOf(0f) }
    LaunchedEffect(bodies, world, cache, failed) {
        while (bodies.isNotEmpty() && cache == null && !failed) {
            progress = computed.get().toFloat() / (last.toLong() - first + 1)
            delay(80)
        }
    }
    val stale = state.scene.node !== scene.node
    LaunchedEffect(bodies, world) {
        frame = first
        playing = false
        failed = false
        limited = false
        triggerProblem = null
        if (bodies.isEmpty()) return@LaunchedEffect
        try {
            cache = withContext(Dispatchers.Default) {
                val job = currentCoroutineContext()
                val frames = last.toLong() - first + 1
                val entries = bodies.sumOf { it.last.toLong() - it.first + 1 }
                if (frames + entries > 500_000L) throw PhysicsPreviewLimit()
                val events = mutableMapOf<Int, MutableList<PhysicsContact>>()
                var count=0
                val missing=linkedSetOf<Pair<Long,Long>>()
                val posesByFrame=buildMap<Int, Map<Long, PhysicsPose>> {
                    simulatePhysics(bodies, first, last, scene.fps, world, { e -> if(++count > 500_000) throw PhysicsPreviewLimit(); events.getOrPut(e.frame) { mutableListOf() }.add(e) }, { job.ensureActive() }, { a,b -> missing+=a to b }) { index, poses ->
                        job.ensureActive()
                        put(index, poses)
                        computed.set(index - first + 1)
                    }
                }
                withContext(Dispatchers.Main) { missingDest=missing.toSet() }
                posesByFrame to events.toMap()
            }
        } catch (e: CancellationException) { throw e }
        catch (problem: PhysicsTriggerProblem) { triggerProblem=problem; failed=true }
        catch (_: PhysicsPreviewLimit) { limited = true; failed = true }
        catch (_: Exception) { failed = true }
    }
    LaunchedEffect(playing, loop) {
        while (playing && last > first && (loop || frame < last)) {
            delay((1000L / scene.fps).coerceAtLeast(1))
            frame = previewStep(frame, 1, first..last, loop)
        }
        playing = false
    }
    fun record(target: app.absentmotion.model.Scene) = PhysicsRecord(setup, first, until, draft.inputs,
        draft.inputs.keys.mapNotNull { id -> target.layer(id)?.let { id to physicsInputStamp(it) } }.toMap(), from, optimise, blur, positionError, angleError)
    fun requestExit() {
        if (inputGate.stopBake { applyJob?.cancel() }) return
        if (dirty) exitSheet = true else dismiss()
    }
    suspend fun installInPlace(root:app.absentmotion.model.Scene,path:List<Long>,result:app.absentmotion.model.Scene) {
        val candidate=state.physicsCandidate(root,path,result)
        var staged:app.absentmotion.library.PhysicsInPlace?=null
        try {
            withContext(Dispatchers.IO) {
                state.saver.flush().get()
                check(!state.saver.failing)
                currentCoroutineContext().ensureActive()
                staged=app.absentmotion.library.PhysicsInPlace.prepare(state.store.sceneFile(state.projectId),candidate)
            }
            currentCoroutineContext().ensureActive()
            check(guard.applyIfCurrent(state.scene) { state.installPhysicsCandidate(root,path,candidate,checkNotNull(staged)::install) })
            close()
        } finally { withContext(NonCancellable+Dispatchers.IO) { staged?.discard() } }
    }
    fun saveOnly() {
        if ((saved.warning && saved.record == null) || !inputGate.beginBake()) return
        failed = false
        baking = true
        exitSheet = false
        applyJob = scope.launch(start=CoroutineStart.UNDISPATCHED) {
            try {
                val root=state.project; val path=state.groupPath.toList()
                val next = withContext(Dispatchers.Default) { scene.withPhysicsRecord(record(scene)) }
                installInPlace(root,path,next)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { failed = true }
            finally { inputGate.endBake(); baking = false }
        }
    }
    val export=bodies.filter { it.settings.exportContacts }.map { it.id }.toSet()
    val canApply = cache != null && (!toCopy || openCopy != null) && !stale && !baking && (export.isNotEmpty() || bodies.any { !it.fixed || (setup.poses[it.id] ?: Placement()) != Placement() })
    fun performApply() {
        if (!canApply) return
        val samples = cache?.first ?: return
        val dynamic = bodies.filter { !it.fixed || (setup.poses[it.id] ?: Placement()) != Placement() }.map { it.id }.toSet()
        playing = false
        if (!inputGate.beginBake()) return
        failed = false
        baking = true
        val root = state.project
        val path = state.groupPath.toList()
        val copyRequested = toCopy
        val copyTitle = root.title
        applyJob = scope.launch(start=CoroutineStart.UNDISPATCHED) {
            var staged: app.absentmotion.library.PhysicsProjectCopy? = null
            try {
                val contacts = cache?.second?.keys.orEmpty().flatMap { listOf(it - 1, it, it + 1) }.toSet()
                val options = PhysicsBakeOptions(optimise, positionError, angleError, contacts, blur)
                val range = from..until
                check(bodies.any { (it.id in dynamic || it.id in export) && it.first <= range.last && it.last >= range.first })
                val result = withContext(Dispatchers.Default) {
                    val job = currentCoroutineContext()
                    val baked = bakePhysics(input, samples.filterKeys { it in range }, dynamic, options) { job.ensureActive() }
                    val destination = transferPhysicsBake(scene, baked, dynamic, range) { job.ensureActive() }.writeContactTracks(export,range,cache?.second?.values.orEmpty().flatten()) { job.ensureActive() }
                    if (saveSettings && (!saved.warning || saved.record != null)) destination.withPhysicsRecord(record(destination)) else destination
                }
                if (copyRequested) {
                    val job = currentCoroutineContext()
                    val persisted = withContext(Dispatchers.IO) {
                        state.saver.flush().get()
                        check(!state.saver.failing)
                        job.ensureActive()
                        val copy = state.store.preparePhysicsCopy(state.projectId, root.withFocused(path, result),
                            app.absentmotion.i18n.AppText.get(R.string.edit_layer_copy_name, copyTitle)) { job.ensureActive() }
                        staged = copy
                        state.store.load(copy.id) ?: error("Failed to read physics project copy")
                    }
                    if (state.project.node !== root.node || state.groupPath != path) error("Source changed")
                    check(persisted.openablePath(path) == path)
                    val copy = checkNotNull(staged)
                    check(guard.applyIfCurrent(state.scene) {
                        check(openCopy?.invoke(copy.id, persisted, path) == true)
                        copy.accept()
                        close()
                    })
                } else installInPlace(root,path,result)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { failed = true }
            finally {
                try { withContext(NonCancellable + Dispatchers.IO) { staged?.discard() } }
                catch (_: Exception) { failed = true }
                finally { inputGate.endBake(); baking = false }
            }
        }
    }
    Dialog(onDismissRequest = ::requestExit, properties = sheetDialogProperties()) {
        PhysicsSurface(Modifier.fillMaxSize().testTag("physics-workspace")) { Column(Modifier.fillMaxSize().background(Am.Panel).systemBarsPadding().padding(12.dp)) {
            Row(Modifier.fillMaxWidth().background(Am.Panel), verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                BarButton(ChromeIcons.Back,stringResource(R.string.home_back),Modifier.size(48.dp),onClick=::requestExit)
                Text(stringResource(R.string.physics_tool),Modifier.weight(1f),style=MaterialTheme.typography.titleLarge,maxLines=1)
                BarButton(ChromeIcons.Undo,stringResource(R.string.play_undo),Modifier.size(48.dp),history.canUndo && !baking) { inputGate.edit { playing=false;history=history.undo() } }
                BarButton(ChromeIcons.Redo,stringResource(R.string.play_redo),Modifier.size(48.dp),history.canRedo && !baking) { inputGate.edit { playing=false;history=history.redo() } }
                BarButton(ChromeIcons.Gear,stringResource(R.string.voice_preview)+" · "+stringResource(R.string.home_tab_tools),Modifier.size(48.dp)) { showTools=!showTools }
            }
            val poses = cache?.first?.get(frame)
            val preview: @Composable (Modifier) -> Unit = { modifier ->
                Column(modifier) {
            PhysicsPreviewCanvas(Modifier.fillMaxWidth().weight(1f).then(if(app.absentmotion.platform.PlatformFeatures.desktop) Modifier.focusRequester(previewFocus).pointerInput(previewFocus) { awaitEachGesture { awaitFirstDown(requireUnconsumed=false);previewFocus.requestFocus() } }.onKeyEvent { event ->
                if(event.type!=KeyEventType.KeyDown || baking || cache==null) false else when(event.key) {
                    Key.Spacebar -> { if(!playing && frame==last) frame=first;playing=!playing;true }
                    Key.DirectionLeft,Key.DirectionRight -> { playing=false;frame=previewStep(frame,if(event.key==Key.DirectionLeft) -1 else 1,first..last,loop);true }
                    Key.MoveHome -> {playing=false;frame=first;true}
                    else -> false
                }
            }.focusable() else Modifier), setup, bodies, poses, cache?.first?.get(frame - 1), scene.fps, frame,
                remember(layers) { layers.associate { it.id to it.shownName() } }, tool, focus, overlays, zoom, pan,
                { z, p -> zoom = z; pan = p }, { focus = it }, { playing = false; frame = focus?.let(available::get)?.first ?: first }, ::configure, editing = !baking)
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                BarButton(if(playing) ChromeIcons.Pause else ChromeIcons.Play,stringResource(if(playing) R.string.play_pause else R.string.play_play),Modifier.size(48.dp),cache!=null && !baking) { if(!playing && frame==last) frame=first;playing=!playing }
                BarButton(ChromeIcons.SkipBack,stringResource(R.string.desk_menu_go_start),Modifier.size(48.dp),cache!=null && !baking,hint=stringResource(R.string.desk_menu_go_start)+" (Home)") { playing=false;frame=first }
                BarButton(DrawingIcons.Prev,stringResource(R.string.draw_previous_frame),Modifier.size(48.dp),cache!=null && !baking) { playing=false;frame=previewStep(frame,-1,first..last,loop) }
                BarButton(DrawingIcons.Next,stringResource(R.string.draw_next_frame),Modifier.size(48.dp),cache!=null && !baking) { playing=false;frame=previewStep(frame,1,first..last,loop) }
                PhysicsChoice(selected = loop, onClick = { loop = !loop }, label = { stringResource(R.string.loop) })
            }
            PhysicsFrameStatus(frame,last,scene.fps,cache?.second?.get(frame)?.size ?: 0)
            val stored=remember(scene) { scene.layers.flatMap { l -> l.contactTrack().map { l.shownName() to it } }.sortedBy { it.second.frame } }
            var showTrack by remember { mutableStateOf(false) }
            if(stored.isNotEmpty()) PhysicsAction(onClick={ playing=false;showTrack=true }) { stringResource(R.string.physics_contacts)+" ("+stored.size+")" }
            if(showTrack) PhysicsPrompt(onDismissRequest={showTrack=false},title={Text(stringResource(R.string.physics_contacts))},text={
                LazyColumn { items(stored) { (name,mark) ->
                    PhysicsAction(onClick={ frame=mark.frame.coerceIn(first,last); showTrack=false },enabled=mark.frame in first..last) { "#"+mark.frame+" · "+name+" · "+stringResource(if(mark.began) R.string.physics_contact_begin else R.string.physics_contact_end)+" · "+
                            (mark.partner?.let { scene.layer(it)?.shownName() ?: it.toString() } ?: mark.wall?.name)
                    }
                } }
            },confirmButton={PhysicsAction(onClick={showTrack=false}) { stringResource(R.string.cancel)}})
            if (last > first) app.absentmotion.ui.editor.panels.ThinSlider(modifier=Modifier.fillMaxWidth(),value = frame.toFloat(), onValueChange = { playing = false; frame = it.toInt() },
                valueRange = first.toFloat()..last.toFloat(), enabled = cache != null && !baking)
            if(showTools) Column(Modifier.heightIn(max=96.dp).verticalScroll(rememberScrollState())) { Row(Modifier.horizontalScroll(rememberScrollState())) {
                for ((t, label) in listOf(PreviewTool.Pick to R.string.a11y_select_layer, PreviewTool.Pan to R.string.camera_move_pan,
                    PreviewTool.Move to R.string.a11y_tab_move, PreviewTool.Rotate to R.string.a11y_tab_rotate,
                    PreviewTool.Launch to R.string.draw_pressure_speed, PreviewTool.Gravity to R.string.physics_gravity, PreviewTool.Anchor to R.string.physics_anchor)) {
                    PhysicsChoice(selected = tool == t, enabled = !baking, onClick = { tool = t }, label = { stringResource(label) })
                }
                PhysicsAction(onClick = { zoom = 1.0; pan = Offset.Zero }) { stringResource(R.string.media_fill_fit) }
            }
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                for ((overlay, label) in listOf(Overlay.Grid to R.string.camera_grid, Overlay.Outline to R.string.caption_outline, Overlay.Centre to R.string.border_center,
                    Overlay.FieldRadius to R.string.physics_field_radius,Overlay.PulseRadius to R.string.physics_pulse_radius,Overlay.Portals to R.string.physics_portal, Overlay.Mesh to R.string.physics_mesh, Overlay.Names to R.string.desk_name, Overlay.Velocity to R.string.draw_pressure_speed, Overlay.World to R.string.physics_world)) {
                    PhysicsChoice(selected = overlay in overlays, onClick = { overlays = if (overlay in overlays) overlays - overlay else overlays + overlay }, label = { stringResource(label) })
                }
                focus?.takeIf { it in selected }?.let { id ->
                    PhysicsAction(enabled = !baking, onClick = { playing = false; poseSheet = id }) { stringResource(R.string.caption_position) }
                    PhysicsAction(enabled = !baking, onClick = { configure(setup.copy(hidden = if (id in setup.hidden) setup.hidden - id else setup.hidden + id)) }) { stringResource(R.string.effects_visibility) }
                    PhysicsAction(enabled = !baking, onClick = { configure(setup.copy(colours = setup.colours + (id to (((setup.colours[id] ?: 0) + 1) % bodyPalette.size)))) }) { stringResource(R.string.blend_color) }
                }
            }
            }
                }
            }
            val visibilityLabel=stringResource(R.string.effects_visibility)
            val listing: @Composable (Modifier) -> Unit = { modifier ->
            LazyColumn(modifier) {
                items(layers, key = { it.id }) { layer ->
                    Row(Modifier.fillMaxWidth().padding(vertical=2.dp).background(if(focus==layer.id) Am.Field else Am.PanelInset).padding(horizontal=4.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Box(Modifier.size(12.dp).background(setup.previewColour(layer.id,selected[layer.id]==true)))
                        Column(Modifier.weight(1f).clickable { focus = layer.id }) {
                            Text(layer.shownName(),color=if(focus==layer.id) Am.AccentLit else Am.OnDark)
                            Text(stringResource(R.string.physics_mesh)+": "+stringResource(colliderLabel(layer.id)),style=MaterialTheme.typography.labelSmall)
                            if (available[layer.id]?.frozen == true) Text(stringResource(R.string.physics_shape_frozen),style=MaterialTheme.typography.labelSmall)
                        }
                        if(layer.id in selected) {
                            val visible=layer.id !in setup.hidden
                            BarButton(if(visible) TimelineIcons.Eye else TimelineIcons.EyeOff,visibilityLabel+" · "+layer.shownName(),
                                Modifier.size(if(app.absentmotion.platform.PlatformFeatures.desktop) 32.dp else 48.dp).semantics { toggleableState=androidx.compose.ui.state.ToggleableState(visible) },enabled=!baking) {
                                configure(setup.copy(hidden=if(visible) setup.hidden+layer.id else setup.hidden-layer.id))
                            }
                        }
                        val mode = selected[layer.id]
                        if (mode != null) PhysicsAction(enabled = !baking, onClick = {
                            playing = false
                            bodySheet = layer.id
                        }) { stringResource(R.string.settings) }
                        if (!geometryReady) Text("…")
                        else if (layer.id !in available) Text(stringResource(R.string.physics_unavailable))
                        else PhysicsAction(enabled = !baking, onClick = {
                            playing = false
                            focus = layer.id
                            configure(if (layer.id in dead) setup.copy(dead = dead - layer.id)
                            else when (mode) {
                                null -> setup.copy(enabled = selected + (layer.id to false))
                                false -> setup.copy(enabled = selected + (layer.id to true))
                                true -> setup.copy(dead = dead + layer.id, enabled = selected - layer.id)
                            })
                        }) { stringResource(if (layer.id in dead) R.string.physics_dead else when(mode) { null -> R.string.audio_choice_off; false -> when (bodySettings[layer.id]?.behavior) {
                            BodyBehavior.Kinematic -> R.string.physics_kinematic; BodyBehavior.Dormant -> R.string.physics_dormant
                            BodyBehavior.Triggered -> R.string.physics_triggered; BodyBehavior.Driven -> R.string.physics_driven; else -> R.string.physics_dynamic
                        }; true -> R.string.physics_static }) }
                    }
                }
            }
            }
            PhysicsPanes(Modifier.fillMaxWidth().weight(1f),pane,{pane=it},preview,listing,inspect={ modifier,worldPane ->
                Column(modifier.background(Am.PanelInset).verticalScroll(rememberScrollState()).padding(8.dp)) {
                    val id=focus
                    val name=id?.let(scene::layer)?.shownName()
                    Text(if(worldPane) stringResource(R.string.physics_world) else name ?: stringResource(R.string.a11y_select_layer),style=MaterialTheme.typography.titleMedium)
                    if(!worldPane && id!=null) {
                        val active=bodiesById[id]
                        Text(stringResource(R.string.physics_mesh)+": "+stringResource(colliderLabel(id)))
                        if(active?.mesh?.fallback==true && active.settings.at(frame.toDouble()).effectiveMode!=CollisionMode.Disabled) Text(stringResource(R.string.physics_fallback_help))
                        if(active?.frozen==true) Text(stringResource(R.string.physics_shape_frozen))
                        if(id in selected) {
                            val chosen=bodySettings[id]?.geometry ?: ColliderMode.Detailed
                            Row(Modifier.horizontalScroll(rememberScrollState())) {
                                for(mode in ColliderMode.entries) PhysicsChoice(chosen==mode, {
                                    configure(setup.copy(properties=bodySettings+(id to (bodySettings[id] ?: BodySettings()).copy(geometry=mode))))
                                },{stringResource(geometryLabel(mode))},enabled=!baking)
                            }
                            PhysicsFlag(stringResource(R.string.physics_mesh),Overlay.Mesh in overlays,enabled=active!=null) { overlays=if(it) overlays+Overlay.Mesh else overlays-Overlay.Mesh }
                        }
                    }
                    if(worldPane || id!=null && id in selected) {
                        val b=bodySettings[id] ?: BodySettings()
                        if(!worldPane && id!=null) {
                            Row(Modifier.horizontalScroll(rememberScrollState())) {
                                for((mode,label) in listOf(BodyBehavior.Dynamic to R.string.physics_dynamic,BodyBehavior.Kinematic to R.string.physics_kinematic,
                                    null to R.string.physics_static,BodyBehavior.Triggered to R.string.physics_triggered,BodyBehavior.Dormant to R.string.physics_dormant,BodyBehavior.Driven to R.string.physics_driven)) {
                                    PhysicsChoice(if(mode==null) selected[id]==true else selected[id]==false && b.behavior==mode,{
                                        configure(setup.copy(enabled=selected+(id to (mode==null)),properties=if(mode==null) bodySettings else bodySettings+(id to b.copy(behavior=mode))))
                                    },{stringResource(label)},enabled=!baking)
                                }
                            }
                        }
                        val specs=if(worldPane) listOf(PhysicsProperty.Gravity,PhysicsProperty.Direction) else listOf(PhysicsProperty.Density,PhysicsProperty.Friction,PhysicsProperty.Bounce,PhysicsProperty.LinearDrag,PhysicsProperty.AngularDrag,PhysicsProperty.BodyGravity)
                        PhysicsVector(if(worldPane) world.direction else b.direction,
                            if(worldPane) world.gravity else b.speed,if(worldPane) "m/s²" else "m/s")
                        key(worldPane,id) {
                            for(prop in specs) {
                                val v=if(worldPane) world.value(prop) else b.value(prop)
                                PhysicsInspectorValue(prop,v,!baking) { next ->
                                    playing=false
                                    if(worldPane) configure(setup.copy(world=world.set(prop,next)))
                                    else if(id!=null) configure(setup.copy(properties=bodySettings+(id to b.set(prop,next))))
                                }
                            }
                        }
                        if(worldPane) {
                            Text("${world.width.toInt()} × ${world.height.toInt()} px")
                            PhysicsNumberEdit(stringResource(R.string.physics_substeps),world.substeps.toDouble(),1.0..16.0,!baking,whole=true) { n -> configure(setup.copy(world=world.copy(substeps=n.toInt()))) }
                            PhysicsNumberEdit(stringResource(R.string.physics_divider)+" ×",world.divider,0.01..100.0,!baking) { n -> configure(setup.copy(world=world.copy(divider=n))) }
                            Text(stringResource(R.string.physics_walls))
                            for((side,label) in listOf(Boundary.Top to R.string.caption_position_top,Boundary.Bottom to R.string.caption_position_bottom,Boundary.Left to R.string.physics_left,Boundary.Right to R.string.physics_right)) {
                                PhysicsFlag(stringResource(label),side in world.walls,!baking) { on -> configure(setup.copy(world=world.copy(walls=if(on) world.walls+side else world.walls-side))) }
                            }
                            Text(stringResource(R.string.play_preview_mode))
                            for((o,label) in listOf(Overlay.Grid to R.string.camera_grid,Overlay.Mesh to R.string.physics_mesh,Overlay.World to R.string.physics_world,Overlay.Velocity to R.string.draw_pressure_speed)) {
                                PhysicsFlag(stringResource(label),o in overlays) { on->overlays=if(on) overlays+o else overlays-o }
                            }
                        } else if(id!=null) key(id) {
                            PhysicsFlag(stringResource(R.string.physics_fixed_rotation),b.fixedRotation,!baking && selected[id]==false) { on -> configure(setup.copy(properties=bodySettings+(id to b.copy(fixedRotation=on)))) }

                            PhysicsNumberEdit(stringResource(R.string.draw_pressure_speed)+" m/s",b.speed,0.0..1000.0,!baking) { v -> playing=false;configure(setup.copy(properties=bodySettings+(id to b.copy(speed=v)))) }
                            PhysicsNumberEdit(stringResource(R.string.track_direction)+" °",b.direction,-36000.0..36000.0,!baking) { v -> playing=false;configure(setup.copy(properties=bodySettings+(id to b.copy(direction=v)))) }
                        }
                        PhysicsAction(enabled=!baking,onClick={ playing=false;if(worldPane) worldSheet=true else bodySheet=id }) { stringResource(if(worldPane) R.string.physics_world else R.string.physics_properties)+" · "+stringResource(R.string.settings_section_advanced)}

                    }
                    PhysicsAction(enabled=!baking,onClick={playing=false;randomize=false;animationSheet=true}) { stringResource(R.string.physics_keys_batch)}
                    if(!worldPane) PhysicsAction(enabled=!baking && selected.isNotEmpty(),onClick={playing=false;randomize=true;animationSheet=true}) { stringResource(R.string.physics_randomize)}
                }
            },actions={ wide ->
                Column(Modifier.fillMaxWidth().background(Am.Panel).padding(4.dp)) {
                    if(wide) {
                        Text(stringResource(R.string.physics_bake_options),style=MaterialTheme.typography.titleMedium)
                        Column(Modifier.heightIn(max=136.dp).verticalScroll(rememberScrollState())) {
                            PhysicsFlag(stringResource(R.string.palette_copy),toCopy,!baking) {toCopy=it;dirty=true}
                            PhysicsFlag(stringResource(R.string.export_motion_blur),blur,!baking) {blur=it;dirty=true}
                            PhysicsFlag(stringResource(R.string.physics_optimise),optimise,!baking) {optimise=it;dirty=true}
                            PhysicsFlag(stringResource(R.string.physics_save_setup),saveSettings,!baking && (!saved.warning || saved.record!=null)) {saveSettings=it;dirty=true}
                        }
                    }
                    PhysicsAction(enabled=!baking,onClick={playing=false;outputSheet=true}) {stringResource(R.string.physics_bake_options)+" · $from…$until"}
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                        PhysicsAction(onClick=::requestExit,modifier=Modifier.weight(1f)){stringResource(R.string.cancel)}
                        PhysicsAction(primary=true,enabled=canApply,onClick=::performApply,modifier=Modifier.weight(1f)){stringResource(R.string.apply)}
                    }
                }
            },selection=focus?.let(scene::layer)?.shownName(),previewMode={
                Text(stringResource(R.string.play_preview_mode),style=MaterialTheme.typography.titleMedium)
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    PhysicsChoice(Overlay.Mesh !in overlays,{overlays=overlays-Overlay.Mesh},{stringResource(R.string.voice_preview)})
                    PhysicsChoice(Overlay.Mesh in overlays,{overlays=overlays+Overlay.Mesh},{stringResource(R.string.physics_mesh)})
                }
            })
            Column(Modifier.fillMaxWidth().heightIn(max=52.dp).verticalScroll(rememberScrollState())) {
            if (limited || bodies.size > 500) Text(stringResource(R.string.physics_complex))
            for((a,b) in missingDest) Text((scene.layer(a)?.shownName() ?: a.toString())+": "+stringResource(R.string.physics_missing_destination)+" "+b)
            triggerProblem?.let { problem -> Text((scene.layer(problem.bodyId)?.shownName() ?: problem.bodyId.toString()) + ": " + stringResource(if(problem.missingKeys) R.string.physics_source_missing else R.string.physics_sensor_missing)) }
            if (stale || failed) Text(stringResource(if (stale) R.string.physics_stale else R.string.physics_failed))

            if (saved.warning || geometryReady && selected.keys.any { it !in available }) Text(stringResource(R.string.physics_source_warning))
            }
            PhysicsProgressStatus(!geometryReady,baking && !stale && !failed,bodies.isNotEmpty() && cache==null && !stale && !failed,progress)
        }
    }
    }
    if (exitSheet) PhysicsPrompt(onDismissRequest = { exitSheet = false }, title = { Text(stringResource(R.string.physics_tool)) },
        text = { Text(stringResource(R.string.physics_save_setup)) },
        confirmButton = { PhysicsAction(enabled = !stale && (!saved.warning || saved.record != null), onClick = ::saveOnly) { stringResource(R.string.physics_save_setup) } },
        dismissButton = { FlowRow {
            PhysicsAction(enabled = canApply, onClick = { exitSheet = false; performApply() }) { stringResource(R.string.apply) }
            PhysicsAction(onClick = { exitSheet = false }) { stringResource(R.string.cancel) }
            PhysicsAction(onClick = ::dismiss) { stringResource(R.string.discard) }
        } })
    if (outputSheet) {
        var params by remember { mutableStateOf(listOf(from.toString(), until.toString(), positionError.toString(), angleError.toString())) }
        var persist by remember { mutableStateOf(saveSettings) }
        var duplicate by remember { mutableStateOf(toCopy) }
        var reduce by remember { mutableStateOf(optimise) }
        var enableBlur by remember { mutableStateOf(blur) }
        val start = params[0].toIntOrNull()?.takeIf { it in first..last }
        val end = params[1].toIntOrNull()?.takeIf { it in (start ?: first)..last }
        val px = params[2].toDoubleOrNull()?.takeIf { it.isFinite() && it in 0.0..100.0 }
        val deg = params[3].toDoubleOrNull()?.takeIf { it.isFinite() && it in 0.0..360.0 }
        PhysicsPrompt(onDismissRequest = { outputSheet = false }, title = { Text(stringResource(R.string.physics_bake_options)) },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                for ((label, flag, action) in listOf(
                    Triple(R.string.physics_save_setup, persist, { b: Boolean -> persist = b && (!saved.warning || saved.record != null) }),
                    Triple(R.string.palette_copy, duplicate, { b: Boolean -> duplicate = b }),
                    Triple(R.string.physics_optimise, reduce, { b: Boolean -> reduce = b }),
                    Triple(R.string.export_motion_blur, enableBlur, { b: Boolean -> enableBlur = b }))) {
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) { app.absentmotion.ui.editor.panels.ThinSwitch(flag,onChange=action); Text(stringResource(label)) }
                }
                PhysicsAction(onClick = {
                    val ids = draft.inputs.keys + selected.keys
                    val captured = ids.mapNotNull { id -> scene.layer(id)?.let { id to capturePhysicsInput(it) } }.toMap()
                    history = history.edit(draft.copy(inputs = captured)); dirty = true; playing = false; outputSheet = false
                }) { stringResource(R.string.physics_recapture) }
                val names = listOf(stringResource(R.string.start), stringResource(R.string.timing_end),
                    stringResource(R.string.caption_position) + " ±px", stringResource(R.string.puppet_rotation) + " ±°")
                val parsed = listOf(start, end, px, deg)
                for (i in names.indices) if (i < 2 || reduce) PhysicsField(params[i],
                    { raw -> params = params.toMutableList().also { it[i] = raw } }, label = { Text(names[i]) },
                    singleLine = true, isError = parsed[i] == null)
            } }, confirmButton = { PhysicsAction(enabled = start != null && end != null && (!reduce || (px != null && deg != null)), onClick = {
                dirty = true; saveSettings = persist; from = start!!; until = end!!; toCopy = duplicate; optimise = reduce; blur = enableBlur
                positionError = px ?: positionError; angleError = deg ?: angleError; outputSheet = false
            }) { stringResource(R.string.apply) } }, dismissButton = { PhysicsAction(onClick = { outputSheet = false }) { stringResource(R.string.cancel) } })
    }
    poseSheet?.let { id ->
        val original = available.getValue(id)
        val start = original.placed(setup.poses[id])
        var inputs by remember(id) { mutableStateOf(listOf(start.x, start.y, start.angle).map(Double::toString)) }
        val values = inputs.mapIndexed { index, raw -> raw.toDoubleOrNull()?.takeIf { validPhysicsPose(it, index == 2) } }
        PhysicsPrompt(onDismissRequest = { poseSheet = null }, title = { Text(stringResource(R.string.caption_position)) },
            text = { Column {
                listOf("X (px)", "Y (px)", stringResource(R.string.puppet_rotation) + " (°)").forEachIndexed { index, label ->
                    PhysicsField(inputs[index], { value -> inputs = inputs.toMutableList().also { it[index] = value } },
                        label = { Text(label) }, singleLine = true, isError = values[index] == null)
                }
            } }, confirmButton = { PhysicsAction(enabled = values.none { it == null }, onClick = {
                configure(setup.copy(poses = setup.poses + (id to Placement(values[0]!!-original.x, values[1]!!-original.y, values[2]!!-original.angle))))
                poseSheet = null
            }) { stringResource(R.string.apply) } }, dismissButton = { PhysicsAction(onClick = { poseSheet = null }) { stringResource(R.string.cancel) } })
    }
    val editId = bodySheet
    if (worldSheet || editId != null) {
        fun dismissSettings() { worldSheet = false; bodySheet = null }
        PhysicsSettingsSheet(
            if (editId == null) stringResource(R.string.physics_world) else layers.first { it.id == editId }.shownName(),
            if (editId == null) null else bodySettings[editId] ?: BodySettings(), world, selected[editId] == true, ::dismissSettings, bodies.filter { it.id!=editId && it.settings.effectiveMode==CollisionMode.Sensor }.associate { it.id to (scene.layer(it.id)?.shownName() ?: it.id.toString()) }, bodies.associate { it.id to (scene.layer(it.id)?.shownName() ?: it.id.toString()) }, available[editId]?.mesh,
        ) { body, changedWorld ->
            if (editId != null && body != null) configure(setup.copy(properties = bodySettings + (editId to body)))
            else configure(setup.copy(world = changedWorld))
            dismissSettings()
        }
    }
    if(animationSheet) PhysicsAnimationSheet(setup,layers.associate { it.id to it.shownName() },focus,frame,first..last,state.store.physicsPresets,::configure,variationOnly=randomize) { next ->
        animationSheet=false;frame=next
    }

}

@Composable
internal fun PhysicsFrameStatus(frame:Int,last:Int,fps:Int,contacts:Int) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.layer_tool_frame) + " $frame / $last · " + stringResource(R.string.audio_param_time) + " " + "%.2f s".format(frame.toDouble() / fps),maxLines=1)
        Text(stringResource(R.string.physics_contacts) + ": " + contacts,maxLines=1)
    }
}

@Composable
internal fun PhysicsProgressStatus(geometry:Boolean,baking:Boolean,computing:Boolean,progress:Float) {
    Box(Modifier.fillMaxWidth().height(4.dp)) {
        if (geometry || baking) PhysicsBusy(Modifier.fillMaxSize())
        else if (computing) Box(Modifier.fillMaxWidth(progress.coerceIn(0f,1f)).fillMaxHeight().background(Am.AccentLit))
    }
}

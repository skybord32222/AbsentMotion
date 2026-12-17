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
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.clearAndSetSemantics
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

internal fun geometryLabel(mode:ColliderMode)=when(mode) { ColliderMode.Bounds -> R.string.physics_bounds; ColliderMode.Hull -> R.string.physics_hull; ColliderMode.Detailed -> R.string.physics_detailed }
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
    val presets = remember(state.store) { app.absentmotion.library.PhysicsPresetStore(state.store.physicsPresetFile) }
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
    val initialRange = remember {
        saved.record?.let { physicsFrameRange(it.first, it.last, scene.fps) } ?: run {
            val end = scene.lastFrame.coerceAtLeast(0)
            state.frame.coerceIn(0, end)..end
        }
    }
    var range by remember { mutableStateOf(initialRange) }
    val first = range.first
    val last = range.last
    var outputSheet by remember { mutableStateOf(false) }
    var outputRange by remember {
        mutableStateOf((saved.record?.outputFirst ?: first).coerceIn(first, last)..last)
    }
    val from = outputRange.first
    val until = outputRange.last
    var extendClips by remember { mutableStateOf(saved.record?.extendClips ?: false) }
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
    val source = remember(scene, draft.inputs) { physicsSimulationSource(scene, draft.inputs, 0) }
    val selected = setup.enabled
    val input = remember(source, selected.keys, outputRange, extendClips) {
        if (extendClips) physicsExtendedScene(source, selected.keys, outputRange) else source
    }
    val geometryOptions = setup.properties.mapValues { it.value.geometry to it.value.precision }
    val prospective = if (extendClips) selected.keys else emptySet()
    var available by remember(input, geometryOptions, first, last, outputRange, extendClips, prospective) { mutableStateOf(emptyMap<Long,PhysicsBody>()) }
    var geometryReady by remember(input, geometryOptions, first, last, outputRange, extendClips, prospective) { mutableStateOf(false) }
    LaunchedEffect(input, geometryOptions, first, last, outputRange, extendClips, prospective) {
        available = withContext(Dispatchers.Default) {
            buildMap {
                for (original in source.layers) {
                    currentCoroutineContext().ensureActive()
                    val live = scene.layer(original.id)
                    if (live == null || live.kind != original.kind || live.node["parent"] != original.node["parent"] || live.startTime != original.startTime || live.endTime != original.endTime) continue
                    // Let a layer be selected even when it is currently outside the range,
                    // if enabling it would bring it into the explicit extension preview.
                    val layer = if (extendClips && original.id !in selected) physicsExtendedLayer(input, original, outputRange)
                                else input.layer(original.id) ?: continue
                    val option = geometryOptions[layer.id]
                    val native = if (layer.kind=="text" && option?.first!=ColliderMode.Bounds && layer.node.child("content")==live.node.child("content") &&
                        listOf("font","size","wrapWidth","align").all { layer.node[it]==live.node[it] }) {
                        val at=input.frameTime(maxOf(first,input.firstShownFrame(layer.startTime))).coerceIn(live.startTime, live.endTime)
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
    val tick = rememberHaptic(state)
    var animationSheet by remember { mutableStateOf(false) }
    var animationFocus by remember { mutableStateOf<Long?>(null) }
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
    var cache by remember(bodies, world, range) { mutableStateOf<Pair<Map<Int, Map<Long, PhysicsPose>>, Map<Int, List<PhysicsContact>>>?>(null) }
    val computed = remember(bodies, world, range) { java.util.concurrent.atomic.AtomicInteger(0) }
    var missingDest by remember(bodies, world, range) { mutableStateOf(emptySet<Pair<Long,Long>>()) }
    var progress by remember(bodies, world, range) { mutableFloatStateOf(0f) }
    LaunchedEffect(bodies, world, range, cache, failed) {
        while (bodies.isNotEmpty() && cache == null && !failed) {
            progress = computed.get().toFloat() / (last.toLong() - first + 1)
            delay(80)
        }
    }
    val stale = state.scene.node !== scene.node
    LaunchedEffect(bodies, world, range) {
        frame = first
        playing = false
        failed = false
        limited = false
        triggerProblem = null
        if (bodies.isEmpty()) return@LaunchedEffect
        try {
            cache = withContext(Dispatchers.Default) {
                val job = currentCoroutineContext()
                if (physicsFrameRange(first, last, scene.fps) == null) throw PhysicsPreviewLimit()
                val frames = last.toLong() - first + 1
                val entries = bodies.sumOf { it.last.toLong() - it.first + 1 }
                if (frames + entries > PHYSICS_PREVIEW_BUDGET) throw PhysicsPreviewLimit()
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
    LaunchedEffect(playing, loop, range) {
        while (playing && last > first && (loop || frame < last)) {
            delay((1000L / scene.fps).coerceAtLeast(1))
            frame = previewStep(frame, 1, first..last, loop)
        }
        playing = false
    }
    fun record(target: app.absentmotion.model.Scene, extended: Set<Long> = emptySet()): PhysicsRecord {
        // Capture extension timings from the authored source, not newly baked transforms.
        val authored = draft.inputs.mapValues { (id, old) ->
            if (id in extended) input.layer(id)?.let(::capturePhysicsInput) ?: old else old
        }
        return PhysicsRecord(setup, first, until, authored,
            authored.keys.mapNotNull { id -> target.layer(id)?.let { id to physicsInputStamp(it) } }.toMap(),
            from, optimise, blur, positionError, angleError, extendClips)
    }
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
    val outputBodies = bodies.filter { it.first <= outputRange.last && it.last >= outputRange.first &&
        (it.id in export || !it.fixed || (setup.poses[it.id] ?: Placement()) != Placement()) }
    val canApply = cache != null && (!toCopy || openCopy != null) && !stale && !baking && outputBodies.isNotEmpty()
    fun performApply() {
        if (!canApply) return
        val samples = cache?.first ?: return
        val bakeRange = outputRange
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
                val result = withContext(Dispatchers.Default) {
                    val job = currentCoroutineContext()
                    val baked = bakePhysics(input, samples.filterKeys { it in bakeRange }, dynamic, options) { job.ensureActive() }
                    val target = if (extendClips) physicsExtendedScene(scene, bodiesById.keys, bakeRange) else scene
                    val destination = transferPhysicsBake(target, baked, dynamic, bakeRange) { job.ensureActive() }
                        .writeContactTracks(export, bakeRange, cache?.second?.values.orEmpty().flatten()) { job.ensureActive() }
                    val extended = bodiesById.keys.filterTo(mutableSetOf()) { id ->
                        val before = scene.layer(id)
                        val after = target.layer(id)
                        before?.startTime != after?.startTime || before?.endTime != after?.endTime
                    }
                    if (saveSettings && (!saved.warning || saved.record != null)) destination.withPhysicsRecord(record(destination, extended)) else destination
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
        PhysicsSurface(Modifier.fillMaxSize().testTag("physics-workspace")) { Column(Modifier.fillMaxSize().background(Am.Panel).windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 8.dp, vertical = 4.dp)) {
            Row(Modifier.fillMaxWidth().background(Am.Panel), verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                BarButton(ChromeIcons.Back,stringResource(R.string.home_back),Modifier.size(48.dp),onClick=::requestExit)
                Text(stringResource(R.string.physics_tool),Modifier.weight(1f),style=MaterialTheme.typography.titleLarge,maxLines=1)
                BarButton(ChromeIcons.Undo,stringResource(R.string.play_undo),Modifier.size(48.dp),history.canUndo && !baking) { inputGate.edit { playing=false;history=history.undo() } }
                BarButton(ChromeIcons.Redo,stringResource(R.string.play_redo),Modifier.size(48.dp),history.canRedo && !baking) { inputGate.edit { playing=false;history=history.redo() } }
                PhysicsViewOptions(overlays) { overlays = it }
            }
            val poses = cache?.first?.get(frame)
            val preview: @Composable (Modifier) -> Unit = { modifier ->
                Column(modifier) {
                    val stored = remember(scene) {
                        scene.layers.flatMap { l -> l.contactTrack().map { l.shownName() to it } }.sortedBy { it.second.frame }
                    }
                    var showTrack by remember { mutableStateOf(false) }
                    PhysicsPreviewStage(
                        Modifier.fillMaxWidth().weight(1f), tool, !baking, { tool = it }, { zoom = 1.0; pan = Offset.Zero },
                        canvas = { stage ->
                            PhysicsPreviewCanvas(stage.then(if(app.absentmotion.platform.PlatformFeatures.desktop) Modifier.focusRequester(previewFocus).pointerInput(previewFocus) { awaitEachGesture { awaitFirstDown(requireUnconsumed=false);previewFocus.requestFocus() } }.onKeyEvent { event ->
                                if(event.type!=KeyEventType.KeyDown || baking || cache==null) false else when(event.key) {
                                    Key.Spacebar -> { if(!playing && frame==last) frame=first;playing=!playing;true }
                                    Key.DirectionLeft,Key.DirectionRight -> { playing=false;frame=previewStep(frame,if(event.key==Key.DirectionLeft) -1 else 1,first..last,loop);true }
                                    Key.MoveHome -> {playing=false;frame=first;true}
                                    else -> false
                                }
                            }.focusable() else Modifier), setup, bodies, poses, cache?.first?.get(frame - 1), scene.fps, frame,
                                remember(layers) { layers.associate { it.id to it.shownName() } }, tool, focus, overlays, zoom, pan,
                                { z, p -> zoom = z; pan = p }, { focus = it }, { playing = false; frame = focus?.let(available::get)?.first ?: first }, ::configure, editing = !baking,
                                snapTick = { tick(androidx.compose.ui.hapticfeedback.HapticFeedbackType.SegmentTick) })
                        },
                    ) {
                        BarButton(if(playing) ChromeIcons.Pause else ChromeIcons.Play,stringResource(if(playing) R.string.play_pause else R.string.play_play),Modifier.size(48.dp),cache!=null && !baking) { if(!playing && frame==last) frame=first;playing=!playing }
                        BarButton(ChromeIcons.SkipBack,stringResource(R.string.desk_menu_go_start),Modifier.size(48.dp),cache!=null && !baking,hint=stringResource(R.string.desk_menu_go_start)+" (Home)") { playing=false;frame=first }
                        BarButton(DrawingIcons.Prev,stringResource(R.string.draw_previous_frame),Modifier.size(48.dp),cache!=null && !baking) { playing=false;frame=previewStep(frame,-1,first..last,loop) }
                        BarButton(DrawingIcons.Next,stringResource(R.string.draw_next_frame),Modifier.size(48.dp),cache!=null && !baking) { playing=false;frame=previewStep(frame,1,first..last,loop) }
                        PhysicsCheck(stringResource(R.string.loop), loop, Modifier.testTag("physics-loop")) { loop = it }
                        if (stored.isNotEmpty()) PhysicsAction({ playing = false; showTrack = true }) {
                            stringResource(R.string.physics_contacts) + " (" + stored.size + ")"
                        }
                    }
            PhysicsFrameStatus(frame,last,scene.fps,cache?.second?.get(frame)?.size ?: 0)
            if(showTrack) PhysicsPrompt(scrollBody=false,onDismissRequest={showTrack=false},title={Text(stringResource(R.string.physics_contacts))},text={
                LazyColumn { items(stored) { (name,mark) ->
                    PhysicsAction(onClick={ frame=mark.frame.coerceIn(first,last); showTrack=false },enabled=mark.frame in first..last) {
                        val partner = mark.partner?.let { scene.layer(it)?.shownName() ?: it.toString() }
                            ?: mark.wall?.let { stringResource(it.label()) }.orEmpty()
                        "#"+mark.frame+" · "+name+" · "+stringResource(if(mark.began) R.string.physics_contact_begin else R.string.physics_contact_end)+" · "+partner
                    }
                } }
            },confirmButton={PhysicsAction(onClick={showTrack=false}) { stringResource(R.string.cancel)}})
            if (last > first) app.absentmotion.ui.editor.panels.ThinSlider(modifier=Modifier.fillMaxWidth(),value = (frame - first).coerceIn(0, last - first).toFloat(), onValueChange = { playing = false; frame = first + it.toInt() },
                valueRange = 0f..(last - first).toFloat(), enabled = cache != null && !baking)
                }
            }
            val visibilityLabel=stringResource(R.string.effects_visibility)
            val listing: @Composable (Modifier) -> Unit = { modifier ->
            val compact = compactPhysics
            LazyColumn(modifier) {
                items(layers, key = { it.id }) { layer ->
                    val background = if (focus == layer.id) Am.Field else Am.PanelInset
                    val colour = setup.previewColour(layer.id, selected[layer.id] == true)
                    Row(Modifier.fillMaxWidth().padding(vertical = if (compact) 0.dp else 2.dp).background(background)
                        .padding(horizontal = if (compact) 6.dp else 4.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        if (!compact) Box(Modifier.size(12.dp).background(colour))
                        Row(Modifier.weight(1f).testTag("physics-select-" + layer.id).clickable { focus = layer.id; pane = PhysicsPane.Properties }
                            .heightIn(min = if (compact) 48.dp else 0.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            if (compact) {
                                Box(Modifier.size(32.dp).testTag("physics-layer-icon-" + layer.id).clearAndSetSemantics { }
                                    .background(Am.Panel, RoundedCornerShape(6.dp)), contentAlignment = androidx.compose.ui.Alignment.Center) {
                                    LayerThumbnail(layer, state.engine, Modifier.size(24.dp))
                                    Box(Modifier.align(androidx.compose.ui.Alignment.BottomEnd).size(10.dp)
                                        .background(colour, CircleShape).border(1.dp, background, CircleShape))
                                }
                            }
                            Spacer(Modifier.width(if (compact) 9.dp else 5.dp))
                            Column(Modifier.weight(1f)) {
                                Text(layer.shownName(), Modifier.testTag("physics-layer-title-" + layer.id),
                                    color = if (focus == layer.id) Am.AccentLit else Am.OnDark)
                                Text(stringResource(R.string.physics_mesh) + ": " + stringResource(colliderLabel(layer.id)),
                                    color = if (compact) Am.OnDarkDim else Am.OnDark, style = MaterialTheme.typography.labelSmall)
                                if (available[layer.id]?.frozen == true) Text(stringResource(R.string.physics_shape_frozen),style=MaterialTheme.typography.labelSmall)
                            }
                        }
                        if(layer.id in selected) {
                            val visible=layer.id !in setup.hidden
                            BarButton(if(visible) TimelineIcons.Eye else TimelineIcons.EyeOff,visibilityLabel+" · "+layer.shownName(),
                                Modifier.size(if(compact) 48.dp else 32.dp).semantics { toggleableState=androidx.compose.ui.state.ToggleableState(visible) },enabled=!baking) {
                                configure(setup.copy(hidden=if(visible) setup.hidden+layer.id else setup.hidden-layer.id))
                            }
                        }
                        val mode = selected[layer.id]
                        val modeLabel = when {
                            layer.id in dead -> R.string.physics_dead
                            mode == null -> R.string.audio_choice_off
                            mode -> R.string.physics_static
                            else -> behaviorLabel(bodySettings[layer.id]?.behavior ?: BodyBehavior.Dynamic)
                        }
                        if (!geometryReady) Text("…")
                        else if (layer.id !in available) Text(stringResource(R.string.physics_unavailable))
                        else PhysicsModeButton(modeLabel, Modifier.testTag("physics-enable-" + layer.id), enabled = !baking) {
                            playing = false
                            focus = layer.id
                            configure(if (layer.id in dead) setup.copy(dead = dead - layer.id)
                            else when (mode) {
                                null -> setup.copy(enabled = selected + (layer.id to false))
                                false -> setup.copy(enabled = selected + (layer.id to true))
                                true -> setup.copy(dead = dead + layer.id, enabled = selected - layer.id)
                            })
                        }
                    }
                }
            }
            }
            PhysicsPanes(Modifier.fillMaxWidth().weight(1f),pane,{pane=it},preview,listing,inspect={ modifier,worldPane ->
                val layer = if (worldPane) null else focus?.let(scene::layer)
                val id = layer?.id
                val participating = id in selected
                key(worldPane, id, participating) {
                    var advanced by remember { mutableStateOf(false) }
                    val scroll = key(advanced) { rememberScrollState() }
                    Column(modifier.background(Am.PanelInset).verticalScroll(scroll).padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        if (worldPane) {
                            Text(stringResource(R.string.physics_world) + " · " + world.width.toInt() + " × " + world.height.toInt() + " px",
                                Modifier.testTag("physics-scope-world"), style = MaterialTheme.typography.titleMedium)
                            Text(stringResource(R.string.physics_scope_world), style = MaterialTheme.typography.bodySmall, color = Am.OnDarkDim)
                            PhysicsDetailTabs(advanced) { advanced = it }
                            PhysicsWorldFields(world, advanced, !baking) { configure(setup.copy(world = it)) }
                            if (!advanced) {
                                Text(stringResource(R.string.voice_preview) + " · " + stringResource(R.string.desk_menu_view))
                                PhysicsOverlayChecks(overlays) { overlays = it }
                            }
                        } else if (layer == null || id == null) {
                            Text(stringResource(R.string.physics_batch_title), Modifier.testTag("physics-scope-batch"),
                                style = MaterialTheme.typography.titleMedium)
                            Text(stringResource(R.string.physics_scope_batch), style = MaterialTheme.typography.bodySmall, color = Am.OnDarkDim)
                        } else {
                            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(layer.shownName(), Modifier.weight(1f, fill = false), maxLines = 2,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                                LayerThumbnail(layer, state.engine, Modifier.size(32.dp).testTag("physics-thumbnail-$id"))
                            }
                            val hint = when {
                                participating -> R.string.physics_scope_layer
                                !geometryReady -> R.string.about_loading
                                id !in available -> R.string.physics_unavailable
                                else -> R.string.physics_scope_off
                            }
                            Text(stringResource(hint), style = MaterialTheme.typography.bodySmall, color = Am.OnDarkDim)
                            if (!participating && id in available) {
                                PhysicsAction({ configure(setup.copy(enabled = selected + (id to false), dead = dead - id)) },
                                    enabled = !baking) { stringResource(R.string.audiofx_turn_on) }
                            }
                            if (participating) {
                                val active = bodiesById[id]
                                val fixed = selected[id] == true
                                val body = bodySettings[id] ?: BodySettings()
                                fun setBody(next: BodySettings) = configure(setup.copy(properties = bodySettings + (id to next)))
                                PhysicsDetailTabs(advanced) { advanced = it }
                                Text(stringResource(R.string.physics_mesh) + ": " + stringResource(colliderLabel(id)))
                                if (active?.mesh?.fallback == true && active.settings.at(frame.toDouble()).effectiveMode != CollisionMode.Disabled)
                                    Text(stringResource(R.string.physics_fallback_help))
                                if (active?.frozen == true) Text(stringResource(R.string.physics_shape_frozen))
                                if (!advanced) {
                                    Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                        BarButton(PanelIcons.MoveTransform, stringResource(R.string.caption_position), Modifier.size(48.dp).testTag("physics-position"), !baking && active != null) { playing = false; poseSheet = id }
                                        BarButton(PanelIcons.Palette, stringResource(R.string.blend_color), Modifier.size(48.dp), !baking) {
                                            configure(setup.copy(colours = setup.colours + (id to (((setup.colours[id] ?: 0) + 1) % bodyPalette.size))))
                                        }
                                        PhysicsCheck(visibilityLabel, id !in setup.hidden, enabled = !baking) { visible ->
                                            configure(setup.copy(hidden = if (visible) setup.hidden - id else setup.hidden + id))
                                        }
                                    }
                                    val sensors = remember(bodies, id) {
                                        bodies.filter { it.id != id && it.settings.effectiveMode == CollisionMode.Sensor }
                                            .associate { it.id to (scene.layer(it.id)?.shownName() ?: it.id.toString()) }
                                    }
                                    PhysicsBodyBasics(body, fixed, !baking, active?.mesh, sensors, { mode ->
                                        configure(setup.copy(enabled = selected + (id to (mode == null)),
                                            properties = if (mode == null) bodySettings else bodySettings + (id to body.copy(behavior = mode))))
                                    }, ::setBody)
                                } else {
                                    val destinations = remember(bodies) { bodies.associate { it.id to (scene.layer(it.id)?.shownName() ?: it.id.toString()) } }
                                    PhysicsBodyAdvanced(body, fixed, !baking, destinations, ::setBody)
                                }
                            }
                        }
                        FlowRow {
                            PhysicsAction(modifier = Modifier.testTag("physics-keys"), enabled = !baking, onClick = {
                                playing = false; randomize = false; animationFocus = id; animationSheet = true
                            }) { stringResource(R.string.physics_keys_batch) }
                            if (!worldPane) PhysicsAction(modifier = Modifier.testTag("physics-randomize"), enabled = !baking && selected.isNotEmpty(), onClick = {
                                playing = false; randomize = true; animationFocus = id; animationSheet = true
                            }) { stringResource(R.string.physics_randomize) }
                        }
                    }
                }
            },actions={ wide ->
                Column(Modifier.fillMaxWidth().background(Am.Panel).padding(horizontal = 4.dp, vertical = if (compactPhysics) 0.dp else 4.dp)) {
                    if(wide) {
                        Text(stringResource(R.string.physics_bake_options),style=MaterialTheme.typography.titleMedium)
                        Column(Modifier.heightIn(max=136.dp).verticalScroll(rememberScrollState())) {
                            PhysicsFlag(stringResource(R.string.palette_copy),toCopy,!baking) {toCopy=it;dirty=true}
                            PhysicsFlag(stringResource(R.string.export_motion_blur),blur,!baking) {blur=it;dirty=true}
                            PhysicsFlag(stringResource(R.string.physics_optimise),optimise,!baking) {optimise=it;dirty=true}
                            PhysicsFlag(stringResource(R.string.physics_save_setup),saveSettings,!baking && (!saved.warning || saved.record!=null)) {saveSettings=it;dirty=true}
                        }
                    }
                    if (wide) PhysicsAction(enabled=!baking,onClick={playing=false;outputSheet=true},modifier=Modifier.testTag("physics-output")) {stringResource(R.string.physics_bake_options)+" · $from…$until"}
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp), verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                        if (!wide) BarButton(DrawingIcons.Tune, stringResource(R.string.physics_bake_options),
                            Modifier.size(48.dp).testTag("physics-output"), !baking) { playing=false; outputSheet=true }
                        PhysicsAction(onClick=::requestExit,modifier=Modifier.weight(1f).testTag("physics-cancel")){stringResource(R.string.cancel)}
                        PhysicsAction(primary=true,enabled=canApply,onClick=::performApply,modifier=Modifier.weight(1f).testTag("physics-apply")){stringResource(R.string.apply)}
                    }
                }
            },selection=focus?.let(scene::layer)?.shownName(),previewMode={
                Text(stringResource(R.string.play_preview_mode),style=MaterialTheme.typography.titleMedium)
                PhysicsPreviewTabs(Overlay.Mesh in overlays) { mesh -> overlays = if (mesh) overlays + Overlay.Mesh else overlays - Overlay.Mesh }
            })
            Column(Modifier.fillMaxWidth().heightIn(max=52.dp).verticalScroll(rememberScrollState())) {
            if (limited || bodies.size > 500) Text(stringResource(R.string.physics_complex))
            for((a,b) in missingDest) Text((scene.layer(a)?.shownName() ?: a.toString())+": "+stringResource(R.string.physics_missing_destination)+" "+b)
            triggerProblem?.let { problem -> Text((scene.layer(problem.bodyId)?.shownName() ?: problem.bodyId.toString()) + ": " + stringResource(if(problem.missingKeys) R.string.physics_source_missing else R.string.physics_sensor_missing)) }
            if (stale || failed) Text(stringResource(if (stale) R.string.physics_stale else R.string.physics_failed))

            if (geometryReady && selected.isNotEmpty() && outputBodies.isEmpty()) Text(stringResource(R.string.physics_range_no_output))
            else if (geometryReady && extendClips && (bodies.size < selected.size || bodies.any { it.first > from || it.last < until }))
                Text(stringResource(R.string.physics_range_keep_trim))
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
        var extend by remember { mutableStateOf(extendClips) }
        val start = params[0].trim().toIntOrNull()?.takeIf { it >= 0 }
        val end = params[1].trim().toIntOrNull()?.takeIf { it >= 0 }
        val editedRange = if (start != null && end != null) physicsFrameRange(start, end, scene.fps) else null
        val px = params[2].toDoubleOrNull()?.takeIf { it.isFinite() && it in 0.0..100.0 }
        val deg = params[3].toDoubleOrNull()?.takeIf { it.isFinite() && it in 0.0..360.0 }
        PhysicsPrompt(onDismissRequest = { outputSheet = false }, title = { Text(stringResource(R.string.physics_bake_options)) },
            text = { Column {
                Text(stringResource(R.string.physics_bake_help), style = MaterialTheme.typography.bodySmall, color = Am.OnDarkDim)
                for ((label, flag, action) in listOf(
                    Triple(R.string.physics_save_setup, persist, { b: Boolean -> persist = b && (!saved.warning || saved.record != null) }),
                    Triple(R.string.palette_copy, duplicate, { b: Boolean -> duplicate = b }),
                    Triple(R.string.physics_optimise, reduce, { b: Boolean -> reduce = b }),
                    Triple(R.string.export_motion_blur, enableBlur, { b: Boolean -> enableBlur = b }))) {
                    PhysicsFlag(stringResource(label), flag, label != R.string.physics_save_setup || !saved.warning || saved.record != null, change = action)
                }
                PhysicsAction(onClick = {
                    val ids = draft.inputs.keys + selected.keys
                    val captured = ids.mapNotNull { id -> scene.layer(id)?.let { id to capturePhysicsInput(it) } }.toMap()
                    history = history.edit(draft.copy(inputs = captured)); dirty = true; playing = false; outputSheet = false
                }) { stringResource(R.string.physics_recapture) }
                PhysicsFlag(stringResource(R.string.physics_range_extend), extend, !baking) { extend = it }
                Text(stringResource(R.string.physics_range_help), style = MaterialTheme.typography.bodySmall, color = Am.OnDarkDim)
                if (editedRange == null) Text(stringResource(R.string.physics_range_invalid), color = MaterialTheme.colorScheme.error)
                val names = listOf(stringResource(R.string.start) + " · " + stringResource(R.string.layer_tool_frame),
                    stringResource(R.string.timing_end) + " · " + stringResource(R.string.layer_tool_frame),
                    stringResource(R.string.caption_position) + " ±px", stringResource(R.string.puppet_rotation) + " ±°")
                val parsed = listOf(start, end, px, deg)
                for (i in names.indices) if (i < 2 || reduce) PhysicsField(params[i],
                    { raw -> params = params.toMutableList().also { it[i] = raw } }, label = { Text(names[i]) },
                    modifier = when (i) {
                        0 -> Modifier.testTag("physics-range-start")
                        1 -> Modifier.testTag("physics-range-end")
                        else -> Modifier
                    }, singleLine = true, isError = parsed[i] == null || (i == 1 && editedRange == null))
            } }, confirmButton = { PhysicsAction(modifier = Modifier.testTag("physics-range-apply"),
                enabled = editedRange != null && (!reduce || (px != null && deg != null)), onClick = {
                val next = checkNotNull(editedRange)
                if (next != outputRange) {
                    playing = false
                    range = next
                    outputRange = next
                    frame = next.first
                }
                dirty = true; saveSettings = persist; extendClips = extend; toCopy = duplicate; optimise = reduce; blur = enableBlur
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
    if(animationSheet) PhysicsAnimationSheet(setup,layers.associate { it.id to it.shownName() },animationFocus,frame,first..last,presets,::configure,variationOnly=randomize, openWorld = pane == PhysicsPane.World) { next ->
        animationSheet=false;frame=next
    }

}

@Composable
internal fun PhysicsFrameStatus(frame:Int,last:Int,fps:Int,contacts:Int) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.layer_tool_frame) + " $frame / $last · " + stringResource(R.string.audio_param_time) + " " + "%.2f s".format(frame.toDouble() / fps), Modifier.testTag("physics-frame-status"), maxLines=1)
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

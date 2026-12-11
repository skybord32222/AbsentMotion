package app.absentmotion.ui.editor

import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import app.absentmotion.R
import app.absentmotion.editor.*
import app.absentmotion.model.shownName
import app.absentmotion.physics.*
import app.absentmotion.platform.sheetDialogProperties
import kotlinx.coroutines.*

@Composable
internal fun PhysicsWorkspace(state: EditorState, close: () -> Unit) {
    val openCopy = LocalOpenPhysicsCopy.current
    var toCopy by remember { mutableStateOf(true) }
    val scene = remember { state.scene }
    val guard = remember { PhysicsApplyGuard(scene) }
    val inputGate = remember { PhysicsSessionGate() }
    var applyJob by remember { mutableStateOf<Job?>(null) }
    fun dismiss() { inputGate.dismiss(); guard.dismiss(); applyJob?.cancel(); close() }
    val first = remember { state.frame.coerceIn(0, scene.lastFrame) }
    val last = scene.lastFrame
    var outputSheet by remember { mutableStateOf(false) }
    var from by remember { mutableIntStateOf(first) }
    var until by remember { mutableIntStateOf(last) }
    var optimise by remember { mutableStateOf(true) }
    var blur by remember { mutableStateOf(false) }
    var positionError by remember { mutableDoubleStateOf(0.5) }
    var angleError by remember { mutableDoubleStateOf(0.1) }
    val layers = remember(scene) { scene.layers }
    val available = remember(scene, first, last) {
        layers.mapNotNull { layer -> physicsBody(scene, layer, first, last, false)?.let { layer.id to it } }.toMap()
    }
    var history by remember { mutableStateOf(PhysicsHistory(WorkspaceSetup(WorldSettings(width = scene.width.toDouble(), height = scene.height.toDouble())))) }
    val setup = history.current
    val selected = setup.enabled
    val dead = setup.dead
    val bodySettings = setup.properties
    val world = setup.world
    var focus by remember { mutableStateOf<Long?>(null) }
    var tool by remember { mutableStateOf(PreviewTool.Pick) }
    var overlays by remember { mutableStateOf(setOf(Overlay.Outline, Overlay.World)) }
    var zoom by remember { mutableDoubleStateOf(1.0) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var loop by remember { mutableStateOf(false) }
    var poseSheet by remember { mutableStateOf<Long?>(null) }
    var worldSheet by remember { mutableStateOf(false) }
    var bodySheet by remember { mutableStateOf<Long?>(null) }
    var frame by remember { mutableIntStateOf(first) }
    var playing by remember { mutableStateOf(false) }
    var baking by remember { mutableStateOf(false) }
    var limited by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    fun configure(next: WorkspaceSetup) = inputGate.edit {
        if (setup.poses !== next.poses && next.poses.any { (id, placement) ->
            available[id]?.placed(placement)?.let { !validPhysicsPose(it.x, false) || !validPhysicsPose(it.y, false) || !validPhysicsPose(it.angle, true) } == true
        }) return@edit
        playing = false
        history = history.edit(next)
    }
    val scope = rememberCoroutineScope()
    val bodies = remember(selected, bodySettings, setup.poses) { selected.map { (id, fixed) -> available.getValue(id).copy(fixed = fixed, settings = bodySettings[id] ?: BodySettings()).placed(setup.poses[id]) } }
    var cache by remember(bodies, world) { mutableStateOf<Pair<Map<Int, Map<Long, PhysicsPose>>, Map<Int, Int>>?>(null) }
    val computed = remember(bodies, world) { java.util.concurrent.atomic.AtomicInteger(0) }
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
        if (bodies.isEmpty()) return@LaunchedEffect
        try {
            cache = withContext(Dispatchers.Default) {
                val job = currentCoroutineContext()
                val frames = last.toLong() - first + 1
                val entries = bodies.sumOf { it.last.toLong() - it.first + 1 }
                if (frames + entries > 500_000L) throw PhysicsPreviewLimit()
                val events = mutableMapOf<Int, Int>()
                buildMap<Int, Map<Long, PhysicsPose>> {
                    simulatePhysics(bodies, first, last, scene.fps, world, { e -> events[e.frame] = (events[e.frame] ?: 0) + 1 }, { job.ensureActive() }) { index, poses ->
                        job.ensureActive()
                        put(index, poses)
                        computed.set(index - first + 1)
                    }
                } to events.toMap()
            }
        } catch (e: CancellationException) { throw e }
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
    Dialog(onDismissRequest = ::dismiss, properties = sheetDialogProperties()) {
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).systemBarsPadding().padding(12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text(stringResource(R.string.physics_tool), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                TextButton(enabled = !baking, onClick = { playing = false; worldSheet = true }) { Text(stringResource(R.string.physics_world)) }
            }
            val poses = cache?.first?.get(frame)
            val preview: @Composable (Modifier) -> Unit = { modifier ->
                Column(modifier) {
            PhysicsPreviewCanvas(Modifier.fillMaxWidth().weight(1f), setup, bodies, poses, cache?.first?.get(frame - 1), scene.fps, frame,
                remember(layers) { layers.associate { it.id to it.shownName() } }, tool, focus, overlays, zoom, pan,
                { z, p -> zoom = z; pan = p }, { focus = it }, { playing = false; frame = focus?.let(available::get)?.first ?: first }, ::configure, editing = !baking)
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                for ((t, label) in listOf(PreviewTool.Pick to R.string.a11y_select_layer, PreviewTool.Pan to R.string.camera_move_pan,
                    PreviewTool.Move to R.string.a11y_tab_move, PreviewTool.Rotate to R.string.a11y_tab_rotate,
                    PreviewTool.Launch to R.string.draw_pressure_speed, PreviewTool.Gravity to R.string.physics_gravity)) {
                    FilterChip(selected = tool == t, enabled = !baking, onClick = { tool = t }, label = { Text(stringResource(label)) })
                }
                TextButton(onClick = { zoom = 1.0; pan = Offset.Zero }) { Text(stringResource(R.string.media_fill_fit)) }
            }
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                for ((overlay, label) in listOf(Overlay.Outline to R.string.caption_outline, Overlay.Centre to R.string.border_center,
                    Overlay.Names to R.string.desk_name, Overlay.Velocity to R.string.draw_pressure_speed, Overlay.World to R.string.physics_world)) {
                    FilterChip(selected = overlay in overlays, onClick = { overlays = if (overlay in overlays) overlays - overlay else overlays + overlay }, label = { Text(stringResource(label)) })
                }
                focus?.takeIf { it in selected }?.let { id ->
                    TextButton(enabled = !baking, onClick = { playing = false; poseSheet = id }) { Text(stringResource(R.string.caption_position)) }
                    TextButton(enabled = !baking, onClick = { configure(setup.copy(hidden = if (id in setup.hidden) setup.hidden - id else setup.hidden + id)) }) { Text(stringResource(R.string.effects_visibility)) }
                    TextButton(enabled = !baking, onClick = { configure(setup.copy(colours = setup.colours + (id to (((setup.colours[id] ?: 0) + 1) % bodyPalette.size)))) }) { Text(stringResource(R.string.blend_color)) }
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                TextButton(enabled = history.canUndo && !baking, onClick = { inputGate.edit { playing = false; history = history.undo() } }) { Text(stringResource(R.string.play_undo)) }
                TextButton(enabled = history.canRedo && !baking, onClick = { inputGate.edit { playing = false; history = history.redo() } }) { Text(stringResource(R.string.play_redo)) }
                TextButton(enabled = cache != null && !baking, onClick = { playing = false; frame = first }) { Text(stringResource(R.string.desk_menu_go_start)) }
                TextButton(enabled = cache != null && !baking, onClick = { playing = false; frame = previewStep(frame, -1, first..last, loop) }) { Text(stringResource(R.string.draw_previous_frame)) }
                TextButton(enabled = cache != null && !baking, onClick = { playing = false; frame = previewStep(frame, 1, first..last, loop) }) { Text(stringResource(R.string.draw_next_frame)) }
                FilterChip(selected = loop, onClick = { loop = !loop }, label = { Text(stringResource(R.string.loop)) })
            }
            Text(stringResource(R.string.layer_tool_frame) + " $frame / $last · " + stringResource(R.string.audio_param_time) + " " + "%.2f s".format(frame.toDouble() / scene.fps))
            if ((cache?.second?.get(frame) ?: 0) > 0) Text(stringResource(R.string.physics_contacts) + ": " + cache?.second?.get(frame))
            if (last > first) Slider(value = frame.toFloat(), onValueChange = { playing = false; frame = it.toInt() },
                valueRange = first.toFloat()..last.toFloat(), enabled = cache != null && !baking)
                }
            }
            val listing: @Composable (Modifier) -> Unit = { modifier ->
            LazyColumn(modifier) {
                items(layers, key = { it.id }) { layer ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Text((if (focus == layer.id) "● " else "") + layer.shownName(), Modifier.weight(1f).clickable { focus = layer.id })
                        val mode = selected[layer.id]
                        if (mode != null) TextButton(enabled = !baking, onClick = {
                            playing = false
                            bodySheet = layer.id
                        }) { Text(stringResource(R.string.settings)) }
                        if (layer.id !in available) Text(stringResource(R.string.physics_unavailable))
                        else TextButton(enabled = !baking, onClick = {
                            playing = false
                            focus = layer.id
                            configure(if (layer.id in dead) setup.copy(dead = dead - layer.id)
                            else when (mode) {
                                null -> setup.copy(enabled = selected + (layer.id to false))
                                false -> setup.copy(enabled = selected + (layer.id to true))
                                true -> setup.copy(dead = dead + layer.id, enabled = selected - layer.id)
                            })
                        }) { Text(stringResource(if (layer.id in dead) R.string.physics_dead else when(mode) { null -> R.string.audio_choice_off; false -> R.string.physics_dynamic; true -> R.string.physics_static })) }
                    }
                }
            }
            }
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                if (maxWidth >= 700.dp || maxWidth > maxHeight * 1.5f) Row(Modifier.fillMaxSize()) {
                    preview(Modifier.weight(2f).fillMaxHeight()); listing(Modifier.weight(1f).fillMaxHeight())
                } else Column(Modifier.fillMaxSize()) {
                    preview(Modifier.fillMaxWidth().weight(3f)); listing(Modifier.fillMaxWidth().weight(1f))
                }
            }
            if (limited || bodies.size > 500) Text(stringResource(R.string.physics_complex))
            if (stale || failed) Text(stringResource(if (stale) R.string.physics_stale else R.string.physics_failed))
            else if (baking) LinearProgressIndicator(Modifier.fillMaxWidth())
            else if (bodies.isNotEmpty() && cache == null) LinearProgressIndicator(progress = { progress }, Modifier.fillMaxWidth())
            TextButton(enabled = !baking, onClick = { playing = false; outputSheet = true }) {
                Text(stringResource(R.string.physics_bake_options) + " · " + stringResource(if (toCopy) R.string.palette_copy else R.string.apply) + " · $from…$until")
            }
            Row {
                TextButton(enabled = cache != null && !baking, onClick = { if (!playing && frame == last) frame = first; playing = !playing }) {
                    Text(stringResource(if (playing) R.string.play_pause else R.string.play_play))
                }
                TextButton(onClick = ::dismiss) { Text(stringResource(R.string.cancel)) }
                TextButton(enabled = cache != null && (!toCopy || openCopy != null) && !stale && !baking && bodies.any { !it.fixed || (setup.poses[it.id] ?: Placement()) != Placement() }, onClick = {
                    val samples = cache?.first ?: return@TextButton
                    val dynamic = bodies.filter { !it.fixed || (setup.poses[it.id] ?: Placement()) != Placement() }.map { it.id }.toSet()
                    playing = false
                    if (!inputGate.beginBake()) return@TextButton
                    baking = true
                    val root = state.project
                    val path = state.groupPath.toList()
                    val copyRequested = toCopy
                    val copyTitle = root.title
                    applyJob = scope.launch {
                        var staged: app.absentmotion.library.PhysicsProjectCopy? = null
                        try {
                            val contacts = cache?.second?.keys.orEmpty().flatMap { listOf(it - 1, it, it + 1) }.toSet()
                            val options = PhysicsBakeOptions(optimise, positionError, angleError, contacts, blur)
                            val range = from..until
                            check(bodies.any { it.id in dynamic && it.first <= range.last && it.last >= range.first })
                            val result = withContext(Dispatchers.Default) {
                                val job = currentCoroutineContext()
                                bakePhysics(scene, samples.filterKeys { it in range }, dynamic, options) { job.ensureActive() }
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
                            } else check(guard.applyIfCurrent(state.scene) {
                                state.edit { current -> if (current.node === scene.node) result else current }
                                if (state.scene.node === scene.node && result.node != scene.node) failed = true else close()
                            })
                        } catch (e: CancellationException) { throw e }
                        catch (_: Exception) { failed = true }
                        finally {
                            try { withContext(NonCancellable + Dispatchers.IO) { staged?.discard() } }
                            catch (_: Exception) { failed = true }
                            finally { inputGate.endBake(); baking = false }
                        }
                    }
                }) { Text(stringResource(R.string.apply)) }
            }
        }
    }
    if (outputSheet) {
        var params by remember { mutableStateOf(listOf(from.toString(), until.toString(), positionError.toString(), angleError.toString())) }
        var duplicate by remember { mutableStateOf(toCopy) }
        var reduce by remember { mutableStateOf(optimise) }
        var enableBlur by remember { mutableStateOf(blur) }
        val start = params[0].toIntOrNull()?.takeIf { it in first..last }
        val end = params[1].toIntOrNull()?.takeIf { it in (start ?: first)..last }
        val px = params[2].toDoubleOrNull()?.takeIf { it.isFinite() && it in 0.0..100.0 }
        val deg = params[3].toDoubleOrNull()?.takeIf { it.isFinite() && it in 0.0..360.0 }
        AlertDialog(onDismissRequest = { outputSheet = false }, title = { Text(stringResource(R.string.physics_bake_options)) },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                for ((label, flag, action) in listOf(
                    Triple(R.string.palette_copy, duplicate, { b: Boolean -> duplicate = b }),
                    Triple(R.string.physics_optimise, reduce, { b: Boolean -> reduce = b }),
                    Triple(R.string.export_motion_blur, enableBlur, { b: Boolean -> enableBlur = b }))) {
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) { Checkbox(flag, action); Text(stringResource(label)) }
                }
                val names = listOf(stringResource(R.string.start), stringResource(R.string.timing_end),
                    stringResource(R.string.caption_position) + " ±px", stringResource(R.string.puppet_rotation) + " ±°")
                val parsed = listOf(start, end, px, deg)
                for (i in names.indices) if (i < 2 || reduce) OutlinedTextField(params[i],
                    { raw -> params = params.toMutableList().also { it[i] = raw } }, label = { Text(names[i]) },
                    singleLine = true, isError = parsed[i] == null)
            } }, confirmButton = { TextButton(enabled = start != null && end != null && (!reduce || (px != null && deg != null)), onClick = {
                from = start!!; until = end!!; toCopy = duplicate; optimise = reduce; blur = enableBlur
                positionError = px ?: positionError; angleError = deg ?: angleError; outputSheet = false
            }) { Text(stringResource(R.string.apply)) } }, dismissButton = { TextButton(onClick = { outputSheet = false }) { Text(stringResource(R.string.cancel)) } })
    }
    poseSheet?.let { id ->
        val original = available.getValue(id)
        val start = original.placed(setup.poses[id])
        var inputs by remember(id) { mutableStateOf(listOf(start.x, start.y, start.angle).map(Double::toString)) }
        val values = inputs.mapIndexed { index, raw -> raw.toDoubleOrNull()?.takeIf { validPhysicsPose(it, index == 2) } }
        AlertDialog(onDismissRequest = { poseSheet = null }, title = { Text(stringResource(R.string.caption_position)) },
            text = { Column {
                listOf("X (px)", "Y (px)", stringResource(R.string.puppet_rotation) + " (°)").forEachIndexed { index, label ->
                    OutlinedTextField(inputs[index], { value -> inputs = inputs.toMutableList().also { it[index] = value } },
                        label = { Text(label) }, singleLine = true, isError = values[index] == null)
                }
            } }, confirmButton = { TextButton(enabled = values.none { it == null }, onClick = {
                configure(setup.copy(poses = setup.poses + (id to Placement(values[0]!!-original.x, values[1]!!-original.y, values[2]!!-original.angle))))
                poseSheet = null
            }) { Text(stringResource(R.string.apply)) } }, dismissButton = { TextButton(onClick = { poseSheet = null }) { Text(stringResource(R.string.cancel)) } })
    }
    val editId = bodySheet
    if (worldSheet || editId != null) {
        fun dismissSettings() { worldSheet = false; bodySheet = null }
        PhysicsSettingsSheet(
            if (editId == null) stringResource(R.string.physics_world) else layers.first { it.id == editId }.shownName(),
            if (editId == null) null else bodySettings[editId] ?: BodySettings(), world, selected[editId] == true, ::dismissSettings,
        ) { body, changedWorld ->
            if (editId != null && body != null) configure(setup.copy(properties = bodySettings + (editId to body)))
            else configure(setup.copy(world = changedWorld))
            dismissSettings()
        }
    }

}

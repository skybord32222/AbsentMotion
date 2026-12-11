package app.absentmotion.ui.editor

import androidx.compose.foundation.Canvas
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
    val scene = remember { state.scene }
    val guard = remember { PhysicsApplyGuard(scene) }
    var applyJob by remember { mutableStateOf<Job?>(null) }
    fun dismiss() { guard.dismiss(); applyJob?.cancel(); close() }
    val first = remember { state.frame.coerceIn(0, scene.lastFrame) }
    val last = scene.lastFrame
    val layers = remember(scene) { scene.layers }
    val available = remember(scene, first, last) {
        layers.mapNotNull { layer -> physicsBody(scene, layer, first, last, false)?.let { layer.id to it } }.toMap()
    }
    var selected by remember { mutableStateOf(emptyMap<Long, Boolean>()) }
    var dead by remember { mutableStateOf(emptySet<Long>()) }
    var bodySettings by remember { mutableStateOf(emptyMap<Long, BodySettings>()) }
    var world by remember { mutableStateOf(WorldSettings(width = scene.width.toDouble(), height = scene.height.toDouble())) }
    var worldSheet by remember { mutableStateOf(false) }
    var bodySheet by remember { mutableStateOf<Long?>(null) }
    var frame by remember { mutableIntStateOf(first) }
    var playing by remember { mutableStateOf(false) }
    var baking by remember { mutableStateOf(false) }
    var limited by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val bodies = remember(selected, bodySettings) { selected.map { (id, fixed) -> available.getValue(id).copy(fixed = fixed, settings = bodySettings[id] ?: BodySettings()) } }
    var cache by remember(bodies, world) { mutableStateOf<Pair<Map<Int, Map<Long, PhysicsPose>>, Map<Int, Int>>?>(null) }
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
                    }
                } to events.toMap()
            }
        } catch (e: CancellationException) { throw e }
        catch (_: PhysicsPreviewLimit) { limited = true; failed = true }
        catch (_: Exception) { failed = true }
    }
    LaunchedEffect(playing) {
        if (playing && frame == last) frame = first
        while (playing && frame < last) { delay((1000L / scene.fps).coerceAtLeast(1)); frame++ }
        playing = false
    }
    Dialog(onDismissRequest = ::dismiss, properties = sheetDialogProperties()) {
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).systemBarsPadding().padding(12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text(stringResource(R.string.physics_tool), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                TextButton(enabled = !baking, onClick = { playing = false; worldSheet = true }) { Text(stringResource(R.string.physics_world)) }
            }
            val poses = cache?.first?.get(frame)
            Canvas(Modifier.fillMaxWidth().weight(1f).background(Color(0xff202327))) {
                val scale = minOf(size.width / scene.width.coerceAtLeast(1), size.height / scene.height.coerceAtLeast(1))
                val left = (size.width - scene.width * scale) / 2
                val top = (size.height - scene.height * scale) / 2
                drawRect(Color(0xff303640), Offset(left, top), Size(scene.width * scale, scene.height * scale))
                for (body in bodies) {
                    val pose = poses?.get(body.id) ?: if (frame == body.first) PhysicsPose(body.x, body.y, body.angle) else continue
                    val centre = Offset(left + pose.x.toFloat() * scale, top + pose.y.toFloat() * scale)
                    val w = body.width.toFloat() * scale
                    val h = body.height.toFloat() * scale
                    val color = if (body.fixed) Color(0xffa8b5c8) else Color(0xff53d7ad)
                    if (body.shape == PhysicsShape.Circle) drawCircle(color, w / 2, centre)
                    else rotate(pose.angle.toFloat(), centre) { drawRect(color, centre - Offset(w/2, h/2), Size(w,h)) }
                }
            }
            Text(stringResource(R.string.layer_tool_frame) + " $frame / $last")
            if ((cache?.second?.get(frame) ?: 0) > 0) Text(stringResource(R.string.physics_contacts) + ": " + cache?.second?.get(frame))
            if (last > first) Slider(value = frame.toFloat(), onValueChange = { playing = false; frame = it.toInt() },
                valueRange = first.toFloat()..last.toFloat(), enabled = cache != null && !baking)
            LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                items(layers, key = { it.id }) { layer ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Text(layer.shownName(), Modifier.weight(1f))
                        val mode = selected[layer.id]
                        if (mode != null) TextButton(enabled = !baking, onClick = {
                            playing = false
                            bodySheet = layer.id
                        }) { Text(stringResource(R.string.settings)) }
                        if (layer.id !in available) Text(stringResource(R.string.physics_unavailable))
                        else TextButton(enabled = !baking, onClick = {
                            playing = false
                            if (layer.id in dead) dead = dead - layer.id
                            else selected = when (mode) {
                                null -> selected + (layer.id to false)
                                false -> selected + (layer.id to true)
                                true -> { dead = dead + layer.id; selected - layer.id }
                            }
                        }) { Text(stringResource(if (layer.id in dead) R.string.physics_dead else when(mode) { null -> R.string.audio_choice_off; false -> R.string.physics_dynamic; true -> R.string.physics_static })) }
                    }
                }
            }
            if (limited || bodies.size > 500) Text(stringResource(R.string.physics_complex))
            if (stale || failed) Text(stringResource(if (stale) R.string.physics_stale else R.string.physics_failed))
            else if ((bodies.isNotEmpty() && cache == null) || baking) LinearProgressIndicator(Modifier.fillMaxWidth())
            Row {
                TextButton(enabled = cache != null && !baking, onClick = { playing = !playing }) {
                    Text(stringResource(if (playing) R.string.play_pause else R.string.play_play))
                }
                TextButton(onClick = ::dismiss) { Text(stringResource(R.string.cancel)) }
                TextButton(enabled = cache != null && !stale && !baking && bodies.any { !it.fixed }, onClick = {
                    val samples = cache?.first ?: return@TextButton
                    val dynamic = selected.filterValues { !it }.keys
                    playing = false
                    baking = true
                    applyJob = scope.launch {
                        try {
                            val result = withContext(Dispatchers.Default) { bakePhysics(scene, samples, dynamic) }
                            guard.applyIfCurrent(state.scene) {
                                state.edit { current -> if (current.node === scene.node) result else current }
                                if (state.scene.node === scene.node && result.node != scene.node) failed = true else close()
                            }
                        } catch (e: CancellationException) { throw e }
                        catch (_: Exception) { failed = true }
                        finally { baking = false }
                    }
                }) { Text(stringResource(R.string.apply)) }
            }
        }
    }
    val editId = bodySheet
    if (worldSheet || editId != null) {
        fun dismissSettings() { worldSheet = false; bodySheet = null }
        PhysicsSettingsSheet(
            if (editId == null) stringResource(R.string.physics_world) else layers.first { it.id == editId }.shownName(),
            if (editId == null) null else bodySettings[editId] ?: BodySettings(), world, selected[editId] == true, ::dismissSettings,
        ) { body, changedWorld ->
            if (editId != null && body != null) bodySettings = bodySettings + (editId to body)
            else world = changedWorld
            dismissSettings()
        }
    }

}

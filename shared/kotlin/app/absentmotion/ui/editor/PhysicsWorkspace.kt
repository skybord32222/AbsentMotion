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
    var frame by remember { mutableIntStateOf(first) }
    var playing by remember { mutableStateOf(false) }
    var baking by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val bodies = remember(selected) { selected.map { (id, fixed) -> available.getValue(id).copy(fixed = fixed) } }
    var cache by remember(bodies) { mutableStateOf<Map<Int, Map<Long, PhysicsPose>>?>(null) }
    val stale = state.scene.node !== scene.node
    LaunchedEffect(bodies) {
        frame = first
        playing = false
        failed = false
        if (bodies.isEmpty()) return@LaunchedEffect
        try {
            cache = withContext(Dispatchers.Default) {
                val job = currentCoroutineContext()
                val frames = last.toLong() - first + 1
                val entries = bodies.sumOf { it.last.toLong() - it.first + 1 }
                require(frames + entries <= 500_000L)
                buildMap {
                    simulatePhysics(bodies, first, last, scene.fps) { index, poses ->
                        job.ensureActive()
                        put(index, poses)
                    }
                }
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { failed = true }
    }
    LaunchedEffect(playing) {
        if (playing && frame == last) frame = first
        while (playing && frame < last) { delay((1000L / scene.fps).coerceAtLeast(1)); frame++ }
        playing = false
    }
    Dialog(onDismissRequest = ::dismiss, properties = sheetDialogProperties()) {
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).systemBarsPadding().padding(12.dp)) {
            Text(stringResource(R.string.physics_tool), style = MaterialTheme.typography.titleLarge)
            val poses = cache?.get(frame)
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
            if (last > first) Slider(value = frame.toFloat(), onValueChange = { playing = false; frame = it.toInt() },
                valueRange = first.toFloat()..last.toFloat(), enabled = cache != null && !baking)
            LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                items(layers, key = { it.id }) { layer ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Text(layer.shownName(), Modifier.weight(1f))
                        val mode = selected[layer.id]
                        if (layer.id !in available) Text(stringResource(R.string.physics_unavailable))
                        else TextButton(enabled = !baking, onClick = {
                            playing = false
                            selected = when (mode) {
                                null -> selected + (layer.id to false)
                                false -> selected + (layer.id to true)
                                true -> selected - layer.id
                            }
                        }) { Text(stringResource(when(mode) { null -> R.string.audio_choice_off; false -> R.string.physics_dynamic; true -> R.string.physics_static })) }
                    }
                }
            }
            if (stale || failed) Text(stringResource(if (stale) R.string.physics_stale else R.string.physics_failed))
            else if ((bodies.isNotEmpty() && cache == null) || baking) LinearProgressIndicator(Modifier.fillMaxWidth())
            Row {
                TextButton(enabled = cache != null && !baking, onClick = { playing = !playing }) {
                    Text(stringResource(if (playing) R.string.play_pause else R.string.play_play))
                }
                TextButton(onClick = ::dismiss) { Text(stringResource(R.string.cancel)) }
                TextButton(enabled = cache != null && !stale && !baking && bodies.any { !it.fixed }, onClick = {
                    val samples = cache ?: return@TextButton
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
}

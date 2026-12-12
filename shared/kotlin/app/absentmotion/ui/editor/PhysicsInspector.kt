package app.absentmotion.ui.editor

import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.absentmotion.R
import app.absentmotion.physics.*

internal fun behaviorLabel(mode: BodyBehavior?) = when (mode) {
    null -> R.string.physics_static
    BodyBehavior.Dynamic -> R.string.physics_dynamic
    BodyBehavior.Kinematic -> R.string.physics_kinematic
    BodyBehavior.Triggered -> R.string.physics_triggered
    BodyBehavior.Dormant -> R.string.physics_dormant
    BodyBehavior.Driven -> R.string.physics_driven
}

@Composable
internal fun PhysicsDetailTabs(advanced: Boolean, select: (Boolean) -> Unit) {
    PhysicsTabStrip(2) {
        PhysicsTab("physics-basic", stringResource(R.string.onboarding_speed_basic), null, !advanced) { select(false) }
        PhysicsTab("physics-advanced", stringResource(R.string.settings_section_advanced), null, advanced) { select(true) }
    }
}

@Composable
internal fun PhysicsWorldFields(w: WorldSettings, advanced: Boolean, enabled: Boolean, set: (WorldSettings) -> Unit) {
    val defaults = WorldSettings(width = w.width, height = w.height)
    if (!advanced) {
        PhysicsVector(w.direction, w.gravity, "m/s²")
        for (p in listOf(PhysicsProperty.Gravity, PhysicsProperty.Direction)) {
            PhysicsInspectorValue(p, w.value(p), enabled) { set(w.set(p, it)) }
        }
        PhysicsNumberEdit(stringResource(R.string.puppet_scale) + " px/m", w.pixelsPerMetre, 1.0..10000.0, enabled,
            default = defaults.pixelsPerMetre) { set(w.copy(pixelsPerMetre = it)) }
        Text(stringResource(R.string.physics_walls), style = MaterialTheme.typography.titleMedium)
        for ((side, label) in listOf(Boundary.Top to R.string.caption_position_top, Boundary.Bottom to R.string.caption_position_bottom,
            Boundary.Left to R.string.physics_left, Boundary.Right to R.string.physics_right)) {
            PhysicsFlag(stringResource(label), side in w.walls, enabled, Modifier.testTag("physics-wall-$side")) { on ->
                set(w.copy(walls = if (on) w.walls + side else w.walls - side))
            }
        }
    } else {
        PhysicsNumberEdit(stringResource(R.string.physics_substeps), w.substeps.toDouble(), 1.0..16.0, enabled, true,
            defaults.substeps.toDouble()) { set(w.copy(substeps = it.toInt())) }
        PhysicsNumberEdit(stringResource(R.string.physics_divider) + " ×", w.divider, 0.01..100.0, enabled,
            default = defaults.divider) { set(w.copy(divider = it)) }
        PhysicsNumberEdit(stringResource(R.string.compress_quality), w.iterations.toDouble(), 1.0..32.0, enabled, true,
            defaults.iterations.toDouble()) { set(w.copy(iterations = it.toInt())) }
        PhysicsFlag(stringResource(R.string.physics_response), w.response, enabled) { set(w.copy(response = it)) }
        PhysicsFlag(stringResource(R.string.physics_ccd), w.continuous, enabled) { set(w.copy(continuous = it)) }
        PhysicsResetAll(enabled, R.string.physics_scope_world) { set(defaults) }
    }
}

@Composable
internal fun PhysicsBodyBasics(
    b: BodySettings, fixed: Boolean, enabled: Boolean, mesh: PhysicsMesh?, sensors: Map<Long, String>,
    behavior: (BodyBehavior?) -> Unit, set: (BodySettings) -> Unit,
) {
    Text(stringResource(R.string.loop_mode), style = MaterialTheme.typography.titleMedium)
    PhysicsSegments("behavior", listOf(BodyBehavior.Dynamic, null, BodyBehavior.Kinematic, BodyBehavior.Triggered,
        BodyBehavior.Dormant, BodyBehavior.Driven), if (fixed) null else b.behavior, enabled, { stringResource(behaviorLabel(it)) }, behavior)
    if (!fixed) when (b.behavior) {
        BodyBehavior.Dynamic -> Unit
        BodyBehavior.Triggered -> {
            Text(stringResource(R.string.physics_trigger_sensor))
            if (b.triggerSensor !in sensors) Text(stringResource(R.string.physics_sensor_missing))
            PhysicsSegments("sensor", sensors.keys.toList(), b.triggerSensor, enabled, { sensors[it].orEmpty() }) {
                set(b.copy(triggerSensor = it))
            }
            PhysicsSegments("policy", TriggerPolicy.entries, b.triggerPolicy, enabled, { it.name }) { set(b.copy(triggerPolicy = it)) }
        }
        BodyBehavior.Kinematic -> {
            PhysicsSegments("handoff", Handoff.entries, b.handoff, enabled, { stringResource(when (it) {
                Handoff.LastKey -> R.string.physics_last_key
                Handoff.Frame -> R.string.layer_tool_frame
                Handoff.Never -> R.string.physics_never
            }) }) { set(b.copy(handoff = it)) }
            if (b.handoff == Handoff.Frame) PhysicsNumberEdit(stringResource(R.string.layer_tool_frame), b.handoffFrame.toDouble(),
                0.0..Int.MAX_VALUE.toDouble(), enabled, true, 0.0) { set(b.copy(handoffFrame = it.toInt())) }
        }
        BodyBehavior.Dormant -> PhysicsSegments("wait", DormantWait.entries, b.wait, enabled,
            { stringResource(if (it == DormantWait.Fixed) R.string.physics_static else R.string.physics_no_gravity) }) { set(b.copy(wait = it)) }
        BodyBehavior.Driven -> {
            for (p in listOf(PhysicsProperty.Tension, PhysicsProperty.Damping)) PhysicsInspectorValue(p, b.value(p), enabled) { set(b.set(p, it)) }
            val anchor = b.followAnchor(mesh)
            val centre = BodySettings().followAnchor(mesh)
            PhysicsNumberEdit(stringResource(R.string.physics_anchor) + " X px", anchor.x, -1e7..1e7, enabled, default = centre.x) {
                set(b.copy(anchorX = it, anchorY = anchor.y, anchorExplicit = true))
            }
            PhysicsNumberEdit(stringResource(R.string.physics_anchor) + " Y px", anchor.y, -1e7..1e7, enabled, default = centre.y) {
                set(b.copy(anchorX = anchor.x, anchorY = it, anchorExplicit = true))
            }
        }
    }
    Text(stringResource(R.string.physics_mesh), style = MaterialTheme.typography.titleMedium)
    PhysicsSegments("geometry", ColliderMode.entries, b.geometry, enabled, { stringResource(geometryLabel(it)) }) { set(b.copy(geometry = it)) }
    for (p in listOf(PhysicsProperty.Density, PhysicsProperty.Friction, PhysicsProperty.Bounce)) {
        PhysicsInspectorValue(p, b.value(p), enabled) { set(b.set(p, it)) }
    }
    PhysicsVector(b.direction, b.speed, "m/s")
    PhysicsNumberEdit(stringResource(R.string.draw_pressure_speed) + " m/s", b.speed, 0.0..1000.0, enabled, default = 0.0) { set(b.copy(speed = it)) }
    PhysicsNumberEdit(stringResource(R.string.track_direction) + " °", b.direction, -36000.0..36000.0, enabled, default = 0.0) { set(b.copy(direction = it)) }
    PhysicsNumberEdit(stringResource(R.string.motion_spin) + " °/s", b.spin, -36000.0..36000.0, enabled && !fixed, default = 0.0) { set(b.copy(spin = it)) }
    PhysicsFlag(stringResource(R.string.physics_fixed_rotation), b.fixedRotation, enabled && !fixed) { set(b.copy(fixedRotation = it)) }
}

@Composable
internal fun PhysicsBodyAdvanced(
    b: BodySettings, fixed: Boolean, enabled: Boolean, destinations: Map<Long, String>, set: (BodySettings) -> Unit,
) {
    Text(stringResource(R.string.physics_collision), style = MaterialTheme.typography.titleMedium)
    PhysicsSegments("collision", CollisionMode.entries, b.mode, enabled, { stringResource(when (it) {
        CollisionMode.Solid -> R.string.physics_solid
        CollisionMode.Sensor -> R.string.physics_sensor
        CollisionMode.Disabled -> R.string.audio_choice_off
    }) }) { set(b.copy(mode = it)) }
    if (b.effectiveMode != b.mode) Text(stringResource(R.string.physics_collision) + ": " + stringResource(R.string.physics_sensor))
    Text(stringResource(R.string.physics_mesh) + " · " + stringResource(R.string.compress_quality))
    PhysicsSegments("precision", (1..4).toList(), b.precision, enabled, { it.toString() }) { set(b.copy(precision = it)) }
    Text(stringResource(R.string.structure_group))
    PhysicsSegments("group", (0..4).toList(), b.group, enabled, { ('A' + it).toString() }) { set(b.copy(group = it)) }
    Text(stringResource(R.string.physics_collide_with))
    FlowRow(Modifier.fillMaxWidth()) {
        for (i in 0..4) PhysicsCheck(('A' + i).toString(), b.mask and (1 shl i) != 0,
            Modifier.widthIn(min = 48.dp).testTag("physics-mask-$i"), enabled) { set(b.copy(mask = b.mask xor (1 shl i))) }
    }
    PhysicsFlag(stringResource(R.string.physics_export_contacts), b.exportContacts, enabled) { set(b.copy(exportContacts = it)) }
    for (p in listOf(PhysicsProperty.LinearDrag, PhysicsProperty.AngularDrag, PhysicsProperty.BodyGravity)) {
        PhysicsInspectorValue(p, b.value(p), enabled) { set(b.set(p, it)) }
    }
    PhysicsFlag(stringResource(R.string.physics_waterlike), b.fluid.enabled, enabled) { set(b.copy(fluid = b.fluid.copy(enabled = it))) }
    if (b.fluid.enabled) for (p in listOf(PhysicsProperty.FluidDensity, PhysicsProperty.FluidDrag, PhysicsProperty.FluidLift)) {
        PhysicsInspectorValue(p, b.value(p), enabled) { set(b.set(p, it)) }
    }
    val fields = b.fields
    fun field(next: FieldSettings) = set(b.copy(fields = next))
    Text(stringResource(R.string.physics_magnetic_field), style = MaterialTheme.typography.titleMedium)
    PhysicsSegments("magnet", Magnet.entries, fields.magnet, enabled, { stringResource(when (it) {
        Magnet.Off -> R.string.audio_choice_off
        Magnet.Attract -> R.string.physics_field_attract
        Magnet.Repel -> R.string.physics_field_repel
    }) }) { field(fields.copy(magnet = it)) }
    if (fields.magnet != Magnet.Off) for (p in listOf(PhysicsProperty.MagneticStrength, PhysicsProperty.MagneticRange)) {
        PhysicsInspectorValue(p, b.value(p), enabled) { set(b.set(p, it)) }
    }
    if (!fixed) PhysicsFlag(stringResource(R.string.physics_field_accept), fields.accept, enabled) { field(fields.copy(accept = it)) }
    PhysicsFlag(stringResource(R.string.physics_pulse), fields.pulse, enabled) { field(fields.copy(pulse = it)) }
    if (fields.pulse) {
        val defaults = FieldSettings()
        PhysicsNumberEdit(stringResource(R.string.layer_tool_frame), fields.pulseFrame, 0.0..Int.MAX_VALUE.toDouble(), enabled,
            default = defaults.pulseFrame) { field(fields.copy(pulseFrame = it)) }
        PhysicsNumberEdit(stringResource(R.string.physics_pulse_radius) + " px", fields.pulseReach, 0.0..1e7, enabled,
            default = defaults.pulseReach) { field(fields.copy(pulseReach = it)) }
        PhysicsNumberEdit(stringResource(R.string.physics_pulse_budget) + " N·s", fields.impulse, 0.0..10000.0, enabled,
            default = defaults.impulse) { field(fields.copy(impulse = it)) }
        PhysicsNumberEdit(stringResource(R.string.physics_pulse_rays), fields.rays.toDouble(), 1.0..2048.0, enabled, true,
            defaults.rays.toDouble()) { field(fields.copy(rays = it.toInt())) }
    }
    PhysicsPortalFields(b, fixed, enabled, destinations, set)
    PhysicsResetAll(enabled, R.string.physics_scope_layer) { set(BodySettings()) }
}

@Composable
private fun PhysicsPortalFields(b: BodySettings, fixed: Boolean, enabled: Boolean, destinations: Map<Long, String>, set: (BodySettings) -> Unit) {
    val jump = b.jump
    fun update(next: JumpSettings) = set(b.copy(jump = next))
    if (!fixed) PhysicsFlag(stringResource(R.string.physics_teleportable), jump.enabled, enabled) { update(jump.copy(enabled = it)) }
    if (!fixed && jump.enabled) {
        PhysicsSegments("contact", listOf(true, false), jump.begin, enabled, {
            stringResource(if (it) R.string.physics_contact_begin else R.string.physics_contact_end)
        }) { update(jump.copy(begin = it)) }
        Text(stringResource(R.string.beat_target))
        PhysicsSegments("jump", listOf(null) + destinations.keys, jump.target, enabled,
            { if (it == null) stringResource(R.string.physics_self) else destinations.getValue(it) }) { update(jump.copy(target = it)) }
        PhysicsFlag(stringResource(R.string.physics_initial_position), jump.initialPosition, enabled) { update(jump.copy(initialPosition = it)) }
        PhysicsFlag(stringResource(R.string.physics_reset_rotation), jump.resetRotation, enabled) { update(jump.copy(resetRotation = it)) }
        for (linear in listOf(true, false)) key(linear) {
            Text(stringResource(if (linear) R.string.physics_linear_source else R.string.physics_angular_source))
            PhysicsSegments("velocity-$linear", VelocitySource.entries, if (linear) jump.linear else jump.angular, enabled,
                { it.name.replace(Regex("([a-z])([A-Z])"), "$1 $2") }) {
                update(if (linear) jump.copy(linear = it) else jump.copy(angular = it))
            }
        }
        PhysicsNumberEdit(stringResource(R.string.physics_velocity_factor), jump.factor, -100.0..100.0, enabled,
            default = JumpSettings().factor) { update(jump.copy(factor = it)) }
    }
    PhysicsFlag(stringResource(R.string.physics_portal), b.portal.enabled, enabled) { set(b.copy(portal = b.portal.copy(enabled = it))) }
    if (b.portal.enabled) {
        Text(stringResource(R.string.beat_target))
        PhysicsSegments("portal", listOf(null) + destinations.keys, b.portal.target, enabled,
            { if (it == null) stringResource(R.string.physics_traveler_target) else destinations.getValue(it) }) { set(b.copy(portal = b.portal.copy(target = it))) }
        PhysicsFlag(stringResource(R.string.physics_invert_spin), b.portal.invert, enabled) { set(b.copy(portal = b.portal.copy(invert = it))) }
    }
}

@Composable
private fun PhysicsResetAll(enabled: Boolean, scopeLabel: Int, reset: () -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    PhysicsAction({ confirm = true }, Modifier.testTag("physics-reset-all"), enabled) { stringResource(R.string.desk_shortcuts_reset_all) }
    if (confirm) PhysicsPrompt({ confirm = false }, { Text(stringResource(R.string.desk_shortcuts_reset_all)) },
        { Text(stringResource(scopeLabel)) },
        { PhysicsAction({ confirm = false; reset() }, enabled = enabled, primary = true) { stringResource(R.string.audiofx_reset) } },
        { PhysicsAction({ confirm = false }, Modifier.testTag("physics-reset-cancel")) { stringResource(R.string.cancel) } })
}

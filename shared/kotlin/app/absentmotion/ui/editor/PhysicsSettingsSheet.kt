package app.absentmotion.ui.editor

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import app.absentmotion.R
import app.absentmotion.physics.*
import app.absentmotion.platform.sheetDialogProperties

private data class NumberField(val label: Int, val units: String, val value: Double, val min: Double, val max: Double, val integer: Boolean = false)

@Composable
private fun Check(label: String, checked: Boolean, set: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        app.absentmotion.ui.editor.panels.ThinSwitch(checked,onChange=set)
    }
}

@Composable
internal fun PhysicsSettingsSheet(
    title: String, body: BodySettings?, world: WorldSettings, fixed: Boolean,
    onDismiss: () -> Unit, sensors:Map<Long,String> = emptyMap(), destinations:Map<Long,String> = emptyMap(), mesh:PhysicsMesh?=null, save: (BodySettings?, WorldSettings) -> Unit,
) {
    var b by remember { mutableStateOf(body ?: BodySettings()) }
    var w by remember { mutableStateOf(world) }
    var factor by remember { mutableStateOf(b.jump.factor.toString()) }
    val numberFactor=factor.toDoubleOrNull()?.takeIf { it.isFinite() && it in -100.0..100.0 }
    val isBody = body != null
    var advanced by remember { mutableStateOf(false) }
    fun fields(b: BodySettings, w: WorldSettings) = if (isBody) listOf(
        NumberField(R.string.physics_density, "kg/m²", b.density, 0.001, 10000.0),
        NumberField(R.string.physics_friction, "", b.friction, 0.0, 10.0),
        NumberField(R.string.motion_bounce, "", b.bounce, 0.0, 1.0),
        NumberField(R.string.draw_pressure_speed, "m/s", b.speed, 0.0, 1000.0),
        NumberField(R.string.track_direction, "°", b.direction, -36000.0, 36000.0),
        NumberField(R.string.motion_spin, "°/s", b.spin, -36000.0, 36000.0),
        NumberField(R.string.physics_linear_damping, "s⁻¹", b.linearDrag, 0.0, 100.0),
        NumberField(R.string.physics_angular_damping, "s⁻¹", b.angularDrag, 0.0, 100.0),
        NumberField(R.string.physics_gravity_scale, "×", b.gravityScale, -100.0, 100.0),
        NumberField(R.string.layer_tool_frame, "", b.handoffFrame.toDouble(), 0.0, Int.MAX_VALUE.toDouble(), true),
        NumberField(R.string.physics_tension, "s⁻¹", b.tension, 0.0, 60.0),
        NumberField(R.string.bone_damping, "ζ", b.damping, 0.0, 4.0),
        NumberField(R.string.physics_anchor, "X px", b.followAnchor(mesh).x, -1e7, 1e7),
        NumberField(R.string.physics_anchor, "Y px", b.followAnchor(mesh).y, -1e7, 1e7),
        NumberField(R.string.physics_field_strength, "m/s²", b.fields.strength, 0.0, 1000.0),
        NumberField(R.string.physics_field_radius, "px", b.fields.reach, 0.0, 1e7),
        NumberField(R.string.layer_tool_frame, "", b.fields.pulseFrame, 0.0, Int.MAX_VALUE.toDouble()),
        NumberField(R.string.physics_pulse_radius, "px", b.fields.pulseReach, 0.0, 1e7),
        NumberField(R.string.physics_pulse_budget, "N·s", b.fields.impulse, 0.0, 10000.0),
        NumberField(R.string.physics_pulse_rays, "", b.fields.rays.toDouble(), 1.0, 2048.0,true),
        NumberField(R.string.physics_fluid_density, "kg/m²", b.fluid.density,0.001,10000.0),
        NumberField(R.string.physics_fluid_drag, "s⁻¹", b.fluid.drag,0.0,100.0),
        NumberField(R.string.physics_fluid_lift, "s⁻¹", b.fluid.lift,0.0,100.0),
    ) else listOf(
        NumberField(R.string.physics_gravity, "m/s²", w.gravity, 0.0, 1000.0),
        NumberField(R.string.track_direction, "°", w.direction, -36000.0, 36000.0),
        NumberField(R.string.puppet_scale, "px/m", w.pixelsPerMetre, 1.0, 10000.0),
        NumberField(R.string.physics_substeps, "", w.substeps.toDouble(), 1.0, 16.0, true),
        NumberField(R.string.physics_divider, "×", w.divider, 0.01, 100.0),
        NumberField(R.string.compress_quality, "", w.iterations.toDouble(), 1.0, 32.0, true),
    )
    val params = fields(b, w)
    val defaults = fields(BodySettings(), WorldSettings())
    var values by remember { mutableStateOf(params.map { it.value.toString() }) }
    fun parsed(i: Int) = values[i].toDoubleOrNull()?.takeIf { d ->
        d.isFinite() && d in params[i].min..params[i].max && (!params[i].integer || d == d.toInt().toDouble())
    }
    fun active(i: Int) = !isBody || i < 9 || (i in 14..15 && b.fields.magnet!=Magnet.Off) || (i in 16..19 && b.fields.pulse) || (i in 20..22 && b.fluid.enabled) || (!fixed && i in 9..13 && when (i) {
        9 -> b.behavior == BodyBehavior.Kinematic && b.handoff == Handoff.Frame
        else -> b.behavior == BodyBehavior.Driven
    })
    Dialog(onDismiss, sheetDialogProperties()) {
        PhysicsSurface(Modifier.fillMaxSize()) {
            Column(Modifier.systemBarsPadding().padding(12.dp)) {
                Text(title, style = MaterialTheme.typography.titleLarge)
                Row {
                    PhysicsChoice(!advanced, { advanced = false }, { stringResource(R.string.onboarding_speed_basic) })
                    PhysicsChoice(advanced, { advanced = true }, { stringResource(R.string.settings_section_advanced) })
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                    if(isBody && !fixed && !advanced) {
                        Column {
                            for((mode,label) in listOf(BodyBehavior.Dynamic to R.string.physics_dynamic,BodyBehavior.Kinematic to R.string.physics_kinematic,
                                BodyBehavior.Dormant to R.string.physics_dormant,BodyBehavior.Driven to R.string.physics_driven,BodyBehavior.Triggered to R.string.physics_triggered))
                                PhysicsChoice(b.behavior==mode,{ b=b.copy(behavior=mode) },{ stringResource(label) })
                            if(b.behavior==BodyBehavior.Triggered) {
                                Text(stringResource(R.string.physics_trigger_sensor))
                                if(sensors.isEmpty()) Text(stringResource(R.string.physics_sensor_missing))
                                for((id,name) in sensors) PhysicsChoice(b.triggerSensor==id,{ b=b.copy(triggerSensor=id) },{ name })
                                for(policy in TriggerPolicy.entries) PhysicsChoice(b.triggerPolicy==policy,{ b=b.copy(triggerPolicy=policy) },{ policy.name })
                            }
                            if(b.behavior==BodyBehavior.Kinematic) for((handoff,label) in listOf(Handoff.LastKey to R.string.physics_last_key,
                                Handoff.Frame to R.string.layer_tool_frame,Handoff.Never to R.string.physics_never))
                                PhysicsChoice(b.handoff==handoff,{b=b.copy(handoff=handoff)},{ stringResource(label) })
                            if(b.behavior==BodyBehavior.Dormant) for((wait,label) in listOf(DormantWait.Fixed to R.string.physics_static,
                                DormantWait.GravityFree to R.string.physics_no_gravity))
                                PhysicsChoice(b.wait==wait,{ b=b.copy(wait=wait) },{ stringResource(label) })
                        }
                    }
                    for ((i,p) in params.withIndex()) if ((if (isBody && i>=14) advanced && active(i) else if (isBody && i>=9) !advanced && !fixed &&
                        (if (i==9) b.behavior==BodyBehavior.Kinematic && b.handoff==Handoff.Frame else b.behavior==BodyBehavior.Driven)
                        else advanced == (if (isBody) i >= 6 else i >= 3))) PhysicsField(
                        value = values[i], onValueChange = { raw -> values = values.toMutableList().also { it[i] = raw } },
                        label = { Text(listOf(stringResource(p.label), p.units).filter { it.isNotEmpty() }.joinToString(" · ")) },
                        singleLine = true, isError = parsed(i) == null, enabled = !isBody || !fixed || i in 1..2 || i>=14,
                        modifier = Modifier.fillMaxWidth(),
                        trailingIcon = {
                            if (parsed(i) != defaults[i].value) PhysicsAction(onClick = {
                                values = values.toMutableList().also { it[i] = defaults[i].value.toString() }
                            }) { stringResource(R.string.audiofx_reset) }
                        },
                        supportingText = { if (parsed(i) == null) Text("${p.min} … ${p.max}") },
                    )
                    if (isBody && advanced) {
                        Check(stringResource(R.string.physics_waterlike),b.fluid.enabled){b=b.copy(fluid=b.fluid.copy(enabled=it))}
                        Text(stringResource(R.string.physics_magnetic_field))
                        for((mode,label) in listOf(Magnet.Off to R.string.audio_choice_off,Magnet.Attract to R.string.physics_field_attract,Magnet.Repel to R.string.physics_field_repel))
                            PhysicsChoice(b.fields.magnet==mode,{ b=b.copy(fields=b.fields.copy(magnet=mode)) },{ stringResource(label)})
                        if(!fixed) Check(stringResource(R.string.physics_field_accept),b.fields.accept){b=b.copy(fields=b.fields.copy(accept=it))}
                        Check(stringResource(R.string.physics_pulse),b.fields.pulse){b=b.copy(fields=b.fields.copy(pulse=it))}
                        if(!fixed) Check(stringResource(R.string.physics_teleportable),b.jump.enabled){ b=b.copy(jump=b.jump.copy(enabled=it)) }
                        if(!fixed && b.jump.enabled) {
                            for((start,label) in listOf(true to R.string.physics_contact_begin,false to R.string.physics_contact_end))
                                PhysicsChoice(b.jump.begin==start,{b=b.copy(jump=b.jump.copy(begin=start))},{ stringResource(label)})
                            PhysicsChoice(b.jump.target==null,{b=b.copy(jump=b.jump.copy(target=null))},{ stringResource(R.string.physics_self)})
                            for((id,name) in destinations) PhysicsChoice(b.jump.target==id,{ b=b.copy(jump=b.jump.copy(target=id)) },{ name})
                            Check(stringResource(R.string.physics_initial_position),b.jump.initialPosition){ b=b.copy(jump=b.jump.copy(initialPosition=it)) }
                            Check(stringResource(R.string.physics_reset_rotation),b.jump.resetRotation){ b=b.copy(jump=b.jump.copy(resetRotation=it)) }
                            for(linear in listOf(true,false)) {
                                Text(stringResource(if(linear) R.string.physics_linear_source else R.string.physics_angular_source))
                                for(source in VelocitySource.entries) PhysicsChoice((if(linear) b.jump.linear else b.jump.angular)==source,
                                    { b=b.copy(jump=if(linear) b.jump.copy(linear=source) else b.jump.copy(angular=source)) }, { source.name })
                            }
                            PhysicsField(factor,{factor=it},label={Text(stringResource(R.string.physics_velocity_factor))},singleLine=true,isError=numberFactor==null)
                        }
                        Check(stringResource(R.string.physics_portal),b.portal.enabled){ b=b.copy(portal=b.portal.copy(enabled=it)) }
                        if(b.portal.enabled) {
                            PhysicsChoice(b.portal.target==null,{b=b.copy(portal=b.portal.copy(target=null))},{ stringResource(R.string.physics_traveler_target)})
                            for((id,name) in destinations) PhysicsChoice(b.portal.target==id,{ b=b.copy(portal=b.portal.copy(target=id)) },{ name})
                            Check(stringResource(R.string.physics_invert_spin),b.portal.invert){ b=b.copy(portal=b.portal.copy(invert=it)) }
                        }
                        Check(stringResource(R.string.physics_export_contacts),b.exportContacts) { b=b.copy(exportContacts=it) }
                        Text(stringResource(R.string.physics_collision))
                        Row {
                            for ((g,label) in listOf(ColliderMode.Bounds to R.string.physics_bounds,ColliderMode.Hull to R.string.physics_hull,ColliderMode.Detailed to R.string.physics_detailed))
                                PhysicsChoice(b.geometry == g, { b = b.copy(geometry = g) }, { stringResource(label) })
                        }
                        Text(stringResource(R.string.physics_mesh))
                        Row { for (level in 1..4) PhysicsChoice(b.precision == level,{ b = b.copy(precision=level) },{ level.toString() }) }
                        if (!fixed) Check(stringResource(R.string.physics_fixed_rotation), b.fixedRotation) { b = b.copy(fixedRotation = it) }
                        Text(stringResource(R.string.physics_collision))
                        Row {
                            for ((mode, name) in listOf(CollisionMode.Solid to R.string.physics_solid, CollisionMode.Sensor to R.string.physics_sensor, CollisionMode.Disabled to R.string.audio_choice_off))
                                PhysicsChoice(b.mode == mode, { b = b.copy(mode = mode) }, { stringResource(name) })
                        }
                        Text(stringResource(R.string.structure_group))
                        Row { for (i in 0..4) PhysicsChoice(b.group == i, { b = b.copy(group = i) }, { ('A' + i).toString() }) }
                        Text(stringResource(R.string.physics_collide_with))
                        Row { for (i in 0..4) PhysicsChoice(b.mask and (1 shl i) != 0, { b = b.copy(mask = b.mask xor (1 shl i)) }, { ('A' + i).toString() }) }
                    } else if (!isBody) {
                        if (advanced) {
                        Check(stringResource(R.string.physics_response), w.response) { w = w.copy(response = it) }
                        Check(stringResource(R.string.physics_ccd), w.continuous) { w = w.copy(continuous = it) }
                        } else {
                        Text(stringResource(R.string.physics_walls))
                        for ((side,label) in listOf(Boundary.Top to R.string.caption_position_top, Boundary.Bottom to R.string.caption_position_bottom,
                            Boundary.Left to R.string.physics_left, Boundary.Right to R.string.physics_right))
                            Check(stringResource(label), side in w.walls) { on -> w = w.copy(walls = if (on) w.walls + side else w.walls - side) }
                        }
                    }
                }
                Row {
                    PhysicsAction(onClick = onDismiss) { stringResource(R.string.cancel) }
                    PhysicsAction(onClick = {
                        b = BodySettings(); w = WorldSettings(width = world.width, height = world.height)
                        factor=b.jump.factor.toString();values = defaults.map { it.value.toString() }
                    }) { stringResource(R.string.desk_shortcuts_reset_all) }
                    PhysicsAction(enabled = (!b.jump.enabled || fixed || numberFactor!=null) && params.indices.all { !active(it) || parsed(it) != null }, onClick = {
                        val n = params.indices.map { if (active(it)) parsed(it) ?: return@PhysicsAction else params[it].value }
                        val anchorChanged=PVertex(n.getOrElse(12){0.0},n.getOrElse(13){0.0})!=b.followAnchor(mesh)
                        if (isBody) save(b.copy(fluid=b.fluid.copy(density=n[20],drag=n[21],lift=n[22]),fields=b.fields.copy(strength=n[14],reach=n[15],pulseFrame=n[16],pulseReach=n[17],impulse=n[18],rays=n[19].toInt()),jump=b.jump.copy(factor=numberFactor ?: b.jump.factor),density=n[0], friction=n[1], bounce=n[2], speed=n[3], direction=n[4], spin=n[5],
                            linearDrag=n[6], angularDrag=n[7], gravityScale=n[8],handoffFrame=n[9].toInt(),tension=n[10],damping=n[11],anchorExplicit=b.anchorExplicit || anchorChanged,anchorX=if(anchorChanged) n[12] else b.anchorX,anchorY=if(anchorChanged) n[13] else b.anchorY), world)
                        else save(null, w.copy(gravity=n[0], direction=n[1], pixelsPerMetre=n[2], substeps=n[3].toInt(), divider=n[4], iterations=n[5].toInt()))
                    }) { stringResource(R.string.apply) }
                }
            }
        }
    }
}

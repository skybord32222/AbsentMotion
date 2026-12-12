package app.absentmotion.ui.editor

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.absentmotion.R
import app.absentmotion.platform.Hint
import app.absentmotion.ui.HoldName
import app.absentmotion.ui.adaptive.deskLayout
import app.absentmotion.ui.theme.Am
import app.absentmotion.ui.theme.Presence

private val PreviewTool.glyph get() = when (this) {
    PreviewTool.Pick -> PhysicsIcons.Pointer
    PreviewTool.Pan -> PhysicsIcons.Hand
    PreviewTool.Move -> PanelIcons.TabMove
    PreviewTool.Rotate -> PanelIcons.TabRotate
    PreviewTool.Launch -> PanelIcons.Speed
    PreviewTool.Gravity -> PhysicsIcons.Gravity
    PreviewTool.Anchor -> PanelIcons.TabPivot
}

private val PreviewTool.label get() = when (this) {
    PreviewTool.Pick -> R.string.a11y_select_layer
    PreviewTool.Pan -> R.string.camera_move_pan
    PreviewTool.Move -> R.string.a11y_tab_move
    PreviewTool.Rotate -> R.string.a11y_tab_rotate
    PreviewTool.Launch -> R.string.draw_pressure_speed
    PreviewTool.Gravity -> R.string.physics_gravity
    PreviewTool.Anchor -> R.string.physics_anchor
}

@Composable
private fun PhysicsToolChoices(tool: PreviewTool, enabled: Boolean, labeled: Boolean, select: (PreviewTool) -> Unit) {
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        for (item in PreviewTool.entries) {
            val active = tool == item
            val ink = if (active) Am.OnAccent else Am.OnDark
            val name = stringResource(item.label)
            val size = if (labeled) Modifier.fillMaxWidth().heightIn(min = 48.dp) else Modifier.size(40.dp)
            Hint(name) {
                Row(
                    size.testTag("physics-tool-" + item.name).clip(RoundedCornerShape(6.dp))
                        .background(if (active) Am.Accent else Am.Button).alpha(if (enabled) 1f else DimAlpha)
                        .selectable(active, enabled = enabled, role = Role.RadioButton) { select(item) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(if (labeled) 48.dp else 40.dp), contentAlignment = Alignment.Center) {
                        Image(item.glyph, if (labeled) null else name, Modifier.size(22.dp), colorFilter = ColorFilter.tint(ink))
                        if (!labeled) HoldName(name)
                    }
                    if (labeled) Text(name, color = ink)
                }
            }
        }
    }
}

@Composable
internal fun PhysicsPreviewStage(
    modifier: Modifier, tool: PreviewTool, enabled: Boolean, select: (PreviewTool) -> Unit, fit: () -> Unit,
    canvas: @Composable (Modifier) -> Unit, transport: @Composable RowScope.() -> Unit,
) {
    BoxWithConstraints(modifier) {
        val rail = deskLayout && maxWidth >= 300.dp
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.weight(1f).fillMaxWidth()) {
                if (rail) {
                    Column(Modifier.fillMaxHeight().background(Am.PanelInset).verticalScroll(rememberScrollState()).padding(4.dp)) {
                        PhysicsToolChoices(tool, enabled, false, select)
                        Spacer(Modifier.padding(vertical = 7.dp).width(40.dp).height(1.dp).background(Am.MenuLine))
                        BarButton(ChromeIcons.Fullscreen, stringResource(R.string.media_fill_fit),
                            Modifier.size(40.dp).testTag("physics-fit"), onClick = fit)
                    }
                }
                canvas(Modifier.weight(1f).fillMaxHeight().testTag("physics-stage"))
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                if (!rail) {
                    var open by remember { mutableStateOf(false) }
                    Box {
                        val label = stringResource(R.string.home_tab_tools) + " · " + stringResource(tool.label)
                        BarButton(tool.glyph, label, Modifier.size(48.dp).testTag("physics-pick-tool"), enabled) { open = true }
                        Presence(open) {
                            MenuPopup(DropOrRise, { open = false }) {
                                Column(Modifier.verticalScroll(rememberScrollState()).padding(4.dp)) {
                                    PhysicsToolChoices(tool, enabled, true) { select(it); open = false }
                                }
                            }
                        }
                    }
                    BarButton(ChromeIcons.Fullscreen, stringResource(R.string.media_fill_fit),
                        Modifier.size(48.dp).testTag("physics-fit"), onClick = fit)
                }
                transport()
            }
        }
    }
}

@Composable
internal fun PhysicsCheck(label: String, checked: Boolean, modifier: Modifier = Modifier, enabled: Boolean = true, change: (Boolean) -> Unit) {
    Row(
        modifier.heightIn(min = if (deskLayout) 34.dp else 48.dp)
            .alpha(if (enabled) 1f else DimAlpha).toggleable(checked, enabled = enabled, role = Role.Checkbox, onValueChange = change).padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        val shape = RoundedCornerShape(4.dp)
        val ink = if (checked) Am.OnAccent else Am.OnDarkDim
        Image(if (checked) PanelIcons.Check else SelectionIcons.Cancel, null,
            Modifier.size(18.dp).background(if (checked) Am.Accent else Am.PanelInset, shape)
                .border(1.dp, if (checked) Am.Accent else Am.Inactive, shape).padding(2.dp),
            colorFilter = ColorFilter.tint(ink))
        Text(label, color = Am.OnDark)
    }
}

private val Overlay.label get() = when (this) {
    Overlay.Grid -> R.string.camera_grid
    Overlay.Outline -> R.string.caption_outline
    Overlay.Centre -> R.string.border_center
    Overlay.FieldRadius -> R.string.physics_field_radius
    Overlay.PulseRadius -> R.string.physics_pulse_radius
    Overlay.Portals -> R.string.physics_portal
    Overlay.Mesh -> R.string.physics_mesh
    Overlay.Names -> R.string.desk_name
    Overlay.Velocity -> R.string.draw_pressure_speed
    Overlay.World -> R.string.physics_world
}

@Composable
internal fun PhysicsOverlayChecks(overlays: Set<Overlay>, change: (Set<Overlay>) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = if (maxWidth >= 340.dp) 2 else 1
        Column {
            for (items in Overlay.entries.chunked(columns)) {
                Row(Modifier.fillMaxWidth()) {
                    for (item in items) {
                        PhysicsCheck(stringResource(item.label), item in overlays,
                            Modifier.weight(1f).testTag("physics-overlay-" + item.name)) { on ->
                            change(if (on) overlays + item else overlays - item)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun PhysicsViewOptions(overlays: Set<Overlay>, change: (Set<Overlay>) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        BarButton(ChromeIcons.Gear, stringResource(R.string.voice_preview) + " · " + stringResource(R.string.desk_menu_view),
            Modifier.size(48.dp).testTag("physics-view-options")) { open = true }
        Presence(open) {
            MenuPopup(DropOrRise, { open = false }) {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(6.dp)) {
                    PhysicsOverlayChecks(overlays, change)
                    PhysicsAction({ open = false }, Modifier.fillMaxWidth().testTag("physics-view-done")) { stringResource(R.string.done) }
                }
            }
        }
    }
}

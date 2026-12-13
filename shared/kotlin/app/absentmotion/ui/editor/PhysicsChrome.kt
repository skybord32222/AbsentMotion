package app.absentmotion.ui.editor

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.sp
import app.absentmotion.R
import app.absentmotion.ui.theme.Accents
import app.absentmotion.ui.theme.Palette
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import app.absentmotion.platform.PlatformFeatures
import app.absentmotion.ui.adaptive.deskLayout
import app.absentmotion.ui.editor.panels.RampChip
import app.absentmotion.ui.home.DialogPill
import app.absentmotion.ui.theme.Am
import app.absentmotion.ui.theme.withUiFont

internal val LocalPhysicsCompact = staticCompositionLocalOf<Boolean?> { null }
internal val compactPhysics: Boolean @Composable get() = LocalPhysicsCompact.current ?: (!PlatformFeatures.desktop && !deskLayout)

@Composable
internal fun PhysicsSurface(modifier:Modifier=Modifier,content:@Composable ()->Unit) {
    CompositionLocalProvider(LocalContentColor provides Am.OnDark,
        LocalTextStyle provides LocalTextStyle.current.withUiFont().copy(color=androidx.compose.ui.graphics.Color.Unspecified),
        LocalTextSelectionColors provides TextSelectionColors(Am.AccentLit,Am.Accent.copy(alpha=0.32f))) {
        Box(modifier.background(Am.Panel)) { content() }
    }
}

@Composable
internal fun PhysicsAction(onClick:()->Unit, modifier:Modifier=Modifier, enabled:Boolean=true, primary:Boolean=false,label:@Composable ()->String) {
    val text=label()
    if (compactPhysics) {
        val target = modifier.widthIn(min = 48.dp).heightIn(min = 48.dp).wrapContentHeight().padding(horizontal = 2.dp)
        if (primary) DialogPill(text, target.height(36.dp), enabled = enabled, editor = true, onClick = onClick)
        else RampChip(text, enabled, modifier = target.height(32.dp), onClick = onClick)
    } else if(primary) DialogPill(text,modifier,enabled=enabled,editor=true,onClick=onClick)
    else RampChip(text,enabled,modifier=modifier.padding(2.dp).height(if(PlatformFeatures.desktop) 32.dp else 48.dp),onClick=onClick)
}

internal fun physicsModeFill(label: Int, palette: Palette): Color = when (label) {
    R.string.physics_dynamic -> Palette.AbsentMotion.Accent
    R.string.physics_static -> palette.Cool
    R.string.physics_kinematic -> palette.LayerBar
    R.string.physics_dormant -> palette.Gold
    R.string.physics_driven -> palette.AudioBar
    R.string.physics_triggered -> palette.Bookmark
    R.string.physics_dead -> palette.Warning
    else -> if (palette.PanelInset.luminance() > 0.5f) Color(0xffdadada) else Color(0xff505050)
}

internal fun physicsModeInk(fill: Color): Color {
    val ink = Accents.on(fill)
    return if (Accents.contrast(ink, fill) >= 4.5f) ink else Color.Black
}

@Composable
internal fun PhysicsModeButton(label: Int, modifier: Modifier, enabled: Boolean, cycle: () -> Unit) {
    val fill = physicsModeFill(label, Am.palette)
    val target = if (compactPhysics) modifier.widthIn(min = 48.dp, max = 128.dp).heightIn(min = 48.dp)
        else modifier.padding(2.dp).widthIn(max = 128.dp).heightIn(min = 32.dp)
    Box(target.clickable(enabled = enabled, role = Role.Button, onClick = cycle)
        .then(if (compactPhysics) Modifier.padding(horizontal = 2.dp, vertical = 8.dp) else Modifier)
        .background(fill, RoundedCornerShape(4.dp)).padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
        Text(stringResource(label), color = physicsModeInk(fill), maxLines = 1, softWrap = false,
            autoSize = TextAutoSize.StepBased(8.sp, 12.sp, 0.5.sp))
    }
}

@Composable
internal fun PhysicsField(value:String,onValueChange:(String)->Unit,modifier:Modifier=Modifier,enabled:Boolean=true,singleLine:Boolean=true,isError:Boolean=false,
    label:@Composable ()->Unit,trailingIcon:(@Composable ()->Unit)?=null,supportingText:(@Composable ()->Unit)?=null) {
    val shape=RoundedCornerShape(5.dp)
    BasicTextField(value,onValueChange,modifier=modifier.padding(2.dp).clip(shape).background(Am.Field)
        .border(1.dp,if(isError) Am.Warning else Am.Line,shape).padding(6.dp),
        enabled=enabled,singleLine=singleLine,cursorBrush=SolidColor(Am.AccentLit),
        textStyle=MaterialTheme.typography.bodyMedium.withUiFont().copy(color=if(enabled) Am.OnDark else Am.OnDarkDim),
        decorationBox={ input -> Column {
            CompositionLocalProvider(LocalContentColor provides Am.OnDarkDim) { label() }
            Row(verticalAlignment=Alignment.CenterVertically) {
                Box(Modifier.weight(1f).heightIn(min=24.dp),contentAlignment=Alignment.CenterStart) { input() }
                trailingIcon?.invoke()
            }
            CompositionLocalProvider(LocalContentColor provides if(isError) Am.Warning else Am.OnDarkDim) {supportingText?.invoke()}
        } })
}

@Composable
internal fun PhysicsPrompt(onDismissRequest: () -> Unit, title: @Composable () -> Unit, text: @Composable () -> Unit,
    confirmButton: @Composable () -> Unit, dismissButton: (@Composable () -> Unit)? = null, scrollBody: Boolean = true) {
    Dialog(onDismissRequest = onDismissRequest) {
        BoxWithConstraints(Modifier.windowInsetsPadding(WindowInsets.safeDrawing).padding(12.dp)
            .widthIn(max = 560.dp).heightIn(max = 620.dp)) {
            val short = maxHeight < 260.dp && scrollBody
            val scroll = Modifier.verticalScroll(rememberScrollState())
            PhysicsSurface(Modifier.fillMaxWidth().testTag("physics-dialog").clip(RoundedCornerShape(12.dp))) {
                Column(Modifier.fillMaxWidth().then(if (short) scroll else Modifier).padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    CompositionLocalProvider(LocalTextStyle provides MaterialTheme.typography.titleMedium.withUiFont()) { title() }
                    Box(Modifier.fillMaxWidth().then(if (short) Modifier else Modifier.weight(1f, fill = false))
                        .then(if (!short && scrollBody) scroll else Modifier)) { text() }
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        dismissButton?.invoke()
                        confirmButton()
                    }
                }
            }
        }
    }
}

@Composable
internal fun PhysicsBusy(modifier:Modifier) {
    val phase by rememberInfiniteTransition(label="physicsBusy").animateFloat(0.2f,1f,infiniteRepeatable(tween(750),RepeatMode.Reverse),label="physicsPulse")
    Box(modifier.progressSemantics().background(Am.AccentLit.copy(alpha=phase)))
}

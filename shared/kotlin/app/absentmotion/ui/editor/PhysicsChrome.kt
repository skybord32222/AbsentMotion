package app.absentmotion.ui.editor

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.foundation.text.BasicTextField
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
import app.absentmotion.ui.editor.panels.RampChip
import app.absentmotion.ui.home.DialogPill
import app.absentmotion.ui.theme.Am
import app.absentmotion.ui.theme.withUiFont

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
    if(primary) DialogPill(text,modifier,enabled=enabled,editor=true,onClick=onClick)
    else RampChip(text,enabled,modifier=modifier.padding(2.dp).height(if(PlatformFeatures.desktop) 32.dp else 48.dp),onClick=onClick)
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

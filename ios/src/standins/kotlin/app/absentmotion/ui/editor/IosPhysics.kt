package app.absentmotion.ui.editor

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import app.absentmotion.editor.EditorState

@Composable
internal fun PhysicsWorkspace(state: EditorState, close: () -> Unit) {
    LaunchedEffect(state) { close() }
}

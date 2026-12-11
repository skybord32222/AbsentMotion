package app.absentmotion.pc

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import app.absentmotion.physics.*
import app.absentmotion.ui.editor.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalTestApi::class)
class PhysicsCanvasTest {
    @Test fun clickSelectsOnlyVisiblePreviewBodiesAndPanDoesNotEditThem() = runComposeUiTest {
        val box = PhysicsBody(7, PhysicsShape.Box, 40.0, 25.0, 50.0, 50.0, 15.0, 0, 5, false)
        var setup by mutableStateOf(WorkspaceSetup(WorldSettings(width = 100.0, height = 100.0)))
        var selected by mutableStateOf<Long?>(null)
        var tool by mutableStateOf(PreviewTool.Pick)
        var pan by mutableStateOf(Offset.Zero)
        setContent {
            PhysicsPreviewCanvas(Modifier.size(200.dp).testTag("physics"), setup, listOf(box), null, null, 30, 0,
                mapOf(7L to "Box"), tool, selected, setOf(Overlay.Outline,Overlay.Names,Overlay.Centre), 1.0, pan,
                { _, p -> pan = p }, { selected = it }, {}, { setup = it })
        }
        onNodeWithTag("physics").performTouchInput { click(center) }
        runOnIdle { assertEquals(7L, selected); setup = setup.copy(hidden = setOf(7L)) }
        onNodeWithTag("physics").performTouchInput { click(center) }
        runOnIdle { assertNull(selected); tool = PreviewTool.Pan }
        onNodeWithTag("physics").performTouchInput { swipe(center, center + Offset(45f, 10f)) }
        runOnIdle { assertTrue(pan.getDistance() > 0); assertTrue(setup.poses.isEmpty()) }
    }
}

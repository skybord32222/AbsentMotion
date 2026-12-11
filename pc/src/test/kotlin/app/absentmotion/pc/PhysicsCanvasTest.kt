package app.absentmotion.pc

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toAwtImage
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
    @Test fun compactTabsKeepPreviewSizeAndDoNotRemountSessionState() = runComposeUiTest {
        var pane by mutableStateOf(PhysicsPane.Bodies)
        setContent {
            PhysicsPanes(Modifier.size(320.dp,420.dp),pane,{pane=it},
                { Box(it.testTag("preview")) },{ Box(it.testTag("list")) },{ m,w -> Box(m.testTag(if(w) "world" else "props")) })
        }
        val original=onNodeWithTag("preview").fetchSemanticsNode().boundsInRoot
        onNodeWithTag("list").assertExists()
        onNodeWithTag("physics-tab-Properties").performClick();onNodeWithTag("props").assertExists()
        onNodeWithTag("physics-tab-World").performClick();onNodeWithTag("world").assertExists()
        onNodeWithTag("physics-tab-Bodies").performClick();onNodeWithTag("list").assertExists()
        assertEquals(original,onNodeWithTag("preview").fetchSemanticsNode().boundsInRoot)
    }

    @Test fun progressAndContactChangesKeepThePreviewBoundsFixed() = runComposeUiTest {
        mainClock.autoAdvance=false
        var phase by mutableIntStateOf(0)
        setContent {
            Column(Modifier.size(260.dp,400.dp)) {
                Box(Modifier.fillMaxWidth().weight(1f).testTag("preview-bounds"))
                PhysicsFrameStatus(if(phase==3) 100 else phase,120,30,if(phase==3) 2 else 0)
                PhysicsProgressStatus(phase==0,false,phase<=1,0.5f)
            }
        }
        fun bounds()=onNodeWithTag("preview-bounds").fetchSemanticsNode().boundsInRoot
        val first=bounds()
        val sizes=(1..4).map { p->phase=p; mainClock.advanceTimeBy(48)
            if(p==3) onNodeWithText(": 2",substring=true).assertExists()
            bounds() }
        assertEquals(listOf(first,first,first,first),sizes)
    }

    @Test fun fallingCircleIsClippedAtViewportAndCannotPaintOverControls() = runComposeUiTest {
        val circle = PhysicsBody(7, PhysicsShape.Circle, 40.0, 40.0, 50.0, 50.0, 0.0, 0, 12, false)
        val setup = WorkspaceSetup(WorldSettings(width = 100.0, height = 100.0))
        var y by mutableStateOf(99.0)
        setContent {
            Box(Modifier.size(100.dp, 180.dp).background(Color.Magenta).testTag("dialog")) {
                PhysicsPreviewCanvas(Modifier.size(100.dp), setup, listOf(circle), mapOf(7L to PhysicsPose(50.0,y,0.0)), null, 30, 5,
                    emptyMap(), PreviewTool.Pick, null, setOf(Overlay.Outline), 1.0, Offset.Zero, { _, _ -> }, {}, {}, {})
            }
        }
        fun checkPixels(partlyInView: Boolean) {
            val shot = onNodeWithTag("dialog").captureToImage().toAwtImage()
            val edge = shot.width
            assertTrue(shot.height > edge)
            val background = shot.getRGB(0, edge / 2)
            val control = shot.getRGB(0, shot.height - 1)
            assertNotEquals(background, control)
            assertEquals(partlyInView, (edge * 3 / 4 until edge).any { row ->
                (edge / 5 until edge * 4 / 5).any { x -> shot.getRGB(x,row) != background }
            })
            assertTrue((edge until shot.height).all { row -> (0 until edge).all { x -> shot.getRGB(x,row) == control } })
        }
        checkPixels(true)
        runOnIdle { y = 137.0 }
        checkPixels(false)
    }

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

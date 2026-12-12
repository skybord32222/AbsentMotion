package app.absentmotion.pc

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.unit.dp
import app.absentmotion.physics.*
import app.absentmotion.R
import app.absentmotion.ui.editor.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalTestApi::class)
class PhysicsCanvasTest {
    private fun ComposeUiTest.checkAnimatedDismissal(tag: String) {
        val item = onNodeWithTag(tag).performScrollTo()
        waitForIdle()
        mainClock.autoAdvance = false
        try {
            item.performClick()
            mainClock.advanceTimeByFrame()
            mainClock.advanceTimeByFrame()
            item.assertExists()
        } finally {
            mainClock.autoAdvance = true
        }
        item.assertDoesNotExist()
    }

    @Test fun colliderStatusReflectsTheBuiltMeshRatherThanOnlyTheRequestedMode() {
        val mesh=physicsMesh(listOf(PhysicsContour(listOf(PVertex(0.0,0.0),PVertex(10.0,0.0),PVertex(0.0,10.0)))),ColliderMode.Detailed,2)!!
        val b=PhysicsBody(7,PhysicsShape.Mesh,10.0,10.0,0.0,0.0,0.0,0,10,false,mesh=mesh)
        fun status(body:PhysicsBody?)=physicsColliderLabel(body,0,true,true)
        assertEquals(R.string.about_loading,physicsColliderLabel(null,0,false,false))
        assertEquals(R.string.physics_unavailable,physicsColliderLabel(null,0,true,false))
        assertEquals(R.string.audio_choice_off,status(null))
        assertEquals(R.string.physics_detailed,status(b))
        assertEquals(R.string.physics_bounds,status(b.copy(settings=BodySettings(geometry=ColliderMode.Bounds))))
        assertEquals(R.string.physics_hull,status(b.copy(settings=BodySettings(geometry=ColliderMode.Hull))))
        val auto=b.copy(mesh=mesh.copy(fallback=true),frozen=true)
        assertEquals(R.string.physics_shape_fallback,status(auto))
        assertEquals(R.string.audio_choice_off,status(auto.copy(settings=BodySettings(mode=CollisionMode.Disabled))))
        assertEquals(R.string.shape_name_circle,status(b.copy(shape=PhysicsShape.Circle,mesh=null)))
    }

    @Test fun projectToolsListAndPhoneGridOpenAnEmptyCompositionWithoutSelectingALayer() = runComposeUiTest {
        val dir=java.nio.file.Files.createTempDirectory("physics-project-tools").toFile()
        val prior=System.getProperty("am.data")
        System.setProperty("am.data",dir.absolutePath)
        val executor=java.util.concurrent.Executors.newSingleThreadScheduledExecutor()
        val engine=app.absentmotion.engine.EngineThread(0).apply { close() }
        try {
            val scene=app.absentmotion.model.Scene.create("Empty",240,160,24,0)
            val store=app.absentmotion.library.ProjectStore(dir.resolve("data"))
            val id=store.create(scene)
            val saver=app.absentmotion.library.ProjectSaver(id,store,app.absentmotion.library.Recovery(dir.resolve("recover")),{},executor)
            val state=app.absentmotion.editor.EditorState(id,scene,store,engine,app.absentmotion.library.AppSettings(android.content.Context()),saver)
            var compact by mutableStateOf(false)
            setContent { Column {
                if(compact) ProjectToolsGrid(state,Modifier.size(320.dp,420.dp)) else DeskProjectTools(state,null)
                PhysicsToolHost(state)
            } }
            onNode(hasClickAction() and hasAnyAncestor(hasTestTag("project-tool-physics"))).performClick()
            onNodeWithTag("physics-workspace").assertExists()
            onNodeWithTag("physics-tool-Pick").assertIsSelected()
            onNodeWithTag("physics-tool-Move").performScrollTo().performClick().assertIsSelected()
            onNodeWithTag("physics-tool-Pick").assertIsNotSelected()
            onNodeWithTag("physics-fit").performScrollTo().performClick()
            onNodeWithTag("physics-tool-Move").assertIsSelected()
            onNodeWithTag("physics-loop").assertIsOff().performClick().assertIsOn()
            onNodeWithTag("physics-view-options").performClick()
            onNodeWithTag("physics-overlay-Grid").assertIsOn().performClick().assertIsOff()
            onNodeWithTag("physics-overlay-Outline").assertIsOn()
            onNodeWithTag("physics-overlay-Centre").assertIsOff().performClick().assertIsOn()
            onNodeWithTag("physics-overlay-Grid").assertIsOff()
            checkAnimatedDismissal("physics-view-done")
            onNodeWithTag("physics-tool-Move").assertIsSelected()
            runOnIdle { assertNull(state.selectedId);assertTrue(state.physicsOpen);assertEquals(scene.node,state.project.node);assertFalse(state.canUndo);state.physicsOpen=false;compact=true }
            onNodeWithTag("project-grid-tool-physics").performClick()
            onNodeWithTag("physics-workspace").assertExists()
            runOnIdle { assertNull(state.selectedId);assertTrue(state.physicsOpen);assertFalse(state.canUndo) }
        } finally { executor.shutdownNow();engine.close();if(prior==null)System.clearProperty("am.data") else System.setProperty("am.data",prior);dir.deleteRecursively() }
    }

    @Test fun toolRailMovesUnderTheCanvasAndKeepsTheSelectedToolAndOverlayState() = runComposeUiTest {
        var wide by mutableStateOf(true)
        var tool by mutableStateOf(PreviewTool.Pick)
        var overlays by mutableStateOf(setOf(Overlay.Grid))
        var fits = 0
        setContent {
            PhysicsSurface {
                Column(Modifier.width(if (wide) 480.dp else 280.dp)) {
                    PhysicsPreviewStage(Modifier.fillMaxWidth().height(380.dp), tool, true, { tool = it }, { fits++ },
                        canvas = { Box(it) }, transport = { Box(Modifier.size(48.dp)) })
                    PhysicsPreviewTabs(Overlay.Mesh in overlays) { mesh ->
                        overlays = if (mesh) overlays + Overlay.Mesh else overlays - Overlay.Mesh
                    }
                    PhysicsOverlayChecks(overlays) { overlays = it }
                }
            }
        }
        val pick = onNodeWithTag("physics-tool-Pick").fetchSemanticsNode().boundsInRoot
        val pan = onNodeWithTag("physics-tool-Pan").fetchSemanticsNode().boundsInRoot
        val stage = onNodeWithTag("physics-stage").fetchSemanticsNode().boundsInRoot
        assertTrue(pick.right <= stage.left && pan.left == pick.left && pan.top >= pick.bottom)
        onNodeWithTag("physics-tool-Rotate").performClick().assertIsSelected()
        onNodeWithTag("physics-preview-mesh").assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))
            .performClick().assertIsSelected()
        onNodeWithTag("physics-preview-standard").assertIsNotSelected()
        onNodeWithTag("physics-overlay-Mesh").assertIsOn().performClick().assertIsOff()
        onNodeWithTag("physics-preview-standard").assertIsSelected()
        onNodeWithTag("physics-overlay-Grid").assertIsOn()
        runOnIdle { wide = false }
        val compactPick = onNodeWithTag("physics-tool-Pick").fetchSemanticsNode().boundsInRoot
        val compactPan = onNodeWithTag("physics-tool-Pan").fetchSemanticsNode().boundsInRoot
        val compactStage = onNodeWithTag("physics-stage").fetchSemanticsNode().boundsInRoot
        assertTrue(compactPick.top >= compactStage.bottom && compactPan.top == compactPick.top && compactPan.left >= compactPick.right)
        assertTrue(compactPick.width >= 48f && compactPick.height >= 48f)
        onNodeWithTag("physics-tool-Rotate").assertIsSelected()
        onNodeWithTag("physics-tool-Gravity").performScrollTo().performClick().assertIsSelected()
        onNodeWithTag("physics-fit").performScrollTo().performClick()
        runOnIdle { assertEquals(PreviewTool.Gravity, tool); assertEquals(1, fits); wide = true }
        onNodeWithTag("physics-tool-Gravity").assertIsSelected()
    }

    @Test fun phoneProjectToolEditsOneBodyAndReturnsToWorldSettings() = checkInspector(true)

    @Test fun desktopProjectToolEditsOneBodyAndReturnsToWorldSettings() = checkInspector(false)

    private fun checkInspector(phone: Boolean) = runSkikoComposeUiTest(size = if (phone) Size(310f, 620f) else Size(1140f, 720f)) {
        val dir = java.nio.file.Files.createTempDirectory("physics-inspector").toFile()
        val prior = System.getProperty("am.data")
        System.setProperty("am.data", dir.absolutePath)
        val executor = java.util.concurrent.Executors.newSingleThreadScheduledExecutor()
        val engine = app.absentmotion.engine.EngineThread(0).apply { close() }
        try {
            val file = listOf("testdata/physics/drop-and-bake.xml", "../testdata/physics/drop-and-bake.xml").map { java.io.File(it) }.first { it.isFile }
            val scene = app.absentmotion.model.Scene.parse(file.readText())
            val store = app.absentmotion.library.ProjectStore(dir.resolve("data"))
            val id = store.create(scene)
            val saver = app.absentmotion.library.ProjectSaver(id, store, app.absentmotion.library.Recovery(dir.resolve("recover")), {}, executor)
            val state = app.absentmotion.editor.EditorState(id, scene, store, engine, app.absentmotion.library.AppSettings(android.content.Context()), saver)
            setContent {
                Column { if (phone) ProjectToolsGrid(state, Modifier.fillMaxSize()) else DeskProjectTools(state, null) }
                PhysicsToolHost(state)
            }
            val entry = if (phone) "project-grid-tool-physics" else "project-tool-physics"
            if (phone) onNodeWithTag(entry).performClick()
            else onNode(hasClickAction() and hasAnyAncestor(hasTestTag(entry))).performClick()
            onNodeWithTag("physics-workspace").assertExists()
            val stage = onNodeWithTag("physics-stage").fetchSemanticsNode().boundsInRoot
            val tool = onNodeWithTag("physics-tool-Pick").fetchSemanticsNode().boundsInRoot
            assertTrue(stage.height > 60f && if (phone) tool.top >= stage.bottom else tool.right <= stage.left)
            fun click(tag: String) {
                val node = onNodeWithTag(tag)
                if (!tag.startsWith("physics-tab-") && tag != "physics-dialog-done") node.performScrollTo()
                node.performClick()
            }
            if (phone) click("physics-tab-Properties")
            onNodeWithTag("physics-scope-world").assertExists()
            if (phone) click("physics-tab-Bodies")
            waitUntil(timeoutMillis = 5000) { onAllNodesWithTag("physics-enable-1").fetchSemanticsNodes().isNotEmpty() }
            click("physics-enable-1")
            if (phone) click("physics-tab-Properties")
            onNodeWithTag("physics-thumbnail-1").assertExists()
            onNodeWithTag("physics-basic").assertIsSelected()
            click("physics-behavior-Driven")
            onNodeWithTag("physics-behavior-Driven").assertIsSelected()
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
            click("physics-advanced")
            click("physics-group-2")
            click("physics-mask-1")
            onNodeWithTag("physics-mask-1").assertIsOff()
            onNodeWithTag("physics-mask-2").assertIsOn()
            onNodeWithTag("physics-group-2").assertIsSelected()
            click("physics-reset-all")
            onNodeWithTag("physics-reset-cancel").performClick()
            onNodeWithTag("physics-group-2").assertIsSelected()
            click("physics-basic")
            onNodeWithTag("physics-behavior-Driven").assertIsSelected()
            if (phone) click("physics-tab-Bodies")
            click("physics-enable-2")
            if (phone) click("physics-tab-Properties")
            onNodeWithTag("physics-thumbnail-2").assertExists()
            onNodeWithTag("physics-thumbnail-1").assertDoesNotExist()
            onNodeWithTag("physics-behavior-Dynamic").assertIsSelected()
            click("physics-advanced")
            onNodeWithTag("physics-group-0").assertIsSelected()
            onNodeWithTag("physics-mask-1").assertIsOn()
            onNodeWithTag("physics-stage").performTouchInput { click(Offset(4f, 4f)) }
            onNodeWithTag("physics-scope-world").assertExists()
            onNodeWithTag("physics-thumbnail-2").assertDoesNotExist()
            click("physics-wall-Bottom")
            click("physics-tab-World")
            onNodeWithTag("physics-wall-Bottom").assertIsOn()
            click("physics-keys")
            val bounds = onNodeWithTag("physics-dialog").fetchSemanticsNode().boundsInRoot
            assertTrue(bounds.width <= 560f && bounds.height <= 620f && bounds.width < if (phone) 310f else 1140f)
            click("physics-dialog-done")
            onNodeWithTag("physics-dialog").assertDoesNotExist()
            runOnIdle { assertFalse(state.canUndo); assertEquals(scene.node, state.project.node) }
        } finally {
            executor.shutdownNow(); engine.close()
            if (prior == null) System.clearProperty("am.data") else System.setProperty("am.data", prior)
            dir.deleteRecursively()
        }
    }

    @Test fun secondaryDialogCanScrollToTheFooterWithKeyboardSizedSpace() = runSkikoComposeUiTest(size = Size(300f, 180f)) {
        var open by mutableStateOf(true)
        setContent {
            if (open) PhysicsPrompt({ open = false }, { androidx.compose.material3.Text("Title") }, {
                Column { repeat(12) { androidx.compose.material3.Text("Row $it", Modifier.height(48.dp)) } }
            }, { PhysicsAction({ open = false }, Modifier.testTag("close-dialog")) { "Done" } })
        }
        onNodeWithTag("close-dialog").performScrollTo().assertIsDisplayed().performClick()
        onNodeWithTag("physics-dialog").assertDoesNotExist()
    }

    @Test fun editorSurfaceUsesReadableInkInEveryBuiltInPalette() = runComposeUiTest {
        val old=app.absentmotion.ui.theme.Am.palette
        try {
            var observed by mutableStateOf(Color.Transparent)
            setContent { PhysicsSurface(Modifier.size(120.dp,60.dp).testTag("surface")) {
                val ink=androidx.compose.material3.LocalContentColor.current
                androidx.compose.material3.Text("Abc",Modifier.padding(start=12.dp))
                SideEffect { observed=ink }
            } }
            for((name,palette) in app.absentmotion.ui.theme.Palette.BuiltIn) {
                runOnIdle { app.absentmotion.ui.theme.Am.palette=palette }
                waitForIdle()
                assertEquals(name,palette.OnDark,observed)
                val bitmap=onNodeWithTag("surface").captureToImage().toAwtImage()
                val rendered=bitmap.getRGB(3,3)
                assertTrue(name,(0 until bitmap.width).any { x -> (0 until bitmap.height).any { y -> Color(bitmap.getRGB(x,y))==palette.OnDark } })
                val bg=Color(rendered);assertEquals(palette.Panel,bg)
                fun contrast(a:Color,b:Color):Float { val x=a.luminance();val y=b.luminance();return (maxOf(x,y)+0.05f)/(minOf(x,y)+0.05f) }
                for(surface in listOf(bg,palette.PanelInset,palette.Field,palette.Button)) assertTrue(name,contrast(observed,surface)>=4.5f)
                assertTrue(name,contrast(palette.OnAccent,palette.Accent)>=4.5f)
            }
        } finally { app.absentmotion.ui.theme.Am.palette=old }
    }

    @Test fun draftLayoutMovesCommitActionsAndKeepsTheFocusedBodyWhenResized() = runComposeUiTest {
        var wide by mutableStateOf(true)
        var pane by mutableStateOf(PhysicsPane.Bodies)
        setContent {
            PhysicsPanes(Modifier.requiredSize(if(wide) 1100.dp else 320.dp,600.dp),pane,{pane=it},
                { Box(it.testTag("stage")) },{ Box(it.testTag("body-list")) },{ m,w -> Box(m.testTag(if(w) "world-inspector" else "body-inspector")) },
                actions={ box -> Box(Modifier.size(40.dp).testTag(if(box) "apply-card" else "sticky-actions")) },
                previewMode={Box(Modifier.size(30.dp).testTag("preview-mode"))}, selection="Plus 1")
        }
        onNodeWithTag("apply-card").assertExists();onNodeWithTag("preview-mode").assertExists()
        onNodeWithTag("body-list").assertExists();onNodeWithTag("body-inspector").assertExists()
        runOnIdle { wide=false }
        onNodeWithTag("sticky-actions").assertExists();onNodeWithTag("apply-card").assertDoesNotExist()
        onNodeWithText("Plus 1",substring=true).performClick()
        onNodeWithTag("body-inspector").assertExists()
        onNodeWithTag("physics-tab-Properties").assertIsSelected()
        onNodeWithTag("physics-tab-World").performClick();onNodeWithTag("world-inspector").assertExists()
        onNodeWithTag("sticky-actions").assertExists()
    }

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

    @Test fun dragFollowsThePointerBeforeUpAndOnlyCommitsOnce() = runComposeUiTest {
        val box = PhysicsBody(7, PhysicsShape.Box, 24.0, 12.0, 30.0, 30.0, 0.0, 0, 5, false)
        val setup = WorkspaceSetup(WorldSettings(width = 200.0, height = 200.0))
        val edits = mutableListOf<WorkspaceSetup>()
        var tool by mutableStateOf(PreviewTool.Move)
        setContent {
            PhysicsPreviewCanvas(Modifier.size(200.dp).testTag("stage"), setup, listOf(box), null, null, 30, 0,
                emptyMap(), tool, 7L, emptySet(), 1.0, Offset.Zero, { _, _ -> }, {}, {}, { edits += it })
        }
        val stage = onNodeWithTag("stage")
        val before = stage.captureToImage().toAwtImage()
        val fill = before.getRGB(30, 30)
        stage.performTouchInput { down(Offset(30f, 30f)); moveTo(Offset(80f, 60f)) }
        val live = stage.captureToImage().toAwtImage()
        assertEquals(fill, live.getRGB(75, 62))
        assertNotEquals(fill, live.getRGB(30, 30))
        runOnIdle { assertTrue(edits.isEmpty()) }
        stage.performTouchInput { up() }
        runOnIdle { assertEquals(Placement(50.0, 30.0), edits.single().poses[7L]); tool = PreviewTool.Rotate }
        stage.performTouchInput { down(Offset(60f, 30f)); moveTo(Offset(30f, 60f)) }
        val rotated = stage.captureToImage().toAwtImage()
        assertEquals(fill, rotated.getRGB(32, 39))
        assertNotEquals(fill, rotated.getRGB(39, 32))
        stage.performTouchInput { moveTo(Offset(0f, 30f)); moveTo(Offset(30f, 0f)); up() }
        runOnIdle { assertEquals(2, edits.size); assertEquals(270.0, edits.last().poses.getValue(7L).turn, 0.001) }
        stage.performTouchInput { down(Offset(60f, 30f)); moveTo(Offset(30f, 60f)) }
        runOnIdle { tool = PreviewTool.Move }
        stage.performTouchInput { up() }
        runOnIdle { assertEquals(2, edits.size) }
    }

    @Test fun physicsToolsShareTapSelectionAndRespectGestureCancellationAndCameraInput() = runComposeUiTest {
        val box = PhysicsBody(9, PhysicsShape.Box, 20.0, 20.0, 30.0, 30.0, 0.0, 0, 5, false)
        val setup = WorkspaceSetup(WorldSettings(width = 200.0, height = 200.0))
        var selected by mutableStateOf<Long?>(null)
        var tool by mutableStateOf(PreviewTool.Move)
        val edits = mutableListOf<WorkspaceSetup>()
        var zoom by mutableDoubleStateOf(1.0)
        var pan by mutableStateOf(Offset.Zero)
        setContent {
            PhysicsPreviewCanvas(Modifier.size(200.dp).testTag("stage"), setup, listOf(box), null, null, 30, 0,
                emptyMap(), tool, selected, emptySet(), zoom, pan, { z, p -> zoom = z; pan = p }, { selected = it }, {}, { edits += it })
        }
        val stage = onNodeWithTag("stage")
        stage.performTouchInput { click(Offset(30f, 30f)) }
        runOnIdle { assertEquals(9L, selected) }
        stage.performTouchInput { down(Offset(30f, 30f)); moveTo(Offset(105f, 30f)); up() }
        runOnIdle { assertEquals(70.0, edits.single().poses.getValue(9L).dx, 0.01) }
        stage.performTouchInput {
            down(0, Offset(30f, 100f)); down(1, Offset(170f, 100f))
            updatePointerTo(0, Offset(12f, 100f)); updatePointerTo(1, Offset(188f, 100f)); move()
            up(0); up(1)
        }
        runOnIdle { assertTrue(zoom > 1.0); assertEquals(1, edits.size); zoom = 1.0; pan = Offset.Zero }
        stage.performMouseInput {
            moveTo(center); press(MouseButton.Tertiary)
            moveTo(center + Offset(36f, 18f)); release(MouseButton.Tertiary)
        }
        runOnIdle { assertEquals(Offset(36f, 18f), pan); assertEquals(1, edits.size); pan = Offset.Zero }
        stage.performMouseInput { moveTo(center); scroll(1f) }
        runOnIdle { assertEquals(-40f, pan.y, 0.01f); assertEquals(1, edits.size); pan = Offset.Zero; tool = PreviewTool.Launch }
        stage.performTouchInput { down(Offset(30f, 30f)); moveTo(Offset(80f, 30f)); up() }
        runOnIdle { assertEquals(2.0, edits.last().properties.getValue(9L).speed, 0.01); tool = PreviewTool.Gravity }
        stage.performTouchInput { down(center); moveTo(Offset(140f, 100f)); up() }
        runOnIdle { assertEquals(4.0, edits.last().world.gravity, 0.01); assertEquals(0.0, edits.last().world.direction, 0.01) }
    }

    @Test fun dragAnchorRetainsTheGrabOffsetAndUsesLocalRotatedAxes() = runComposeUiTest {
        val settings = BodySettings(behavior = BodyBehavior.Driven, anchorX = 20.0)
        val box = PhysicsBody(9, PhysicsShape.Box, 40.0, 30.0, 100.0, 100.0, 90.0, 0, 5, false, settings)
        val setup = WorkspaceSetup(WorldSettings(width = 200.0, height = 200.0))
        val edits = mutableListOf<WorkspaceSetup>()
        setContent {
            PhysicsPreviewCanvas(Modifier.size(200.dp).testTag("stage"), setup, listOf(box), null, null, 30, 0,
                emptyMap(), PreviewTool.Anchor, 9L, emptySet(), 1.0, Offset.Zero, { _, _ -> }, {}, {}, { edits += it })
        }
        val stage = onNodeWithTag("stage")
        stage.performTouchInput { down(Offset(105f, 120f)); moveTo(Offset(145f, 120f)) }
        val live = stage.captureToImage().toAwtImage()
        assertEquals(Color.Magenta, Color(live.getRGB(140, 120)))
        runOnIdle { assertTrue(edits.isEmpty()) }
        stage.performTouchInput { up() }
        runOnIdle {
            val changed = edits.single().properties.getValue(9L)
            assertEquals(20.0, changed.anchorX, 0.001)
            assertEquals(-40.0, changed.anchorY, 0.001)
        }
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

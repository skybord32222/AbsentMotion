package app.absentmotion.pc

import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import app.absentmotion.library.PhysicsPresetStore
import app.absentmotion.physics.*
import app.absentmotion.ui.editor.PhysicsAnimationSheet
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

@OptIn(ExperimentalTestApi::class)
class PhysicsKeysUiTest {
    @Test fun inlineLaunchFieldDoesNotCommitInvalidOrUnconfirmedValues() = runComposeUiTest {
        var speed by mutableDoubleStateOf(1.0)
        val changes=mutableListOf<Double>()
        setContent { app.absentmotion.ui.editor.PhysicsNumberEdit("Launch m/s",speed,0.0..1000.0,true){speed=it;changes+=it} }
        onNode(hasSetTextAction()).performTextReplacement("-2")
        onNode(hasClickAction() and isNotEnabled()).assertExists()
        onNode(hasSetTextAction()).performTextReplacement("7.5")
        runOnIdle {assertEquals(emptyList<Double>(),changes)}
        onNode(hasClickAction() and !hasSetTextAction()).performClick()
        runOnIdle { assertEquals(listOf(7.5),changes);assertEquals(7.5,speed,0.0) }
    }
    @Test fun randomizerOpensDirectlyAndOnlyChangesSelectedBodies() = runComposeUiTest {
        val dir=Files.createTempDirectory("physics-variation").toFile()
        try {
            val original=WorkspaceSetup(WorldSettings(),enabled=mapOf(5L to false,8L to false))
            var setup by mutableStateOf(original)
            val store=PhysicsPresetStore(dir.resolve("presets.xml"))
            setContent { PhysicsAnimationSheet(setup,mapOf(5L to "Disk",8L to "Wall"),5L,0,0..20,store,{setup=it},variationOnly=true,close={}) }
            onNodeWithTag("physics-key-value").assertDoesNotExist()
            onNodeWithTag("physics-random-low").performScrollTo().performTextReplacement("4")
            onNodeWithTag("physics-random-high").performScrollTo().performTextReplacement("2")
            onNodeWithTag("physics-random-apply").assertIsNotEnabled()
            onNodeWithTag("physics-random-high").performScrollTo().performTextReplacement("6")
            onNodeWithTag("physics-random-apply").performScrollTo().performClick()
            val result=setup
            runOnIdle { assertTrue(5L in result.properties);assertFalse(8L in result.properties);setup=original }
            onNodeWithTag("physics-random-apply").performScrollTo().performClick()
            runOnIdle { assertEquals(result,setup) }
        } finally { dir.deleteRecursively() }
    }

    @Test fun editableKeyCreatesAnActualPropertyTrackFromTheSheet() = runComposeUiTest {
        val dir=Files.createTempDirectory("physics-sheet").toFile()
        try {
            var setup by mutableStateOf(WorkspaceSetup(WorldSettings(),enabled=mapOf(5L to false)))
            val store=PhysicsPresetStore(dir.resolve("presets.xml"))
            setContent { PhysicsAnimationSheet(setup,mapOf(5L to "Disk"),5L,0,0..20,store,{setup=it},close={}) }
            onNodeWithTag("physics-key-frame").performScrollTo().performTextReplacement("6")
            onNodeWithTag("physics-key-value").performScrollTo().performTextReplacement("2.5")
            onNodeWithTag("physics-add-key").performScrollTo().performClick()
            runOnIdle {
                assertEquals(listOf(PhysicsKey(6,2.5)),setup.properties[5L]!!.keys[PhysicsProperty.Density])
                assertTrue(setup.poses.isEmpty())
            }
        } finally { dir.deleteRecursively() }
    }
}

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
    @Test fun editableKeyCreatesAnActualPropertyTrackFromTheSheet() = runComposeUiTest {
        val dir=Files.createTempDirectory("physics-sheet").toFile()
        try {
            var setup by mutableStateOf(WorkspaceSetup(WorldSettings(),enabled=mapOf(5L to false)))
            val store=PhysicsPresetStore(dir.resolve("presets.xml"))
            setContent { PhysicsAnimationSheet(setup,mapOf(5L to "Disk"),5L,0,0..20,store,{setup=it},{}) }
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

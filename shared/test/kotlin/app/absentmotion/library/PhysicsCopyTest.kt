package app.absentmotion.library

import app.absentmotion.model.*
import app.absentmotion.editor.focused
import app.absentmotion.editor.withFocused
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CancellationException

class PhysicsCopyTest {
    @get:Rule val tmp = TemporaryFolder()
    private fun base() = Scene.create("Saved", 240, 160, 24, 0)
    private fun withImage(scene: Scene, uri: String) = Scene(scene.node.copy(children = scene.node.children + XmlNode("shape",
        mapOf("id" to "3", "startTime" to "0", "endTime" to "200", "fillType" to "media", "fillImage" to uri))))

    @Test fun stagedInPlaceFailureAndCancelLeaveOriginalAndHistoryUntouched() {
        val dir=tmp.newFolder()
        val store=ProjectStore(dir);val source=base();val changed=source.withTitle("Baked");val id=store.create(source)
        val target=store.sceneFile(id);val before=target.readBytes()
        var live=source
        val history=app.absentmotion.editor.EditHistory({live}) { s,_->live=s }
        fun apply(stage:PhysicsInPlace) { stage.install();history.edit(null,changed) }
        val canceled=PhysicsInPlace.prepare(target,changed)
        assertArrayEquals(before,target.readBytes());canceled.discard()
        val failed=PhysicsInPlace.prepare(target,changed);failed.stage.delete()
        assertTrue(runCatching { apply(failed) }.isFailure); failed.discard()
        assertArrayEquals(before,target.readBytes());assertFalse(history.canUndo)
        val retry=PhysicsInPlace.prepare(target,changed);apply(retry);retry.discard()
        assertEquals(changed.title,store.load(id)!!.title);assertEquals(changed,live)
        history.undo();assertEquals(source,live);assertFalse(history.canUndo)
        history.redo();assertEquals(changed,live);assertFalse(history.canRedo)
    }

    @Test fun usesUnsavedRootAndPrivateCopiesOfOwnedMediaOnly() {
        val root = tmp.newFolder()
        val store = ProjectStore(root); val original = store.create(base())
        val owned = File(store.mediaDir(original), "nested/example.webp").apply { parentFile.mkdirs(); writeText("media") }
        val old = store.text(original)
        val latest = withImage(base().withTitle("Unsaved"), owned.toURI().toString())
        val copy = store.preparePhysicsCopy(original, latest, "Unsaved · Physics")
        assertEquals(old, store.text(original))
        assertEquals("media", File(store.mediaDir(copy.id), "nested/example.webp").readText())
        val result = store.load(copy.id)!!
        assertEquals("Unsaved · Physics", result.title)
        assertEquals(File(store.mediaDir(copy.id), "nested/example.webp").toURI().toString(), result.layer(3)!!.node["fillImage"])
        copy.accept()
        copy.discard()
        assertNotNull(store.load(copy.id))
    }

    @Test fun nestedFocusCopyRetainsUnsavedSiblingAndExternalUri() {
        val store = ProjectStore(tmp.newFolder())
        val id = store.create(base())
        val external = File(tmp.newFolder(), "external.png").apply { writeText("same") }.toURI().toString()
        val inner = withImage(base(), external)
        val group = XmlNode("embedScene", mapOf("id" to "8", "startTime" to "0", "endTime" to "200"), listOf(inner.node))
        val live = Scene(base().node.copy(children = base().node.children + group)).withTitle("Latest")
        val path = listOf(8L)
        val focused = requireNotNull(live.focused(path))
        val baked = live.withFocused(path, focused.update(3L) { it.copy(node = it.node.with("label", "Baked")) })
        val result = store.preparePhysicsCopy(id, baked, "Result")
        val loaded = requireNotNull(store.load(result.id))
        assertEquals(external, loaded.focused(path)!!.layer(3L)!!.node["fillImage"])
        assertEquals("Baked", loaded.focused(path)!!.layer(3L)!!.node["label"])
        assertNull(store.load(id)!!.layer(8))
        assertEquals("same", File(java.net.URI(external)).readText())
        result.discard()
    }

    @Test fun cancellationMidCopyAndDiscardAfterPersistenceLeaveOnlyOriginal() {
        val root = tmp.newFolder(); val store = ProjectStore(root); val original = store.create(base())
        val file = File(store.mediaDir(original), "file").apply { parentFile.mkdirs(); writeBytes(ByteArray(200_000)) }
        var n = 0
        try {
            store.preparePhysicsCopy(original, base(), "Canceled") { if (++n == 3) throw CancellationException() }
            fail("expected cancellation")
        } catch (_: CancellationException) {}
        assertEquals(setOf(original), File(root, "media").list().orEmpty().toSet())
        val copy = store.preparePhysicsCopy(original, base(), "Canceled")
        assertTrue(store.exists(copy.id))
        copy.discard()
        assertFalse(store.exists(copy.id))
        assertFalse(store.mediaDir(copy.id).exists())
        assertEquals(200_000L, file.length())
        assertEquals("Saved", store.load(original)!!.title)
    }

    @Test fun failedCandidateInitializationDoesNotSwitchTheEditorOrRetainItsCopy() {
        val store = ProjectStore(tmp.newFolder())
        val original = store.create(base())
        var active = original
        var restored = false
        val pending = store.preparePhysicsCopy(original, base(), "Candidate")
        try {
            activatePhysicsCopy<String>({ active == original }, { throw IllegalStateException("failed opening focus") },
                { active = it }, { restored = true })
            fail("failed candidate should propagate")
        } catch (_: IllegalStateException) {} finally { pending.discard() }
        assertTrue(restored)
        assertEquals(original, active)
        assertFalse(store.exists(pending.id))
        assertTrue(store.exists(active))
    }
}

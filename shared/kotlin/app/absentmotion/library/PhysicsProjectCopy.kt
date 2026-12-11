package app.absentmotion.library

import java.io.File
import java.nio.file.Files

internal class PhysicsProjectCopy(val id: String, private val remove: () -> Unit) {
    private var pending = true
    @Synchronized fun accept() { pending = false }
    @Synchronized fun discard() { if (pending) { remove(); pending = false } }
}

internal fun copyPhysicsMedia(source: File, target: File, checkActive: () -> Unit) {
    val buffer = ByteArray(64 * 1024)
    fun copy(from: File, to: File) {
        checkActive()
        check(!Files.isSymbolicLink(from.toPath()))
        if (from.isDirectory) {
            check(to.mkdir() || (!to.exists() && to.mkdirs()))
            val children = from.listFiles() ?: throw java.io.IOException("Cannot list owned media")
            children.forEach { copy(it, File(to, it.name)) }
        } else {
            check(from.isFile && to.createNewFile())
            from.inputStream().use { input -> to.outputStream().use { output ->
                while (true) {
                    checkActive()
                    val read = input.read(buffer)
                    if (read < 0) break
                    output.write(buffer, 0, read)
                }
            } }
        }
    }
    copy(source, target)
}

internal fun <T> activatePhysicsCopy(current: () -> Boolean, prepare: () -> T, publish: (T) -> Unit, restore: () -> Unit): Boolean {
    if (!current()) return false
    try {
        val candidate = prepare()
        if (!current()) return false
        publish(candidate)
        return true
    } catch (failure: Exception) {
        if (current()) restore()
        throw failure
    }
}

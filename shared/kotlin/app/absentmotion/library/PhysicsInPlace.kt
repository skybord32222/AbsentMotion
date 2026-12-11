package app.absentmotion.library

import app.absentmotion.model.Scene
import app.absentmotion.model.writeUtf8
import java.io.File
import java.io.FileOutputStream

internal class PhysicsInPlace private constructor(private val target:File,internal val stage:File) {
    fun install() = replaceAtomically(stage,target,tries=1)
    fun discard() { if(stage.exists()) check(stage.delete()) }

    companion object {
        fun prepare(target:File,scene:Scene):PhysicsInPlace {
            check(target.isFile)
            val stage=File.createTempFile(".physics-", ".stage",target.parentFile)
            try {
                FileOutputStream(stage).use { out ->
                    out.writeUtf8(scene::writeXml)
                    out.fd.sync()
                }
                return PhysicsInPlace(target,stage)
            } catch(e:Throwable) { stage.delete(); throw e }
        }
    }
}

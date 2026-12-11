package app.absentmotion.library

import app.absentmotion.editor.*
import app.absentmotion.model.*
import app.absentmotion.physics.*
import java.io.File

internal data class PhysicsPreset(val name:String,val body:BodySettings?=null,val world:WorldSettings?=null) {
    init { require(name.isNotBlank() && name.length<=80 && (body==null)!=(world==null)) }
}

internal class PhysicsPresetStore(private val file:File) {
    private fun root()=if(file.exists()) {
        require(file.length()<=8L*1024*1024)
        file.reader().use { XmlNode.parse(it,120000) }.also { require(it.name=="physicsPresets" && it["version"]=="1") }
    } else XmlNode("physicsPresets",mapOf("version" to "1"))
    @Synchronized fun list():List<PhysicsPreset> = root().children.map { entry ->
        require(entry.name=="preset")
        val name=requireNotNull(entry["name"]);val kind=entry["kind"]
        val base=Scene.create("Physics preset",1,1,30,0)
        val empty=base.withPhysicsRecord(PhysicsRecord(WorkspaceSetup(WorldSettings()),0,0,emptyMap())).node.child("amPhysics")!!
        val record=when(kind) {
            "world" -> empty.withChild("world",entry.child("world") ?: error("Missing world preset"))
            "body" -> empty.copy(children=empty.children + XmlNode("body",mapOf("id" to "1","mode" to "off","hidden" to "false"),listOf(entry.child("material") ?: error("Missing body preset"))))
            else -> error("Invalid preset kind")
        }
        val setup=checkNotNull(Scene(base.node.withChild("amPhysics",record)).physicsRecord().record).setup
        if(kind=="body") PhysicsPreset(name,checkNotNull(setup.properties[1L]).cleanRefs(emptySet())) else PhysicsPreset(name,world=setup.world)
    }
    @Synchronized fun save(p:PhysicsPreset) {
        val name=p.name.trim();val mode=if(p.body!=null) "body" else "world"
        val root=root();val old=root.children.filterNot { it["name"]==name && it["kind"]==mode }
        require(old.size<256)
        val setup=WorkspaceSetup(p.world?.copy(width=1.0,height=1.0) ?: WorldSettings(),properties=p.body?.let { mapOf(1L to it.cleanRefs(emptySet())) }.orEmpty())
        val rec=Scene.create("Physics preset",1,1,30,0).withPhysicsRecord(PhysicsRecord(setup,0,0,emptyMap())).node.child("amPhysics")!!
        val element=if(p.body!=null) rec.child("body")!!.child("material")!! else rec.child("world")!!
        val next=root.copy(children=old+XmlNode("preset",mapOf("name" to name,"kind" to mode),listOf(element))).toXml()
        require(next.toByteArray().size<=8*1024*1024)
        writeAtomically(file,next)
    }
    @Synchronized fun delete(p:PhysicsPreset) {
        val kind=if(p.body!=null) "body" else "world"
        val root=root();writeAtomically(file,root.copy(children=root.children.filterNot { it["name"]==p.name && it["kind"]==kind }).toXml())
    }
}

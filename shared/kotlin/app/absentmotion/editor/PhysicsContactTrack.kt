package app.absentmotion.editor

import app.absentmotion.model.*
import app.absentmotion.physics.*

internal data class ContactMark(val frame:Int,val partner:Long?,val wall:Boundary?,val began:Boolean)

internal fun Layer.contactTrack():List<ContactMark> = node.child("physicsContacts")?.takeIf { it["version"]=="1" }?.children.orEmpty().mapNotNull {
    val frame=it["frame"]?.toIntOrNull() ?: return@mapNotNull null
    val began=it["begin"]?.toBooleanStrictOrNull() ?: return@mapNotNull null
    val id=it["partner"]?.toLongOrNull()
    val wall=it["wall"]?.let { name -> Boundary.entries.find { w -> w.name==name } }
    if ((id==null)==(wall==null)) null else ContactMark(frame,id,wall,began)
}

internal fun Scene.writeContactTracks(export:Set<Long>, range:IntRange, events:List<PhysicsContact>, check:()->Unit):Scene {
    if(export.isEmpty()) return this
    val out=mutableMapOf<Long,MutableList<ContactMark>>()
    for(e in events) {
        check()
        if(e.frame !in range) continue
        val p=e.pair
        if(p.body in export) out.getOrPut(p.body){ mutableListOf() }.add(ContactMark(e.frame,p.partner,p.boundary,e.began))
        p.partner?.takeIf { it in export }?.let { out.getOrPut(it){ mutableListOf() }.add(ContactMark(e.frame,p.body,null,e.began)) }
    }
    return export.fold(this) { current,id -> current.update(id) { layer ->
        check()
        val previous=layer.node.child("physicsContacts")
        require(previous==null || previous["version"]=="1")
        val rows=(layer.contactTrack().filter { it.frame !in range } + out[id].orEmpty()).sortedBy { it.frame }
        val node=if(rows.isEmpty()) null else XmlNode("physicsContacts",mapOf("version" to "1"),rows.map {
            check()
            XmlNode("event",mapOf("frame" to it.frame.toString(),"begin" to it.began.toString()) +
                (it.partner?.let { n -> mapOf("partner" to n.toString()) } ?: mapOf("wall" to checkNotNull(it.wall).name)))
        })
        Layer(layer.node.withChild("physicsContacts",node))
    } }
}

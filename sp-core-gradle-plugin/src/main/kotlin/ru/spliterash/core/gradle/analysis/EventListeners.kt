package ru.spliterash.core.gradle.analysis

import org.objectweb.asm.Type

/** Methods annotated with @EventListener / @TransactionalEventListener, matched against the type of a published event. */
internal class EventListeners(private val index: ClassIndex) {
    private class Listener(val ref: MethodRef, val eventType: String)

    private val listeners: List<Listener> by lazy {
        index.byName.values.flatMap { c ->
            c.methods.mapNotNull { m ->
                val annotated = m.visibleAnnotations.orEmpty().any { it.desc in ANNOTATIONS }
                val param = Type.getArgumentTypes(m.desc).firstOrNull()?.takeIf { it.sort == Type.OBJECT }
                if (annotated && param != null) Listener(MethodRef(c.name, m.name, m.desc), param.internalName) else null
            }
        }
    }

    /** A listener matches when its parameter type and the static event type are related in either direction. */
    fun matching(eventTypes: List<String>): List<MethodRef> =
        listeners.filter { l -> eventTypes.any { e -> e == l.eventType || index.isSubtype(l.eventType, e) || index.isSubtype(e, l.eventType) } }.map { it.ref }

    private companion object {
        val ANNOTATIONS = setOf("Lorg/springframework/context/event/EventListener;", "Lorg/springframework/transaction/event/TransactionalEventListener;")
    }
}

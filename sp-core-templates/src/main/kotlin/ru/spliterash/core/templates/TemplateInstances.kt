package ru.spliterash.core.templates

import jakarta.persistence.EntityManager
import ru.spliterash.core.graphql.MutationSupport

/** Deleting an instance, with or without what it generated. */
class TemplateInstances(private val entityManager: EntityManager, private val store: TemplateStore, private val support: MutationSupport) {
    fun delete(instance: TemplateInstance, mode: TemplateDeleteMode) {
        val info = store.registry[instance.template]
        val generated = info.generates.flatMap { store.linked(instance, it.java).entries }.associate { it.key to it.value }
        ApplyContext.run {
            when (mode) {
                TemplateDeleteMode.UNLINK -> generated.values.forEach { clear(Props.link(it)!!) }
                TemplateDeleteMode.DELETE_GENERATED -> {
                    val changed = generated.filterValues { Props.link(it)!!.overrides.isNotEmpty() }.keys.sorted()
                    if (changed.isNotEmpty()) throw TemplateConflictException(changed)
                    // Against the order of the references of the graph: what refers to another node goes first.
                    val order = store.graph(instance).nodes.map { it.key }
                    generated.entries.sortedByDescending { order.indexOf(it.key) }.forEach { support.remove(it.value) }
                }
            }
            entityManager.flush()
            entityManager.remove(instance)
        }
    }

    private fun clear(link: TemplateLink) {
        link.instance = null
        link.key = null
        link.overrides = emptyList()
    }
}

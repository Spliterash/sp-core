package ru.spliterash.core.templates

import org.springframework.context.event.EventListener
import ru.spliterash.core.meta.MetaAttached
import ru.spliterash.core.meta.MetaDetached
import ru.spliterash.core.meta.MetaUpdated

/** Notes the changes a person makes to generated entities as overrides, so that applying the template does not undo them. */
class OverrideTracker(private val store: TemplateStore, private val planner: TemplatePlanner) {
    private fun target(entity: Any): Triple<TemplateLink, TemplateInstance, Node>? {
        val link = Props.link(entity) ?: return null
        val instance = Props.unproxy(link.instance) as? TemplateInstance ?: return null
        val node = store.graph(instance)[link.key ?: return null] ?: return null
        return Triple(link, instance, node)
    }

    private fun add(link: TemplateLink, names: Collection<String>) {
        if (names.isNotEmpty()) link.overrides = (link.overrides + names).distinct().sorted()
    }

    /** [changed] are the names of the properties an update changed. */
    fun updated(entity: Any, changed: List<String>) {
        if (ApplyContext.active) return
        val (link, _, node) = target(entity) ?: return
        add(link, changed.filter { it in node.managed })
    }

    /** The key of a deleted entity stays out of the next plan. */
    fun deleted(entity: Any) {
        if (ApplyContext.active) return
        val link = Props.link(entity) ?: return
        val instance = Props.unproxy(link.instance) as? TemplateInstance ?: return
        instance.excludedKeys = (instance.excludedKeys + (link.key ?: return)).distinct().sorted()
        store.invalidate(instance.id)
    }

    @EventListener
    fun on(event: MetaUpdated) {
        if (ApplyContext.active) return
        val meta = Props.unproxy(event.meta)!!
        val (link, _, node) = target(Props.unproxy(Props.get(meta, "holder"))!!) ?: return
        val field = planner.metaField(Props.typeOf(meta))
        val managed = node.metas.entries.firstOrNull { it.key.java == Props.typeOf(meta) }?.value?.let { it.values.keys + it.bindings.keys } ?: return
        add(link, event.changed.filter { it in managed }.map { "$field.$it" })
    }

    @EventListener
    fun on(event: MetaAttached) = presence(event.meta)

    @EventListener
    fun on(event: MetaDetached) = presence(event.meta)

    private fun presence(meta: Any) {
        if (ApplyContext.active) return
        val unproxied = Props.unproxy(meta)!!
        val (link, _, node) = target(Props.unproxy(Props.get(unproxied, "holder"))!!) ?: return
        if (node.metas.keys.none { it.java == Props.typeOf(unproxied) }) return
        add(link, listOf(planner.metaField(Props.typeOf(unproxied))))
    }
}

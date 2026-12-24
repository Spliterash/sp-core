package ru.spliterash.core.templates

import jakarta.persistence.EntityManager
import ru.spliterash.core.data.query.get

/** Makes applied instances stale when what they were applied from changes. */
class TemplateStaleness(private val entityManager: EntityManager, private val store: TemplateStore) {
    fun paramsChanged(instance: TemplateInstance) {
        if (instance.status == TemplateStatus.UP_TO_DATE) instance.status = TemplateStatus.STALE
        instance.idOrNull?.let(store::invalidate)
    }

    /** The settings of a template changed: its applied instances are written through the ORM, so the audit shows them in the same group. */
    fun settingsChanged(settings: TemplateSettings) {
        markStale(settings.template, null)
        store.invalidateAll()
    }

    /** At startup: the instances applied by an older revision of the code. */
    fun revisionsChanged() {
        for (info in store.registry.templates.values) {
            markStale(info.name, info.revision)
        }
    }

    /** The applied instances of [template], those applied by a revision older than [revision] when it is given. */
    private fun markStale(template: String, revision: Int?) {
        val cb = entityManager.criteriaBuilder
        val query = cb.createQuery(TemplateInstance::class.java)
        val root = query.from(TemplateInstance::class.java)
        val where = mutableListOf(cb.equal(root.get(TemplateInstance::templateColumn), template), cb.equal(root.get(TemplateInstance::status), TemplateStatus.UP_TO_DATE))
        if (revision != null) where += cb.or(cb.isNull(root.get(TemplateInstance::appliedRevision)), cb.lessThan(root.get(TemplateInstance::appliedRevision), revision))
        entityManager.createQuery(query.select(root).where(*where.toTypedArray())).resultList.forEach { it.status = TemplateStatus.STALE }
    }

    /** An instance of a template the code no longer has stops the application: it could never be applied or read. */
    fun requireKnownTemplates() {
        // Hibernate leaves out rows whose discriminator it does not know, so the check asks the database directly.
        val names = entityManager.unwrap(org.hibernate.Session::class.java).doReturningWork { connection ->
            connection.createStatement().use { statement ->
                statement.executeQuery("select template from template_instance union select template from template_settings").use { rows ->
                    generateSequence { if (rows.next()) rows.getString(1) else null }.toList()
                }
            }
        }
        val unknown = names.filter { it !in store.registry.templates }
        check(unknown.isEmpty()) { "The database has instances or settings of templates the code does not know: ${unknown.sorted()}; known: ${store.registry.templates.keys.sorted()}" }
    }
}

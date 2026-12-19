package ru.spliterash.core.data.entity

import jakarta.persistence.EntityManagerFactory
import org.hibernate.engine.spi.SessionFactoryImplementor
import org.hibernate.envers.Audited
import org.hibernate.metamodel.mapping.ForeignKeyDescriptor
import org.hibernate.metamodel.mapping.PluralAttributeMapping
import org.hibernate.metamodel.mapping.internal.ToOneAttributeMapping
import org.springframework.beans.factory.SmartInitializingSingleton
import ru.spliterash.core.data.config.SpCoreProperties

/**
 * Fails the startup when the model breaks the rules that keep loading predictable: no entity collections
 * (`@OneToMany`, `@ManyToMany`, `@ElementCollection`), no inverse `@OneToOne(mappedBy)`, no audit on high-volume entities.
 * Arrays of scalars and JSON are base attributes, not collections. All violations are reported at once.
 */
class ModelRulesVerifier(
    private val entityManagerFactory: EntityManagerFactory,
    private val properties: SpCoreProperties,
) : SmartInitializingSingleton {
    override fun afterSingletonsInstantiated() {
        val violations = violations()
        check(violations.isEmpty()) { "sp-core model rules are violated:\n" + violations.joinToString("\n") { " - $it" } }
    }

    fun violations(): List<String> {
        val result = sortedSetOf<String>()
        val forbidden = properties.audit.forbiddenEntities.toSet()
        entityManagerFactory.unwrap(SessionFactoryImplementor::class.java).mappingMetamodel.forEachEntityDescriptor { entity ->
            val name = entity.jpaEntityName
            entity.attributeMappings.forEach { attribute ->
                when {
                    attribute is PluralAttributeMapping ->
                        result += "$name.${attribute.attributeName}: collections of entities are forbidden, query the other side by its foreign key"
                    attribute is ToOneAttributeMapping && attribute.sideNature == ForeignKeyDescriptor.Nature.TARGET ->
                        result += "$name.${attribute.attributeName}: inverse @OneToOne(mappedBy) is forbidden, keep the foreign key on one side only"
                }
            }
            val type = entity.mappedClass
            if (type != null && type.isAnnotationPresent(Audited::class.java) && (name in forbidden || type.name in forbidden)) {
                result += "$name: @Audited is forbidden for this entity (sp-core.audit.forbidden-entities)"
            }
        }
        return result.toList()
    }
}

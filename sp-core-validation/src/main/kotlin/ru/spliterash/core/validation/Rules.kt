package ru.spliterash.core.validation

import am.ik.yavi.core.ConstraintViolation
import am.ik.yavi.core.Validator
import ru.spliterash.core.annotations.Violation

/**
 * Rules of an entity, written next to it as a Spring component. The generated mutations run them after the input is applied
 * and before the write, and answer with one `ValidationFailed` that holds every violation.
 *
 * ```kotlin
 * @Component
 * class ProductCategoryRules : Rules<ProductCategory>({
 *     text(ProductCategoryPaths.name) { it.notBlank().lessThanOrEqual(100) }
 *     int(ProductCategoryPaths.order) { it.greaterThanOrEqual(0) }
 * })
 * ```
 *
 * Paths come from the generated metamodel (`X_`), so a rule cannot name a property that does not exist or has another type.
 * Uniqueness and references are not rules: PostgreSQL enforces them.
 */
public abstract class Rules<X : Any>(configure: RulesBuilder<X>.() -> Unit) {
    private val validator: Validator<X> = RulesBuilder<X>().apply(configure).yavi.build()

    /** Every violated rule of [entity]; empty when it is valid. */
    public fun violations(entity: X): List<Violation> = validator.validate(entity).map(::toViolation)

    private fun toViolation(v: ConstraintViolation): Violation =
        Violation(pathOf(v.name()), v.messageKey().substringAfterLast('.'), v.message())

    internal companion object {
        private val SEGMENT = Regex("([^.\\[\\]]+)|\\[(\\d+)]")

        /** Yavi names such as `rewards[2].amount` become `["rewards", "2", "amount"]`. */
        fun pathOf(name: String): List<String> = SEGMENT.findAll(name).map { it.groupValues[1].ifEmpty { it.groupValues[2] } }.toList()
    }
}

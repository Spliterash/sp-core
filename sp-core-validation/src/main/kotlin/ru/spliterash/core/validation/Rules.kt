package ru.spliterash.core.validation

import am.ik.yavi.builder.ValidatorBuilder
import am.ik.yavi.constraint.CharSequenceConstraint
import am.ik.yavi.constraint.IntegerConstraint
import am.ik.yavi.constraint.LongConstraint
import am.ik.yavi.core.ConstraintViolation
import am.ik.yavi.core.Validator
import ru.spliterash.core.annotations.ApiPath
import ru.spliterash.core.annotations.Violation

/**
 * Rules of an entity, written next to it as a Spring component. The generated mutations run them after the input is applied
 * and before the write, and answer with one `ValidationFailed` that holds every violation.
 *
 * ```kotlin
 * @Component
 * class ProductCategoryRules : Rules<ProductCategory>({
 *     text(ProductCategory_.name) { it.notBlank().lessThanOrEqual(100) }
 *     int(ProductCategory_.order) { it.greaterThanOrEqual(0) }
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

/** The DSL of [Rules]: one function per kind of value, each taking a path of the metamodel. */
public class RulesBuilder<X : Any> internal constructor() {
    internal val yavi: ValidatorBuilder<X> = ValidatorBuilder.of()

    /** Rules of a string property. */
    public fun text(path: ApiPath<X, String?>, rule: (CharSequenceConstraint<X, String>) -> CharSequenceConstraint<X, String>) {
        yavi.constraint(ValidatorBuilder.ToCharSequence<X, String> { path.read(it) }, path.name) { rule(it) }
    }

    /** Rules of an `Int` property. */
    public fun int(path: ApiPath<X, Int?>, rule: (IntegerConstraint<X>) -> IntegerConstraint<X>) {
        yavi.constraint(ValidatorBuilder.ToInteger<X> { path.read(it) }, path.name) { rule(it) }
    }

    /** Rules of a `Long` property. */
    public fun long(path: ApiPath<X, Long?>, rule: (LongConstraint<X>) -> LongConstraint<X>) {
        yavi.constraint(ValidatorBuilder.ToLong<X> { path.read(it) }, path.name) { rule(it) }
    }

    /** Escape hatch: the Yavi builder itself, for rules this DSL has no function for. */
    public fun yavi(block: ValidatorBuilder<X>.() -> Unit) {
        yavi.block()
    }
}

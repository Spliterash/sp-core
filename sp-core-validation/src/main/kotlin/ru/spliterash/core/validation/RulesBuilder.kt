package ru.spliterash.core.validation

import am.ik.yavi.builder.ValidatorBuilder
import am.ik.yavi.constraint.CharSequenceConstraint
import am.ik.yavi.constraint.IntegerConstraint
import am.ik.yavi.constraint.LongConstraint
import ru.spliterash.core.annotations.ApiPath

/** The DSL of [Rules]: one function per kind of value, each taking a path of the metamodel. */
public class RulesBuilder<X : Any> internal constructor() {
    internal val yavi: ValidatorBuilder<X> = ValidatorBuilder.of()

    /** Rules of a string property. */
    public fun text(path: ApiPath<X, String?>, rule: (CharSequenceConstraint<X, String>) -> CharSequenceConstraint<X, String>) {
        yavi._string({ path.read(it) }, path.name) { rule(it) }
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

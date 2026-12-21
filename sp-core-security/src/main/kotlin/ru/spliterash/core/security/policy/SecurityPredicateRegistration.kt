package ru.spliterash.core.security.policy

/** Generated binding from `(entity, name)` in role files to its Spring [SecurityPredicate] bean. */
public open class SecurityPredicateRegistration(
    public val entity: String,
    public val name: String,
    public val predicate: SecurityPredicate<*>,
)

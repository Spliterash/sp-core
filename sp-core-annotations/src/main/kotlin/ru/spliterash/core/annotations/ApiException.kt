package ru.spliterash.core.annotations

/**
 * Root of every error that is part of the API contract.
 *
 * Exactly two categories exist: [CommonErrorException] and [DomainErrorException]. The class is sealed so
 * application code cannot extend it directly; the compiler records the permitted subclasses in the bytecode.
 * Being a [RuntimeException], an instance thrown from a transactional method rolls the transaction back. It has no stack trace:
 * it is a result of the operation, not a failure.
 */
public sealed class ApiException(message: String, cause: Throwable? = null) : RuntimeException(message, cause, true, false) {
    /** Stable machine-readable code, e.g. `NO_MONEY` for `NoMoneyException`. */
    public val code: String get() = ErrorNames.code(ErrorNames.typeName(javaClass))
}

/** Base class of the standard errors shipped with sp-core (not found, version conflict, ...). */
public abstract class CommonErrorException(message: String, cause: Throwable? = null) : ApiException(message, cause)

/** Base class of the errors that belong to the domain of an application (e.g. not enough money). */
public abstract class DomainErrorException(message: String, cause: Throwable? = null) : ApiException(message, cause)

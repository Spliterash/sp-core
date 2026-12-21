package ru.spliterash.core.annotations

/** Base class of the errors that belong to the domain of an application (e.g. not enough money). */
public abstract class DomainErrorException(message: String, cause: Throwable? = null) : ApiException(message, cause)

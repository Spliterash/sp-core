package ru.spliterash.core.annotations

/** Base class of the standard errors shipped with sp-core (not found, version conflict, ...). */
public abstract class CommonErrorException(message: String, cause: Throwable? = null) : ApiException(message, cause)

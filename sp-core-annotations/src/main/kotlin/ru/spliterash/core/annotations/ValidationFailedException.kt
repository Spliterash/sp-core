package ru.spliterash.core.annotations

/**
 * The input is not acceptable.
 *
 * @property violations every broken rule
 */
public class ValidationFailedException(
    public val violations: List<Violation>,
) : CommonErrorException("Validation failed: " + violations.joinToString { "${it.dotted}: ${it.message}" })

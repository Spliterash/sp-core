package ru.spliterash.core.annotations

import java.util.UUID

/**
 * The record does not exist.
 *
 * @property type entity type, e.g. `Product`
 * @property id the requested id
 */
public class NotFoundException(public val type: String, public val id: UUID) : CommonErrorException("$type $id was not found")

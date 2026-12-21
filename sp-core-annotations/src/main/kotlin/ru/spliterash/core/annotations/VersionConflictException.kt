package ru.spliterash.core.annotations

import java.util.UUID

/**
 * A record was changed by somebody else: the version the client saw is not the current one.
 *
 * @property type entity type, e.g. `Product`
 * @property id id of the record
 * @property currentVersion version the record has now (the client re-reads and retries)
 */
public class VersionConflictException(
    public val type: String,
    public val id: UUID,
    public val currentVersion: Int,
) : CommonErrorException("$type $id was changed concurrently, current version is $currentVersion")

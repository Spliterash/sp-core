package ru.spliterash.core.annotations

import java.util.UUID

/**
 * The record cannot be deleted because other records still point to it.
 *
 * @property type entity type of the record that was to be deleted
 * @property id id of that record
 * @property references the records that point to it (the first few)
 * @property groups the references counted per type and field
 */
public class HasReferencesException(
    public val type: String,
    public val id: UUID,
    public val references: List<BlockingReference>,
    public val groups: List<ReferenceGroup> = references.groupBy { it.type to it.attribute }
        .map { (key, refs) -> ReferenceGroup(key.first, key.second, refs.size, refs.map { it.id }) },
) : CommonErrorException("$type $id is referenced by " + groups.joinToString { "${it.type}.${it.field} (${it.count})" })

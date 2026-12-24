package ru.spliterash.core.graphql.api

import ru.spliterash.core.data.entity.BaseEntity
import java.util.UUID

/** How `rollbackChangeGroup` undoes the change of one type of meta; generated next to the mutations of the meta. */
interface MetaRollback {
    val entityClass: Class<out BaseEntity>

    /** Puts the meta [id] back to how it was in [revision], or detaches it when that is null, with the right to update its holder. */
    fun undo(id: UUID, revision: Long?)

    /** The rules of the meta, asked once the whole group is undone: they may depend on its other records. */
    fun validate(id: UUID)
}

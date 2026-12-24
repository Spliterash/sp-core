package ru.spliterash.core.graphql

import ru.spliterash.core.annotations.ApiException
import ru.spliterash.core.annotations.BulkFailedException
import ru.spliterash.core.annotations.BulkItemFailure
import ru.spliterash.core.annotations.GlobalPermission
import ru.spliterash.core.annotations.HasReferencesException
import ru.spliterash.core.annotations.ValidationFailedException
import ru.spliterash.core.annotations.Violation
import ru.spliterash.core.data.audit.HistoryRestore
import ru.spliterash.core.data.audit.RevisionKind
import ru.spliterash.core.data.audit.RollbackStep
import ru.spliterash.core.graphql.api.MetaRollback
import java.util.UUID

/**
 * The `rollbackChangeGroup` mutation: undoes a change group through the generated `restore` and `delete` of its records, so the
 * rights, rules and hooks of each apply. The first record that cannot be undone fails the whole group and is named by its id.
 * A created record that something points to now is `HasReferences`.
 */
class ChangeGroupRollback(
    private val support: MutationSupport,
    private val history: () -> HistoryRestore,
    private val registry: () -> ApiRegistry,
    metas: List<MetaRollback>,
) {
    private val metas = metas.associateBy { it.entityClass }

    fun rollback(groupId: UUID): Any {
        support.check(PERMISSION)
        val steps = history().steps(groupId)
        for (step in steps) attempt(step) { undo(step) }
        for (step in steps) metas[step.type]?.let { attempt(step) { it.validate(step.id) } }
        return ApiErrorValue("ChangeGroupRollback", mapOf("affected" to steps.size))
    }

    private inline fun attempt(step: RollbackStep, block: () -> Unit) {
        try {
            block()
        } catch (e: HasReferencesException) {
            // A foreign key names the references only after the transaction is over, so the answer is the same for ids inside JSON.
            throw e
        } catch (e: ApiException) {
            throw BulkFailedException(listOf(BulkItemFailure(step.id, e)))
        }
    }

    private fun undo(step: RollbackStep) {
        val created = step.kind == RevisionKind.CREATED
        metas[step.type]?.let { return it.undo(step.id, step.revision.takeUnless { created }) }
        val name = registry().entityByClass[step.type]?.name ?: throw refused("${step.type.simpleName} is not part of the API")
        val operation = if (created) "DELETE" else "RESTORE"
        if (registry().manifest.entity(name)?.mutations?.contains(operation) != true) throw refused("$name has no ${operation.lowercase()} mutation")
        val crud = registry().crud.getValue(name)
        if (created) crud.delete(step.id, null) else crud.restore(step.id, step.revision, null)
    }

    private fun refused(why: String) = ValidationFailedException(listOf(Violation(listOf("changeGroupId"), "rollback.unsupported", why)))

    companion object {
        val PERMISSION = GlobalPermission("rollbackChangeGroup")
    }
}

package ru.spliterash.core.graphql.scheduled

import graphql.language.Field
import graphql.language.FragmentDefinition
import graphql.language.FragmentSpread
import graphql.language.InlineFragment
import graphql.language.OperationDefinition
import graphql.language.SelectionSet
import graphql.parser.Parser
import graphql.schema.GraphQLSchema
import graphql.validation.Validator
import jakarta.persistence.EntityManager
import jakarta.persistence.LockModeType
import org.springframework.graphql.ExecutionGraphQlService
import org.springframework.graphql.support.DefaultExecutionGraphQlRequest
import tools.jackson.databind.json.JsonMapper
import ru.spliterash.core.annotations.ValidationFailedException
import ru.spliterash.core.annotations.Violation
import ru.spliterash.core.data.concurrency.MutationTransaction
import ru.spliterash.core.data.outbox.Outbox
import ru.spliterash.core.graphql.ApiErrorValue
import ru.spliterash.core.graphql.MutationSupport
import java.time.Clock
import java.time.Duration
import java.util.Locale
import java.util.UUID

/** The `scheduleOperation` and `cancelScheduledOperation` mutations. */
class ScheduledOperations(
    private val entityManager: EntityManager,
    private val support: MutationSupport,
    private val outbox: () -> Outbox,
    private val transaction: MutationTransaction,
    private val clock: Clock,
    private val author: OperationAuthor,
    private val schema: () -> GraphQLSchema,
    private val service: () -> ExecutionGraphQlService,
    private val json: JsonMapper,
) {
    private val forbidden = setOf("scheduleOperation", "cancelScheduledOperation")

    fun schedule(runAt: java.time.Instant, document: String, variables: String?): ScheduledOperation {
        support.check(SchedulePermissions.Schedule)
        validate(runAt, document, variables)
        val operation = ScheduledOperation().also {
            it.runAt = runAt
            it.document = document
            it.variables = variables
            it.authorId = author.current()
        }
        entityManager.persist(operation)
        val delay = Duration.between(clock.instant(), runAt).coerceAtLeast(Duration.ZERO)
        outbox().afterCommit(ScheduledOperationTask.REFERENCE, operation.id.toString(), delay) { operation.id }
        return operation
    }

    fun cancel(id: UUID, expectedVersion: Int? = null): ScheduledOperation {
        support.check(SchedulePermissions.Cancel)
        // The permission to cancel is the only right that applies to a scheduled operation: it has no read permission of its own.
        val operation = locked(id) ?: throw ru.spliterash.core.annotations.NotFoundException("ScheduledOperation", id)
        support.checkVersion("ScheduledOperation", id, operation.version, expectedVersion)
        if (operation.status != ScheduledOperationStatus.PENDING) {
            throw ValidationFailedException(listOf(Violation(listOf("status"), "notPending", "the operation is ${operation.status}, only a PENDING one can be cancelled")))
        }
        operation.status = ScheduledOperationStatus.CANCELLED
        operation.finishedAt = clock.instant()
        support.flush()
        return operation
    }

    private fun validate(runAt: java.time.Instant, document: String, variables: String?) {
        val violations = ArrayList<Violation>()
        if (runAt.isBefore(clock.instant().minusSeconds(1))) violations += Violation(listOf("runAt"), "past", "runAt is in the past")
        val parsed = try {
            Parser().parseDocument(document)
        } catch (e: Exception) {
            throw ValidationFailedException(listOf(Violation(listOf("document"), "syntax", e.message ?: "cannot parse the document")))
        }
        val operations = parsed.definitions.filterIsInstance<OperationDefinition>()
        when {
            operations.size != 1 -> violations += Violation(listOf("document"), "oneOperation", "the document must contain exactly one operation")
            operations.single().operation != OperationDefinition.Operation.MUTATION -> violations += Violation(listOf("document"), "mutationOnly", "only a mutation can be scheduled")
            rootFields(operations.single().selectionSet, parsed.definitions.filterIsInstance<FragmentDefinition>().associateBy { it.name }).any { it in forbidden } ->
                violations += Violation(listOf("document"), "notSchedulable", "scheduleOperation and cancelScheduledOperation cannot be scheduled")
            else -> Validator().validateDocument(schema(), parsed, Locale.ROOT).forEach { violations += Violation(listOf("document"), "invalid", it.message ?: "invalid") }
        }
        if (variables != null) {
            try {
                if (!json.readTree(variables).isObject) violations += Violation(listOf("variables"), "notObject", "variables must be a JSON object")
            } catch (e: Exception) {
                violations += Violation(listOf("variables"), "syntax", "variables are not valid JSON")
            }
        }
        if (violations.isNotEmpty()) throw ValidationFailedException(violations)
    }

    private fun rootFields(selections: SelectionSet?, fragments: Map<String, FragmentDefinition>, seen: Set<String> = emptySet()): List<String> =
        selections?.selections.orEmpty().flatMap {
            when (it) {
                is Field -> listOf(it.name)
                is InlineFragment -> rootFields(it.selectionSet, fragments, seen)
                is FragmentSpread -> if (it.name in seen) emptyList() else rootFields(fragments[it.name]?.selectionSet, fragments, seen + it.name)
                else -> emptyList()
            }
        }

    private fun locked(id: UUID) = entityManager.find(ScheduledOperation::class.java, id, LockModeType.PESSIMISTIC_WRITE)

    /**
     * Runs the operation at most once, under the author's rights, and records the outcome. A cancelled or finished one is left
     * alone; one found RUNNING was cut short by a crash, and nobody knows whether its mutation was committed, so it is not repeated.
     */
    fun run(id: UUID) {
        val operation = transaction.run {
            val stored = locked(id)
            when (stored?.status) {
                ScheduledOperationStatus.PENDING -> stored.also {
                    it.status = ScheduledOperationStatus.RUNNING
                    entityManager.flush()
                    entityManager.detach(it)
                }
                ScheduledOperationStatus.RUNNING -> null.also { finish(stored, Outcome("INTERRUPTED", "The server stopped while the operation was running")) }
                else -> null
            }
        } ?: return
        val outcome = try {
            execute(operation)
        } catch (e: Exception) {
            Outcome("INTERNAL_ERROR", e.message)
        }
        transaction.run {
            locked(id)?.takeIf { it.status == ScheduledOperationStatus.RUNNING }?.let { finish(it, outcome) }
        }
    }

    private fun finish(operation: ScheduledOperation, outcome: Outcome?) {
        operation.status = if (outcome == null) ScheduledOperationStatus.SUCCEEDED else ScheduledOperationStatus.FAILED
        operation.errorCode = outcome?.code
        operation.errorMessage = outcome?.message
        operation.finishedAt = clock.instant()
    }

    private class Outcome(val code: String, val message: String?)

    private fun execute(operation: ScheduledOperation): Outcome? {
        val variables = operation.variables?.let { json.readValue(it, Map::class.java) }?.entries?.associate { it.key.toString() to it.value }.orEmpty()
        val request = DefaultExecutionGraphQlRequest(operation.document, null, variables, null, operation.id.toString(), Locale.ROOT)
        val response = author.runAs(operation.authorId) { service().execute(request).block()!! }
        val last = response.executionInput.graphQLContext.get<Any>(ApiErrorValue.LAST_ERROR_KEY) as? ApiErrorValue
        if (last != null) return Outcome((last["code"] as? String) ?: last.typeName, last["message"] as? String)
        val error = response.errors.firstOrNull() ?: return null
        return Outcome(error.extensions?.get("classification")?.toString() ?: error.errorType.toString(), error.message)
    }
}

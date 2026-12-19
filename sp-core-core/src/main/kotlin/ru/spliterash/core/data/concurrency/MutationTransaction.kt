package ru.spliterash.core.data.concurrency

import jakarta.persistence.EntityManager
import jakarta.persistence.EntityManagerFactory
import jakarta.persistence.OptimisticLockException
import org.hibernate.Hibernate
import org.hibernate.StaleObjectStateException
import org.springframework.dao.OptimisticLockingFailureException
import org.springframework.orm.ObjectOptimisticLockingFailureException
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.support.TransactionTemplate
import ru.spliterash.core.annotations.VersionConflictException
import ru.spliterash.core.data.entity.BaseEntity
import ru.spliterash.core.data.read.ReadTransactions
import java.util.UUID

/**
 * The entry of a client mutation: one new transaction, never inside another one (`Propagation.NEVER`).
 *
 * A change of a record made after the client read it ends as [VersionConflictException] with the version the record has
 * now. A failed flush leaves the Hibernate session unusable, so that version is read after the rollback, in a new
 * read-only transaction on the primary.
 */
class MutationTransaction(
    transactionManager: PlatformTransactionManager,
    private val reads: ReadTransactions,
    private val entityManager: EntityManager,
    private val entityManagerFactory: EntityManagerFactory,
    private val resolvers: List<ConstraintViolationResolver> = emptyList(),
) {
    private val never = TransactionTemplate(transactionManager).apply { propagationBehavior = TransactionDefinition.PROPAGATION_NEVER }
    private val required = TransactionTemplate(transactionManager)

    @Suppress("UNCHECKED_CAST")
    fun <T> run(block: () -> T): T {
        var attempt = 0
        while (true) {
            try {
                return never.execute { required.execute { block() } } as T
            } catch (e: Throwable) {
                val translated = translate(e)
                // The records that blocked a delete vanished meanwhile: the same operation can succeed now, once.
                if (translated is ReferencesVanishedException && attempt++ == 0) continue
                throw if (translated is ReferencesVanishedException) translated.cause ?: e else translated
            }
        }
    }

    private fun translate(error: Throwable): Throwable {
        if (error is VersionConflictException) return error
        val conflicted = optimisticTarget(error)
        if (conflicted != null) {
            val (type, id) = conflicted
            val current = reads.forcePrimary { currentVersion(type, id) }
            return if (current != null) VersionConflictException(type.simpleName, id, current) else error
        }
        return resolvers.firstNotNullOfOrNull { it.resolve(error) } ?: error
    }

    private fun currentVersion(type: Class<*>, id: UUID): Int? {
        val builder = entityManager.criteriaBuilder
        val query = builder.createQuery(Int::class.javaObjectType)
        val root = query.from(type)
        query.select(root.get<Int>(BaseEntity::version.name)).where(builder.equal(root.get<UUID>(BaseEntity::id.name), id))
        return entityManager.createQuery(query).resultList.firstOrNull()
    }

    /** The record an optimistic failure is about, or null when the exception does not say. */
    private fun optimisticTarget(error: Throwable): Pair<Class<*>, UUID>? {
        for (cause in generateSequence(error) { it.cause?.takeIf { c -> c !== it } }.take(20)) {
            val (name, id) = when (cause) {
                is StaleObjectStateException -> cause.entityName to cause.identifier
                is ObjectOptimisticLockingFailureException -> cause.persistentClassName to cause.identifier
                is OptimisticLockException -> cause.entity?.let { Hibernate.getClassLazy(it).name to (it as? BaseEntity)?.id } ?: continue
                is OptimisticLockingFailureException -> continue
                else -> continue
            }
            val type = entityManagerFactory.metamodel.entities.firstOrNull { it.name == name || it.javaType.name == name }?.javaType
            if (type != null && id is UUID) return type to id
        }
        return null
    }
}

/** Fails with [VersionConflictException] unless the record still has the version the client saw. */
fun <E : BaseEntity> E.expectVersion(expected: Int): E {
    if (version != expected) throw VersionConflictException(Hibernate.getClassLazy(this).simpleName, id, version)
    return this
}

/**
 * Turns a failure of the finished transaction into the error the client should see (for example a foreign key
 * violation into `HasReferences`). Called after the rollback; it may read the database in a new transaction.
 */
fun interface ConstraintViolationResolver {
    /** The error to throw instead of [error], or null when this resolver does not know it. */
    fun resolve(error: Throwable): Throwable?
}

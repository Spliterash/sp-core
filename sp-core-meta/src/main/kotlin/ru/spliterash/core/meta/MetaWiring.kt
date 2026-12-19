package ru.spliterash.core.meta

import graphql.schema.DataFetcher
import graphql.schema.DataFetchingEnvironment
import jakarta.persistence.EntityManager
import jakarta.persistence.Tuple
import org.hibernate.Hibernate
import org.springframework.graphql.execution.BatchLoaderRegistry
import org.springframework.graphql.execution.RuntimeWiringConfigurer
import reactor.core.publisher.Mono
import ru.spliterash.core.annotations.EntityPermission
import ru.spliterash.core.data.read.ReadTransactions
import ru.spliterash.core.graphql.ApiRegistry
import ru.spliterash.core.graphql.ManifestEntity
import ru.spliterash.core.graphql.Perms
import ru.spliterash.core.graphql.api.ProxyIds
import ru.spliterash.core.security.policy.AccessPolicy
import java.util.Optional
import java.util.UUID
import java.util.concurrent.CompletableFuture

/**
 * The fields of the holders: `<name>Meta` and `metas`. A meta is loaded for a whole batch of holders with one query per type; a
 * holder whose meta is not selected costs nothing. Reading follows the holder; a closed meta needs `fields.<name>.read` on it.
 */
class MetaWiring(
    private val registry: ApiRegistry,
    private val policy: AccessPolicy,
    private val loaders: BatchLoaderRegistry,
    private val reads: ReadTransactions,
    private val entityManager: EntityManager,
) : RuntimeWiringConfigurer {
    override fun configure(builder: graphql.schema.idl.RuntimeWiring.Builder) {
        for ((holder, metas) in registry.manifest.entities.filter { it.meta != null }.groupBy { it.meta!!.holder }) {
            metas.forEach(::register)
            builder.type(holder) { type ->
                for (meta in metas) type.dataFetcher(meta.meta!!.field, DataFetcher { env -> single(holder, meta, env) })
                type.dataFetcher("metas", DataFetcher { env -> all(holder, metas.sortedBy { it.name }, env) })
            }
        }
    }

    private fun loaderName(meta: ManifestEntity) = "meta.${meta.name}"

    private fun register(meta: ManifestEntity) {
        val type = registry.entity(meta.name).entityClass
        loaders.forName<UUID, Optional<Any>>(loaderName(meta)).registerMappedBatchLoader { holders, _ ->
            Mono.fromCallable {
                reads.readOnly {
                    val cb = entityManager.criteriaBuilder
                    val query = cb.createTupleQuery()
                    val root = query.from(type)
                    query.multiselect(root, root.get<Any>("holder").get<UUID>("id")).where(root.get<Any>("holder").get<UUID>("id").`in`(holders))
                    val found = entityManager.createQuery(query).resultList.associate { row: Tuple -> row.get(1, UUID::class.java) to row.get(0) }
                    holders.associateWith { Optional.ofNullable(found[it]) }
                }
            }
        }
    }

    private fun load(meta: ManifestEntity, env: DataFetchingEnvironment): CompletableFuture<Optional<Any>> =
        env.getDataLoader<UUID, Optional<Any>>(loaderName(meta))!!.load(ProxyIds.idOf(env.getSource())!!)

    @Suppress("UNCHECKED_CAST")
    private fun permission(holder: String, meta: ManifestEntity) = Perms.of<Any>(holder, "fields.${meta.meta!!.field}.read")

    private fun single(holder: String, meta: ManifestEntity, env: DataFetchingEnvironment): CompletableFuture<Any?> {
        if (meta.meta!!.restricted) policy.check(permission(holder, meta), Hibernate.unproxy(env.getSource<Any>()))
        return load(meta, env).thenApply { it.orElse(null) }
    }

    private fun all(holder: String, metas: List<ManifestEntity>, env: DataFetchingEnvironment): CompletableFuture<List<Any>> {
        val visible = metas.filter { !it.meta!!.restricted || policy.allows(permission(holder, it), Hibernate.unproxy(env.getSource<Any>())) }
        val futures = visible.map { load(it, env) }
        return CompletableFuture.allOf(*futures.toTypedArray()).thenApply { futures.mapNotNull { it.join().orElse(null) } }
    }
}

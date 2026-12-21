package ru.spliterash.core.data.query

import jakarta.persistence.criteria.CriteriaUpdate
import jakarta.persistence.criteria.Expression
import jakarta.persistence.criteria.Fetch
import jakarta.persistence.criteria.FetchParent
import jakarta.persistence.criteria.From
import jakarta.persistence.criteria.Join
import jakarta.persistence.criteria.JoinType
import jakarta.persistence.criteria.Path
import ru.spliterash.core.annotations.ApiPath
import kotlin.reflect.KProperty1

/**
 * Type-safe Criteria path navigation using a Kotlin property reference: `root.get(BattlePass::startAt)` or `root[BattlePass::startAt]`.
 * Accepts nullable properties while returning a non-null `Path<Y>` so JPA `Comparable` predicates work without casts.
 */
operator fun <X : Any, Y : Any> Path<out X?>.get(property: KProperty1<X, Y?>): Path<Y> = get(property.name)

/** Type-safe Criteria path navigation using a KSP-generated [ApiPath]: `root.get(BattlePassPaths.startAt)` or `root[BattlePassPaths.startAt]`. */
@Suppress("UNCHECKED_CAST")
operator fun <X : Any, Y : Any> Path<out X?>.get(path: ApiPath<X, Y?>): Path<Y> {
    var current: Path<*> = this
    for (segment in path.segments) current = current.get<Any>(segment)
    return current as Path<Y>
}

/** Type-safe Criteria join using a Kotlin property reference: `root.join(Match::gameDefinition)`. */
fun <Z, X : Any, Y : Any> From<Z, out X?>.join(
    property: KProperty1<X, Y?>,
    type: JoinType = JoinType.INNER,
): Join<X, Y> = join(property.name, type)

/** Type-safe Criteria fetch using a Kotlin property reference: `root.fetch(GameItemVariation::gameItemDefinition)`. */
fun <Z, X : Any, Y : Any> FetchParent<Z, out X?>.fetch(
    property: KProperty1<X, Y?>,
    type: JoinType = JoinType.INNER,
): Fetch<X, Y> = fetch(property.name, type)

/** Type-safe `CriteriaUpdate.set` with an [Expression]: `update.set(AccountBattlePass::totalXp, cb.sum(...))`. */
fun <X : Any, Y : Any> CriteriaUpdate<X>.set(
    property: KProperty1<X, Y?>,
    value: Expression<out Y>,
): CriteriaUpdate<X> {
    val path: Path<Y> = getRoot().get(property)
    return set(path, value)
}

/** Type-safe `CriteriaUpdate.set` with a literal or nullable value: `update.set(Account::prime, true)`. */
fun <X : Any, Y : Any> CriteriaUpdate<X>.set(
    property: KProperty1<X, Y?>,
    value: Y?,
): CriteriaUpdate<X> = set(property.name, value)

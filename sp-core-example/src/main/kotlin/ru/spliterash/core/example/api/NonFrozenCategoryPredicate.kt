package ru.spliterash.core.example.api

import jakarta.persistence.criteria.AbstractQuery
import jakarta.persistence.criteria.CriteriaBuilder
import jakarta.persistence.criteria.From
import jakarta.persistence.criteria.Predicate
import org.springframework.stereotype.Component
import ru.spliterash.core.annotations.ApiSecurityPredicate
import ru.spliterash.core.security.policy.SecurityPredicate
import ru.spliterash.core.security.principal.SecurityPrincipal
import java.time.Instant

@Component
@ApiSecurityPredicate(ProductCategory::class, "nonFrozen")
class NonFrozenCategoryPredicate : SecurityPredicate<ProductCategory> {
    override fun toPredicate(root: From<*, *>, query: AbstractQuery<*>, cb: CriteriaBuilder, principal: SecurityPrincipal, now: Instant): Predicate =
        cb.notEqual(root.get<String>("name"), "frozen")

    override fun matches(entity: ProductCategory, principal: SecurityPrincipal, now: Instant): Boolean = entity.name != "frozen"

    override val evaluableWithoutLoading: Boolean get() = true
}

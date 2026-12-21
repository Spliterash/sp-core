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
@ApiSecurityPredicate(CatalogProduct::class, "affordable")
class AffordableProductPredicate : SecurityPredicate<CatalogProduct> {
    override fun toPredicate(root: From<*, *>, query: AbstractQuery<*>, cb: CriteriaBuilder, principal: SecurityPrincipal, now: Instant): Predicate =
        cb.lessThanOrEqualTo(root.get("price"), 500)

    override fun matches(entity: CatalogProduct, principal: SecurityPrincipal, now: Instant): Boolean = entity.price <= 500

    override val evaluableWithoutLoading: Boolean get() = true
}

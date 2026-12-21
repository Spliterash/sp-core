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
@ApiSecurityPredicate(Parcel::class, "domestic")
class DomesticParcelPredicate : SecurityPredicate<Parcel> {
    override fun toPredicate(root: From<*, *>, query: AbstractQuery<*>, cb: CriteriaBuilder, principal: SecurityPrincipal, now: Instant): Predicate =
        cb.equal(root.get<String>("region"), "EU")

    override fun matches(entity: Parcel, principal: SecurityPrincipal, now: Instant): Boolean = entity.region == "EU"

    override val evaluableWithoutLoading: Boolean get() = true
}

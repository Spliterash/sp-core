package ru.spliterash.core.example.api

import jakarta.persistence.EntityManager
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional

/** A business case: it works on data directly, so the roles of the caller do not apply to it. */
@Component
class PurgeRewardPacks(private val entityManager: EntityManager) {
    @Transactional(propagation = Propagation.MANDATORY)
    operator fun invoke(): Int {
        val delete = entityManager.criteriaBuilder.createCriteriaDelete(RewardPack::class.java)
        delete.from(RewardPack::class.java)
        return entityManager.createQuery(delete).executeUpdate()
    }
}

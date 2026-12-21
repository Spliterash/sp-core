package ru.spliterash.core.example

import jakarta.persistence.EntityManager
import org.springframework.context.annotation.Primary
import org.springframework.stereotype.Component
import java.util.UUID

@Component
@Primary
class JpaWalletStore(private val entityManager: EntityManager) : WalletStore {
    override fun find(id: UUID): Wallet? = entityManager.find(Wallet::class.java, id)
}

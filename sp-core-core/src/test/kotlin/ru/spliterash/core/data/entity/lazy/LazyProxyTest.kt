package ru.spliterash.core.data.entity.lazy

import jakarta.persistence.Entity
import jakarta.persistence.EntityManager
import jakarta.persistence.FetchType
import jakarta.persistence.ManyToOne
import jakarta.persistence.PersistenceContext
import org.assertj.core.api.Assertions.assertThat
import org.hibernate.Hibernate
import org.hibernate.proxy.HibernateProxy
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.SpringBootConfiguration
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.boot.persistence.autoconfigure.EntityScan
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.transaction.support.TransactionTemplate
import ru.spliterash.core.data.DataTest
import ru.spliterash.core.data.entity.BaseEntity
import java.lang.reflect.Modifier

// Neither class says `open`: the allopen and no-arg compiler plugins do it.
@Entity
class Owner : BaseEntity() {
    lateinit var title: String
}

@Entity
class Pet : BaseEntity() {
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    lateinit var owner: Owner
}

@SpringBootTest(classes = [LazyProxyTest.App::class])
class LazyProxyTest : DataTest() {
    @SpringBootConfiguration
    @EnableAutoConfiguration
    @EntityScan(basePackageClasses = [Owner::class])
    class App

    @PersistenceContext lateinit var em: EntityManager
    @Autowired lateinit var tx: TransactionTemplate

    @Test
    fun `entities are open and have a no-arg constructor`() {
        assertThat(Modifier.isFinal(Owner::class.java.modifiers)).isFalse()
        assertThat(Modifier.isFinal(BaseEntity::class.java.getMethod("getVersion").modifiers)).isFalse()
        assertThat(Owner::class.java.getDeclaredConstructor()).isNotNull()
    }

    @Test
    fun `a lazy association is a proxy that loads on first use`() {
        val owner = Owner().also { it.title = "proxy me" }
        tx.executeWithoutResult { em.persist(owner); em.persist(Pet().also { it.owner = owner }) }
        tx.executeWithoutResult {
            val query = em.criteriaBuilder.createQuery(Pet::class.java).also { it.from(Pet::class.java) }
            val pet = em.createQuery(query).singleResult
            assertThat(pet.owner).isInstanceOf(HibernateProxy::class.java)
            assertThat(Hibernate.isInitialized(pet.owner)).isFalse()
            assertThat(pet.owner.title).isEqualTo("proxy me")
        }
    }
}

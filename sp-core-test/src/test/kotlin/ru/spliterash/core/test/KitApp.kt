package ru.spliterash.core.test

import jakarta.persistence.Entity
import jakarta.persistence.EntityManager
import org.springframework.beans.factory.ObjectProvider
import org.springframework.boot.SpringBootConfiguration
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.boot.persistence.autoconfigure.EntityScan
import org.springframework.context.annotation.Bean
import org.springframework.transaction.support.TransactionTemplate
import ru.spliterash.core.data.entity.BaseEntity
import ru.spliterash.core.data.outbox.Outbox
import ru.spliterash.core.data.outbox.OutboxTask
import ru.spliterash.core.data.seed.SpCoreSeed
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList

@Entity
class Note : BaseEntity() {
    lateinit var title: String
}

data class Link(val left: Int = 0, val endless: Boolean = false)

/** Queues itself [Link.left] more times, or forever. */
class ChainTask(private val outbox: ObjectProvider<Outbox>) : OutboxTask<Link> {
    override val name = "chain"
    override val dataType = Link::class.java
    val seen = CopyOnWriteArrayList<Int>()

    override fun execute(data: Link) {
        seen += data.left
        if (data.endless || data.left > 0) outbox.getObject().afterCommit(this, "chain-${data.left}-${seen.size}") { Link(data.left - 1, data.endless) }
    }
}

@SpringBootConfiguration
@EnableAutoConfiguration
@EntityScan(basePackageClasses = [Note::class])
class KitApp {
    @Bean
    fun chainTask(outbox: ObjectProvider<Outbox>) = ChainTask(outbox)

    @Bean
    fun noteSeed(tx: TransactionTemplate, em: EntityManager) = SpCoreSeed {
        tx.executeWithoutResult {
            if (em.createQuery("select count(n) from Note n where n.title = 'seed'", java.lang.Long::class.java).singleResult.toLong() == 0L) {
                em.persist(Note().also { it.title = "seed" })
            }
        }
    }
}

const val KIT_PROPERTIES_DDL = "spring.jpa.hibernate.ddl-auto=create-drop"

/** The properties of a kit test of this module: no Flyway, the scheduler table from the static SQL of the core. */
val kitProperties = arrayOf(
    KIT_PROPERTIES_DDL,
    "spring.flyway.enabled=false",
    "spring.sql.init.mode=always",
    "spring.sql.init.schema-locations=classpath:META-INF/sp-core/static/after/scheduled_tasks.sql",
    "spring.jpa.defer-datasource-initialization=true",
)

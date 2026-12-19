package ru.spliterash.core.statemachine

import io.micrometer.core.instrument.MeterRegistry
import jakarta.persistence.EntityManager
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.transaction.support.TransactionTemplate
import ru.spliterash.core.test.SpCoreTest

@SpCoreTest(
    classes = [MachineApp::class],
    properties = [
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.properties.hibernate.hbm2ddl.create_namespaces=true",
        "spring.flyway.enabled=false",
        "spring.sql.init.mode=always",
        "spring.sql.init.schema-locations=classpath:META-INF/sp-core/static/after/scheduled_tasks.sql",
        "spring.jpa.defer-datasource-initialization=true",
    ],
    webEnvironment = SpringBootTest.WebEnvironment.NONE,
)
class MetricsTest {
    @Autowired lateinit var tx: TransactionTemplate
    @Autowired lateinit var em: EntityManager
    @Autowired lateinit var orders: OrderMachine
    @Autowired lateinit var meters: MeterRegistry

    private fun count(name: String, vararg tags: String) = meters.find(name).tags(*tags).counter()?.count() ?: 0.0

    @Test
    fun `a transition raises the counter with machine, event, from and to`() {
        val before = count("sp.state.transitions", "machine", "OrderMachine", "event", "Pay", "from", "WAIT_PAY", "to", "WAIT_DELIVERY")
        val id = tx.execute { Order().also { em.persist(it) }.id }!!
        tx.executeWithoutResult { orders.fire(id, Pay()) }
        assertThat(count("sp.state.transitions", "machine", "OrderMachine", "event", "Pay", "from", "WAIT_PAY", "to", "WAIT_DELIVERY")).isEqualTo(before + 1)
    }
}

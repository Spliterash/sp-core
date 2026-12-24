package ru.spliterash.core.statemachine

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.ApplicationContext
import ru.spliterash.core.test.SpCoreTest

@SpCoreTest(classes = [MachineApp::class], properties = ["spring.jpa.hibernate.ddl-auto=create-drop", "spring.jpa.properties.hibernate.hbm2ddl.create_namespaces=true", "spring.flyway.enabled=false", "spring.sql.init.mode=always", "spring.sql.init.schema-locations=classpath:META-INF/sp-core/static/after/scheduled_tasks.sql", "spring.jpa.defer-datasource-initialization=true"], webEnvironment = SpringBootTest.WebEnvironment.NONE)
class WiringTest {
    @Autowired lateinit var context: ApplicationContext

    @Test
    fun `the registry exists`() {
        val names = context.beanDefinitionNames.filter { it.contains("tate") }
        assertThat(names).describedAs(names.toString()).contains("spCoreStateMachineRegistry")
        val registry = context.getBean(StateMachineRegistry::class.java)
        val bf = (context as org.springframework.context.ConfigurableApplicationContext).beanFactory
        val def = bf.getBeanDefinition("spCoreStateMachineRegistry")
        assertThat(def.isLazyInit).describedAs("lazy=${def.isLazyInit} scope=${def.scope} src=${def.resourceDescription} lazyMain=${context.environment.getProperty("spring.main.lazy-initialization")}").isFalse()
        val machine = context.getBean(OrderMachine::class.java)
        assertThat(registry.byName["OrderMachine"]).isSameAs(machine)
        assertThat(machine.javaClass.name).describedAs("class").isEqualTo(OrderMachine::class.java.name)
        assertThat(registry.byName.keys).describedAs("machines " + context.getBeansOfType(StateMachine::class.java).keys).containsExactlyInAnyOrder("OrderMachine", "ArenaMachine", "DoorMachine")
    }
}

package ru.spliterash.core.gradle.analysis

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import ru.spliterash.core.gradle.analysis.Fixtures.scope

class EntryPointsTest {
    @Test
    fun `mutations are found by name, value, method name, SchemaMapping and Action`() {
        val scope = scope("""
            package app
            class Order
            class Controller {
                @MutationMapping fun plain(): Order = Order()
                @MutationMapping("renamed") fun byValue(): Order = Order()
                @MutationMapping(name = "named") fun byName(): Order = Order()
                @SchemaMapping(typeName = "Mutation", field = "viaSchema") fun schema(): Order = Order()
                @SchemaMapping(typeName = "Mutation") fun schemaDefault(): Order = Order()
                @SchemaMapping(typeName = "Query", field = "q") fun query(): Order = Order()
                @Action fun zeroing() {}
                fun helper() {}
            }
            @SchemaMapping(typeName = "Mutation")
            class ClassLevel { @SchemaMapping(field = "fromClass") fun m(): Order = Order() }
        """)
        val found = EntryPoints.find(scope.index).map { "${it.kind}:${it.field}:${it.method.owner}.${it.method.name}" }
        assertEquals(
            listOf(
                "MUTATION:fromClass:app/ClassLevel.m",
                "MUTATION:named:app/Controller.byName",
                "MUTATION:plain:app/Controller.plain",
                "MUTATION:renamed:app/Controller.byValue",
                "MUTATION:schemaDefault:app/Controller.schemaDefault",
                "MUTATION:viaSchema:app/Controller.schema",
                "ACTION:null:app/Controller.zeroing",
            ),
            found,
        )
    }

    @Test
    fun `entry key is the JVM signature`() {
        val scope = scope("""
            package app
            class BuyInput
            class Order
            class BuyController { @MutationMapping fun buy(input: BuyInput): Order = Order() }
        """)
        assertEquals("app/BuyController.buy(Lapp/BuyInput;)Lapp/Order;", EntryPoints.find(scope.index).single().method.key)
    }
}
